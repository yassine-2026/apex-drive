"""بديل المسح الليزري: استخراج تفاصيل سطح بمستوى «ملايين المثلثات» من مجسمات السيارات.

الطريقة (نفس مبدأ ما تفعله الاستوديوهات مع مجسمات المسح):
  1. قراءة GLB (مواضع/نواظم/UV/فهارس) لكل قطعة.
  2. تقسيم هندسي متكرّر (midpoint) حتى 16× أو 64× عدد المثلثات.
  3. تنعيم السطح (Laplacian) فينحرف عن المستوى الأصلي: انحراف = تفاصيل السطح الحقيقية
     (انحناء الألواح، خطوط اللحام، الحواف، التجاويف).
  4. «خَبز» الانحراف في خرائط: normal map + cavity/AO بدقة 2048² لكل سيارة.
  5. الشيدر يستخدم الخرائط: تفاصيل بملايين المثلثات بتكلفة بكسلات فقط.

الاستخدام: python3 tools/hiscan.py [--size 2048] [--levels 2]
"""
import json, struct, os, sys, glob
import numpy as np
from PIL import Image

ROOT = '/home/user/apex_mobile'
CARS = os.path.join(ROOT, 'app/assets/cars')
OUT = os.path.join(CARS, 'hi')
SIZE = 2048
LEVELS = 2          # 4^LEVELS ضرب في عدد المثلثات


# ------------------------------- قراءة GLB -------------------------------
def load_glb(path):
    d = open(path, 'rb').read()
    assert d[:4] == b'glTF', path
    off, js, bn = 12, None, None
    while off < len(d):
        ln, ty = struct.unpack('<II', d[off:off + 8])
        ch = d[off + 8:off + 8 + ln]
        if ty == 0x4E4F534A:
            js = json.loads(ch)
        elif ty == 0x004E4942:
            bn = ch
        off += 8 + ln
    return js, bn


CT = {5120: np.int8, 5121: np.uint8, 5122: np.int16, 5123: np.uint16, 5125: np.uint32, 5126: np.float32}
NC = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3, 'VEC4': 4, 'MAT4': 16}


def acc(js, bn, i):
    a = js['accessors'][i]
    bv = js['bufferViews'][a['bufferView']]
    dt = np.dtype(CT[a['componentType']])
    n = NC[a['type']]
    start = bv.get('byteOffset', 0) + a.get('byteOffset', 0)
    stride = bv.get('byteStride', 0) or (dt.itemsize * n)
    if stride == dt.itemsize * n:
        arr = np.frombuffer(bn, dtype=dt, count=a['count'] * n, offset=start)
        return arr.reshape(a['count'], n).astype(np.float32 if dt == np.float32 else dt)
    out = np.zeros((a['count'], n), dtype=dt)
    for k in range(a['count']):
        out[k] = np.frombuffer(bn, dtype=dt, count=n, offset=start + k * stride)
    return out


def prim_data(js, bn, p):
    V = acc(js, bn, p['attributes']['POSITION']).astype(np.float64)
    N = acc(js, bn, p['attributes']['NORMAL']).astype(np.float64) if 'NORMAL' in p['attributes'] \
        else np.zeros_like(V)
    UV = acc(js, bn, p['attributes']['TEXCOORD_0']).astype(np.float64) if 'TEXCOORD_0' in p['attributes'] \
        else np.zeros((len(V), 2))
    if 'indices' in p:
        I = acc(js, bn, p['indices']).astype(np.int64).reshape(-1)
    else:
        I = np.arange(len(V), dtype=np.int64)
    return V, N, UV, I.reshape(-1, 3)


