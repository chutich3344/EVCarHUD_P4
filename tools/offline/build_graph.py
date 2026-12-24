#!/usr/bin/env python3
"""
Tao do thi duong o to offline cho app EVCarHUD Nav tu file OSM .pbf (vd vietnam-latest.osm.pbf).

    python3 build_graph.py vietnam-latest.osm.pbf vn-graph.bin

Dinh dang (little endian), doc boi android-nav OfflineGraph.kt:
  header  : 'EVG1' u32 ver | nV nS nShape nNames nRestr nAdj | gLat0 gLon0 (1e-6 do) gStep (1e-6 do) gRows gCols nGridList
  V       : nV x (i32 lat, i32 lon)              (1e-6 do)
  vFirst  : (nV+1) x i32                          (CSR vao adj)
  adj     : nAdj x i32  = seg*2 + dir             (dir 0: a->b, 1: b->a; chi huong duoc di)
  S       : nS x 24 byte: i32 a, i32 b, i32 shapeOff, u16 shapeN, u8 speed, u8 cls, i32 lenDm, i32 name, u8 flags, u8 maxspeed, u16 pad
  shape   : nShape x (i32 lat, i32 lon)
  nameOff : (nNames+1) x i32 ; nameBlob utf8
  restr   : nRestr x (i32 via, i32 fromSeg, i32 toSeg, i32 only)   sap theo via
  gFirst  : (gRows*gCols+1) x i32 ; gList nGridList x i32 (seg)
flags: 1 vong xuyen, 2 mot chieu, 4 cao toc (motorway), 8 nhanh (link)
cls  : 0 duong nho, 1 duong lon (primary/secondary), 2 cao toc / quoc lo (motorway/trunk)
"""
import struct
import sys
from array import array

import osmium

CAR = {
    # highway: (toc do km/h, cls)
    "motorway": (90, 2), "trunk": (70, 2), "primary": (50, 1), "secondary": (42, 1), "tertiary": (35, 0),
    "unclassified": (30, 0), "residential": (25, 0), "living_street": (10, 0), "service": (15, 0),
    "motorway_link": (50, 2), "trunk_link": (40, 2), "primary_link": (35, 1), "secondary_link": (30, 1),
    "tertiary_link": (25, 0), "road": (20, 0),
}
NO = {"no", "private", "agricultural", "forestry", "delivery", "destination_only", "emergency"}
GSTEP = 10000  # o luoi 0.01 do (~1.1 km)


def maxspeed(v):
    d = ""
    for ch in v or "":
        if ch.isdigit():
            d += ch
        elif d:
            break
    try:
        n = int(d)
        return n if 5 <= n <= 150 else 0
    except ValueError:
        return 0


