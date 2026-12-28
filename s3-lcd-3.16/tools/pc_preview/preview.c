/* Chup anh giao dien 820x320 tren PC (khong can board): du lieu di qua chinh bo giai ma HLP / GOFA / xADAS that.
 * Xem tools/pc_preview/build.sh. */
#include "dashboard.h"
#include "dashboard_hlp.h"
#include "demo.h"
#include "gofa.h"
#include "xadas.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static uint16_t fb[UI_W * UI_H];
static uint32_t now_ms;
static const char *dir = ".";
static unsigned long px_cnt;
static uint32_t tick_cb(void) { return now_ms; }

static void flush_cb(lv_display_t *d, const lv_area_t *a, uint8_t *px)
{
    const uint16_t *src = (const uint16_t *)px;
    px_cnt += lv_area_get_size(a);
    for (int y = a->y1; y <= a->y2; y++)
        for (int x = a->x1; x <= a->x2; x++) fb[y * UI_W + x] = *src++;
    lv_display_flush_ready(d);
}

static void run(int ms)
{
    for (int t = 0; t < ms; t += 10) { now_ms += 10; lv_timer_handler(); }
}

static void shot(const char *name)
{
    char path[256];
    snprintf(path, sizeof path, "%s/%s.bmp", dir, name);
    FILE *f = fopen(path, "wb");
    if (!f) return;
    int row = UI_W * 3, size = 54 + row * UI_H, w = UI_W, hh = -UI_H;
    uint8_t h[54] = {'B', 'M'};
    memcpy(h + 2, &size, 4);
    h[10] = 54; h[14] = 40;
    memcpy(h + 18, &w, 4); memcpy(h + 22, &hh, 4);
    h[26] = 1; h[28] = 24;
    fwrite(h, 1, 54, f);
    for (int i = 0; i < UI_W * UI_H; i++) {
        uint16_t c = fb[i];
        uint8_t r = c >> 11, g = (c >> 5) & 0x3F, b = c & 0x1F;
        uint8_t bgr[3] = {(uint8_t)(b << 3 | b >> 2), (uint8_t)(g << 2 | g >> 4), (uint8_t)(r << 3 | r >> 2)};
        fwrite(bgr, 1, 3, f);
    }
    fclose(f);
}

static void hlp(const char *fields)                                /* 1 tin `s` cua Waze Mod */
{
    static unsigned ts;
    char l[900];
    int n = snprintf(l, sizeof l, "{\"v\":1,\"t\":\"s\",\"ts\":%u,%s}\n", ts += 250, fields);
    hlp_dash_feed((const uint8_t *)l, (size_t)n);
}

static void xa(uint8_t st, uint8_t lv, uint8_t sp, uint16_t d, uint16_t mn)   /* 1 khung xADAS HUD Link */
{
    uint8_t b[10] = {1, 0, st, lv, 0, sp, (uint8_t)d, (uint8_t)(d >> 8), (uint8_t)mn, (uint8_t)(mn >> 8)};
    xadas_frame_t f;
    if (xadas_parse(b, sizeof b, &f)) xadas_ui_frame(&f);
}

static void both(const char *name)                                 /* chup Dem roi Ngay */
{
    char p[96];
    ui_set_mode(UI_MODE_NIGHT); run(100); snprintf(p, sizeof p, "%s_dem", name); shot(p);
    ui_set_mode(UI_MODE_DAY); run(100); snprintf(p, sizeof p, "%s_ngay", name); shot(p);
}

