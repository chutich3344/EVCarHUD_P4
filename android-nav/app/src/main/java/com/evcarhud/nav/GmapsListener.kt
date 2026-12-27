package com.evcarhud.nav

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * 23/12 che do "Dan theo Google Maps" (kieu G-Navigation):
 *  - Doc thong bao dan duong cua Google Maps (chi goi com.google.android.apps.maps) -> huong re, met, ten duong, gio den.
 *  - Core dung no thay the re cua tuyen OSM khi anh bat "Lay the re tu Google Maps".
 * Khong dung nen ban do / du lieu tile cua Google.
 */
class GmapsListener : NotificationListenerService() {
    override fun onListenerConnected() { connected = true }
    override fun onListenerDisconnected() { connected = false }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != PKG) return
        val ex = sbn.notification?.extras ?: return
        val parts = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT)
            .map { ex.getCharSequence(it)?.toString()?.trim() ?: "" }
        if (TripLog.on) TripLog.ev("gmaps", org.json.JSONObject().put("title", parts[0]).put("text", parts[1]).put("sub", parts[2]).put("big", parts[3]))   // 23/12: log thong bao goc de doi chieu
        val g = parse(parts[0], parts[1], parts[2], parts[3]) ?: return
        last = g
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == PKG && sbn.isOngoing) last = null      // tat dan duong ben Google Maps
    }

    data class Turn(val turn: Int, val dist: Int, val street: String, val eta: String, val remM: Int, val remMin: Int, val at: Long = SystemClock.elapsedRealtime())

    companion object {
        const val PKG = "com.google.android.apps.maps"
        @Volatile var last: Turn? = null
        @Volatile var connected = false

        fun fresh(): Turn? { val t = last ?: return null; return if (SystemClock.elapsedRealtime() - t.at < 15000) t else null }

        fun permitted(ctx: Context): Boolean {
            val s = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
            return s.contains(ComponentName(ctx, GmapsListener::class.java).flattenToString())
        }

        private val reDist = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m|mi|ft)\b""", RegexOption.IGNORE_CASE)
        private val reEta = Regex("""(\d{1,2}:\d{2})""")
        private val reMin = Regex("""(?:(\d+)\s*(?:giờ|hr|h)\s*)?(\d+)\s*(?:phút|min)""", RegexOption.IGNORE_CASE)
        private val reStreet = Regex("""(?:vào|lên|sang|theo|tới|đến|hướng về|về phía|onto|toward|towards|on|to)\s+(.+)$""", RegexOption.IGNORE_CASE)

        private fun meters(m: MatchResult): Int {
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return -1
            return when (m.groupValues[2].lowercase()) { "km" -> (v * 1000).toInt(); "mi" -> (v * 1609).toInt(); "ft" -> (v * 0.3048).toInt(); else -> v.toInt() }
        }

        /** Ma re giong Router.osrmTurn (fw HUD): 1 thang 2 trai 3 phai 4/5 cheo 6/7 gat 8 quay dau 11 vong xuyen 13/14 nhanh 15/16 lan nhanh 17 den */
        fun turnOf(s: String): Int {
            val t = s.lowercase()
            val left = t.contains("trái") || t.contains("left"); val right = t.contains("phải") || t.contains("right")
            return when {
                t.contains("đến nơi") || t.contains("điểm đến") || t.contains("arrive") || t.contains("destination") -> 17
                t.contains("quay đầu") || t.contains("u-turn") || t.contains("make a u") -> 8
                t.contains("vòng xuyến") || t.contains("bùng binh") || t.contains("roundabout") -> 11
                t.contains("lối ra") || t.contains("exit") || t.contains("nhập") || t.contains("ramp") -> if (left) 15 else if (right) 16 else 1
                t.contains("giữ") || t.contains("keep") || t.contains("chếch") || t.contains("slight") || t.contains("nhẹ") -> if (left) 4 else if (right) 5 else 1
                t.contains("gắt") || t.contains("sharp") -> if (left) 6 else if (right) 7 else 1
                left -> 2
                right -> 3
                else -> 1
            }
        }

        /** Thong bao dan duong Google Maps (vi/en): tieu de thuong la met hoac cau re, noi dung la cau re/ten duong, subText la "x phut · y km · den hh:mm". */
        fun parse(title: String, text: String, sub: String, big: String): Turn? {
            val all = listOf(title, text, big).filter { it.isNotEmpty() }
            if (all.isEmpty()) return null
            val dm = reDist.find(title) ?: reDist.find(text)
            val cand = all.filter { val d = reDist.find(it); d == null || d.value.length < it.length - 2 }   // bo dong chi co "300 m"
            val instr = cand.firstOrNull { turnOf(it) != 1 } ?: cand.firstOrNull() ?: return null
            val dist = dm?.let { meters(it) } ?: 0
            val street = reStreet.find(instr)?.groupValues?.get(1)?.trim()?.trimEnd('.') ?: instr.replace(reDist, "").trim()
            val meta = "$sub $text"
            val eta = reEta.find(sub)?.groupValues?.get(1) ?: reEta.find(meta)?.groupValues?.get(1) ?: ""
            val mm = reMin.find(sub)
            val remMin = mm?.let { (it.groupValues[1].toIntOrNull() ?: 0) * 60 + (it.groupValues[2].toIntOrNull() ?: 0) } ?: 0
            val remM = reDist.findAll(sub).lastOrNull()?.let { meters(it) } ?: -1
            return Turn(turnOf(instr), dist, street.take(40), eta, remM, remMin)
        }

        // ------------------------------------------------ chia se tu Google Maps -> diem den
        private val reAt = Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)""")
        private val re3d = Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""")
        private val reQ = Regex("""[?&](?:q|query|destination|daddr|ll)=(-?\d+\.\d+)(?:,|%2C)(-?\d+\.\d+)""", RegexOption.IGNORE_CASE)
        private val reUrl = Regex("""https?://\S+""")

        /** Mo link rut gon (maps.app.goo.gl) -> link day du. Chay tren luong nen. */
        fun expand(u: String): String {
            var url = u
            repeat(5) {
                val c = URL(url).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false; c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                try {
                    val code = c.responseCode
                    val loc = c.getHeaderField("Location")
                    if (code in 300..399 && loc != null) url = URL(URL(url), loc).toString() else return url
                } finally { c.disconnect() }
            }
            return url
        }

        /** Tu noi dung chia se: (ten, lat, lon) neu link co toa do; lat/lon NaN -> chi co ten, Core tim ten. */
        fun fromShare(text: String): Triple<String, Double, Double> {
            val name = text.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !reUrl.containsMatchIn(it) } ?: ""
            val link = reUrl.find(text)?.value ?: return Triple(name, Double.NaN, Double.NaN)
            val full = try { URLDecoder.decode(expand(link), "UTF-8") } catch (_: Exception) { link }
            val m = re3d.find(full) ?: reQ.find(full) ?: reAt.find(full)
            val nm = name.ifEmpty { Regex("""/place/([^/@]+)""").find(full)?.groupValues?.get(1)?.replace('+', ' ') ?: "" }
            return if (m != null) Triple(nm, m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
            else Triple(nm.ifEmpty { Regex("""[?&]q=([^&]+)""").find(full)?.groupValues?.get(1)?.replace('+', ' ') ?: "" }, Double.NaN, Double.NaN)
        }
    }
}
