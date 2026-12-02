/* Am lich Viet Nam theo thuat toan cua Ho Ngoc Duc (https://www.informatik.uni-leipzig.de/~duc/amlich/), mui gio +7. */
#include "lunar.h"
#include <math.h>
#include <stdio.h>

#define TZ 7.0
#define PI 3.14159265358979323846

static long jd_from_date(int dd, int mm, int yy)
{
    long a = (14 - mm) / 12, y = yy + 4800 - a, m = mm + 12 * a - 3;
    long jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045;
    if (jd < 2299161) jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083;
    return jd;
}

static long new_moon_day(long k)
{
    double T = k / 1236.85, T2 = T * T, T3 = T2 * T, dr = PI / 180;
    double Jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * T2 - 0.000000155 * T3;
    Jd1 += 0.00033 * sin((166.56 + 132.87 * T - 0.009173 * T2) * dr);
    double M = 359.2242 + 29.10535608 * k - 0.0000333 * T2 - 0.00000347 * T3;
    double Mpr = 306.0253 + 385.81691806 * k + 0.0107306 * T2 + 0.00001236 * T3;
    double F = 21.2964 + 390.67050646 * k - 0.0016528 * T2 - 0.00000239 * T3;
    double C1 = (0.1734 - 0.000393 * T) * sin(M * dr) + 0.0021 * sin(2 * dr * M);
    C1 = C1 - 0.4068 * sin(Mpr * dr) + 0.0161 * sin(dr * 2 * Mpr);
    C1 = C1 - 0.0004 * sin(dr * 3 * Mpr);
    C1 = C1 + 0.0104 * sin(dr * 2 * F) - 0.0051 * sin(dr * (M + Mpr));
    C1 = C1 - 0.0074 * sin(dr * (M - Mpr)) + 0.0004 * sin(dr * (2 * F + M));
    C1 = C1 - 0.0004 * sin(dr * (2 * F - M)) - 0.0006 * sin(dr * (2 * F + Mpr));
    C1 = C1 + 0.0010 * sin(dr * (2 * F - Mpr)) + 0.0005 * sin(dr * (2 * Mpr + M));
    double deltat = T < -11 ? 0.001 + 0.000839 * T + 0.0002261 * T2 - 0.00000845 * T3 - 0.000000081 * T * T3
                            : -0.000278 + 0.000265 * T + 0.000262 * T2;
    double JdNew = Jd1 + C1 - deltat;
    return (long)floor(JdNew + 0.5 + TZ / 24);
}

static int sun_longitude(long jdn)
{
    double T = (jdn - 2451545.5 - TZ / 24) / 36525, T2 = T * T, dr = PI / 180;
    double M = 357.52910 + 35999.05030 * T - 0.0001559 * T2 - 0.00000048 * T * T2;
    double L0 = 280.46645 + 36000.76983 * T + 0.0003032 * T2;
    double DL = (1.914600 - 0.004817 * T - 0.000014 * T2) * sin(dr * M);
    DL += (0.019993 - 0.000101 * T) * sin(dr * 2 * M) + 0.000290 * sin(dr * 3 * M);
    double L = (L0 + DL) * dr;
    L -= PI * 2 * floor(L / (PI * 2));
    return (int)floor(L / PI * 6);
}

static long lunar_month11(int yy)
{
    long off = jd_from_date(31, 12, yy) - 2415021;
    long k = (long)floor(off / 29.530588853);
    long nm = new_moon_day(k);
    if (sun_longitude(nm) >= 9) nm = new_moon_day(k - 1);
    return nm;
}

static int leap_month_offset(long a11)
{
    long k = (long)floor((a11 - 2415021.076998695) / 29.530588853 + 0.5);
    int last, i = 1, arc = sun_longitude(new_moon_day(k + i));
    do {
        last = arc;
        i++;
        arc = sun_longitude(new_moon_day(k + i));
    } while (arc != last && i < 14);
    return i - 1;
}

void lunar_from_solar(int dd, int mm, int yy, lunar_t *out)
{
    long dayNumber = jd_from_date(dd, mm, yy);
    long k = (long)floor((dayNumber - 2415021.076998695) / 29.530588853);
    long monthStart = new_moon_day(k + 1);
    if (monthStart > dayNumber) monthStart = new_moon_day(k);
    long a11 = lunar_month11(yy), b11 = a11;
    int lunarYear;
    if (a11 >= monthStart) {
        lunarYear = yy;
        a11 = lunar_month11(yy - 1);
    } else {
        lunarYear = yy + 1;
        b11 = lunar_month11(yy + 1);
    }
    int lunarDay = (int)(dayNumber - monthStart + 1);
    int diff = (int)floor((monthStart - a11) / 29.0);
    int lunarLeap = 0, lunarMonth = diff + 11;
    if (b11 - a11 > 365) {
        int leapMonthDiff = leap_month_offset(a11);
        if (diff >= leapMonthDiff) {
            lunarMonth = diff + 10;
            if (diff == leapMonthDiff) lunarLeap = 1;
        }
    }
    if (lunarMonth > 12) lunarMonth -= 12;
    if (lunarMonth >= 11 && diff < 4) lunarYear -= 1;
    out->day = lunarDay;
    out->month = lunarMonth;
    out->year = lunarYear;
    out->leap = lunarLeap;
}

