#!/usr/bin/env bash
# Quay tung trang giao dien thanh anh dong: bash tools/pc_preview/film.sh -> out/film/*.webp (can python3 + Pillow)
set -euo pipefail
cd "$(dirname "$0")"
NO_RUN=1 bash build.sh
M=../../main; mkdir -p out/film; rm -f out/film/*
cc -O1 -Wall -Wextra -DXADAS_NO_BLE -DLV_CONF_INCLUDE_SIMPLE -I. -Ilvgl -I$M $M/{dashboard,dashboard_hlp,hlp,gofa,xadas,demo,ota_ui,dashboard_signs,lunar,ui_logo}.c $M/ui_font_*.c film.c build/*.o -lm -o build/film
./build/film out/film
python3 film.py
rm -f out/film/*.raw
