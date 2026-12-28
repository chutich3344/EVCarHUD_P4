#!/usr/bin/env bash
# Sinh font LVGL (Inter, giay phep OFL) vao main/ui_font_*.c. Can Node.js: bash tools/fonts/gen_fonts.sh
set -euo pipefail
cd "$(dirname "$0")"
[ -d node_modules/lv_font_conv ] || npm i --no-save lv_font_conv @fontsource/inter@5.0.18
F=${FONT_DIR:-node_modules/@fontsource}
OUT=../../main
LATIN="0x20-0x7E,0xA0-0xFF,0x2013-0x2014,0x2022,0x2026,0x203A"
VIET="0x102-0x103,0x110-0x111,0x128-0x129,0x168-0x169,0x1A0-0x1A1,0x1AF-0x1B0,0x1EA0-0x1EF9"
gen() {  # ten co do_dam bo_ky_tu
  local name=$1 size=$2 w=$3 set=$4 args=() L=$F/inter/files/inter-latin-$3-normal.woff V=$F/inter/files/inter-vietnamese-$3-normal.woff
  case $set in
    full)   args=(--font $L -r $LATIN --font $V -r $VIET) ;;
    digits) args=(--font $L -r 0x30-0x39,0x2D,0x20) ;;
    num)    args=(--font $L -r 0x30-0x39,0x2D,0x20,0x2C) ;;
    numpct) args=(--font $L -r 0x30-0x39,0x2D,0x20,0x2C,0x25) ;;
    clock)  args=(--font $L -r 0x30-0x39,0x2D,0x20,0x3A) ;;
  esac
  npx lv_font_conv --bpp 4 --size $size --format lvgl --no-compress --lv-include lvgl.h \
      --lv-font-name $name "${args[@]}" -o $OUT/$name.c
  echo "$name.c"
}
# chu (3,16" 820x320 ~ 278 dpi: chu nho hon 16 px gan nhu khong doc duoc tren xe)
gen ui_font_txt16   16 700 full
gen ui_font_txt20   20 700 full
gen ui_font_txt26   26 700 full
# so toc do
gen ui_font_d190    190 800 digits
gen ui_font_d150    150 800 digits
gen ui_font_d120    120 800 digits
# so trong bien gioi han
gen ui_font_r92     92 800 digits
gen ui_font_r76     76 800 digits
gen ui_font_r50     50 800 digits
gen ui_font_r44     44 800 digits
# khoang cach (co dau phay)
gen ui_font_num76   76 800 num
gen ui_font_num54   54 800 num
gen ui_font_num40   40 700 numpct
# dong ho
gen ui_font_clk160  160 800 clock
gen ui_font_clk84   84 800 clock
gen ui_font_clk26   26 700 clock
