/* Quay tung trang chuc nang thanh chuoi khung hinh (25 hinh/giay) de duyet tren canvas: out/film/<trang>_<dem|ngay>.raw (RGB565).
 * Dung chinh ma giao dien cua firmware. Xem film.py. */
#define main preview_main
#include "preview.c"
#undef main
#include "ota_ui.h"
#include <stdarg.h>

static FILE *rec;
static void go(int ms)                                             /* chay ms; dang quay thi ghi 1 khung moi 40 ms */
{
    for (int t = 0; t < ms; t += 40) { run(40); if (rec) fwrite(fb, 1, sizeof fb, rec); }
}
static void hlpf(const char *fmt, ...)
{
    char b[700];
    va_list v;
    va_start(v, fmt);
    vsnprintf(b, sizeof b, fmt, v);
    va_end(v);
    hlp(b);
}
static int mix(int a, int b, int i, int n) { return a + (b - a) * i / n; }

#define CLK 1798441500                                             /* 14:05 28/12 */
static void idle(void)                                             /* ve man cho, da co gio, chua noi */
{
    ui_tlight(0, -1);
    xadas_ui_frame(NULL);
    hlp_dash_on_disconnect();
    hlp_dash_set_clock(CLK, 420, UI_TSRC_PHONE);
    run(4000);
}
static void linked(void) { hlp_dash_on_connect(); hlp_dash_set_clock(CLK, 420, UI_TSRC_PHONE); run(600); }

#define CRUISE "\"nav\":0,\"lim\":60,\"trn\":0,\"st\":\"Nguyễn Văn Linh\""
#define NAV "\"nav\":1,\"st\":\"Nguyễn Trãi\",\"eta\":\"20:05\""
static void cruise(int spd) { hlpf(CRUISE ",\"spd\":%d,\"alrs\":[]", spd); }

