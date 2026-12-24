/* Goi A1 tu app EVCarHUD Lan - xem phone_adas.h. */
#include "phone_adas.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

bool phone_adas_parse(const char *s, size_t n, phone_adas_t *p)
{
    char b[96];
    if (n < 3 || n >= sizeof b) return false;
    memcpy(b, s, n);
    b[n] = 0;
    if (strncmp(b, "A1|", 3) != 0) return false;
    memset(p, 0, sizeof *p);
    p->ldw = '-';
    int v[12] = {0};
    int k = 0;
    char *f = b + 3;
    for (int i = 0; f && i < 13; i++) {
        char *q = strchr(f, '|');
        if (q) *q = 0;
        if (i == 0) p->ldw = (f[0] == 'L' || f[0] == 'R') ? f[0] : '-';
        else v[k++] = atoi(f);
        f = q ? q + 1 : NULL;
    }
    p->off_cm = v[0]; p->pl = v[1]; p->pr = v[2]; p->lead_m = v[3]; p->dv_kmh = v[4];
    p->ttc10 = v[5]; p->level = v[6]; p->kmh = v[7]; p->state = v[8];
    p->min_m = v[9] > 0 ? v[9] : 0; p->why = v[10] >= 0 && v[10] <= 2 ? v[10] : 0;
    if (p->level < 0) p->level = 0;
    if (p->level > 3) p->level = 3;
    return true;
}

void phone_adas_to_xadas(const phone_adas_t *p, int legal_m, xadas_frame_t *f)
{
    memset(f, 0, sizeof *f);
    f->state = p->state == 1 ? XA_ST_SLOW : p->state == 3 ? XA_ST_HOT : p->state == 4 ? XA_ST_WAIT : XA_ST_MEASURE;
    f->speed = p->kmh >= 0 && p->kmh < 255 ? (uint8_t)p->kmh : XA_NONE8;
    if (p->lead_m > 0 && f->state == XA_ST_MEASURE) {
        f->dist = (uint16_t)(p->lead_m > 9999 ? 9999 : p->lead_m);
        f->level = p->level >= 2 ? XA_LV_CLOSE : (p->level == 1 || p->why == 1) ? XA_LV_NEAR : XA_LV_SAFE;
    } else {
        f->dist = XA_NONE16;
        f->level = XA_LV_NONE;
    }
    /* duoi 55 km/h luat khong ghi so: app dung 1 giay (toi thieu 8 m) */
    if (p->min_m > 0) legal_m = p->min_m;                        /* 04/12: app gui toi thieu theo luat -> dung luon (het lech 55-59 km/h) */
    int mn = legal_m > 0 ? legal_m : (p->kmh * 10 / 36 > 8 ? p->kmh * 10 / 36 : 8);
    f->min = f->level >= XA_LV_NEAR ? (uint16_t)mn : XA_NONE16;
}

bool phone_nav_parse(const char *s, size_t n, phone_nav_t *p)
{
    char b[200];
    if (n < 3 || n >= sizeof b) return false;
    memcpy(b, s, n);
    b[n] = 0;
    if (strncmp(b, "D1|", 3) != 0) return false;
    memset(p, 0, sizeof *p);
    p->dist_m = -1;
    char *f = b + 3;
    for (int i = 0; f && i < 7; i++) {
        char *q = i < 6 ? strchr(f, '|') : NULL;                  /* ten duong (truong cuoi) giu nguyen */
        if (q) *q = 0;
        switch (i) {
        case 0: p->turn = atoi(f); break;
        case 1: p->dist_m = f[0] ? atoi(f) : -1; break;
        case 2: p->exit_n = atoi(f); break;
        case 3: p->remain_m = atoi(f); break;
        case 4: p->remain_min = atoi(f); break;
        case 5: snprintf(p->eta, sizeof p->eta, "%.5s", f); break;
        case 6: snprintf(p->street, sizeof p->street, "%.95s", f); break;
        }
        f = q ? q + 1 : NULL;
    }
    p->on = p->turn > 0;
    return true;
}

#ifndef XADAS_NO_UI
#include "esp_log.h"
#include "dashboard.h"
#include "board.h"
#include "obstacle_ui.h"
#include "adas_feed.h"
#include "dashboard_hlp.h"
#include "navmap.h"

static const char *TAG = "lan_dt";
static unsigned s_cnt;

