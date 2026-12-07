#include "dashboard_hlp.h"
#include "hlp.h"
#include <stdio.h>
#include <string.h>
#ifdef ESP_PLATFORM
#include "esp_log.h"
#define DLOG(...) ESP_LOGI("hlp", __VA_ARGS__)
#else
#define DLOG(...) ((void)0)
#endif
/* chan doan (log len may chu): dem dong nhan theo loai, in vai dong dau / dong hong */
static unsigned d_cnt[8], d_bad;

#define STALE_MS 3000                 /* theo spec: 3s khong co tin -> mat tin hieu */
#define WEAK_MS  1500                 /* khong co tin `s` qua 1,5 s (binh thuong 4 tin/giay) -> chu GPS vang */

static hlp_rx_t rx;
static hlp_tx_cb_t tx_cb;
static void *tx_user;

static int64_t cur_sess = -1;
static uint32_t last_ts;
static bool have_ts;
static uint32_t last_rx_tick;
static bool signal_ok;
static uint32_t last_state_tick;      /* lan cuoi nhan tin `s` (vi tri/toc do) */
static bool have_state;
static int gps_level = -1;

static bool has_clock;
static int64_t clock_unix;            /* giay UTC tai thoi diem clock_tick */
static int clock_tz;                  /* phut */
static uint32_t clock_tick;
static int shown_minute = -1;
static int clock_src;                 /* UI_TSRC_*: nguon gio dang dung (khong doan gio) */
static bool clock_dateless;           /* chi co gio, chua biet ngay (app GOFA gui HH:MM:SS) */
static void (*clock_hook)(int64_t, int, int);

static lv_timer_t *watch_tmr;
#define WAZE_HOLD_MS 5000             /* mat du lieu Waze (ten duong, gioi han, canh bao) qua 5 s: coi nhu chi con GPS */
static uint32_t last_waze_tick;
static bool waze_seen;
static bool ext_on;                  /* nguon ngoai (app GOFA) dang noi: chi gui khi doi, khong tinh la mat tin hieu */

static void send_line(const char *line)
{
    if (tx_cb) tx_cb(line, tx_user);
}

/* HLP/1 khong co truong chat luong GPS, nen mau chu GPS dua vao do tuoi cua du lieu vi tri:
 * xanh = dang nhan tin `s` deu; vang = con ket noi nhung tin `s` tre > 1,5 s (hoac chua co tin dau tien);
 * do = mat ket noi voi dien thoai. */
static void update_gps(void)
{
    int lvl = !signal_ok ? UI_GPS_LOST
            : ext_on ? UI_GPS_GOOD
            : (!have_state || lv_tick_elaps(last_state_tick) > WEAK_MS) ? UI_GPS_WEAK : UI_GPS_GOOD;
    if (lvl == gps_level) return;
    gps_level = lvl;
    ui_set_gps(lvl);
}

static void set_signal(bool ok)
{
    if (ok != signal_ok) {
        signal_ok = ok;
        ui_set_signal(ok);
    }
    update_gps();
}

static bool is_camera(int code)
{
    return code == 2 || code == 3 || (code >= 40 && code <= 46);
}

/* "Mai Chi Tho (Lan hon hop)" -> "Mai Chi Tho": phan trong ngoac la loai lan, qua dai de hien tren HUD */
static void strip_paren(char *s)
{
    char *p = strchr(s, '(');
    if (p && p != s) {
        while (p > s && p[-1] == ' ') p--;
        *p = 0;
    }
}

/* Ung dung doi khi gui `st2` rong giua chung mot chang re du Waze van hien ten duong. Giu lai ten vua nhan
 * chung nao van la CUNG chang re: cung kieu re va khoang cach khong tang (qua cho re thi `dst` nhay len). */
#define HOLD_SLACK_M 30
static char hold_st2[HLP_STR_MAX];
static int hold_trn, hold_dst;

static const char *held_st2(const hlp_state_t *s)
{
    if (!s->nav || s->trn == 0 || s->dst < 0) {       /* het dan duong: quen ten cu */
        hold_st2[0] = 0;
        return s->st2;
    }
    if (s->st2[0]) {                                  /* co ten moi: nho lai */
        strncpy(hold_st2, s->st2, sizeof hold_st2 - 1);
        hold_st2[sizeof hold_st2 - 1] = 0;
        hold_trn = s->trn;
        hold_dst = s->dst;
        return s->st2;
    }
    if (hold_st2[0] && s->trn == hold_trn && s->dst <= hold_dst + HOLD_SLACK_M) {
        hold_dst = s->dst;                            /* bam theo khoang cach dang giam */
        return hold_st2;
    }
    hold_st2[0] = 0;                                  /* chang re khac: khong dung ten cu */
    return s->st2;
}

