package com.evcarhud.nav

/** Ten canh bao Waze (ma HLP alr) - giong firmware main/dashboard.c alert_name. */
object Alerts {
    fun name(code: Int, value: Int = 0): String {
        if (code == 8 && value > 0) return "Tốc độ tối đa $value"
        if (code == 6 && value > 0) return "Kẹt xe +$value phút"
        return when (code) {
        1 -> "Cảnh sát"
        2 -> "Camera tốc độ"
        3 -> "Camera đèn đỏ"
        5 -> "Tai nạn"
        6 -> "Kẹt xe"
        7, 38 -> "Đường cấm"
        8 -> "Giảm tốc độ"
        9 -> "Cấm vượt"
        10 -> "Hết cấm vượt"
        11 -> "Giao cắt đường sắt"
        12 -> "Trạm thu phí"
        14 -> "Công trường"
        15 -> "Ổ gà"
        16, 50, 51, 52, 53, 54, 55 -> "Thời tiết xấu"
        13 -> "Xe dừng trên đường"
        17 -> "Làn bị chặn"
        19 -> "Lối ra cao tốc"
        20, 21 -> "Trạm dừng nghỉ"
        35 -> "Làn ô tô"
        36 -> "Làn xe máy"
        22, 25 -> "Hết mọi lệnh cấm"
        23 -> "Khu đông dân cư"
        24 -> "Hết khu đông dân cư"
        26 -> "Cấm ô tô"
        27 -> "Cấm xe máy"
        28, 39, 66, 67, 68, 69, 72 -> "Cấm rẽ trái"
        29, 65, 70, 71, 73 -> "Cấm rẽ phải"
        30, 74 -> "Cấm quay đầu"
        31 -> "Cấm đi thẳng"
        32 -> "Bắt buộc đi thẳng"
        33 -> "Bắt buộc rẽ phải"
        34 -> "Bắt buộc rẽ trái"
        37 -> "Đường một chiều"
        41 -> "Camera AI"
        40, 42, 43, 44, 45, 46 -> "Camera giao thông"
        56 -> "Gờ giảm tốc"
        57 -> "Khu trường học"
        58 -> "Nhập làn"
        76 -> "Hết làn bên trái"
        77 -> "Hết làn bên phải"
        78 -> "Hết lề đường"
        79 -> "Cầu hẹp"
        80 -> "Vạch đi bộ nâng"
        81 -> "Người đi bộ băng qua"
        59 -> "Đường cong nguy hiểm"
        61, 75 -> "Đèn giao thông"
        else -> "Nguy hiểm phía trước"
        }
    }
    /** Mau theo nhom (giong HUD): do CSGT/tai nan/xe dung, cam camera, vang con lai. */
    fun color(code: Int): Int = when {
        code == 1 || code == 5 || code == 13 -> 0xFFFF4D4F.toInt()
        code == 2 || code == 3 || code in 40..46 -> 0xFFFF8A3D.toInt()
        else -> 0xFFFFC21A.toInt()
    }
}
