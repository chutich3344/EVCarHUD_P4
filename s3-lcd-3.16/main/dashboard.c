/* EVCarHUD 3.16" - giao dien 820x320 (LVGL 9). Ba man, tu chon theo du lieu tu dien thoai:
 *
 *  Man cho: dong ho to ben trai, thu / ngay / am lich / trang thai ket noi ben phai.
 *
 *  Chay thuong:                                      Dan duong:
 *  +-14:05--Nguyen Van Linh---------[LANE][waze]-+   +-14:05-------------------------[xADAS][waze]-+
 *  | +--------+ +------------------+ +--------+  |   | +--------+ +----+ +----------------------+  |
 *  | |        | | canh bao gan nhat| |        |  |   | |        | |(50)| | mui ten   300 m  tiep |  |
 *  | |  48    | +------------------+ |  (50)  |  |   | |  48    | +----+ | ten duong             |  |
 *  | |        | | canh bao / d.ho  | |        |  |   | |        | |bien| | lan duong / tien do   |  |
 *  | |  km/h  | |                  | |        |  |   | |  km/h  | |bao | | gio den  con lai  phut|  |
 *  | +--------+ +------------------+ +--------+  |   | +--------+ +----+ +----------------------+  |
 *  +---------------------------------------------+   +---------------------------------------------+
 *
 * Cac ham ui_set_* chi ghi trang thai va danh dau "can ve"; render() ve gop mot lan moi 30 ms, chi doi thuoc tinh nao
 * thuc su khac, de LVGL ve lai it diem anh nhat (man RGB 820x320 xoay bang CPU). */
#include "dashboard.h"
#include "dashboard_signs.h"
#include "lunar.h"
#include "ui_fonts.h"
#include <stdio.h>
#include <string.h>

#define NEAR_KMH 5
#define MOVE_KMH 3                          /* >= 3 km/h: dang chay */
#define STOP_MS  30000                      /* dung yen 30 s (khong dan duong): ve man cho */
#define TL_STALE_MS 3000
#define PNAV_STALE_MS 15000
#define SET_IDLE_MS 30000                   /* cai dat: khong bam gi 30 s thi dong */

#define TOP_H  42
#define MY     46                           /* vung the: y, cao */
#define MH     266
#define SP_X   8
#define SP_W   276
#define SG_X   (SP_X + SP_W + 8)            /* cot bien gioi han */
#define SG_NW  140                          /* rong khi dan duong */
#define SG_CW  250                          /* chay thuong: bien to o cot phai, dong ho / canh bao o giua */
#define SG_CX  (UI_W - 8 - SG_CW)
#define TC_X   (SG_X + SG_NW + 8)           /* the re */
#define TC_W   (UI_W - 8 - TC_X)
#define TI_X   (SP_X + SP_W + 8)            /* cot canh bao (chay thuong) */
#define TI_W   (SG_CX - 8 - TI_X)
#define TI_H   ((MH - 8) / 2)
#define LN_MAX 8

typedef struct {
    uint32_t bg, card, card2, line, fg, dim, speed, arrow, route, ok, over, over_bg, warn, warn_bg, warn_bd;
} pal_t;
static const pal_t P_NIGHT = {
    .bg = 0x0B0E17, .card = 0x171C2C, .card2 = 0x232A40, .line = 0x2E3450, .fg = 0xFFFFFF, .dim = 0xA3ACB5,
    .speed = 0xFFB020, .arrow = 0x4DB5FF, .route = 0x38BDF8, .ok = 0x34D399, .over = 0xFF4D4F, .over_bg = 0x3E1118,
    .warn = 0xFFD400, .warn_bg = 0x332B0C, .warn_bd = 0xFFD400,
};
static const pal_t P_DAY = {
    .bg = 0xE4E7EC, .card = 0xFFFFFF, .card2 = 0xE9ECF2, .line = 0xCDD2DC, .fg = 0x10131F, .dim = 0x4B5563,
    .speed = 0x10131F, .arrow = 0x0B62C4, .route = 0x0369A1, .ok = 0x047857, .over = 0xD0161F, .over_bg = 0xFFE0E1,
    .warn = 0x92400E, .warn_bg = 0xFFF1B8, .warn_bd = 0xB45309,
};
static const pal_t *P = &P_DAY;

enum { SCR_STANDBY = 0, SCR_CRUISE, SCR_NAV };
enum { K_NONE = 0, K_XADAS, K_TLIGHT, K_ALERT, K_CLOCK };     /* noi dung o canh bao */

/* ======================= trang thai ======================= */
static int speed = -1, limit, plimit, min_kmh, level;
static int clk_h = -1, clk_m = -1, day = -1, month = -1, year = -1, wday = -1, tsrc;
static int screen = -1;
static bool sig_ok, phone, waze = true, lane, moving;
static uint32_t stop_tick;                  /* 0: khong dung yen */
static ui_alert_t al_list[4];
static int al_n;
typedef struct {
    bool on;
    int turn, dist, exit_n, turn2, rm, rmin;
    char street[96], eta[8];
} route_t;
static route_t r_app, r_lane;               /* Waze / GOFA; app LANE (goi D1) */
static uint32_t lane_nav_tick;
static uint8_t ln_dir[LN_MAX], ln_sel[LN_MAX];
static int ln_n;
static char tl_col;
static int tl_sec = -1;
static uint32_t tl_tick;
static int xs_kind = -1, xs_col;
static bool xs_dim;
static char xs_num[12], xs_unit[4], xs_lab[32], xs_chip[24];
static int mode = UI_MODE_AUTO, src = UI_SRC_WAZE, bright = 45;
static bool night;
static char mac_txt[24], ble_name[24], fw_ver[24];
static bool dirty;
static void (*mode_cb)(int), (*night_cb)(bool), (*rotate_cb)(void), (*source_cb)(int), (*restart_cb)(void), (*bright_cb)(int);

/* ======================= doi tuong ======================= */
static lv_obj_t *scr, *drive, *stby, *setp, *toast, *toast_l;
static lv_timer_t *toast_tmr;
/* thanh tren */
static lv_obj_t *t_clk, *t_street, *t_chip[3], *t_chip_l[3], *t_ct;      /* chip: 0 nguon, 1 LANE, 2 xADAS */
static lv_obj_t *t_al;                       /* cao toc: canh bao nhuong o cho bien toi thieu, len thanh tren */
static lv_obj_t *t_poi[2], *t_poi_ic[2], *t_poi_l[2];                    /* cao toc: loi ra, tram dung nghi */
/* the toc do + bien */
static lv_obj_t *c_sp, *s_num, *s_kmh, *s_bar, *c_sg, *ring, *ring_l, *minr, *minr_l;
/* the re */
static lv_obj_t *c_tc, *n_arr, *n_exit, *n_num, *n_unit, *n_next, *n_st, *n_info;
static lv_obj_t *n_ln[LN_MAX], *n_ln_im[LN_MAX][8];
/* o canh bao */
typedef struct {
    lv_obj_t *box, *img, *lab, *num, *unit, *name, *house, *lamp[3];
} tile_t;
static tile_t tile[2];
/* man cho */
static lv_obj_t *flip[2], *flip_bot[2], *flip_ln[2], *flip_l[2], *flip_f[2], *dg[3];
static lv_obj_t *b_wday, *b_date, *b_lunar, *b_div, *b_dot, *b_stat, *b_sub;
/* cai dat */
enum { S_WAZE = 0, S_GOFA, S_MODE, S_BRIGHT, S_CLOSE, S_N };
static lv_obj_t *s_title, *s_hint, *s_foot, *s_card[S_N], *s_name[S_N], *s_val[S_N], *s_foc, *rb, *rb_title, *rb_mac;
static int focus, rb_src;
static uint32_t set_tick;

/* ======================= tien ich ======================= */
static lv_color_t hx(uint32_t c) { return lv_color_hex(c); }

static lv_obj_t *mk_box(lv_obj_t *p, int x, int y, int w, int h)
{
    lv_obj_t *o = lv_obj_create(p);
    lv_obj_remove_style_all(o);
    lv_obj_set_pos(o, x, y);
    lv_obj_set_size(o, w, h);
    lv_obj_remove_flag(o, LV_OBJ_FLAG_CLICKABLE | LV_OBJ_FLAG_SCROLLABLE);
    return o;
}

static lv_obj_t *mk_fill(lv_obj_t *p, int x, int y, int w, int h, int r)
{
    lv_obj_t *o = mk_box(p, x, y, w, h);
    lv_obj_set_style_radius(o, r, 0);
    lv_obj_set_style_bg_opa(o, LV_OPA_COVER, 0);
    return o;
}

static lv_obj_t *mk_card(lv_obj_t *p, int x, int y, int w, int h)
{
    lv_obj_t *o = mk_fill(p, x, y, w, h, 16);
    lv_obj_set_style_border_width(o, 2, 0);
    lv_obj_set_style_border_opa(o, LV_OPA_COVER, 0);
    return o;
}

static lv_obj_t *mk_label(lv_obj_t *p, const lv_font_t *f, int x, int y, const char *txt)
{
    lv_obj_t *l = lv_label_create(p);
    lv_obj_set_style_text_font(l, f, 0);
    lv_obj_set_pos(l, x, y);
    lv_label_set_text(l, txt);
    return l;
}

static lv_obj_t *mk_label_w(lv_obj_t *p, const lv_font_t *f, int x, int y, int w, lv_text_align_t al)
{
    lv_obj_t *l = mk_label(p, f, x, y, "");
    lv_obj_set_width(l, w);
    lv_obj_set_height(l, f->line_height);                          /* mot dong: qua dai thi "..." */
    lv_obj_set_style_text_align(l, al, 0);
    lv_label_set_long_mode(l, LV_LABEL_LONG_DOT);
    return l;
}

static lv_obj_t *mk_image(lv_obj_t *p, int x, int y, int scale)
{
    lv_obj_t *im = lv_image_create(p);
    lv_obj_set_pos(im, x, y);
    lv_image_set_pivot(im, 0, 0);
    lv_image_set_scale(im, scale);
    return im;
}

static bool shown(lv_obj_t *o) { return !lv_obj_has_flag(o, LV_OBJ_FLAG_HIDDEN); }

