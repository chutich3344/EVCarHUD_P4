/* EVCarHUD 3.16" - giao dien LVGL 9 cho man hinh ngang dai 820x320 (Waveshare ESP32-S3-LCD-3.16).
 * Giao dien chi nhan du lieu qua cac ham ui_set_*, khong goi truc tiep phan cung hay giao thuc
 * (dashboard_hlp.c giai ma Waze Mod HLP/1, gofa.c giai ma GOFA roi goi vao day).
 * Moi ham phai goi trong khoa LVGL (board_ui_lock). */
#ifndef DASHBOARD_H
#define DASHBOARD_H

#include "lvgl.h"
#include <stdbool.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define UI_W 820
#define UI_H 320

/* Canh bao sap toi (ma theo HLP `alr`, 0..81). dist/value = -1 neu khong co. */
typedef struct {
    int code;
    int dist;      /* met */
    int value;     /* km/h, chi co voi SPEED_DROP (8) */
    int jam_min;   /* ket xe (6): so phut tre, <= 0 khong co */
} ui_alert_t;

enum { UI_CHIP_NONE = 0, UI_CHIP_CAMERA = 1, UI_CHIP_NOPASS = 2 };
enum { UI_GPS_GOOD = 0, UI_GPS_WEAK, UI_GPS_LOST };
enum { UI_MODE_AUTO = 0, UI_MODE_DAY = 1, UI_MODE_NIGHT = 2 };
enum { UI_LEVEL_OK = 0, UI_LEVEL_NEAR = 1, UI_LEVEL_OVER = 2 };   /* toc do so voi gioi han */
enum { UI_SRC_WAZE = 0, UI_SRC_GOFA = 1 };              /* nguon du lieu dan duong (chon trong cai dat) */
enum { UI_TSRC_NONE = 0, UI_TSRC_RTC = 1, UI_TSRC_PHONE = 2, UI_TSRC_NTP = 3 };   /* nguon gio, thap -> cao */

void dashboard_create(lv_obj_t *screen);
lv_obj_t *ui_screen(void);                               /* man bang dieu khien (dashboard_create) */
lv_obj_t *ui_splash_create(const char *version, int source);   /* man chao: logo + "Ket noi voi" (chua nap) */
void ui_splash_progress(int pct, const char *what);   /* thanh tien trinh duoi logo; chi goi khi man chao con hien */

/* --- toc do / dong ho --- */
void ui_set_speed(int kmh);
int ui_get_speed(void);
void ui_set_speed_limit(int kmh);                 /* 0 = chua biet: bien hien "-", khong canh bao */
void ui_set_phone_limit(int kmh);                 /* bien doc tu camera app LANE (goi S1): dung khi Waze / GOFA khong co */
void ui_set_min_speed(int kmh);                   /* toc do toi thieu (HLP `min`), 0 = khong co */
void ui_set_time(int hour, int minute, int wday); /* wday: 0 = Chu nhat ... 6 = Thu bay, -1 = chua biet */
void ui_set_year(int year);                       /* goi truoc ui_set_date */
void ui_set_date(int day, int month);
void ui_set_time_source(int src);                 /* UI_TSRC_* */

/* --- du lieu dan duong --- */
void ui_set_nav(bool active, int turn, int dist_m, int exit_n, const char *street, int turn2);
void ui_set_route(const char *eta, int remaining_m, int remaining_min);
/* chi dan lan (HLP `lan`): dir / sel bitmask, n = 0 xoa */
void ui_set_lanes(const uint8_t *dir, const uint8_t *sel, int n);
/* app EVCarHUD Lan tu dan duong (goi D1): uu tien hon Waze / GOFA; tu bo sau 15 s im */
void ui_phone_nav(bool on, int turn, int dist_m, int exit_n, int remaining_m, int remaining_min, const char *eta,
                  const char *street);
void ui_set_alerts(const ui_alert_t *alerts, int n);   /* gan -> xa; n = 0: khong co canh bao */
void ui_set_chip(int kind, const char *text);          /* bo qua: camera / cam vuot da nam trong o canh bao */
void ui_set_signal(bool ok);                           /* false: chua co du lieu tu dien thoai -> man cho */
void ui_set_phone(bool connected);                     /* dien thoai noi Bluetooth */
void ui_set_waze(bool on);                             /* false: chi co toc do GPS, chua co du lieu Waze */
void ui_set_gps(int level);                            /* UI_GPS_* */
void ui_set_lane(bool live);                           /* app LANE dang gui goi */
/* den giao thong tu app LANE (goi T1): col 'R' / 'Y' / 'G', 0 = het; sec < 0 = khong co so. Tu bo sau 3 s khong co goi. */
void ui_tlight(char col, int sec);
/* xADAS (xadas.c bao): kind -1 tat, 0 an toan, 1 gan, 2 qua gan, 3 khong co so; num/unit so met; minlab "TỐI THIỂU 55 m";
 * chip: chu chip khi khong co so; color 0 xam 1 xanh la 2 vang 3 do 4 xanh duong 5 vang; dim: nhip chop khi qua gan */
void ui_xadas_state(int kind, const char *num, const char *unit, const char *minlab, const char *chip, int color, bool dim);

/* --- Ngay / Dem --- Tu dong theo gio (6:00-18:00 la ngay). Bam BOOT: Tu dong -> Ngay -> Dem. */
void ui_set_mode(int mode);
void ui_cycle_mode(void);
bool ui_is_night(void);
void ui_set_mode_hook(void (*cb)(int mode));           /* nguoi dung doi che do: de luu NVS */
void ui_set_night_hook(void (*cb)(bool night));        /* giao dien vua doi sang Ngay/Dem: board chinh den nen */
void ui_rotate(void);                                  /* bam BOOT 2 lan khi khong mo cai dat: xoay 180 do */
void ui_set_rotate_hook(void (*cb)(void));
void ui_toast(const char *text);                       /* thong bao nho 2 giay o giua man hinh */

/* --- cai dat (board khong co cam ung: dieu khien bang nut BOOT) --- */
enum { UI_KEY_NEXT = 0, UI_KEY_OK = 1 };
void ui_open_settings(void);
bool ui_settings_shown(void);
bool ui_settings_key(int key);                         /* 1 lan = muc ke, 2 lan = chon. false = cai dat dang dong */
void ui_set_source(int source);                        /* nguon da luu (NVS), UI_SRC_* */
void ui_set_source_hook(void (*cb)(int source));       /* nguoi dung doi nguon: luu NVS */
void ui_set_restart_hook(void (*cb)(void));            /* nguoi dung dong y khoi dong lai de chay nguon moi */
void ui_set_night_bright(int percent);                 /* do sang ban dem da luu */
void ui_set_night_bright_hook(void (*cb)(int percent));
void ui_set_mac(const char *mac);                      /* MAC Bluetooth (dang ky GOFA) */
void ui_set_ident(const char *ble_name, const char *version);   /* ten Bluetooth + phien ban, hien o man cho va cai dat */

#ifdef __cplusplus
}
#endif
#endif
