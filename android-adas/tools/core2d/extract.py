#!/usr/bin/env python3
"""Benchmark LANE: chay openpilot (5 Hz, cap khung 200 ms) + YOLOX xe-coco toan khung (4 Hz, giong VehDet)
tren video 70mai 2880x1620, thu nho ve 1280x720 nhu luong app nhan. Ghi JSON tung buoc de harness Kotlin dung lai.
"""
import sys, json, subprocess, time, math
import numpy as np, cv2, onnxruntime as ort
sys.path.insert(0, '/tmp/claude-0/bench/tools')
from run_op import (Fisheye, build_maps, pack_yuv, Model, rot_from_euler, view_from_device, med_K, sbig_K,
                    MED_W, MED_H, X_IDXS, parse_mdn)

vid, outp = sys.argv[1], sys.argv[2]
W, H = 1280, 720
F = 561.0
PITCH, YAW = -0.22, 0.0
FPS = 20
cam = Fisheye(W, H, F)
dfc = rot_from_euler([0.0, PITCH, YAW])
mxY, myY = build_maps(cam, dfc, med_K, MED_W, MED_H)
mxU, myU = build_maps(cam, dfc, med_K, MED_W // 2, MED_H // 2, scale=2.0)
bxY, byY = build_maps(cam, dfc, sbig_K, MED_W, MED_H)
bxU, byU = build_maps(cam, dfc, sbig_K, MED_W // 2, MED_H // 2, scale=2.0)

vis = Model('/tmp/claude-0/bench/driving_vision.onnx')
pol = Model('/tmp/claude-0/bench/driving_policy.onnx')
NF = pol.inputs['features_buffer'][0][1]
so = ort.SessionOptions(); so.intra_op_num_threads = 2
yolo = ort.InferenceSession('/tmp/claude-0/bench/xe-coco.onnx', so, providers=['CPUExecutionProvider'])
IW, IH = 640, 224
CLS = [0, 1, 2, 3, 5, 7]

def proj_vp():
    v = cam.project((view_from_device @ dfc @ np.array([1000., 0, 0]))[None])[0]
    return v

VP = proj_vp()
TOP = (VP[1] - 0.06 * W) / H   # giong AdasService: mep tren dai quet

def yolo_run(bgr):
    sc = W / IW; bandH = IH * sc
    y0 = min(max(0.0, TOP * H), max(0.0, H - bandH))
    band = bgr[int(y0):int(y0 + bandH)]
    if band.shape[0] < bandH:
        band = np.pad(band, ((0, int(bandH) - band.shape[0]), (0, 0), (0, 0)), constant_values=114)
    im = cv2.resize(band, (IW, IH), interpolation=cv2.INTER_NEAREST).astype(np.float32)
    x = im.transpose(2, 0, 1)[None]   # BGR 0..255 (YOLOX)
    out = yolo.run(None, {'images': x})[0][0]
    cand = []
    a = 0
    for st in (8, 16, 32):
        nx, ny = IW // st, IH // st
        n = nx * ny
        blk = out[a:a + n]; a += n
        gy, gx = np.divmod(np.arange(n), nx)
        obj = blk[:, 4]
        sc_c = obj[:, None] * blk[:, 5 + np.array(CLS)]
        best = sc_c.argmax(1); bs = sc_c.max(1)
        m = bs >= 0.2
        for i in np.nonzero(m)[0]:
            cx = (blk[i, 0] + gx[i]) * st; cy = (blk[i, 1] + gy[i]) * st
            bw = math.exp(blk[i, 2]) * st; bh = math.exp(blk[i, 3]) * st
            cand.append([(cx - bw / 2) * sc / W, (y0 + (cy - bh / 2) * sc) / H, (cx + bw / 2) * sc / W,
                         (y0 + (cy + bh / 2) * sc) / H, float(bs[i]), CLS[best[i]]])
    cand.sort(key=lambda c: -c[4])
    keep = []
    def iou(p, q):
        ix = max(0, min(p[2], q[2]) - max(p[0], q[0])); iy = max(0, min(p[3], q[3]) - max(p[1], q[1]))
        i = ix * iy; u = (p[2] - p[0]) * (p[3] - p[1]) + (q[2] - q[0]) * (q[3] - q[1]) - i
        return i / u if u > 0 else 0
    for c in cand:
        if c[2] - c[0] < 0.75 and all(iou(k, c) <= 0.5 for k in keep): keep.append(c)
    return [[round(v, 4) for v in k[:5]] + [k[5]] for k in keep[:24]]

def r3(a): return [round(float(x), 3) for x in a]

cmd = ['ffmpeg', '-v', 'error', '-i', vid, '-vf', f'fps={FPS},scale={W}:{H}', '-f', 'rawvideo', '-pix_fmt', 'bgr24', '-']
dec = subprocess.Popen(cmd, stdout=subprocess.PIPE, bufsize=W * H * 3 * 4)
hm, hb = [], []
feat_q = np.zeros((NF * 4, 512), np.float32)
steps = []
n = 0; t0 = time.time()
while True:
    buf = dec.stdout.read(W * H * 3)
    if len(buf) < W * H * 3: break
    fr = np.frombuffer(buf, np.uint8).reshape(H, W, 3)
    t = n / FPS; n += 1
    rec = None
    if n % 4 == 1:   # 5 Hz: nan khung vao lich su (khung op)
        yuv = cv2.cvtColor(fr, cv2.COLOR_BGR2YUV)
        Yf, Uf, Vf = yuv[..., 0], yuv[..., 1], yuv[..., 2]
        def warp(mx, my, mux, muy):
            return (cv2.remap(Yf, mx, my, cv2.INTER_NEAREST, borderValue=0),
                    cv2.remap(Uf, mux, muy, cv2.INTER_NEAREST, borderValue=128),
                    cv2.remap(Vf, mux, muy, cv2.INTER_NEAREST, borderValue=128))
        hm.append(pack_yuv(*warp(mxY, myY, mxU, myU))); hb.append(pack_yuv(*warp(bxY, byY, bxU, byU)))
        hm = hm[-2:]; hb = hb[-2:]
        if len(hm) == 2:
            img = np.concatenate([hm[0], hm[1]], 0)[None]; big = np.concatenate([hb[0], hb[1]], 0)[None]
            raw = vis.run({'img': img, 'big_img': big})
            ll = raw['lane_lines'].reshape(-1); le = raw['road_edges'].reshape(-1); ld = raw['lead'].reshape(-1)
            lane = ll[:264].reshape(4, 33, 2); lstd = np.exp(ll[264:528]).reshape(4, 33, 2)
            edge = le[:132].reshape(2, 33, 2); estd = np.exp(le[132:264]).reshape(2, 33, 2)
            lead = ld[:72].reshape(3, 6, 4); leadstd = np.exp(ld[72:144]).reshape(3, 6, 4)
            lprob = 1 / (1 + np.exp(-raw['lane_lines_prob'][0][1::2]))
            leadp = 1 / (1 + np.exp(-raw['lead_prob'][0]))
            pose = raw['pose'].reshape(-1)[:6]
            dp = raw['desire_pred'][0].reshape(4, 8)[0]; dp = np.exp(dp - dp.max()); dp /= dp.sum()
            feat_q[:-1] = feat_q[1:]; feat_q[-1] = raw['hidden_state'][0]
            plan = None
            if n > NF * 4 * 4:
                idx = np.arange(-1, -feat_q.shape[0] - 1, -4)[::-1]
                po = pol.run({'features_buffer': feat_q[idx][None], 'desire_pulse': np.zeros((1, NF, 8), np.float32),
                              'traffic_convention': np.array([[1., 0.]], np.float32)})
                pr = po['plan'].reshape(1, -1)
                pl = parse_mdn(pr, 0, 0, (33, 15))
                plan = [r3(pl[:, 0]), r3(pl[:, 1]), r3(pl[:, 2])]
            rec = dict(t=round(t, 3), op=dict(
                laneY=[r3(lane[i, :, 0]) for i in range(4)], laneZ=[r3(lane[i, :, 1]) for i in range(4)],
                laneStd=[r3(lstd[i, :, 0]) for i in range(4)], laneProb=r3(lprob),
                edgeY=[r3(edge[i, :, 0]) for i in range(2)], edgeZ=[r3(edge[i, :, 1]) for i in range(2)],
                edgeStd=[r3(estd[i, :, 0]) for i in range(2)],
                leadProb=round(float(leadp[0]), 3), leadX=round(float(lead[0, 0, 0]), 2), leadY=round(float(lead[0, 0, 1]), 2),
                leadV=round(float(lead[0, 0, 2]), 2), leadXStd=round(float(leadstd[0, 0, 0]), 2),
                poseVx=round(float(pose[0]), 2), poseVy=round(float(pose[1]), 3), poseRz=round(float(pose[5]), 4),
                desireL=round(float(dp[3]), 3), desireR=round(float(dp[4]), 3), plan=plan))
    if n % 5 == 1:   # 4 Hz: YOLO toan khung
        d = yolo_run(fr)
        if rec is None: rec = dict(t=round(t, 3))
        rec['det'] = d
    if rec: steps.append(rec)
    if n % 400 == 0: print(vid, n, f'{n/(time.time()-t0):.1f} fps', file=sys.stderr, flush=True)
dec.kill()
json.dump(dict(video=vid, w=W, h=H, f=F, pitch=PITCH, yaw=YAW, camH=1.22, vp=r3(VP), steps=steps), open(outp, 'w'))
print('xong', vid, n, file=sys.stderr)