static void show(lv_obj_t *o, bool on)
{
    if (on == shown(o)) return;
    if (on) lv_obj_remove_flag(o, LV_OBJ_FLAG_HIDDEN);
    else lv_obj_add_flag(o, LV_OBJ_FLAG_HIDDEN);
}

/* Dat thuoc tinh chi khi khac gia tri cu: LVGL ve lai vung cua doi tuong moi lan dat, ke ca khi khong doi gi */
/* can giua chi dat 1 lan: nhan tu can lai khi doi chu; dat lai moi lan ve se lam LVGL ve lai vo ich */
static void ctr(lv_obj_t *l) { if (lv_obj_get_style_align(l, 0) != LV_ALIGN_CENTER) lv_obj_center(l); }

static void txt(lv_obj_t *l, const char *s)
{
    if (strcmp(lv_label_get_text(l), s)) lv_label_set_text(l, s);
}
static void fnt(lv_obj_t *l, const lv_font_t *f)
{
    if (lv_obj_get_style_text_font(l, 0) != f) lv_obj_set_style_text_font(l, f, 0);
}
static void tcol(lv_obj_t *o, uint32_t c)
{
    if (!lv_color_eq(lv_obj_get_style_text_color(o, 0), hx(c))) lv_obj_set_style_text_color(o, hx(c), 0);
}
static void bcol(lv_obj_t *o, uint32_t c)
{
    if (!lv_color_eq(lv_obj_get_style_bg_color(o, 0), hx(c))) lv_obj_set_style_bg_color(o, hx(c), 0);
}
static void lcol(lv_obj_t *o, uint32_t c)                          /* mau vien */
{
    if (!lv_color_eq(lv_obj_get_style_border_color(o, 0), hx(c))) lv_obj_set_style_border_color(o, hx(c), 0);
}
static void icol(lv_obj_t *o, uint32_t c)                          /* to mau mui ten */
{
    if (lv_obj_get_style_image_recolor_opa(o, 0) != LV_OPA_COVER) lv_obj_set_style_image_recolor_opa(o, LV_OPA_COVER, 0);
    if (!lv_color_eq(lv_obj_get_style_image_recolor(o, 0), hx(c))) lv_obj_set_style_image_recolor(o, hx(c), 0);
}
/* Hieu ung lay tu ban P4 (fade_part + morph_to): hien dan va nhich len 16 px trong 0,4 s */
#define RISE_MS 400
static void rise_cb(void *o, int32_t v)
{
    lv_obj_set_style_opa(o, (lv_opa_t)v, 0);
    lv_obj_set_style_translate_y(o, 16 * (255 - v) / 255, 0);
}
static bool rising(lv_obj_t *o) { return lv_anim_get(o, rise_cb) != NULL; }
static void anim(lv_obj_t *o, lv_anim_exec_xcb_t cb, int from, int to, int ms, lv_anim_path_cb_t path)
{
    lv_anim_t a;
    lv_anim_init(&a);
    lv_anim_set_var(&a, o);
    lv_anim_set_exec_cb(&a, cb);
    lv_anim_set_values(&a, from, to);
    lv_anim_set_duration(&a, (uint32_t)ms);
    lv_anim_set_path_cb(&a, path);
    lv_anim_start(&a);
}
static void rise(lv_obj_t *o) { rise_cb(o, 0); anim(o, rise_cb, 0, 255, RISE_MS, lv_anim_path_ease_in_out); }
static void img(lv_obj_t *o, const lv_image_dsc_t *s, int px)      /* px: canh hien thi */
{
    if (lv_image_get_src(o) != s) lv_image_set_src(o, s);
    int k = px * 256 / s->header.w;
    if (lv_image_get_scale(o) != k) lv_image_set_scale(o, k);
}

static int base_y(const lv_font_t *f) { return f->line_height - f->base_line; }     /* dinh nhan -> chan chu */
static int cap_h(const lv_font_t *f)                                                /* chieu cao chu so */
{
    lv_font_glyph_dsc_t g;
    return lv_font_get_glyph_dsc(f, &g, '0', 0) ? g.box_h : f->line_height * 7 / 10;
}
static int text_w(const char *s, const lv_font_t *f) { return lv_text_get_width(s, strlen(s), f, 0); }

/* 183 -> "180" "m", 1240 -> "1,2" "km", 12400 -> "12" "km" */
static void fmt_dist(char *num, size_t nc, const char **unit, int m)
{
    if (m < 0) { num[0] = 0; *unit = ""; }
    else if (m < 995) { snprintf(num, nc, "%d", m < 50 ? m : (m + 5) / 10 * 10); *unit = "m"; }
    else if (m < 9950) { int k = (m + 50) / 100; snprintf(num, nc, "%d,%d", k / 10, k % 10); *unit = "km"; }
    else { snprintf(num, nc, "%d", (m + 500) / 1000); *unit = "km"; }
}

/* so to + don vi nho cung chan chu; cx < 0: canh trai tai x, khong thi canh giua quanh cx */
static void num_unit(lv_obj_t *n, lv_obj_t *u, const char *num, const char *unit, const lv_font_t *nf, const lv_font_t *uf,
                     int x, int cx, int y_base, uint32_t col)
{
    fnt(n, nf);
    fnt(u, uf);
    txt(n, num);
    txt(u, unit);
    int nw = text_w(num, nf), uw = unit[0] ? text_w(unit, uf) + 6 : 0;
    if (cx >= 0) x = cx - (nw + uw) / 2;
    lv_obj_set_pos(n, x, y_base - base_y(nf));
    lv_obj_set_pos(u, x + nw + 6, y_base - base_y(uf));
    tcol(n, col);
    tcol(u, col);
    show(n, true);
    show(u, unit[0] != 0);
}

static bool tl_live(void) { return tl_col && lv_tick_elaps(tl_tick) < TL_STALE_MS; }
static const route_t *route(void) { return r_lane.on ? &r_lane : &r_app; }
static bool nav_live(void) { const route_t *r = route(); return r->on && arrow_for_turn(r->turn); }
static int lim(void) { return limit > 0 ? limit : plimit; }

static const char *alert_name(int code)                            /* bang ma theo HudAlertCodec cua Waze Mod (nhu ban P4) */
{
    switch (code) {
    case 1: return "Cảnh sát";
    case 2: return "Camera tốc độ";
    case 3: return "Camera đèn đỏ";
    case 5: return "Tai nạn";
    case 6: return "Kẹt xe";
    case 7: case 38: return "Đường cấm";
    case 8: return "Giảm tốc độ";
    case 9: return "Cấm vượt";
    case 10: return "Hết cấm vượt";
    case 11: return "Giao cắt đường sắt";
    case 12: return "Trạm thu phí";
    case 13: return "Xe dừng trên đường";
    case 14: return "Công trường";
    case 15: return "Ổ gà";
    case 16: case 50: case 51: case 52: case 53: case 54: case 55: return "Thời tiết xấu";
    case 17: return "Làn bị chặn";
    case 19: return "Lối ra cao tốc";
    case 20: case 21: return "Trạm dừng nghỉ";
    case 22: case 25: return "Hết lệnh cấm";
    case 23: return "Khu đông dân cư";
    case 24: return "Hết khu dân cư";
    case 26: return "Cấm ô tô";
    case 27: return "Cấm xe máy";
    case 28: case 39: case 66: case 67: case 68: case 69: case 72: return "Cấm rẽ trái";
    case 29: case 65: case 70: case 71: case 73: return "Cấm rẽ phải";
    case 30: case 74: return "Cấm quay đầu";
    case 31: return "Cấm đi thẳng";
    case 32: return "Chỉ đi thẳng";
    case 33: return "Chỉ rẽ phải";
    case 34: return "Chỉ rẽ trái";
    case 35: return "Làn ô tô";
    case 36: return "Làn xe máy";
    case 37: return "Đường một chiều";
    case 41: return "Camera AI";
    case 40: case 42: case 43: case 44: case 45: case 46: return "Camera phạt nguội";
    case 56: return "Gờ giảm tốc";
    case 57: return "Khu trường học";
    case 58: return "Nhập làn";
    case 59: return "Đường cong";
    case 61: case 75: return "Đèn giao thông";
    case 76: return "Hết làn bên trái";
    case 77: return "Hết làn bên phải";
    case 78: return "Hết lề đường";
    case 79: return "Cầu hẹp";
    case 80: return "Vạch đi bộ nâng";
    case 81: return "Người đi bộ";
    default: return "Nguy hiểm";
    }
}

/* Bien bao tren duong (uu tien thap hon) khac su kien / camera */
static bool is_road_sign(int c)
{
    switch (c) {
    case 7: case 9: case 10: case 11: case 12: case 37: case 38: case 56: case 57: case 59: case 61: return true;
    default: return (c >= 22 && c <= 34) || (c >= 65 && c <= 75);
    }
}

/* Nhu ban P4: canh bao MOI (nguy hiem, camera, CSGT) chop 1 Hz trong 8 giay dau, sau do dung yen */
#define ALERT_BLINK_MS 8000
static uint32_t ev_new_tick;
static int ev_code;                                                /* canh bao dang chop (su kien gan nhat) */
static bool blink_dim;
static bool ev_fresh(void) { return ev_new_tick && lv_tick_elaps(ev_new_tick) < ALERT_BLINK_MS; }
static bool urgent_alert(int c) { return c != 6 && c != 12 && c != 19 && c != 20 && c != 21 && c != 35 && c != 36; }

/* Cung loai, khoang cach khong tang qua 200 m, trong 2 phut = cung mot canh bao */
static struct { int code, dist; uint32_t tick; } al_seen[8];
static bool alert_seen(int code, int dist)
{
    int old = 0;
    for (int i = 0; i < 8; i++) {
        if (al_seen[i].code == code && lv_tick_elaps(al_seen[i].tick) < 120000 &&
            (dist < 0 || al_seen[i].dist < 0 || dist <= al_seen[i].dist + 200)) {
            al_seen[i].dist = dist;
            al_seen[i].tick = lv_tick_get();
            return true;
        }
        if (al_seen[i].tick < al_seen[old].tick) old = i;
    }
    al_seen[old].code = code;
    al_seen[old].dist = dist;
    al_seen[old].tick = lv_tick_get() | 1;
    return false;
}

static bool highway(void)
{
    const char *s = r_app.street;
    return lim() >= 80 || strstr(s, "Cao tốc") || strstr(s, "cao tốc") || strstr(s, "CT.");
}

