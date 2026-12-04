/* Chup anh giao dien 480x320 tren PC (khong can board): chay che do trinh dien qua bo giai ma HLP that
 * va luu vai khung hinh ra file BMP. Xem tools/pc_preview/build.sh. */
#include "lvgl.h"
#include "dashboard.h"
#include "demo.h"
#include "gofa.h"
#include <string.h>
#include "dashboard_hlp.h"
#include "obstacle_ui.h"
#include "phone_adas.h"
#include "adas_feed.h"
#include "detect.h"
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>

void board_beep(int times) { printf("(tit %d)\n", times); }   /* tren board: loa */
static void cam_open(void) { printf("(mo xem truoc camera)\n"); }

static uint16_t fb[UI_W * UI_H];
static uint32_t now_ms;
int64_t esp_timer_get_time(void) { return (int64_t)now_ms * 1000; }
bool board_ui_lock(void) { return true; }
void board_ui_unlock(void) {}
static uint32_t tick_cb(void) { return now_ms; }

static void flush_cb(lv_display_t *d, const lv_area_t *a, uint8_t *px)
{
    const uint16_t *src = (const uint16_t *)px;
    for (int y = a->y1; y <= a->y2; y++)
        for (int x = a->x1; x <= a->x2; x++) fb[y * UI_W + x] = *src++;
    lv_display_flush_ready(d);
}

static void xa(uint8_t st, uint8_t lv, uint8_t fl, uint8_t sp, uint16_t d, uint16_t mn)   /* 1 khung xADAS HUD Link */
{
    uint8_t b[10] = {1, 0, st, lv, fl, sp, (uint8_t)d, (uint8_t)(d >> 8), (uint8_t)mn, (uint8_t)(mn >> 8)};
    xadas_frame_t f;
    if (xadas_parse(b, sizeof b, &f)) obstacle_ui_xadas(&f);
}

static void run(int ms)
{
    for (int t = 0; t < ms; t += 10) {
        now_ms += 10;
        lv_timer_handler();
    }
}

static void save_bmp(const char *path)
{
    FILE *f = fopen(path, "wb");
    if (!f) return;
    int row = UI_W * 3, size = 54 + row * UI_H;
    uint8_t h[54] = {'B', 'M'};
    memcpy(h + 2, &size, 4);
    h[10] = 54; h[14] = 40;
    int w = UI_W, hh = -UI_H;                       /* chieu cao am: tu tren xuong */
    memcpy(h + 18, &w, 4); memcpy(h + 22, &hh, 4);
    h[26] = 1; h[28] = 24;
    fwrite(h, 1, 54, f);
    for (int i = 0; i < UI_W * UI_H; i++) {
        uint16_t c = fb[i];
        uint8_t bgr[3] = {(uint8_t)((c & 0x1F) << 3), (uint8_t)(((c >> 5) & 0x3F) << 2), (uint8_t)((c >> 11) << 3)};
        fwrite(bgr, 1, 3, f);
    }
    fclose(f);
    printf("da luu %s\n", path);
}


/* 03/12: man cho kieu lich: ./preview_cal out [day|night] */
/* phone_adas_on_write nam sau XADAS_NO_UI: lam lai phan A1 / K1 o day */
static void lane_pkt(const char *s)
{
    size_t n = strlen(s);
    hlp_dash_lane_touch();
    if (!strncmp(s, "K1|", 3)) { hlp_dash_set_clock(atoll(s + 3), atoi(strrchr(s, '|') + 1), UI_TSRC_PHONE); return; }
    phone_adas_t p;
    if (!phone_adas_parse(s, n, &p)) return;
    xadas_frame_t f;
    phone_adas_to_xadas(&p, adas_feed_legal_m(p.kmh), &f);
    hlp_dash_lane(p.kmh);
    obstacle_ui_phone(&f, p.ldw, p.pl > 50 && p.pr > 50, p.level >= 3, p.why == 1 && p.level < 2);
}
static void cal_frame(const char *dir, const char *name)
{
    char p[256];
    run(700);
    snprintf(p, sizeof p, "%s/%s.bmp", dir, name);
    save_bmp(p);
}

