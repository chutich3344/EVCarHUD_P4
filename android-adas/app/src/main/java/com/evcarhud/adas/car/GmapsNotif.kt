package com.evcarhud.adas.car

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.evcarhud.adas.Prefs
import com.evcarhud.adas.WazeNav

/**
 * 05/12 Android Auto: lay chi duong cua Google Maps (dang chay nen) tu thong bao dan duong cua Maps
 * -> WazeNav.fromMaps -> ban do LANE (man phu tren xe + PiP) ve bang re. Khong nhung duoc hinh ban do Google.
 * Can quyen "Truy cap thong bao" (Cai dat > Hien thi > Nguon dan duong > Google Maps).
 * Thong bao Maps (tieng Viet/Anh) thuong: title = "350 m" / "Rẽ phải", text = "vào Đ. Trần Duy Hưng",
 * subText = "12 phút · 6,2 km · Đến lúc 15:24". Doc linh hoat, thieu truong nao thi bo truong do.
 */
class GmapsNotif : NotificationListenerService() {
    override fun onListenerConnected() { Prefs(this) /* nap WazeNav.pick */ }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != MAPS) return
        val n = sbn.notification ?: return
        if (!isNav(n)) return
        try { parse(n) } catch (e: Throwable) { Log.w(TAG, "parse", e) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == MAPS && isNav(sbn.notification ?: return)) WazeNav.clear("gmaps")
    }

    private fun isNav(n: Notification): Boolean =
        n.category == Notification.CATEGORY_NAVIGATION || (n.flags and Notification.FLAG_ONGOING_EVENT != 0 &&
            n.channelId?.contains("nav", ignoreCase = true) == true)

    private fun parse(n: Notification) {
        val e = n.extras
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val sub = e.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val r = Parsed.of(title, text, sub)
        WazeNav.fromMaps(r.turn, r.exit, r.distM, r.street, r.remainM, r.etaMin, r.clock, null)
    }

    /** Tach thong bao thanh ma re HLP + so lieu (de rieng de thu tren may tinh). */
    data class Parsed(val turn: Int, val exit: Int, val distM: Int, val street: String, val remainM: Int, val etaMin: Int, val clock: String) {
        companion object {
            private val DIST = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)\b""", RegexOption.IGNORE_CASE)
            private val MIN = Regex("""(\d+)\s*(phút|min)""", RegexOption.IGNORE_CASE)
            private val HOUR = Regex("""(\d+)\s*(giờ|hr|h)\b""", RegexOption.IGNORE_CASE)
            private val CLOCK = Regex("""\b(\d{1,2}:\d{2})""")
            private val EXIT = Regex("""(?:lối ra|lối thoát|exit)\D{0,8}(\d)|(\d)(?:st|nd|rd|th)\s+exit""", RegexOption.IGNORE_CASE)
            private val LEAD = Regex("""^(?:sau\s+\S+\s+\S+\s*,?\s*)?(?:rẽ|quẹo|chếch|giữ|đi|tiếp tục|quay đầu|nhập|ra|turn|keep|slight|continue|make|take|head|merge)[^,]*?\s(?:vào|lên|về|theo|onto|on|toward|towards|to)\s+""", RegexOption.IGNORE_CASE)

            fun meters(m: MatchResult): Int {
                val v = m.groupValues[1].replace(',', '.').toFloatOrNull() ?: return -1
                return if (m.groupValues[2].equals("km", true)) (v * 1000).toInt() else v.toInt()
            }

            fun turnOf(t: String): Int {
                val s = t.lowercase()
                return when {
                    "quay đầu" in s || "u-turn" in s || "make a u" in s -> 8
                    "vòng xuyến" in s || "bùng binh" in s || "roundabout" in s -> 10
                    "đích" in s || "đến nơi" in s || "destination" in s || "arrive" in s -> 17
                    "gắt" in s && "trái" in s || "sharp left" in s -> 6
                    "gắt" in s && "phải" in s || "sharp right" in s -> 7
                    ("chếch" in s || "nhẹ" in s || "giữ" in s || "đi bên" in s || "slight" in s || "keep" in s) && ("trái" in s || "left" in s) -> 4
                    ("chếch" in s || "nhẹ" in s || "giữ" in s || "đi bên" in s || "slight" in s || "keep" in s) && ("phải" in s || "right" in s) -> 5
                    "trái" in s || "left" in s -> 2
                    "phải" in s || "right" in s -> 3
                    else -> 1
                }
            }

            fun of(title: String, text: String, sub: String): Parsed {
                val both = "$title $text"
                // khoang cach toi diem re: uu tien title (Maps de so met o title), khong lay trong subText (do la quang con lai)
                val dist = (DIST.find(title) ?: DIST.find(text))?.let { meters(it) } ?: -1
                val turn = turnOf(both)
                val exit = EXIT.find(both)?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull() } ?: 0
                // ten duong: dong khong chua khoang cach, bo phan "Rẽ phải vào"
                val line = listOf(text, title).firstOrNull { it.isNotBlank() && DIST.find(it)?.value?.trim() != it.trim() } ?: ""
                val street = line.replace(LEAD, "").replace(DIST, "").trim(' ', ',', '·', '-').take(60)
                val remain = DIST.find(sub)?.let { meters(it) } ?: -1
                val eta = (HOUR.find(sub)?.groupValues?.get(1)?.toIntOrNull() ?: 0) * 60 + (MIN.find(sub)?.groupValues?.get(1)?.toIntOrNull() ?: 0)
                val clock = CLOCK.find(sub)?.groupValues?.get(1) ?: ""
                return Parsed(turn, exit, dist, street, remain, if (eta > 0) eta else -1, clock)
            }
        }
    }

    companion object {
        private const val TAG = "GmapsNotif"
        const val MAPS = "com.google.android.apps.maps"
    }
}