# --------------------------- تقسيم + تنعيم ---------------------------
def subdiv_exact(V, N, UV, I, levels):
    """تقسيم midpoint دقيق مع أضلاع مشتركة (كل مثلث → 4)."""
    for _ in range(levels):
        e = np.concatenate([I[:, [0, 1]], I[:, [1, 2]], I[:, [2, 0]]], axis=0)
        es = np.sort(e, axis=1)
        uniq, inv = np.unique(es, axis=0, return_inverse=True)
        inv = inv.reshape(-1)
        m = len(V)
        e01 = inv[:len(I)] + m
        e12 = inv[len(I):2 * len(I)] + m
        e20 = inv[2 * len(I):] + m
        Vp = (V[uniq[:, 0]] + V[uniq[:, 1]]) * 0.5
        Np = N[uniq[:, 0]] + N[uniq[:, 1]]
        nl = np.linalg.norm(Np, axis=1, keepdims=True); nl[nl < 1e-9] = 1
        UVp = (UV[uniq[:, 0]] + UV[uniq[:, 1]]) * 0.5
        V = np.vstack([V, Vp]); N = np.vstack([N, Np / nl]); UV = np.vstack([UV, UVp])
        a, b, c = I[:, 0], I[:, 1], I[:, 2]
        I = np.concatenate([
            np.stack([a, e01, e20], 1),
            np.stack([e01, b, e12], 1),
            np.stack([e20, e12, c], 1),
            np.stack([e01, e12, e20], 1)], axis=0)
    return V, N, UV, I


def detail_signal(V0, N0, UV0, I0, levels, iters=10, lam=0.85):
    """يعيد (UV, الناظم الكثيف, الناظم المنعّم) على شبكة بملايين المثلثات.

    التفاصيل = فرق الناظم عن نسخته المنعّمة (نفس مبدأ نقل تفاصيل المسح):
    يلتقط خطوط اللحام، حواف الألواح، حدود الأبواب والزجاج، والتجاويف الدقيقة.
    """
    V, N, UV, I = subdiv_exact(V0.copy(), N0.copy(), UV0.copy(), I0.copy(), levels)
    e = np.concatenate([I[:, [0, 1]], I[:, [1, 2]], I[:, [2, 0]]], axis=0)
    sIdx = np.concatenate([e[:, 1], e[:, 0]])
    dIdx = np.concatenate([e[:, 0], e[:, 1]])
    cnt = np.bincount(sIdx, minlength=len(V)).astype(np.float64)
    cnt[cnt == 0] = 1
    Ns = N.copy()
    for _ in range(iters):
        avg = np.stack([np.bincount(sIdx, weights=Ns[dIdx, k], minlength=len(V)) / cnt for k in range(3)], 1)
        Ns = Ns * (1 - lam) + avg * lam
        ln = np.linalg.norm(Ns, axis=1, keepdims=True); ln[ln < 1e-9] = 1
        Ns /= ln
    return UV, N, Ns, len(I)


