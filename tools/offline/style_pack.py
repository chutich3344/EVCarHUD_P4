#!/usr/bin/env python3
"""Tai kieu ban do liberty (OpenFreeMap) + sprite + font (dai ky tu Latin/Viet) thanh style-pack.zip cho che do offline.
Cau truc zip: style.json (giu nguyen URL goc, app chan va tra tu goi), sprites/<duong dan goc>, fonts/<fontstack>/<range>.pbf"""
import json, sys, urllib.request, urllib.parse, zipfile

ST = "https://tiles.openfreemap.org/styles/liberty"
UA = {"User-Agent": "EVCarHUD-offline-builder"}


def get(u):
    with urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=60) as r:
        return r.read()


def main(out):
    st = json.loads(get(ST))
    z = zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED)
    z.writestr("style.json", json.dumps(st))
    sp = st["sprite"] if isinstance(st["sprite"], str) else st["sprite"][0]["url"]
    for suf in ("", "@2x"):
        for ext in (".json", ".png"):
            u = sp + suf + ext
            z.writestr("sprites/" + urllib.parse.urlparse(u).path.lstrip("/"), get(u))
    stacks = set()
    for l in st["layers"]:
        f = (l.get("layout") or {}).get("text-font")
        if isinstance(f, list) and all(isinstance(x, str) for x in f):
            stacks.add(",".join(f))
    if not stacks:
        stacks = {"Noto Sans Regular", "Noto Sans Bold", "Noto Sans Italic"}
    n = 0
    for fs in sorted(stacks):
        for a in list(range(0, 8448, 256)) + [8448, 8704, 9472, 9728, 12288, 65280]:
            rg = f"{a}-{a + 255}"
            u = st["glyphs"].replace("{fontstack}", urllib.parse.quote(fs)).replace("{range}", rg)
            try:
                z.writestr(f"fonts/{fs}/{rg}.pbf", get(u)); n += 1
            except Exception as e:
                print("skip", u, e)
    z.close()
    print("fonts", n, "stacks", sorted(stacks), "sprite", sp, "glyphs", st["glyphs"])


main(sys.argv[1])
