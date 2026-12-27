/* Canh bao vat can tren HUD - phuong an E "O vat can" (giao lap: /mnt/project-files/layout-hud/vat-can/):
 *   Chu y    : o vang de len cho bien gioi han (bien thu nho vao goc tren phai): hinh xe + so met + "Va cham sau x s", IM LANG.
 *              Khong dung hang o re / dai canh bao Waze o duoi. Man cho (khong co bien): dai duoi 64 px.
 *   Nguy hiem: o do chop 2 Hz + vien man hinh do chop, tit 2 tieng (nhac lai toi da 4 s mot lan; pho dong: im;
 *              vua het canh bao < 5 s ma quay lai: khong tit lai)
 *   Khan cap : ca man do "PHANH!" + so met + thoi gian va cham, tit 3 tieng moi giay
 * Ve tren lv_layer_top (de len giao dien HUD). Moi ham goi trong board_ui_lock. */
#pragma once

enum { OBS_NONE = 0, OBS_CAUTION = 1, OBS_DANGER = 2, OBS_CRITICAL = 3 };

void obstacle_ui_init(void);
/* level OBS_*; cls DET_CLS_* (detect.h); dist_m > 0; ttc_s > 0 neu dang lai gan (0 = khong) */
/* city: xe minh dang bo trong pho (< 25 km/h): chi keu o muc Khan cap */
#include <stdbool.h>
void obstacle_ui_set(int level, int cls, int dist_m, float ttc_s, bool city);
void obstacle_ui_touch(void);                      /* van nhan dien binh thuong (muc khong doi): khong tu tat */
void obstacle_ui_clear(void);                      /* tat ngay (camera rut ra), khong giu them */
int obstacle_ui_level(void);                        /* muc dang hien (OBS_*) */

/* xADAS (app Android do khoang cach xe truoc, xadas.h): f = khung moi, NULL = mat ket noi BLE.
 * Chip so met tren thanh tren luon hien khi dang dung xADAS; level 2 (gan) -> o vang Chu y (im lang),
 * level 3 (qua gan) -> o do Nguy hiem + tit. Ghep voi camera USB: lay muc cao hon. Khong co Khan cap (xADAS khong co TTC). */
#include "xadas.h"
void obstacle_ui_xadas(const xadas_frame_t *f);
/* App EVCarHUD Lan (phone_adas.c): khung da doi sang xADAS + lan lan ('-','L','R') + thay 2 vach + PHANH (muc 3). */
/* keep (04/12, A1 ly do 1): chi thieu khoang cach theo luat -> o mau cam "GIU KHOANG CACH / TOI THIEU N m", khong tit */
void obstacle_ui_phone(const xadas_frame_t *f, char ldw, bool lanes, bool crit, bool keep);
/* Camera USB cam/rut (usb_cam.c): dang cam thi camera uu tien, xADAS bi bo qua (an chip + o xADAS, khong tit theo xADAS) */
void obstacle_ui_cam(bool on);
/* 23/11: den giao thong tu app LANE (goi "T1|mau|giay", phone_adas.c). col 'R' / 'Y' / 'G', 0 = het; sec < 0 = khong doc duoc so.
 * HUD ve den 3 bong + so giay dem nguoc trong o duoi bien (thay "XE DUNG" / so met an toan); xADAS gan / qua gan van uu tien.
 * Tu bo sau 3 s khong co goi. */
void obstacle_ui_tlight(char col, int sec);
/* 03/12 Traffic Light V2 (goi T2): them mui ten xanh, arrows chuoi "L" "U" "R" (vd "UL"), NULL / "" / "-" = khong co */
void obstacle_ui_tlight2(char col, int sec, const char *arrows);
/* Kieu hien (de chup gia lap): 1 = chi o duoi bien, 2 = xe dung (< 3 km/h) thi den + so to thay so toc do. */
void obstacle_ui_tlight_style(int style);
bool obstacle_ui_tl_get(char *col, int *sec, int *arrows);   /* 23/12: den dang hien (3 s); arrows bit0 trai bit1 thang bit2 phai */
bool obstacle_ui_gap_get(int *dist, int *min, int *level);   /* 23/12: xADAS / app LANE dang do xe truoc */
