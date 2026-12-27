/* EVCarHUD P4 - giao dien LVGL 9 cho man hinh 3.5" ngang 480x320.
 * Giao dien chi nhan du lieu qua cac ham ui_set_*, khong goi truc tiep phan cung hay giao thuc
 * (dashboard_hlp.c giai ma Waze Mod HLP/1 roi goi vao day). Moi ham phai goi trong khoa LVGL (board_ui_lock). */
#ifndef DASHBOARD_H
#define DASHBOARD_H

#if defined(__has_include)
#  if __has_include("lvgl.h")
#    include "lvgl.h"
#  else
#    include "lvgl/lvgl.h"
#  endif
#else
#  include "lvgl.h"
#endif
#include <stdbool.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define UI_W 480
#define UI_H 320

/* Canh bao sap toi (ma theo HLP `alr`, 0..81). dist/value = -1 neu khong co. */
typedef struct {
    int code;
    int dist;      /* met */
    int value;     /* km/h, chi co voi SPEED_DROP (8) */
    int jam_min;   /* 07/12: ket xe (6) - so phut tre (HLP alrM / alrs.m), <= 0 khong co */
} ui_alert_t;

enum { UI_CHIP_NONE = 0, UI_CHIP_CAMERA = 1, UI_CHIP_NOPASS = 2 };
enum { UI_GPS_GOOD = 0, UI_GPS_WEAK, UI_GPS_LOST };
enum { UI_MODE_AUTO = 0, UI_MODE_DAY = 1, UI_MODE_NIGHT = 2 };
enum { UI_LEVEL_OK = 0, UI_LEVEL_NEAR = 1, UI_LEVEL_OVER = 2 };   /* toc do so voi gioi han */

void dashboard_create(lv_obj_t *screen);
lv_obj_t *ui_screen(void);                               /* man bang dieu khien (dashboard_create) */
void ui_set_nav_app(bool on);                   /* 22/12: o "NAV" tren thanh trang thai khi app Nav dang gui */
bool ui_ext_nav(void);                          /* 22/12: Waze/GOFA noi thang HUD dang dan duong */
int ui_get_limit(void);                         /* 22/12: bien toc do dang ap dung (0: khong co) */
bool ui_get_alert(ui_alert_t *out);
bool ui_get_alert_n(int i, ui_alert_t *out);    /* 23/12: canh bao thu i (0 gan nhat) */
bool ui_on_standby(void);
bool ui_on_drive(void);                         /* 23/12: dang o man chay/dan duong cua bang dieu khien (khong cai dat) */
typedef struct {                                /* 23/12: tin dan duong dang hien (Waze/GOFA noi thang / app Lan) */
    int turn, dist, exit_n;
    char street[64];
    char eta[8];
    int rem_m, rem_min;
    int ln_n;
    uint8_t ln_dir[10], ln_sel[10];
    int min_kmh;
} ui_nav_info_t;
bool ui_get_nav(ui_nav_info_t *out);            /* false: khong dan duong */                       /* 23/12: dang o man cho (khong mo cai dat) */
void ui_standby_portrait(bool on);              /* 23/12: man cho doc 320x480 (navmap da xoay panel) */
void ui_below_settings(lv_obj_t *o);                     /* dat o duoi trang cai dat (nhung tren bang dieu khien) */
enum { UI_SRC_WAZE = 0, UI_SRC_GOFA = 1 };              /* nguon du lieu dan duong (chon trong cai dat > Ket noi) */
/* Ngay/Dem luc bat may (truoc ui_splash_create): man khoi dong dung theme nay; Tu dong ma chua co gio cung giu theme nay */
void ui_set_boot_night(bool night);
lv_obj_t *ui_splash_create(const char *version, int source);   /* man chao: logo + "Ket noi voi" Waze/GOFA (chua nap) */
lv_obj_t *ui_partner_tile(lv_obj_t *parent, int source, int size);   /* o logo Waze / GOFA */

/* --- toc do / dong ho --- */
void ui_set_speed(int kmh);
void ui_set_speed_limit(int kmh);                 /* 0 = chua biet: an bien, khong canh bao */
void ui_set_phone_limit(int kmh);                 /* bien doc tu camera app Lan (goi S1), dung khi Waze/GOFA khong co */
void ui_set_time(int hour, int minute, int wday); /* wday: 0 = Chu nhat ... 6 = Thu bay, -1 = chua biet */
int ui_get_speed(void);
void ui_hold_drive(bool on);                      /* true: giu man chay (khong ve man cho) - den giao thong app LANE */
void ui_beep(int times);                         /* 22/12: tit (theo cong tac am bao) */
const char *ui_alert_label(const ui_alert_t *a); /* 22/12: ten canh bao tieng Viet */
bool ui_is_night(void);                          /* giao dien dang Dem (canh bao vat can lay mau theo) */
/* Canh bao vat can phuong an E: vi tri bien gioi han dang hien (toa do man hinh) + gia tri bien.
 * hide = true: an bien (o vat can de len cho do), false: hien lai. Tra ve false neu man hien tai khong co bien (man cho). */
