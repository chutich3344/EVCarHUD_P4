/* Phan cung Waveshare ESP32-S3-LCD-3.16: man RGB ST7701 320x820 (dung ngang 820x320), den nen PWM, RTC PCF85063.
 * Board khong co cam ung, loa, LED RGB hay cam bien anh sang: chi co nut BOOT (xem buttons.c). */
#pragma once
#include <stdbool.h>
#include <stdint.h>
#include "lvgl.h"

lv_display_t *board_display_init(void);      /* LVGL + man hinh ngang 820x320; den nen van tat. NULL: loi */
bool board_ui_lock(void);                    /* moi thao tac LVGL ngoai task LVGL phai nam trong lock/unlock */
void board_ui_unlock(void);
void board_set_rotated(bool on);             /* xoay hinh 180 do (goi trong khoa LVGL; khong luu: main.c luu NVS) */
bool board_get_rotated(void);
void board_set_backlight(int percent);       /* 0..100 */
