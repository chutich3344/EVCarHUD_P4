/* Man ban do dan duong + man lan tu cam - xem navmap.h, docs/NAV_MAP_BLE.md */
#include "navmap.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "board.h"
#include "dashboard.h"
#include "dashboard_signs.h"
#include "ui_fonts.h"
#include "obstacle_ui.h"
extern const lv_image_dsc_t obs_ico_car64;

#ifdef ESP_PLATFORM
#include "esp_heap_caps.h"
#include "esp_log.h"
#define NM_ALLOC(sz) heap_caps_calloc(1, (sz), MALLOC_CAP_SPIRAM)
static const char *TAG = "navmap";
#define NM_LOG(...) ESP_LOGI(TAG, __VA_ARGS__)
#include "settings.h"
#define PORT_LOAD() settings_get_portrait()
#define PORT_SAVE(v) settings_set_portrait(v)
#else
#define PORT_LOAD() (getenv("NMPORT") != NULL)
#define PORT_SAVE(v) do { } while (0)
#define NM_ALLOC(sz) calloc(1, (sz))
#define NM_LOG(...) do { } while (0)
#endif

/* ---------------- du lieu (PSRAM) ---------------- */
#define MAX_RT 4000                     /* diem tuyen */
#define MAX_WP 14000                    /* diem duong pho */
#define MAX_WAY 2200                    /* so doan duong */
#define MAP_HOLD_MS 6000                /* khong co goi vi tri: an ban do */
#define LANE_HOLD_MS 3000
#define ALERT_HOLD_MS 6000
#define TICK_MS 66                      /* ~15 hinh/giay */

typedef struct { int16_t x, y; } p16_t;

static p16_t *rt, *wp, *rs;                 /* rs: tuyen dang nhan (chi thay rt khi du goi) */
static uint16_t *way_off;
static uint8_t *way_n, *way_cls;
static int rt_n, rt_total, wp_n, way_cnt;
static int rs_tot, rs_got;
/* 23/12: bo duong pho thu 2 (nhan ngam): app gui 'C' bit2 = bat dau bo moi, ban do van ve bo cu; 'C' bit3 = xong -> doi bo.
 * Truoc: 'C' 1 xoa sach roi nap lai 3-5 s qua BLE -> ban do trong / chap chon moi lan tai lai duong pho. */
static p16_t *wp2;
static uint16_t *way_off2;
static uint8_t *way_n2, *way_cls2;
static int wp2_n, way2_cnt;
static bool stg;
static int32_t org_la, org_lo;                  /* goc 'O' hien tai: goi 'O' trung goc (app noi lai) khong xoa ban do */
/* 23/12: ten pho chinh (goi 'S' tu app): diem dat chu (m) + ten, toi da 12 */
#define MAX_LAB 12
static struct { int16_t x, y; char t[32]; } lab[MAX_LAB];
static int lab_n;
#ifndef ESP_PLATFORM
#define OLD_PAL() (getenv("NMOLDPAL") != NULL)
#else
#define OLD_PAL() 0
#endif                     /* 23/12: tuyen dang nhan: tong diem, so diem da co lien tuc tu 0 */

/* vi tri xe (m, dong / bac so voi goc 'O'), huong 0 = bac, cung chieu kim dong ho */
static float tx, ty, th_deg, cx_, cy_, ch_deg;      /* t*: muc tieu tu goi; c*: dang ve (mem) */
static int spd_kmh, lim_kmh, rt_idx = -1;
static uint32_t bin_tick, pos_tick, lane_tick, al_tick, ban_tick, ban_ms;
static bool have_pos;
static uint8_t pflags;                                   /* bit0 dang dan, bit1 hien ban do ca khi khong dan, bit2 HUD doc, bit3 bien uoc tinh */
static float zoom = 0.55f;

/* D1 */
static bool d_on;
static int d_turn, d_dist = -1, d_exit, d_rem_m = -1, d_rem_min = -1;
static char d_eta[8], d_street[96];

/* E1 */
static int al_code, al_dist = -1, al_val;
static int al2_code, al2_dist = -1, al2_val;           /* 23/12: canh bao thu 2 (hang nho duoi) */
static lv_obj_t *wc2, *wc2_ico, *wc2_t, *wc2_m;
#define BLK_AL2 32
static char al_src;

/* L2 */
static int ln_n = 3, ln_lane = 2, ln_conf, ln_lead, ln_kmh, ln_lim, ln_min, ln_noov;
static char ln_view = 'T', ln_road[64];
static float ln_x = 2, ln_odo;

/* ---------------- doi tuong LVGL ---------------- */
static lv_obj_t *pg, *map, *lane;
static lv_obj_t *turn_card, *turn_img, *turn_d, *turn_st;
static lv_obj_t *ring, *ring_v, *ring_u, *mini, *mini_v;
static lv_obj_t *wc, *wc_ico, *wc_t, *wc_m, *wc_hd;
#define BLK_W 164                       /* 23/12 PA B: khoi toc do + canh bao */
#define BLK_TOP 108
#define BLK_AL 76
#define BLK_HW 42                       /* 23/12: hang "CAO TOC" + bien toi thieu */
static lv_obj_t *hwr, *hw_mn, *hw_mnv, *hw_t;
static int hw_tag;                      /* 0 CAO TOC, 1 LOI RA, 2 TRAM DUNG */
static int min_kmh;
static bool hw_on;
static lv_obj_t *pill_st, *pill_eta, *ban, *ban_t;
static lv_obj_t *dr;                                   /* 23/12 man 3 (dinh nghia duoi) */
static lv_obj_t *col_lim, *col_lim_v, *col_min, *col_min_v, *col_noov, *chip;
static lv_timer_t *tmr;
static int chip_x, chip_y;                           /* ve xong moi dat vi tri (khong dat trong luc ve) */
static int mode;                                     /* 0 an, 1 ban do, 2 lan */
static bool blink_on;
static bool port;                                    /* 22/12: dang ve doc 320x480 */
static int SW = UI_W, SH = UI_H;                     /* kich thuoc trang hien tai */

static lv_color_t hx(uint32_t c) { return lv_color_hex(c); }
char ble_src_live(void) __attribute__((weak));       /* ble_link.c (khong co tren PC) */
static char src_live(void) { return ble_src_live ? ble_src_live() : 0; }

static void hide(lv_obj_t *o, bool h)
{
    if (h) lv_obj_add_flag(o, LV_OBJ_FLAG_HIDDEN);
    else lv_obj_remove_flag(o, LV_OBJ_FLAG_HIDDEN);
}

static lv_obj_t *box(lv_obj_t *p, int x, int y, int w, int h, int r, uint32_t bg, lv_opa_t opa)
{
    lv_obj_t *o = lv_obj_create(p);
    lv_obj_remove_style_all(o);
    lv_obj_set_pos(o, x, y);
    lv_obj_set_size(o, w, h);
    lv_obj_set_style_radius(o, r, 0);
    lv_obj_set_style_bg_color(o, hx(bg), 0);
    lv_obj_set_style_bg_opa(o, opa, 0);
    lv_obj_remove_flag(o, LV_OBJ_FLAG_CLICKABLE | LV_OBJ_FLAG_SCROLLABLE);
    return o;
}

static lv_obj_t *lbl(lv_obj_t *p, const lv_font_t *f, uint32_t col)
{
    lv_obj_t *l = lv_label_create(p);
    lv_obj_set_style_text_font(l, f, 0);
    lv_obj_set_style_text_color(l, hx(col), 0);
    lv_label_set_text(l, "");
    return l;
}

static void pill_set(lv_obj_t *l, const char *t, int maxw)   /* nhan co nen: rong theo chu, toi da maxw */
{
    hide(l, !t || !t[0]);
    if (!t || !t[0]) return;
    if (strcmp(lv_label_get_text(l), t)) lv_label_set_text(l, t);
    lv_point_t sz;
    lv_text_get_size(&sz, t, lv_obj_get_style_text_font(l, 0), 0, 0, LV_COORD_MAX, LV_TEXT_FLAG_NONE);
    int w = sz.x + 26;
    lv_obj_set_width(l, w > maxw ? maxw : w);
}

static void fmt_m(char *b, size_t n, int m)
{
    if (m < 0) b[0] = 0;
    else if (m >= 1000) snprintf(b, n, "%d,%d km", m / 1000, (m % 1000) / 100);
    else snprintf(b, n, "%d m", m >= 100 ? (m + 5) / 10 * 10 : m);
}

/* ---------------- ve ban do ---------------- */
typedef struct { float ox, oy, k, hx, hy, cx, cy; int x0, y0; } view_t;

static inline void proj(const view_t *v, float x, float y, float *sx, float *sy)
{
    float dx = x - v->cx, dy = y - v->cy;
    float rx = v->hy, ry = -v->hx;
    *sx = v->x0 + v->ox + (dx * rx + dy * ry) * v->k;
    *sy = v->y0 + v->oy - (dx * v->hx + dy * v->hy) * v->k;
}

static void seg(lv_layer_t *L, float x1, float y1, float x2, float y2, int w, lv_color_t c, lv_opa_t opa)
{
    lv_draw_line_dsc_t d;
    lv_draw_line_dsc_init(&d);
    d.p1.x = x1; d.p1.y = y1; d.p2.x = x2; d.p2.y = y2;
    d.width = w; d.color = c; d.opa = opa;
    d.round_start = d.round_end = 1;
    lv_draw_line(L, &d);
}

static void dot(lv_layer_t *L, float x, float y, int r, lv_color_t c, lv_opa_t opa, int bw, lv_color_t bc)
{
    lv_draw_rect_dsc_t d;
    lv_draw_rect_dsc_init(&d);
    d.radius = LV_RADIUS_CIRCLE;
    d.bg_color = c; d.bg_opa = opa;
    d.border_width = bw; d.border_color = bc; d.border_opa = LV_OPA_COVER;
    lv_area_t a = {(int)x - r, (int)y - r, (int)x + r, (int)y + r};
    lv_draw_rect(L, &d, &a);
}

static void tri(lv_layer_t *L, float ax, float ay, float bx, float by, float cx, float cy, lv_color_t c, lv_opa_t opa)
{
    lv_draw_triangle_dsc_t d;
    lv_draw_triangle_dsc_init(&d);
    d.p[0].x = ax; d.p[0].y = ay; d.p[1].x = bx; d.p[1].y = by; d.p[2].x = cx; d.p[2].y = cy;
    d.bg_color = c; d.bg_opa = opa;
    lv_draw_triangle(L, &d);
}

static void quad(lv_layer_t *L, const float *q, lv_color_t c, lv_opa_t opa)   /* q: 4 diem x,y */
{
    tri(L, q[0], q[1], q[2], q[3], q[4], q[5], c, opa);
    tri(L, q[0], q[1], q[4], q[5], q[6], q[7], c, opa);
}

static void car_marker(lv_layer_t *L, float x, float y, bool night)
{
    lv_color_t rc = night ? hx(0x2F9BFF) : hx(0x1677E8);
    dot(L, x, y, 22, rc, 80, 0, rc);
    tri(L, x, y - 17, x + 13, y + 13, x, y + 5, rc, LV_OPA_COVER);
    tri(L, x, y - 17, x - 13, y + 13, x, y + 5, rc, LV_OPA_COVER);
    tri(L, x, y - 12, x + 9, y + 9, x, y + 3, hx(0xFFFFFF), LV_OPA_COVER);
    tri(L, x, y - 12, x - 9, y + 9, x, y + 3, hx(0xFFFFFF), LV_OPA_COVER);
}

#ifndef ESP_PLATFORM
void navmap_lab_demo(const char *const *names, int n)   /* PC: dat ten mau vao giua cac duong lon dai nhat */
{
    int used[MAX_WAY] = {0};
    lab_n = 0;
    for (int j = 0; j < n && lab_n < MAX_LAB; j++) {
        int best = -1, bk = 0;
        float bd = 1e9f;
        for (int w = 0; w < way_cnt; w++) {
            if (used[w] || way_cls[w] < 1) continue;
            for (int k = 0; k < way_n[w]; k++) {
                p16_t q = wp[way_off[w] + k];
                float hr = th_deg * (float)M_PI / 180.f, ex = q.x - tx, ey = q.y - ty;
                float fw = ex * sinf(hr) + ey * cosf(hr), lt = ex * cosf(hr) - ey * sinf(hr);
                if (fw < -40 || fw > 420 || lt < -110 || lt > 200) continue;
                float d = fabsf(fw - (40.f + j * 75.f)) + fabsf(lt) * 0.3f;
                if (d < bd) { bd = d; best = w; bk = k; }
            }
        }
        if (best < 0) break;
        used[best] = 1;
        p16_t q = wp[way_off[best] + bk];
        lab[lab_n].x = q.x; lab[lab_n].y = q.y;
        snprintf(lab[lab_n].t, sizeof lab[0].t, "%s", names[j]);
        lab_n++;
    }
}
#endif

