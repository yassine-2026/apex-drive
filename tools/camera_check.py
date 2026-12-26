#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
camera_check.py — تحقّق هندسي حقيقي من أن الكاميرا لا تخترق هيكل السيارة.

لكل سيارة ولكل نقطة عين فعلية في الكود:
  * كابينة (camMode 1): العين داخل الكابينة ويجب ألا تقلّ المسافة عن أقرب سطح صلب
    (هيكل/لوحة/زجاج) عن 0.08 م — أي أكبر من قرب مستوى الرسم، فلا قصّ داخل الشبكة.
  * غطاء المحرك (camMode 2): العين فوق شبكة الغطاء بمسافة ≥ 0.10 م.
  * مسافة بعيدة/سينمائية: خارج صندوق السيارة تماماً.

الأجسام المخفية في نمط الكابينة (Seat/Headliner/Skin/Carpet/Belt — انظر
Renderer.cockpitOccluder) تُستثنى من حساب المسافة لأنها لا تُرسم أصلاً.
الزجاج (Glass/Lens) يُستثنى أيضاً لأنه شفّاف ولا يقصّ المشهد.

القياس على مثلثات glTF الحقيقية بعد تطبيق التسلسل الهرمي للعقد.
"""
import json, struct, sys, os, re, math

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GLBS = ["hot-hatchback.glb", "rear-engine-sports-coupe.glb", "mid-engine-supercar.glb"]
OCCLUDERS = ("Seat", "Headliner", "Skin", "Carpet", "Belt")
TRANSPARENT = ("Glass", "Lens")
MIN_CLEAR_COCKPIT = 0.13      # قرب مستوى الرسم في الكابينة = 0.12 م + هامش
MIN_CLEAR_HOOD = 0.10


def parse_eyes(core_java):
    eyes = {}
    for m in re.finditer(r"CARS\[(\d)\]\.eye = new float\[\]\{([^}]*)\}", core_java):
        eyes[int(m.group(1))] = [float(v.strip().rstrip("f")) for v in m.group(2).split(",")]
    return eyes


def load_glb(path):
    b = open(path, "rb").read()
    ln = struct.unpack("<I", b[12:16])[0]
    j = json.loads(b[20:20 + ln])
    off = 20 + ln
    bin_ = None
    if off < len(b):
        blen = struct.unpack("<I", b[off:off + 4])[0]
        bin_ = b[off + 8:off + 8 + blen]
    return j, bin_


CT = {5126: ("f", 4), 5123: ("H", 2), 5125: ("I", 4), 5121: ("B", 1)}
NC = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}


def acc(j, bin_, i):
    a = j["accessors"][i]
    bv = j["bufferViews"][a["bufferView"]]
    comp = NC[a["type"]]
    fmt, sz = CT[a["componentType"]]
    off = bv.get("byteOffset", 0) + a.get("byteOffset", 0)
    stride = bv.get("byteStride", comp * sz)
    return [struct.unpack_from("<" + fmt * comp, bin_, off + k * stride) for k in range(a["count"])]


def mat_mul(A, B):
    return [[sum(A[i][k] * B[k][j] for k in range(4)) for j in range(4)] for i in range(4)]


def mat_apply(M, p):
    return [M[i][0] * p[0] + M[i][1] * p[1] + M[i][2] * p[2] + M[i][3] for i in range(3)]


def trs_matrix(node):
    if "matrix" in node:
        m = node["matrix"]
        return [[m[0], m[4], m[8], m[12]], [m[1], m[5], m[9], m[13]],
                [m[2], m[6], m[10], m[14]], [m[3], m[7], m[11], m[15]]]
    t = node.get("translation", [0, 0, 0])
    x, y, z, w = node.get("rotation", [0, 0, 0, 1])
    s = node.get("scale", [1, 1, 1])
    R = [[1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
         [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
         [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)]]
    return [[R[i][0] * s[0], R[i][1] * s[1], R[i][2] * s[2], t[i]] for i in range(3)] + [[0, 0, 0, 1]]


def triangles(j, bin_):
    out = []
    mats = j.get("materials", [])

    def walk(ni, M):
        node = j["nodes"][ni]
        M2 = mat_mul(M, trs_matrix(node))
        if "mesh" in node:
            for p in j["meshes"][node["mesh"]]["primitives"]:
                P = acc(j, bin_, p["attributes"]["POSITION"])
                I = [t[0] for t in acc(j, bin_, p["indices"])] if "indices" in p else list(range(len(P)))
                mi = p.get("material")
                name = mats[mi].get("name", "") if mi is not None else ""
                wp = [mat_apply(M2, v) for v in P]
                for t in range(0, len(I) - 2, 3):
                    a, b, c = I[t], I[t + 1], I[t + 2]
                    out.append((name, wp[a], wp[b], wp[c]))
        for ch in node.get("children", []):
            walk(ch, M2)

    I4 = [[1, 0, 0, 0], [0, 1, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]]
    for sc in j["scenes"]:
        for ni in sc.get("nodes", []):
            walk(ni, I4)
    return out


def point_tri_dist(p, a, b, c):
    """مسافة نقطة عن مثلث (الطريقة الكلاسيكية: منطقة فورونوي داخلية/حواف/رؤوس)."""
    def sub(u, v): return [u[i] - v[i] for i in range(3)]
    def dot(u, v): return u[0] * v[0] + u[1] * v[1] + u[2] * v[2]
    ab, ac, ap = sub(b, a), sub(c, a), sub(p, a)
    d1, d2 = dot(ab, ap), dot(ac, ap)
    if d1 <= 0 and d2 <= 0:
        return math.sqrt(dot(ap, ap))
    bp = sub(p, b)
    d3, d4 = dot(ab, bp), dot(ac, bp)
    if d3 >= 0 and d4 <= d3:
        return math.sqrt(dot(bp, bp))
    vc = d1 * d4 - d3 * d2
    if vc <= 0 and d1 >= 0 and d3 <= 0:
        v = d1 / (d1 - d3)
        q = [a[i] + v * ab[i] for i in range(3)]
        r = sub(p, q)
        return math.sqrt(dot(r, r))
    cp = sub(p, c)
    d5, d6 = dot(ab, cp), dot(ac, cp)
    if d6 >= 0 and d5 <= d6:
        return math.sqrt(dot(cp, cp))
    vb = d5 * d2 - d1 * d6
    if vb <= 0 and d2 >= 0 and d6 <= 0:
        w = d2 / (d2 - d6)
        q = [a[i] + w * ac[i] for i in range(3)]
        r = sub(p, q)
        return math.sqrt(dot(r, r))
    va = d3 * d6 - d5 * d4
    if va <= 0 and (d4 - d3) >= 0 and (d5 - d6) >= 0:
        w = (d4 - d3) / ((d4 - d3) + (d5 - d6))
        q = [b[i] + w * (c[i] - b[i]) for i in range(3)]
        r = sub(p, q)
        return math.sqrt(dot(r, r))
    # داخل المثلث: إسقاط على المستوى
    n = [ab[1] * ac[2] - ab[2] * ac[1], ab[2] * ac[0] - ab[0] * ac[2], ab[0] * ac[1] - ab[1] * ac[0]]
    nn = math.sqrt(dot(n, n)) or 1e-9
    return abs(dot(ap, n)) / nn


def clearance(tris, p, skip_occ=True, skip_glass=True, gate=0.45, y_max_rel=1e9):
    """أقرب سطح صلب إلى النقطة.

    y_max_rel: نتجاهل كل مثلث مركزه أعلى من (y + y_max_rel) — أي السقف/التنجيد
    فوق مستوى العين، لأنه لا يظهر في المشهد إطلاقاً (خارج مجال الرؤية)، فلا يُحسب
    قصّاً. هذا هو المعنى الصحيح لـ"الكاميرا داخل الشبكة": سطح أمام/تحت العين.
    """
    best = 1e9
    who = ""
    for name, a, b, c in tris:
        if skip_occ and any(k in name for k in OCCLUDERS):
            continue
        if skip_glass and any(k in name for k in TRANSPARENT):
            continue
        if y_max_rel < 1e8 and (a[1] + b[1] + c[1]) / 3.0 > p[1] + y_max_rel:
            continue
        # مرشّح سريع على صندوق المثلث
        if (min(a[0], b[0], c[0]) - gate > p[0] or max(a[0], b[0], c[0]) + gate < p[0] or
                min(a[1], b[1], c[1]) - gate > p[1] or max(a[1], b[1], c[1]) + gate < p[1] or
                min(a[2], b[2], c[2]) - gate > p[2] or max(a[2], b[2], c[2]) + gate < p[2]):
            continue
        d = point_tri_dist(p, a, b, c)
        if d < best:
            best = d
            who = name
    return best, who


def suggest(tris, eye, n=7):
    """أقرب نقطة لموضع العين الأصلي تحقّق خلوصاً ≥ MIN_CLEAR_COCKPIT داخل نافذة صغيرة.

    نبقى عند ارتفاع رأس السائق وأمام المقعد قليلاً — لا ننزل إلى وسط الكابينة.
    """
    best = (None, 0.0, -1.0)
    for ix in range(3):
        x = eye[0] + (ix - 1) * 0.05
        for iz in range(n):
            z = (eye[2] - 0.20) + 0.50 * iz / (n - 1)
            for iy in range(n):
                y = (eye[1] - 0.08) + 0.18 * iy / (n - 1)
                d, _ = clearance(tris, (x, y, z), gate=0.20, y_max_rel=0.06)
                if d < MIN_CLEAR_COCKPIT:
                    continue
                dist = abs(x - eye[0]) + abs(y - eye[1]) + abs(z - eye[2])
                if best[0] is None or dist < best[2]:
                    best = ((x, y, z), d, dist)
    if best[0] is None:
        return None, 0.0
    return best[0], best[1]


def main():
    do_suggest = "--suggest" in sys.argv
    core = open(os.path.join(ROOT, "app/src/com/apex/drive/Core.java"), encoding="utf-8").read()
    eyes = parse_eyes(core)
    if len(eyes) != 3:
        print("FAIL: تعذّر قراءة عيون السائقين الثلاثة من Core.java")
        return 1
    fails = 0
    for ci, fn in enumerate(GLBS):
        j, bin_ = load_glb(os.path.join(ROOT, "app/assets/cars", fn))
        tris = triangles(j, bin_)
        e = eyes[ci]
        cockpit = (e[0], e[1] + 0.045, e[2] - 0.07)     # كما في Game.java camMode==1
        hood = (0.0, 1.27, 1.05)                          # كما في Game.java camMode==2
        far = (0.0, 3.4, -13.0)                           # سينمائية/مطاردة بعيدة
        dc, wc = clearance(tris, cockpit, y_max_rel=0.06)
        dh, wh = clearance(tris, hood)
        df, wf = clearance(tris, far)
        okc, okh, okf = dc >= MIN_CLEAR_COCKPIT, dh >= MIN_CLEAR_HOOD, df >= 0.5
        print("%-30s كابينة(%.2f,%.2f,%.2f) خلوص=%.3f م (%s) %s"
              % (fn, cockpit[0], cockpit[1], cockpit[2], dc, wc, "OK" if okc else "قصّ ✗"))
        print("%-30s غطاء  (%.2f,%.2f,%.2f) خلوص=%.3f م (%s) %s"
              % ("", hood[0], hood[1], hood[2], dh, wh, "OK" if okh else "قصّ ✗"))
        print("%-30s بعيدة (%.2f,%.2f,%.2f) خلوص=%.3f م %s"
              % ("", far[0], far[1], far[2], df, "OK" if okf else "داخل ✗"))
        if not (okc and okh and okf):
            fails += 1
            if do_suggest and not okc:
                p, d = suggest(tris, cockpit)
                if p is None:
                    print("      ⇐ لا توجد نقطة عين بخلوص كافٍ في نافذة البحث")
                else:
                    print("      ⇐ اقتراح: eye={%.2ff, %.2ff, %.2ff} خلوص=%.3f م"
                          % (p[0], p[1] - 0.045, p[2] + 0.07, d))
    print()
    print("RESULT: %s (%d سيارة فاشلة)" % ("PASS" if fails == 0 else "FAIL", fails))
    return 0 if fails == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