static void s_wait(void) { idle(); }
static void p_wait(void) { go(4000); }
static void p_link(void) { go(800); hlp_dash_on_connect(); hlp_dash_set_clock(CLK + 57, 420, UI_TSRC_PHONE); go(5200); }
static void p_gps(void) { linked(); go(600); for (int i = 0; i <= 18; i++) { hlpf("\"nav\":0,\"spd\":%d,\"lim\":0,\"trn\":0,\"st\":\"\",\"alrs\":[]", mix(12, 34, i, 18)); go(240); } }
static void s_run(void) { idle(); linked(); cruise(42); run(600); }
static void p_run(void) { for (int i = 0; i <= 20; i++) { cruise(mix(42, 53, i, 20)); go(240); } }
static void p_alert(void)
{
    for (int i = 0; i < 4; i++) { cruise(48); go(240); }
    for (int i = 0; i <= 10; i++) { hlpf(CRUISE ",\"spd\":48,\"alrs\":[{\"k\":2,\"d\":%d}]", mix(400, 270, i, 10) / 10 * 10); go(240); }
    for (int i = 0; i <= 12; i++) { hlpf(CRUISE ",\"spd\":46,\"alrs\":[{\"k\":2,\"d\":%d},{\"k\":23,\"d\":%d}]", mix(260, 120, i, 12) / 10 * 10, mix(600, 460, i, 12) / 10 * 10); go(240); }
}
static void p_over(void) { for (int i = 0; i <= 24; i++) { cruise(i < 16 ? mix(55, 67, i, 16) : mix(67, 57, i - 16, 8)); go(240); } }
static void nav(int spd, int d, const char *x) { hlpf(NAV ",\"spd\":%d,\"lim\":50,\"trn\":3,\"trn2\":2,\"dst\":%d,\"st2\":\"Nguyễn Hữu Thọ\",\"rm\":6700,\"rmin\":19%s", spd, d, x); }
static void p_nav(void)
{
    for (int i = 0; i < 4; i++) { cruise(42); go(240); }
    for (int i = 0; i <= 20; i++) { nav(38, mix(420, 180, i, 20) / 10 * 10, ",\"alrs\":[]"); go(240); }
    for (int i = 0; i <= 7; i++) { hlpf("\"nav\":1,\"st\":\"Nguyễn Hữu Thọ\",\"eta\":\"20:05\",\"spd\":34,\"lim\":50,\"trn\":2,\"dst\":%d,\"st2\":\"Lê Văn Lương\",\"rm\":6300,\"rmin\":18,\"alrs\":[]", mix(900, 850, i, 7)); go(240); }
}
static void s_nav(void) { idle(); linked(); nav(38, 260, ",\"alrs\":[]"); run(600); }
static void p_lane(void)
{
    for (int i = 0; i < 4; i++) { nav(38, 260 - i * 5, ",\"alrs\":[]"); go(240); }
    for (int i = 0; i <= 16; i++) { nav(36, mix(240, 90, i, 16) / 10 * 10, ",\"lan\":[[2,0],[1,0],[33,32],[32,32]],\"alrs\":[]"); go(240); }
}
static void hwya(const char *a) { hlpf("\"nav\":1,\"spd\":92,\"lim\":100,\"min\":60,\"trn\":5,\"dst\":12400,\"st\":\"Cao tốc\",\"st2\":\"Đường dẫn Cao tốc TP.HCM – Long Thành – Dầu Giây\",\"eta\":\"07:15\",\"rm\":126000,\"rmin\":112,\"lan\":[],\"alrs\":[%s]", a); }
static void s_hwy(void) { idle(); linked(); hwya(""); run(700); }
static void p_hwy(void)
{
    for (int i = 0; i < 5; i++) { hwya("{\"k\":19,\"d\":5200},{\"k\":20,\"d\":18000}"); go(240); }
    for (int i = 0; i <= 13; i++) { char b[120]; snprintf(b, sizeof b, "{\"k\":6,\"d\":%d,\"m\":8},{\"k\":19,\"d\":5200},{\"k\":20,\"d\":18000}", mix(1400, 1000, i, 13)); hwya(b); go(240); }
}
static void s_light(void) { idle(); linked(); cruise(20); run(500); cruise(0); }
static void p_light(void)
{
    for (int i = 0; i < 6; i++) { cruise(0); ui_tlight('R', 6 - i); for (int k = 0; k < 4; k++) { cruise(0); go(240); } go(40); }
    for (int i = 0; i < 2; i++) { ui_tlight('G', 30 - i); for (int k = 0; k < 4; k++) { cruise(i * 12); go(240); } go(40); }
}
static void s_xa(void) { idle(); linked(); cruise(56); run(600); }
static void p_xa(void)
{
    for (int i = 0; i <= 26; i++) {
        int d = i < 18 ? mix(62, 14, i, 18) : mix(14, 48, i - 18, 8);
        cruise(56);
        xa(1, d < 24 ? 3 : d < 36 ? 2 : 1, 56, (uint16_t)d, 30);
        go(240);
    }
}
static void s_gofa(void) { idle(); ui_set_source(UI_SRC_GOFA); gofa_connected(true); run(300); }
static void p_gofa(void)
{
    char sum[96];
    for (int i = 0; i <= 24; i++) {
        uint8_t spd[] = {0x08, (uint8_t)mix(38, 45, i, 24)}, sg[] = {0x08, 5, 0x10, 33, 0x18, (uint8_t)(0x80 | (300 - i * 5) % 128), (uint8_t)((300 - i * 5) / 128)};
        gofa_handle(GOFA_CHR_SPEED, spd, sizeof spd, sum, sizeof sum);
        if (i > 3) gofa_handle(GOFA_CHR_SIGN, sg, sizeof sg, sum, sizeof sum);
        uint8_t nv[] = {0x08, 2, 0x20, 4, 0x28, (uint8_t)(0x80 | (250 - i * 5) % 128), (uint8_t)((250 - i * 5) / 128)};
        if (i > 10) gofa_handle(GOFA_CHR_NAV, nv, sizeof nv, sum, sizeof sum);
        go(240);
    }
}
static void s_set(void) { gofa_connected(false); ui_set_source(UI_SRC_WAZE); idle(); ui_open_settings(); run(200); }
static void p_set(void) { go(900); for (int i = 0; i < 4; i++) { ui_settings_key(UI_KEY_NEXT); go(800); } }
static void s_src(void) { s_set(); }
static void p_src(void) { go(700); ui_settings_key(UI_KEY_NEXT); go(900); ui_settings_key(UI_KEY_OK); go(3000); }
static void s_ota(void) { ui_settings_key(UI_KEY_NEXT); run(200); ui_open_settings(); idle(); while (ui_settings_shown()) { for (int i = 0; i < 4; i++) ui_settings_key(UI_KEY_NEXT); ui_settings_key(UI_KEY_OK); run(100); } }
static void p_ota(void)
{
    ota_ui_show("Đang cập nhật firmware", 0, "Giữ điện thoại gần HUD, không tắt nguồn");
    for (int i = 0; i <= 20; i++) { ota_ui_show("Đang cập nhật firmware", i * 5, "Giữ điện thoại gần HUD, không tắt nguồn"); go(160); }
    ota_ui_show("Đang kiểm tra firmware...", 100, "Không tắt nguồn HUD"); go(1000);
    ota_ui_hide();
}

