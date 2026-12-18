#!/usr/bin/env python3
"""Ve video so sanh V156 (cu) | CORE 2D (moi) tu JSON benchmark + ket qua harness Kotlin, va tinh so lieu."""
import sys, json, subprocess, math
import numpy as np, cv2
sys.path.insert(0, '/tmp/claude-0/bench/tools')
from run_op import Fisheye, rot_from_euler, view_from_device, X_IDXS

vid, js, res, out = sys.argv[1:5]
start = float(sys.argv[5]) if len(sys.argv) > 5 else 0.0
dur = float(sys.argv[6]) if len(sys.argv) > 6 else 0.0
d = json.load(open(js))
W, H, F = d['w'], d['h'], d['f']
cam = Fisheye(W, H, F)
dfc = rot_from_euler([0.0, d['pitch'], d['yaw']])
CAMH = 1.22

ops = [(s['t'], s['op']) for s in d['steps'] if 'op' in s]
R = []
for ln in open(res):
    p = ln.split()
    r = dict(t=float(p[1]), v=float(p[2]), oL=None if p[3] == '-' else float(p[3]), oLv=int(p[4]),
             nL=None if p[6] == '-' else float(p[6]), src=p[7], lid=int(p[8]), nLv=int(p[9]), ttc=None if p[10] == '-' else float(p[10]),
             cut=int(p[11]), cross=int(p[12]), laneMax=[float(x) for x in p[13].split(',')], edgeMax=[float(x) for x in p[14].split(',')],
             pathMax=float(p[15]), junc=int(p[16]), dp=float(p[17]), planY=[float(x) for x in p[18].split(',')],
             planX=[float(x) for x in p[19].split(',')], ev=p[20], trk=[])
    for q in p[22:]:
        a = q.split(','); r['trk'].append(dict(id=int(a[0]), cls=int(a[1]), role=int(a[2]), box=[float(x) for x in a[3:7]],
                                             X=float(a[7]), Y=float(a[8]), vX=float(a[9]), vY=float(a[10]), inp=int(a[11])))
    R.append(r)
opd = {round(t, 3): o for t, o in ops}

def proj(xyz, dp=0.0):
    p = cam.project((np.asarray(xyz, float) @ dfc.T) @ view_from_device.T)
    return p

def poly(img, xs, ys, zs, col, th, upto=80.0, sc=1.0):
    m = (xs <= upto) & (np.arctan2(np.abs(ys), xs) < 0.95)
    if m.sum() < 2: return
    pts = (proj(np.stack([xs[m], ys[m], zs[m]], -1)) * sc).astype(np.int32)
    cv2.polylines(img, [pts], False, col, th, cv2.LINE_AA)

def path(img, px, py, pz, col, upto, sc=1.0):
    ov = img.copy(); mask = np.zeros(img.shape[:2], np.float32)
    for k in range(len(px) - 1):
        if px[k] < 1 or px[k + 1] > min(120, upto): continue
        q = proj(np.array([[px[k], py[k] - 0.9, pz[k] + CAMH], [px[k], py[k] + 0.9, pz[k] + CAMH],
                           [px[k + 1], py[k + 1] + 0.9, pz[k + 1] + CAMH], [px[k + 1], py[k + 1] - 0.9, pz[k + 1] + CAMH]])) * sc
        q = q.astype(np.int32)
        cv2.fillPoly(ov, [q], col)
        cv2.fillPoly(mask, [q], float(0.55 * (1 - min(1, px[k] / 90))))
    m = mask[..., None]
    img[:] = (ov * m + img * (1 - m)).astype(np.uint8)

LV = {0: (90, 200, 60), 1: (40, 200, 245), 2: (60, 60, 240), 3: (60, 60, 240)}
KIND = {0: 'nguoi', 1: 'xe dap', 2: 'o to', 3: 'xe may', 5: 'xe buyt', 7: 'xe tai'}
FONT = cv2.FONT_HERSHEY_SIMPLEX

def bar(img, txt, col=(255, 255, 255)):
    cv2.rectangle(img, (0, 0), (img.shape[1], 34), (20, 20, 20), -1)
    cv2.putText(img, txt, (8, 24), FONT, 0.62, col, 2, cv2.LINE_AA)

