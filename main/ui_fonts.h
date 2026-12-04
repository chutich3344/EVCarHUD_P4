/* Font cho giao dien the (sinh bang tools/fonts/gen_fonts.sh): Inter va JetBrains Mono, day du chu Viet tru so to. */
#ifndef UI_FONTS_H
#define UI_FONTS_H
#include "dashboard.h"
extern const lv_font_t ui_font_cap12;    /* Inter Bold 12: chu nho tren the (TOC DO, Tiep theo) */
extern const lv_font_t ui_font_sm12;     /* Inter Medium 12: chu phu (Gioi han, ten bien, Tiep theo) */
extern const lv_font_t ui_font_txt14;    /* Inter SemiBold 14: kieu re, ten bien bao */
extern const lv_font_t ui_font_txt16;    /* Inter Bold 16: ten duong, ten canh bao, gio den */
extern const lv_font_t ui_font_mono14;   /* JetBrains Mono Bold 14: khoang cach canh bao, quang duong con lai */
extern const lv_font_t ui_font_dist24;   /* JetBrains Mono Bold 24, chi ASCII: khoang cach re */
/* giao dien A (dan duong) + C (chay thuong) */
extern const lv_font_t ui_font_logo34;   /* Inter ExtraBold 34, chi chu "EVCarHUD": man khoi dong */
extern const lv_font_t ui_font_unit22;   /* Inter Bold 22, chi ASCII: don vi m / km, so loi ra vong xuyen */
/* ban P4 3.5" (480x320) */
extern const lv_font_t ui_font_sign64;   /* Inter Bold 64, chu so va "-": so trong bien gioi han to */
extern const lv_font_t ui_font_num40;    /* Inter Bold 40, chu so "," "%": khoang cach canh bao, am luong */
extern const lv_font_t ui_font_clk18;    /* Inter SemiBold 18, chu so ":": gio tren thanh tren */
extern const lv_font_t ui_font_clock120; /* Inter Bold 120, chu so ":": dong ho so man cho */
extern const lv_font_t ui_font_txt20;    /* Inter Bold 20, day du chu Viet: ten duong, ten canh bao */
extern const lv_font_t ui_font_txt26;    /* Inter Bold 26, day du chu Viet: man cho kieu lich (thu, am lich, nhiet do) */
/* Inter ExtraBold (800), chi chu so va "-": bo cuc chot 02/11 (toc do + bien gioi han chia doi) */
extern const lv_font_t ui_font_d190, ui_font_d150, ui_font_d120, ui_font_d104, ui_font_d96;   /* so toc do */
extern const lv_font_t ui_font_r76, ui_font_r50, ui_font_r44, ui_font_r36;       /* so trong bien gioi han */
extern const lv_font_t ui_font_dist26;   /* Inter ExtraBold 26: khoang cach "250 m", "1,2 km" tren dai */
extern const lv_font_t ui_font_dist30;   /* Inter ExtraBold 30: khoang cach tren dai canh bao */
extern const lv_font_t ui_font_r92;      /* man Toc do khong co dai: so trong bien 202 px */
extern const lv_font_t ui_font_warn64, ui_font_warn40;   /* Inter 900/800 "PHANH!" + "12 m · 1,4 s": canh bao vat can khan cap */
#endif