int main(int argc, char **argv)
{
    if (argc > 1) dir = argv[1];
    lv_init();
    lv_tick_set_cb(tick_cb);
    lv_display_t *d = lv_display_create(UI_W, UI_H);
    static uint16_t buf[UI_W * 40];
    lv_display_set_buffers(d, buf, NULL, sizeof buf, LV_DISPLAY_RENDER_MODE_PARTIAL);
    lv_display_set_flush_cb(d, flush_cb);

    lv_screen_load(ui_splash_create("0.1.0", UI_SRC_WAZE));
    run(1300);
    shot("00_logo");

    lv_obj_t *scr = lv_obj_create(NULL);
    lv_screen_load_anim(scr, LV_SCR_LOAD_ANIM_NONE, 0, 0, true);
    dashboard_create(scr);
    xadas_ui_init();
    hlp_dash_init(NULL, NULL);
    ui_set_ident("EVHUD-316", "0.1.0");
    ui_set_mac("A0:B7:65:2C:4F:A6");
    run(300);
    shot("01_cho_chua_co_gio");
    hlp_dash_set_clock(1798441500, 420, UI_TSRC_RTC);
    both("02_cho_chua_noi");
    hlp_dash_on_connect();
    run(600);
    both("03_cho_da_noi");

    hlp("\"nav\":0,\"spd\":34,\"lim\":0,\"trn\":0,\"st\":\"\",\"alrs\":[]");
    both("10_chi_co_gps");
    hlp("\"nav\":0,\"spd\":48,\"lim\":60,\"trn\":0,\"st\":\"Nguyễn Văn Linh\",\"alrs\":[]");
    both("11_chay");
    hlp("\"nav\":0,\"spd\":48,\"lim\":60,\"trn\":0,\"st\":\"Nguyễn Văn Linh\",\"alrs\":[{\"k\":2,\"d\":300}]");
    both("12_chay_1_canh_bao");
    hlp("\"nav\":0,\"spd\":67,\"lim\":60,\"min\":40,\"trn\":0,\"st\":\"Đại lộ Võ Văn Kiệt (Làn hỗn hợp)\",\"alrs\":[{\"k\":40,\"d\":250},{\"k\":23,\"d\":600}]");
    both("13_chay_qua_toc_do");
    hlp("\"nav\":0,\"spd\":112,\"lim\":120,\"trn\":0,\"st\":\"Cao tốc TP.HCM – Long Thành\",\"alrs\":[{\"k\":19,\"d\":5200},{\"k\":20,\"d\":18000},{\"k\":81,\"d\":700}]");
    xa(1, 1, 112, 92, 70);
    both("14_cao_toc");
    xa(1, 3, 112, 42, 70);
    both("15_xadas_qua_gan");
    xa(0, 0, 72, 0xFFFF, 0xFFFF);
    xadas_ui_frame(NULL);

    hlp("\"nav\":1,\"spd\":36,\"lim\":50,\"trn\":3,\"trn2\":2,\"dst\":600,\"st\":\"Nguyễn Trãi\",\"st2\":\"Nguyễn Hữu Thọ\",\"eta\":\"20:05\",\"rm\":6700,\"rmin\":19,\"alrs\":[]");
    run(100);
    hlp("\"nav\":1,\"spd\":36,\"lim\":50,\"trn\":3,\"trn2\":2,\"dst\":280,\"st\":\"Nguyễn Trãi\",\"st2\":\"Nguyễn Hữu Thọ\",\"eta\":\"20:05\",\"rm\":6700,\"rmin\":19,\"alrs\":[]");
    both("20_dan_duong");
    hlp("\"nav\":1,\"spd\":36,\"lim\":50,\"trn\":3,\"trn2\":2,\"dst\":180,\"st\":\"Nguyễn Trãi\",\"st2\":\"Nguyễn Hữu Thọ\",\"eta\":\"20:05\",\"rm\":6700,\"rmin\":19,"
        "\"lan\":[[2,0],[1,0],[33,32],[32,32]],\"alrs\":[{\"k\":3,\"d\":160}]");
    both("21_dan_duong_lan");
    hlp("\"nav\":1,\"spd\":104,\"lim\":100,\"trn\":2,\"dst\":12400,\"st\":\"Cao tốc\",\"st2\":\"Đường dẫn Cao tốc TP.HCM – Long Thành – Dầu Giây\",\"eta\":\"07:15\",\"rm\":126000,\"rmin\":112,\"lan\":[],\"alrs\":[{\"k\":6,\"d\":1200,\"m\":8}]");
    both("22_dan_duong_dai");
    hlp("\"nav\":1,\"spd\":92,\"lim\":100,\"min\":60,\"trn\":5,\"dst\":12400,\"st\":\"Cao tốc\",\"st2\":\"Đường dẫn Cao tốc TP.HCM – Long Thành – Dầu Giây\",\"eta\":\"07:15\",\"rm\":126000,\"rmin\":112,\"lan\":[],\"alrs\":[{\"k\":6,\"d\":1200,\"m\":8}]");
    both("25_cao_toc_toi_thieu");
    hlp("\"nav\":1,\"spd\":0,\"lim\":50,\"trn\":2,\"dst\":90,\"st\":\"a\",\"st2\":\"Lê Văn Lương\",\"eta\":\"20:05\",\"rm\":6700,\"rmin\":19,\"alrs\":[]");
    ui_tlight('R', 24);
    both("23_dan_duong_den_do");
    run(3100);                                                     /* nav 0 ngay sau nav 1 (< 3 s) bi bo qua */
    hlp("\"nav\":0,\"spd\":0,\"lim\":50,\"trn\":0,\"st\":\"Nguyễn Văn Linh\",\"alrs\":[{\"k\":1,\"d\":450}]");
    ui_tlight('G', 18);
    both("24_den_xanh");
    ui_tlight(0, -1);
    hlp_dash_on_disconnect();
    run(4000);

    demo_start();                                                  /* che do trinh dien: chay het cac muc, khong duoc sap */
    for (int i = 1; demo_step_ms(i) > 0; i++) run(demo_step_ms(i));
    demo_stop();
    run(400);

    ui_set_source(UI_SRC_GOFA);                                    /* gia lap app GOFA: ban tin protobuf */
    gofa_connected(true);
    static const uint8_t spd[] = {0x08, 45}, sg[] = {0x08, 5, 0x10, 33, 0x18, 0xAC, 0x02};
    static const uint8_t nav[] = {0x08, 2, 0x20, 4, 0x28, 0x96, 0x01};     /* app GOFA khong gui ten duong */
    char sum[96];
    gofa_handle(GOFA_CHR_SPEED, spd, sizeof spd, sum, sizeof sum);
    gofa_handle(GOFA_CHR_SIGN, sg, sizeof sg, sum, sizeof sum);
    run(300);
    both("30_gofa_chay");
    gofa_handle(GOFA_CHR_NAV, nav, sizeof nav, sum, sizeof sum);
    run(300);
    both("31_gofa_dan_duong");
    gofa_connected(false);
    ui_set_source(UI_SRC_WAZE);
    ui_set_mode(UI_MODE_NIGHT);
    ui_open_settings();
    run(200);
    ui_settings_key(UI_KEY_NEXT);
    run(200);
    shot("40_cai_dat");
    ui_settings_key(UI_KEY_OK);
    run(200);
    shot("41_doi_nguon");
    ui_settings_key(UI_KEY_NEXT);
    ui_settings_key(UI_KEY_NEXT); ui_settings_key(UI_KEY_NEXT); ui_settings_key(UI_KEY_NEXT);
    ui_settings_key(UI_KEY_OK);                                    /* muc "Dong" */
    run(200);
    printf("cai dat dong: %s\n", ui_settings_shown() ? "SAI" : "dung");

    run(3100);
    hlp_dash_on_connect();                                         /* do luong ve lai khi toc do doi 1 don vi */
    hlp("\"nav\":0,\"spd\":48,\"lim\":60,\"trn\":0,\"st\":\"A\",\"alrs\":[]");
    for (int i = 0; i < 8; i++) {                                  /* doi thong bao "da ket noi" tat han */
        run(500);
        hlp("\"nav\":0,\"spd\":48,\"lim\":60,\"trn\":0,\"st\":\"A\",\"alrs\":[]");
    }
    px_cnt = 0;
    hlp("\"nav\":0,\"spd\":48,\"lim\":60,\"trn\":0,\"st\":\"A\",\"alrs\":[]");
    run(100);
    printf("tin giong het: ve lai %lu px\n", px_cnt);
    px_cnt = 0;
    hlp("\"nav\":0,\"spd\":49,\"lim\":60,\"trn\":0,\"st\":\"A\",\"alrs\":[]");
    run(100);
    printf("doi toc do: ve lai %lu / %d px\n", px_cnt, UI_W * UI_H);
    return 0;
}