/* ======================= o canh bao ======================= */
static void build_tile(tile_t *t)
{
    t->box = mk_card(drive, 0, 0, 10, 10);
    t->img = mk_image(t->box, 0, 0, 256);
    t->lab = mk_label_w(t->box, &ui_font_txt16, 0, 0, 10, LV_TEXT_ALIGN_CENTER);
    t->num = mk_label(t->box, &ui_font_num54, 0, 0, "");
    t->unit = mk_label(t->box, &ui_font_txt20, 0, 0, "");
    t->name = mk_label_w(t->box, &ui_font_txt20, 0, 0, 10, LV_TEXT_ALIGN_LEFT);
    lv_label_set_long_mode(t->name, LV_LABEL_LONG_WRAP);
    t->house = mk_fill(t->box, 0, 0, 38, 106, 14);
    lv_obj_set_style_bg_color(t->house, hx(0x0E1020), 0);
    for (int i = 0; i < 3; i++) t->lamp[i] = mk_fill(t->house, 5, 5 + i * 34, 28, 28, LV_RADIUS_CIRCLE);
    show(t->box, false);
}

static void draw_tile(tile_t *t, int kind, const ui_alert_t *a, int x, int y, int w, int h)
{
    show(t->box, kind != K_NONE);
    if (kind == K_NONE) return;
    bool wide = w > 200;
    int iw = w - 4, ih = h - 4;                                    /* trong vien 2 px */
    lv_obj_set_pos(t->box, x, y);
    lv_obj_set_size(t->box, w, h);
    show(t->img, kind == K_ALERT);
    show(t->house, kind == K_TLIGHT);
    show(t->lab, kind == K_XADAS || kind == K_TLIGHT || (kind == K_CLOCK && wday >= 0 && day > 0));
    show(t->name, kind == K_ALERT && wide);
    uint32_t bg = P->card, bd = P->line;
    int opa = LV_OPA_COVER;

    if (kind == K_CLOCK) {
        char b[8] = "--:--", d[48] = "";
        if (clk_h >= 0) snprintf(b, sizeof b, "%02d:%02d", clk_h % 24, clk_m % 60);
        static const char *const WD[7] = {"Chủ Nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy"};
        if (wday >= 0 && day > 0) snprintf(d, sizeof d, "%s, %d/%d", WD[wday % 7], day, month);
        int c = cap_h(&ui_font_clk84), gh = c + (d[0] ? 34 : 0), y0 = (ih - gh) / 2;
        num_unit(t->num, t->unit, b, "", &ui_font_clk84, &ui_font_txt20, 0, iw / 2, y0 + c, P->fg);
        if (d[0]) {
            fnt(t->lab, &ui_font_txt20);
            lv_obj_set_height(t->lab, ui_font_txt20.line_height);
            lv_obj_set_width(t->lab, iw - 8);
            lv_obj_set_pos(t->lab, 4, y0 + c + 12);
            tcol(t->lab, P->dim);
            txt(t->lab, d);
        }
    } else if (kind == K_ALERT) {
        bool sign = is_road_sign(a->code);                         /* bien bao thuong: khong to vang */
        if (!sign) { bg = P->warn_bg; bd = P->warn_bd; }
        if (a->code == ev_code && urgent_alert(ev_code) && ev_fresh() && blink_dim) opa = wide ? 89 : 140;
        uint32_t c = sign ? P->fg : P->warn;
        char num[12];
        const char *u;
        if (a->code == 8 && a->value > 0 && a->dist < 0) { snprintf(num, sizeof num, "%d", a->value % 1000); u = "km/h"; }
        else fmt_dist(num, sizeof num, &u, a->dist);
        if (!num[0] && a->code == 6 && a->jam_min > 0) { snprintf(num, sizeof num, "%d", a->jam_min); u = "phút"; }
        char nm[64];
        if (a->code == 8 && a->value > 0) snprintf(nm, sizeof nm, "Giảm còn %d km/h", a->value % 1000);
        else if (a->code == 6 && a->jam_min > 0 && a->dist >= 0) snprintf(nm, sizeof nm, "Kẹt xe %d phút", a->jam_min);
        else snprintf(nm, sizeof nm, "%s", alert_name(a->code));
        if (wide) {
            int S = 76, tx = 8 + S + 10;
            img(t->img, sign_for_alert(a->code), S);
            lv_obj_set_pos(t->img, 8, (ih - S) / 2);
            fnt(t->name, &ui_font_txt20);
            int nw = iw - tx - 6, lines = text_w(nm, &ui_font_txt20) > nw ? 2 : 1;
            lv_obj_set_width(t->name, nw);
            lv_obj_set_height(t->name, lines * ui_font_txt20.line_height);
            txt(t->name, nm);
            tcol(t->name, P->fg);
            int cp = num[0] ? cap_h(&ui_font_num54) : 0, gh = cp + (cp ? 10 : 0) + lines * ui_font_txt20.line_height;
            int y0 = (ih - gh) / 2;
            if (num[0]) num_unit(t->num, t->unit, num, u, &ui_font_num54, &ui_font_txt26, tx, -1, y0 + cp, c);
            else { show(t->num, false); show(t->unit, false); }
            lv_obj_set_pos(t->name, tx, y0 + cp + (cp ? 10 : 0));
        } else {
            int S = num[0] ? 64 : 96, cp = num[0] ? cap_h(&ui_font_num40) : 0, gh = S + (cp ? 10 + cp : 0), y0 = (ih - gh) / 2 - (cp ? 2 : 0);
            img(t->img, sign_for_alert(a->code), S);
            lv_obj_set_pos(t->img, (iw - S) / 2, y0);
            if (num[0]) num_unit(t->num, t->unit, num, u, &ui_font_num40, &ui_font_txt20, 0, iw / 2, y0 + gh, c);
            else { show(t->num, false); show(t->unit, false); }
        }
    } else if (kind == K_XADAS) {
        int k = xs_kind;                                           /* 0 an toan, 1 gan, 2 qua gan, 3 khong co so */
        uint32_t c = k == 0 ? P->ok : k == 1 ? P->warn : k == 2 ? P->over : P->dim;
        if (k == 1) { bg = P->warn_bg; bd = P->warn_bd; }
        if (k == 2) { bg = P->over_bg; bd = P->over; opa = xs_dim ? 150 : LV_OPA_COVER; }
        const lv_font_t *nf = wide ? &ui_font_num76 : &ui_font_num54, *lf = wide ? &ui_font_txt20 : &ui_font_txt16;
        char lb[40];
        if (k == 1 || k == 2) snprintf(lb, sizeof lb, "%s", wide ? (k == 2 ? "XE TRƯỚC QUÁ GẦN" : "XE TRƯỚC GẦN") : (k == 2 ? "QUÁ GẦN" : "XE GẦN"));
        else snprintf(lb, sizeof lb, "%s", k == 3 ? xs_chip : wide ? "Xe trước" : "xADAS");
        int cp = cap_h(nf), gh = lf->line_height + 8 + cp, y0 = (ih - gh) / 2;
        fnt(t->lab, lf);
        lv_obj_set_height(t->lab, lf->line_height);
        lv_obj_set_width(t->lab, iw - 8);
        lv_obj_set_pos(t->lab, 4, y0);
        tcol(t->lab, P->fg);
        txt(t->lab, lb);
        num_unit(t->num, t->unit, xs_num, xs_unit, nf, wide ? &ui_font_txt26 : &ui_font_txt20, 0, iw / 2, y0 + gh, c);
    } else {                                                       /* den giao thong */
        static const uint32_t lit[3] = {0xFF3B30, 0xFFC400, 0x22D36B}, off[3] = {0x3A1A1E, 0x3A3214, 0x14321F};
        static const uint32_t bgN[3] = {0x32161C, 0x2E2A12, 0x123024}, bgD[3] = {0xFFE4E4, 0xFFF4C2, 0xDDF7E9};
        static const char *const nmw[3] = {"ĐÈN ĐỎ", "ĐÈN VÀNG", "ĐÈN XANH"}, *const nms[3] = {"ĐỎ", "VÀNG", "XANH"};
        int ci = tl_col == 'R' ? 0 : tl_col == 'Y' ? 1 : 2;
        uint32_t c = ci == 0 ? P->over : ci == 1 ? P->warn : P->ok;
        bg = (night ? bgN : bgD)[ci];
        bd = lit[ci];
        for (int i = 0; i < 3; i++) bcol(t->lamp[i], i == ci ? lit[i] : off[i]);
        int hx0 = wide ? 26 : 8, rx = hx0 + 38 + 4, rw = iw - rx - 4;
        lv_obj_set_pos(t->house, hx0, (ih - 106) / 2);
        const lv_font_t *nf = wide ? &ui_font_num76 : tl_sec >= 100 ? &ui_font_num40 : &ui_font_num54;
        const lv_font_t *lf = wide ? &ui_font_txt20 : &ui_font_txt16;
        bool num = tl_sec >= 0;
        if (!num) lf = wide ? &ui_font_txt26 : &ui_font_txt20;
        bool blink = ci == 2 && num && tl_sec <= 3 && (lv_tick_get() / 250) % 2;
        int cp = num ? cap_h(nf) + 10 : 0, gh = lf->line_height + cp, y0 = (ih - gh) / 2;
        fnt(t->lab, lf);
        lv_obj_set_height(t->lab, lf->line_height);
        lv_obj_set_width(t->lab, rw);
        lv_obj_set_pos(t->lab, rx, y0);
        tcol(t->lab, P->fg);
        txt(t->lab, ci == 0 && num && tl_sec <= 3 ? (wide ? "CHUẨN BỊ" : "SẮP ĐI") : (wide ? nmw : nms)[ci]);
        if (num && !blink) {
            char nb[12];
            snprintf(nb, sizeof nb, "%d", tl_sec > 999 ? 999 : tl_sec);
            num_unit(t->num, t->unit, nb, wide ? "s" : "", nf, &ui_font_txt26, 0, rx + rw / 2, y0 + gh, c);
        } else { show(t->num, false); show(t->unit, false); }
    }
    bcol(t->box, bg);
    lcol(t->box, bd);
    if (!rising(t->box) && lv_obj_get_style_opa(t->box, 0) != opa) lv_obj_set_style_opa(t->box, (lv_opa_t)opa, 0);
}

