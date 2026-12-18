package com.evcarhud.adas

/**
 * Theo doi cac lan ghi toi HUD de HudLink biet khi nao kenh da chet ma Android chua bao mat noi,
 * va callback onCharacteristicWrite nao thuoc lan ghi nao. Thuan Kotlin (test JVM). Moi ham goi tren luong chinh.
 *
 * Gan callback dung lan ghi: Android goi onCharacteristicWrite cho MOI lan ghi da gui (ca ghi khong phan hoi),
 * dung thu tu gui (BluetoothGatt chi nhan ghi moi khi ghi truoc da co callback). Callback khong mang dinh danh,
 * nen giu hang FIFO cac lan ghi dang cho callback; callback den thi lay dau hang. Nho vay callback muon cua A1
 * (da mo khoa bang hen 80 ms) hay cua D1 da qua han KHONG bi tinh cho lan ghi dang cho.
 *
 * - Ghi khong phan hoi (A1): khong co xac nhan tu HUD -> chi dem lan writeCharacteristic bi tu choi lien tiep;
 *   gui duoc thi xoa dem gui (KHONG xoa dem phan hoi: gui duoc != HUD nhan duoc).
 * - Ghi co phan hoi (D1/S1/T1/K1/V1): chi xoa dem khi callback CUA CHINH lan ghi do bao thanh cong.
 *   Callback loi hoac qua han cong dung 1 lan moi lan ghi (callback den sau qua han: bo qua, khong xoa dem).
 * - Hang cho callback qua dai (callback bi mat) -> coi nhu kenh chet.
 */
class HudWriteHealth(
    private val maxSubmit: Int = 20,
    private val maxRsp: Int = 6,
    private val maxInflight: Int = 16,
) {
    /** Viec HudLink can lam sau mot su kien. */
    enum class Act { NONE, RELEASE, DEAD }

    private class Op(val token: Int, val rsp: Boolean) { var timedOut = false }

    var submitFails = 0; private set
    var rspFails = 0; private set
    private val inflight = ArrayDeque<Op>()
    private var seq = 0
    /** The cua lan ghi moi nhat (lan dang giu khoa busy cua HudLink). 0 = chua co. */
    var current = 0; private set
    val inflightCount get() = inflight.size

    /** true = nen bo ket noi va noi lai. */
    val failing get() = submitFails >= maxSubmit || rspFails >= maxRsp || inflight.size > maxInflight

    /** writeCharacteristic tra loi (Android tu choi gui). */
    fun submitFailed(): Boolean { submitFails++; return failing }

    /** Da gui mot lan ghi (rsp = co phan hoi); tra ve the cua lan ghi do. Sau do kiem tra [failing]. */
    fun sent(rsp: Boolean): Int {
        submitFails = 0
        val t = ++seq
        inflight.addLast(Op(t, rsp)); current = t
        return t
    }

    /** onCharacteristicWrite: thuoc lan ghi cu nhat dang cho callback. */
    fun result(success: Boolean): Act {
        val op = inflight.removeFirstOrNull() ?: return Act.NONE   // callback la: khong co lan ghi nao cho
        if (op.rsp && !op.timedOut) {
            if (success) rspFails = 0 else rspFails++
            if (failing) return Act.DEAD
        }
        return if (op.token == current && !op.timedOut) Act.RELEASE else Act.NONE
    }

    /** Hen 80 ms cua ghi khong phan hoi: mo khoa neu chua co lan ghi moi hon. Van cho callback cua no trong hang. */
    fun noRspElapsed(token: Int): Act = if (token == current) Act.RELEASE else Act.NONE

    /** Het han cho phan hoi cua lan ghi [token]. Da co callback thi bo qua. */
    fun rspTimeout(token: Int): Act {
        val op = inflight.firstOrNull { it.token == token } ?: return Act.NONE
        if (op.timedOut) return Act.NONE
        op.timedOut = true
        rspFails++
        if (failing) return Act.DEAD
        return if (token == current) Act.RELEASE else Act.NONE
    }

    fun reset() { submitFails = 0; rspFails = 0; inflight.clear(); current = 0 }
}
