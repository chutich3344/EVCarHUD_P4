package com.evcarhud.layoutlab

/** Ứng dụng GIẢ LẬP cho mỗi ô. Không nhúng app thật (Android/Android Auto không cho nhúng app tùy ý). */
enum class MockApp(val label: String, val isNav: Boolean, val aliases: List<String>) {
    MAP("Bản đồ", true, listOf("ban do", "map", "dan duong")),
    GOOGLE_MAPS("Google Maps", true, listOf("google maps", "google map", "gu go map")),
    WAZE("Waze", true, listOf("waze")),
    VIETMAP("VietMap", true, listOf("vietmap", "viet map")),
    LANE("LANE", false, listOf("lane", "lan duong", "camera lane")),
    CAMERA("Camera", false, listOf("camera hanh trinh", "cam hanh trinh", "camera")),
    MUSIC("Nhạc", false, listOf("am nhac", "nghe nhac", "nhac", "music")),
}

/**
 * Bố cục TỐI ĐA 2 ô cạnh nhau. [ratio] = phần bề ngang của ô trái khi đang chia.
 * [secondaryOpen] = false → ô trái chiếm 100% vùng host cấp (mặc định: bản đồ toàn màn).
 */
data class SplitLayout(
    val left: MockApp = MockApp.MAP,
    val right: MockApp = MockApp.LANE,
    val ratio: Float = 0.65f,
    val secondaryOpen: Boolean = false,
) {
    fun withRatio(r: Float) = copy(ratio = clampRatio(r))

    /** Đổi chỗ 2 ô, mỗi app giữ nguyên bề rộng của nó. */
    fun swapped() = copy(left = right, right = left, ratio = clampRatio(1f - ratio))

    fun closedSecondary() = copy(secondaryOpen = false)

    fun openedSecondary(app: MockApp = right): SplitLayout {
        val r = if (app == left) right.takeIf { it != left } ?: MockApp.LANE else app
        return copy(right = r, secondaryOpen = true)
    }

    /** Tỷ lệ thật sự dùng được với bề rộng [widthPx]; null = quá hẹp, chỉ hiện 1 ô. */
    fun effectiveRatio(widthPx: Float, minSlotPx: Float): Float? {
        if (!secondaryOpen) return null
        if (widthPx < 2 * minSlotPx) return null
        val lo = maxOf(MIN_RATIO, minSlotPx / widthPx)
        val hi = minOf(MAX_RATIO, 1f - minSlotPx / widthPx)
        return if (lo > hi) 0.5f else ratio.coerceIn(lo, hi)
    }

    companion object {
        const val MIN_RATIO = 0.30f
        const val MAX_RATIO = 0.70f
        fun clampRatio(r: Float): Float =
            if (r.isNaN()) 0.5f else r.coerceIn(MIN_RATIO, MAX_RATIO)
    }
}

enum class PipMode(val label: String) { OFF("Tắt"), ALWAYS("Luôn hiện"), AUTO("Tự động") }

enum class PipKind(
    val label: String,
    val short: String,
    val onMode: PipMode,
    val critical: Boolean,
    val aliases: List<String>,
) {
    SPEED("Tốc độ xe", "Tốc độ", PipMode.ALWAYS, false, listOf("toc do xe", "toc do", "dong ho")),
    SPEED_LIMIT("Giới hạn tốc độ", "Giới hạn", PipMode.ALWAYS, false,
        listOf("gioi han toc do", "toc do toi da", "bien toc do", "gioi han")),
    SIGN("Biển báo", "Biển báo", PipMode.AUTO, false, listOf("bien bao")),
    TRAFFIC_LIGHT("Đèn giao thông", "Đèn", PipMode.AUTO, false,
        listOf("den giao thong", "den tin hieu", "den do", "dem nguoc", "den xanh")),
    SPEED_CAMERA("Camera phạt nguội", "Cam phạt", PipMode.AUTO, false,
        listOf("camera phat nguoi", "cam phat nguoi", "phat nguoi", "camera toc do", "cam toc do")),
    FCW("Cảnh báo va chạm", "Xe trước", PipMode.AUTO, true,
        listOf("canh bao va cham", "va cham", "fcw", "khoang cach xe truoc", "xe phia truoc", "xe truoc")),
}

/** Hình chữ nhật CHUẨN HÓA (0..1) theo vùng ứng dụng host cấp (cả 2 ô). */
data class NRect(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right get() = x + w
    val bottom get() = y + h
    fun intersects(o: NRect) = x < o.right && o.x < right && y < o.bottom && o.y < bottom
}

data class PipState(val kind: PipKind, val mode: PipMode, val rect: NRect)

data class LabState(
    val layout: SplitLayout = SplitLayout(),
    val pips: Map<PipKind, PipState> = defaultPips(),
    val presets: List<SplitLayout> = defaultPresets(),
) {
    companion object {
        fun defaultPips(): Map<PipKind, PipState> = linkedMapOf(
            PipKind.SPEED to PipState(PipKind.SPEED, PipMode.ALWAYS, NRect(0.02f, 0.74f, 0.11f, 0.22f)),
            PipKind.SPEED_LIMIT to PipState(PipKind.SPEED_LIMIT, PipMode.ALWAYS, NRect(0.14f, 0.74f, 0.09f, 0.22f)),
            PipKind.SIGN to PipState(PipKind.SIGN, PipMode.AUTO, NRect(0.87f, 0.04f, 0.11f, 0.22f)),
            PipKind.TRAFFIC_LIGHT to PipState(PipKind.TRAFFIC_LIGHT, PipMode.AUTO, NRect(0.87f, 0.30f, 0.11f, 0.24f)),
            PipKind.SPEED_CAMERA to PipState(PipKind.SPEED_CAMERA, PipMode.AUTO, NRect(0.24f, 0.74f, 0.13f, 0.22f)),
            PipKind.FCW to PipState(PipKind.FCW, PipMode.AUTO, NRect(0.40f, 0.04f, 0.20f, 0.16f)),
        )

        /** 3 preset tương tác ban đầu để chủ dự án chỉnh (không phải visual chốt). */
        fun defaultPresets() = listOf(
            SplitLayout(MockApp.MAP, MockApp.LANE, 0.65f, false),
            SplitLayout(MockApp.MAP, MockApp.LANE, 0.65f, true),
            SplitLayout(MockApp.MAP, MockApp.CAMERA, 0.50f, true),
        )
    }
}