void phone_adas_on_write(const char *s, size_t n)
{
    board_ui_lock();
    hlp_dash_lane_touch();                                         /* 03/12: goi nao cua app LANE cung lam o "LANE" sang */
    board_ui_unlock();
    phone_nav_t nv;
    if (phone_nav_parse(s, n, &nv)) {
        static int d_turn = -1;
        if (nv.turn != d_turn) { d_turn = nv.turn; ESP_LOGI(TAG, "%.*s", (int)n, s); }
        board_ui_lock();
        ui_phone_nav(nv.on, nv.turn, nv.dist_m, nv.exit_n, nv.remain_m, nv.remain_min, nv.eta, nv.street);
        navmap_d1(nv.on, nv.turn, nv.dist_m, nv.exit_n, nv.remain_m, nv.remain_min, nv.eta, nv.street);   /* 22/12 man ban do */
        board_ui_unlock();
        return;
    }
    if (navmap_on_text(s, n)) return;                              /* 22/12: E1 canh bao, N1 thong bao, L2 lan tu cam (app EVCarHUD Nav) */
    if (n >= 4 && n < 32 && strncmp(s, "K1|", 3) == 0) {          /* "K1|unix|tz phut": gio dien thoai (app LANE, khi noi + 1 phut/lan) */
        char b[32];
        memcpy(b, s, n);
        b[n] = 0;
        char *e = NULL;
        long long u = strtoll(b + 3, &e, 10);
        int tz = (e && *e == '|') ? atoi(e + 1) : 7 * 60;
        if (u > 1700000000LL) {
            static bool s_k;
            if (!s_k) { s_k = true; ESP_LOGI(TAG, "gio tu app LANE %lld tz %d", u, tz); }
            board_ui_lock();
            hlp_dash_set_clock((int64_t)u, tz, UI_TSRC_PHONE);
            board_ui_unlock();
        }
        return;
    }
    if (n >= 4 && n < 16 && strncmp(s, "T1|", 3) == 0) {          /* "T1|R|25" den giao thong + giay (app LANE), "T1|-" = het */
        char b[16];
        memcpy(b, s, n);
        b[n] = 0;
        char col = b[3];
        int sec = -1;
        if (n > 5 && b[4] == '|' && b[5] >= '0' && b[5] <= '9') sec = atoi(b + 5);
        static char s_lc;
        if (col != s_lc) { s_lc = col; ESP_LOGI(TAG, "den tu app %s", b); }
        board_ui_lock();
        obstacle_ui_tlight(col, sec);
        board_ui_unlock();
        return;
    }
    if (n >= 4 && n < 24 && strncmp(s, "T2|", 3) == 0) {          /* 03/12 V2: "T2|mau|giay|huong" vd T2|R|15|UL, T2|-|-|R; "T2|-" = het */
        char b[24], *f[3] = {0};
        memcpy(b, s, n);
        b[n] = 0;
        static char s_l2[24];
        if (strcmp(s_l2, b)) { snprintf(s_l2, sizeof s_l2, "%s", b); ESP_LOGI(TAG, "den tu app %s", b); }
        int k = 0;
        for (char *p = b + 3; k < 3 && p; ) {
            f[k++] = p;
            p = strchr(p, '|');
            if (p) *p++ = 0;
        }
        char col = f[0] ? f[0][0] : 0;
        int sec = f[1] && f[1][0] >= '0' && f[1][0] <= '9' ? atoi(f[1]) : -1;
        const char *arr = f[2] && f[2][0] != '-' ? f[2] : NULL;
        board_ui_lock();
        obstacle_ui_tlight2(col, sec, arr);
        board_ui_unlock();
        return;
    }
    if (n >= 4 && n < 64 && strncmp(s, "V1|", 3) == 0) {          /* 07/12: "V1|bien|t1|m1|v1|t2|m2|v2" VietMap Live (widget); "V1|-" = het */
        char b[64], *f[7] = {0};
        memcpy(b, s, n);
        b[n] = 0;
        static char s_lv[64];
        if (strcmp(s_lv, b)) { snprintf(s_lv, sizeof s_lv, "%s", b); ESP_LOGI(TAG, "VML tu app %s", b); }
        int k = 0;
        for (char *p = b + 3; k < 7 && p; ) {
            f[k++] = p;
            p = strchr(p, '|');
            if (p) *p++ = 0;
        }
        ui_alert_t al[2] = {{0}};
        int na = 0;
        for (int i = 0; i < 2 && k >= 4 + 3 * i; i++) {          /* f[1+3i] = ma, f[2+3i] = met, f[3+3i] = km/h */
            if (f[1 + 3 * i][0] == '-') continue;
            int code = atoi(f[1 + 3 * i]), m = atoi(f[2 + 3 * i]), v = atoi(f[3 + 3 * i]);
            if (m <= 0 && code <= 0) continue;
            al[na].code = code > 0 && code <= 81 ? code : 4;   /* 0 = icon chua biet: canh bao chung */
            al[na].dist = m > 0 ? m : -1;
            al[na].value = code == 8 && v > 0 ? v : -1;
            na++;
        }
        board_ui_lock();
        hlp_dash_vml(al, f[0] && f[0][0] == '-' && k == 1 ? 0 : na);
        board_ui_unlock();
        return;
    }
    if (n >= 3 && n < 16 && strncmp(s, "S1|", 3) == 0) {          /* "S1|km/h": bien toc do app doc tu camera, 0 = het */
        char b[16];
        memcpy(b, s, n);
        b[n] = 0;
        static int s_last = -1;
        int k = atoi(b + 3);
        if (k != s_last) { s_last = k; ESP_LOGI(TAG, "bien tu app %d km/h", k); }
        board_ui_lock();
        ui_set_phone_limit(k);
        board_ui_unlock();
        return;
    }
    phone_adas_t p;
    if (!phone_adas_parse(s, n, &p)) return;
    if ((s_cnt++ % 50) == 0 || p.level >= 2 || p.ldw != '-') ESP_LOGI(TAG, "%.*s", (int)n, s);
    xadas_frame_t f;
    phone_adas_to_xadas(&p, adas_feed_legal_m(p.kmh), &f);
    board_ui_lock();
    hlp_dash_lane(p.kmh);                                        /* khong co Waze / GOFA: LANE lam nguon chinh */
    obstacle_ui_phone(&f, p.ldw, p.pl > 50 && p.pr > 50, p.level >= 3, p.why == 1 && p.level < 2);
    board_ui_unlock();
}
#endif
