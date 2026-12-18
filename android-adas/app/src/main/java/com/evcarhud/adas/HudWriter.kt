package com.evcarhud.adas

/**
 * Hang gui goi toi HUD (khoa busy, uu tien, hen gio, dem loi) tach khoi HudLink de test JVM.
 * Thuan Kotlin: HudLink cap [post] (Handler luong chinh), [submit] (writeCharacteristic) va [onDead] (bo ket noi, noi lai).
 * Moi ham goi tren luong chinh.
 *
 * - D1/S1/T1/K1/V1: ghi co phan hoi, giu goi moi nhat moi loai, uu tien hon A1.
 * - A1: ghi khong phan hoi neu dac tinh ho tro, giu goi moi nhat.
 * - Callback onCharacteristicWrite gan dung lan ghi qua hang FIFO trong [HudWriteHealth];
 *   hen gio 80 ms / 1500 ms chi tac dong dung lan ghi cua no va dung phien ket noi ([epoch]).
 */
class HudWriter(
    private val post: (ms: Long, run: () -> Unit) -> Unit,
    private val submit: (data: ByteArray, noRsp: Boolean) -> Boolean,
    private val onDead: () -> Unit,
) {
    val health = HudWriteHealth()
    var busy = false; private set
    private var descBusy = false
    private var open = false
    private var noRspOk = false
    /** Tang moi lan dong/mo kenh: hen gio cua phien cu bi bo qua. */
    private var epoch = 0
    private var pending: ByteArray? = null
    private var navPending: ByteArray? = null
    private var sigPending: ByteArray? = null
    private var tlPending: ByteArray? = null
    private var tl2Pending: ByteArray? = null
    private var kPending: ByteArray? = null
    private var vPending: ByteArray? = null

    /** Kenh san sang (da do dich vu). noRsp = dac tinh ho tro ghi khong phan hoi. */
    fun open(noRsp: Boolean) { epoch++; open = true; noRspOk = noRsp; busy = false; descBusy = false; health.reset() }

    /** Mat kenh. all = bo ca goi dang cho (stop), khong thi giu goi dan duong de gui khi noi lai. */
    fun close(all: Boolean) {
        epoch++; open = false; busy = false; descBusy = false; health.reset()
        tlPending = null; tl2Pending = null
        if (all) { pending = null; navPending = null; sigPending = null; kPending = null; vPending = null }
    }

    fun sendNav(data: ByteArray) { navPending = data; if (!busy) flush() }
    fun sendSign(data: ByteArray) { sigPending = data; if (!busy) flush() }
    fun sendTlPair(t1: ByteArray, t2: ByteArray) { tlPending = t1; tl2Pending = t2; if (!busy) flush() }
    fun sendTl(data: ByteArray) { tlPending = data; if (!busy) flush() }
    fun sendClock(data: ByteArray) { kPending = data; if (!busy) flush() }
    fun sendVml(data: ByteArray) { vPending = data; if (!busy) flush() }
    /** Goi A1: ghi goi moi nhat; dang ghi thi giu goi moi nhat de ghi sau (khong don hang doi). */
    fun send(data: ByteArray) = write(data, false)

    /** Dang ghi CCCD (bat thong bao camera): khoa kenh toi onDescriptorWrite hoac 1,5 s. */
    fun descStarted() {
        busy = true; descBusy = true; val e = epoch
        post(1500) { if (e == epoch && descBusy) descDone() }
    }

    fun descDone() { if (!descBusy) return; descBusy = false; busy = false; flush() }

    /** onCharacteristicWrite cua phien hien tai. */
    fun onWriteResult(success: Boolean) = act(health.result(success))

    fun flush() {
        navPending?.let { navPending = null; write(it, true); return }
        sigPending?.let { sigPending = null; write(it, true); return }
        tlPending?.let { tlPending = null; write(it, true); return }
        tl2Pending?.let { tl2Pending = null; write(it, true); return }
        kPending?.let { kPending = null; write(it, true); return }
        vPending?.let { vPending = null; write(it, true); return }
        val p = pending ?: return
        pending = null
        write(p, false)
    }

    private fun write(data: ByteArray, nav: Boolean) {
        if (!open || busy) { if (nav) navPending = data else pending = data; return }
        busy = true
        val noRsp = !nav && noRspOk
        val e = epoch
        if (!submit(data, noRsp)) {
            busy = false; if (nav) navPending = data else pending = data
            // Lien tiep bi tu choi ~6 s: kenh chet ma Android chua bao mat noi -> noi lai thay vi ghi mai
            if (health.submitFailed()) { onDead(); return }
            post(300) { if (e == epoch && !busy) flush() }; return
        }
        val t = health.sent(!noRsp)
        if (health.failing) { onDead(); return }   // callback bi mat, hang cho qua dai
        if (noRsp) post(80) { if (e == epoch) act(health.noRspElapsed(t)) }       // du phong khi khong co callback
        else post(1500) { if (e == epoch) act(health.rspTimeout(t)) }             // mat phan hoi: tinh 1 lan loi
    }

    private fun act(a: HudWriteHealth.Act) {
        when (a) {
            HudWriteHealth.Act.DEAD -> onDead()
            HudWriteHealth.Act.RELEASE -> if (busy && !descBusy) { busy = false; flush() }
            HudWriteHealth.Act.NONE -> {}
        }
    }
}
