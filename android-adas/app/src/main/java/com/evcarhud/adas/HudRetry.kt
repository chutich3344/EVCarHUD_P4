package com.evcarhud.adas

/**
 * Hen noi lai HUD: luon chi co DUNG MOT lan thu lai dang cho (hen moi thay hen cu), stop huy het.
 * Thuan Kotlin (HudLink cap Handler) de test JVM. Moi ham goi tren luong chinh.
 */
class HudRetry(private val post: (ms: Long, run: () -> Unit) -> Unit) {
    private var gen = 0
    /** Dang co hen thu lai chua chay. */
    var pending = false; private set

    fun schedule(ms: Long, run: () -> Unit) {
        val g = ++gen; pending = true
        post(ms) { if (g == gen) { pending = false; run() } }
    }

    fun cancel() { gen++; pending = false }

    companion object {
        /**
         * Mo phien GATT. connectGatt co the tra null (dich vu Bluetooth chua san sang / RemoteException)
         * hoac nem loi (mat quyen): goi [onFail] de bo phien, hen thu lai; mo duoc thi [onOpen].
         */
        fun <G : Any> open(auto: Boolean, connect: (auto: Boolean) -> G?, onFail: () -> Unit, onOpen: (G) -> Unit) {
            val g = try { connect(auto) } catch (_: Exception) { null }
            if (g == null) onFail() else onOpen(g)
        }
    }
}