static void apply_state(const hlp_state_t *s)
{
    /* canh bao: alrs (gan->xa); neu khong co thi dung alr/alrD/alrV */
    ui_alert_t al[HLP_MAX_ALERTS];
    int n = 0;
    if (s->has_alrs && s->alrs_n > 0) {
        for (int i = 0; i < s->alrs_n && i < HLP_MAX_ALERTS; i++) {
            al[n].code = s->alrs[i].k;
            al[n].dist = s->alrs[i].d;
            al[n].value = s->alrs[i].v;
            al[n].jam_min = s->alrs[i].m;
            n++;
        }
    } else if (s->alr != 0) {
        al[0].code = s->alr;
        al[0].dist = s->alrD;
        al[0].value = s->alrV;
        al[0].jam_min = s->alrM;
        n = 1;
    }

    /* HLP khong co co "Waze dang mo": co ten duong, gioi han, canh bao hay dang dan duong la co du lieu Waze;
     * chi co toc do la toc do GPS cua dien thoai. Giu 5 s de duong khong ten khong lam nhay giao dien. */
    if (s->nav || s->lim > 0 || s->st[0] || n > 0) {
        waze_seen = true;
        last_waze_tick = lv_tick_get();
    }
    ui_set_waze(waze_seen && lv_tick_elaps(last_waze_tick) < WAZE_HOLD_MS);

    ui_set_speed(s->spd);
    ui_set_speed_limit(s->lim);

    /* ten duong: dang re -> duong SAU khi re (st2); khong thi duong hien tai (st) */
    char tmp[HLP_STR_MAX], street[HLP_STR_MAX];
    const char *st2 = held_st2(s);
    const char *src = (s->nav && st2[0] && (s->trn != 0 || !s->st[0])) ? st2 : s->st;   /* chua co GPS: st rong, st2 la goi y */
    strncpy(tmp, src, sizeof tmp - 1);
    tmp[sizeof tmp - 1] = 0;
    strip_paren(tmp);                                /* bo "(Lan hon hop)" */
    snprintf(street, sizeof street, "%s", tmp);     /* giu chu hoa/thuong nhu Waze (giong mau) */
    ui_set_nav(s->nav != 0, s->trn, s->dst, s->exit_n, street, s->trn2);

    /* 07/12: chi dan lan - chi khi frame co `lan` (mang rong = xoa); het dan duong thi xoa */
    if (!s->nav) ui_set_lanes(NULL, NULL, 0);
    else if (s->has_lan) ui_set_lanes(s->lan_dir, s->lan_sel, s->lan_n);
    ui_set_min_speed(s->nav || s->lim > 0 ? s->min : 0);

    int rm = s->rm > 0 ? s->rm : (int)(s->rkm * 1000.0 + 0.5);
    ui_set_route(s->eta, rm, s->rmin);

    ui_set_alerts(al, n);

    /* chip: camera gan nhat > vung cam vuot */
    char chip[24];
    int kind = UI_CHIP_NONE;
    for (int i = 0; i < n; i++) {
        if (is_camera(al[i].code)) {
            if (al[i].dist >= 0) snprintf(chip, sizeof chip, "CAM %d m", al[i].dist);
            else snprintf(chip, sizeof chip, "CAM");
            kind = UI_CHIP_CAMERA;
            break;
        }
    }
    if (kind == UI_CHIP_NONE && s->avg) {
        snprintf(chip, sizeof chip, "CẤM VƯỢT %d m", s->avgL);
        kind = UI_CHIP_NOPASS;
    }
    ui_set_chip(kind, kind == UI_CHIP_NONE ? "" : chip);
}