def draw_old(img, o, r, sc):
    # V156: duong di tho, vach >= 15%, mep do luon ve, tam giac xe truoc openpilot, khong hop YOLO (70mai, 3D tat)
    if o.get('plan'):
        px, py, pz = (np.array(a) for a in o['plan'])
        path(img, px, py, pz, LV[r['oLv']], 120, sc)
    for i in range(4):
        pr = o['laneProb'][i]
        if pr < 0.15: continue
        g = int(150 + 105 * pr) if i in (1, 2) else int(160 * pr)
        poly(img, X_IDXS, np.array(o['laneY'][i]), np.array(o['laneZ'][i]), (g, g, g), 3 if i in (1, 2) else 2, sc=sc)
    for i in range(2): poly(img, X_IDXS, np.array(o['edgeY'][i]), np.array(o['edgeZ'][i]), (40, 40, 230), 2, sc=sc)
    if r['oL'] is not None:
        lx, ly = o['leadX'], o['leadY']
        zg = np.interp(lx, X_IDXS, (np.array(o['laneZ'][1]) + np.array(o['laneZ'][2])) / 2)
        c = proj([[lx, ly - 0.9, zg], [lx, ly + 0.9, zg]]) * sc
        cx, yb = (c[0, 0] + c[1, 0]) / 2, (c[0, 1] + c[1, 1]) / 2; w = max(8, abs(c[1, 0] - c[0, 0]) * 0.45)
        cv2.fillPoly(img, [np.array([[cx, yb - w * .9], [cx - w, yb + 2], [cx + w, yb + 2]], np.int32)], (235, 235, 235) if r['oLv'] == 0 else LV[r['oLv']], cv2.LINE_AA)
    t = f"V156 cu | {r['v']:.0f} km/h | xe truoc " + (f"{r['oL']:.0f} m" if r['oL'] is not None else "--") + f" | muc {r['oLv']}"
    bar(img, t, LV[r['oLv']] if r['oLv'] else (255, 255, 255))
    if r['oLv'] >= 3: banner(img, 'PHANH!', (40, 40, 220))

