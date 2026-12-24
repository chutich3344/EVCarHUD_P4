package com.evcarhud.nav

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

/** Am bao tren dien thoai (HUD tu tit theo goi N1). */
object Beep {
    private val h = Handler(Looper.getMainLooper())
    private var tg: ToneGenerator? = null
    fun play(times: Int) {
        if (!Core.prefs.all().optBoolean("sound", true)) return
        val g = tg ?: try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).also { tg = it } } catch (_: Exception) { return }
        for (i in 0 until times) h.postDelayed({ g.startTone(ToneGenerator.TONE_PROP_BEEP, 160) }, i * 260L)
    }
}
