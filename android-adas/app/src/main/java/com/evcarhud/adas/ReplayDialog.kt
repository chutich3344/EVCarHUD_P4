package com.evcarhud.adas

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

/** Offline sampled replay. Separate detectors; no service, GPS, HUD or warning outputs. */
object ReplayDialog {
    fun show(ctx: Activity, uri: Uri) {
        val running = AtomicBoolean(true)
        val paused = AtomicBoolean(false)
        val panel = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(12,12,12,12) }
        val status = TextView(ctx).apply { text = "REPLAY OFFLINE · Đang mở video…"; textSize = 15f }
        val image = ReplayView(ctx)
        val controls = LinearLayout(ctx)
        val pause = Button(ctx).apply { text = "Tạm dừng"; setOnClickListener {
            val p = !paused.get(); paused.set(p); text = if(p) "Tiếp tục" else "Tạm dừng"
        } }
        controls.addView(pause)
        panel.addView(status)
        panel.addView(image, LinearLayout.LayoutParams(-1, (ctx.resources.displayMetrics.heightPixels * 0.55f).toInt()))
        panel.addView(controls)
        val dialog = AlertDialog.Builder(ctx).setTitle("LANE · Video Replay (YOLO + đèn)")
            .setView(panel).setPositiveButton("Đóng", null).create()
        dialog.setOnDismissListener { running.set(false) }
        dialog.show()
        Thread {
            val retriever = MediaMetadataRetriever()
            var veh: VehDet? = null
            var tl: TLight? = null
            try {
                retriever.setDataSource(ctx, uri)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                require(duration > 0) { "Không đọc được thời lượng" }
                val sw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
                val sh = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val rw = if(rot == 90 || rot == 270) sh else sw
                val rh = if(rot == 90 || rot == 270) sw else sh
                val scale = min(1f, 960f / max(rw,rh))
                val w = max(2,(rw*scale).toInt()/2*2)
                val h = max(2,(rh*scale).toInt()/2*2)
                val lock = Any()
                var objects: List<SignDet.Obj> = emptyList()
                var lights: List<TLight.Lamp> = emptyList()
                var vl = CountDownLatch(1)
                var ll = CountDownLatch(1)
                veh = VehDet(ctx.applicationContext) { ob, _, _ -> synchronized(lock) { objects = ob; vl.countDown() } }
                tl = TLight(ctx.applicationContext) { res -> synchronized(lock) { lights = res.lamps; ll.countDown() } }
                // Allow model sessions to load; if not ready, skip sample rather than display old results.
                var pos = 0L
                while (running.get() && pos < duration) {
                    if (paused.get()) { Thread.sleep(100); continue }
                    val at = SystemClock.elapsedRealtime()
                    val raw = if (Build.VERSION.SDK_INT >= 27)
                        retriever.getScaledFrameAtTime(pos*1000, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
                    else retriever.getFrameAtTime(pos*1000, MediaMetadataRetriever.OPTION_CLOSEST)
                    if (raw == null) { pos += 500; continue }
                    val bm = if(raw.width==w && raw.height==h && raw.config==Bitmap.Config.ARGB_8888) raw
                    else Bitmap.createScaledBitmap(raw,w,h,true).copy(Bitmap.Config.ARGB_8888,false)
                    val frame = toYuv(bm)
                    synchronized(lock) { objects=emptyList(); lights=emptyList(); vl=CountDownLatch(1); ll=CountDownLatch(1) }
                    veh.offer(frame,false,0.22f,0L)
                    tl.offer(frame,false,0L,true)
                    val vok = vl.await(3,TimeUnit.SECONDS)
                    val lok = ll.await(3,TimeUnit.SECONDS)
                    val obs = synchronized(lock) { if(vok) objects.toList() else emptyList() }
                    val lamps = synchronized(lock) { if(lok) lights.toList() else emptyList() }
                    val sample = pos
                    val elapsed = SystemClock.elapsedRealtime()-at
                    ctx.runOnUiThread {
                        if (running.get()) {
                            image.setSample(bm,obs,lamps)
                            status.text = "REPLAY OFFLINE · ${sample/1000}s / ${duration/1000}s · ${elapsed}ms/mẫu · Xe ${if(vok) obs.size else "chưa có kết quả"} · Đèn ${if(lok) lamps.size else "chưa có kết quả"}"
                        }
                    }
                    // Avoid associating delayed inference callbacks with the next video sample.
                    if (!vok || !lok) {
                        ctx.runOnUiThread { if(running.get()) status.append(" · Dừng mẫu: AI chưa sẵn sàng, mở lại video") }
                        break
                    }
                    pos += 500
                }
            } catch(e: Throwable) {
                ctx.runOnUiThread { if(running.get()) status.text = "Replay lỗi: ${e.message ?: e.javaClass.simpleName}" }
            } finally {
                veh?.release(); tl?.release()
                try { retriever.release() } catch(_: Exception) {}
            }
        }.apply { name="lane-replay"; start() }
    }

