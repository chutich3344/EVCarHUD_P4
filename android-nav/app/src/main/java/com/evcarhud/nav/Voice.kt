package com.evcarhud.nav

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Chi duong bang giong noi tieng Viet (TextToSpeech cua may, khong can mang neu may co giong vi-VN).
 * Am thanh dan duong (USAGE_ASSISTANCE_NAVIGATION_GUIDANCE): Android Auto / nhac tu ha nho khi doc.
 */
class Voice(ctx: Context) {
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var ready = false
    @Volatile var info = "đang khởi động"; private set
    private val focus = if (Build.VERSION.SDK_INT >= 26) AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs).build() else null
    private val tts: TextToSpeech = TextToSpeech(ctx.applicationContext) { st ->
        if (st == TextToSpeech.SUCCESS) {
            val r = tts.setLanguage(Locale("vi", "VN"))
            ready = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            info = if (ready) "giọng tiếng Việt sẵn sàng" else "máy chưa có giọng tiếng Việt (Cài đặt › Chuyển văn bản thành giọng nói)"
            tts.setAudioAttributes(attrs)
            tts.setSpeechRate(1.05f)
        } else info = "máy không có bộ đọc giọng nói"
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { release() }
            @Deprecated("") override fun onError(id: String?) { release() }
        })
    }

    private fun release() { if (Build.VERSION.SDK_INT >= 26) focus?.let { am.abandonAudioFocusRequest(it) } }

    fun say(text: String, flush: Boolean = false) {
        if (!ready || text.isBlank()) return
        if (Build.VERSION.SDK_INT >= 26) focus?.let { am.requestAudioFocus(it) }
        tts.speak(text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "nav" + System.nanoTime())
    }

    companion object {
        /** Cau doc cho kieu re (ma D1 / HUD). */
        fun turnText(t: Int, exit: Int): String = when (t) {
            1 -> "đi thẳng"; 2 -> "rẽ trái"; 3 -> "rẽ phải"; 4 -> "chếch trái"; 5 -> "chếch phải"
            6 -> "rẽ gắt trái"; 7 -> "rẽ gắt phải"; 8 -> "quay đầu"
            11 -> if (exit > 0) "vào vòng xuyến, đi lối ra thứ $exit" else "vào vòng xuyến"
            13 -> "đi nhánh trái"; 14 -> "đi nhánh phải"; 15 -> "lên nhánh trái"; 16 -> "lên nhánh phải"
            17 -> "tới điểm đến"; else -> "đi tiếp"
        }
        fun distText(m: Int): String = when {
            m >= 950 -> String.format(Locale.US, "%.1f ki lô mét", m / 1000.0).replace('.', ',')
            m >= 100 -> "${(m + 25) / 50 * 50} mét"
            else -> "${(m + 5) / 10 * 10} mét"
        }
    }
}
