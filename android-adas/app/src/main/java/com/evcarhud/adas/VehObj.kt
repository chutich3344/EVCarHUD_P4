package com.evcarhud.adas

/** Xe / nguoi YOLOX thay (YOLOX-Nano COCO, Apache-2.0); toa do chuan hoa 0..1 theo anh hien thi. */
class VehObj(val cls: Int, val conf: Float, val x1: Float, val y1: Float, val x2: Float, val y2: Float) {
    companion object {
        /** Ten ngan loai xe (chi so COCO). */
        fun kind(c: Int) = when (c) { 0 -> "người đi bộ"; 1 -> "xe đạp"; 2 -> "xe con"; 3 -> "xe máy"; 5 -> "xe buýt"; 7 -> "xe tải"; else -> "xe" }
    }
}
