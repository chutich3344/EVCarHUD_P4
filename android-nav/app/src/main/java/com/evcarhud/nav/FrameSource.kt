package com.evcarhud.nav

import android.media.Image
import android.util.Size
import android.view.Surface

// Chep tu LANE (android-adas CamSource.kt, ban 0.1.228 da test): giao dien nguon khung camera.
/** Nguon khung YUV cho mo hinh: camera dien thoai hoac cam guong Wi-Fi. */
interface FrameSource {
    val size: Size
    val focalPx: Double
    /** Ong kinh mat ca (equidistant) thay vi pinhole: true cho cam 70mai goc rong. */
    val fisheye: Boolean get() = false
    val focalSrc: String
    val flip: Boolean
    val isOpen: Boolean
    fun open()
    fun close()
    fun setRate(hz: Int)
    fun setPreview(s: Surface?)
    fun release()
}

/** Boc android.media.Image (YUV_420_888) thanh YuvFrame; close() se dong Image goc. */
fun Image.toYuvFrame(): YuvFrame {
    val im = this
    val ps = im.planes.map { YuvFrame.Plane(it.buffer, it.rowStride, it.pixelStride) }.toTypedArray()
    return YuvFrame(im.width, im.height, im.timestamp, ps) { try { im.close() } catch (_: Exception) {} }
}