/* Danh sach noi dung theo do uu tien: xADAS gan / qua gan, den giao thong, su kien, bien bao, xADAS an toan */
typedef struct { int kind; const ui_alert_t *a; } item_t;
static int pick_items(item_t *it, int max)
{
    int n = 0;
    bool hw = highway();
    if (n < max && (xs_kind == 1 || xs_kind == 2)) it[n++] = (item_t){K_XADAS, NULL};
    if (n < max && tl_live()) it[n++] = (item_t){K_TLIGHT, NULL};
    for (int pass = 0; pass < 2; pass++)
        for (int i = 0; i < al_n && n < max; i++) {
            int c = al_list[i].code;
            if (hw && (c == 19 || c == 20 || c == 21)) continue;   /* cao toc: loi ra / tram dung nam o thanh tren */
            if (is_road_sign(c) == (pass == 1)) it[n++] = (item_t){K_ALERT, &al_list[i]};
        }
    if (n < max && xs_kind == 0) it[n++] = (item_t){K_XADAS, NULL};
    return n;
}

/* ======================= dung man chay ======================= */
static void build_drive(void)
{
    drive = mk_box(scr, 0, 0, UI_W, UI_H);
    t_clk = mk_label(drive, &ui_font_clk26, 14, (TOP_H - ui_font_clk26.line_height) / 2 + 1, "--:--");
    t_street = mk_label_w(drive, &ui_font_txt26, 0, (TOP_H - ui_font_txt26.line_height) / 2 + 1, 10, LV_TEXT_ALIGN_LEFT);
    for (int i = 0; i < 3; i++) {
        t_chip[i] = mk_fill(drive, 0, 8, 40, 27, 8);
        t_chip_l[i] = mk_label(t_chip[i], &ui_font_txt16, 0, 0, "");
    }
    lv_obj_set_style_bg_opa(t_chip[2], LV_OPA_TRANSP, 0);
    lv_obj_set_style_border_width(t_chip[2], 2, 0);
    lv_obj_set_style_border_opa(t_chip[2], LV_OPA_COVER, 0);
    t_ct = mk_fill(drive, 0, 8, 42, 27, 6);                        /* bien cao toc */
    bcol(t_ct, 0x0B7A4B);
    lv_obj_t *l = mk_label(t_ct, &ui_font_txt16, 0, 0, "CT");
    tcol(l, 0xFFFFFF);
    lv_obj_center(l);
    t_al = mk_image(drive, 0, (TOP_H - 34) / 2 + 1, 34 * 256 / 64);
    for (int i = 0; i < 2; i++) {
        t_poi[i] = mk_box(drive, 0, 0, 10, TOP_H);
        t_poi_ic[i] = mk_fill(t_poi[i], 0, 9, 25, 25, 5);
        bcol(t_poi_ic[i], i ? 0x1D4ED8 : 0x0B7A4B);
        t_poi_l[i] = mk_label(t_poi[i], &ui_font_txt20, 31, (TOP_H - ui_font_txt20.line_height) / 2 + 1, "");
    }
    l = mk_image(t_poi_ic[0], 2, 2, 21 * 256 / 64);
    lv_image_set_src(l, &arrow_slight_right);
    icol(l, 0xFFFFFF);
    l = mk_label(t_poi_ic[1], &ui_font_txt20, 0, 0, "P");
    tcol(l, 0xFFFFFF);
    lv_obj_center(l);

    c_sp = mk_card(drive, SP_X, MY, SP_W, MH);
    s_num = mk_label_w(c_sp, &ui_font_d190, 4, 0, SP_W - 4, LV_TEXT_ALIGN_CENTER);
    lv_label_set_long_mode(s_num, LV_LABEL_LONG_CLIP);
    lv_obj_set_style_text_letter_space(s_num, -4, 0);
    s_kmh = mk_label_w(c_sp, &ui_font_txt26, 0, MH - 4 - 44, SP_W - 4, LV_TEXT_ALIGN_CENTER);
    lv_label_set_text(s_kmh, "km/h");
    s_bar = mk_fill(c_sp, 0, 16, 8, MH - 4 - 32, 4);              /* qua toc: chi vach nay chop, so dung yen (nhu ban P4) */
    show(s_bar, false);

    c_sg = mk_card(drive, SG_X, MY, SG_NW, MH);
    ring = mk_fill(c_sg, 0, 0, 100, 100, LV_RADIUS_CIRCLE);
    bcol(ring, 0xFFFFFF);
    lv_obj_set_style_border_color(ring, hx(0xE11D2A), 0);
    lv_obj_set_style_border_opa(ring, LV_OPA_COVER, 0);
    ring_l = mk_label(ring, &ui_font_r50, 0, 0, "-");
    minr = mk_fill(c_sg, 0, 0, 70, 70, LV_RADIUS_CIRCLE);          /* toc do toi thieu: bien xanh */
    bcol(minr, 0x1257B8);
    lv_obj_set_style_border_width(minr, 3, 0);
    lv_obj_set_style_border_color(minr, lv_color_white(), 0);
    minr_l = mk_label(minr, &ui_font_num40, 0, 0, "");
    tcol(minr_l, 0xFFFFFF);

    c_tc = mk_card(drive, TC_X, MY, TC_W, MH);
    int iw = TC_W - 4;
    n_arr = mk_image(c_tc, 0, 0, 512);
    n_exit = mk_label(c_tc, &ui_font_txt26, 0, 0, "");
    n_num = mk_label(c_tc, &ui_font_num76, 0, 0, "");
    n_unit = mk_label(c_tc, &ui_font_txt26, 0, 0, "");
    n_st = mk_label_w(c_tc, &ui_font_txt26, 16, 0, iw - 32, LV_TEXT_ALIGN_LEFT);
    n_next = mk_image(c_tc, iw - 16 - 40, 0, 40 * 256 / 64);
    n_info = mk_label_w(c_tc, &ui_font_txt20, 16, 208, iw - 32, LV_TEXT_ALIGN_LEFT);
    static const lv_image_dsc_t *const LA[8] = {&arrow_straight, &arrow_slight_left, &arrow_left, &arrow_sharp_left,
                                                &arrow_slight_right, &arrow_right, &arrow_sharp_right, &arrow_uturn};
    for (int i = 0; i < LN_MAX; i++) {
        n_ln[i] = mk_fill(c_tc, 0, 144, 40, 56, 10);
        for (int b = 0; b < 8; b++) {
            n_ln_im[i][b] = mk_image(n_ln[i], 0, 4, 48 * 256 / 64);
            lv_image_set_src(n_ln_im[i][b], LA[b]);
            show(n_ln_im[i][b], false);
        }
        show(n_ln[i], false);
    }
    for (int i = 0; i < 2; i++) build_tile(&tile[i]);
}

/* ======================= ve ======================= */
static int put_chip(int i, bool on, int rx, const char *s, uint32_t bg, uint32_t fg)   /* xep tu phai sang trai */
{
    show(t_chip[i], on);
    if (!on) return rx;
    txt(t_chip_l[i], s);
    int w = text_w(s, &ui_font_txt16) + 20;
    lv_obj_set_width(t_chip[i], w);
    lv_obj_set_x(t_chip[i], rx - w);
    if (i == 2) lcol(t_chip[i], bg);
    else bcol(t_chip[i], bg);
    tcol(t_chip_l[i], fg);
    ctr(t_chip_l[i]);
    return rx - w - 8;
}

static void render_top(bool nv, bool clock_tile, bool xa_in_tile, const ui_alert_t *top_al)
{
    bool g = src == UI_SRC_GOFA;
    int rx = UI_W - 12;
    uint32_t off = night ? 0x3A4158 : 0xB4BAC8;
    rx = put_chip(0, true, rx, g ? "GOFA" : "waze", sig_ok && waze ? (g ? 0x0B8F4D : 0x33CCFF) : off, sig_ok && waze && !g ? 0x05263A : 0xFFFFFF);
    rx = put_chip(1, lane, rx, "LANE", 0x6D4AFF, 0xFFFFFF);
    static const uint32_t cn[] = {0xA3ACB5, 0x34D399, 0xFFD400, 0xFF6B6B, 0x35D6EF, 0xFFD400};
    static const uint32_t cd[] = {0x4B5563, 0x047857, 0xB45309, 0xBE123C, 0x0E7490, 0xB45309};
    uint32_t xc = (night ? cn : cd)[xs_col >= 0 && xs_col <= 5 ? xs_col : 0];
    char b[48];
    if (xs_kind == 3) snprintf(b, sizeof b, "%s", xs_chip);
    else snprintf(b, sizeof b, "xADAS %s %s", xs_num, xs_unit);
    rx = put_chip(2, xs_kind >= 0 && !xa_in_tile, rx, b, xc, xc);

    int lx = 14;
    show(t_clk, !clock_tile);
    if (!clock_tile) {
        if (clk_h >= 0) snprintf(b, sizeof b, "%02d:%02d", clk_h % 24, clk_m % 60);
        else snprintf(b, sizeof b, "--:--");
        txt(t_clk, b);
        tcol(t_clk, P->fg);
        lx += text_w(b, &ui_font_clk26) + 18;
    }
    bool hw = highway();
    show(t_ct, hw);
    if (hw) { lv_obj_set_x(t_ct, lx); lx += 42 + 10; }
    for (int i = 1; i >= 0; i--) {                                 /* cao toc: loi ra (19), tram dung nghi (20, 21) */
        const ui_alert_t *a = NULL;
        for (int k = 0; hw && k < al_n && !a; k++) {
            int c = al_list[k].code;
            if (i ? (c == 20 || c == 21) : c == 19) a = &al_list[k];
        }
        show(t_poi[i], a != NULL);
        if (!a) continue;
        char num[12];
        const char *u;
        fmt_dist(num, sizeof num, &u, a->dist);
        snprintf(b, sizeof b, "%s %s", num, u);
        txt(t_poi_l[i], b);
        tcol(t_poi_l[i], P->fg);
        int w = 31 + text_w(b, &ui_font_txt20);
        lv_obj_set_width(t_poi[i], w);
        rx -= w + 6;
        lv_obj_set_x(t_poi[i], rx);
    }
    /* ten duong dang chay; dan duong thi ten duong sau khi re nam trong the re */
    const char *st = !sig_ok ? "" : !waze ? "Chỉ có GPS" : nv ? (r_lane.on ? "Dẫn đường từ app LANE" : "") : r_app.street;
    show(t_al, top_al != NULL);
    if (top_al) {
        char num[12];
        const char *u;
        img(t_al, sign_for_alert(top_al->code), 34);
        lv_obj_set_x(t_al, lx);
        lx += 34 + 8;
        fmt_dist(num, sizeof num, &u, top_al->dist);
        if (num[0]) snprintf(b, sizeof b, "%s %s  ·  %s", num, u, alert_name(top_al->code));
        else snprintf(b, sizeof b, "%s", alert_name(top_al->code));
        st = b;
    }
    int w = rx - lx - 8;
    show(t_street, st[0] && w > 60);
    if (st[0] && w > 60) {
        lv_obj_set_x(t_street, lx);
        lv_obj_set_width(t_street, w);
        txt(t_street, st);
        tcol(t_street, top_al ? P->warn : waze ? P->fg : P->dim);
    }
}

