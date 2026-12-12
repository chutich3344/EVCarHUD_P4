package com.evcarhud.adas

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Den giao thong + bang dem giay (23/11).
 * - Tim hop den bang YOLOX-nano COCO (lop 9 "traffic light", dung lai assets/xe-coco.onnx, khong them mo hinh)
 *   CHI tren vung giua-tren khung (22..78% ngang x 0..62% cao), dau vao 704x448
 *   (+ vung phong to den xa 30..70% x 25..62% o 640x384 khi xe dang chay), chay thua (AdasService quyet dinh nhip).
 * - Mau den: dem diem sang + bao hoa trong hop theo dai mau HSV (do / vang / xanh).
 *   Chong den duong, den pha: den giao thong la cham sang NHO trong vo hop TOI.
 * - So dem giay: LED 7 doan cung mau den, nam ben phai / trai / duoi hop den, hoac YOLO bat nham chinh bang dem
 *   thanh "den" -> doc ben trong hop. Phong to vung, tach chu so theo vo hop den (2 o co dinh), doc 7 doan bang dai quet.
 * Thuat toan doi chieu tren clip 70mai that (Test06: xanh 31 -> 30 -> 29 doc dung 9/10 lan quet, lan sai bi bo loc thoi gian chan).
 * Bo loc thoi gian (mau can 2 lan khop, so giay dem lui theo dong ho) nam o [Track].
 */
class TLight(ctx: Context, private val onRes: (Res) -> Unit) {
    /** Toa do chuan hoa 0..1 theo anh hien thi. cd* = khung bang dem (neu doc duoc). */
    class Lamp(val col: Char, val conf: Float, val x1: Float, val y1: Float, val x2: Float, val y2: Float,
               val sec: Int?, val cx1: Float = 0f, val cy1: Float = 0f, val cx2: Float = 0f, val cy2: Float = 0f,
               /** Mui ten sang trong hop: 'U' di thang / 'L' re trai / 'R' re phai (null = khong co), mau mui ten. */
               val arrow: Char? = null, val arrowCol: Char? = null)
    /** Ket qua 1 lan quet: mau den chinh (R/Y/G, null = khong thay), so giay doc duoc (null = khong co/khong doc duoc). */
    class Res(val col: Char?, val sec: Int?, val lamps: List<Lamp>, val ms: Long, val night: Boolean = false, val diagnostic: String = "", val quick: Boolean = false) {
        /** Huong duoc di theo mui ten XANH trong lan quet nay (vd "U", "UL"). */
        val go: String get() = lamps.filter { it.arrow != null && it.arrowCol == 'G' }.mapNotNull { it.arrow }.distinct().sorted().joinToString("")
    }

    private val th = HandlerThread("tlight").apply { start() }
    private val h = Handler(th.looper)
    private val env = OrtEnvironment.getEnvironment()
    private var sess: OrtSession? = null
    @Volatile private var busy = false
    private var lastAt = 0L
    @Volatile var lastMs = 0L
    @Volatile var info = "đang nạp"
    private var yA = ByteArray(0); private var uA = ByteArray(0); private var vA = ByteArray(0)
    private var yRow = 0; private var uvRow = 0; private var uvPix = 1; private var w = 0; private var hh = 0; private var flip = false
    private val inp = FloatBuffer.allocate(3 * IW * IH)
    private val inpZ = FloatBuffer.allocate(3 * ZW * ZH)
    private val inpN = FloatBuffer.allocate(3 * IW * IH_N)
    private var blobScan = 0
    @Volatile private var zoom = false