int main(int argc, char **argv)
{
    const char *dir = argc > 1 ? argv[1] : ".";
    lv_init();
    lv_tick_set_cb(tick_cb);
    lv_display_t *d = lv_display_create(UI_W, UI_H);
    static uint16_t buf[UI_W * UI_H];
    lv_display_set_buffers(d, buf, NULL, sizeof buf, LV_DISPLAY_RENDER_MODE_PARTIAL);
    lv_display_set_flush_cb(d, flush_cb);
    int force = argc > 2 && !strcmp(argv[2], "day") ? UI_MODE_DAY : UI_MODE_NIGHT;
    ui_set_boot_night(force == UI_MODE_NIGHT);
    lv_obj_t *scr = lv_obj_create(NULL);
    lv_screen_load(scr);
    dashboard_create(scr);
    {
        lv_obj_t *m = lv_obj_create(scr);
        lv_obj_remove_style_all(m);
        lv_obj_set_size(m, 24, 24);
        lv_obj_set_style_radius(m, LV_RADIUS_CIRCLE, 0);
        lv_obj_set_style_bg_color(m, lv_color_hex(0x2A2550), 0);
        lv_obj_set_style_bg_opa(m, LV_OPA_80, 0);
        lv_obj_set_style_border_color(m, lv_color_hex(0x7C5CFF), 0);
        lv_obj_set_style_border_width(m, 1, 0);
        ui_set_mic_btn(m);
    }
    hlp_dash_init(NULL, NULL);
    obstacle_ui_init();
    ui_set_mode(force);
    run(400);

    ui_wifi_set_state(UI_WIFI_IDLE, NULL);
    cal_frame(dir, "1_chua_co_gio");

    ui_wifi_set_state(UI_WIFI_CONNECTED, "EVCar-Garage");
    ui_set_time(17, 54, 3);
    ui_set_year(2026);
    ui_set_date(2, 12);
    ui_set_weather(UI_WX_SUN, "TP.HCM · 31°C · Ít mây");
    ui_set_weather_detail(31, 66, 46, 33, 26, "Ít mây", "TP.HCM");
    cal_frame(dir, "2_co_gio_chua_noi_dt");

    ui_set_phone(true);
    run(3000);                                     /* qua man "Da ket noi" */
    lane_pkt("K1|1796219640|420");
    lane_pkt("A1|-|0|1|1|0|0|0|0|0|0");
    run(300);
    lane_pkt("A1|-|0|1|1|0|0|0|0|0|0");
    cal_frame(dir, "3_waze_va_lane");

    ui_set_weather(UI_WX_RAIN, "Hà Nội · 19°C · Mưa");
    ui_set_weather_detail(19, 88, 90, 21, 17, "Mưa", "Hà Nội");
    ui_set_time(6, 5, 6);
    ui_set_year(2027);
    ui_set_date(30, 1);
    lane_pkt("A1|-|0|1|1|0|0|0|0|0|0");
    cal_frame(dir, "4_mua_gan_tet");

    ui_set_date(7, 2);
    ui_set_time(9, 30, 0);
    ui_set_weather(UI_WX_CLOUD, "Đà Nẵng · 24°C · Nhiều mây");
    ui_set_weather_detail(24, 75, 20, 27, 22, "Nhiều mây", "Đà Nẵng");
    lane_pkt("A1|-|0|1|1|0|0|0|0|0|0");
    cal_frame(dir, "5_mung_2_tet");

    ui_set_year(2026);
    ui_set_date(2, 9);
    ui_set_time(8, 15, 3);
    ui_set_weather(UI_WX_SUN, "TP.HCM · 33°C · Nắng");
    ui_set_weather_detail(33, 58, 10, 35, 27, "Nắng", "TP.HCM");
    cal_frame(dir, "5b_quoc_khanh");

    /* man chay khi chi co app LANE: chip LANE tren thanh tren */
    ui_set_date(2, 12);
    ui_set_year(2026);
    for (int i = 0; i < 30; i++) { lane_pkt("A1|-|0|90|88|25|0|0|0|42|0"); run(100); }
    cal_frame(dir, "6_man_chay_lane");

    /* 03/12 Traffic Light V2 (T2): xe dung den */
    static const struct { char c; int s; const char *a; const char *n; } t2[] = {
        {'R', 28, "R", "7_t2_do28_phai"}, {'R', 15, "UL", "8_t2_do15_thang_trai"}, {'G', 29, NULL, "9_t2_xanh29"},
        {'R', -1, NULL, "9b_t2_do_khong_so"}, {0, -1, "R", "9c_t2_chi_mui_ten_phai"}, {'R', 42, "LUR", "9d_t2_do42_ca_3"}};
    for (unsigned i = 0; i < sizeof t2 / sizeof t2[0]; i++) {
        obstacle_ui_tlight2(0, -1, NULL);                       /* pha moi: goc vong = 60 s do / 30 s xanh */
        if (t2[i].s >= 0) obstacle_ui_tlight2(t2[i].c, t2[i].c == 'G' ? 30 : 60, t2[i].a);
        for (int k = 0; k < 8; k++) { lane_pkt("A1|-|0|90|88|0|0|0|0|0|0"); obstacle_ui_tlight2(t2[i].c, t2[i].s, t2[i].a); run(100); }
        cal_frame(dir, t2[i].n);
    }
    /* 04/12 A1 13 truong: toi thieu theo luat + ly do (1 = o cam, 2 = canh bao) */
    if (getenv("A1LAW")) {
        obstacle_ui_tlight2(0, -1, NULL);
        run(3500);
        static const struct { const char *p, *n; } a1[] = {
            {"A1|-|0|92|90|10|-3|0|1|51|0|14|1", "a1_51_10m_nhac"}, {"A1|-|0|92|90|10|-3|0|2|51|0|14|2", "a1_51_10m_nguy_co"},
            {"A1|-|0|92|90|10|-3|0|1|51|0", "a1_51_10m_goi_cu"}, {"A1|-|0|92|90|40|-3|0|1|57|0|16|1", "a1_57_40m_nhac"}};
        for (unsigned i = 0; i < sizeof a1 / sizeof a1[0]; i++) {
            for (int k = 0; k < 10; k++) { lane_pkt(a1[i].p); run(100); }
            cal_frame(dir, a1[i].n);
        }
        return 0;
    }
    if (getenv("TLVID")) {                                      /* video: do 20 s (trai xanh toi 9 s) -> xanh 15 s; app gui T1 roi T2 moi giay */
        static char nm[32];
        int fr = 0;
        obstacle_ui_tlight2(0, -1, NULL);
        for (int t = 0; t < 36; t++) {
            char c = t < 21 ? 'R' : 'G';
            int sec = t < 21 ? 20 - t : 35 - t;
            char t1[16], t2b[24];
            snprintf(t1, sizeof t1, "T1|%c|%d", c, sec);
            snprintf(t2b, sizeof t2b, "T2|%c|%d|%s", c, sec, t < 12 ? "L" : "-");
            for (int q = 0; q < 4; q++) {
                if (q == 0) { (void)t1; (void)t2b; obstacle_ui_tlight(c, sec); obstacle_ui_tlight2(c, sec, t < 12 ? "L" : NULL); }
                lane_pkt("A1|-|0|90|88|0|0|0|0|0|0");
                run(250);
                snprintf(nm, sizeof nm, "v%04d", fr++);
                char p[256];
                snprintf(p, sizeof p, "%s/%s.bmp", dir, nm);
                save_bmp(p);
            }
        }
    }
    return 0;
}
