/* xADAS HUD Link - xem xadas.h. Giai ma giong P4 / 2.8"; so met + chip do dashboard ve, o day chi co vien do man hinh khi qua gan (xadas_ui_*). */
#include "xadas.h"

#include <stdio.h>
#include <string.h>

#include "board.h"
#include "dashboard.h"
#ifndef XADAS_NO_BLE
#include "esp_log.h"
static const char *TAG = "xadas";
#endif

bool xadas_parse(const uint8_t *b, size_t n, xadas_frame_t *f)
{
    if (!b || n < 10 || b[0] != 1) return false;
    f->seq = b[1];
    f->state = b[2];
    f->level = b[3];
    f->imperial = b[4] & 0x01;
    f->test = b[4] & 0x02;
    f->speed = b[5];
    f->dist = (uint16_t)(b[6] | b[7] << 8);
    f->min = (uint16_t)(b[8] | b[9] << 8);
    if (f->state > XA_ST_NOIMG) f->state = XA_ST_WAIT;            /* state la: hien nhu Cho */
    return true;
}

int xadas_obs_level(const xadas_frame_t *f)
{
    if (!f || f->state != XA_ST_MEASURE || f->dist == XA_NONE16) return 0;
    return f->level == XA_LV_CLOSE ? 2 : f->level == XA_LV_NEAR ? 1 : 0;   /* OBS_DANGER / OBS_CAUTION */
}

void xadas_chip_text(const xadas_frame_t *f, bool live, char *out, size_t n, int *color)
{
    /* mau: 0 xam, 1 xanh la, 2 vang, 3 do, 4 xanh duong, 5 vang canh bao he thong (= UI_XA_* trong dashboard.h) */
    if (!live) {
        snprintf(out, n, "Mất xADAS");
        *color = 0;
        return;
    }
    const char *u = f->imperial ? "ft" : "m";
    switch (f->state) {
    case XA_ST_MEASURE:
        if (f->dist == XA_NONE16) {
            snprintf(out, n, "— %s", u);
            *color = 0;
        } else {
            snprintf(out, n, "%s%u %s", f->test ? "THỬ " : "", (unsigned)f->dist, u);
            *color = f->level == XA_LV_SAFE ? 1 : f->level == XA_LV_NEAR ? 2 : f->level == XA_LV_CLOSE ? 3
                   : f->level == XA_LV_NOGPS ? 4 : 0;
            if (f->level > XA_LV_NOGPS) *color = 0;
        }
        return;
    case XA_ST_HOT:
        snprintf(out, n, "xADAS nóng");
        *color = 5;
        return;
    case XA_ST_NOIMG:
        snprintf(out, n, "xADAS mất hình");
        *color = 5;
        return;
    case XA_ST_SLOW:
        snprintf(out, n, "xADAS dừng");
        *color = 0;
        return;
    default:
        snprintf(out, n, "xADAS");
        *color = 0;
        return;
    }
}

/* So met + chip do dashboard ve (ui_xadas_state). O day: vien do 4 canh chop 2 Hz khi qua gan (tren lv_layer_top).
 * Qua 3 s khong co khung: bo so, hien "--"; 1 phut sau an han. Board khong co loa nen khong co tieng. */
static lv_obj_t *s_edge[4];
static lv_timer_t *s_tmr;
static xadas_frame_t s_f;
static bool s_on, s_live, s_dim;
static int s_lvl, s_tick;                         /* 0 khong, 1 gan, 2 qua gan */
static uint32_t s_rx, s_lost;

static lv_obj_t *mk(lv_obj_t *p)
{
    lv_obj_t *o = lv_obj_create(p);
    lv_obj_remove_style_all(o);
    lv_obj_remove_flag(o, LV_OBJ_FLAG_SCROLLABLE | LV_OBJ_FLAG_CLICKABLE);
    return o;
}

static void vis(lv_obj_t *o, bool on)
{
    if (on) lv_obj_remove_flag(o, LV_OBJ_FLAG_HIDDEN);
    else lv_obj_add_flag(o, LV_OBJ_FLAG_HIDDEN);
}

