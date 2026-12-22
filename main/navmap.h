/* Man ban do dan duong + man lan tu cam (app "EVCarHUD Nav" tren dien thoai) - dac ta: docs/NAV_MAP_BLE.md
 *
 * App dien thoai la "tram trung chuyen": tu tinh tuyen (OSM), doc Waze Mod (Data API) / VietMap Live (widget) /
 * camera hanh trinh, roi day len HUD qua dich vu BLE EVCarHUD 4556d001 (chung ket noi voi Waze / GOFA):
 *   - 4556d007 (nhi phan): goc toa do, duong pho quanh xe, tuyen, vi tri xe  -> navmap_on_bin()
 *   - 4556d005 (chu): D1 chi dan re (co san), E1 canh bao, N1 thong bao, L2 lan tu cam -> navmap_on_text()
 * HUD tu ve: ban do xoay theo huong xe, vach tuyen xanh, the re, vong toc do long bien, the canh bao long vong;
 * khi khong dan duong: lan 2D (nhin tu tren) / 3D (phoi canh) tu cam hanh trinh.
 * Trang nay de len tren cac man cu khi co du lieu moi (ban do: goi vi tri < 4 s; lan: L2 < 3 s), het du lieu thi tu an. */
#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

void navmap_init(void);                               /* sau khi dashboard da dung xong (trong khoa LVGL) */
/* Goi tu task NimBLE (tu khoa LVGL ben trong). */
void navmap_on_bin(const uint8_t *b, size_t n);
/* true: da xu ly (E1 / N1 / L2). Goi trong task NimBLE (tu khoa). */
bool navmap_on_text(const char *s, size_t n);
/* Goi D1 da phan tich (phone_adas.c), trong khoa LVGL. */
void navmap_d1(bool on, int turn, int dist_m, int exit_n, int remain_m, int remain_min, const char *eta, const char *street);
bool navmap_active(void);                             /* trang ban do / lan dang hien */

#ifdef __cplusplus
}
#endif