static void map_draw(lv_event_t *e)
{
    lv_layer_t *L = lv_event_get_layer(e);
    lv_area_t a;
    lv_obj_get_coords(map, &a);
    int W = lv_area_get_width(&a), H = lv_area_get_height(&a);
    bool night = ui_is_night();
    float hr = ch_deg * (float)M_PI / 180.f;
    view_t v = {.ox = W < H ? W * 0.30f : W / 2.f, .oy = H * 0.78f,   /* 23/12 doc: xe lech trai, tuyen phia truoc khong bi khoi toc do (164 px ben phai) che */
                .k = zoom, .hx = sinf(hr), .hy = cosf(hr), .cx = cx_, .cy = cy_,
                .x0 = a.x1, .y0 = a.y1};
    /* 22/12: ban do luon nen toi (HUD phan chieu kinh); duong nho mo, tuyen xanh sang noi bat ca ngay lan dem */
    (void)night;
    /* 23/12: tong mau theo app (nen xanh den, duong xam, duong lon sang hon, khong cam); OLD_PAL: bang mau cu de so sanh */
    bool op = OLD_PAL();
    lv_color_t c_min = op ? hx(0x454B5A) : hx(0x323A4A), c_maj = op ? hx(0xB86A22) : hx(0x6B7790), c_trk = op ? hx(0xB86A22) : hx(0x8C97AE),
               c_rt = hx(0x2F9BFF);
    {
        lv_draw_rect_dsc_t bg;
        lv_draw_rect_dsc_init(&bg);
        bg.bg_color = hx(op ? 0x0B0D14 : 0x151A26); bg.bg_opa = LV_OPA_COVER;
        lv_draw_rect(L, &bg, &a);
    }
    float R = (W + H) / v.k;                          /* ban kinh can ve (m) */
    /* duong pho: nho truoc, lon sau */
    for (int pass = 0; pass < 2; pass++) {
        for (int w = 0; w < way_cnt; w++) {
            bool big = way_cls[w] >= 1;
            if (big != (pass == 1)) continue;
            int o = way_off[w], n = way_n[w];
            int lw = op ? (way_cls[w] >= 2 ? 11 : big ? 8 : 4) : (way_cls[w] >= 2 ? 9 : big ? 6 : 3);
            lv_color_t wc_ = way_cls[w] >= 2 ? c_trk : big ? c_maj : c_min;
            float px = 0, py = 0;
            bool pin = false;
            for (int i = 0; i < n; i++) {
                float x = wp[o + i].x, y = wp[o + i].y;
                bool in = fabsf(x - cx_) < R && fabsf(y - cy_) < R;
                float sx, sy;
                proj(&v, x, y, &sx, &sy);
                if (i && (in || pin)) seg(L, px, py, sx, sy, lw, wc_, LV_OPA_COVER);
                px = sx; py = sy; pin = in;
            }
        }
    }
    /* tuyen con lai: tu vi tri xe toi dich */
    if (rt_n > 1 && (pflags & 1)) {
        bool on = rt_idx >= 0 && rt_idx < rt_n - 1;
        int i0 = on ? rt_idx + 1 : 1;
        /* 23/12: tuyen bat dau tu diem chieu cua xe len doan hien tai (khong noi thang tu xe toi dinh ke: GPS lech
         * thi ve duong cheo sai); xe lech > 12 m: net dut mo tu xe toi tuyen */
        float sx0 = rt[0].x, sy0 = rt[0].y;
        if (on) {
            float ax = rt[rt_idx].x, ay = rt[rt_idx].y, bx = rt[rt_idx + 1].x, by = rt[rt_idx + 1].y;
            float dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
            float t = l2 > 0 ? ((cx_ - ax) * dx + (cy_ - ay) * dy) / l2 : 0;
            t = t < 0 ? 0 : t > 1 ? 1 : t;
            sx0 = ax + dx * t; sy0 = ay + dy * t;
            float off = hypotf(cx_ - sx0, cy_ - sy0);
            if (off > 12) {
                float qx, qy, cxs, cys;
                proj(&v, sx0, sy0, &qx, &qy);
                proj(&v, cx_, cy_, &cxs, &cys);
                float len = hypotf(qx - cxs, qy - cys);
                int nd = (int)(len / 10);
                for (int k = 0; k < nd; k += 2) {
                    float a0 = (float)k / nd, a1 = (float)(k + 1) / nd;
                    seg(L, cxs + (qx - cxs) * a0, cys + (qy - cys) * a0, cxs + (qx - cxs) * a1, cys + (qy - cys) * a1, 4, c_rt, 170);
                }
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            float px, py;
            proj(&v, sx0, sy0, &px, &py);
            for (int i = i0; i < rt_n; i++) {
                float sx, sy;
                proj(&v, rt[i].x, rt[i].y, &sx, &sy);
                if (op) { if (pass == 0) seg(L, px, py, sx, sy, 26, c_rt, 90); else seg(L, px, py, sx, sy, 12, c_rt, LV_OPA_COVER); }
                else if (pass == 0) seg(L, px, py, sx, sy, 16, hx(0x0B3D73), LV_OPA_COVER);   /* 23/12: vien dac (truoc 26 px mo -> chong mau o khop, nhin tho) */
                else seg(L, px, py, sx, sy, 9, c_rt, LV_OPA_COVER);
                px = sx; py = sy;
            }
        }
        float sx, sy;
        proj(&v, rt[rt_n - 1].x, rt[rt_n - 1].y, &sx, &sy);
        dot(L, sx, sy, 9, hx(0xE0313B), LV_OPA_COVER, 3, hx(0xFFFFFF));
    }
    /* ten pho chinh: chu trang nho tren nen toi, bo qua cho trung nhau / ra ngoai man / gan xe */
    if (!op) {
        lv_area_t used[MAX_LAB];
        int nu = 0;
        for (int i = 0; i < lab_n; i++) {
            float sx, sy;
            proj(&v, lab[i].x, lab[i].y, &sx, &sy);
            lv_point_t ts;
            lv_text_get_size(&ts, lab[i].t, &ui_font_txt14, 0, 0, LV_COORD_MAX, LV_TEXT_FLAG_NONE);
            lv_area_t r = {(int)sx - ts.x / 2 - 6, (int)sy - ts.y / 2 - 2, (int)sx + ts.x / 2 + 6, (int)sy + ts.y / 2 + 2};
            if (r.x1 < a.x1 + 4 || r.x2 > a.x2 - 4 || r.y1 < a.y1 + 4 || r.y2 > a.y2 - 4) continue;
            if (fabsf(sx - (a.x1 + v.ox)) < 40 && fabsf(sy - (a.y1 + v.oy)) < 40) continue;
            bool hit = false;
            for (int k = 0; k < nu && !hit; k++) hit = r.x1 < used[k].x2 + 4 && r.x2 > used[k].x1 - 4 && r.y1 < used[k].y2 + 4 && r.y2 > used[k].y1 - 4;
            if (hit) continue;
            used[nu++] = r;
            lv_draw_rect_dsc_t bd;
            lv_draw_rect_dsc_init(&bd);
            bd.radius = 8; bd.bg_color = hx(0x0B0D14); bd.bg_opa = 200;
            lv_draw_rect(L, &bd, &r);
            lv_draw_label_dsc_t ld;
            lv_draw_label_dsc_init(&ld);
            ld.font = &ui_font_txt14; ld.color = hx(0xDDE3EE); ld.text = lab[i].t; ld.align = LV_TEXT_ALIGN_CENTER;
            lv_area_t t = {r.x1, r.y1 + 2, r.x2, r.y2};
            lv_draw_label(L, &ld, &t);
        }
    }
    car_marker(L, a.x1 + v.ox, a.y1 + v.oy, true);
}

/* ---------------- ve lan (khong dan duong) ---------------- */
static void car_box(lv_layer_t *L, float x, float y, float w, float h, lv_color_t c, bool glow)
{
    lv_draw_rect_dsc_t d;
    lv_draw_rect_dsc_init(&d);
    d.radius = (int)(w * 0.2f);
    d.bg_color = c; d.bg_opa = LV_OPA_COVER;
    if (glow) { d.shadow_color = c; d.shadow_width = 16; d.shadow_opa = LV_OPA_70; }
    lv_area_t a = {(int)(x - w / 2), (int)(y - h / 2), (int)(x + w / 2), (int)(y + h / 2)};
    lv_draw_rect(L, &d, &a);
    lv_draw_rect_dsc_init(&d);
    d.bg_color = hx(0x000000); d.bg_opa = 110;
    lv_area_t g = {a.x1 + 3, (int)(a.y1 + h * 0.22f), a.x2 - 3, (int)(a.y1 + h * 0.40f)};
    lv_draw_rect(L, &d, &g);
}

static void lane_draw(lv_event_t *e)
{
    lv_layer_t *L = lv_event_get_layer(e);
    lv_area_t a;
    lv_obj_get_coords(lane, &a);
    int W = lv_area_get_width(&a), H = lv_area_get_height(&a);
    bool night = ui_is_night();
    lv_color_t road = night ? hx(0x1A1D24) : hx(0x9EA3AE), line = night ? hx(0xC9CED8) : hx(0xFFFFFF),
               green = hx(0x22C55E), lead = hx(0x33AAFF);
    const float lw = 3.5f;
    int n = ln_n < 1 ? 1 : ln_n > 8 ? 8 : ln_n;
    float rw = n * lw, carx = (ln_x - 0.5f) * lw - rw / 2;         /* ln_x: 1..n */
    if (ln_view != 'P') {                                           /* 2D nhin tu tren */
        float ppm = 11, zs = 3.6f, cx = a.x1 + W / 2.f, ego = a.y1 + H * 0.7f;
        lv_draw_rect_dsc_t d;
        lv_draw_rect_dsc_init(&d);
        d.bg_color = road; d.bg_opa = LV_OPA_COVER;
        lv_area_t r = {(int)(cx - rw / 2 * ppm), a.y1, (int)(cx + rw / 2 * ppm), a.y2};
        lv_draw_rect(L, &d, &r);
        lv_draw_rect_dsc_init(&d);
        d.bg_color = green; d.bg_opa = 90;
        d.bg_grad.dir = LV_GRAD_DIR_VER;
        d.bg_grad.stops[0].color = green; d.bg_grad.stops[0].opa = 0; d.bg_grad.stops[0].frac = 0;
        d.bg_grad.stops[1].color = green; d.bg_grad.stops[1].opa = 150; d.bg_grad.stops[1].frac = 255;
        d.bg_grad.stops_count = 2;
        lv_area_t g = {(int)(cx + (carx - lw / 2) * ppm + 2), a.y1, (int)(cx + (carx + lw / 2) * ppm - 2), (int)ego};
        lv_draw_rect(L, &d, &g);
        float off = fmodf(ln_odo * zs, 6 * zs * 2);
        for (int i = 0; i <= n; i++) {
            float x = cx + (-rw / 2 + i * lw) * ppm;
            if (i == 0 || i == n) { seg(L, x, a.y1, x, a.y2, 3, line, LV_OPA_COVER); continue; }
            for (float y = a.y1 - 12 * zs + off; y < a.y2; y += 12 * zs) seg(L, x, y, x, y + 6 * zs, 2, line, LV_OPA_COVER);
        }
        if (ln_lead > 0) car_box(L, cx + carx * ppm, ego - ln_lead * zs, 1.8f * ppm, 4.2f * ppm, lead, false);
        car_box(L, cx + carx * ppm, ego, 1.8f * ppm, 4.2f * ppm, green, true);
        chip_x = (int)(W / 2.f + (carx + lw / 2) * ppm + 4); chip_y = (int)(H * 0.7f) - 12;
    } else {                                                        /* 3D phoi canh */
        float hz = a.y1 + H * 0.34f, f = H * 0.8f, hc = 3.2f, cx = a.x1 + W / 2.f, camx = carx * 0.85f;
#define P3(X, Z, SX, SY) do { SX = cx + f * ((X) - camx) / (Z); SY = hz + f * hc / (Z); } while (0)
        float q[8];
        P3(-rw / 2 - 1, 2.2f, q[0], q[1]); P3(rw / 2 + 1, 2.2f, q[2], q[3]);
        P3(rw / 2 + 1, 400, q[4], q[5]); P3(-rw / 2 - 1, 400, q[6], q[7]);
        quad(L, q, road, LV_OPA_COVER);
        static const float gz[3] = {9, 25, 70};
        static const lv_opa_t ga[2] = {115, 64};
        for (int i = 0; i < 2; i++) {
            P3(carx - lw / 2 + .15f, gz[i], q[0], q[1]); P3(carx + lw / 2 - .15f, gz[i], q[2], q[3]);
            P3(carx + lw / 2 - .15f, gz[i + 1], q[4], q[5]); P3(carx - lw / 2 + .15f, gz[i + 1], q[6], q[7]);
            quad(L, q, green, ga[i]);
        }
        float off = fmodf(ln_odo, 12);
        for (int i = 0; i <= n; i++) {
            float x = -rw / 2 + i * lw, sx1, sy1, sx2, sy2;
            if (i == 0 || i == n) {
                P3(x, 2.2f, sx1, sy1); P3(x, 400, sx2, sy2);
                seg(L, sx1, sy1, sx2, sy2, 2, line, LV_OPA_COVER);
                continue;
            }
            for (float z = 2.2f - off + 12; z < 200; z += 12) {
                P3(x, z, sx1, sy1); P3(x, z + 6, sx2, sy2);
                int w = (int)(12 / z) + 1;
                seg(L, sx1, sy1, sx2, sy2, w, line, LV_OPA_COVER);
            }
        }
        if (ln_lead > 3) {
            float z = (float)ln_lead, x1, y1, x2, y2;
            P3(carx - 0.9f, z, x1, y1); P3(carx + 0.9f, z, x2, y2);
            float h = f * 1.4f / z;
            car_box(L, (x1 + x2) / 2, y1 - h / 2, x2 - x1, h, lead, false);
            (void)y2;
        }
        float x1, y1, x2, y2;
        P3(carx - 0.9f, 9, x1, y1); P3(carx + 0.9f, 9, x2, y2);
        float h = f * 1.4f / 9;
        (void)y2;
        car_box(L, (x1 + x2) / 2, y1 - h / 2, x2 - x1, h, green, true);
        P3(carx + lw / 2, 9, x1, y1);
        chip_x = (int)(x1 - a.x1) + 4; chip_y = (int)(y1 - a.y1) - 22;
#undef P3
    }
}

/* ---------------- lop phu ---------------- */
static void ring_paint(int kmh, int lim, bool warn)
{
    char b[8];
    snprintf(b, sizeof b, "%02d", kmh < 0 ? 0 : kmh % 1000);   /* 23/12 anh Kevin: luon 2 chu so (dung yen "00") */
    lv_label_set_text(ring_v, b);
    const lv_font_t *rf = kmh >= 100 ? &ui_font_r50 : &ui_font_r76;   /* 23/12: to hon ~25% (anh Kevin) */
    lv_obj_set_style_text_font(ring_v, rf, 0);
    lv_obj_set_y(ring_v, (BLK_TOP - rf->line_height) / 2);
    bool over = lim > 0 && kmh > lim + 2;
    uint32_t c = over ? 0xFF4D4F : warn ? 0xFFC21A : 0x22C55E;
    lv_obj_set_style_border_color(ring, hx(over && !blink_on ? 0x5A1416 : c), 0);
    lv_obj_set_style_text_color(ring_v, hx(c), 0);           /* 23/12: qua toc chi vach trai chop, so do dung yen */
    lv_obj_set_style_text_color(ring_u, hx(c), 0);
    hide(mini, lim <= 0);
    bool est = (pflags & 8) && lim > 0 && ui_get_limit() <= 0;   /* bit3: so uoc tinh theo luat (OSM khong ghi) */
    lv_obj_set_style_border_color(mini, hx(est ? 0x8A93A3 : 0xE01E26), 0);
    if (lim > 0) {
        snprintf(b, sizeof b, "%d", lim % 1000);
        lv_label_set_text(mini_v, b);
        lv_obj_set_style_text_font(mini_v, lim >= 100 ? &ui_font_txt20 : &ui_font_dist26, 0);   /* 23/12: Inter nhu so khac (truoc Mono, so 0 co cham) */
        lv_obj_center(mini_v);
    }
}

static uint32_t alert_col(int code)
{
    if (code == 1 || code == 5 || code == 13) return 0xFF4D4F;                       /* CSGT, tai nan, xe dung */
    if (code == 2 || code == 3 || (code >= 40 && code <= 46)) return 0xFF8A3D;       /* camera */
    return 0xFFC21A;
}

static void overlay_map(void)
{
    char b[48];
    /* the re */
    bool tc = d_on && d_turn > 0;
    hide(turn_card, !tc);
    if (port) lv_obj_set_y(ring, tc ? 90 : 8);           /* 23/12 anh Kevin: khong co the re -> khoi toc do len sat goc tren phai */
    if (tc) {
        const lv_image_dsc_t *im = arrow_for_turn(d_turn);
        hide(turn_img, !im);
        if (im) lv_image_set_src(turn_img, im);
        fmt_m(b, sizeof b, d_dist);
        lv_label_set_text(turn_d, b);
        lv_label_set_text(turn_st, d_street);
    }
    /* canh bao: tu app (E1); khong co thi lay tin Waze/GOFA/VML ma HUD nhan thang (HLP / 0x3038 / V1) */
    int lim = ui_get_limit() > 0 ? ui_get_limit() : lim_kmh;      /* Waze/GOFA noi thang HUD > app (Waze Data API / OSM) */
    bool al = al_code > 0 && lv_tick_elaps(al_tick) < ALERT_HOLD_MS;
    ui_alert_t hx_al;
    if (!al && ui_get_alert(&hx_al) && hx_al.code > 0) {
        al = true;
        al_code = hx_al.code; al_dist = hx_al.dist; al_val = hx_al.code == 6 ? hx_al.jam_min : hx_al.value; al_src = 0;
        ui_alert_t a2;
        if (ui_get_alert_n(1, &a2) && a2.code > 0) { al2_code = a2.code; al2_dist = a2.dist; al2_val = a2.jam_min ? a2.jam_min : a2.value; }
        else al2_code = 0;
        al_tick = lv_tick_get() - ALERT_HOLD_MS + 1500;          /* giu 1,5 s, nhip sau doc lai */
    }
    bool over = lim > 0 && spd_kmh > lim + 2;
    bool show_wc = al || over;
    hide(wc, !show_wc);
    bool hw = hw_on && mode == 1;                 /* 23/12: dang tren cao toc (app: OSM motorway) */
    hide(hwr, !hw);
    if (hw) {
        static const char *const HWT[] = {"CAO TỐC", "LỐI RA", "TRẠM DỪNG"};
        lv_label_set_text(hw_t, HWT[hw_tag < 3 ? hw_tag : 0]);
        lv_obj_center(hw_t);
        hide(hw_mn, min_kmh <= 0);
        snprintf(b, sizeof b, "%d", min_kmh % 1000);
        lv_label_set_text(hw_mnv, b);
        lv_obj_center(hw_mnv);
    }
    lv_obj_set_y(wc, BLK_TOP + (hw ? BLK_HW : 0));
    bool w2 = show_wc && al && al2_code > 0;
    hide(wc2, !w2);
    if (w2) {
        ui_alert_t x = {.code = al2_code, .dist = al2_dist, .value = al2_val, .jam_min = al2_code == 6 ? al2_val : 0};
        lv_image_set_src(wc2_ico, sign_for_alert(al2_code));
        if (al2_code == 6 && al2_val > 0) { snprintf(b, sizeof b, "Kẹt xe +%dp", al2_val % 1000); lv_label_set_text(wc2_m, b); }
        else lv_label_set_text(wc2_m, ui_alert_label(&x));
        fmt_m(b, sizeof b, al2_dist);
        lv_label_set_text(wc2_t, b[0] ? b : "");
        lv_obj_set_style_text_color(wc2_m, hx(alert_col(al2_code)), 0);
    }
    lv_obj_set_height(wc, BLK_AL + (w2 ? BLK_AL2 : 0));
    lv_obj_set_height(ring, BLK_TOP + (hw ? BLK_HW : 0) + (show_wc ? BLK_AL + (w2 ? BLK_AL2 : 0) : 0));
    bool warn = false;
    if (show_wc) {
        uint32_t c;
        if (over && (!al || alert_col(al_code) != 0xFF4D4F)) {
            c = 0xFF4D4F;
            lv_image_set_src(wc_ico, &sign_cam_speed);
            snprintf(b, sizeof b, "VƯỢT TỐC ĐỘ");
            lv_label_set_text(wc_m, b);
            snprintf(b, sizeof b, "%d", lim);
            lv_label_set_text(wc_t, b);
        } else {
            c = alert_col(al_code);
            warn = c == 0xFFC21A;
            ui_alert_t x = {.code = al_code, .dist = al_dist, .value = al_val, .jam_min = al_code == 6 ? al_val : 0};
            lv_image_set_src(wc_ico, sign_for_alert(al_code));
            fmt_m(b, sizeof b, al_dist);
            lv_label_set_text(wc_t, b[0] ? b : "--");
            lv_label_set_text(wc_m, ui_alert_label(&x));
        }
        bool bl = (c != 0xFFC21A) && (over || (al_dist >= 0 && al_dist < 150));
        lv_obj_set_style_bg_color(wc_hd, hx(bl && !blink_on ? 0x3A2A1E : c), 0);
        lv_obj_set_style_text_color(wc_m, hx(bl && !blink_on ? c : 0x140A00), 0);
        warn = true;                                    /* co canh bao: vien trai vang (qua toc do van do chop) */
    }
    ring_paint(spd_kmh, lim, warn);
    /* duoi */
    pill_set(pill_st, d_street, port ? SW - 16 : 230);
    b[0] = 0;
    if (d_rem_m >= 0) {
        char d[16];
        fmt_m(d, sizeof d, d_rem_m);
        snprintf(b, sizeof b, "%s%s%s", d_eta, d_eta[0] ? " · " : "", d);
    }
    char sl = src_live();                               /* nguon noi thang HUD dang song: de biet Waze/GOFA co gui khong */
    if (sl) {
        size_t k = strlen(b);
        snprintf(b + k, sizeof b - k, "%s%s", k ? " · " : "", sl == 'W' ? "Waze" : "GOFA");
    }
    pill_set(pill_eta, b, port ? SW - 16 : 220);
}

static void overlay_lane(void)
{
    char b[48];
    ring_paint(ln_kmh, ui_get_limit() > 0 ? ui_get_limit() : ln_lim, false);
    hide(col_lim, true);                                /* bien gioi han da long canh vong toc do */
    hide(col_min, ln_min <= 0);
    if (ln_min > 0) { snprintf(b, sizeof b, "%d", ln_min); lv_label_set_text(col_min_v, b); }
    hide(col_noov, !ln_noov);
    snprintf(b, sizeof b, "Làn %d/%d · %d%%", ln_lane, ln_n, ln_conf);
    lv_label_set_text(chip, b);
    pill_set(pill_st, ln_road, port ? SW - 16 : 250);
    int h, m;
    b[0] = 0;
    if (ui_get_clock(&h, &m)) snprintf(b, sizeof b, "%02d:%02d", h, m);
    pill_set(pill_eta, b, 120);
}

/* vi tri cac o theo huong man: ngang 480x320 / doc 320x480 */
static void place(int m)
{
    lv_obj_set_size(pg, SW, SH);
    lv_obj_set_size(map, SW, SH);
    lv_obj_set_size(lane, SW, SH);
    int ry = port ? (m == 1 ? 90 : 10) : (m == 1 ? 98 : 10);       /* doc: vong duoi the re (the re rong ca man) */
    lv_obj_set_width(turn_card, port ? SW - 16 : 196);
    /* 23/12 anh Kevin: the re doc can lai - mui ten giua doc, khoi chu (met + ten) can giua doc, ten duong chu to hon */
    {
        const lv_font_t *sf = port ? &ui_font_txt20 : &ui_font_txt16;
        int ax = port ? 12 : 2, tx = port ? 88 : 72, ih = 74 - 4;
        int th = (int)ui_font_dist30.line_height + 2 + (int)sf->line_height, ty = (ih - th) / 2;
        lv_obj_set_pos(turn_img, ax, (ih - 64) / 2);
        lv_obj_set_style_text_font(turn_st, sf, 0);
        lv_obj_set_pos(turn_d, tx, ty);
        lv_obj_set_pos(turn_st, tx, ty + (int)ui_font_dist30.line_height + 2);
        lv_obj_set_width(turn_st, (port ? SW - 16 : 196) - 4 - tx - 8);
    }
    lv_obj_set_pos(ring, SW - 8 - BLK_W, port ? ry : (m == 1 ? 8 : 10));
    lv_obj_set_pos(col_lim, 8, SH - (port ? 84 : 44) - 3 * 59);
    lv_obj_set_pos(col_min, 8, SH - (port ? 84 : 44) - 2 * 59);
    lv_obj_set_pos(col_noov, 11, SH - (port ? 84 : 44) - 59 + 3);
    if (port) lv_obj_align(pill_st, LV_ALIGN_BOTTOM_LEFT, 8, -46);  /* doc: ten duong 1 dong, gio den dong duoi */
    else lv_obj_align(pill_st, LV_ALIGN_BOTTOM_LEFT, 8, -6);
    lv_obj_align(pill_eta, LV_ALIGN_BOTTOM_RIGHT, -8, -6);
    if (port) { lv_obj_set_size(ban, SW - 24, 64); lv_obj_set_pos(ban, 12, SH - 170); }
    else { lv_obj_set_size(ban, 330, 64); lv_obj_set_pos(ban, 12, 196); }
    lv_obj_set_width(ban_t, (port ? SW - 24 : 330) - 20);
    lv_obj_center(ban_t);
}

static void set_port(bool on)                       /* doi huong panel + bo cuc (chi khi trang ban do/lan dang hien) */
{
    if (on == port) return;
    port = on;
    board_set_portrait(on);
    SW = on ? UI_H : UI_W;
    SH = on ? UI_W : UI_H;
    NM_LOG("huong %s", on ? "doc" : "ngang");
}

static void layout(int m)
{
    place(m);
    hide(map, m != 1);
    hide(lane, m != 2);
    hide(turn_card, m != 1);
    hide(wc, true);
    hide(chip, m != 2);
    hide(col_lim, m != 2); hide(col_min, m != 2); hide(col_noov, m != 2);
    hide(dr, m != 3);
    hide(ring, m == 3);
    hide(pill_st, m == 3); hide(pill_eta, m == 3);
}

/* ======== 23/12 man 3: Waze/GOFA noi thang HUD (khong qua app Nav), bo cuc DOC 320x480 - PA A "the re to tren cung" ========
 * Tren: the re to (mui ten 84 px, met, ten duong 2 dong, hang lan trong the). Chua co huong re (Waze "Di den duong duoc chi dan",
 * trn=0 / dist<0): mui ten xanh + "Di toi tuyen". Giua: o toc do (vien trai doi mau, so to giua) + bien to ben phai (khong co bien
 * thi o toc do rong het). Duoi: dai canh bao. Day: 3 o Den / Con / Quang. Khong dan duong: chi toc do + bien + canh bao. */
static lv_obj_t *dr_src, *dr_clk, *dr_sp, *dr_spu, *dr_spv, *dr_sg, *dr_sgv, *dr_mn, *dr_mnv,
                *dr_card, *dr_arr, *dr_d, *dr_go, *dr_st, *dr_ln[6], *dr_lni[6][8], *dr_al, *dr_alb, *dr_aln, *dr_ald, *dr_ali,
                *dr_bar, *dr_bv[3], *dr_bc[3],
                *dr_tl[3], *dr_ti[3], *dr_tcar[3], *dr_tbox[3], *dr_tlamp[3][3], *dr_tv[3];   /* 23/12 hang o: canh bao / den / xe truoc */
#define DR_TILE_H 78
#define DR_X 10
#define DR_W (UI_H - 2 * DR_X)
#define DR_CARD_Y 34
#define DR_BAR_H 54

static void dr_build(lv_obj_t *p)
{
    dr = box(p, 0, 0, UI_H, UI_W, 0, 0x000000, LV_OPA_TRANSP);
    dr_src = lbl(dr, &ui_font_cap12, 0x04202E);
    lv_obj_set_style_bg_opa(dr_src, LV_OPA_COVER, 0);
    lv_obj_set_style_radius(dr_src, 6, 0);
    lv_obj_set_style_pad_hor(dr_src, 7, 0);
    lv_obj_set_style_pad_ver(dr_src, 3, 0);
    lv_obj_set_pos(dr_src, 12, 8);
    dr_clk = lbl(dr, &ui_font_txt14, 0xFFFFFF);
    lv_obj_align(dr_clk, LV_ALIGN_TOP_RIGHT, -12, 8);
    /* the re */
    dr_card = box(dr, DR_X, DR_CARD_Y, DR_W, 112, 18, 0x1C2230, LV_OPA_COVER);
    lv_obj_set_style_border_width(dr_card, 2, 0);
    lv_obj_set_style_border_color(dr_card, hx(0x2F9BFF), 0);
    dr_arr = lv_image_create(dr_card);
    lv_image_set_pivot(dr_arr, 0, 0);
    lv_image_set_scale(dr_arr, 336);                    /* 64 -> 84 px */
    lv_obj_set_style_image_recolor(dr_arr, hx(0x2F9BFF), 0);
    lv_obj_set_pos(dr_arr, 8, 12);
    dr_d = lbl(dr_card, &ui_font_dist30, 0xFFFFFF);
    lv_obj_set_pos(dr_d, 102, 12);
    dr_go = lbl(dr_card, &ui_font_txt26, 0xFFFFFF);    /* chua co huong re */
    lv_label_set_text(dr_go, "Đi tới tuyến");
    lv_obj_set_pos(dr_go, 102, 14);
    dr_st = lbl(dr_card, &ui_font_txt20, 0xDDE3EE);
    lv_obj_set_pos(dr_st, 102, 50);
    lv_obj_set_size(dr_st, DR_W - 4 - 102 - 10, 2 * ui_font_txt20.line_height);
    lv_label_set_long_mode(dr_st, LV_LABEL_LONG_DOT);   /* 2 dong, khong cat giua chu nhu ban cu */
    static const lv_image_dsc_t *const la[8] = {&arrow_straight, &arrow_slight_left, &arrow_left, &arrow_sharp_left,
                                                &arrow_slight_right, &arrow_right, &arrow_sharp_right, &arrow_uturn};
    for (int i = 0; i < 6; i++) {
        dr_ln[i] = box(dr_card, 0, 108, 44, 52, 8, 0x14532D, LV_OPA_COVER);
        lv_obj_set_style_border_width(dr_ln[i], 2, 0);
        for (int k = 0; k < 8; k++) {
            lv_obj_t *im = lv_image_create(dr_ln[i]);
            lv_image_set_src(im, la[k]);
            lv_image_set_pivot(im, 0, 0);
            lv_image_set_scale(im, 160);                /* 64 -> 40 px */
            lv_obj_set_style_image_recolor_opa(im, LV_OPA_COVER, 0);
            lv_obj_set_pos(im, 0, 4);
            dr_lni[i][k] = im;
        }
    }
    /* o toc do */
    dr_sp = box(dr, DR_X, 160, DR_W, 150, 12, 0x0A0B0F, LV_OPA_COVER);
    lv_obj_set_style_border_side(dr_sp, LV_BORDER_SIDE_LEFT, 0);
    lv_obj_set_style_border_width(dr_sp, 6, 0);
    dr_spv = lbl(dr_sp, &ui_font_d104, 0x22C55E);
    dr_spu = lbl(dr_sp, &ui_font_cap12, 0x22C55E);
    lv_label_set_text(dr_spu, "KM/H");
    /* bien gioi han to */
    dr_sg = box(dr, DR_X + DR_W - 104, 160, 104, 104, LV_RADIUS_CIRCLE, 0xFFFFFF, LV_OPA_COVER);
    lv_obj_set_style_border_width(dr_sg, 10, 0);
    lv_obj_set_style_border_color(dr_sg, hx(0xE01E26), 0);
    dr_sgv = lbl(dr_sg, &ui_font_r44, 0x000000);
    lv_obj_center(dr_sgv);
    dr_mn = box(dr, 0, 0, 40, 40, LV_RADIUS_CIRCLE, 0x1D4ED8, LV_OPA_COVER);   /* toc do toi thieu (cao toc), goc duoi bien */
    lv_obj_set_style_border_width(dr_mn, 2, 0);
    lv_obj_set_style_border_color(dr_mn, hx(0xFFFFFF), 0);
    dr_mnv = lbl(dr_mn, &ui_font_txt16, 0xFFFFFF);
    lv_obj_center(dr_mnv);
    /* dai canh bao */
    dr_al = box(dr, DR_X, 0, DR_W, 50, 12, 0x0A0B0F, LV_OPA_COVER);
    lv_obj_set_style_clip_corner(dr_al, true, 0);
    dr_alb = box(dr_al, 0, 0, 8, 50, 0, 0xFF8A3D, LV_OPA_COVER);
    dr_aln = lbl(dr_al, &ui_font_txt16, 0xFF8A3D);
    lv_obj_set_pos(dr_aln, 20, 4);
    lv_obj_set_width(dr_aln, DR_W - 20 - 56);
    lv_label_set_long_mode(dr_aln, LV_LABEL_LONG_DOT);
    dr_ald = lbl(dr_al, &ui_font_txt20, 0xFFFFFF);
    lv_obj_set_pos(dr_ald, 20, 23);
    dr_ali = lv_image_create(dr_al);
    lv_image_set_pivot(dr_ali, 0, 0);
    lv_image_set_scale(dr_ali, 213);                    /* 48 -> 40 px */
    lv_obj_set_pos(dr_ali, DR_W - 50, 5);
    /* hang o (khi co den giao thong / xe truoc / 2 canh bao): icon tren, so duoi */
    for (int i = 0; i < 3; i++) {
        dr_tl[i] = box(dr, 0, 0, 96, DR_TILE_H, 12, 0x0A0B0F, LV_OPA_COVER);
        lv_obj_set_style_border_width(dr_tl[i], 2, 0);
        dr_ti[i] = lv_image_create(dr_tl[i]);
        lv_image_set_pivot(dr_ti[i], 0, 0);
        lv_image_set_scale(dr_ti[i], 213);              /* bien 48 -> 40 */
        dr_tcar[i] = lv_image_create(dr_tl[i]);
        lv_image_set_src(dr_tcar[i], &obs_ico_car64);
        lv_image_set_pivot(dr_tcar[i], 0, 0);
        lv_image_set_scale(dr_tcar[i], 160);            /* 64 -> 40 */
        lv_obj_set_style_image_recolor_opa(dr_tcar[i], LV_OPA_COVER, 0);
        dr_tbox[i] = box(dr_tl[i], 0, 6, 20, 44, 6, 0x15171D, LV_OPA_COVER);   /* hop den 3 bong */
        lv_obj_set_style_border_width(dr_tbox[i], 1, 0);
        lv_obj_set_style_border_color(dr_tbox[i], hx(0x3A3D48), 0);
        for (int k = 0; k < 3; k++) dr_tlamp[i][k] = box(dr_tbox[i], 4, 3 + k * 13, 11, 11, LV_RADIUS_CIRCLE, 0x2A2D36, LV_OPA_COVER);
        dr_tv[i] = lbl(dr_tl[i], &ui_font_txt20, 0xFFFFFF);
        hide(dr_tl[i], true);
    }
    /* day: Den / Con / Quang */
    dr_bar = box(dr, DR_X, UI_W - 8 - DR_BAR_H, DR_W, DR_BAR_H, 14, 0x1C2230, LV_OPA_COVER);
    static const char *const cap[3] = {"ĐẾN", "CÒN", "QUÃNG"};
    for (int i = 0; i < 3; i++) {
        int cw = DR_W / 3;
        if (i) box(dr_bar, i * cw, 10, 1, DR_BAR_H - 20, 0, 0x343C4E, LV_OPA_COVER);
        dr_bc[i] = lbl(dr_bar, &ui_font_cap12, 0xFFFFFF);
        lv_label_set_text(dr_bc[i], cap[i]);
        lv_obj_set_width(dr_bc[i], cw);
        lv_obj_set_style_text_align(dr_bc[i], LV_TEXT_ALIGN_CENTER, 0);
        lv_obj_set_pos(dr_bc[i], i * cw, 6);
        dr_bv[i] = lbl(dr_bar, &ui_font_txt20, 0xFFFFFF);
        lv_obj_set_width(dr_bv[i], cw);
        lv_obj_set_style_text_align(dr_bv[i], LV_TEXT_ALIGN_CENTER, 0);
        lv_obj_set_pos(dr_bv[i], i * cw, 22);
    }
    hide(dr, true);
}

int navmap_card_style = 2;                               /* 23/12 so sanh: 0 met tren / ten duoi, 1 mui ten + ten tren, met duoi */
static bool dr_day;                                   /* 23/12: man doc theo Ngay/Dem cua Cai dat */
#define DRC(n, d) (dr_day ? (uint32_t)(d) : (uint32_t)(n))
static void dr_theme(void)
{
    static int last = -1;
    bool day = !ui_is_night();
    if ((int)day == last) return;
    last = day;
    dr_day = day;
    lv_obj_set_style_bg_color(dr, hx(0xE9EDF2), 0);
    lv_obj_set_style_bg_opa(dr, day ? LV_OPA_COVER : LV_OPA_TRANSP, 0);
    lv_obj_set_style_text_color(dr_clk, hx(DRC(0xFFFFFF, 0x1F2937)), 0);
    lv_obj_set_style_bg_color(dr_card, hx(DRC(0x1C2230, 0xFFFFFF)), 0);
    lv_obj_set_style_border_color(dr_card, hx(DRC(0x2F9BFF, 0x1677E8)), 0);
    lv_obj_set_style_text_color(dr_d, hx(DRC(0xFFFFFF, 0x0B0F17)), 0);
    lv_obj_set_style_text_color(dr_go, hx(DRC(0xFFFFFF, 0x0B0F17)), 0);
    lv_obj_set_style_text_color(dr_st, hx(DRC(0xDDE3EE, 0x3A4350)), 0);
    lv_obj_set_style_bg_color(dr_sp, hx(DRC(0x0A0B0F, 0xFFFFFF)), 0);
    lv_obj_set_style_bg_color(dr_al, hx(DRC(0x0A0B0F, 0xFFFFFF)), 0);
    lv_obj_set_style_text_color(dr_ald, hx(DRC(0xFFFFFF, 0x0B0F17)), 0);
    for (int i = 0; i < 3; i++) {
        lv_obj_set_style_bg_color(dr_tl[i], hx(DRC(0x0A0B0F, 0xFFFFFF)), 0);
        lv_obj_set_style_bg_color(dr_tbox[i], hx(DRC(0x15171D, 0x1F2430)), 0);
        lv_obj_set_style_text_color(dr_bv[i], hx(DRC(0xFFFFFF, 0x0B0F17)), 0);
        lv_obj_set_style_text_color(dr_bc[i], hx(DRC(0xFFFFFF, 0x3A4250)), 0);
    }
    lv_obj_set_style_bg_color(dr_bar, hx(DRC(0x1C2230, 0xFFFFFF)), 0);
    uint32_t cnt = lv_obj_get_child_count(dr_bar);
    for (uint32_t i = 0; i < cnt; i++) {                  /* vach ngan 3 o */
        lv_obj_t *c = lv_obj_get_child(dr_bar, (int32_t)i);
        if (!lv_obj_check_type(c, &lv_label_class)) lv_obj_set_style_bg_color(c, hx(DRC(0x343C4E, 0xD5DAE1)), 0);
    }
}

static int dr_row_h(void)                             /* cao hang duoi o toc do: 0 / dai 50 / hang o 78 */
{
    ui_alert_t a, a2;
    bool al = ui_get_alert(&a) && a.code > 0;
    int lim = ui_get_limit(), spd = ui_get_speed();
    bool tl = obstacle_ui_tl_get(NULL, NULL, NULL), gap = obstacle_ui_gap_get(NULL, NULL, NULL);
    bool al2 = al && ui_get_alert_n(1, &a2) && a2.code > 0;
    int n = tl + gap + al + (al2 && (tl || gap));
    if (n >= 2 || tl || gap) return DR_TILE_H;
    return al || (lim > 0 && spd > lim + 2) ? 50 : 0;
}

static void dr_render(void)
{
    char b[48];
    dr_theme();
    char sl = src_live();
    hide(dr_src, !sl);
    if (sl) {
        lv_label_set_text(dr_src, sl == 'W' ? "waze" : "GOFA");
        lv_obj_set_style_bg_color(dr_src, hx(sl == 'W' ? 0x33CCFF : 0x0B8F4D), 0);
        lv_obj_set_style_text_color(dr_src, hx(sl == 'W' ? 0x04202E : 0xFFFFFF), 0);
    }
    int h, m;
    if (ui_get_clock(&h, &m)) { snprintf(b, sizeof b, "%02d:%02d", h, m); lv_label_set_text(dr_clk, b); }
    else lv_label_set_text(dr_clk, "");
    int spd = ui_get_speed(), lim = ui_get_limit();
    bool over = lim > 0 && spd > lim + 2;
    ui_alert_t al;
    bool has_al = ui_get_alert(&al) && al.code > 0;
    bool sa = has_al || over;
    /* the re */
    ui_nav_info_t nv;
    bool nav = ui_get_nav(&nv);
    int y = DR_CARD_Y;
    hide(dr_card, !nav);
    hide(dr_bar, !nav);
    if (nav) {
        const lv_image_dsc_t *im = nv.dist >= 0 ? arrow_for_turn(nv.turn) : NULL;
        bool pre = !im;                                  /* chua co huong re: di toi tuyen */
        lv_image_set_src(dr_arr, im ? im : &arrow_straight);
        hide(dr_arr, false);
        lv_obj_set_style_image_recolor(dr_arr, hx(pre ? DRC(0x2F9BFF, 0x1677E8) : 0x0B0F17), 0);
        lv_obj_set_style_image_recolor_opa(dr_arr, pre || dr_day ? LV_OPA_COVER : LV_OPA_TRANSP, 0);
        hide(dr_d, pre);
        hide(dr_go, !pre);
        if (!pre) { fmt_m(b, sizeof b, nv.dist); lv_label_set_text(dr_d, b[0] ? b : "--"); }
        lv_label_set_text(dr_st, nv.street[0] ? nv.street : pre ? "Đi đến đường được chỉ dẫn" : "");
        int LY = 108, CH0 = 112, nl = nv.ln_n > 6 ? 6 : nv.ln_n;
        lv_obj_set_height(dr_st, 2 * ui_font_txt20.line_height);
        lv_obj_set_style_text_font(dr_st, &ui_font_txt20, 0);
        if (navmap_card_style == 2) {                    /* 23/12 anh Kevin: hang lan len tren (nhu Waze), duoi: mui ten + so met + ten duong 1 dong */
            int T = nl ? 66 : 4;                         /* hang 2: mui ten + so met; hang 3: ten duong 1 dong ca the */
            lv_image_set_scale(dr_arr, 224);             /* 64 -> 56 px */
            lv_obj_set_pos(dr_arr, 10, T + 4);
            bool na = nl && !pre;                        /* co hang lan: lan da co mui ten re -> bo mui ten to */
            hide(dr_arr, na);
            const char *tx = lv_label_get_text(dr_st);
            if (na) {                                    /* 1 hang: "140 m" ben trai, ten duong ben phai */
                lv_obj_set_pos(dr_d, 14, T + 2);
                lv_obj_update_layout(dr_d);
                int sx = 14 + lv_obj_get_width(dr_d) + 12, sw = DR_W - 4 - sx - 10;
                const lv_font_t *ff = lv_text_get_width(tx, strlen(tx), &ui_font_txt20, 0) <= sw ? &ui_font_txt20
                                    : lv_text_get_width(tx, strlen(tx), &ui_font_txt16, 0) <= sw ? &ui_font_txt16 : &ui_font_txt14;
                lv_obj_set_style_text_font(dr_st, ff, 0);
                lv_obj_set_size(dr_st, sw, ff->line_height);
                lv_obj_set_pos(dr_st, sx, T + 2 + (int)ui_font_dist30.line_height - (int)ui_font_dist30.base_line - (int)ff->line_height + (int)ff->base_line);
                LY = 8; CH0 = T + (int)ui_font_dist30.line_height + 16;
            } else {
                lv_obj_set_pos(dr_d, 78, T + 14);
                lv_obj_set_pos(dr_go, 78, T + 16);
                int sw = DR_W - 4 - 24;
                const lv_font_t *ff = lv_text_get_width(tx, strlen(tx), &ui_font_txt20, 0) <= sw ? &ui_font_txt20 : &ui_font_txt16;
                lv_obj_set_style_text_font(dr_st, ff, 0);
                lv_obj_set_size(dr_st, sw, ff->line_height);
                lv_obj_set_pos(dr_st, 12, T + 64);
                LY = 8; CH0 = T + 64 + (int)ui_font_txt20.line_height + 10;
            }
        } else if (navmap_card_style == 1) {                    /* hang tren: mui ten + ten duong; hang duoi: so met to */
            lv_image_set_scale(dr_arr, 256);
            lv_obj_set_pos(dr_arr, 10, 10);
            lv_obj_set_pos(dr_st, 84, 12);
            lv_obj_set_width(dr_st, DR_W - 4 - 84 - 10);
            lv_obj_set_pos(dr_d, 14, 80);
            lv_obj_set_pos(dr_go, 14, 82);
            LY = 128; CH0 = 128;
        } else {
            lv_image_set_scale(dr_arr, 336);
            lv_obj_set_pos(dr_arr, 8, 12);
            lv_obj_set_pos(dr_st, 102, pre ? 52 : 50);
            lv_obj_set_width(dr_st, DR_W - 4 - 102 - 10);
            lv_obj_set_pos(dr_d, 102, 12);
            lv_obj_set_pos(dr_go, 102, 14);
        }
        int n = nv.ln_n > 6 ? 6 : nv.ln_n;
        int gap = 6, iw = DR_W - 4 - 20, cw = n ? (iw - gap * (n - 1)) / n : 0;
        if (cw > 56) cw = 56;
        int tot = n * cw + (n ? (n - 1) * gap : 0), x0 = (DR_W - 4 - tot) / 2;
        for (int i = 0; i < 6; i++) {
            hide(dr_ln[i], i >= n);
            if (i >= n) continue;
            bool rec = nv.ln_sel[i] != 0;
            lv_obj_set_pos(dr_ln[i], x0 + i * (cw + gap), LY);
            lv_obj_set_width(dr_ln[i], cw);
            lv_obj_set_style_bg_color(dr_ln[i], hx(rec ? DRC(0x14532D, 0xDCFCE7) : DRC(0x1C1D24, 0xEEF1F5)), 0);
            lv_obj_set_style_border_color(dr_ln[i], hx(rec ? DRC(0x22C55E, 0x16A34A) : DRC(0x2A2D38, 0xD5DAE1)), 0);
            /* 23/12 anh Kevin: moi o CHI 1 mui ten (khoi chong 2 vach kho nhin): lan nen di -> huong duoc chon; lan khac -> di thang neu co */
            uint8_t sel = nv.ln_sel[i] & nv.ln_dir[i], one = sel ? sel : (nv.ln_dir[i] & 1u) ? 1u : nv.ln_dir[i];
            one &= (uint8_t)-one;                        /* giu 1 bit */
            for (int k = 0; k < 8; k++) {
                bool on = one & (1u << k), pick = sel & (1u << k);
                hide(dr_lni[i][k], !on);
                if (!on) continue;
                lv_obj_set_x(dr_lni[i][k], (cw - 4 - 40) / 2);
                lv_obj_set_style_image_recolor(dr_lni[i][k], hx(pick ? DRC(0xFFFFFF, 0x0B0F17) : DRC(0x6B7280, 0xA3AAB5)), 0);
                if (pick) lv_obj_move_foreground(dr_lni[i][k]);
            }
        }
        int ch = navmap_card_style == 2 ? CH0 : n ? LY + 64 : CH0;
        lv_obj_set_height(dr_card, ch);
        y += ch + 10;
        lv_label_set_text(dr_bv[0], nv.eta[0] ? nv.eta : "--");
        if (nv.rem_min > 0) {
            if (nv.rem_min >= 60) snprintf(b, sizeof b, "%dh%02d", nv.rem_min / 60, nv.rem_min % 60);
            else snprintf(b, sizeof b, "%d phút", nv.rem_min);
        } else snprintf(b, sizeof b, "--");
        lv_label_set_text(dr_bv[1], b);
        if (nv.rem_m > 0) fmt_m(b, sizeof b, nv.rem_m); else snprintf(b, sizeof b, "--");
        lv_label_set_text(dr_bv[2], b);
    } else y = 40;
    /* toc do + bien: cao vua cho trong giua the re va day */
    int bot = nav ? UI_W - 8 - DR_BAR_H - 8 : UI_W - 10;
    int sph = bot - y - (dr_row_h() ? dr_row_h() + 8 : 0);
    int rh0 = dr_row_h();
    if (nav && sph > 200) sph = 200;
    const bool sgo = true;                                /* luon co o bien (khong co bien: "--") */
    if (!nav) {                                           /* 23/12 (anh Kevin): khong dan duong -> chia doi: tren toc do, duoi bien + canh bao */
        y = DR_CARD_Y;
        sph = sgo || rh0 ? (UI_W - 10 - DR_CARD_Y - 8) / 2 : UI_W - 10 - DR_CARD_Y;
    }
    if (sph < 96) sph = 96;
    /* 23/12 (anh Kevin): bien CAO BANG CHU SO, dinh/chan thang hang so, nam canh so trong o toc do (o rong het) */
    int spw = DR_W;
    uint32_t c = over ? DRC(0xFF4D4F, 0xE5262B) : has_al ? DRC(0xFFC21A, 0xD99A00) : DRC(0x22C55E, 0x16A34A);
    /* 23/12 anh Kevin: qua toc chi VACH TRAI o toc do chop (+ tit tit), so giu do dung yen cho do roi mat */
    lv_obj_set_pos(dr_sp, DR_X, y);
    lv_obj_set_size(dr_sp, spw, sph);
    lv_obj_set_style_border_color(dr_sp, hx(over && !blink_on ? DRC(0x5A1416, 0xF6C5C6) : c), 0);
    lv_obj_set_style_text_color(dr_spv, hx(c), 0);
    lv_obj_set_style_text_color(dr_spu, hx(over ? 0xFF4D4F : c), 0);
    snprintf(b, sizeof b, "%02d", spd < 0 ? 0 : spd);       /* 23/12 anh Kevin: luon 2 chu so ("00") */
    static const lv_font_t *const FS[] = {&ui_font_d190, &ui_font_d150, &ui_font_d120, &ui_font_d104, &ui_font_d96, &ui_font_r76};
    const lv_font_t *sf = &ui_font_r76;
    int inner = spw - 6, sgap = 14, dig = 0, nw = 0, sgd = 0;
    for (size_t i = 0; i < sizeof FS / sizeof FS[0]; i++) {
        const lv_font_t *f = FS[i];
        lv_font_glyph_dsc_t g;
        if (!lv_font_get_glyph_dsc(f, &g, '0', 0)) continue;
        int w = lv_text_get_width(b, strlen(b), f, 0);
        int h = g.box_h;
        int need = w + (sgo && nav ? sgap + h : 0) + 24;
        if ((int)f->line_height + 20 <= sph && need <= inner) { sf = f; dig = h; nw = w; break; }
        sf = f; dig = h; nw = w;
    }
    lv_obj_set_style_text_font(dr_spv, sf, 0);
    lv_label_set_text(dr_spv, b);
    if (sgo) { sgd = dig; if (sgd < 56) sgd = 56; }
    int half_y = y + sph + 8, avail = UI_W - 10 - half_y - (rh0 ? rh0 + 8 : 0);
    if (!nav && sgo) { sgd = avail - 12; if (sgd > 150) sgd = 150; if (sgd < 64) sgd = 64; }
    int grp = nw + (sgo && nav ? sgap + sgd : 0), gx = (inner - grp) / 2;
    if (gx < 6) gx = 6;
    int lh = (int)sf->line_height, top = (sph - 18 - lh) / 2;
    lv_font_glyph_dsc_t g0;
    lv_font_get_glyph_dsc(sf, &g0, '0', 0);
    int dtop = top + lh - (int)sf->base_line - g0.ofs_y - g0.box_h;   /* dinh chu so trong o */
    lv_obj_set_pos(dr_spv, gx, top);
    lv_obj_update_layout(dr_spu);
    lv_obj_set_pos(dr_spu, gx + (nw - lv_obj_get_width(dr_spu)) / 2, top + lh - (int)sf->base_line + 6);
    hide(dr_sg, !sgo);
    if (sgo) {
        lv_obj_set_size(dr_sg, sgd, sgd);
        if (nav) lv_obj_set_pos(dr_sg, DR_X + gx + nw + sgap, y + dtop + (dig - sgd) / 2);
        else lv_obj_set_pos(dr_sg, DR_X + (DR_W - sgd) / 2, half_y + (avail - sgd) / 2);
        lv_obj_move_foreground(dr_sg);
        lv_obj_set_style_border_width(dr_sg, sgd >= 140 ? 14 : sgd >= 100 ? 10 : sgd >= 80 ? 8 : 6, 0);
        /* 23/12 anh Kevin: Waze khong co bien -> van giu vong tron vien do, ben trong "--" */
        lv_obj_set_style_bg_color(dr_sg, hx(0xFFFFFF), 0);   /* anh Kevin: vong "--" cung vien do nhu bien */
        lv_obj_set_style_border_color(dr_sg, hx(0xE01E26), 0);
        lv_obj_set_style_text_color(dr_sgv, hx(0x000000), 0);
        if (lim > 0) snprintf(b, sizeof b, "%d", lim); else snprintf(b, sizeof b, "--");
        const lv_font_t *lf = sgd >= 140 ? (lim >= 100 ? &ui_font_r50 : &ui_font_r76) : sgd >= 120 ? (lim >= 100 ? &ui_font_r44 : &ui_font_r50) : sgd >= 96 ? (lim >= 100 ? &ui_font_r36 : &ui_font_r44)
                              : lim >= 100 ? &ui_font_txt20 : &ui_font_r36;
        lv_obj_set_style_text_font(dr_sgv, lf, 0);
        lv_label_set_text(dr_sgv, b);
        lv_obj_center(dr_sgv);
    }
    bool mn = nav && nv.min_kmh > 0 && lim > 0;
    hide(dr_mn, !mn);
    if (mn) {
        snprintf(b, sizeof b, "%d", nv.min_kmh);
        lv_label_set_text(dr_mnv, b);
        lv_obj_center(dr_mnv);
        lv_obj_set_pos(dr_mn, DR_X + gx + nw + sgap + sgd - 30, y + dtop + dig - 26);
        lv_obj_move_foreground(dr_mn);
    }
    y += sph + 8;
    if (!nav) y = UI_W - 10 - rh0;
    /* canh bao / den giao thong / xe truoc: 1 canh bao -> dai ngang co ten; co den / xe truoc / 2 canh bao -> hang o */
    enum { T_AL0, T_AL1, T_TL, T_GAP };
    int it[4], ni = 0;
    char tc = 0; int ts = -1, tarr = 0;
    bool tl = obstacle_ui_tl_get(&tc, &ts, &tarr);
    int gd = 0, gmin = -1, glv = 0;
    bool gap = obstacle_ui_gap_get(&gd, &gmin, &glv);
    ui_alert_t al2;
    bool has_al2 = has_al && ui_get_alert_n(1, &al2) && al2.code > 0;
    if (gap && glv >= XA_LV_NEAR) it[ni++] = T_GAP;
    if (tl) it[ni++] = T_TL;
    if (has_al) it[ni++] = T_AL0;
    if (has_al2 && ni < 3 && (tl || gap)) it[ni++] = T_AL1;
    if (gap && glv < XA_LV_NEAR && ni < 3) it[ni++] = T_GAP;
    if (ni > 3) ni = 3;
    bool tiles = ni >= 2 || (ni == 1 && it[0] != T_AL0);
    for (int i = 0; i < 3; i++) hide(dr_tl[i], !tiles || i >= ni);
    if (tiles) {
        int gp = 8, tw = (DR_W - gp * (ni - 1)) / ni;
        for (int i = 0; i < ni; i++) {
            lv_obj_t *t = dr_tl[i];
            lv_obj_set_pos(t, DR_X + i * (tw + gp), y);
            lv_obj_set_width(t, tw);
            int k = it[i];
            hide(dr_ti[i], k != T_AL0 && k != T_AL1);
            hide(dr_tcar[i], k != T_GAP);
            hide(dr_tbox[i], k != T_TL);
            uint32_t bc = DRC(0x2A2D38, 0xD5DAE1);
            if (k == T_AL0 || k == T_AL1) {
                const ui_alert_t *a = k == T_AL0 ? &al : &al2;
                bc = alert_col(a->code);
                lv_image_set_src(dr_ti[i], sign_for_alert(a->code));
                lv_obj_set_pos(dr_ti[i], (tw - 4 - 40) / 2, 6);
                fmt_m(b, sizeof b, a->dist);
                lv_label_set_text(dr_tv[i], b[0] ? b : "--");
                if (a->dist >= 0 && a->dist < 150 && bc != 0xFFC21A && !blink_on) bc = 0x3A2A1E;
            } else if (k == T_TL) {
                static const uint32_t on[3] = {0xFF3B3B, 0xFFC21A, 0x22C55E};
                int li = tc == 'R' ? 0 : tc == 'Y' ? 1 : tc == 'G' ? 2 : -1;
                for (int q = 0; q < 3; q++) lv_obj_set_style_bg_color(dr_tlamp[i][q], hx(q == li ? on[q] : 0x2A2D36), 0);
                lv_obj_set_pos(dr_tbox[i], (tw - 4 - 20) / 2, 5);
                bc = li >= 0 ? on[li] : DRC(0x2A2D38, 0xD5DAE1);
                if (ts >= 0) snprintf(b, sizeof b, "%d s", ts);
                else snprintf(b, sizeof b, "%s", tc == 'R' ? "Đỏ" : tc == 'Y' ? "Vàng" : tarr ? "Mũi tên" : "Xanh");
                lv_label_set_text(dr_tv[i], b);
                if (tc == 'G' && ts >= 0 && ts <= 3 && !blink_on) lv_label_set_text(dr_tv[i], "");
            } else {
                bc = glv >= XA_LV_CLOSE ? 0xFF4D4F : glv == XA_LV_NEAR ? 0xFFC21A : 0x22C55E;
                lv_obj_set_style_image_recolor(dr_tcar[i], hx(bc), 0);
                lv_obj_set_pos(dr_tcar[i], (tw - 4 - 40) / 2, 6);
                snprintf(b, sizeof b, "%d m", gd);
                lv_label_set_text(dr_tv[i], b);
                if (glv >= XA_LV_CLOSE && !blink_on) bc = 0x5A1416;
            }
            lv_obj_set_style_border_color(t, hx(bc), 0);
            lv_obj_set_style_text_color(dr_tv[i], hx(k == T_GAP && glv >= XA_LV_NEAR ? bc : DRC(0xFFFFFF, 0x0B0F17)), 0);
            lv_obj_update_layout(dr_tv[i]);
            lv_obj_set_pos(dr_tv[i], (tw - 4 - lv_obj_get_width(dr_tv[i])) / 2, DR_TILE_H - 4 - 30);
        }
    }
    sa = !tiles && (has_al || over);
    hide(dr_al, !sa);
    if (sa) {
        uint32_t ac;
        if (over && (!has_al || alert_col(al.code) != 0xFF4D4F)) {
            ac = 0xFF4D4F;
            lv_label_set_text(dr_aln, "VƯỢT TỐC ĐỘ");
            snprintf(b, sizeof b, "Giới hạn %d", lim);
            lv_label_set_text(dr_ald, b);
            lv_image_set_src(dr_ali, &sign_cam_speed);
        } else {
            ac = alert_col(al.code);
            lv_label_set_text(dr_aln, ui_alert_label(&al));
            fmt_m(b, sizeof b, al.dist);
            lv_label_set_text(dr_ald, b[0] ? b : "--");
            lv_image_set_src(dr_ali, sign_for_alert(al.code));
        }
        bool bl = ac != 0xFFC21A && !(over && !strcmp(lv_label_get_text(dr_aln), "VƯỢT TỐC ĐỘ")) && al.dist >= 0 && al.dist < 150;
        lv_obj_set_style_bg_color(dr_alb, hx(bl && !blink_on ? 0x3A2A1E : ac), 0);
        lv_obj_set_style_text_color(dr_aln, hx(dr_day && ac == 0xFFC21A ? 0xA06F00 : ac), 0);
        lv_obj_set_y(dr_al, y);
    }
}

static bool port_pref, sb_on;

static void tick_cb(lv_timer_t *t)
{
    (void)t;
    static unsigned k;
    k++;
    blink_on = (lv_tick_get() / 400) & 1;
    /* dang dan duong (tuyen / D1) > lan tu cam (L2) > ban do khong dan (co bit1) */
    bool pos_ok = have_pos && lv_tick_elaps(pos_tick) < MAP_HOLD_MS;
    bool nav_ok = pos_ok && (((pflags & 1) && rt_n > 1) || d_on);   /* app bao het dan (bit0 = 0): bo tuyen cu */
    if (!nav_ok && ui_ext_nav()) pos_ok = false;          /* Waze/GOFA noi thang HUD dang dan, app khong dan: nhuong man dan duong cu (du lan, bien, canh bao) */
    bool lane_ok = !nav_ok && !ui_ext_nav() && lane_tick && lv_tick_elaps(lane_tick) < LANE_HOLD_MS;
    bool map_ok = nav_ok || (!lane_ok && pos_ok && (pflags & 2));
    int m = map_ok ? 1 : lane_ok ? 2 : 0;
    if (pos_ok && (bool)(pflags & 4) != port_pref) {      /* 23/12: nho HUD gan doc (man cho doc ca khi app chua noi) */
        port_pref = pflags & 4;
        PORT_SAVE(port_pref);
    }
    if (!m && port_pref && ui_on_drive()) m = 3;          /* 23/12: HUD doc - man chay/dan duong Waze/GOFA noi thang ve DOC */
    bool sb_port = !m && port_pref && ui_on_standby();    /* man cho doc */
    bool want_port = m == 3 ? true : m ? (pflags & 4) != 0 || port_pref : sb_port;   /* bit2: app chon HUD doc */
    if (!m && port_pref && ui_settings_shown()) want_port = true;   /* 23/12: man Cai dat cung doc (bo han HUD ngang) */
    if (sb_port != sb_on) {
        if (!sb_port) ui_standby_portrait(false);         /* tat truoc khi xoay ngang */
    }
    if (m != mode || want_port != port) {
        mode = m;
        set_port(want_port);
        hide(pg, m == 0);
        if (m) { layout(m); ui_below_settings(pg); }
        NM_LOG("trang %d", m);
    }
    if (sb_port != sb_on) {
        sb_on = sb_port;
        if (sb_port) ui_standby_portrait(true);
    }
    if (ban && !lv_obj_has_flag(ban, LV_OBJ_FLAG_HIDDEN) && lv_tick_elaps(ban_tick) > ban_ms) hide(ban, true);
    ui_set_nav_app(bin_tick && lv_tick_elaps(bin_tick) < 8000);   /* o "NAV" tren HUD: app Nav dang gui */
    if (!m) return;
    if (m == 3) { if (k % 3 == 0) dr_render(); return; }
#ifndef ESP_PLATFORM
    if (getenv("NMNORING")) hide(ring, true);
#endif
    float dt = TICK_MS / 1000.f;
    if (m == 1) {
        float a = 0.25f;
        cx_ += (tx - cx_) * a;
        cy_ += (ty - cy_) * a;
        float dh = fmodf(th_deg - ch_deg + 540.f, 360.f) - 180.f;
        ch_deg = fmodf(ch_deg + dh * 0.2f + 360.f, 360.f);
        float zt = d_on && d_dist >= 0 && d_dist < 250 ? 0.85f : spd_kmh > 70 ? 0.38f : 0.55f;
        zoom += (zt - zoom) * 0.06f;
        lv_obj_invalidate(map);
        if (k % 3 == 0) overlay_map();
    } else {
        ln_x += (ln_lane - ln_x) * 0.12f;
        ln_odo += ln_kmh / 3.6f * dt;
        lv_obj_invalidate(lane);
        int cw = lv_obj_get_width(chip), mx = SW - cw - 4;
        if (chip_x > mx) chip_x = mx;                   /* doc: khong tran mep phai */
        if (lv_obj_get_x(chip) != chip_x || lv_obj_get_y(chip) != chip_y) lv_obj_set_pos(chip, chip_x, chip_y);
        if (k % 3 == 0) overlay_lane();
    }
}

void navmap_init(void)
{
    port_pref = PORT_LOAD();
    {                                       /* 23/12: main.c da xoay doc tu luc khoi dong -> dong bo trang thai (truoc: port=false ma panel dang doc) */
        lv_display_t *d = lv_display_get_default();
        port = lv_display_get_horizontal_resolution(d) < lv_display_get_vertical_resolution(d);
        SW = port ? UI_H : UI_W;
        SH = port ? UI_W : UI_H;
    }
    rt = NM_ALLOC(sizeof(p16_t) * MAX_RT);
    rs = NM_ALLOC(sizeof(p16_t) * MAX_RT);
    wp = NM_ALLOC(sizeof(p16_t) * MAX_WP);
    way_off = NM_ALLOC(sizeof(uint16_t) * MAX_WAY);
    way_n = NM_ALLOC(MAX_WAY);
    way_cls = NM_ALLOC(MAX_WAY);
    wp2 = NM_ALLOC(sizeof(p16_t) * MAX_WP);
    way_off2 = NM_ALLOC(sizeof(uint16_t) * MAX_WAY);
    way_n2 = NM_ALLOC(MAX_WAY);
    way_cls2 = NM_ALLOC(MAX_WAY);
    lv_obj_t *root = ui_screen();
    if (!root) root = lv_screen_active();
    pg = box(root, 0, 0, UI_W, UI_H, 0, 0x000000, LV_OPA_COVER);
    map = box(pg, 0, 0, UI_W, UI_H, 0, 0x0B0D14, LV_OPA_TRANSP);
    lv_obj_add_event_cb(map, map_draw, LV_EVENT_DRAW_MAIN, NULL);
    lane = box(pg, 0, 0, UI_W, UI_H, 0, 0x06070A, LV_OPA_TRANSP);
    lv_obj_add_event_cb(lane, lane_draw, LV_EVENT_DRAW_MAIN, NULL);

    /* the re */
    /* 23/12: the re gon - trai mui ten cao bang 2 dong chu, phai: met (dong 1) + ten duong (dong 2);
     * nen sang hon ban do + vien xanh de khong chim vao nen toi */
    turn_card = box(pg, 8, 8, 196, 74, 14, 0x1C2230, LV_OPA_COVER);
    lv_obj_set_style_border_width(turn_card, 2, 0);
    lv_obj_set_style_border_color(turn_card, hx(0x2F9BFF), 0);
    lv_obj_set_style_shadow_width(turn_card, 12, 0);
    lv_obj_set_style_shadow_color(turn_card, hx(0x000000), 0);
    turn_img = lv_image_create(turn_card);
    lv_obj_set_pos(turn_img, 2, 3);                     /* mui ten 64 px = cao 2 dong chu */
    turn_d = lbl(turn_card, &ui_font_dist30, 0xFFFFFF);
    lv_obj_set_pos(turn_d, 72, 3);
    turn_st = lbl(turn_card, &ui_font_txt16, 0xFFFFFF);
    lv_obj_set_pos(turn_st, 72, 42);
    lv_obj_set_width(turn_st, 196 - 4 - 72 - 6);
    lv_label_set_long_mode(turn_st, LV_LABEL_LONG_DOT);

    /* 23/12 PA B: khoi chu nhat lien ben phai - tren: KM/H + so toc do to (khong vong) + bien nho goc phai,
     * vien trai doi mau (xanh / vang canh bao / do chop qua toc); duoi: dai mau ten canh bao + bieu tuong + met */
    ring = box(pg, UI_W - 8 - BLK_W, 8, BLK_W, BLK_TOP, 4, 0x0A0B0F, LV_OPA_COVER);
    lv_obj_set_style_clip_corner(ring, true, 0);
    lv_obj_set_style_border_side(ring, LV_BORDER_SIDE_LEFT, 0);
    lv_obj_set_style_border_width(ring, 6, 0);
    lv_obj_set_style_border_color(ring, hx(0x22C55E), 0);
    lv_obj_set_style_shadow_width(ring, 18, 0);
    lv_obj_set_style_shadow_color(ring, hx(0x000000), 0);
    lv_obj_set_style_shadow_opa(ring, 150, 0);
    /* 23/12 (anh Kevin: so dinh bien, KM/H de so): so chiem ben trai rong 100 px, bien 48 goc phai tren, KM/H duoi bien */
    ring_v = lbl(ring, &ui_font_r76, 0x22C55E);
    lv_obj_set_pos(ring_v, 4, (BLK_TOP - ui_font_r76.line_height) / 2);
    ring_u = lbl(ring, &ui_font_cap12, 0x22C55E);
    lv_label_set_text(ring_u, "KM/H");
    lv_obj_set_width(ring_u, 48);
    lv_obj_set_style_text_align(ring_u, LV_TEXT_ALIGN_CENTER, 0);
    lv_obj_set_pos(ring_u, BLK_W - 6 - 2 - 48, 6 + 48 + 8);
    mini = box(ring, BLK_W - 6 - 2 - 48, 6, 48, 48, LV_RADIUS_CIRCLE, 0xFFFFFF, LV_OPA_COVER);
    lv_obj_set_style_border_width(mini, 5, 0);
    lv_obj_set_style_border_color(mini, hx(0xE01E26), 0);
    mini_v = lbl(mini, &ui_font_txt20, 0x000000);
    lv_obj_center(mini_v);
    hwr = box(ring, 0, BLK_TOP, BLK_W - 6, BLK_HW, 0, 0x0A0B0F, LV_OPA_TRANSP);
    lv_obj_set_style_border_side(hwr, LV_BORDER_SIDE_TOP, 0);
    lv_obj_set_style_border_width(hwr, 1, 0);
    lv_obj_set_style_border_color(hwr, hx(0x1E2430), 0);
    {
        lv_obj_t *c = box(hwr, 6, 7, 104, 28, 6, 0x0B8F4D, LV_OPA_COVER);
        hw_t = lbl(c, &ui_font_txt16, 0xFFFFFF);
        lv_label_set_text(hw_t, "CAO TỐC");
        lv_obj_center(hw_t);
    }
    hw_mn = box(hwr, BLK_W - 6 - 6 - 36, 3, 36, 36, LV_RADIUS_CIRCLE, 0x1565D8, LV_OPA_COVER);
    lv_obj_set_style_border_width(hw_mn, 2, 0);
    lv_obj_set_style_border_color(hw_mn, hx(0xFFFFFF), 0);
    hw_mnv = lbl(hw_mn, &ui_font_txt16, 0xFFFFFF);
    lv_obj_center(hw_mnv);
    hide(hwr, true);
    wc = box(ring, 0, BLK_TOP, BLK_W - 6, BLK_AL, 0, 0x0A0B0F, LV_OPA_TRANSP);
    lv_obj_t *hd = box(wc, 0, 0, BLK_W - 6, 26, 0, 0xFF8A3D, LV_OPA_COVER);
    wc_m = lbl(hd, &ui_font_txt16, 0x140A00);
    lv_obj_set_pos(wc_m, 6, (26 - ui_font_txt16.line_height) / 2);
    lv_obj_set_width(wc_m, BLK_W - 6 - 10);
    lv_label_set_long_mode(wc_m, LV_LABEL_LONG_CLIP);
    wc_hd = hd;
    wc_ico = lv_image_create(wc);
    lv_image_set_pivot(wc_ico, 0, 0);
    lv_image_set_scale(wc_ico, 234);                    /* 48 -> 44 px */
    lv_obj_set_pos(wc_ico, 6, 26 + 4);
    wc_t = lbl(wc, &ui_font_dist30, 0xFFFFFF);
    lv_obj_set_pos(wc_t, 56, 26 + 4 + (44 - ui_font_dist30.line_height) / 2);
    wc2 = box(wc, 0, BLK_AL, BLK_W - 6, BLK_AL2, 0, 0x0A0B0F, LV_OPA_TRANSP);
    lv_obj_set_style_border_side(wc2, LV_BORDER_SIDE_TOP, 0);
    lv_obj_set_style_border_width(wc2, 1, 0);
    lv_obj_set_style_border_color(wc2, hx(0x2A3040), 0);
    wc2_ico = lv_image_create(wc2);
    lv_image_set_pivot(wc2_ico, 0, 0);
    lv_image_set_scale(wc2_ico, 128);                   /* 48 -> 24 px */
    lv_obj_set_pos(wc2_ico, 6, 4);
    wc2_m = lbl(wc2, &ui_font_txt14, 0xFFC21A);
    lv_obj_set_pos(wc2_m, 34, (BLK_AL2 - ui_font_txt14.line_height) / 2);
    lv_obj_set_width(wc2_m, BLK_W - 6 - 34 - 48);
    lv_label_set_long_mode(wc2_m, LV_LABEL_LONG_DOT);
    wc2_t = lbl(wc2, &ui_font_txt14, 0xFFFFFF);
    lv_obj_set_width(wc2_t, 46);
    lv_obj_set_style_text_align(wc2_t, LV_TEXT_ALIGN_RIGHT, 0);
    lv_obj_set_pos(wc2_t, BLK_W - 6 - 4 - 46, (BLK_AL2 - ui_font_txt14.line_height) / 2);
    hide(wc2, true);

    /* cot bien (man lan) */
    col_lim = box(pg, 8, UI_H - 44 - 3 * 59, 54, 54, LV_RADIUS_CIRCLE, 0xFFFFFF, LV_OPA_COVER);
    lv_obj_set_style_border_width(col_lim, 5, 0);
    lv_obj_set_style_border_color(col_lim, hx(0xE01E26), 0);
    col_lim_v = lbl(col_lim, &ui_font_dist26, 0x000000);
    lv_obj_center(col_lim_v);
    col_min = box(pg, 8, UI_H - 44 - 2 * 59, 54, 54, LV_RADIUS_CIRCLE, 0x1D4ED8, LV_OPA_COVER);
    lv_obj_set_style_border_width(col_min, 3, 0);
    lv_obj_set_style_border_color(col_min, hx(0xFFFFFF), 0);
    col_min_v = lbl(col_min, &ui_font_dist26, 0xFFFFFF);
    lv_obj_center(col_min_v);
    col_noov = lv_image_create(pg);
    lv_image_set_src(col_noov, &sign_no_passing);
    lv_image_set_scale(col_noov, 288);                  /* 48 -> 54 px */
    lv_obj_set_pos(col_noov, 11, UI_H - 44 - 59 + 3);
    chip = lbl(pg, &ui_font_txt14, 0x5CF08F);
    lv_obj_set_style_bg_color(chip, hx(0x0A0B0F), 0);
    lv_obj_set_style_bg_opa(chip, LV_OPA_COVER, 0);
    lv_obj_set_style_border_width(chip, 2, 0);
    lv_obj_set_style_border_color(chip, hx(0x22C55E), 0);
    lv_obj_set_style_radius(chip, 9, 0);
    lv_obj_set_style_pad_hor(chip, 8, 0);
    lv_obj_set_style_pad_ver(chip, 3, 0);

    /* duoi */
    pill_st = lbl(pg, &ui_font_txt16, 0xFFFFFF);
    pill_eta = lbl(pg, &ui_font_txt16, 0xFFFFFF);
    lv_obj_t *pl[2] = {pill_st, pill_eta};
    for (int i = 0; i < 2; i++) {
        lv_obj_set_style_bg_color(pl[i], hx(0x12151F), 0);
        lv_obj_set_style_bg_opa(pl[i], 235, 0);
        lv_obj_set_style_border_width(pl[i], 1, 0);
        lv_obj_set_style_border_color(pl[i], hx(0x2A2D38), 0);
        lv_obj_set_style_radius(pl[i], 16, 0);
        lv_obj_set_style_pad_hor(pl[i], 12, 0);
        lv_obj_set_style_pad_ver(pl[i], 5, 0);
    }
    lv_obj_align(pill_st, LV_ALIGN_BOTTOM_LEFT, 8, -6);
    lv_label_set_long_mode(pill_st, LV_LABEL_LONG_DOT);
    lv_label_set_long_mode(pill_eta, LV_LABEL_LONG_DOT);
    lv_obj_align(pill_eta, LV_ALIGN_BOTTOM_RIGHT, -8, -6);

    /* thong bao giua man (da den / diem dung / tim lai duong) */
    ban = box(pg, 12, 196, 330, 64, 18, 0x12151F, 245);   /* duoi the re, trai vong toc do */
    lv_obj_set_style_border_width(ban, 2, 0);
    lv_obj_set_style_border_color(ban, hx(0x22C55E), 0);
    ban_t = lbl(ban, &ui_font_txt20, 0xFFFFFF);
    lv_obj_set_width(ban_t, 310);
    lv_label_set_long_mode(ban_t, LV_LABEL_LONG_DOT);
    lv_obj_set_style_text_align(ban_t, LV_TEXT_ALIGN_CENTER, 0);
    lv_obj_center(ban_t);
    hide(ban, true);
    dr_build(pg);

    hide(pg, true);
    tmr = lv_timer_create(tick_cb, TICK_MS, NULL);
}

bool navmap_active(void) { return mode != 0; }

/* ---------------- nhan du lieu ---------------- */
static int16_t rd16(const uint8_t *p) { return (int16_t)(p[0] | p[1] << 8); }
static int32_t rd32(const uint8_t *p) { return (int32_t)((uint32_t)p[0] | (uint32_t)p[1] << 8 | (uint32_t)p[2] << 16 | (uint32_t)p[3] << 24); }

void navmap_on_bin(const uint8_t *b, size_t n)
{
    if (!n || !rt) return;
    board_ui_lock();
    bin_tick = lv_tick_get() | 1;
    switch (b[0]) {
    case 'O':                                   /* goc moi: xoa het */
        if (n >= 9) {
            int32_t la = rd32(b + 1), lo = rd32(b + 5);
            bool same = la == org_la && lo == org_lo && (way_cnt || rt_n);
            org_la = la; org_lo = lo;
            if (same) { stg = false; lab_n = 0; NM_LOG("goc cu: giu ban do"); break; }   /* app noi lai: giu, cho bo moi nhan ngam */
        }
        stg = false;
        rt_n = rt_total = wp_n = way_cnt = 0;
        rs_tot = rs_got = lab_n = 0;
        rt_idx = -1;
        have_pos = false;
        NM_LOG("goc moi");
        break;
    case 'C':                                   /* xoa: 1 duong pho, 2 tuyen */
        if (n >= 2 && (b[1] & 1)) { wp_n = way_cnt = 0; stg = false; }
        if (n >= 2 && (b[1] & 4)) {                     /* bat dau bo moi: chua co ban do thi ve dan luon */
            stg = way_cnt > 0;
            wp2_n = way2_cnt = 0;
            if (!stg) wp_n = way_cnt = 0;
        }
        if (n >= 2 && (b[1] & 8) && stg) {              /* xong bo moi: doi */
            p16_t *a = wp; wp = wp2; wp2 = a;
            uint16_t *o = way_off; way_off = way_off2; way_off2 = o;
            uint8_t *c = way_n; way_n = way_n2; way_n2 = c;
            c = way_cls; way_cls = way_cls2; way_cls2 = c;
            wp_n = wp2_n; way_cnt = way2_cnt;
            wp2_n = way2_cnt = 0;
            stg = false;
            NM_LOG("doi bo duong %d", way_cnt);
        }
        if (n >= 2 && (b[1] & 2)) { rt_n = rt_total = 0; rt_idx = -1; rs_tot = rs_got = 0; }
        break;
    case 'W': {                                 /* W seq [cls n (x y)*n]* */
        size_t i = 2;
        while (i + 2 <= n) {
            int cls = b[i], cnt = b[i + 1];
            i += 2;
            if (i + (size_t)cnt * 4 > n) break;
            if (stg) {
                if (way2_cnt < MAX_WAY && wp2_n + cnt <= MAX_WP && cnt >= 2) {
                    way_off2[way2_cnt] = (uint16_t)wp2_n;
                    way_n2[way2_cnt] = (uint8_t)cnt;
                    way_cls2[way2_cnt] = (uint8_t)cls;
                    for (int k = 0; k < cnt; k++) { wp2[wp2_n + k].x = rd16(b + i + 4 * k); wp2[wp2_n + k].y = rd16(b + i + 4 * k + 2); }
                    wp2_n += cnt;
                    way2_cnt++;
                }
            } else if (way_cnt < MAX_WAY && wp_n + cnt <= MAX_WP && cnt >= 2) {
                way_off[way_cnt] = (uint16_t)wp_n;
                way_n[way_cnt] = (uint8_t)cnt;
                way_cls[way_cnt] = (uint8_t)cls;
                for (int k = 0; k < cnt; k++) { wp[wp_n + k].x = rd16(b + i + 4 * k); wp[wp_n + k].y = rd16(b + i + 4 * k + 2); }
                wp_n += cnt;
                way_cnt++;
            }
            i += (size_t)cnt * 4;
        }
        break;
    }
    case 'S': {                                 /* 23/12: S n [x16 y16 len ten]*  ten pho chinh quanh xe (thay toan bo) */
        if (n < 2) break;
        int cnt = b[1], k = 0;
        size_t i = 2;
        for (int j = 0; j < cnt && k < MAX_LAB && i + 5 <= n; j++) {
            int l = b[i + 4];
            if (i + 5 + l > n) break;
            lab[k].x = rd16(b + i); lab[k].y = rd16(b + i + 2);
            int c = l < 31 ? l : 31;
            memcpy(lab[k].t, b + i + 5, c);
            lab[k].t[c] = 0;
            k++;
            i += 5 + l;
        }
        lab_n = k;
        break;
    }
    case 'R': {                                 /* R idx16 total16 (x y)* */
        if (n < 5) break;
        int idx = (uint16_t)rd16(b + 1), tot = (uint16_t)rd16(b + 3);
        if (tot > MAX_RT) tot = MAX_RT;
        int cnt = (int)(n - 5) / 4;
        /* 23/12: nhan vao bo dem rieng, chi thay tuyen dang ve khi du diem LIEN TUC tu 0 (goi thieu / lan goi cua
         * tuyen cu khong lam vach xanh sai). Goi idx 0 = bat dau lai; app gui lai tuyen moi 20 s de tu lanh. */
        if (idx == 0 || tot != rs_tot) { rs_tot = tot; rs_got = 0; }
        if (idx != rs_got || tot < 2) break;            /* lech thu tu: bo, cho lan gui lai */
        for (int k = 0; k < cnt && idx + k < tot; k++) { rs[idx + k].x = rd16(b + 5 + 4 * k); rs[idx + k].y = rd16(b + 7 + 4 * k); }
        rs_got = idx + cnt < tot ? idx + cnt : tot;
        if (rs_got >= tot) {                            /* du: chep sang tuyen dang ve */
            bool same = rt_n == tot && !memcmp(rt, rs, sizeof(p16_t) * tot);
            if (!same) {
                memcpy(rt, rs, sizeof(p16_t) * tot);
                if (rt_n != tot) rt_idx = -1;
                rt_n = rt_total = tot;
                NM_LOG("tuyen %d diem", tot);
            }
            rs_tot = rs_got = 0;
        }
        break;
    }
    case 'P': {                                 /* P x_cm32 y_cm32 hdg16 spd16 idx16 lim8 flags8 */
        if (n < 17) break;
        tx = rd32(b + 1) / 100.f;
        ty = rd32(b + 5) / 100.f;
        th_deg = (uint16_t)rd16(b + 9) / 100.f;
        spd_kmh = ((uint16_t)rd16(b + 11) + 5) / 10;
        int ix = (uint16_t)rd16(b + 13);
        rt_idx = ix == 0xFFFF ? -1 : ix;
        lim_kmh = b[15];
        pflags = b[16];
        min_kmh = n >= 19 ? b[17] : 0;                  /* 23/12: byte17 toc do toi thieu, byte18 bit0 cao toc */
        hw_on = n >= 19 && (b[18] & 1);
        hw_tag = n >= 19 ? (b[18] >> 1) & 3 : 0;
#ifndef ESP_PLATFORM
        if (getenv("NMHW")) { hw_on = true; min_kmh = 60; lim_kmh = 120; hw_tag = atoi(getenv("NMHW")) - 1; }
#endif
        {                                       /* 23/12 bit4-5: app chon che do HUD (1 tu dong 2 ngay 3 dem), chi ap khi app doi */
            static int th_last;
            int th = (pflags >> 4) & 3;
            if (th && th != th_last) ui_set_mode_save(th - 1);
            th_last = th;
        }
        if (!have_pos) { cx_ = tx; cy_ = ty; ch_deg = th_deg; have_pos = true; }
        pos_tick = lv_tick_get();
        break;
    }
    default: break;
    }
    board_ui_unlock();
}

static int split(char *s, char **f, int max)
{
    int k = 0;
    for (char *p = s; k < max && p; ) {
        f[k++] = p;
        p = strchr(p, '|');
        if (p) *p++ = 0;
    }
    return k;
}

bool navmap_on_text(const char *s, size_t n)
{
    if (n < 3 || s[2] != '|') return false;
    if (!strncmp(s, "L2|", 3) || !strncmp(s, "N1|", 3)) bin_tick = lv_tick_get() | 1;   /* chi app Nav gui L2/N1 */
    char b[200], *f[12] = {0};
    if (n >= sizeof b) n = sizeof b - 1;
    memcpy(b, s, n);
    b[n] = 0;
    if (!strncmp(b, "E1|", 3)) {               /* E1|ma HLP|met|nguon W/V/C|gia tri ; E1|- het */
        int k = split(b + 3, f, 7);              /* 23/12: them |ma2|met2|gia tri2 (canh bao thu 2) */
        board_ui_lock();
        al2_code = k >= 6 ? atoi(f[4]) : 0;
        al2_dist = k >= 6 ? atoi(f[5]) : -1;
        al2_val = k >= 7 ? atoi(f[6]) : 0;
        if (f[0][0] == '-' || k < 2) al_code = al2_code = 0;
        else {
            al_code = atoi(f[0]);
            al_dist = atoi(f[1]);
            al_src = k > 2 ? f[2][0] : 0;
            al_val = k > 3 ? atoi(f[3]) : 0;
            al_tick = lv_tick_get();
        }
        board_ui_unlock();
        return true;
    }
    if (!strncmp(b, "N1|", 3)) {               /* N1|A da den / S diem dung / R tim lai duong|chu */
        int k = split(b + 3, f, 2);
        char kind = f[0][0];
        board_ui_lock();
        if (ban) {
            lv_label_set_text(ban_t, k > 1 ? f[1] : "");
            lv_obj_set_style_border_color(ban, hx(kind == 'R' ? 0xFFC21A : 0x22C55E), 0);
            hide(ban, false);
            lv_obj_move_foreground(ban);
            ban_tick = lv_tick_get();
            ban_ms = kind == 'A' ? 6000 : 3500;
            ui_beep(kind == 'A' ? 3 : kind == 'S' ? 2 : 1);
        }
        board_ui_unlock();
        NM_LOG("thong bao %c", kind);
        return true;
    }
    if (!strncmp(b, "L2|", 3)) {               /* L2|so lan|lan|tin %|xe truoc m|T/P|km/h|bien|toi thieu|cam vuot|ten duong */
        int k = split(b + 3, f, 10);
        if (k < 3) return true;
        board_ui_lock();
        ln_n = atoi(f[0]);
        ln_lane = atoi(f[1]);
        if (ln_n < 1) ln_n = 1;
        if (ln_lane < 1) ln_lane = 1;
        if (ln_lane > ln_n) ln_lane = ln_n;
        ln_conf = k > 2 ? atoi(f[2]) : 0;
        ln_lead = k > 3 ? atoi(f[3]) : 0;
        ln_view = k > 4 && f[4][0] == 'P' ? 'P' : 'T';
        ln_kmh = k > 5 ? atoi(f[5]) : 0;
        ln_lim = k > 6 ? atoi(f[6]) : 0;
        ln_min = k > 7 ? atoi(f[7]) : 0;
        ln_noov = k > 8 ? atoi(f[8]) : 0;
        snprintf(ln_road, sizeof ln_road, "%s", k > 9 ? f[9] : "");
        if (!lane_tick || lv_tick_elaps(lane_tick) > LANE_HOLD_MS) ln_x = (float)ln_lane;
        lane_tick = lv_tick_get();
        board_ui_unlock();
        return true;
    }
    return false;
}

void navmap_d1(bool on, int turn, int dist_m, int exit_n, int remain_m, int remain_min, const char *eta, const char *street)
{
    d_on = on;
    if (!on) { d_turn = 0; d_dist = d_rem_m = d_rem_min = -1; d_eta[0] = d_street[0] = 0; return; }
    d_turn = turn; d_dist = dist_m; d_exit = exit_n; d_rem_m = remain_m; d_rem_min = remain_min;
    snprintf(d_eta, sizeof d_eta, "%s", eta ? eta : "");
    snprintf(d_street, sizeof d_street, "%s", street ? street : "");
}