def banner(img, s, col):
    h, w = img.shape[:2]
    ov = img.copy(); cv2.rectangle(ov, (0, 0), (w, h), col, -1); cv2.addWeighted(ov, 0.35, img, 0.65, 0, img)
    cv2.putText(img, s, (w // 2 - 90, h // 2), FONT, 1.6, (255, 255, 255), 4, cv2.LINE_AA)

def draw_new(img, o, r, sc):
    boxes = [t for t in r['trk']]
    # mat na che: vach/duong khong ve xuyen qua xe (hop YOLO)
    clean = img.copy()
    if r['pathMax'] > 0:
        px = np.array(r['planX']); py = np.array(r['planY']); pz = np.array(o['plan'][2]) if o.get('plan') else np.zeros(33)
        upto = r['pathMax'] if r['nL'] is None else min(r['pathMax'], r['nL'])
        path(img, px, py, pz, LV[r['nLv']], upto, sc)
    for i in range(4):
        if r['laneMax'][i] <= 0: continue
        pr = o['laneProb'][i]; g = int(150 + 105 * pr) if i in (1, 2) else int(160 * pr)
        poly(img, X_IDXS, np.array(o['laneY'][i]), np.array(o['laneZ'][i]), (g, g, g), 3 if i in (1, 2) else 2, r['laneMax'][i], sc)
    for i in range(2):
        if r['edgeMax'][i] > 0: poly(img, X_IDXS, np.array(o['edgeY'][i]), np.array(o['edgeZ'][i]), (40, 40, 230), 2, r['edgeMax'][i], sc)
    for t in boxes:   # tra lai anh goc trong hop xe (vach nam duoi xe)
        x1, y1, x2, y2 = (int(t['box'][0] * W * sc), int(t['box'][1] * H * sc), int(t['box'][2] * W * sc), int(t['box'][3] * H * sc))
        x1, y1 = max(0, x1), max(0, y1)
        img[y1:y2, x1:x2] = clean[y1:y2, x1:x2]
    for t in boxes:
        x1, y1, x2, y2 = (int(t['box'][0] * W * sc), int(t['box'][1] * H * sc), int(t['box'][2] * W * sc), int(t['box'][3] * H * sc))
        role = t['role']
        if role == 1: col, th = LV[r['nLv']] if r['nLv'] else (90, 220, 90), 3
        elif role == 2: col, th = (0, 140, 255), 3
        elif role == 3: col, th = (230, 200, 40), 2
        elif role == 4: col, th = (160, 160, 160), 1
        else: col, th = (235, 235, 235), 1
        cv2.rectangle(img, (x1, y1), (x2, y2), col, th, cv2.LINE_AA)
        if role in (1, 2, 3) or (t['inp'] and t['X'] < 40):
            lab = f"{(r['nL'] if role == 1 and r['nL'] is not None else t['X']):.0f}m"
            if role == 2: lab = 'CHEN ' + lab
            if role == 3: lab = 'CAT NGANG'
            cv2.putText(img, lab, (x1, max(46, y1 - 5)), FONT, 0.5, col, 2, cv2.LINE_AA)
    src = {'F': 'op+yolo', 'O': 'openpilot', 'Y': 'yolo', '-': ''}[r['src']]
    t = f"CORE 2D moi | xe truoc " + (f"{r['nL']:.0f} m ({src})" if r['nL'] is not None else "--") + f" | muc {r['nLv']}"
    if r['junc']: t += ' | giao lo: an vach'
    bar(img, t, LV[r['nLv']] if r['nLv'] else (255, 255, 255))
    if r['cut'] >= 0:
        cv2.rectangle(img, (img.shape[1] // 2 - 120, 44), (img.shape[1] // 2 + 120, 80), (0, 140, 255), -1)
        cv2.putText(img, 'XE CHEN NGANG', (img.shape[1] // 2 - 105, 70), FONT, 0.75, (255, 255, 255), 2, cv2.LINE_AA)
    if r['nLv'] >= 3: banner(img, 'PHANH!', (40, 40, 220))

if out != '-':
    OW, OH = 960, 540; sc = OW / W
    cmd = ['ffmpeg', '-v', 'error', '-ss', str(start)] + (['-t', str(dur)] if dur else []) + ['-i', vid, '-vf', f'fps=20,scale={OW}:{OH}', '-f', 'rawvideo', '-pix_fmt', 'bgr24', '-']
    dec = subprocess.Popen(cmd, stdout=subprocess.PIPE, bufsize=OW * OH * 3 * 4)
    enc = subprocess.Popen(['ffmpeg', '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'bgr24', '-s', f'{OW}x{OH * 2}', '-r', '20', '-i', '-',
                            '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '27', '-pix_fmt', 'yuv420p', out], stdin=subprocess.PIPE)
    ri = 0; n = 0
    while True:
        b = dec.stdout.read(OW * OH * 3)
        if len(b) < OW * OH * 3: break
        t = start + n / 20; n += 1
        fr = np.frombuffer(b, np.uint8).reshape(OH, OW, 3)
        while ri + 1 < len(R) and R[ri + 1]['t'] <= t + 1e-6: ri += 1
        r = R[ri] if R and R[ri]['t'] <= t + 0.3 else None
        a = fr.copy(); bb = fr.copy()
        if r is not None and round(r['t'], 3) in opd:
            o = opd[round(r['t'], 3)]
            draw_old(a, o, r, sc); draw_new(bb, o, r, sc)
        cv2.putText(bb, f"{int(t//60):02d}:{t%60:04.1f}", (OW - 90, OH - 12), FONT, 0.55, (255, 255, 255), 1, cv2.LINE_AA)
        enc.stdin.write(np.vstack([a, bb]).tobytes())
    enc.stdin.close(); enc.wait(); dec.kill()

# ---- so lieu ----
def onsets(key, th, vmax=999):
    c = 0; prev = 0
    for r in R:
        on = r[key] >= th and r['v'] < vmax
        if on and not prev: c += 1
        prev = on
    return c
def flick(key):
    # so lan doi xe truoc: xuat hien/mat hoac nhay cu ly > max(5 m, 30 %) giua 2 buoc lien tiep
    c = 0
    for a, b in zip(R, R[1:]):
        x, y = a[key], b[key]
        if (x is None) != (y is None): c += 1
        elif x is not None and abs(x - y) > max(5, 0.3 * x): c += 1
    return c
def still_jit(key):
    v = [abs(a[key] - b[key]) for a, b in zip(R, R[1:]) if a['v'] < 3 and b['v'] < 3 and a[key] is not None and b[key] is not None]
    return round(float(np.mean(v)), 2) if v else None
m = dict(video=vid.split('/')[-1], buoc=len(R),
         xe_truoc_cu_nhay=flick('oL'), xe_truoc_moi_nhay=flick('nL'),
         dung_yen_rung_cu_m=still_jit('oL'), dung_yen_rung_moi_m=still_jit('nL'),
         vang_cu=onsets('oLv', 1), vang_moi=onsets('nLv', 1), vang_cu_duoi25=onsets('oLv', 1, 25), vang_moi_duoi25=onsets('nLv', 1, 25),
         do_cu=onsets('oLv', 2), do_moi=onsets('nLv', 2), phanh_cu=onsets('oLv', 3), phanh_moi=onsets('nLv', 3),
         chen_ngang=sum(1 for r in R if 'chen-ngang' in r['ev']), giao_lo_an_vach=sum(r['junc'] for r in R),
         duong_di_an=sum(1 for r in R if r['pathMax'] == 0), xe_truoc_yolo=sum(1 for r in R if r['src'] == 'Y'),
         xe_truoc_khop=sum(1 for r in R if r['src'] == 'F'), dPitch=R[-1]['dp'] if R else 0)
print(json.dumps(m, ensure_ascii=False))
def toggles(f):
    c=0
    for a,b in zip(R,R[1:]):
        if f(a)!=f(b): c+=1
    return c
print(json.dumps(dict(duong_di_chop_tat=toggles(lambda r: r['pathMax']>0), vach_trai_chop_tat=toggles(lambda r: r['laneMax'][1]>0))))
