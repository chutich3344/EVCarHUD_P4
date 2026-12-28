#!/usr/bin/env python3
"""Doi out/film/*.raw (RGB565, 25 hinh/giay) thanh anh dong WebP lap mai + anh tinh. Trang co ca Dem va Ngay: Dem o tren, Ngay o duoi."""
import glob, os
from concurrent.futures import ProcessPoolExecutor
from PIL import Image
W, H, GAP, N = 820, 320, 16, 820 * 320 * 2
D = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'out', 'film')

def conv(b):
    two = os.path.exists(f'{b}_dem.raw')
    src = [open(p, 'rb').read() for p in ([f'{b}_dem.raw', f'{b}_ngay.raw'] if two else [f'{b}.raw'])]
    frames, dur, last = [], [], None
    for i in range(0, len(src[0]), N):
        f = [s[i:i + N] for s in src]
        if f == last: dur[-1] += 40; continue
        last = f
        im = Image.new('RGB', (W, H * len(f) + GAP * (len(f) - 1)), (0x5B, 0x63, 0x70))
        for k, x in enumerate(f): im.paste(Image.frombytes('RGB', (W, H), x, 'raw', 'BGR;16'), (0, k * (H + GAP)))
        frames.append(im); dur.append(40)
    dur[-1] += 1200                                       # dung lai o khung cuoi truoc khi lap
    frames[0].save(b + '.webp', save_all=True, append_images=frames[1:], duration=dur, loop=0, quality=90, method=4)
    n = os.path.basename(b)[:2]                           # anh tinh: khung cuoi; trang canh bao do thi lay luc dang do
    frames[len(frames) * 3 // 4 if n in ('08', '13') else -1].save(b + '.png', optimize=True)
    return f'{os.path.basename(b)}: {len(frames)} hinh, {sum(dur)/1000:.1f}s, {os.path.getsize(b + ".webp")//1024} KB'

if __name__ == '__main__':
    names = sorted({p[:-4].removesuffix('_dem').removesuffix('_ngay') for p in glob.glob(D + '/*.raw')})
    with ProcessPoolExecutor() as ex:
        for r in ex.map(conv, names): print(r)