int ui_speed_right(void);                              /* mep phai so toc do (o canh bao khong de len so) */
bool ui_sign_slot(lv_area_t *a, int *lim, bool hide);
bool ui_xa_slot(lv_area_t *a);                       /* bo cuc 2 cot: o xADAS duoi the bien (false: man nay khong co) */
void ui_set_date(int day, int month);
void ui_set_year(int year);                          /* 03/12: goi truoc ui_set_date; man cho kieu lich (am lich, Tet) */
/* 03/12 man cho kieu lich: thoi tiet chi tiet tu open-meteo. Gia tri khong co: UI_WX_NA. */
#define UI_WX_NA (-999)
void ui_set_weather_detail(int temp_c, int humidity, int rain_pct, int tmax, int tmin, const char *cond, const char *city);
/* 03/12: app LANE (4556d005) dang gui goi: o nguon "LANE" sang tren thanh tren va man cho */
void ui_set_lane(bool live);
bool ui_get_clock(int *h, int *m);                /* false: chua co gio */
enum { UI_TSRC_NONE = 0, UI_TSRC_RTC = 1, UI_TSRC_PHONE = 2, UI_TSRC_NTP = 3 };   /* nguon gio, thap -> cao */
void ui_set_time_source(int src);                 /* man cho: o "Gio: Wi-Fi / dien thoai / RTC" */

/* --- Wi-Fi + thoi tiet (man cho) ---
 * Giao dien chi ve; wifi_link.c (board) lam viec that qua cac hook. Cham bieu tuong Wi-Fi hoac dai vang o man cho:
 * mo trang Wi-Fi (bat/tat, do mang, nhap mat khau bang ban phim tren man hinh). */
enum { UI_WIFI_OFF = 0, UI_WIFI_IDLE, UI_WIFI_CONNECTING, UI_WIFI_CONNECTED, UI_WIFI_FAIL };
typedef struct {
    char ssid[33];
    int rssi;                                     /* dBm */
    bool lock;                                    /* co mat khau */
    bool saved;                                   /* da luu: cham la ket noi, khong hoi mat khau */
} ui_wifi_ap_t;
typedef struct {
    void (*enable)(bool on);                      /* cong tac Wi-Fi */
    void (*scan)(void);                           /* do mang: tra ket qua bang ui_wifi_scan_done */
    void (*join)(const char *ssid, const char *pass);   /* ket noi + luu NVS; pass NULL: dung mat khau da luu */
    void (*forget)(const char *ssid);             /* quen mang da luu */
} ui_wifi_hooks_t;
void ui_set_wifi_hooks(const ui_wifi_hooks_t *h);
void ui_wifi_set_state(int state, const char *ssid);   /* UI_WIFI_*; ssid: mang dang/da ket noi */
void ui_wifi_fail_hint(const char *hint);              /* ly do lan ket noi Wi-Fi hong gan nhat (goi truoc UI_WIFI_FAIL) */
void ui_wifi_scan_done(const ui_wifi_ap_t *aps, int n);
void ui_open_wifi(void);
void ui_wifi_test_pass(const char *ssid, const char *pwd, bool err);   /* chi de chup anh xem truoc */
void ui_wifi_test_press(char c);
void ui_wifi_test_key(const char *lab, bool up);
void ui_wifi_test_show(bool on);                                     /* preview: cham giu 1 phim */
extern int wf_kb_style;                                            /* 27/12 kieu ban phim Wi-Fi doc */
void ui_wifi_test_join(void);
enum { UI_WX_NONE = 0, UI_WX_SUN, UI_WX_CLOUD, UI_WX_RAIN, UI_WX_STORM, UI_WX_FOG };
void ui_set_weather(int kind, const char *text);  /* kind UI_WX_NONE: "Chua co thoi tiet"; text vd "TP. Ho Chi Minh · 31°C · Nang" */