void lunar_year_name(int y, char *buf, int cap)
{
    static const char *const CAN[10] = {"Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý"};
    static const char *const CHI[12] = {"Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi"};
    snprintf(buf, cap, "%s %s", CAN[(y + 6) % 10], CHI[(y + 8) % 12]);
}

/* mung 1 thang Gieng cua nam am lich ly: ngay soc ngay sau thang 11 (+1, +2 neu nam truoc co nhuan truoc thang Gieng) */
static long tet_jd(int ly)
{
    long a11 = lunar_month11(ly - 1), b11 = lunar_month11(ly);
    long k = (long)floor(0.5 + (a11 - 2415021.076998695) / 29.530588853);
    int off = 2;                                     /* thang 11 -> thang 12 -> thang Gieng */
    if (b11 - a11 > 365 && leap_month_offset(a11) <= 2) off = 3;   /* nhuan thang 11 hoac 12 */
    return new_moon_day(k + off);
}

int lunar_days_to_tet(int dd, int mm, int yy)
{
    lunar_t l;
    lunar_from_solar(dd, mm, yy, &l);
    long today = jd_from_date(dd, mm, yy);
    long t = tet_jd(l.year);
    if (t < today) t = tet_jd(l.year + 1);
    return (int)(t - today);
}

/* am lich -> duong lich (ngay Julius), thang thuong; nam nhuan chon thang thuong */
static long lunar_to_jd(int ld, int lm, int ly)
{
    long a11, b11;
    if (lm < 11) { a11 = lunar_month11(ly - 1); b11 = lunar_month11(ly); }
    else { a11 = lunar_month11(ly); b11 = lunar_month11(ly + 1); }
    long k = (long)floor(0.5 + (a11 - 2415021.076998695) / 29.530588853);
    int off = lm - 11;
    if (off < 0) off += 12;
    if (b11 - a11 > 365) {
        int lo = leap_month_offset(a11), lpm = lo - 2;
        if (lpm < 0) lpm += 12;
        if (off >= lo) off += 1;
        (void)lpm;
    }
    return new_moon_day(k + off) + ld - 1;
}

static void jd_to_date(long jd, int *dd, int *mm, int *yy)
{
    long a = jd + 32044, b = (4 * a + 3) / 146097, c = a - b * 146097 / 4;
    long d = (4 * c + 3) / 1461, e = c - 1461 * d / 4, m = (5 * e + 2) / 153;
    *dd = (int)(e - (153 * m + 2) / 5 + 1);
    *mm = (int)(m + 3 - 12 * (m / 10));
    *yy = (int)(b * 100 + d - 4800 + m / 10);
}

typedef struct { char cal; int d, m; const char *name; } holiday_t;
/* 03/12: le lon Viet Nam (ten ngan, vua o 150 px chu 14) */
static const holiday_t HOL[] = {
    {'S', 1, 1, "Tết Dương lịch"}, {'S', 14, 2, "Lễ Tình nhân"}, {'S', 8, 3, "Quốc tế Phụ nữ"},
    {'S', 30, 4, "Giải phóng 30/4"}, {'S', 1, 5, "Quốc tế Lao động"}, {'S', 1, 6, "Quốc tế Thiếu nhi"},
    {'S', 2, 9, "Quốc khánh 2/9"}, {'S', 20, 10, "Phụ nữ Việt Nam"}, {'S', 20, 11, "Nhà giáo Việt Nam"},
    {'S', 22, 12, "Ngày Quân đội"}, {'S', 25, 12, "Giáng sinh"},
    {'L', 1, 1, "Tết Nguyên đán"}, {'L', 15, 1, "Rằm tháng Giêng"}, {'L', 10, 3, "Giỗ Tổ Hùng Vương"},
    {'L', 5, 5, "Tết Đoan Ngọ"}, {'L', 15, 7, "Lễ Vu Lan"}, {'L', 15, 8, "Tết Trung thu"}, {'L', 23, 12, "Ông Công Ông Táo"},
};

int lunar_next_holiday(int dd, int mm, int yy, int within, const char **name)
{
    long today = jd_from_date(dd, mm, yy);
    lunar_t l;
    lunar_from_solar(dd, mm, yy, &l);
    long best = -1;
    const char *bn = NULL;
    for (unsigned i = 0; i < sizeof HOL / sizeof HOL[0]; i++) {
        const holiday_t *h = &HOL[i];
        for (int k = 0; k < 2; k++) {
            long j = h->cal == 'S' ? jd_from_date(h->d, h->m, yy + k) : lunar_to_jd(h->d, h->m, l.year + k);
            if (j < today) continue;
            if (best < 0 || j < best) { best = j; bn = h->name; }
            break;
        }
    }
    if (best < 0 || best - today > within) return -1;
    if (name) *name = bn;
    return (int)(best - today);
}

int lunar_solar_of(int ld, int lm, int ly, int *dd, int *mm)
{
    int y;
    jd_to_date(lunar_to_jd(ld, lm, ly), dd, mm, &y);
    return y;
}