static const struct { const char *name; void (*setup)(void), (*play)(void); } PG[] = {
    {"03_cho", s_wait, p_wait}, {"04_ket_noi", s_wait, p_link}, {"05_gps", s_wait, p_gps}, {"06_chay", s_run, p_run},
    {"07_canh_bao", s_run, p_alert}, {"08_qua_toc_do", s_run, p_over}, {"09_dan_duong", s_run, p_nav}, {"10_lan", s_nav, p_lane},
    {"11_cao_toc", s_hwy, p_hwy}, {"12_den", s_light, p_light}, {"13_xadas", s_xa, p_xa}, {"14_gofa", s_gofa, p_gofa},
    {"15_cai_dat", s_set, p_set}, {"16_doi_nguon", s_src, p_src}, {"17_cap_nhat", s_ota, p_ota},
};

static void open_rec(const char *n, const char *m) { char p[200]; snprintf(p, sizeof p, "%s/%s%s.raw", dir, n, m); rec = fopen(p, "wb"); }
static void close_rec(void) { if (rec) fclose(rec); rec = NULL; }

int main(int argc, char **argv)
{
    if (argc > 1) dir = argv[1];
    lv_init();
    lv_tick_set_cb(tick_cb);
    lv_display_t *d = lv_display_create(UI_W, UI_H);
    static uint16_t buf[UI_W * 40];
    lv_display_set_buffers(d, buf, NULL, sizeof buf, LV_DISPLAY_RENDER_MODE_PARTIAL);
    lv_display_set_flush_cb(d, flush_cb);
    lv_screen_load(ui_splash_create("0.2.0", UI_SRC_WAZE));
    open_rec("01_logo", ""); go(1600); close_rec();
    lv_obj_t *scr = lv_obj_create(NULL);
    dashboard_create(scr);
    xadas_ui_init();
    hlp_dash_init(NULL, NULL);
    ui_set_ident("EVHUD-316", "0.2.0");
    ui_set_mac("A0:B7:65:2C:4F:A6");
    hlp_dash_set_clock(CLK, 420, UI_TSRC_RTC);
    ui_set_mode(UI_MODE_NIGHT);
    open_rec("02_loading", "");
    static const char *const ST[] = {"Đọc đồng hồ", "Dựng giao diện", "Bật Bluetooth", "Sẵn sàng"};
    static const int PC[] = {25, 55, 80, 100};
    for (int i = 0; i < 4; i++) { ui_splash_progress(PC[i], ST[i]); go(400); }
    lv_screen_load_anim(scr, LV_SCR_LOAD_ANIM_FADE_IN, 300, 0, true);
    go(1400);
    close_rec();
    for (int pass = 0; pass < 4; pass++)                           /* xADAS quay sau cung: da tung ket noi thi the "Mat xADAS" o lai */
        for (unsigned i = 0; i < sizeof PG / sizeof PG[0]; i++) {
            int m = pass & 1;
            if ((PG[i].play == p_xa) != (pass >= 2)) continue;
            ui_set_mode(m ? UI_MODE_DAY : UI_MODE_NIGHT);
            PG[i].setup();
            open_rec(PG[i].name, m ? "_ngay" : "_dem");
            PG[i].play();
            close_rec();
        }
    return 0;
}