/* --- du lieu dan duong (Waze HLP) --- */
void ui_set_nav(bool active, int turn, int dist_m, int exit_n, const char *street, int turn2);
void ui_set_route(const char *eta, int remaining_m, int remaining_min);
/* 07/12: chi dan lan (HLP `lan`): dir/sel bitmask theo HLP, n = 0 xoa. Hien thay hang gio den khi dang dan duong. */
void ui_set_lanes(const uint8_t *dir, const uint8_t *sel, int n);
/* 07/12: toc do toi thieu km/h (HLP `min`), 0 = khong co: bien tron xanh nho canh bien gioi han */
void ui_set_min_speed(int kmh);
/* App EVCarHUD Lan dan theo tuyen (goi D1): uu tien hon Waze / GOFA / tram sac; on=false: het dan duong. Tu bo sau 15 s im. */
void ui_phone_nav(bool on, int turn, int dist_m, int exit_n, int remaining_m, int remaining_min, const char *eta,
                  const char *street);   /* eta rong va remaining <= 0: hien dong ho */
void ui_set_alerts(const ui_alert_t *alerts, int n);   /* gan -> xa; n = 0: khong co canh bao */
void ui_set_chip(int kind, const char *text);
void ui_set_signal(bool ok);                           /* false: chua co du lieu tu dien thoai -> man cho */
void ui_set_phone(bool connected);                     /* dien thoai noi Bluetooth (man cho: "Da ket noi dien thoai") */
void ui_set_waze(bool on);                             /* false: chi co toc do GPS, chua co du lieu Waze */
void ui_set_gps(int level);
void ui_set_hint(const char *text);
/* Tram sac (app Tram sac qua BLE): name NULL = xoa. side 'A' truoc, 'R' phai, 'L' trai, 'B' sau, '?' chua biet.
 * angle: goc lech do (duong = phai), UI_TS_NO_ANGLE = khong ro. mode 'N' tram gan nhat: dai giua man Bien toc do khi khong
 * co canh bao. mode 'D' tram dich (nguoi dung bam "Gui len HUD"): man dan duong (mui ten theo goc, khoang cach, ten tram),
 * ca khi dung yen; Waze dang dan duong thi uu tien Waze. Tu an sau 90 giay khong co ban tin. */
#define UI_TS_NO_ANGLE (-999)
void ui_set_station(const char *name, int dist_m, char side, int angle, int kw, int ports, int count, char mode);                    /* bo qua: man cho tu hien "Cho ket noi Waze..." */

/* --- Ngay / Dem ---
 * Tu dong: theo cam bien anh sang neu board co (ui_set_ambient), khong thi theo gio (6:00-18:00 la ngay).
 * Cham man hinh hoac bam BOOT: Tu dong -> Ngay -> Dem. */
void ui_set_mode(int mode);
void ui_set_mode_save(int mode);                 /* nhu ui_set_mode + luu NVS (app Nav doi che do) */
int ui_get_mode(void);
void ui_cycle_mode(void);
void ui_set_ambient(int dark);                         /* 1 toi, 0 sang, -1 khong co cam bien */
void ui_set_mode_hook(void (*cb)(int mode));           /* nguoi dung doi che do: de luu NVS */
void ui_set_mic_btn(lv_obj_t *btn);                    /* nut micro Mi Mi: dashboard dat tren thanh tren */
void ui_set_night_hook(void (*cb)(bool night));        /* giao dien vua doi sang Ngay/Dem: board chinh den nen */
void ui_rotate(void);                                  /* xoay 180 do (bam BOOT 2 lan khi khong mo cai dat; giu BOOT 1-3 s roi tha = mo cai dat) */
void ui_set_rotate_hook(void (*cb)(void));             /* bam BOOT 2 lan: board xoay 180 do */
void ui_set_level_hook(void (*cb)(int level));         /* UI_LEVEL_*: board bat den LED / loa */
void ui_toast(const char *text);
/* Camera USB: Cai dat > Hien thi > "Xem camera" goi cb (task LVGL); ui_cam_state: dang cam camera hay khong (dong phu) */
void ui_set_cam_hook(void (*cb)(void));
void ui_cam_state(bool connected);
/* ly do camera USB khong chay (vd thieu RAM), hien o Cai dat thay "Chua cam camera"; "" = xoa */
void ui_cam_note(const char *txt);
/* chip "CAM" tren thanh tren (canh gio): an = chua cam camera; vang = dang tu chinh chan troi; xanh = san sang; do = loi */
enum { UI_CAM_OFF = 0, UI_CAM_CALIB, UI_CAM_OK, UI_CAM_ERR };
void ui_cam_status(int st);
/* chip xADAS tren thanh tren, canh chip CAM (khoang cach xe truoc tu app xADAS qua BLE, xadas.c): text NULL/"" = an.
 * mau: UI_XA_* (xanh la an toan, vang gan, do qua gan, xanh duong chua phan duoc, xam cho/khong co so) */