static void on_line(const char *line, size_t len, void *user)
{
    (void)len; (void)user;
    hlp_msg_t m;
    if (!hlp_parse_line(line, &m)) {                 /* hong / v khac 1: bo qua */
        if (++d_bad <= 5) DLOG("dong hong #%u (%u byte): %.160s", d_bad, (unsigned)len, line);
        return;
    }
    unsigned ty = (unsigned)m.type < 8 ? (unsigned)m.type : 7;
    if (++d_cnt[ty] <= 3 && m.type != HLP_MSG_PING) DLOG("nhan loai %u #%u (%u byte): %.160s", ty, d_cnt[ty], (unsigned)len, line);
    if ((d_cnt[ty] % 600) == 0) DLOG("da nhan: hi %u, ping %u, state %u, khac %u, hong %u, qua dai %u", d_cnt[HLP_MSG_HI],
                                    d_cnt[HLP_MSG_PING], d_cnt[HLP_MSG_STATE], d_cnt[0], d_bad, (unsigned)rx.oversized);

    switch (m.type) {
    case HLP_MSG_HI:
        if (m.hi.sess != cur_sess) {                 /* session moi: xoa bo nho tin cu */
            cur_sess = m.hi.sess;
            have_ts = false;
        }
        if (m.hi.has_unix) hlp_dash_set_clock(m.hi.unix_time, m.hi.tz, UI_TSRC_PHONE);
        break;
    case HLP_MSG_PING:
        send_line("{\"v\":1,\"t\":\"pong\"}");       /* tra loi ngay, truoc moi viec ve */
        break;
    case HLP_MSG_STATE:
        if (have_ts && m.s.ts < last_ts) return;     /* tin cu hon: bo (cung sess) */
        have_ts = true;
        last_ts = m.s.ts;
        {
            static int d_nav = -2, d_spd_seen;
            static char d_st[48];
            if (m.s.nav != d_nav || (m.s.spd > 0 && !d_spd_seen)) {   /* chi khi bat / tat dan duong (truoc: moi lan doi ten duong) */
                DLOG("Waze: nav=%d spd=%d lim=%d trn=%d dst=%d st=\"%.60s\" eta=%s", m.s.nav, m.s.spd, m.s.lim, m.s.trn,
                     m.s.dst, m.s.st, m.s.eta);
                d_nav = m.s.nav;
                { size_t k = strlen(m.s.st); if (k > sizeof d_st - 1) k = sizeof d_st - 1; memcpy(d_st, m.s.st, k); d_st[k] = 0; }
                if (m.s.spd > 0) d_spd_seen = 1;
            }
        }
        {
            /* Hai app Waze cung noi (vd Waze beta + Waze Mod tren cung dien thoai): mot app dang dan (nav=1), app kia
             * khong (nav=0), xen ke ~2 lan/giay -> man hinh nhay. Vua co tin dang dan trong 3 s thi bo tin nav=0. */
            static uint32_t nav_tick;
            static unsigned d_skip;
            if (m.s.nav) nav_tick = lv_tick_get() | 1;
            else if (nav_tick && lv_tick_elaps(nav_tick) < 3000) {
                if (d_skip++ % 60 == 0) DLOG("bo tin nav=0 xen giua luc dang dan (%u lan) - co 2 app Waze cung gui?", d_skip);
                last_rx_tick = lv_tick_get();
                set_signal(true);
                return;
            }
        }
        apply_state(&m.s);
        have_state = true;
        last_state_tick = lv_tick_get();
        break;
    case HLP_MSG_BYE:
        set_signal(false);
        return;
    default:
        break;                                       /* pong / error / loai la: chi tinh la con song */
    }
    last_rx_tick = lv_tick_get();
    set_signal(true);
}

/* so ngay tu 1/1/1970 -> ngay, thang (thuat toan civil_from_days cua H. Hinnant) */
static void civil_from_days(int64_t z, int *day, int *month, int *year)
{
    z += 719468;
    int64_t era = (z >= 0 ? z : z - 146096) / 146097;
    int64_t doe = z - era * 146097;
    int64_t yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    int64_t doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    int64_t mp = (5 * doy + 2) / 153;
    *day = (int)(doy - (153 * mp + 2) / 5 + 1);
    *month = (int)(mp < 10 ? mp + 3 : mp - 9);
    *year = (int)(yoe + era * 400 + (*month <= 2));
}

/* 24/11: app LANE (4556d005, phone_adas.c) lam nguon chinh khi khong co Waze / GOFA: goi A1 (1-10 goi/giay) giu tin hieu
 * + toc do GPS dien thoai, de HUD roi man cho "--:--" va hien cac chuc nang LANE (den, khoang cach, bien S1, dan duong D1). */
#define LANE_STALE_MS 4000
static uint32_t lane_tick;
static bool lane_seen;
static bool lane_live(void) { return lane_seen && lv_tick_elaps(lane_tick) < LANE_STALE_MS; }
static bool lane_shown;                              /* o nguon "LANE" dang sang */

/* 03/12: moi goi cua app LANE (A1, K1, T1, S1, D1) deu tinh la app con song -> o "LANE" sang */
void hlp_dash_lane_touch(void)
{
    lane_seen = true;
    lane_tick = lv_tick_get();
    if (!lane_shown) { lane_shown = true; ui_set_lane(true); }
}