static void render_speed(void)
{
    char b[12];
    if (speed < 0) snprintf(b, sizeof b, "--");
    else snprintf(b, sizeof b, "%d", speed % 1000);
    const lv_font_t *f = speed >= 100 ? (speed >= 200 ? &ui_font_d120 : &ui_font_d150) : &ui_font_d190;
    if (text_w(b, f) - 4 * (int)strlen(b) > SP_W - 16) f = &ui_font_d120;
    fnt(s_num, f);
    lv_obj_set_height(s_num, f->line_height);
    txt(s_num, b);
    lv_obj_set_y(s_num, (MH - 4 - 46 + 8) / 2 + cap_h(f) / 2 - base_y(f));
    bool over = level == UI_LEVEL_OVER;
    tcol(s_num, speed < 0 ? P->dim : over ? P->over : P->speed);
    tcol(s_kmh, P->dim);
    bcol(c_sp, over ? P->over_bg : P->card);
    lcol(c_sp, over ? P->over : P->line);
    show(s_bar, over);
    if (over) bcol(s_bar, (lv_tick_get() / 400) & 1 ? (night ? 0x5A1416 : 0xF6C5C6) : P->over);
}

static void render_sign(int w, int h)
{
    if (lv_obj_get_style_x(c_sg, 0) != (w > 200 ? SG_CX : SG_X)) lv_obj_set_x(c_sg, w > 200 ? SG_CX : SG_X);
    lv_obj_set_size(c_sg, w, h);
    bcol(c_sg, P->card);
    lcol(c_sg, P->line);
    int iw = w - 4, ih = h - 4, l = lim();
    bool mn = min_kmh > 0 && h == MH;
    int R = w > 200 ? (mn ? 170 : 236) : h < MH ? 114 : 122, M = w > 200 ? 74 : 90;
    lv_obj_set_size(ring, R, R);
    if (lv_obj_get_style_border_width(ring, 0) != R * 11 / 100) lv_obj_set_style_border_width(ring, R * 11 / 100, 0);
    int gh = R + (mn ? 8 + M : 0), y0 = (ih - gh) / 2;
    lv_obj_set_pos(ring, (iw - R) / 2, y0);
    char b[12];
    if (l > 0) snprintf(b, sizeof b, "%d", l % 1000);
    else snprintf(b, sizeof b, "-");
    bool three = l >= 100;
    const lv_font_t *f = R >= 200 ? (three || l <= 0 ? &ui_font_r92 : &ui_font_d120) : R >= 160 ? (three ? &ui_font_r50 : &ui_font_r76)
                       : three ? &ui_font_r44 : &ui_font_r50;
    if (R < 160 && three) f = &ui_font_num40;
    fnt(ring_l, f);
    txt(ring_l, b);
    tcol(ring_l, l > 0 ? 0x111111 : 0x9AA1AD);
    ctr(ring_l);
    show(minr, mn);
    if (mn) {
        lv_obj_set_size(minr, M, M);
        lv_obj_set_pos(minr, (iw - M) / 2, y0 + R + 8);
        snprintf(b, sizeof b, "%d", min_kmh);
        txt(minr_l, b);
        ctr(minr_l);
    }
}

static void render_lanes(bool on)
{
    int iw = TC_W - 4 - 24, gap = 6, cw = ln_n ? (iw - gap * (ln_n - 1)) / ln_n : 0;
    if (cw > 62) cw = 62;
    int x = 12 + (iw - ln_n * cw - (ln_n - 1) * gap) / 2;
    for (int i = 0; i < LN_MAX; i++) {
        show(n_ln[i], on && i < ln_n);
        if (!on || i >= ln_n) continue;
        bool rec = ln_sel[i] != 0;
        lv_obj_set_pos(n_ln[i], x + i * (cw + gap), 142);
        lv_obj_set_width(n_ln[i], cw);
        bcol(n_ln[i], rec ? 0x0B74D0 : P->card2);
        for (int k = 0; k < 8; k++) {
            lv_obj_t *im = n_ln_im[i][k];
            bool has = ln_dir[i] & (1u << k), pick = ln_sel[i] & (1u << k);
            show(im, has);
            if (!has) continue;
            lv_obj_set_x(im, (cw - 48) / 2);
            icol(im, pick ? 0xFFFFFF : rec ? 0x7FC0F5 : P->dim);
        }
    }
}

/* O dan duong: chi 3 dong de liec la hieu: mui ten + khoang cach, ten duong, gio den + quang duong con lai.
 * Co hang lan thi hang lan thay dong cuoi. Mui ten re tiep theo chi hien khi sap re (NEXT_M), o cuoi dong ten duong. */
#define NEXT_M 300
static void render_turn(void)
{
    const route_t *r = route();
    int iw = TC_W - 4;
    bool lanes = ln_n > 0 && !r_lane.on;
    char b[48] = "", num[12];
    const char *u;
    bcol(c_tc, P->card);
    lcol(c_tc, P->line);
    img(n_arr, arrow_for_turn(r->turn), 128);
    lv_obj_set_pos(n_arr, 12, lanes ? 4 : 12);
    icol(n_arr, P->arrow);

    show(n_exit, r->exit_n > 0);
    if (r->exit_n > 0) {                                           /* vong xuyen: loi ra so may */
        snprintf(b, sizeof b, "Lối %d", r->exit_n % 100);
        txt(n_exit, b);
        tcol(n_exit, P->fg);
        lv_obj_set_pos(n_exit, iw - 16 - text_w(b, &ui_font_txt26), 12);
    }
    fmt_dist(num, sizeof num, &u, r->dist);
    if (num[0]) num_unit(n_num, n_unit, num, u, &ui_font_num76, &ui_font_txt26, 156, -1, (lanes ? 98 : 106) + (r->exit_n > 0 ? 14 : 0), P->fg);
    else { show(n_num, false); show(n_unit, false); }
    render_lanes(lanes);

    fmt_dist(num, sizeof num, &u, r->rm > 0 ? r->rm : -1);
    int t = clk_h >= 0 && r->rmin > 0 ? (clk_h * 60 + clk_m + r->rmin) % 1440 : -1;   /* chi co thoi gian con lai: tu tinh gio den */
    b[0] = 0;
    if (r->eta[0]) snprintf(b, sizeof b, "Đến %s", r->eta);
    else if (t >= 0) snprintf(b, sizeof b, "Đến %02d:%02d", t / 60, t % 60);
    if (num[0]) {
        size_t k = strlen(b);
        snprintf(b + k, sizeof b - k, k ? "  ·  %s %s" : "Còn %s %s", num, u);
    }
    show(n_info, b[0] && !lanes);
    txt(n_info, b);
    tcol(n_info, P->dim);

    const lv_image_dsc_t *nx = r->turn2 && r->exit_n <= 0 && r->dist >= 0 && r->dist <= NEXT_M ? arrow_for_turn(r->turn2) : NULL;
    int y = lanes ? 212 : b[0] ? 162 : 178;
    show(n_next, nx != NULL);
    if (nx) {                                                      /* re tiep theo */
        img(n_next, nx, 40);
        icol(n_next, P->dim);
        lv_obj_set_y(n_next, y + (ui_font_txt26.line_height - 40) / 2);
    }
    lv_obj_set_width(n_st, iw - 32 - (nx ? 52 : 0));
    lv_obj_set_y(n_st, y);
    txt(n_st, r->street[0] ? r->street : "Đang dẫn đường");
    tcol(n_st, P->fg);
}

#define FL_W 246                                                    /* the dong ho lat */
#define FL_H 250
static void flip_cb(void *o, int32_t v)                            /* la nua tren sap xuong vach giua, nhu ban P4 */
{
    lv_obj_set_y(o, FL_H / 2 - v);
    lv_obj_set_height(o, v);
    if (v <= 0) show(o, false);
}
static void render_standby(void)
{
    static const char *const WD[7] = {"Chủ Nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy"};
    char hh[4] = "--", mm[4] = "--", b[64];
    if (clk_h >= 0) {
        snprintf(hh, sizeof hh, "%02d", clk_h % 24);
        snprintf(mm, sizeof mm, "%02d", clk_m % 60);
    }
    for (int i = 0; i < 2; i++) {                                  /* da noi dien thoai: dong ho lat; chua: dong ho so */
        const char *v = i ? mm : hh;
        bool turn = phone && shown(flip[i]) && strcmp(lv_label_get_text(flip_l[i]), v);
        turn |= phone && !shown(flip[i]);                          /* vua ket noi: lat ca hai the */
        show(flip[i], phone);
        txt(flip_l[i], v);
        bcol(flip_f[i], P->line);
        if (turn) { show(flip_f[i], true); anim(flip_f[i], flip_cb, FL_H / 2, 0, 350, lv_anim_path_ease_in); }
        tcol(flip_l[i], i ? P->route : P->fg);
        bcol(flip[i], P->card2);
        bcol(flip_bot[i], P->card);
        bcol(flip_ln[i], P->bg);
    }
    txt(dg[0], hh);
    txt(dg[2], mm);
    for (int i = 0; i < 3; i++) { show(dg[i], !phone); tcol(dg[i], i ? P->route : P->fg); }

    txt(b_wday, wday >= 0 ? WD[wday % 7] : "EVCarHUD");
    tcol(b_wday, P->route);
    bool date = wday >= 0 && day > 0 && month > 0;
    if (date && year > 0) snprintf(b, sizeof b, "%d tháng %d, %d", day, month, year);
    else if (date) snprintf(b, sizeof b, "%d tháng %d", day, month);
    else snprintf(b, sizeof b, "%s", clk_h < 0 ? "Chờ giờ từ điện thoại" : "");
    txt(b_date, b);
    tcol(b_date, P->fg);
    b[0] = 0;
    if (date && year > 0) {
        lunar_t l;
        lunar_from_solar(day, month, year, &l);
        snprintf(b, sizeof b, "Âm lịch %d/%d%s", l.day, l.month, l.leap ? " nhuận" : "");
    }
    txt(b_lunar, b);
    tcol(b_lunar, P->dim);
    bcol(b_div, P->line);
    bool g = src == UI_SRC_GOFA;
    txt(b_stat, phone ? "Đã kết nối điện thoại" : g ? "Chờ app GOFA" : "Chờ Waze Mod");
    tcol(b_stat, P->fg);
    bcol(b_dot, phone ? P->ok : P->warn);
    if (phone) snprintf(b, sizeof b, "%s", g ? "GOFA" : "Bắt đầu chạy để hiện tốc độ");
    else if (g) snprintf(b, sizeof b, "MAC %s", mac_txt);
    else snprintf(b, sizeof b, "Bluetooth: %s", ble_name);
    txt(b_sub, b);
    tcol(b_sub, P->dim);
}