enum { UI_XA_GREY = 0, UI_XA_GREEN, UI_XA_AMBER, UI_XA_RED, UI_XA_CYAN, UI_XA_WARN };
void ui_xadas_chip(const char *text, int color);
/* --- loa ---
 * Tieng tit theo trang thai: 1 tieng khi co canh bao moi (camera, canh sat...) va khi con 100 m toi cho re;
 * 2 tieng khi vuot toc do (nhac lai moi 8 giay neu van vuot). Giu tay 5 giay tren man hinh: man cai dat am luong. */
bool ui_settings_shown(void);                          /* man cai dat dang mo */
void ui_open_settings(void);                           /* mo man cai dat am luong (giu tay 5 giay) */
void ui_open_settings_page(int page);                  /* 0 = Hien thi, 1 = Canh bao (am thanh), 2 = Ket noi, 3 = He thong */
void ui_set_version(const char *version);              /* phien ban firmware (trang He thong) */
/* --- cap nhat firmware (ota.c lam viec that) ---
 * Cai dat > He thong > "Cap nhat firmware" mo man phu: tieu de, dong chinh, dong phu, thanh tien trinh, 2 nut.
 * Mo man / bam nut: giao dien goi hook action(UI_OTA_ACT_*) trong task LVGL (ota.c chi gui lenh vao hang doi);
 * ota.c ve lai man bang ui_ota_view (giu board_ui_lock). */
enum { UI_OTA_ACT_NONE = 0, UI_OTA_ACT_OPEN, UI_OTA_ACT_CHECK, UI_OTA_ACT_INSTALL, UI_OTA_ACT_WEB, UI_OTA_ACT_WEB_STOP,
       UI_OTA_ACT_CLOSE };
enum { UI_OTA_INFO = 0, UI_OTA_OK, UI_OTA_NEW, UI_OTA_BUSY, UI_OTA_FAIL };   /* mau / bieu tuong cua dong chinh */
typedef struct {
    int tone;                                          /* UI_OTA_* */
    const char *title, *detail;                        /* dong chinh (to), dong phu (nho, nhieu dong) */
    const char *big;                                   /* dong rat to (dia chi trang tai len), NULL: an */
    int pct;                                           /* thanh tien trinh 0..100, -1: an */
    bool spin;                                         /* vong quay (dang hoi may chu) */
    const char *btn_a, *btn_b;                         /* nut chinh (xanh la) / nut phu; NULL: an */
    int act_a, act_b;                                  /* UI_OTA_ACT_* khi bam */
    bool lock;                                         /* dang ghi flash: an nut quay lai, khong cho dong cai dat */
} ui_ota_view_t;
void ui_set_ota_hook(void (*action)(int act));
void ui_ota_view(const ui_ota_view_t *v);
void ui_ota_close(void);
void ui_ota_badge(const char *new_version);            /* trang He thong: "Co ban moi X" (NULL: xoa) */
void ui_open_ota(void);                                /* mo man cap nhat (mo luon cai dat trang He thong) */
void ui_set_rotated(bool on);                          /* trang thai xoay 180 do da luu (NVS) */
void ui_set_source(int source);                        /* nguon da luu (NVS), UI_SRC_* */
void ui_set_source_hook(void (*cb)(int source));       /* nguoi dung doi nguon: luu NVS (chay nguon moi sau khi bam RST) */
enum { UI_KEY_NEXT = 0, UI_KEY_OK = 1 };
bool ui_settings_key(int key);                         /* nut BOOT khi cai dat dang mo: 1 lan = muc ke, 2 lan = chon. false = cai dat dang dong */
void ui_gofa_debug(const char *state, const char *last);   /* che do GOFA: dai duoi man hinh hien goi Bluetooth vua nhan */
void ui_set_mac(const char *mac);                      /* MAC Bluetooth "AA:BB:.." hien o trang Ket noi (dang ky GOFA) */
void ui_test_switch(int source);                       /* chi de chup anh xem truoc: man "Da chon" + MAC */
void ui_set_wake_sens(int level);                     /* do nhay goi "Mi Mi" da luu 1..5 */
void ui_set_wake_sens_hook(void (*cb)(int level));    /* nguoi dung doi do nhay: luu NVS + ap nguong moi */
void ui_set_sound(bool on, int volume);                /* gia tri da luu (NVS), volume 10..100 */
void ui_set_beep_hook(void (*cb)(int times));          /* giao dien muon phat n tieng tit */
void ui_set_sound_hook(void (*cb)(bool on, int volume)); /* nguoi dung doi am luong: board dat loa + luu NVS */                       /* thong bao nho 2 giay o giua man hinh */

#ifdef __cplusplus
}
#endif
#endif
