package com.evcarhud.adas.car

import android.graphics.Bitmap
import com.evcarhud.adas.Snap

/**
 * 05/12 Android Auto: cau noi AdasService -> man xe (LaneCarService).
 * AdasService chi co 1 onSnap/onPreview (MainActivity giu) -> man xe nghe them qua day, khong dung code dien thoai.
 * Goi tren luong chinh (main looper), giong onSnap/onPreview.
 */
object CarBus {
    /** Man xe dang hien (Android Auto dang mo LANE): AdasService coi nhu giao dien dang mo (ve preview, giu camera). */
    @Volatile var active = false
    var onSnap: ((Snap) -> Unit)? = null
    var onPreview: ((Bitmap) -> Unit)? = null

    fun snap(s: Snap) { if (active) try { onSnap?.invoke(s) } catch (_: Throwable) {} }
    fun preview(b: Bitmap) { if (active) try { onPreview?.invoke(b) } catch (_: Throwable) {} }
}
