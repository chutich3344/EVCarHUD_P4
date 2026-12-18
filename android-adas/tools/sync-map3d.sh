#!/usr/bin/env bash
# Chep ban do 3D (repo chutich3344/evcarhud-3d-map, thu muc www/) vao assets LANE.
# Dung: android-adas/tools/sync-map3d.sh [nhanh-hoac-commit]   (mac dinh: main)
# Ghi commit da chep vao assets/map3d/VERSION de biet LANE dang dung ban nao. Issue #33.
set -euo pipefail
REF="${1:-main}"
HERE="$(cd "$(dirname "$0")/.." && pwd)"
DST="$HERE/app/src/main/assets/map3d"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
git clone -q https://github.com/chutich3344/evcarhud-3d-map "$TMP/m"
git -C "$TMP/m" checkout -q "$REF"
test -f "$TMP/m/www/lib/maplibre-gl.js" || { echo "Ban do chua co www/lib (che do nhung) o $REF" >&2; exit 1; }
grep -q "window.LANE" "$TMP/m/www/index.html" || { echo "index.html o $REF chua co che do nhung window.LANE" >&2; exit 1; }
rm -rf "$DST"; mkdir -p "$DST/lib"
cp "$TMP/m/www/index.html" "$DST/"
cp "$TMP/m/www/lib/"* "$DST/lib/"
git -C "$TMP/m" rev-parse --short HEAD > "$DST/VERSION"
echo "Da chep evcarhud-3d-map $(cat "$DST/VERSION") vao $DST"