void hlp_dash_lane(int kmh)
{
    hlp_dash_lane_touch();
    bool waze_fresh = have_state && lv_tick_elaps(last_state_tick) < 3000;   /* Waze dang gui toc do: de Waze lam */
    if (ext_on || waze_fresh) return;                                       /* GOFA dang noi: GOFA gui toc do */
    set_signal(true);                                                       /* "da ket noi" do ble_link bao khi noi */
    ui_set_speed(kmh);
}

/* 07/12: tin VietMap Live qua app LANE (goi V1, doc widget VML): bien sap toi + toi da 2 canh bao, dua vao dai canh bao
 * chung nhu Waze. Chi khi khong co Waze / GOFA (dang chay thi bo qua de khong trung). App gui khi doi + 2 s/lan, im 5 s thi xoa. */
#define VML_STALE_MS 5000
static uint32_t vml_tick;
static bool vml_on;

void hlp_dash_vml(const ui_alert_t *al, int n)
{
    hlp_dash_lane_touch();
    bool waze_fresh = have_state && lv_tick_elaps(last_state_tick) < 3000;
    if (ext_on || waze_fresh) {                                             /* Waze / GOFA lam nguon canh bao */
        vml_on = false;
        return;
    }
    vml_tick = lv_tick_get();
    if (n <= 0 && !vml_on) return;
    vml_on = n > 0;
    ui_set_alerts(al, n);
}

static void watch_cb(lv_timer_t *t)
{
    (void)t;
    if (vml_on && lv_tick_elaps(vml_tick) > VML_STALE_MS) {                /* 07/12: app LANE im: xoa canh bao VML */
        vml_on = false;
        if (!(have_state && lv_tick_elaps(last_state_tick) < 3000) && !ext_on) ui_set_alerts(NULL, 0);
    }
    if (signal_ok && !ext_on && !lane_live() && lv_tick_elaps(last_rx_tick) > STALE_MS) set_signal(false);
    if (lane_shown && !lane_live()) { lane_shown = false; ui_set_lane(false); }
    update_gps();

    if (has_clock) {                                 /* dong ho: moc tu `hi`, tu dem tiep */
        int64_t now = clock_unix + (int64_t)lv_tick_elaps(clock_tick) / 1000 + (int64_t)clock_tz * 60;
        int minute = (int)((now / 60) % 1440);
        if (minute != shown_minute) {
            shown_minute = minute;
            int64_t days = now / 86400;
            if (clock_dateless) {
                ui_set_time(minute / 60, minute % 60, -1);
            } else {
                int wday = (int)((days + 4) % 7);          /* 1/1/1970 la thu nam; 0 = Chu nhat */
                ui_set_time(minute / 60, minute % 60, wday);
                int d, m, y;
                civil_from_days(days, &d, &m, &y);
                ui_set_year(y);                      /* 03/12: man cho kieu lich can nam (am lich, dem ngay toi Tet) */
                ui_set_date(d, m);
            }
        }
    }
}

/* Nguon gio co thu hang: RTC < dien thoai < NTP. Nguon thap hon khong de len nguon cao hon da co. */
void hlp_dash_set_clock(int64_t unix_s, int tz_min, int src)
{
    if (src < clock_src && !clock_dateless) return;
    has_clock = true;
    clock_dateless = false;
    clock_unix = unix_s;
    clock_tz = tz_min;
    clock_tick = lv_tick_get();
    clock_src = src;
    shown_minute = -1;
    ui_set_time_source(src);
    if (clock_hook) clock_hook(unix_s, tz_min, src);
    watch_cb(NULL);
}

int hlp_dash_clock_source(void) { return clock_src; }

bool hlp_dash_now(int64_t *unix_s, int *tz_min)
{
    if (!has_clock || clock_dateless) return false;
    *unix_s = clock_unix + (int64_t)lv_tick_elaps(clock_tick) / 1000;
    *tz_min = clock_tz;
    return true;
}

void hlp_dash_set_clock_hook(void (*cb)(int64_t, int, int)) { clock_hook = cb; }

void hlp_dash_init(hlp_tx_cb_t tx, void *user)
{
    tx_cb = tx;
    tx_user = user;
    hlp_rx_init(&rx, on_line, NULL);
    cur_sess = -1;
    have_ts = false;
    has_clock = false;
    clock_dateless = false;
    clock_src = UI_TSRC_NONE;
    have_state = false;
    gps_level = -1;
    signal_ok = true;                                /* de set_signal(false) ben duoi chay that */
    set_signal(false);
    if (!watch_tmr) watch_tmr = lv_timer_create(watch_cb, 500, NULL);
}