    private fun toYuv(b: Bitmap): YuvFrame {
        val w=b.width; val h=b.height; val pixels=IntArray(w*h)
        b.getPixels(pixels,0,w,0,0,w,h)
        val y=ByteArray(w*h); val u=ByteArray(w*h/4); val v=ByteArray(w*h/4)
        for(j in 0 until h) for(i in 0 until w) {
            val p=pixels[j*w+i]; val r=(p shr 16) and 255; val g=(p shr 8) and 255; val bl=p and 255
            y[j*w+i]=((77*r+150*g+29*bl+128) shr 8).coerceIn(0,255).toByte()
            if(j%2==0 && i%2==0) {
                val k=(j/2)*(w/2)+i/2
                u[k]=((( -43*r-85*g+128*bl+128) shr 8)+128).coerceIn(0,255).toByte()
                v[k]=(((128*r-107*g-21*bl+128) shr 8)+128).coerceIn(0,255).toByte()
            }
        }
        return YuvFrame(w,h,SystemClock.elapsedRealtimeNanos(),arrayOf(
            YuvFrame.Plane(ByteBuffer.wrap(y),w,1),
            YuvFrame.Plane(ByteBuffer.wrap(u),w/2,1),
            YuvFrame.Plane(ByteBuffer.wrap(v),w/2,1))) {}
    }

    private class ReplayView(ctx: Activity): View(ctx) {
        private var bitmap: Bitmap? = null
        private var objects: List<SignDet.Obj> = emptyList()
        private var lamps: List<TLight.Lamp> = emptyList()
        private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun setSample(b: Bitmap, ob: List<SignDet.Obj>, ls: List<TLight.Lamp>) {
            bitmap=b; objects=ob; lamps=ls; invalidate()
        }
        override fun onDraw(c: Canvas) {
            val b=bitmap ?: return
            val scale=min(width.toFloat()/b.width,height.toFloat()/b.height)
            val w=b.width*scale; val h=b.height*scale
            val x=(width-w)/2; val y=(height-h)/2
            p.style=Paint.Style.FILL; p.color=Color.WHITE
            c.drawBitmap(b,null,RectF(x,y,x+w,y+h),p)
            p.style=Paint.Style.STROKE; p.strokeWidth=2f
            for(ob in objects) if(ob.conf>=0.35f) {
                p.color=Color.WHITE
                c.drawRect(x+ob.x1*w,y+ob.y1*h,x+ob.x2*w,y+ob.y2*h,p)
            }
            for(l in lamps) {
                p.color=when(l.col){'R'->Color.RED;'G'->Color.GREEN;else->Color.YELLOW}
                c.drawRect(x+l.x1*w,y+l.y1*h,x+l.x2*w,y+l.y2*h,p)
                p.style=Paint.Style.FILL; p.textSize=20f
                c.drawText("${l.col} ${l.sec ?: "-"}",x+l.x1*w,y+l.y1*h-4,p)
                p.style=Paint.Style.STROKE
            }
        }
    }
}