def bake_maps(UV, N, Ns, size, tag, outdir):
    S = size
    x = np.floor((UV[:, 0] % 1.0) * S).astype(np.int64)
    y = np.floor((UV[:, 1] % 1.0) * S).astype(np.int64)
    np.clip(x, 0, S - 1, out=x); np.clip(y, 0, S - 1, out=y)
    idx = y * S + x
    det = N - Ns                       # تفاصيل الناظم (كائن-فضاء)
    conv = np.einsum('ij,ij->i', N, Ns)  # >0 محدّب، <0 مقعّر
    W = np.bincount(idx, minlength=S * S).astype(np.float64)
    mask = (W > 0).reshape(S, S)
    chans = []
    for k in range(3):
        acc_ = np.bincount(idx, weights=det[:, k], minlength=S * S).reshape(S, S)
        chans.append(acc_)
    cacc = np.bincount(idx, weights=conv, minlength=S * S).reshape(S, S)
    Wm = np.where(mask, W.reshape(S, S), 1.0)
    det_img = np.stack([chans[k] / Wm for k in range(3)], -1)
    cav_img = cacc / Wm
    # ملء الفراغات بالتمدد
    def dilate(a, m, rounds=5):
        a = np.where(m, a, 0.0); m2 = m.copy()
        for _ in range(rounds):
            acc_ = np.zeros_like(a); cc = np.zeros_like(a)
            for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                acc_ += np.roll(np.roll(a, dy, 0), dx, 1)
                cc += np.roll(np.roll(m2.astype(np.float64), dy, 0), dx, 1)
            fill = (~m2) & (cc > 0)
            a[fill] = acc_[fill] / np.maximum(cc[fill], 1e-6)
            m2 = m2 | fill
        return a
    for k in range(3):
        det_img[..., k] = dilate(det_img[..., k], mask)
    cav_img = dilate(cav_img, mask)
    # تنعيم خفيف جداً (نُبقي الحِدّة)
    k3 = np.array([[1, 2, 1], [2, 4, 2], [1, 2, 1]], np.float64); k3 /= k3.sum()
    def blur(a):
        p = np.pad(a, 1, mode='edge')
        return sum(k3[i, j] * p[i:i + S, j:j + S] for i in range(3) for j in range(3))
    det_img = np.stack([blur(det_img[..., k]) for k in range(3)], -1)
    det_img = np.stack([blur(det_img[..., k]) for k in range(3)], -1)
    # ترميز: التفاصيل مكبَّرة ×3 لتظهر في 8 بت
    enc = np.clip(det_img * 3.0 * 0.5 + 0.5, 0, 1)
    Image.fromarray((enc * 255).astype(np.uint8), 'RGB').save(
        os.path.join(outdir, tag + '_nrm.jpg'), quality=95, optimize=True)
    # مقعّر (توافق أقل) → أغمق؛ نطبّع حول 0.995 حيث يقع معظم السطح
    cav = np.clip((cav_img - 0.975) / 0.024, 0.0, 1.0)
    ci = Image.fromarray((cav * 255).astype(np.uint8), 'L')
    ci = ci.resize((S // 2, S // 2), Image.LANCZOS)
    ci.save(os.path.join(outdir, tag + '_cav.jpg'), quality=92, optimize=True)
    return float(np.abs(det_img).mean()), float(np.abs(cav_img).mean())


def main():
    size = SIZE
    levels = LEVELS
    args = sys.argv[1:]
    if '--size' in args:
        size = int(args[args.index('--size') + 1])
    if '--levels' in args:
        levels = int(args[args.index('--levels') + 1])
    os.makedirs(OUT, exist_ok=True)
    tot_src = tot_hi = 0
    for path in sorted(glob.glob(os.path.join(CARS, '*.glb'))):
        tag = os.path.splitext(os.path.basename(path))[0]
        js, bn = load_glb(path)
        uvs, nA, nB, tri_src, tri_hi = [], [], [], 0, 0
        for mesh in js['meshes']:
            for p in mesh['primitives']:
                V, N, UV, I = prim_data(js, bn, p)
                if len(I) == 0:
                    continue
                tri_src += len(I)
                UV2, NN, NS, nhi = detail_signal(V, N, UV, I, levels)
                tri_hi += nhi
                uvs.append(UV2); nA.append(NN); nB.append(NS)
        UV = np.concatenate(uvs); NN = np.concatenate(nA); NS = np.concatenate(nB)
        mean_abs, max_abs = bake_maps(UV, NN, NS, size, tag, OUT)
        tot_src += tri_src; tot_hi += tri_hi
        print('%-28s مصدر=%8d مثلث → كثيف=%9d مثلث (×%.0f) | تفاصيل %.4f، تجويف %.3f'
              % (tag, tri_src, tri_hi, tri_hi / max(1, tri_src), mean_abs, max_abs))
    print('المجموع: %d → %d مثلث (%.1f مليون) | الخرائط في %s'
          % (tot_src, tot_hi, tot_hi / 1e6, OUT))


if __name__ == '__main__':
    main()
