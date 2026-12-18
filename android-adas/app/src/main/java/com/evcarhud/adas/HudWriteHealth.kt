package com.evcarhud.adas

/**
 * Dem ghi loi lien tiep toi HUD de HudLink biet khi nao kenh da chet ma Android chua bao mat noi.
 * Thuan Kotlin (khong dung Android) de test JVM. Moi ham goi tren luong chinh.
 *
 * - Ghi khong phan hoi (A1): khong co xac nhan tu HUD -> chi dem lan writeCharacteristic bi tu choi lien tiep;
 *   gui duoc thi xoa dem gui (KHONG xoa dem phan hoi: gui duoc != HUD nhan duoc).
 * - Ghi co phan hoi (D1/S1/T1/K1/V1): chi xoa dem khi onCharacteristicWrite bao thanh cong.
 *   Callback loi hoac qua han cong 1 lan dung 1 lan cho moi lan ghi (callback den sau qua han bi bo qua).
 */
class HudWriteHealth(private val maxSubmit: Int = 20, private val maxRsp: Int = 6) {
    var submitFails = 0; private set
    var rspFails = 0; private set
    private var waiting = 0
    private var seq = 0

    /** true = nen bo ket noi va noi lai. */
    val failing get() = submitFails >= maxSubmit || rspFails >= maxRsp

    /** writeCharacteristic tra loi (Android tu choi gui). */
    fun submitFailed(): Boolean { submitFails++; return failing }

    /** Da gui ghi khong phan hoi. */
    fun noRspSent() { submitFails = 0 }

    /** Da gui ghi co phan hoi; tra ve the dung cho [rspTimeout]. */
    fun rspSent(): Int { submitFails = 0; waiting = ++seq; return waiting }

    /** onCharacteristicWrite. Khong co lan ghi dang cho (da qua han) thi bo qua. */
    fun rspResult(success: Boolean): Boolean {
        if (waiting == 0) return failing
        waiting = 0
        if (success) rspFails = 0 else rspFails++
        return failing
    }

    /** Het han cho phan hoi cua lan ghi [token]. Da co ket qua thi bo qua. */
    fun rspTimeout(token: Int): Boolean {
        if (waiting != token) return failing
        waiting = 0
        rspFails++
        return failing
    }

    fun reset() { submitFails = 0; rspFails = 0; waiting = 0 }
}