class H(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.ways = []          # (wid, nodeIds array, lats array, lons array, speed, cls, flags, ms, name, onewayDir)
        self.restr = []         # (fromWay, viaNode, toWay, only)

    def way(self, w):
        t = w.tags
        hw = t.get("highway")
        if hw not in CAR:
            return
        if hw == "service" and (t.get("service") in ("parking_aisle", "driveway", "drive-through", "emergency_access")
                                or not (t.get("name") or t.get("ref"))):
            return   # duong noi bo khong ten (bai xe, loi vao nha, khu cong nghiep...) bo cho goi nho
        if t.get("area") == "yes":
            return
        for k in ("access", "motor_vehicle", "motorcar", "vehicle"):
            if t.get(k) in NO:
                return
        speed, cls = CAR[hw]
        ms = maxspeed(t.get("maxspeed"))
        if ms:
            speed = max(5, min(int(ms * 0.9), 120))
        flags = 0
        ow = t.get("oneway")
        jn = t.get("junction")
        od = 0
        if ow in ("yes", "1", "true"):
            od = 1
        elif ow == "-1":
            od = -1
        elif ow is None and (jn in ("roundabout", "circular") or hw in ("motorway",)):
            od = 1
        if jn in ("roundabout", "circular"):
            flags |= 1
        if od:
            flags |= 2
        if hw == "motorway":
            flags |= 4
        if hw.endswith("_link"):
            flags |= 8
        name = t.get("name") or t.get("ref") or ""
        ids = array("q")
        la = array("i")
        lo = array("i")
        try:
            for n in w.nodes:
                ids.append(n.ref)
                la.append(int(round(n.lat * 1e6)))
                lo.append(int(round(n.lon * 1e6)))
        except osmium.InvalidLocationError:
            return
        if len(ids) < 2:
            return
        if od == -1:
            ids.reverse(); la.reverse(); lo.reverse()
        self.ways.append((w.id, ids, la, lo, speed, cls, flags, ms, name))

    def relation(self, r):
        t = r.tags
        if t.get("type") != "restriction":
            return
        rs = t.get("restriction") or t.get("restriction:motorcar") or ""
        if not (rs.startswith("no_") or rs.startswith("only_")):
            return
        fr = to = via = None
        for m in r.members:
            if m.type == "w" and m.role == "from":
                fr = m.ref
            elif m.type == "w" and m.role == "to":
                to = m.ref
            elif m.type == "n" and m.role == "via":
                via = m.ref
        if fr and to and via:
            self.restr.append((fr, via, to, 1 if rs.startswith("only_") else 0, rs.split("_", 1)[1]))


def dist(la1, lo1, la2, lo2):
    import math
    k = math.pi / 180e6
    x = (lo2 - lo1) * k * math.cos((la1 + la2) * 0.5 * k)
    y = (la2 - la1) * k
    return 6371008.8 * math.hypot(x, y)


def simplify(la, lo, a, b, tol=1.5):
    """Douglas-Peucker tren doan [a..b] (chi so), sai so tol met: tra danh sach chi so giu lai."""
    import math
    if b - a < 2:
        return list(range(a, b + 1))
    kx = math.cos(la[a] * math.pi / 180e6) * 0.11132; ky = 0.110574   # met / (1e-6 do)
    keep = {a, b}
    st = [(a, b)]
    while st:
        i, j = st.pop()
        if j - i < 2:
            continue
        ax, ay = lo[i] * kx, la[i] * ky; bx, by = lo[j] * kx, la[j] * ky
        dx, dy = bx - ax, by - ay; l2 = dx * dx + dy * dy
        best, bi = -1.0, -1
        for k in range(i + 1, j):
            px, py = lo[k] * kx - ax, la[k] * ky - ay
            if l2 < 1e-9:
                d = math.hypot(px, py)
            else:
                t = max(0.0, min(1.0, (px * dx + py * dy) / l2))
                d = math.hypot(px - t * dx, py - t * dy)
            if d > best:
                best, bi = d, k
        if best > tol:
            keep.add(bi); st.append((i, bi)); st.append((bi, j))
    return sorted(keep)


def encode_shape(S, shape, nS):
    """Moi doan: diem dau tuyet doi (2 x i32) roi cac buoc chenh (2 x i16, 1e-6 do); buoc qua lon thi chen diem giua.
    Tra (bytes, byteOff[], cnt[])."""
    out = bytearray(); offs = array("i"); cnts = array("i")
    for s in range(nS):
        off = S[7 * s + 2]; cnt = S[7 * s + 3] & 0xFFFF
        offs.append(len(out))
        pla, plo = shape[2 * off], shape[2 * off + 1]
        out += struct.pack("<ii", pla, plo)
        n = 1
        for k in range(off + 1, off + cnt):
            la, lo = shape[2 * k], shape[2 * k + 1]
            dla, dlo = la - pla, lo - plo
            m = max(abs(dla), abs(dlo)) // 32000 + 1
            qla, qlo = pla, plo
            for j in range(1, m + 1):
                ila = pla + dla * j // m; ilo = plo + dlo * j // m
                out += struct.pack("<hh", ila - qla, ilo - qlo)
                qla, qlo = ila, ilo
                n += 1
            pla, plo = la, lo
        if n > 65535:
            raise SystemExit("shape too long")
        cnts.append(n)
    return out, offs, cnts


def main(src, dst):
    h = H()
    h.apply_file(src, locations=True, idx="flex_mem")
    print("ways", len(h.ways), "restr", len(h.restr), flush=True)

    use = {}
    for wd in h.ways:
        ids = wd[1]
        for i, n in enumerate(ids):
            use[n] = use.get(n, 0) + (2 if i == 0 or i == len(ids) - 1 else 1)
    vid = {}
    vlat = array("i"); vlon = array("i")

    def vert(n, la, lo):
        v = vid.get(n)
        if v is None:
            v = len(vlat); vid[n] = v; vlat.append(la); vlon.append(lo)
        return v

    names = {"": 0}; nameList = [""]
    S = array("i")            # a b shapeOff shapeN|speed<<16|cls<<24 lenDm name flags|ms<<8
    shape = array("i")
    segOfWayAt = {}           # (wayId, vertex) -> list of seg ids touching that vertex
    for (wid, ids, la, lo, speed, cls, flags, ms, name) in h.ways:
        nm = names.get(name)
        if nm is None:
            nm = len(nameList); names[name] = nm; nameList.append(name)
        start = 0
        for i in range(1, len(ids)):
            if i == len(ids) - 1 or use.get(ids[i], 0) >= 2:
                a = vert(ids[start], la[start], lo[start])
                b = vert(ids[i], la[i], lo[i])
                off = len(shape) // 2
                L = 0.0
                for k in range(start + 1, i + 1):
                    L += dist(la[k - 1], lo[k - 1], la[k], lo[k])
                keep = simplify(la, lo, start, i)
                for k in keep:
                    shape.append(la[k]); shape.append(lo[k])
                cnt = len(keep)
                if cnt > 65535:
                    raise SystemExit("shape too long")
                s = len(S) // 7
                S.extend([a, b, off, cnt | (speed << 16) | (cls << 24), int(L * 10), nm, flags | (ms << 8)])
                segOfWayAt.setdefault((wid, a), []).append(s)
                segOfWayAt.setdefault((wid, b), []).append(s)
                start = i
    nV = len(vlat); nS = len(S) // 7
    print("V", nV, "S", nS, "shape", len(shape) // 2, "names", len(nameList), flush=True)

    # CSR
    deg = [0] * (nV + 1)
    for s in range(nS):
        a, b, fl = S[7 * s], S[7 * s + 1], S[7 * s + 6]
        deg[a] += 1
        if not fl & 2:
            deg[b] += 1
    first = array("i", [0] * (nV + 1))
    acc = 0
    for v in range(nV):
        first[v] = acc; acc += deg[v]
    first[nV] = acc
    fill = array("i", first[:nV])
    adj = array("i", [0] * acc)
    for s in range(nS):
        a, b, fl = S[7 * s], S[7 * s + 1], S[7 * s + 6]
        adj[fill[a]] = s * 2; fill[a] += 1
        if not fl & 2:
            adj[fill[b]] = s * 2 + 1; fill[b] += 1

    # cam re
    R = []
    import math

    def brg(s, v, inbound):
        # huong (do) cua doan s tai dinh v: inbound = di vao v, nguoc lai di ra tu v
        off = S[7 * s + 2]; cnt = S[7 * s + 3] & 0xFFFF
        atA = S[7 * s] == v
        if atA:
            p, q = off + 1, off          # diem ke va diem v
        else:
            p, q = off + cnt - 2, off + cnt - 1
        dy = shape[2 * q] - shape[2 * p]; dx = (shape[2 * q + 1] - shape[2 * p + 1]) * math.cos(shape[2 * q] * math.pi / 180e6)
        b = math.degrees(math.atan2(dx, dy))   # p -> v
        return b if inbound else b + 180

    def kind(d):
        d = (d + 540) % 360 - 180
        if abs(d) > 150: return "u_turn"
        if abs(d) <= 40: return "straight_on"
        return "right_turn" if d > 0 else "left_turn"

    for (fw, via, tw, only, typ) in h.restr:
        v = vid.get(via)
        if v is None:
            continue
        fs = segOfWayAt.get((fw, v)); ts = segOfWayAt.get((tw, v))
        if not fs or not ts:
            continue
        pairs = [(f, t) for f in fs for t in ts if f != t or fw == tw]
        if len(pairs) > 1:
            m = [(f, t) for (f, t) in pairs if kind(brg(t, v, False) - brg(f, v, True)) == typ]
            if m:
                pairs = m
        for (f, t) in pairs:
            R.append((v, f, t, only))
    R.sort()
    print("restr ok", len(R), flush=True)

    # luoi
    la0 = min(vlat) - GSTEP; lo0 = min(vlon) - GSTEP
    rows = (max(vlat) - la0) // GSTEP + 2
    cols = (max(vlon) - lo0) // GSTEP + 2
    cells = {}
    for s in range(nS):
        off = S[7 * s + 2]; cnt = S[7 * s + 3] & 0xFFFF
        seen = set()
        for k in range(off, off + cnt):
            la, lo = shape[2 * k], shape[2 * k + 1]
            seen.add(((la - la0) // GSTEP) * cols + (lo - lo0) // GSTEP)
            if k > off:  # doan dai: chen diem giua
                pla, plo = shape[2 * k - 2], shape[2 * k - 1]
                steps = int(max(abs(la - pla), abs(lo - plo)) // (GSTEP // 2))
                for j in range(1, steps + 1):
                    ila = pla + (la - pla) * j // (steps + 1); ilo = plo + (lo - plo) * j // (steps + 1)
                    seen.add(((ila - la0) // GSTEP) * cols + (ilo - lo0) // GSTEP)
        for c in seen:
            cells.setdefault(c, []).append(s)
    gFirst = array("i", [0] * (rows * cols + 1))
    gList = array("i")
    for c in range(rows * cols):
        gFirst[c] = len(gList)
        l = cells.get(c)
        if l:
            gList.extend(l)
    gFirst[rows * cols] = len(gList)

    blob = bytearray(); noff = array("i")
    for n in nameList:
        noff.append(len(blob)); blob += n.encode("utf-8")
    noff.append(len(blob))

    sb, soff, scnt = encode_shape(S, shape, nS)
    print("shape bytes", len(sb), flush=True)
    with open(dst, "wb") as f:
        f.write(b"EVG1")
        f.write(struct.pack("<I7i5i", 2, nV, nS, len(sb), len(nameList), len(R), len(adj), 0,
                            la0, lo0, GSTEP, rows, cols))
        f.write(struct.pack("<i", len(gList)))
        V = array("i")
        for i in range(nV):
            V.append(vlat[i]); V.append(vlon[i])
        f.write(V.tobytes()); f.write(first.tobytes()); f.write(adj.tobytes())
        rec = bytearray()
        for s in range(nS):
            a, b, off, m, L, nm, fl = S[7 * s:7 * s + 7]
            cls = (m >> 24) & 0xFF
            rec += struct.pack("<iiiHBBiI", a, b, soff[s], scnt[s], (m >> 16) & 0xFF, (fl >> 8) & 0xFF, L,
                               (nm & 0xFFFFFF) | (((fl & 0x0F) | (cls << 4)) << 24))
        f.write(rec)
        f.write(sb)
        f.write(noff.tobytes()); f.write(bytes(blob))
        Ra = array("i")
        for r in R:
            Ra.extend(r)
        f.write(Ra.tobytes())
        f.write(gFirst.tobytes()); f.write(gList.tobytes())
    print("xong", dst, flush=True)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