static bool foc_jump;                                               /* vua mo cai dat: dat khung ngay, khong truot */
static void foc_cb(void *o, int32_t v) { lv_obj_set_x(o, v); }
static void render_settings(void)
{
    static const char *const MODE[3] = {"Tự động", "Ban ngày", "Ban đêm"};
    bcol(setp, P->bg);
    tcol(s_title, P->fg);
    tcol(s_hint, P->dim);
    tcol(s_foot, P->dim);
    char b[128];
    snprintf(b, sizeof b, "Bluetooth %s  ·  MAC %s  ·  bản %s", ble_name, mac_txt[0] ? mac_txt : "--", fw_ver[0] ? fw_ver : "--");
    txt(s_foot, b);
    for (int i = 0; i < S_N; i++) {
        bool use = (i == S_WAZE && src == UI_SRC_WAZE) || (i == S_GOFA && src == UI_SRC_GOFA);
        bcol(s_card[i], use ? (night ? 0x0F3324 : 0xDDF5E8) : P->card);
        lcol(s_card[i], use ? P->ok : P->line);
        tcol(s_name[i], P->fg);
        if (i <= S_GOFA) snprintf(b, sizeof b, "%s", use ? "Đang dùng" : "Chọn");
        else if (i == S_MODE) snprintf(b, sizeof b, "%s", MODE[mode]);
        else if (i == S_BRIGHT) snprintf(b, sizeof b, "%d%%", bright);
        else snprintf(b, sizeof b, "Quay lại");
        txt(s_val[i], b);
        tcol(s_val[i], use ? P->ok : i == S_CLOSE ? P->dim : P->route);
    }
    lcol(s_foc, P->warn_bd);
    static int fx = -1;                                            /* khung chon truot sang muc ke 0,18 s (Orbit Dock ban P4) */
    int x = lv_obj_get_style_x(s_card[focus], 0);
    if (foc_jump || fx < 0) { lv_anim_delete(s_foc, foc_cb); lv_obj_set_x(s_foc, x); }
    else if (x != fx) anim(s_foc, foc_cb, lv_obj_get_style_x(s_foc, 0), x, 180, lv_anim_path_ease_out);
    foc_jump = false;
    fx = x;
    if (shown(rb)) {
        bcol(rb, P->bg);
        tcol(rb_title, P->fg);
        txt(rb_title, rb_src == UI_SRC_GOFA ? "Đã chọn GOFA" : "Đã chọn Waze Mod");
        txt(rb_mac, mac_txt[0] ? mac_txt : "--");
        tcol(rb_mac, P->ok);
    }
}

static void render(void)
{
    static int was = -1, had[2];                                   /* man truoc, noi dung 2 o truoc: de biet cai gi vua hien */
    dirty = false;
    bcol(scr, P->bg);
    bool set = shown(setp);
    show(stby, screen == SCR_STANDBY && !set);
    show(drive, screen != SCR_STANDBY && !set);
    if (set) { render_settings(); return; }
    int from = was;
    was = screen;
    if (screen == SCR_STANDBY) { had[0] = had[1] = 0; render_standby(); return; }

    bool nv = screen == SCR_NAV;
    item_t it[2] = {{0}, {0}};
    /* dan duong tren cao toc: duoi bien gioi han la bien toi thieu (nhu luc chay thuong); canh bao len thanh tren,
     * xe truoc qua gan van co vien do + the xADAS. Den giao thong thi van chiem o. */
    bool mn = nv && highway() && min_kmh > 0 && !tl_live();
    int n = pick_items(it, nv && !mn ? 1 : 2);
    const ui_alert_t *top_al = NULL;
    if (mn) {
        for (int i = n - 1; i >= 0; i--) if (it[i].kind == K_ALERT) top_al = it[i].a;
        n = 0;
        it[0] = (item_t){K_NONE, NULL};
    }
    bool xa_tile = false;
    for (int i = 0; i < n; i++) xa_tile |= it[i].kind == K_XADAS;
    bool clock_tile = !nv && n < 2;
    if (clock_tile) it[n] = (item_t){K_CLOCK, NULL};
    render_top(nv, clock_tile, xa_tile, top_al);
    render_speed();
    render_sign(nv ? SG_NW : SG_CW, nv && n ? 130 : MH);
    show(c_tc, nv);
    if (from == SCR_STANDBY) { rise(c_sp); rise(c_sg); }           /* bat dau chay */
    if (nv && from != SCR_NAV) rise(c_tc);                         /* bat dau dan duong */
    int key[2];
    for (int i = 0; i < 2; i++) {
        int k = it[i].kind;
        key[i] = k == K_ALERT ? 1000 + it[i].a->code : k == K_NONE ? 0 : k;
        bool fresh = key[i] && key[i] != had[0] && key[i] != had[1];
        if ((from == SCR_STANDBY && key[i]) || (fresh && k != K_CLOCK)) rise(tile[i].box);   /* o moi hien */
    }
    memcpy(had, key, sizeof had);
    if (nv) {
        render_turn();
        draw_tile(&tile[0], it[0].kind, it[0].a, SG_X, MY + 138, SG_NW, MH - 138);
        draw_tile(&tile[1], K_NONE, NULL, 0, 0, 0, 0);
    } else {
        for (int i = 0; i < 2; i++) {                              /* khong co canh bao: dong ho cao het cot */
            bool full = n == 0 && i == 0;
            draw_tile(&tile[i], n == 0 && i ? K_NONE : it[i].kind, it[i].a, TI_X, MY + i * (TI_H + 8), TI_W, full ? MH : TI_H);
        }
    }
}

/* ======================= chon man, muc toc do ======================= */
static void touch_ui(void) { dirty = true; }

static void update_screen(void)
{
    bool nv = nav_live();
    /* dang thay den giao thong (app LANE): khong ve man cho khi do den > 30 s */
    int s = ((!sig_ok && !r_lane.on) || (!nv && !moving)) && !tl_live() ? SCR_STANDBY : nv ? SCR_NAV : SCR_CRUISE;
    if (s != screen) { screen = s; touch_ui(); }
}

static void update_level(void)
{
    int l = lim(), lv = UI_LEVEL_OK;
    if (l > 0 && speed >= 0) lv = speed > l ? UI_LEVEL_OVER : speed >= l - NEAR_KMH ? UI_LEVEL_NEAR : UI_LEVEL_OK;
    level = lv;
    touch_ui();
}

static void update_night(void)
{
    bool n = mode == UI_MODE_NIGHT || (mode == UI_MODE_AUTO && clk_h >= 0 && (clk_h < 6 || clk_h >= 18));
    if (n == night && P == (n ? &P_NIGHT : &P_DAY)) return;
    night = n;
    P = n ? &P_NIGHT : &P_DAY;
    touch_ui();
    if (night_cb) night_cb(night);
}

static void settings_close(void) { show(setp, false); touch_ui(); }

/* nhip 30 ms: ve gop; cac viec theo thoi gian (den het tin, vien do nhap nhay, dau ":" ...) */
static void tick_cb(lv_timer_t *t)
{
    (void)t;
    static bool tl_was, col_on = true;
    static int phase = -1;
    bool live = tl_live();
    if (live != tl_was) { tl_was = live; if (!live) tl_col = 0; update_screen(); touch_ui(); }
    if (r_lane.on && lv_tick_elaps(lane_nav_tick) > PNAV_STALE_MS) { r_lane.on = false; update_screen(); touch_ui(); }
    int ph = (int)(lv_tick_get() / 250);
    if (ph != phase) {
        phase = ph;
        if (live && tl_col == 'G' && tl_sec >= 0 && tl_sec <= 3) touch_ui();
        if (screen == SCR_STANDBY && !phone && clk_h >= 0 && ph % 2 == 0) {
            col_on = !col_on;
            lv_obj_set_style_text_opa(dg[1], col_on ? LV_OPA_COVER : LV_OPA_20, 0);
        }
        bool dim = ev_code && ev_fresh() && ph / 2 % 2;            /* canh bao moi: sang 0,5 s, mo 0,5 s */
        if (dim != blink_dim) { blink_dim = dim; touch_ui(); }
        if (shown(setp) && !shown(rb) && lv_tick_elaps(set_tick) > SET_IDLE_MS) settings_close();
    }
    static uint32_t over_ph;
    if (level == UI_LEVEL_OVER && lv_tick_get() / 400 != over_ph) { over_ph = lv_tick_get() / 400; touch_ui(); }
    if (dirty) render();
}

