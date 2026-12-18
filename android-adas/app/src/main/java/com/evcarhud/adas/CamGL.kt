package com.evcarhud.adas

import android.content.Context
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * 12/12/2026 (#38, anh Kevin: tre/giat cam 70mai): VE HINH CAMERA BANG GPU.
 * Truoc: AdasService.drawPreview doi YUV -> ARGB tung diem bang Kotlin (1280x720) + lam net, ~10 khung/s, ton CPU,
 * tre them 0,1-0,2 s. Nay: chep 3 mat phang Y/U/V (memcpy) moi khung, GPU doi mau + can mau + lam net trong shader,
 * ve dung khung anh ma Overlay dung (imgDst) -> 30 khung/s, mat may. Overlay van ve HUD/vach/xe de len tren.
 * Man xe (Android Auto) van dung Bitmap cu (CarBus).
 */
class CamGL(ctx: Context) : GLSurfaceView(ctx), GLSurfaceView.Renderer {
    private val lock = Any()
    private var yB: ByteBuffer? = null; private var uB: ByteBuffer? = null; private var vB: ByteBuffer? = null
    private var fw = 0; private var fh = 0
    private var fresh = false
    @Volatile var flip = false
    @Volatile var colorBoost = true
    @Volatile var sharpen = true
    /** Khung anh (toa do view) – lay tu Overlay.imgDst() de khop vach/hop xe. */
    val dst = RectF()

    private var prog = 0; private val tex = IntArray(3); private var texW = 0; private var texH = 0
    private var aPos = 0; private var aTex = 0; private var uSat = 0; private var uEx = 0; private var uSh = 0; private var uTx = 0
    private var vw = 1; private var vh = 1
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        setEGLContextClientVersion(2)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    /** Goi tren luong cam (dong bo trong onFrame): chep Y/U/V sang bo dem rieng, xin ve. Rat nhe (memcpy). */
    fun push(im: YuvFrame) {
        val w = im.width; val h = im.height
        if (w <= 0 || h <= 0) return
        synchronized(lock) {
            if (fw != w || fh != h || yB == null) {
                yB = ByteBuffer.allocateDirect(w * h); uB = ByteBuffer.allocateDirect(w * h / 4); vB = ByteBuffer.allocateDirect(w * h / 4)
                fw = w; fh = h
            }
            val p = im.planes
            plane(p[0], yB!!, w, h)
            plane(p[1], uB!!, w / 2, h / 2)
            plane(p[2], vB!!, w / 2, h / 2)
            fresh = true
        }
        requestRender()
    }

    private fun plane(p: YuvFrame.Plane, out: ByteBuffer, w: Int, h: Int) {
        val src = p.buffer.duplicate(); out.clear()
        if (p.pixelStride == 1 && p.rowStride == w && src.capacity() >= w * h) {
            src.position(0); src.limit(w * h); out.put(src)
        } else if (p.pixelStride == 1) {
            for (j in 0 until h) {
                val s = j * p.rowStride; if (s + w > src.capacity()) break
                src.limit(s + w); src.position(s); out.put(src); src.limit(src.capacity())
            }
        } else {                                       // camera DT: U/V xen ke (pixelStride 2)
            val cap = src.limit()
            for (j in 0 until h) for (i in 0 until w) {
                val k = j * p.rowStride + i * p.pixelStride
                out.put(if (k < cap) src.get(k) else 128.toByte())
            }
        }
        out.position(0)
    }

    fun clearFrame() { synchronized(lock) { fresh = false; fw = 0; fh = 0; yB = null } ; requestRender() }

    override fun onSurfaceCreated(gl: GL10?, cfg: EGLConfig?) {
        prog = link(VS, FS)
        aPos = GLES20.glGetAttribLocation(prog, "p"); aTex = GLES20.glGetAttribLocation(prog, "c")
        uSat = GLES20.glGetUniformLocation(prog, "sat"); uEx = GLES20.glGetUniformLocation(prog, "ex")
        uSh = GLES20.glGetUniformLocation(prog, "sh"); uTx = GLES20.glGetUniformLocation(prog, "tx")
        GLES20.glGenTextures(3, tex, 0)
        for (t in tex) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        texW = 0; texH = 0
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) { vw = maxOf(1, w); vh = maxOf(1, h); GLES20.glViewport(0, 0, vw, vh) }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val w: Int; val h: Int
        synchronized(lock) {
            if (fw == 0 || yB == null) return
            w = fw; h = fh
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
            val sizes = arrayOf(intArrayOf(w, h), intArrayOf(w / 2, h / 2), intArrayOf(w / 2, h / 2))
            val bufs = arrayOf(yB!!, uB!!, vB!!)
            val realloc = texW != w || texH != h
            for (i in 0..2) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[i])
                bufs[i].position(0)
                if (realloc) GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, sizes[i][0], sizes[i][1], 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, bufs[i])
                else if (fresh) GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, sizes[i][0], sizes[i][1], GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, bufs[i])
            }
            texW = w; texH = h; fresh = false
        }
        // khung anh (view px) -> NDC; ngoai khung de den (Overlay co the ve de)
        val r = if (dst.width() > 1f) dst else RectF(0f, 0f, vw.toFloat(), vh.toFloat())
        val x0 = r.left / vw * 2f - 1f; val x1 = r.right / vw * 2f - 1f
        val y0 = 1f - r.top / vh * 2f; val y1 = 1f - r.bottom / vh * 2f
        val (s0, s1, t0, t1) = if (flip) listOf(1f, 0f, 1f, 0f) else listOf(0f, 1f, 0f, 1f)
        quad.clear()
        quad.put(floatArrayOf(x0, y0, s0, t0, x1, y0, s1, t0, x0, y1, s0, t1, x1, y1, s1, t1)); quad.position(0)
        GLES20.glUseProgram(prog)
        for (i in 0..2) GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "t$i"), i)
        GLES20.glUniform1f(uSat, if (colorBoost) 1.3f else 1f)
        GLES20.glUniform1f(uEx, if (colorBoost) 1f else 0f)
        GLES20.glUniform1f(uSh, if (sharpen) 0.35f else 0f)
        GLES20.glUniform2f(uTx, 1f / w, 1f / h)
        quad.position(0); GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aPos)
        quad.position(2); GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun link(vs: String, fs: String): Int {
        fun sh(t: Int, src: String) = GLES20.glCreateShader(t).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(p, sh(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p); return p
    }

    companion object {
        private const val VS = "attribute vec2 p; attribute vec2 c; varying vec2 v; void main(){ v=c; gl_Position=vec4(p,0.0,1.0); }"
        // Can mau giong drawPreview cu: Y limited->full (x1.164), bao hoa U/V x1.3; lam net unsharp nhe tren Y.
        private const val FS = """precision mediump float; varying vec2 v;
uniform sampler2D t0; uniform sampler2D t1; uniform sampler2D t2;
uniform float sat; uniform float ex; uniform float sh; uniform vec2 tx;
void main(){
  float y=texture2D(t0,v).r;
  if(sh>0.0){ float n=texture2D(t0,v+vec2(tx.x,0.0)).r+texture2D(t0,v-vec2(tx.x,0.0)).r+texture2D(t0,v+vec2(0.0,tx.y)).r+texture2D(t0,v-vec2(0.0,tx.y)).r;
    y=clamp(y*(1.0+4.0*sh)-sh*n,0.0,1.0); }
  if(ex>0.5) y=clamp((y-0.0627)*1.164,0.0,1.0);
  float u=(texture2D(t1,v).r-0.5)*sat; float w=(texture2D(t2,v).r-0.5)*sat;
  gl_FragColor=vec4(clamp(vec3(y+1.402*w, y-0.344*u-0.714*w, y+1.772*u),0.0,1.0),1.0);
}"""
    }
}