static void paint(void)
{
    if (!s_edge[0]) return;
    bool show = s_on && s_lvl == 2 && !ui_settings_shown();
    for (int i = 0; i < 4; i++) vis(s_edge[i], show && !s_dim);
    if (!s_on) {
        ui_xadas_state(-1, "", "", "", "", 0, false);
        return;
    }
    char num[12], lab[32], chip[24];
    const char *u = s_f.imperial ? "ft" : "m";
    int kind, c = 0;
    lab[0] = 0;
    if (s_live && s_f.state == XA_ST_MEASURE && s_f.dist != XA_NONE16) {
        snprintf(num, sizeof num, "%u", (unsigned)(s_f.dist % 10000));
        kind = s_lvl == 2 ? 2 : s_lvl == 1 ? 1 : 0;
        c = s_f.level == XA_LV_SAFE ? 1 : s_f.level == XA_LV_NEAR ? 2 : s_f.level == XA_LV_CLOSE ? 3 : s_f.level == XA_LV_NOGPS ? 4 : 0;
        if (kind && s_f.min != XA_NONE16) snprintf(lab, sizeof lab, "TỐI THIỂU %u %s", (unsigned)s_f.min, u);
        snprintf(chip, sizeof chip, "%s", s_f.test ? "xADAS THỬ" : "xADAS");
    } else {
        kind = 3;                                             /* cho / dung do / mat tin hieu: "--" */
        snprintf(num, sizeof num, "--");
        u = "";
        xadas_chip_text(&s_f, s_live, chip, sizeof chip, &c);
    }
    ui_xadas_state(kind, num, u, lab, chip, c, kind == 2 && s_dim);
}

static void tick_cb(lv_timer_t *t)
{
    (void)t;
    if (!s_on) return;
    if (s_live && lv_tick_elaps(s_rx) >= XA_STALE_MS) {          /* 3 s khong co khung: bo so cu */
        s_live = false;
        s_lost = lv_tick_get();
        s_lvl = 0;
        paint();
    } else if (!s_live && lv_tick_elaps(s_lost) >= 60000) {
        s_on = false;                                         /* tat xADAS lau roi: an chip */
        paint();
        return;
    }
    if (s_lvl == 2 && ++s_tick >= 5) {                           /* chop 2 Hz (nhip 50 ms) */
        s_tick = 0;
        s_dim = !s_dim;
        paint();
    }
}

void xadas_ui_init(void)
{
    if (s_edge[0]) return;
    static const int e[4][4] = {{0, 0, UI_W, 6}, {0, UI_H - 6, UI_W, 6}, {0, 6, 6, UI_H - 12}, {UI_W - 6, 6, 6, UI_H - 12}};
    for (int i = 0; i < 4; i++) {
        s_edge[i] = mk(lv_layer_top());
        lv_obj_set_pos(s_edge[i], e[i][0], e[i][1]);
        lv_obj_set_size(s_edge[i], e[i][2], e[i][3]);
        lv_obj_set_style_bg_color(s_edge[i], lv_color_hex(0xFF3D4F), 0);
        lv_obj_set_style_bg_opa(s_edge[i], LV_OPA_COVER, 0);
        vis(s_edge[i], false);
    }
    s_tmr = lv_timer_create(tick_cb, 50, NULL);
}

void xadas_ui_frame(const xadas_frame_t *f)
{
    if (!s_edge[0]) return;
    if (!f) {
        if (s_on && s_live && s_f.state != XA_ST_WAIT) {
            s_live = false;
            s_lost = lv_tick_get();
        } else {
            s_on = s_live = false;
        }
        s_lvl = 0;
    } else {
        s_f = *f;
        s_on = s_live = true;
        s_rx = lv_tick_get();
        s_lvl = xadas_obs_level(f);
    }
    if (s_lvl != 2) s_dim = false;
    paint();
}

#ifndef XADAS_NO_BLE
void xadas_on_write(const uint8_t *b, size_t n)
{
    xadas_frame_t f;
    if (!xadas_parse(b, n, &f)) {
        ESP_LOGW(TAG, "bo khung (%u byte, version %u)", (unsigned)n, n ? b[0] : 0);
        return;
    }
    static uint32_t cnt;
    if ((cnt++ % 20) == 0 || f.level == XA_LV_CLOSE)
        ESP_LOGI(TAG, "seq %u state %u level %u speed %u dist %u min %u", f.seq, f.state, f.level, f.speed, f.dist, f.min);
    board_ui_lock();
    xadas_ui_frame(&f);
    board_ui_unlock();
}

void xadas_link_down(void)
{
    board_ui_lock();
    xadas_ui_frame(NULL);
    board_ui_unlock();
}
#endif