/* ======================= man cho ======================= */
static void build_standby(void)
{
    stby = mk_box(scr, 0, 0, UI_W, UI_H);
    const lv_font_t *f = &ui_font_clk160;
    int cp = cap_h(f), ty = FL_H / 2 + cp / 2 - base_y(f), y = (UI_H - FL_H) / 2;
    for (int i = 0; i < 2; i++) {
        flip[i] = mk_fill(stby, 12 + i * (FL_W + 10), y, FL_W, FL_H, 22);
        flip_bot[i] = mk_fill(flip[i], 0, FL_H / 2, FL_W, FL_H / 2, 22);
        flip_l[i] = mk_label_w(flip[i], f, 0, ty, FL_W, LV_TEXT_ALIGN_CENTER);
        lv_label_set_long_mode(flip_l[i], LV_LABEL_LONG_CLIP);
        flip_f[i] = mk_fill(flip[i], 0, 0, FL_W, FL_H / 2, 22);
        show(flip_f[i], false);
        flip_ln[i] = mk_fill(flip[i], 0, FL_H / 2 - 2, FL_W, 4, 0);
    }
    int w2 = text_w("00", f), wc = text_w(":", f), x = 12 + (2 * FL_W + 10 - 2 * w2 - wc) / 2;
    for (int i = 0; i < 3; i++) {
        dg[i] = mk_label_w(stby, f, x, y + ty, i == 1 ? wc : w2, LV_TEXT_ALIGN_CENTER);
        lv_label_set_long_mode(dg[i], LV_LABEL_LONG_CLIP);
        x += i == 1 ? wc : w2;
    }
    lv_label_set_text(dg[1], ":");
    int rx = 12 + 2 * FL_W + 10 + 22, rw = UI_W - rx - 10;
    b_wday = mk_label_w(stby, &ui_font_txt26, rx, 44, rw, LV_TEXT_ALIGN_LEFT);
    b_date = mk_label_w(stby, &ui_font_txt26, rx, 80, rw, LV_TEXT_ALIGN_LEFT);
    b_lunar = mk_label_w(stby, &ui_font_txt20, rx, 120, rw, LV_TEXT_ALIGN_LEFT);
    b_div = mk_fill(stby, rx, 164, rw - 6, 2, 0);
    b_dot = mk_fill(stby, rx, 192, 14, 14, LV_RADIUS_CIRCLE);
    b_stat = mk_label_w(stby, &ui_font_txt20, rx + 24, 199 - ui_font_txt20.line_height / 2, rw - 24, LV_TEXT_ALIGN_LEFT);
    b_sub = mk_label_w(stby, &ui_font_txt16, rx, 226, rw, LV_TEXT_ALIGN_LEFT);
    lv_label_set_long_mode(b_sub, LV_LABEL_LONG_WRAP);
    lv_obj_set_height(b_sub, 2 * ui_font_txt16.line_height);
}

/* ======================= cai dat ======================= */
static void build_settings(void)
{
    setp = mk_fill(scr, 0, 0, UI_W, UI_H, 0);
    s_title = mk_label(setp, &ui_font_txt26, 20, 16, "Cài đặt");
    s_hint = mk_label_w(setp, &ui_font_txt16, 200, 24, UI_W - 220, LV_TEXT_ALIGN_RIGHT);
    lv_label_set_text(s_hint, "BOOT: bấm 1 lần sang mục kế, bấm 2 lần để chọn");
    static const char *const nm[S_N] = {"Waze Mod", "GOFA", "Ngày / Đêm", "Độ sáng đêm", "Đóng"};
    int gap = 10, cw = (UI_W - 40 - gap * (S_N - 1)) / S_N, h = 190;
    for (int i = 0; i < S_N; i++) {
        s_card[i] = mk_card(setp, 20 + i * (cw + gap), 68, cw, h);
        s_name[i] = mk_label(s_card[i], &ui_font_txt20, 0, 0, nm[i]);
        s_val[i] = mk_label(s_card[i], i == S_BRIGHT || i == S_MODE ? &ui_font_txt26 : &ui_font_txt20, 0, 0, "");
        lv_obj_align(s_name[i], LV_ALIGN_CENTER, 0, -30);
        lv_obj_align(s_val[i], LV_ALIGN_CENTER, 0, 26);
    }
    s_foc = mk_box(setp, 20, 68, cw, h);
    lv_obj_set_style_radius(s_foc, 16, 0);
    lv_obj_set_style_border_width(s_foc, 6, 0);
    lv_obj_set_style_border_opa(s_foc, LV_OPA_COVER, 0);
    s_foot = mk_label_w(setp, &ui_font_txt16, 20, 280, UI_W - 40, LV_TEXT_ALIGN_LEFT);

    rb = mk_fill(setp, 0, 0, UI_W, UI_H, 0);
    rb_title = mk_label_w(rb, &ui_font_txt26, 0, 40, UI_W, LV_TEXT_ALIGN_CENTER);
    lv_obj_t *l = mk_label_w(rb, &ui_font_txt20, 0, 100, UI_W, LV_TEXT_ALIGN_CENTER);
    lv_label_set_text(l, "MAC Bluetooth của HUD");
    tcol(l, 0x7D8794);
    rb_mac = mk_label_w(rb, &ui_font_txt26, 0, 132, UI_W, LV_TEXT_ALIGN_CENTER);
    l = mk_label_w(rb, &ui_font_txt20, 0, 214, UI_W, LV_TEXT_ALIGN_CENTER);
    lv_label_set_text(l, "Bấm BOOT 2 lần: khởi động lại  ·  1 lần: huỷ");
    tcol(l, 0xD98A00);
    show(rb, false);
    show(setp, false);
}

void ui_open_settings(void)
{
    focus = src == UI_SRC_GOFA ? S_GOFA : S_WAZE;
    set_tick = lv_tick_get();
    foc_jump = true;
    show(rb, false);
    show(setp, true);
    touch_ui();
}

bool ui_settings_shown(void) { return setp && shown(setp); }

bool ui_settings_key(int key)
{
    if (!ui_settings_shown()) return false;
    set_tick = lv_tick_get();
    touch_ui();
    if (shown(rb)) {
        if (key == UI_KEY_OK) { if (source_cb) source_cb(rb_src); if (restart_cb) restart_cb(); }
        show(rb, false);
        return true;
    }
    if (key == UI_KEY_NEXT) { focus = (focus + 1) % S_N; return true; }
    switch (focus) {
    case S_WAZE: case S_GOFA:
        rb_src = focus == S_GOFA ? UI_SRC_GOFA : UI_SRC_WAZE;
        if (rb_src != src) show(rb, true);                         /* doi nguon can khoi dong lai Bluetooth: hoi truoc */
        break;
    case S_MODE:
        ui_set_mode((mode + 1) % 3);
        if (mode_cb) mode_cb(mode);
        break;
    case S_BRIGHT: {
        static const int st[] = {10, 20, 30, 45, 60, 80, 100};
        int v = st[0];
        for (int i = 0; i < 7; i++) if (st[i] > bright) { v = st[i]; break; }
        bright = v;
        if (bright_cb) bright_cb(bright);
        if (night && night_cb) night_cb(true);                     /* thay ngay neu dang ban dem */
        break;
    }
    default: settings_close(); break;
    }
    return true;
}

/* ======================= man chao ======================= */
extern const lv_image_dsc_t ui_logo;

/* Theo ban P4 1.0.74: logo + 12 thanh vang "Tape Blocks" chay 1,6 giay, roi hien dan "KET NOI VOI" + nguon dang chon (0,4 s) */
#define TB_N 12
static lv_obj_t *sp_boot, *sp_conn, *sp_tb[TB_N];
static lv_timer_t *sp_tmr;

static void sp_tick(lv_timer_t *t)                                 /* 3 thanh sang chay lan luot; du 1,6 giay thi doi pha */
{
    static int k;
    static uint32_t t0;
    if (!sp_boot) return;
    if (lv_timer_get_user_data(t)) { t0 = lv_tick_get(); k = -1; lv_timer_set_user_data(t, NULL); }
    if (lv_tick_elaps(t0) >= 1600 - 110) {
        show(sp_boot, false);
        show(sp_conn, true);
        lv_obj_fade_in(sp_conn, 400, 0);
        sp_boot = NULL;
        lv_timer_pause(t);
        return;
    }
    k = (k + 1) % (TB_N + 4);
    for (int i = 0; i < TB_N; i++) {
        bool on = i <= k && k - i < 3;
        bcol(sp_tb[i], on ? 0xFFB020 : 0x3A2A10);
        int sw = on ? 12 : 0;
        if (lv_obj_get_style_shadow_width(sp_tb[i], 0) != sw) lv_obj_set_style_shadow_width(sp_tb[i], sw, 0);
    }
}

static void sp_deleted(lv_event_t *e)
{
    (void)e;
    if (sp_tmr) lv_timer_delete(sp_tmr);
    sp_tmr = NULL;
    sp_boot = sp_conn = NULL;
}

lv_obj_t *ui_splash_create(const char *version, int source)
{
    lv_obj_t *s = lv_obj_create(NULL);
    lv_obj_remove_flag(s, LV_OBJ_FLAG_SCROLLABLE);
    lv_obj_set_style_bg_color(s, hx(0x05080F), 0);
    lv_obj_set_style_bg_opa(s, LV_OPA_COVER, 0);
    lv_obj_add_event_cb(s, sp_deleted, LV_EVENT_DELETE, NULL);
    lv_obj_t *im = lv_image_create(s);
    lv_image_set_src(im, &ui_logo);
    lv_image_set_scale(im, 400);
    lv_obj_align(im, LV_ALIGN_CENTER, 0, -48);

    sp_boot = mk_box(s, 0, 186, UI_W, 100);
    int bw = 20, gap = 10, bx = (UI_W - TB_N * bw - (TB_N - 1) * gap) / 2;
    for (int i = 0; i < TB_N; i++) {
        sp_tb[i] = mk_fill(sp_boot, bx + i * (bw + gap), 10, bw, 38, 3);
        bcol(sp_tb[i], 0x3A2A10);
        lv_obj_set_style_shadow_color(sp_tb[i], hx(0xFFB020), 0);
        lv_obj_set_style_transform_pivot_x(sp_tb[i], bw / 2, 0);
        lv_obj_set_style_transform_pivot_y(sp_tb[i], 19, 0);
        lv_obj_set_style_transform_rotation(sp_tb[i], 200, 0);     /* nghieng 20 do */
    }
    lv_obj_t *l = mk_label_w(sp_boot, &ui_font_txt20, 0, 66, UI_W, LV_TEXT_ALIGN_CENTER);
    lv_label_set_text(l, "Đang khởi động…");
    tcol(l, 0xFFB020);

    sp_conn = mk_box(s, 0, 186, UI_W, 100);
    l = mk_label_w(sp_conn, &ui_font_txt16, 0, 0, UI_W, LV_TEXT_ALIGN_CENTER);
    lv_obj_set_style_text_letter_space(l, 2, 0);
    lv_label_set_text(l, "KẾT NỐI VỚI");
    tcol(l, 0xFFFFFF);
    bool g = source == UI_SRC_GOFA;
    const char *nm = g ? "GOFA" : "Waze Mod";
    int x0 = (UI_W - 60 - 14 - text_w(nm, &ui_font_txt26)) / 2;
    lv_obj_t *tl = mk_fill(sp_conn, x0, 32, 60, 60, 13);
    bcol(tl, g ? 0x0B8F4D : 0x33CCFF);
    l = mk_label(tl, &ui_font_txt16, 0, 0, g ? "GOFA" : "waze");
    tcol(l, g ? 0xFFFFFF : 0x05263A);
    lv_obj_center(l);
    l = mk_label(sp_conn, &ui_font_txt26, x0 + 74, 32 + (60 - ui_font_txt26.line_height) / 2, nm);
    tcol(l, 0xFFFFFF);
    show(sp_conn, false);

    l = mk_label_w(s, &ui_font_txt16, UI_W - 216, 290, 200, LV_TEXT_ALIGN_RIGHT);
    if (version && version[0]) lv_label_set_text_fmt(l, "Bản %s", version);
    else lv_label_set_text(l, "");
    tcol(l, 0x7C8696);
    sp_tmr = lv_timer_create(sp_tick, 110, s);
    return s;
}