/* 07/12: fw = phien ban that (version.txt, main/CMakeLists them EVHUD_FW_VER), man 480x320; xin them `lan` (chi dan lan,
 * opt-in) va `min` (toc do toi thieu) - doi chieu ma nguon Waze Mod (morphe-patches HlpProtocol.SUPPORTED_FIELDS). */
#ifndef EVHUD_FW_VER
#define EVHUD_FW_VER "pc"
#endif
#define DEV_LINE "{\"v\":1,\"t\":\"dev\",\"name\":\"EVCarHUD\",\"fw\":\"" EVHUD_FW_VER "\",\"proto\":[1],"\
              "\"disp\":{\"w\":480,\"h\":320,\"color\":1},"\
              "\"can\":[\"speed\",\"limit\",\"turn\",\"lanes\",\"street\",\"eta\",\"avgzone\",\"alerts\"],"\
              "\"want\":{\"rate\":4,\"fields\":[\"nav\",\"spd\",\"lim\",\"min\",\"over\",\"trn\",\"trn2\",\"dst\","\
              "\"exit\",\"lan\",\"st\",\"st2\",\"eta\",\"rmin\",\"rm\",\"rkm\",\"avg\",\"avgL\",\"avgR\",\"avgP\","\
              "\"alr\",\"alrD\",\"alrV\",\"alrS\",\"alrM\",\"alrs\"]},\"transport\":\"ble\"}"

const char *hlp_dev_line(void) { return DEV_LINE; }

void hlp_dash_on_connect(void)
{
    hold_st2[0] = 0;
    waze_seen = false;
    ui_set_phone(true);
    hlp_rx_init(&rx, on_line, NULL);                 /* bo dong dang do tu ket noi truoc */
    have_ts = false;
    have_state = false;                              /* ket noi moi: GPS vang cho den khi co tin `s` dau tien */
    /* Xin day du truong, ke ca `alrs` (opt-in). Ket thuc bang LF do transport them. */
    send_line(DEV_LINE);
}

void hlp_dash_on_disconnect(void)
{
    ui_set_lanes(NULL, NULL, 0);
    ui_set_min_speed(0);
    ui_set_phone(false);
    set_signal(false);
}

void hlp_dash_feed(const uint8_t *data, size_t len)
{
    uint32_t ov = rx.oversized;
    hlp_rx_feed(&rx, data, len);
    if (rx.oversized != ov && rx.oversized <= 5) DLOG("bo dong qua dai #%u (> %d byte)", (unsigned)rx.oversized, HLP_MAX_FRAME);
}

void hlp_dash_external(bool on)
{
    ext_on = on;
    if (on) {
        ui_set_phone(true);
        last_rx_tick = lv_tick_get();
        set_signal(true);
    } else {
        hlp_dash_on_disconnect();
    }
}

void hlp_dash_external_touch(void) { last_rx_tick = lv_tick_get(); }

/* App GOFA chi gui gio dia phuong (gio, phut, giay), khong co ngay. Da co ngay (RTC / NTP / Waze): giu ngay, chon ngay
 * gan nhat de qua nua dem khong nhay sai 1 ngay. Chua co ngay: chi hien gio, khong doan ngay. */
void hlp_dash_set_local_time(int h, int m, int sec)
{
    if (clock_src > UI_TSRC_PHONE) return;                         /* da co gio NTP: chinh xac hon */
    int tz = has_clock ? clock_tz : 7 * 60;                        /* Viet Nam UTC+7 */
    if (!has_clock || clock_dateless) {
        has_clock = true;
        clock_dateless = true;
        clock_tz = tz;
        clock_unix = (int64_t)h * 3600 + m * 60 + sec - (int64_t)tz * 60;
        clock_tick = lv_tick_get();
        clock_src = UI_TSRC_PHONE;
        shown_minute = -1;
        ui_set_time_source(UI_TSRC_PHONE);
        watch_cb(NULL);
        return;
    }
    int64_t now = clock_unix + (int64_t)lv_tick_elaps(clock_tick) / 1000 + (int64_t)tz * 60;
    int64_t t = now / 86400 * 86400 + h * 3600 + m * 60 + sec;
    if (t - now > 43200) t -= 86400;
    else if (now - t > 43200) t += 86400;
    hlp_dash_set_clock(t - (int64_t)tz * 60, tz, UI_TSRC_PHONE);
}