    init {
        h.post {
            try {
                val o = try {
                    OrtSession.SessionOptions().apply { setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT); setIntraOpNumThreads(1); addXnnpack(mapOf("intra_op_num_threads" to "2")) }
                } catch (e: Throwable) {
                    OrtSession.SessionOptions().apply { setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT); setIntraOpNumThreads(2) }
                }
                sess = env.createSession(ctx.assets.open("xe-coco.onnx").use { it.readBytes() }, o)
                try { Seg7T.init() } catch (e: Throwable) { Log.w(TAG, "seg7", e) }
                info = "sẵn sàng"
            } catch (e: Throwable) { info = "lỗi nạp: ${e.message}"; Log.e(TAG, "load", e) }
        }
    }

    /** Goi tu onFrame (truoc khi dong khung). Chep anh roi chay tren luong rieng; toi da 1 lan / periodMs. */
    fun offer(im: YuvFrame, flip: Boolean, periodMs: Long, zoom: Boolean = false, still: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (busy || sess == null) return
        // 12/12 (#38, bu tre cam 70mai): xe DUNG + lan quet day du vua thay den chinh -> giua 2 lan quet day du, chi kiem
        // lai MAU trong dung hop den do (~5 ms, khong chay YOLO) moi QUICK_MS -> doi mau nhan ngay ~0,1 s thay vi 0,3-0,5 s.
        val quick = now - lastAt < periodMs
        if (quick && !(still && mainB != null && now - fullAt < 2500 && now - quickAt >= QUICK_MS)) return
        try {
            val p = im.planes
            yA = cp(p[0].buffer, yA); uA = cp(p[1].buffer, uA); vA = cp(p[2].buffer, vA)
            yRow = p[0].rowStride; uvRow = p[1].rowStride; uvPix = p[1].pixelStride; w = im.width; hh = im.height; this.flip = flip; this.zoom = zoom
        } catch (e: Exception) { return }
        if (quick) quickAt = now else lastAt = now
        busy = true
        h.post { try { if (quick) quickCheck() else run() } catch (e: Throwable) { Log.w(TAG, "run", e) } finally { busy = false } }
    }

    // Den chinh cua lan quet day du gan nhat (pixel) + ket qua de quet nhanh dung lai.
    @Volatile private var mainB: IntArray? = null
    private var mainConf = 0f; private var mainIdx = -1; private var lastRes: Res? = null
    @Volatile private var fullAt = 0L
    private var quickAt = 0L

    /** Quet nhanh: chi do lai mau trong hop den chinh (xe dung nen hop khong troi). Khong chac mau -> im, cho lan day du. */
    private fun quickCheck() {
        val b = mainB ?: return; val r0 = lastRes ?: return
        if (b[2] > w || b[3] > hh) return
        val t0 = SystemClock.elapsedRealtime()
        val c = lampColor(b, r0.night, mainConf) ?: return
        val old = r0.lamps.getOrNull(mainIdx) ?: return
        val sec = if (c == old.col) old.sec else null
        val nl = Lamp(c, old.conf, old.x1, old.y1, old.x2, old.y2, sec, old.cx1, old.cy1, old.cx2, old.cy2, old.arrow, old.arrowCol)
        val lamps = r0.lamps.toMutableList().also { it[mainIdx] = nl }
        val res = Res(c, sec, lamps, SystemClock.elapsedRealtime() - t0, r0.night, "nhanh", quick = true)
        lastRes = res
        onRes(res)
    }

    private fun cp(b: ByteBuffer, old: ByteArray): ByteArray {
        val d = b.duplicate(); d.rewind(); val n = d.remaining()
        val a = if (old.size == n) old else ByteArray(n); d.get(a, 0, n); return a
    }

    private fun rgb(x0: Int, y0: Int): Int {
        val x = (if (flip) w - 1 - x0 else x0).coerceIn(0, w - 1); val y = (if (flip) hh - 1 - y0 else y0).coerceIn(0, hh - 1)
        val yy = yA.getOrElse(y * yRow + x) { 0 }.toInt() and 255
        val ui = (y / 2) * uvRow + (x / 2) * uvPix
        val u = (uA.getOrElse(ui) { 128.toByte() }.toInt() and 255) - 128; val v = (vA.getOrElse(ui) { 128.toByte() }.toInt() and 255) - 128
        val r = (yy + 1.402f * v).toInt().coerceIn(0, 255); val g = (yy - 0.344f * u - 0.714f * v).toInt().coerceIn(0, 255); val b = (yy + 1.772f * u).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    /** Lay mau song tuyen (de phong to vung bang dem cho net nhu cv2 INTER_CUBIC/LINEAR). */
    private fun rgbF(fx: Float, fy: Float): Int {
        val x0 = fx.toInt(); val y0 = fy.toInt(); val ax = fx - x0; val ay = fy - y0
        val c00 = rgb(x0, y0); val c10 = rgb(x0 + 1, y0); val c01 = rgb(x0, y0 + 1); val c11 = rgb(x0 + 1, y0 + 1)
        fun ch(s: Int): Int {
            val a = (c00 shr s) and 255; val b = (c10 shr s) and 255; val c = (c01 shr s) and 255; val d = (c11 shr s) and 255
            return ((a * (1 - ax) + b * ax) * (1 - ay) + (c * (1 - ax) + d * ax) * ay).roundToInt().coerceIn(0, 255)
        }
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    // ---------------- 1 lan quet ----------------
    private fun run() {
        val s = sess ?: return
        val t0 = SystemClock.elapsedRealtime()
        // dem: dai 50..62% cao toan den duong / cua so sang -> giu vung cu 0..50% (Test04 dem khong bao nham), khong phong to
        var vs = 0L; var vn = 0
        for (yy in 0 until hh / 2 step 16) for (xx in 0 until w step 16) { vs += hsv(rgb(xx, yy)) and 255; vn++ }
        val night = vn > 0 && vs / vn < NIGHT_V
        val cand = if (night) infer(s, inpN, (RX0 * w).toInt(), 0, (RX1 * w).toInt(), (0.62f * hh).toInt(), IW, IH_N)
                   else infer(s, inp, (RX0 * w).toInt(), 0, (RX1 * w).toInt(), (RY1 * hh).toInt(), IW, IH)
        // 24/11 ("bat tu xa cham"): den xa nho nam o dai chan troi giua khung -> quet them vung nay o do phan giai cao hon
        // (Test06: thay den xanh som hon ~3,5 s). Chi khi xe dang chay va chua thay den gan (den gan thi lan quet chinh du).
        if (zoom && cand.none { it[4] >= 0.4f && it[3] - it[1] >= 0.03f * hh })
            cand += infer(s, inpZ, (ZX0 * w).toInt(), (ZY0 * hh).toInt(), (ZX1 * w).toInt(), (ZY1 * hh).toInt(), ZW, ZH)
        val rawCount=cand.size
        var blobCount=0
        // Independent color proposals only guide a second detector crop.
        // A colored blob alone is never a traffic signal or HUD output.
        if(zoom && cand.none { it[4]>=0.35f } && (++blobScan % 2 == 0)) {
            val proposals=lightProposals(night)
            blobCount=proposals.size
            proposals.firstOrNull()?.let { b ->
                val cx=(b[0]+b[2])/2; val cy=(b[1]+b[3])/2
                val cw=(w*0.32f).toInt().coerceAtLeast(32)
                val ch=(hh*0.32f).toInt().coerceAtLeast(32)
                val x=(cx-cw/2).coerceIn(0,max(0,w-cw))
                val y=(cy-ch/2).coerceIn(0,max(0,hh-ch))
                cand += infer(s,inpZ,x,y,min(w,x+cw),min(hh,y+ch),ZW,ZH)
            }
        }
        cand.sortByDescending { it[4] }
        val keep = ArrayList<FloatArray>()
        for (c in cand) if (keep.none { iou(it, c) > 0.4f }) keep += c

        class L(val b: IntArray, val conf: Float, val col: Char?, val cd: Cd?, val ar: Pair<Char, Char?>? = null)
        val lamps = ArrayList<L>(); val cds = ArrayList<L>()
        var small=0; var colorRejected=0; var signRejected=0
        for (k in keep.take(8)) {
            val b = intArrayOf(max(0, k[0].toInt()), max(0, k[1].toInt()), min(w, k[2].toInt()), min(hh, k[3].toInt()))
            if (b[2] - b[0] < 4 || b[3] - b[1] < 4) { small++; continue }
            // 24/11 toi (cam dien thoai): ban dem hang loat cham vang/do nho (1x2% khung: den duong, bien quang cao) chop 1-2 lan
            // roi mat -> the den hien/tat lien tuc. Dem chi nhan hop den cao >= 3% khung (~22 px, den o gan giao lo).
            if (night && b[3] - b[1] < 0.018f * hh) { small++; continue }
            if ((lamps + cds).any { inside(b, it.b, 0.6f) }) continue
            var col = lampColor(b, night, k[4])
            val bw = b[2] - b[0]; val bh = b[3] - b[1]
            if (col == null) { colorRejected++; lamps += L(b, k[4], null, null); continue }
            if(col=='R' && noEntryPattern(b)) { signRejected++; continue }
            val own = if (!night && bw >= 0.9f * bh && bw <= 1.7f * bh) countdown(b, col, true) else null
            val ar = try { arrow(b) } catch (e: Throwable) { null }?.takeIf { it.first == 'U' && it.second != null }
            // 24/11: bang dem bi YOLO bat thanh "den" luc con 1 chu so (0..9) cung phai nhan ra (truoc chi nhan 10..99)
            if (ar == null && own != null && own.v in 10..99) { cds += L(b, k[4], col, own); continue }   // hop nay chinh la bang dem
            val ob = if (!night && ar == null && bw >= 0.9f * bh && bw <= 1.7f * bh) readBox(b, col) else null
            if (ob != null && ob >= 10) { cds += L(b, k[4], col, Cd(ob, b)); continue }
            if (ar == null && own != null && own.v in 0..9) { cds += L(b, k[4], col, own); continue }
            val sh = try { shape(b,col) } catch (_: Throwable) { null }
            val turn = sh?.takeIf { (it.first=='L' || it.first=='R') && it.second>=0.65f && it.third>=0.08f }?.first
            lamps += L(b, k[4], col, if(night) null else countdown(b,col,false), ar ?: turn?.let { it to col })
        }
        val all = lamps + cds
        val lampsF = lamps.filter { l -> all.none { o -> o !== l && o.cd != null && inside(l.b, o.cd.box, 0.4f) } }
        val lit = lampsF.filter { it.col != null }
        var col: Char? = null; var sec: Int? = null
        if (lit.isNotEmpty()) {
            // den to + tin cay + gan giua ngang (den 2 mep vung quet thuong cua huong khac) duoc uu tien
            val pool = lit.filter { it.ar == null }.ifEmpty { lit }
            // 05/12 toi (anh 0.1.200: gian 3 den XANH 56 s, 1 den DO nho lech trai cho huong khac -> app bao DUNG):
            // gian nhieu den cung huong lap lai cung mau -> mau co tu 2 bong tro len va nhieu hon han mau khac thang.
            val byCol = pool.groupBy { it.col }
            val top = byCol.maxByOrNull { it.value.size }
            val major = top?.takeIf { t -> t.value.size >= 2 && byCol.all { it.key == t.key || it.value.size < t.value.size } }?.value
            val m = (major ?: pool).maxByOrNull { val cxn = (it.b[0] + it.b[2]) / 2f / w; (it.b[2] - it.b[0]).let { bw -> bw*bw } * it.conf * (1f - 1.2f * abs(cxn - 0.5f)) }!!
            col = m.col
            sec = m.cd?.v // No borrowing countdown from another signal.
            mainB = m.b.copyOf(); mainConf = m.conf; mainIdx = lit.indexOf(m)
        } else mainB = null
        val fw = w.toFloat(); val fh = hh.toFloat()
        val res = lit.map { l ->
            val c = l.cd
            Lamp(l.col!!, l.conf, l.b[0] / fw, l.b[1] / fh, l.b[2] / fw, l.b[3] / fh, c?.v,
                (c?.box?.get(0) ?: 0) / fw, (c?.box?.get(1) ?: 0) / fh, (c?.box?.get(2) ?: 0) / fw, (c?.box?.get(3) ?: 0) / fh,
                l.ar?.first, l.ar?.second)
        }
        lastMs = SystemClock.elapsedRealtime() - t0
        info = "${lastMs} ms · ${lit.size} đèn${if (col != null) " $col${sec ?: ""}" else ""}"
        fullAt = SystemClock.elapsedRealtime()
        val full = Res(col, sec, res, lastMs, night, "raw=$rawCount fused=${cand.size} blobs=$blobCount nms=${keep.size} small=$small colorReject=$colorRejected signReject=$signRejected ocr=${cds.size} lit=${lit.size}")
        lastRes = full
        onRes(full)
    }

    // Coarse connected components, bounded upper-frame scan. Proposals are
    // ranked by compactness/size, not assumed to be traffic lights.
    private fun lightProposals(night: Boolean): List<IntArray> {
        val step=3
        val gw=w/step; val gh=(hh*0.65f).toInt()/step
        if(gw<3 || gh<3) return emptyList()
        val mask=ByteArray(gw*gh)
        for(y in 0 until gh) for(x in 0 until gw) {
            val hv=hsv(rgb(x*step,y*step))
            mask[y*gw+x]=when(colOf(hv,if(night) 165 else 180,100)) {
                'R'->1; 'Y'->2; 'G'->3; else->0
            }.toByte()
        }
        val queue=IntArray(mask.size)
        val out=ArrayList<Pair<Int,IntArray>>()
        for(i in mask.indices) {
            val c=mask[i]; if(c.toInt()==0) continue
            var head=0; var tail=1; queue[0]=i; mask[i]=0
            var x0=i%gw; var x1=x0; var y0=i/gw; var y1=y0
            while(head<tail) {
                val k=queue[head++]; val x=k%gw; val y=k/gw
                x0=min(x0,x); x1=max(x1,x); y0=min(y0,y); y1=max(y1,y)
                fun visit(j:Int) { if(mask[j]==c) { mask[j]=0; queue[tail++]=j } }
                if(x>0) visit(k-1); if(x+1<gw) visit(k+1)
                if(y>0) visit(k-gw); if(y+1<gh) visit(k+gw)
            }
            val bw=x1-x0+1; val bh=y1-y0+1
            if(tail in 4..250 && bw>=2 && bh>=2 && bw<=3*bh && bh<=3*bw && tail*3>=bw*bh) {
                out.add(tail to intArrayOf(x0*step,y0*step,(x1+1)*step,(y1+1)*step))
            }
        }
        return out.sortedByDescending { it.first }.take(3).map { it.second }
    }

    /** YOLOX tren vung (x0,y0)-(x1,y1) cua khung, thu ve iw x ih; tra hop den (lop 9) theo toa do khung + diem. */
    private fun infer(s: OrtSession, buf: FloatBuffer, x0: Int, y0: Int, x1: Int, y1: Int, iw: Int, ih: Int): ArrayList<FloatArray> {
        val sx = (x1 - x0).toFloat() / iw; val sy = (y1 - y0).toFloat() / ih
        val arr = buf.array(); val pl = iw * ih
        for (iy in 0 until ih) {
            val py = y0 + ((iy + 0.5f) * sy).toInt()
            for (ix in 0 until iw) {
                val c = rgb(x0 + ((ix + 0.5f) * sx).toInt(), py); val o = iy * iw + ix
                arr[o] = (c and 255).toFloat(); arr[pl + o] = ((c shr 8) and 255).toFloat(); arr[2 * pl + o] = ((c shr 16) and 255).toFloat()
            }
        }
        buf.clear()
        val out = OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, ih.toLong(), iw.toLong())).use { t ->
            s.run(mapOf("images" to t)).use { r -> (r.get(0) as OnnxTensor).floatBuffer.let { fb -> FloatArray(fb.remaining()).also { fb.get(it) } } }
        }
        // out [1, N, 85]: dx, dy, log w, log h, obj, 80 lop; luoi stride 8/16/32
        val cand = ArrayList<FloatArray>()
        var a = 0
        for (st in intArrayOf(8, 16, 32)) {
            val nx = iw / st; val ny = ih / st
            for (gy in 0 until ny) for (gx in 0 until nx) {
                val b = a * 85; a++
                if (b + 85 > out.size) break
                val sc = out[b + 4] * out[b + 5 + 9]
                if (sc < CONF) continue
                val cx = (out[b] + gx) * st; val cy = (out[b + 1] + gy) * st
                val bw = exp(out[b + 2]) * st; val bh = exp(out[b + 3]) * st
                cand += floatArrayOf(x0 + (cx - bw / 2) * sx, y0 + (cy - bh / 2) * sy, x0 + (cx + bw / 2) * sx, y0 + (cy + bh / 2) * sy, sc)
            }
        }
        return cand
    }

    // ---------------- hinh bong sang: tron / mui ten ----------------
    /** Mau 20x20 (chuan hoa): mui ten len/trai/phai (2 do rong dau, 2 than, 2 chieu cao dau, 2 do nhoe) + tron. Ban Python: tools/den/arrow2.py */
    private val shT: List<Pair<Char, FloatArray>> by lazy {
        val out = ArrayList<Pair<Char, FloatArray>>(); val S0 = 80
        fun add(d: Char, img: FloatArray) {
            for (bl in floatArrayOf(2f, 5f)) {
                val g = blur(img, S0, S0, bl); val v = FloatArray(SH * SH)
                val f = S0 / SH
                for (j in 0 until SH) for (i in 0 until SH) { var a = 0f; for (y in 0 until f) for (x in 0 until f) a += g[(j * f + y) * S0 + i * f + x]; v[j * SH + i] = a / (f * f) }
                norm(v)?.let { out += d to it }
            }
        }
        for (hw in floatArrayOf(0.7f, 0.9f)) for (sw in floatArrayOf(0.22f, 0.34f)) for (hh0 in floatArrayOf(0.4f, 0.55f)) {
            val up = FloatArray(S0 * S0); val c = S0 / 2f; val top = S0 * 0.1f; val H = S0 * 0.8f
            for (y in 0 until S0) for (x in 0 until S0) {
                val yy = y + 0.5f; val xx = x + 0.5f
                val inHead = yy >= top && yy <= top + hh0 * H && abs(xx - c) <= (yy - top) / (hh0 * H) * hw * H / 2
                val inShaft = yy >= top + hh0 * H && yy <= top + H && abs(xx - c) <= sw * H / 2
                if (inHead || inShaft) up[y * S0 + x] = 1f
            }
            add('U', up)
            val l = FloatArray(S0 * S0); val r = FloatArray(S0 * S0)
            for (y in 0 until S0) for (x in 0 until S0) { l[y * S0 + x] = up[x * S0 + y]; r[y * S0 + (S0 - 1 - x)] = up[x * S0 + y] }
            add('L', l); add('R', r)
        }
        for (rr in floatArrayOf(0.38f, 0.45f)) {
            val o = FloatArray(S0 * S0)
            for (y in 0 until S0) for (x in 0 until S0) if (hypot(x + 0.5f - S0 / 2f, y + 0.5f - S0 / 2f) <= rr * S0) o[y * S0 + x] = 1f
            add('O', o)
        }
        out
    }
    private fun blur(a: FloatArray, w0: Int, h0: Int, sg: Float): FloatArray {
        val r = (3 * sg).toInt(); val k = FloatArray(2 * r + 1) { exp(-((it - r) * (it - r)) / (2 * sg * sg)) }; val ks = k.sum()
        val t = FloatArray(a.size); val o = FloatArray(a.size)
        for (y in 0 until h0) for (x in 0 until w0) { var s = 0f; for (i in -r..r) s += a[y * w0 + (x + i).coerceIn(0, w0 - 1)] * k[i + r]; t[y * w0 + x] = s / ks }
        for (y in 0 until h0) for (x in 0 until w0) { var s = 0f; for (i in -r..r) s += t[(y + i).coerceIn(0, h0 - 1) * w0 + x] * k[i + r]; o[y * w0 + x] = s / ks }
        return o
    }
    private fun norm(v: FloatArray): FloatArray? {
        val m = v.average().toFloat(); var ss = 0f; for (i in v.indices) { v[i] -= m; ss += v[i] * v[i] }
        val sd = sqrt(ss / v.size); if (sd < 1e-6f) return null
        for (i in v.indices) v[i] /= sd; return v
    }
    /** Hinh bong sang lon nhat trong hop den tren kenh mau: ('O'/'U'/'L'/'R', diem, chenh voi hinh thu 2). */
    private fun shape(b: IntArray, col: Char): Triple<Char, Float, Float>? {
        val bw = b[2] - b[0]; val bh = b[3] - b[1]
        val k = max(1, (48f / max(4, min(bw, bh))).roundToInt())
        val W = bw * k; val H = bh * k
        if (W < 8 || H < 8 || W * H > 120_000) return null
        val g = FloatArray(W * H); var mx = 0f
        for (j in 0 until H) for (i in 0 until W) { val v = max(0f, chanOf(rgbF(b[0] + (i + 0.5f) / k - 0.5f, b[1] + (j + 0.5f) / k - 0.5f), col)); g[j * W + i] = v; if (v > mx) mx = v }
        if (mx < 40f) return null
        val m = BooleanArray(W * H) { g[it] >= 0.45f * mx }
        val cc = comps(m, W, H); if (cc.isEmpty()) return null
        val c = cc.maxByOrNull { it[4] }!!
        val sz = (max(c[2], c[3]) * 1.25f).toInt() + 2; val cx = c[0] + c[2] / 2; val cy = c[1] + c[3] / 2
        val v = FloatArray(SH * SH); val f = sz.toFloat() / SH
        for (j in 0 until SH) for (i in 0 until SH) {
            var a = 0f; var n = 0
            for (y in (j * f).toInt() until max((j * f).toInt() + 1, ((j + 1) * f).toInt())) for (x in (i * f).toInt() until max((i * f).toInt() + 1, ((i + 1) * f).toInt())) {
                val px = cx - sz / 2 + x; val py = cy - sz / 2 + y
                a += if (px in 0 until W && py in 0 until H) g[py * W + px] else 0f; n++
            }
            v[j * SH + i] = a / max(1, n)
        }
        val vn = norm(v) ?: return null
        val best = HashMap<Char, Float>()
        for ((d, t) in shT) { var s = 0f; for (i in t.indices) s += t[i] * vn[i]; s /= t.size; if (s > (best[d] ?: -9f)) best[d] = s }
        val o = best.entries.sortedByDescending { it.value }
        if (o.size < 2) return null
        return Triple(o[0].key, o[0].value, o[0].value - o[1].value)
    }

    // ---------------- mau ----------------
    /** HSV kieu OpenCV: h 0..179, s 0..255, v 0..255. Tra ve h shl 16 | s shl 8 | v. */
    private fun hsv(c: Int): Int {
        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        val s = if (mx == 0) 0 else d * 255 / mx
        var hdeg = when { d == 0 -> 0f; mx == r -> 60f * (g - b) / d; mx == g -> 120f + 60f * (b - r) / d; else -> 240f + 60f * (r - g) / d }
        if (hdeg < 0) hdeg += 360f
        return ((hdeg / 2f).toInt().coerceIn(0, 179) shl 16) or (s shl 8) or mx
    }

    /** 'R' / 'Y' / 'G' / null theo diem sang + bao hoa. */
    private fun colOf(hv: Int, vmin: Int, smin: Int): Char? {
        val hh0 = hv shr 16; val s = (hv shr 8) and 255; val v = hv and 255
        if (v <= vmin || s <= smin) return null
        return when { hh0 < 12 || hh0 > 165 -> 'R'; hh0 < 35 -> 'Y'; hh0 in 45..96 -> 'G'; else -> null }
    }

    // Narrow veto: approximately circular red sign with a bright neutral
    // horizontal stripe and red regions above/below. Never veto on color alone.
    private fun noEntryPattern(b:IntArray):Boolean {
        val bw=b[2]-b[0]; val bh=b[3]-b[1]
        if(bw<10 || bh<10 || bw<0.70f*bh || bw>1.40f*bh) return false
        fun band(y0:Float,y1:Float,white:Boolean):Float {
            var hits=0; var count=0
            for(y in (b[1]+bh*y0).toInt() until (b[1]+bh*y1).toInt())
                for(x in (b[0]+bw*0.20f).toInt() until (b[0]+bw*0.80f).toInt()) {
                    val c=rgb(x,y); val r=(c shr 16) and 255; val g=(c shr 8) and 255; val bl=c and 255
                    val ok=if(white) minOf(r,g,bl)>=160 && maxOf(r,g,bl)-minOf(r,g,bl)<=35
                           else r>=135 && r-g>=35 && r-bl>=35
                    if(ok) hits++; count++
                }
            return if(count>0) hits.toFloat()/count else 0f
        }
        return band(0.42f,0.58f,true)>=0.65f &&
            band(0.20f,0.35f,false)>=0.55f && band(0.65f,0.80f,false)>=0.55f
    }

    private fun lampColor(b: IntArray, night: Boolean = false, conf: Float = 0f): Char? {
        var r = 0; var y = 0; var g = 0; var bright = 0; var dark = 0; var n = 0; var vmax = 0
        for (yy in b[1] until b[3]) for (xx in b[0] until b[2]) {
            val hv = hsv(rgb(xx, yy)); n++
            val v = hv and 255
            if (v > 150) bright++; if (v < 90) dark++; if (v > vmax) vmax = v
            when (colOf(hv, 150, 90)) { 'R' -> r++; 'Y' -> y++; 'G' -> g++; else -> {} }
        }
        // Hybrid: recover saturated colored halo around a white LED core.
        // Only for a strong detector box, require bright core and dominant chroma.
        if (conf >= 0.40f && vmax >= (if(night) 210 else 190) && bright >= n * 0.05f) {
            var rr=0; var gg=0; var yy0=0
            for (py in b[1] until b[3]) for (px in b[0] until b[2]) {
                val c=rgb(px,py); val cr=(c shr 16) and 255; val cg=(c shr 8) and 255; val cb=c and 255
                if (maxOf(cr,cg,cb)<150) continue
                when {
                    cr-cg>=30 && cr-cb>=35 -> rr++
                    cg-cr>=25 && cg-cb>=15 -> gg++
                    cr-cb>=40 && cg-cb>=30 && abs(cr-cg)<35 -> yy0++
                }
            }
            val peak=maxOf(rr,gg,yy0)
            if (peak>=maxOf(6,(n*0.15f).toInt()) && peak>=2*(rr+gg+yy0-peak)) {
                if(rr==peak) r=maxOf(r,rr)
                if(gg==peak) g=maxOf(g,gg)
                if(yy0==peak) y=maxOf(y,yy0)
            }
        }
        val best = maxOf(r, y, g)
        if (best < 3 || n == 0) return null
        val col = if (best == r) 'R' else if (best == g) 'G' else 'Y'
        // den duong / den pha / troi sang: khong co vo toi hoac vung sang qua lon
        // 3/12 (video dem 19:30): den do/xanh dem nhoe tran ca hop (YOLO bat sat quang) -> luat chong den duong loai het, app
        // khong thay den nao. Dem + do/xanh + YOLO >= 0,35 + mau phu >= 30% hop: nhan (den duong la trang/cam, khong lot).
        val bloom = night && conf >= 0.45f && best >= 0.15f * n && best >= 3 * (r+y+g-best)
        // Daylight/backlight: retain strong detector boxes with a dominant
        // colored region even when the housing is not dark. Keep normal
        // confirmation thresholds; never promote a blob by itself.
        val daylight = !night && conf>=0.40f && vmax>=200 &&
            best>=maxOf(5,(n*0.12f).toInt()) && best>=3*(r+y+g-best)
        if (!bloom && !daylight && (bright > 0.45f * n || dark < 0.25f * n || best > 0.4f * n)) return null
        // 24/11 (mo vung quet xuong 62%): bien bao vien do, co do, cua so... bi bat thanh den. Den LED dang sang luon chay ~255;
        // vat sang do ngoai troi chi 200-238 (do tren 7 clip 70mai)
        if (vmax < VMAX && !(bloom && vmax >= 210) && !daylight) return null
        return col
    }

    // ---------------- mui ten ----------------
    /**
     * Mui ten sang trong hop den (24/11: nga tu den tron DO + mui ten XANH di thang, app chi bao DO).
     * Loi sang (V >= 80% sang nhat) -> dong khe -> thanh phan khong dac (dien tich/khung < 0,62: bong tron chay trang bi loai)
     * nam trong vo toi. Huong: dau mui ten (chu V) rong hon than: tren rong hon duoi = di thang; trai cao hon phai = re trai...
     * Mau: vien quanh loi. Den VN tich hop mui ten xanh tren nen bong do sang: camera chay loi mui ten thanh trang, vien do
     * -> loi trang + dia quanh phan lon do sang thi mui ten la XANH (anh Kevin 24/11 ra dung 'U' xanh).
     */
    private fun arrow(b: IntArray): Pair<Char, Char?>? {
        val bw = b[2] - b[0]; val bh = b[3] - b[1]
        val X0 = max(0, (b[0] - 0.1f * bw).toInt()); val Y0 = max(0, (b[1] - 0.1f * bh).toInt())
        val X1 = min(w, (b[2] + 0.1f * bw).toInt()); val Y1 = min(hh, (b[3] + 0.1f * bh).toInt())
        val k = max(1, (40f / max(8, min(bw, bh))).roundToInt())
        val W = (X1 - X0) * k; val H = (Y1 - Y0) * k
        if (W < 8 || H < 8 || W * H > 120_000) return null
        val hA = IntArray(W * H); val sA = IntArray(W * H); val vA2 = IntArray(W * H)
        var vmax = 0
        for (j in 0 until H) for (i in 0 until W) {
            val hv = hsv(rgbF(X0 + (i + 0.5f) / k - 0.5f, Y0 + (j + 0.5f) / k - 0.5f)); val p = j * W + i
            hA[p] = hv shr 16; sA[p] = (hv shr 8) and 255; vA2[p] = hv and 255; if (vA2[p] > vmax) vmax = vA2[p]
        }
        if (vmax < 150) return null
        val th = max(170f, 0.8f * vmax)
        var core = BooleanArray(W * H) { vA2[it] >= th }
        val kc = max(3, (0.12f * min(bw, bh) * k).toInt() or 1)
        core = ero(dil(core, W, H, kc / 2), W, H, kc / 2)
        val lab = IntArray(W * H); val cc = comps(core, W, H, lab)
        var best: Pair<Char, Char?>? = null; var bestA = 0
        for ((idx, c) in cc.withIndex()) {
            val cx = c[0]; val cy = c[1]; val cw = c[2]; val ch = c[3]; val a = c[4]
            if (a < 10 || max(cw, ch) < 6) continue
            if (a.toFloat() / (cw * ch) > 0.62f) continue   // bong tron / khoi dac
            val id = idx + 1
            fun on(i: Int, j: Int) = lab[(cy + j) * W + cx + i] == id
            val t = max(1, (0.35f * ch).toInt()); val l = max(1, (0.35f * cw).toInt())
            var wTop = 0; var wBot = 0; var hL = 0; var hR = 0
            for (i in 0 until cw) { if ((0 until t).any { on(i, it) }) wTop++; if ((ch - t until ch).any { on(i, it) }) wBot++ }
            for (j in 0 until ch) { if ((0 until l).any { on(it, j) }) hL++; if ((cw - l until cw).any { on(it, j) }) hR++ }
            val d = when {
                ch >= 0.8f * cw && wTop >= 1.5f * max(1, wBot) -> 'U'
                cw >= 0.8f * ch && hL >= 1.5f * max(1, hR) -> 'L'
                cw >= 0.8f * ch && hR >= 1.5f * max(1, hL) -> 'R'
                else -> null
            } ?: continue
            val mm = BooleanArray(W * H) { lab[it] == id }
            val d1 = dil(mm, W, H, k + 1); val d15 = dil(mm, W, H, (3 * k + 3) / 2); val d3 = dil(mm, W, H, 3 * k + 2); val d25 = dil(mm, W, H, (5 * k + 5) / 2)
            // phai nam trong vo toi
            var fs = 0L; var fn = 0
            for (p in mm.indices) if (d3[p] && !d15[p]) { fs += vA2[p]; fn++ }
            if (fn > 0 && fs / fn > 110) continue
            // mau vien + loi
            var nr = 0; var ny = 0; var ng = 0; var nok = 0
            for (p in mm.indices) if (d1[p] && sA[p] > 70 && vA2[p] > 80) {
                nok++; val hh0 = hA[p]
                when { hh0 < 12 || hh0 > 165 -> nr++; hh0 < 35 -> ny++; hh0 in 45..96 -> ng++ }
            }
            val mx = maxOf(nr, ny, ng)
            var col: Char? = if (mx >= max(4, (0.25f * nok).toInt())) (if (mx == ng) 'G' else if (mx == nr) 'R' else 'Y') else null
            if (col == 'R') {
                var dn = 0; var dr = 0; var cs = 0L; var cn = 0
                for (p in mm.indices) if (mm[p]) { cs += sA[p]; cn++ }
                val dIn = dil(mm, W, H, (k + 2) / 2)
                for (p in mm.indices) if (d25[p] && !dIn[p]) { dn++; val hh0 = hA[p]; if (sA[p] > 70 && vA2[p] > 70 && (hh0 < 12 || hh0 > 165)) dr++ }
                if (dn > 0 && dr > 0.45f * dn && cn > 0 && cs / cn < 70) col = 'G'
            }
            if (a > bestA) { bestA = a; best = d to col }
        }
        return best
    }

    // ---------------- bang dem giay ----------------
    class Cd(val v: Int, val box: IntArray)

    /** inner=true: doc ngay trong hop (YOLO bat nham bang dem thanh den); false: tim ben phai / trai / duoi hop den. */
    private fun countdown(b: IntArray, col: Char, inner: Boolean): Cd? {
        val bw = b[2] - b[0]; val bh = b[3] - b[1]
        val sides = if (inner) "I" else "RLB"
        for (side in sides) {
            var s = min(bw, bh).toFloat()
            val r = when (side) {
                'R' -> floatArrayOf(b[2].toFloat(), b[2] + 3 * s, b[1] - 0.5f * s, b[3] + 0.5f * s)
                'L' -> floatArrayOf(b[0] - 3 * s, b[0].toFloat(), b[1] - 0.5f * s, b[3] + 0.5f * s)
                'B' -> floatArrayOf(b[0] - 0.5f * s, b[2] + 0.5f * s, b[3].toFloat(), b[3] + 2.5f * s)
                else -> { s = bh.toFloat(); floatArrayOf(b[0] - 0.15f * bw, b[2] + 0.15f * bw, b[1] - 0.15f * bh, b[3] + 0.15f * bh) }
            }
            val rx0 = max(0, r[0].toInt()); val rx1 = min(w, r[1].toInt()); val ry0 = max(0, r[2].toInt()); val ry1 = min(hh, r[3].toInt())
            if (rx1 - rx0 < 4 || ry1 - ry0 < 4) continue
            for (k in intArrayOf(max(2, (72f / max(8f, s)).roundToInt()), max(1, (48f / max(8f, s)).roundToInt()))) {
                val c = cd1(rx0, ry0, rx1, ry1, k, col, s) ?: continue
                return Cd(c.first, intArrayOf(rx0 + c.second[0] / k, ry0 + c.second[1] / k, rx0 + c.second[2] / k, ry0 + c.second[3] / k))
            }
        }
        return null
    }

    private fun cd1(rx0: Int, ry0: Int, rx1: Int, ry1: Int, k: Int, col: Char, s: Float): Pair<Int, IntArray>? {
        val W = (rx1 - rx0) * k; val H = (ry1 - ry0) * k
        if (W * H > 160_000) return null
        val vv = IntArray(W * H); val m = BooleanArray(W * H); val chan = FloatArray(W * H)
        for (j in 0 until H) for (i in 0 until W) {
            val c = rgbF(rx0 + (i + 0.5f) / k - 0.5f, ry0 + (j + 0.5f) / k - 0.5f); val hv = hsv(c)
            vv[j * W + i] = hv and 255; m[j * W + i] = colOf(hv, 95, 60) == col; chan[j * W + i] = chanOf(c, col)
        }
        // 24/11 (log 07:07: so do hay doc thanh 8/88): quang LED do lam sang ca doan tat -> chi giu net >= 60% do sang net sang nhat
        val vs = ArrayList<Int>(); for (p in m.indices) if (m[p]) vs += vv[p]
        if (vs.size >= 8) { vs.sort(); val vref = vs[(vs.size * 0.95f).toInt().coerceAtMost(vs.size - 1)]; for (p in m.indices) if (m[p] && vv[p] < 0.6f * vref) m[p] = false }
        val mc = close3(m, W, H)
        val cc = comps(mc, W, H).filter { it[4] >= 6 }
        if (cc.isEmpty()) return null
        val anc = cc.maxByOrNull { it[3] }!!; val hmax = anc[3]
        if (hmax < 0.35f * s * k || hmax > 2.2f * s * k) return null
        val ay0 = anc[1]; val ay1 = anc[1] + anc[3]; val acx = anc[0] + anc[2] / 2f
        val tall = cc.filter { c -> min(ay1, c[1] + c[3]) - max(ay0, c[1]) > 0.3f * min(hmax, c[3]) && abs(c[0] + c[2] / 2f - acx) < 1.3f * hmax && c[3] <= 1.15f * hmax }
        val X0 = tall.minOf { it[0] }; val Y0 = tall.minOf { it[1] }; val X1 = tall.maxOf { it[0] + it[2] }; val Y1 = tall.maxOf { it[1] + it[3] }
        val dw = X1 - X0; val dh = Y1 - Y0
        if (dw < 2 || dh < 7) return null
        // 24/11 (0.1.138 "dem sai den du thoang"): bang dem xa / nho, chu so < 9,5 px khung doc ra rac (log: 6, 1, 9, 74 lan lon)
        // -> khong doc (the den chi hien mau). Test06: 8,7 px doc nham 72, tu 10 px doc dung 31.
        if (dh < MIN_DH * k) return null
        // vo hop den cua bang dem -> diem chia doi (2 o chu so co dinh)
        val dark = BooleanArray(W * H) { vv[it] < 90 || mc[it] }
        val kk = max(3, (0.35f * dh).toInt())
        val dOpen = open(dark, W, H, kk)
        val lab = IntArray(W * H); val dcs = comps(dOpen, W, H, lab)
        val L = lab[((Y0 + Y1) / 2) * W + (X0 + X1) / 2]
        var hx = -1f
        if (L > 0) {
            val d = dcs[L - 1]
            if (d[2] >= 0.9f * d[3] && d[2] <= 2.4f * d[3] && d[3] >= 0.9f * dh && d[3] <= 2f * dh && d[0] <= X0 + 2 && d[0] + d[2] >= X1 - 2) hx = d[0] + d[2] / 2f - X0
        }
        if (hx < 0) {
            // khong tach duoc vo: chi nhan neu nen quanh chu so toi
            val g = max(1, dh / 6); var sum = 0L; var n = 0
            for (j in max(0, Y0 - g) until min(H, Y1 + g)) for (i in max(0, X0 - g) until min(W, X1 + g)) {
                if (j in Y0 until Y1 && i in X0 until X1) continue
                if (near(mc, W, H, i, j)) continue
                sum += vv[j * W + i]; n++
            }
            if (n == 0 || sum / n > 110) return null
        }
        // 24/11 ("o den 70 bat co 7"): so khop ca so 0..99 tren kenh mau -> 7 va 0 dinh nhau vi nhoe van doc dung
        run {
            val px = max(1, (0.15f * dh).toInt()); val py = max(1, (0.04f * dh).toInt())
            val sx0 = max(0, X0 - px); val sx1 = min(W, X1 + px); val sy0 = max(0, Y0 - py); val sy1 = min(H, Y1 + py)
            val sw = sx1 - sx0; val sh = sy1 - sy0
            val sub = FloatArray(sw * sh) { max(0f, chan[(sy0 + it / sw) * W + sx0 + it % sw]) }
            Seg7T.sure(sub, sw, sh)?.let { return it to intArrayOf(X0, Y0, X1, Y1) }
        }
        val sp = when {
            hx > 0.2f * dw && hx < 0.95f * dw -> hx.roundToInt()
            hx < 0 && dw > 0.95f * dh -> { // khe it diem nhat o 30..70%
                var best = -1; var bv = Int.MAX_VALUE
                for (i in (0.3f * dw).toInt()..(0.7f * dw).toInt()) { var c = 0; for (j in Y0 until Y1) if (mc[j * W + X0 + i]) c++; if (c < bv) { bv = c; best = i } }
                best
            }
            else -> -1
        }
        val parts = if (sp > 0) listOf(X0 to X0 + sp, X0 + sp to X1) else listOf(X0 to X1)
        // 24/11 ("den nguoi ta may chuc giay ma" app chi ra 1 so): so do 70mai nhoe/quang dinh 2 chu so -> doc tung o theo do sang
        // tuong doi tren kenh mau (doan sang hon doan tat), khong phu thuoc nguong mat na; khong duoc moi doc mat na 7 doan
        run {
            val vs2 = parts.map { (a0, a1) -> read7v(chan, W, a0, Y0, a1 - a0, dh) }
            if (vs2.isNotEmpty() && vs2.all { it != null }) return vs2.joinToString("").toInt() to intArrayOf(X0, Y0, X1, Y1)
        }
        val digs = ArrayList<Int>()
        for ((a0, a1) in parts) {
            var c0 = -1; var c1 = -1
            for (i in a0 until a1) { var any = false; for (j in Y0 until Y1) if (mc[j * W + i]) { any = true; break }; if (any) { if (c0 < 0) c0 = i; c1 = i } }
            if (c0 < 0) continue
            val qw = c1 - c0 + 1
            var on = 0; for (j in Y0 until Y1) for (i in c0..c1) if (mc[j * W + i]) on++
            if (qw > 0.38f * dh && on > 0.72f * qw * dh) return null   // khoi dac (quang sang) khong phai 7 doan
            digs += read7(mc, W, c0, Y0, qw, dh) ?: return null
        }
        if (digs.isEmpty()) return null
        return digs.joinToString("").toInt() to intArrayOf(X0, Y0, X1, Y1)
    }

    /** Kenh "do sang theo mau den": do = R - (G+B)/2, xanh = G - R/2, vang = (R+G)/2 - B. */
    private fun chanOf(c: Int, col: Char): Float {
        val r = ((c shr 16) and 255).toFloat(); val g = ((c shr 8) and 255).toFloat(); val b = (c and 255).toFloat()
        return when (col) { 'R' -> r - 0.5f * (g + b); 'G' -> g - 0.5f * r; else -> 0.5f * (r + g) - b }
    }

    /**
     * Doc 1 chu so trong o (x0, y0, W, H) cua anh muc xam g (rong gw) bang do sang TUONG DOI cua 7 dai doan:
     * doan > trung diem (sang nhat + toi nhat)/2 la sang. Chiu duoc quang LED (doan tat cung sang len nhung van toi hon).
     * Sai dung 1 doan thi lay chu so gan nhat neu duy nhat.
     */
    private fun read7v(g: FloatArray, gw: Int, x0: Int, y0: Int, W: Int, H: Int): Int? {
        if (H < 7 || W < 3) return null
        var mn = Float.MAX_VALUE; var mx = -Float.MAX_VALUE
        for (j in 0 until H) for (i in 0 until W) { val v = g[(y0 + j) * gw + x0 + i]; if (v < mn) mn = v; if (v > mx) mx = v }
        if (mx - mn < 20f) return null
        val t = mn + 0.5f * (mx - mn)
        var xa = W; var xb = -1; var ya = H; var yb = -1
        for (j in 0 until H) for (i in 0 until W) if (g[(y0 + j) * gw + x0 + i] > t) { if (i < xa) xa = i; if (i > xb) xb = i; if (j < ya) ya = j; if (j > yb) yb = j }
        if (xb < 0) return null
        val w = xb - xa + 1; val h = yb - ya + 1
        if (h < 0.5f * H) return null
        if (w < 0.38f * h) return 1
        fun band(cx: Float, cy: Float, rx: Float, ry: Float): Float {
            val r0 = max(0, ((cy - ry) * h).toInt()); val r1 = min(h, ((cy + ry) * h).toInt() + 1)
            val c0 = max(0, ((cx - rx) * w).toInt()); val c1 = min(w, ((cx + rx) * w).toInt() + 1)
            var s = 0f; var n = 0
            for (j in r0 until r1) for (i in c0 until c1) { s += g[(y0 + ya + j) * gw + x0 + xa + i]; n++ }
            return if (n > 0) s / n else 0f
        }
        val m = floatArrayOf(band(.5f, .08f, .25f, .08f), band(.85f, .28f, .13f, .13f), band(.85f, .72f, .13f, .13f), band(.5f, .92f, .25f, .08f),
            band(.15f, .72f, .13f, .13f), band(.15f, .28f, .13f, .13f), band(.5f, .5f, .25f, .08f))
        val lo = m.minOrNull()!!; val hi = m.maxOrNull()!!
        if (hi - lo < 15f) return null
        val th = (lo + hi) / 2; var bits = 0
        for (i in 0 until 7) if (m[i] > th) bits = bits or (1 shl i)
        DIG[bits]?.let { return it }
        val near = DIG.entries.map { Integer.bitCount(bits xor it.key) to it.value }.sortedBy { it.first }
        return if (near[0].first == 1 && near[1].first > 1) near[0].second else null
    }

    /** YOLO bat chinh vo bang dem thanh "den": chia doi hop (2 o co dinh), doc tung o theo do sang tuong doi. */
    private fun readBox(b: IntArray, col: Char): Int? {
        val bw = b[2] - b[0]; val bh = b[3] - b[1]
        val k = max(1, (64f / max(8, bh)).roundToInt())
        if (bh * 0.7f < MIN_DH) return null   // chu so ~70% chieu cao vo bang dem
        val W = bw * k; val H = bh * k
        if (W < 8 || H < 8 || W * H > 120_000) return null
        val g = FloatArray(W * H)
        for (j in 0 until H) for (i in 0 until W) g[j * W + i] = chanOf(rgbF(b[0] + (i + 0.5f) / k - 0.5f, b[1] + (j + 0.5f) / k - 0.5f), col)
        Seg7T.sure(FloatArray(W * H) { max(0f, g[it]) }, W, H)?.let { return it }
        val a = read7v(g, W, 0, 0, W / 2, H); val c = read7v(g, W, W / 2, 0, W - W / 2, H) ?: return null
        return if (a != null) a * 10 + c else c
    }

    /** Doc 1 chu so 7 doan trong o (x0, y0, W, H) cua mat na m (rong mw): dai quet ngang a, g, d; doc f, b, e, c. */
    private fun read7(m: BooleanArray, mw: Int, x0: Int, y0: Int, W: Int, H: Int): Int? {
        if (H < 7) return null
        if (W < 0.38f * H) return 1
        fun px(i: Int, j: Int) = m[(y0 + j) * mw + x0 + i]
        fun hband(fy: Float): Boolean {
            val r0 = max(0, ((fy - 0.13f) * H).toInt()); val r1 = min(H, ((fy + 0.13f) * H).toInt() + 1)
            val c0 = (0.25f * W).toInt(); val c1 = min(W, (0.75f * W).toInt() + 1)
            if (r1 <= r0 || c1 <= c0) return false
            var hit = 0; for (i in c0 until c1) { for (j in r0 until r1) if (px(i, j)) { hit++; break } }
            return hit > 0.5f * (c1 - c0)
        }
        fun vband(fx: Float, top: Boolean): Boolean {
            val c0 = max(0, ((fx - 0.2f) * W).toInt()); val c1 = min(W, ((fx + 0.2f) * W).toInt() + 1)
            val r0 = if (top) (0.15f * H).toInt() else (0.58f * H).toInt(); val r1 = if (top) (0.42f * H).toInt() + 1 else (0.85f * H).toInt() + 1
            if (r1 <= r0 || c1 <= c0) return false
            var hit = 0; for (j in r0 until min(H, r1)) { for (i in c0 until c1) if (px(i, j)) { hit++; break } }
            return hit > 0.5f * (min(H, r1) - r0)
        }
        val seg = booleanArrayOf(hband(0.08f), vband(0.88f, true), vband(0.88f, false), hband(0.92f), vband(0.12f, false), vband(0.12f, true), hband(0.5f))
        var bits = 0; for (i in 0 until 7) if (seg[i]) bits = bits or (1 shl i)
        return DIG[bits]
    }

    // ---------------- anh nhi phan ----------------
    private fun near(m: BooleanArray, w0: Int, h0: Int, i: Int, j: Int): Boolean {
        for (dj in -1..1) for (di in -1..1) { val x = i + di; val y = j + dj; if (x in 0 until w0 && y in 0 until h0 && m[y * w0 + x]) return true }
        return false
    }
    private fun dil(m: BooleanArray, w0: Int, h0: Int, r: Int): BooleanArray {   // vuong (2r+1), tach 2 chieu
        val t = BooleanArray(m.size); val o = BooleanArray(m.size)
        for (j in 0 until h0) for (i in 0 until w0) { var v = false; for (d in -r..r) { val x = i + d; if (x in 0 until w0 && m[j * w0 + x]) { v = true; break } }; t[j * w0 + i] = v }
        for (j in 0 until h0) for (i in 0 until w0) { var v = false; for (d in -r..r) { val y = j + d; if (y in 0 until h0 && t[y * w0 + i]) { v = true; break } }; o[j * w0 + i] = v }
        return o
    }
    private fun ero(m: BooleanArray, w0: Int, h0: Int, r: Int): BooleanArray {
        val inv = BooleanArray(m.size) { !m[it] }; val d = dil(inv, w0, h0, r); return BooleanArray(m.size) { !d[it] }
    }
    private fun close3(m: BooleanArray, w0: Int, h0: Int) = ero(dil(m, w0, h0, 1), w0, h0, 1)
    private fun open(m: BooleanArray, w0: Int, h0: Int, k: Int): BooleanArray { val r = max(1, k / 2); return dil(ero(m, w0, h0, r), w0, h0, r) }

    /** Thanh phan lien thong (4 lan can): moi phan tu [x, y, w, h, so diem]; lab (neu co) = chi so + 1. */
    private fun comps(m: BooleanArray, w0: Int, h0: Int, lab: IntArray = IntArray(m.size)): List<IntArray> {
        val out = ArrayList<IntArray>(); val q = IntArray(m.size)
        for (p0 in m.indices) {
            if (!m[p0] || lab[p0] != 0) continue
            val id = out.size + 1; var qh = 0; var qt = 0; q[qt++] = p0; lab[p0] = id
            var xa = w0; var ya = h0; var xb = -1; var yb = -1; var n = 0
            while (qh < qt) {
                val p = q[qh++]; val x = p % w0; val y = p / w0; n++
                if (x < xa) xa = x; if (x > xb) xb = x; if (y < ya) ya = y; if (y > yb) yb = y
                if (x > 0 && m[p - 1] && lab[p - 1] == 0) { lab[p - 1] = id; q[qt++] = p - 1 }
                if (x < w0 - 1 && m[p + 1] && lab[p + 1] == 0) { lab[p + 1] = id; q[qt++] = p + 1 }
                if (y > 0 && m[p - w0] && lab[p - w0] == 0) { lab[p - w0] = id; q[qt++] = p - w0 }
                if (y < h0 - 1 && m[p + w0] && lab[p + w0] == 0) { lab[p + w0] = id; q[qt++] = p + w0 }
            }
            out += intArrayOf(xa, ya, xb - xa + 1, yb - ya + 1, n)
        }
        return out
    }

    private fun inside(b: IntArray, o: IntArray, th: Float): Boolean {
        val ix = max(0, min(b[2], o[2]) - max(b[0], o[0])); val iy = max(0, min(b[3], o[3]) - max(b[1], o[1]))
        return ix * iy > th * max(1, (b[2] - b[0]) * (b[3] - b[1]))
    }
    private fun iou(a: FloatArray, b: FloatArray): Float {
        val ix = max(0f, min(a[2], b[2]) - max(a[0], b[0])); val iy = max(0f, min(a[3], b[3]) - max(a[1], b[1]))
        val i = ix * iy; val u = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - i
        return if (u > 0) i / u else 0f
    }

    fun release() { h.post { try { sess?.close() } catch (_: Exception) {}; sess = null; th.quitSafely() } }

    /**
     * Bo loc thoi gian (luong main): mau moi phai khop 2 lan quet lien moi doi; so giay tu dem lui theo dong ho,
     * so doc moi chi nhan khi khop du doan +-2 s, hoac 2 lan doc lien nhau tu khop nhau. Mat den > 3 s -> xoa.
     */
    class Track {
        var col: Char? = null; private set
        private var cand: Char? = null; private var candN = 0
        private var sec = -1; private var secAt = 0L
        private var pendV = -1; private var pendAt = 0L
        private var countReads = 0
        private var countStart = 0L
        private var countStartV = -1
        var seenAt = 0L; private set
        var lamps: List<Lamp> = emptyList(); private set
        /** Thoi diem doi mau gan nhat (de keu "den xanh roi" khi R -> G). */
        var changedAt = 0L; private set
        var prevCol: Char? = null; private set

        /** Moi mau: [luc bat dau xuat hien lien tuc, lan cuoi thay]. Mat > 2,5 s thi tinh lai tu dau. */
        private val streak = HashMap<Char, LongArray>()
        /** Mau duoc chon o lan quet vua roi (de ghi log). */
        var want: Char? = null; private set

        /** Mui ten xanh: huong -> [lan dau, lan cuoi, so lan]. [go] = huong duoc di da khop >= 2 lan quet, moi nhat <= 2,5 s. */
        private val goSeen = HashMap<Char, LongArray>()
        var go: String = ""; private set

        private var mainBox: FloatArray? = null
        // Geometry-first multi-object association. Low-score detections can
        // maintain an existing track but cannot create a new one.
        private data class Node(val id: Int, var box: FloatArray, var at: Long, var hits: Int, val arrow: Char?, var col: Char? = null)
        private val nodes=ArrayList<Node>()
        private var nextId=1
        private var mainId: Int?=null
        private var pendingId: Int?=null
        private var lastObservation=0L
        private fun assoc(n: Node,l: Lamp): Float {
            val a=n.box
            val aw=a[2]-a[0]; val ah=a[3]-a[1]
            val bw=l.x2-l.x1; val bh=l.y2-l.y1
            if(aw<=0f || ah<=0f || bw<=0f || bh<=0f) return 0f
            val i=boxIou(a,l)
            val ddx=abs((a[0]+a[2]-l.x1-l.x2)*0.5f); val ddy=abs((a[1]+a[3]-l.y1-l.y2)*0.5f)
            val dx=ddx/max(aw,bw)
            val dy=ddy/max(ah,bh)
            // 05/12 (log 0.1.197): den xa nho (1-2% khung) lon dan va troi 2-3 be ngang hop giua 2 lan quet (~1 s khi nong)
            // -> moi lan quet thanh ID moi, khong bao gio du 2-3 lan khop. Cho phep lon gap ~2,5 lan va troi xa hon,
            // nhung nhanh noi long nay chi ghep khi CUNG MAU (2 cum den canh nhau khac mau khong bi nhap).
            val rw=min(aw,bw)/max(aw,bw); val rh=min(ah,bh)/max(ah,bh)
            if(rw>=0.5f && rh>=0.5f) {
                if(i>=0.25f) return i+0.5f
                if(dx<=0.55f && dy<=0.45f) return 0.3f
            }
            if(n.col!=null && n.col==l.col && rw>=0.4f && rh>=0.4f &&
                ddx<=max(2.5f*max(aw,bw),0.04f) && ddy<=max(1.5f*max(ah,bh),0.03f)) return 0.15f
            return 0f
        }
        private fun associate(ls: List<Lamp>, now: Long): Map<Lamp,Node> {
            nodes.removeAll { now-it.at>3000L }
            val out=HashMap<Lamp,Node>(); val used=HashSet<Int>()
            for(l in ls.sortedByDescending { it.conf }) {
                val n=nodes.filter { it.id !in used && it.arrow==l.arrow && assoc(it,l)>0f }
                    .maxByOrNull { assoc(it,l) }
                val box=floatArrayOf(l.x1,l.y1,l.x2,l.y2)
                if(n!=null) { n.box=box; n.at=now; n.hits++; n.col=l.col; used.add(n.id); out[l]=n }
                else if(l.conf>=0.35f) { val nn=Node(nextId++,box,now,1,l.arrow,l.col); nodes.add(nn); used.add(nn.id); out[l]=nn }
            }
            return out
        }
        var trackInfo: String=""; private set
        /** Giu the den bao lau khi mat dau (ms). AdasService dat 6 s khi xe dung cho den (quet hut 1-2 lan khong tat the). */
        @Volatile var holdMs = 3000L
        private var candAt = 0L
        private var seenPrev = 0L
        private fun boxIou(a: FloatArray, l: Lamp): Float {
            val ix = max(0f, min(a[2], l.x2) - max(a[0], l.x1)); val iy = max(0f, min(a[3], l.y2) - max(a[1], l.y1)); val i = ix * iy
            val u = (a[2] - a[0]) * (a[3] - a[1]) + (l.x2 - l.x1) * (l.y2 - l.y1) - i
            return if (u > 0) i / u else 0f
        }

        fun update(r: Res, now: Long) {
            // Lock to the previously observed physical lamp rather than the newest color.
            // Arrow direction alone is not sufficient evidence of the ego lane.
            // Confirm observed arrow directions twice; display only, not permission to proceed.
            val observed = r.lamps.filter { it.arrow != null && it.arrowCol == 'G' && it.conf >= 0.35f }.mapNotNull { it.arrow }.toSet()
            goSeen.keys.retainAll(observed)
            for(d in observed) { val prev=goSeen[d]; goSeen[d]=longArrayOf(now,now,if(prev!=null && now-prev[1]<1800L) prev[2]+1 else 1) }
            go=goSeen.filterValues { it[2]>=2 }.keys.sorted().joinToString("")
            lamps = r.lamps
            val ids=associate(r.lamps,now)
            if(mainId!=null && nodes.none { it.id==mainId }) {
                mainId=null; mainBox=null; col=null; cand=null; candN=0; pendingId=null; resetCount()
            }
            val candidate = if(mainId!=null) {
                r.lamps.filter { it.arrow==null && ids[it]?.id==mainId && it.conf>=0.25f }
                    .maxByOrNull { it.conf }
            } else {
                r.lamps.filter { it.arrow==null && it.col==r.col && it.conf>=0.35f && ids[it]!=null }
                    .maxByOrNull { (it.x2-it.x1)*(it.y2-it.y1)*it.conf }
            }
            trackInfo="tracks="+nodes.size+" main="+(mainId ?: "-")+" candidate="+(candidate?.let { ids[it]?.id } ?: "-")
            if(candidate==null) {
                // 05/12: quet ~1 s/lan khi nong -> hut 1 lan quet (khoang 2 s) chua xoa dem xac nhan
                if(now-lastObservation>2000L) { cand=null; candN=0; pendingId=null }; want=null; resetCount()
                // Never keep a stale green through an occlusion.
                if(now-seenAt>minOf(holdMs, if(col=='G') 700L else 2200L)) col=null
                return
            }
            val id=ids[candidate]?.id ?: return
            if(pendingId!=id || now-lastObservation>2500L) { cand=null; candN=0 }
            pendingId=id; lastObservation=now
            val w = candidate.col
            want = w
            if (w != col) {
                if (cand == w && now - candAt < 2500) candN++ else { cand = w; candN = 1 }
                candAt = now
                // 06/12 (Kevin: doi mau hien cham ~3 s): CUNG cot den dang theo (mainId) doi mau dung chu ky
                // (R->G, G->Y, Y->R, G->R) va du tin cay -> nhan ngay 1 lan thay. Den MOI van can 2-3 lan chong bao nham.
                val sameLamp = mainId != null && id == mainId && col != null
                val cycle = (col == 'R' && w == 'G') || (col == 'G' && (w == 'Y' || w == 'R')) || (col == 'Y' && (w == 'R' || w == 'G'))
                val need = if (sameLamp && cycle && candidate.conf >= (if (r.night) 0.45f else 0.40f)) 1
                    else if (w == 'G' || (r.night && w == 'Y')) 3 else 2
                // dang cho xac nhan: giu mau cu (khong nhay "--"), tru xanh cu -> khong bao gio giu xanh da het
                if (candN < need) { if(col=='G' && w!='G') col=null; resetCount(); return }
                prevCol = col; col = w; changedAt = now; resetCount()
                cand = null; candN = 0
            } else { cand = null; candN = 0 }
            seenAt = now
            mainId=id
            mainBox = floatArrayOf(candidate.x1, candidate.y1, candidate.x2, candidate.y2)
            seenPrev = now
            // 12/12 (#38): lan quet nhanh chi do mau, khong doc so -> KHONG dung vao bo xac nhan dem giay
            if (r.quick) return
            // Color is independent of OCR. Require a sufficiently large, associated LED
            // region and three consistent observations spanning a real decrement.
            val v = candidate.sec
            if(r.night || v==null || candidate.conf<0.50f || candidate.cy2-candidate.cy1<0.022f || candidate.cx2-candidate.cx1<0.012f) {
                resetCount(); return
            }
            val pred=cur(now)
            if(pred!=null && abs(pred-v)>1) resetCount()
            val elapsed=(now-pendAt)/1000f
            val delta=pendV-v
            val coherent=pendV>=0 && elapsed<=1.8f && delta>=0 &&
                abs(delta-elapsed)<=0.85f && !(elapsed>=0.9f && delta==0)
            if(!coherent) {
                resetCount(); countReads=1; countStart=now; countStartV=v
            } else countReads++
            pendV=v; pendAt=now
            val total=(now-countStart)/1000f
            if(countReads>=3 && total>=0.8f && countStartV-v>=1 && abs((countStartV-v)-total)<=1f) {
                sec=v; secAt=now
                // Sliding confirmation window; do not extrapolate beyond fresh OCR.
                countStart=now; countStartV=v; countReads=1
            }
        }
        private fun resetCount() { sec=-1; pendV=-1; countReads=0; countStart=0L; countStartV=-1 }
        /** 12/12 (#38): tre cam (ms) – so doc tren khung da cu chung nay -> dem bu cho khop den that ngoai duong. */
        @Volatile var latMs = 0L
        fun cur(now: Long): Int? {
            // so da xac nhan dem lui dung nhip -> tiep tuc tu dem toi 3 s khi CUNG cot den van dang thay (quet nhanh giu mau),
            // khong thi chi 1,2 s nhu cu (khong doan so khi mat den).
            val keep = if (col != null && now - seenAt < 1500L) 3000L else 1200L
            if(sec<0 || now-secAt>keep) return null
            val v=sec-((now-secAt+latMs)/1000L).toInt()
            return if(v>=0) v else null
        }
        /** 12/12 (#38): bang dem (da bu tre cam) ve 0 ma cam chua thay doi mau -> bao TRUOC: 'G' = sap xanh (dang do), 'R' = sap do (dang xanh/vang).
         *  Chi trong 2,5 s sau moc 0 va khi cung cot den van dang thay; cam xac nhan mau moi thi Track tu doi col -> het "sap". */
        fun soon(now: Long): Char? {
            val c = col ?: return null
            if (sec < 0 || now - seenAt > 1500L) return null
            val left = sec * 1000L + 500L - (now - secAt + latMs)
            if (left > 700L || left < -2500L) return null
            return if (c == 'R') 'G' else 'R'
        }
        fun clear() { nodes.clear(); mainId=null; pendingId=null; lastObservation=0L; seenAt=0L; trackInfo=""; mainBox = null; col = null; resetCount(); lamps = emptyList(); cand = null; candN = 0; streak.clear(); goSeen.clear(); go = "" }
    }

    companion object {
        private const val TAG = "TLight"
        private const val IW = 704
        private const val IH = 448
        private const val IH_N = 416
        private const val SH = 20
        private const val NIGHT_V = 80
        private const val VMAX = 242
        private const val MIN_DH = 9.5f
        private const val CONF = 0.20f
        private const val RX0 = 0.06f
        private const val RX1 = 0.94f
        private const val QUICK_MS = 120L   // 12/12 quet nhanh mau den khi xe dung
        private const val RY1 = 0.62f   // 24/11: den xa nam o chan troi ~0,5-0,6 chieu cao (70mai), 0,5 cat mat
        // vung phong to den xa (dai chan troi giua khung)
        private const val ZX0 = 0.22f
        private const val ZX1 = 0.78f
        private const val ZY0 = 0.12f
        private const val ZY1 = 0.62f
        private const val ZW = 640
        private const val ZH = 384
        /** Bit a..g (0..6) -> chu so. */
        private val DIG = mapOf(0b0111111 to 0, 0b0000110 to 1, 0b1011011 to 2, 0b1001111 to 3, 0b1100110 to 4, 0b1101101 to 5,
            0b1111101 to 6, 0b0000111 to 7, 0b0100111 to 7, 0b1111111 to 8, 0b1101111 to 9, 0b1100111 to 9)
    }
}