/* ======================= tao ======================= */
static void toast_cb(lv_timer_t *t) { show(toast, false); lv_timer_pause(t); }

void ui_toast(const char *text)
{
    lv_label_set_text(toast_l, text);
    lv_obj_set_width(toast, text_w(text, &ui_font_txt26) + 60);
    lv_obj_align(toast, LV_ALIGN_CENTER, 0, 0);
    lv_obj_center(toast_l);
    lv_obj_set_style_bg_color(toast, hx(P->fg), 0);
    lv_obj_set_style_text_color(toast_l, hx(P->bg), 0);
    show(toast, true);
    lv_timer_reset(toast_tmr);
    lv_timer_resume(toast_tmr);
}

void dashboard_create(lv_obj_t *screen_obj)
{
    scr = screen_obj;
    lv_obj_remove_flag(scr, LV_OBJ_FLAG_SCROLLABLE);
    lv_obj_set_style_bg_opa(scr, LV_OPA_COVER, 0);
    r_app.dist = r_lane.dist = -1;
    build_drive();
    build_standby();
    build_settings();
    toast = mk_fill(scr, 0, 0, 400, 64, 32);
    toast_l = mk_label(toast, &ui_font_txt26, 0, 0, "");
    show(toast, false);
    toast_tmr = lv_timer_create(toast_cb, 2000, NULL);
    lv_timer_pause(toast_tmr);
    screen = SCR_STANDBY;
    update_night();
    render();
    lv_timer_create(tick_cb, 30, NULL);
}

lv_obj_t *ui_screen(void) { return scr; }

/* ======================= nhan du lieu ======================= */
void ui_set_speed(int kmh)
{
    if (kmh >= MOVE_KMH) {
        moving = true;
        stop_tick = 0;
    } else if (moving) {
        if (!stop_tick) stop_tick = lv_tick_get() | 1;
        else if (lv_tick_elaps(stop_tick) > STOP_MS) moving = false;
    }
    update_screen();
    if (kmh == speed) return;
    speed = kmh;
    update_level();
}

int ui_get_speed(void) { return speed; }
void ui_set_speed_limit(int kmh) { if (kmh < 0) kmh = 0; if (kmh != limit) { limit = kmh; update_level(); } }
void ui_set_phone_limit(int kmh) { if (kmh < 0) kmh = 0; if (kmh != plimit) { plimit = kmh; update_level(); } }
void ui_set_min_speed(int kmh) { if (kmh < 0 || kmh > 300) kmh = 0; if (kmh != min_kmh) { min_kmh = kmh; touch_ui(); } }

void ui_set_time(int hour, int minute, int wd)
{
    clk_h = hour;
    clk_m = minute;
    wday = wd;
    touch_ui();
    update_night();
}

void ui_set_year(int y) { year = y; }
void ui_set_date(int d, int m) { day = d; month = m; touch_ui(); }
void ui_set_time_source(int s) { tsrc = s; (void)tsrc; }

void ui_set_nav(bool active, int turn, int dist_m, int exit_n, const char *street, int turn2)
{
    r_app.on = active;
    r_app.turn = turn;
    r_app.dist = dist_m;
    r_app.exit_n = exit_n;
    r_app.turn2 = turn2;
    snprintf(r_app.street, sizeof r_app.street, "%s", street ? street : "");
    update_screen();
    touch_ui();
}

static void put_route(route_t *r, const char *eta, int rm, int rmin)
{
    snprintf(r->eta, sizeof r->eta, "%s", eta ? eta : "");
    r->rm = rm;
    r->rmin = rmin;
    touch_ui();
}

void ui_set_route(const char *eta, int remaining_m, int remaining_min) { put_route(&r_app, eta, remaining_m, remaining_min); }

void ui_phone_nav(bool on, int turn, int dist_m, int exit_n, int remaining_m, int remaining_min, const char *eta, const char *street)
{
    r_lane.on = on;
    r_lane.turn = turn;
    r_lane.dist = dist_m;
    r_lane.exit_n = exit_n;
    snprintf(r_lane.street, sizeof r_lane.street, "%s", street ? street : "");
    put_route(&r_lane, eta, remaining_m, remaining_min);
    lane_nav_tick = lv_tick_get();
    update_screen();
}

void ui_set_lanes(const uint8_t *dir, const uint8_t *sel, int n)
{
    if (n < 0) n = 0;
    if (n > LN_MAX) n = LN_MAX;
    ln_n = n;
    if (n) { memcpy(ln_dir, dir, n); memcpy(ln_sel, sel, n); }
    touch_ui();
}

void ui_set_alerts(const ui_alert_t *alerts, int n)
{
    al_n = 0;
    for (int i = 0; alerts && i < n && al_n < (int)(sizeof al_list / sizeof al_list[0]); i++) al_list[al_n++] = alerts[i];
    const ui_alert_t *ev = NULL;
    for (int i = 0; i < al_n && !ev; i++) if (!is_road_sign(al_list[i].code)) ev = &al_list[i];
    ev_code = ev ? ev->code : 0;
    if (ev && !alert_seen(ev->code, ev->dist)) ev_new_tick = lv_tick_get() | 1;
    touch_ui();
}

void ui_set_chip(int kind, const char *text) { (void)kind; (void)text; }

void ui_set_signal(bool ok)
{
    sig_ok = ok;
    if (!ok) {
        moving = false;
        stop_tick = 0;
        plimit = 0;
        ui_set_speed(-1);
        ui_set_speed_limit(0);
        ui_set_min_speed(0);
        ui_set_nav(false, 0, -1, 0, "", 0);
        ui_set_route("", 0, 0);
        ui_set_lanes(NULL, NULL, 0);
        ui_set_alerts(NULL, 0);
    }
    update_screen();
    touch_ui();
}

void ui_set_phone(bool connected) { phone = connected; touch_ui(); }
void ui_set_waze(bool on) { if (on != waze) { waze = on; touch_ui(); } }
void ui_set_gps(int lvl) { (void)lvl; }
void ui_set_lane(bool live) { lane = live; touch_ui(); }

void ui_tlight(char col, int sec)
{
    if (col != 'R' && col != 'Y' && col != 'G') col = 0;
    tl_col = col;
    tl_sec = col ? sec : -1;
    tl_tick = lv_tick_get();
    update_screen();
    touch_ui();
}

void ui_xadas_state(int kind, const char *num, const char *unit, const char *minlab, const char *chip, int color, bool dim)
{
    xs_kind = kind;
    xs_col = color;
    xs_dim = dim;
    snprintf(xs_num, sizeof xs_num, "%s", num ? num : "");
    snprintf(xs_unit, sizeof xs_unit, "%s", unit ? unit : "");
    snprintf(xs_lab, sizeof xs_lab, "%s", minlab ? minlab : "");
    snprintf(xs_chip, sizeof xs_chip, "%s", chip ? chip : "");
    touch_ui();
}

/* ======================= Ngay / Dem, cai dat da luu ======================= */
void ui_set_mode(int m)
{
    mode = m < UI_MODE_AUTO || m > UI_MODE_NIGHT ? UI_MODE_AUTO : m;
    update_night();
    touch_ui();
}

void ui_cycle_mode(void)
{
    static const char *const T[3] = {"Chế độ: Tự động", "Chế độ: Ban ngày", "Chế độ: Ban đêm"};
    ui_set_mode((mode + 1) % 3);
    ui_toast(T[mode]);
    if (mode_cb) mode_cb(mode);
}

void ui_rotate(void)
{
    if (!rotate_cb) return;
    rotate_cb();
    ui_toast("Đã xoay màn hình");
}

bool ui_is_night(void) { return night; }
void ui_set_mode_hook(void (*cb)(int)) { mode_cb = cb; }
void ui_set_night_hook(void (*cb)(bool)) { night_cb = cb; if (cb) cb(night); }
void ui_set_rotate_hook(void (*cb)(void)) { rotate_cb = cb; }
void ui_set_source(int s) { src = s == UI_SRC_GOFA ? UI_SRC_GOFA : UI_SRC_WAZE; touch_ui(); }
void ui_set_source_hook(void (*cb)(int)) { source_cb = cb; }
void ui_set_restart_hook(void (*cb)(void)) { restart_cb = cb; }
void ui_set_night_bright(int p) { bright = p < 5 ? 5 : p > 100 ? 100 : p; touch_ui(); }
void ui_set_night_bright_hook(void (*cb)(int)) { bright_cb = cb; }
void ui_set_mac(const char *mac) { snprintf(mac_txt, sizeof mac_txt, "%s", mac ? mac : ""); touch_ui(); }
void ui_set_ident(const char *name, const char *version)
{
    snprintf(ble_name, sizeof ble_name, "%s", name ? name : "");
    snprintf(fw_ver, sizeof fw_ver, "%s", version ? version : "");
    touch_ui();
}
