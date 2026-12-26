#!/usr/bin/env python3
"""APEX DRIVE 3.0 — بناء عالم ساحلي صحراوي (غروب ذهبي) + سماء HDRI دافئة + نُسخ صحراوية.

يُنتج:
  app/assets/world/heightmap.bin        (AHM2 — تضاريس قريبة، 901×901 @2.1 م)
  app/assets/world/heightmap_far.bin    (AHM2 — حلقة بعيدة، 401×401 @12 م)
  app/assets/world/track_profile.bin    (ATP1 — ارتفاع الطريق)
  app/assets/world/sun.json             (اتجاه الشمس + لونها + شدتها)
  app/assets/world/tex/sky.jpg          (سماء غروب 2048×1024)
  app/assets/world/tex/*.jpg            (صخر أحمر، رمل، أرض جافة — PBR)
  app/assets/world/tex/*.png            (صبار، أغاف، شجيرة، عشب جاف — ألفا)

المحور الأمامي للسيارة +z، والطريق دائرة مُنعكسة (z = −sin θ) حتى تكون البحر على يمين السائق.
"""
import json
import math
import os
import sys

import numpy as np
from scipy.ndimage import gaussian_filter, map_coordinates

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_world as BW   # noqa: E402  (نعيد استخدام الكتابة/الخبز/الظل)

ROOT = "/home/user/apex_mobile"
OUT = os.path.join(ROOT, "app", "assets", "world")
TEX = os.path.join(OUT, "tex")
os.makedirs(TEX, exist_ok=True)

NEAR_N, NEAR_STEP = 901, 2.1          # ±945 م
FAR_N, FAR_STEP = 401, 12.0           # ±2400 م
SEA = 0.0
SUN_EL_DEG = 10.0                     # ارتفاع الشمس في اللعبة (غروب ذهبي مع ظلال طويلة)
SUN_AZ_DEG = 96.0                     # السمت: فوق البحر
TAU = 2 * math.pi


# ------------------------------------------------------------------ الحلبة
def road_radius(th):
    return (540.0 + 128.0 * np.sin(3 * th) + 58.0 * np.sin(5 * th + 1.15)
            + 30.0 * np.cos(2 * th - 0.4) + 16.0 * np.sin(9 * th + 2.1))


def track_points():
    """مطابق لـ Core.Track في الجافا (بعد الانعكاس z → −sin)."""
    RAW = 2400
    th = TAU * np.arange(RAW) / RAW
    r = road_radius(th)
    rx = np.cos(th) * r
    rz = -np.sin(th) * r
    rd = np.hypot(np.roll(rx, -1) - rx, np.roll(rz, -1) - rz)
    total = float(rd.sum())
    N = max(64, int(total / 2.0))
    step = total / N
    px = np.zeros(N)
    pz = np.zeros(N)
    seg, segpos = 0, 0.0
    for i in range(N):
        tg = i * step
        while segpos + rd[seg] < tg:
            segpos += rd[seg]
            seg = (seg + 1) % RAW
        j = (seg + 1) % RAW
        t = (tg - segpos) / max(rd[seg], 1e-4)
        px[i] = rx[seg] + (rx[j] - rx[seg]) * t
        pz[i] = rz[seg] + (rz[j] - rz[seg]) * t
    return px, pz, N, step, total


# ------------------------------------------------------------------ ضجيج
def vnoise(X, Z, scale, seed):
    rng = np.random.default_rng(seed)
    g = rng.standard_normal((257, 257)).astype(np.float32)
    g = gaussian_filter(g, 1.2, mode="wrap")
    co = np.stack([(Z / scale) % 256.0, (X / scale) % 256.0])
    return map_coordinates(g, co, order=3, mode="grid-wrap").astype(np.float64)


def fbm(X, Z, scale, seed, octaves=4, gain=0.5):
    s = np.zeros_like(X, dtype=np.float64)
    a = 1.0
    for o in range(octaves):
        s += a * vnoise(X, Z, scale / (2 ** o), seed + o * 17)
        a *= gain
    return s


def smoothstep_f(a, b, x):
    t = np.clip((x - a) / (b - a), 0.0, 1.0)
    return t * t * (3 - 2 * t)


def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a), 0.0, 1.0)
    return t * t * (3 - 2 * t)


# ------------------------------------------------------------------ التضاريس
def height(X, Z, detail=True):
    """ارتفاع السطح: هضبة طريق ساحلية + منحدر للبحر + جروف صخرية حمراء داخلياً + جزر بعيدة."""
    r = np.hypot(X, Z)
    th = np.arctan2(-Z, X)
    Rr = road_radius(th)
    d = r - Rr                                   # >0 نحو البحر، <0 داخلياً
    shore = 84.0 + 18.0 * np.sin(5 * th + 0.7)   # مسافة خط الشاطئ عن الطريق

    # --- هضبة الطريق (13–30 م فوق البحر) مع تموّج طبيعي وتغيّر ارتفاع حول الحلبة
    base = (9.6 + 5.4 * np.sin(2 * th + 0.4) + 3.2 * np.sin(3 * th + 1.1)
            + 1.9 * np.sin(7 * th - 0.6)
            + 1.7 * fbm(X, Z, 240.0, 11, 3) + 0.7 * fbm(X, Z, 70.0, 12, 3))
    base = np.maximum(base, 3.6)

    # --- الداخل: جروف مدرّجة (الحجر الأحمر) — تضاريس مُضرسة تكسر التماثل الدائري
    u = np.maximum(0.0, -d - 62.0)
    rise = 150.0 * smoothstep(0, 540, u) + 120.0 * smoothstep(340, 1700, u)
    ridge = 1.0 - np.abs(fbm(X, Z, 460.0, 21, 4))
    ridge = np.clip(ridge, 0.0, 1.0) ** 1.7
    gully = 1.0 - np.abs(fbm(X, Z, 135.0, 25, 3))
    gully = np.clip(gully, 0.0, 1.0) ** 2.4
    shape = 0.42 + 1.05 * ridge + 0.22 * gully
    strata = -np.mod(base + rise * shape, 13.0) * 0.44      # مدرّجات صخرية أفقية
    inland_det = ((fbm(X, Z, 150.0, 22, 4) * 10.0 + fbm(X, Z, 46.0, 23, 3) * 2.4)
                  * smoothstep(0, 110, u))
    inland = base + rise * shape + strata + inland_det
    # قمم بعيدة أشدّ ارتفاعاً (أفق جبلي) + أخاديد عميقة
    inland += 230.0 * smoothstep(-1300, -2500, d) * (0.55 + 0.85 * ridge)
    inland += 140.0 * smoothstep(-800, -2000, d) * fbm(X, Z, 380.0, 24, 3)
    inland -= 26.0 * gully * smoothstep(60, 420, u) * (0.4 + 0.6 * ridge)

    # --- منحدر الهضبة إلى الشاطئ
    t = np.clip(d / np.maximum(shore, 1.0), 0.0, 1.0)
    bluff = base * (1.0 - t) ** 1.7 + 1.1 * t + 1.6 * fbm(X, Z, 34.0, 31, 3) * t

    # --- الشاطئ ثم قاع البحر
    b = d - shore
    beach = 1.1 - 3.2 * smoothstep(0.0, 32.0, b) + 0.45 * fbm(X, Z, 18.0, 41, 2)
    seabed = -2.1 - 0.145 * np.maximum(0.0, b - 32.0) - 0.020 * np.maximum(0.0, b - 32.0) ** 1.18
    seabed = np.maximum(seabed, -78.0)
    # تفاصيل قاع البحر (تظهر في المياه الضحلة)
    seabed += 1.1 * fbm(X, Z, 55.0, 42, 2) * smoothstep(32.0, 180.0, b)

    h = np.where(d < 0.0, inland,
                 np.where(d <= shore, bluff,
                          np.where(b <= 32.0, beach, seabed)))

    # --- جزر وأفق بحري بعيد
    if detail:
        isl = np.zeros_like(X)
        for (ax, az, rad, hh) in [(1550, 520, 300, 96), (2050, -300, 380, 150),
                                  (1280, -1050, 220, 62), (2350, 1350, 460, 210),
                                  (1750, 1750, 260, 74)]:
            dd = np.hypot(X - ax, Z - az) / rad
            isl += hh * np.exp(-dd * dd * 2.2) * (0.75 + 0.5 * vnoise(X, Z, 90.0, 51))
        isl *= smoothstep(60.0, 320.0, b)            # لا تلمس الشاطئ
        h = h + np.maximum(isl, 0.0)
    return h, d, th, Rr


def build_grid(n, step, tag):
    half = (n - 1) * step / 2.0
    x = np.linspace(-half, half, n)
    X, Z = np.meshgrid(x, x)
    print("   شبكة %s %d×%d خطوة %.2f م …" % (tag, n, n, step))
    h, d, th, Rr = height(X, Z, detail=True)
    return h, X, Z


# ------------------------------------------------------------------ السماء
def build_sky():
    import av
    import urllib.request
    UA = {"User-Agent": "Mozilla/5.0 (X11; Linux x86_64) Chrome/124 Safari/537.36"}
    slug = "kloppenheim_06_puresky"
    info = json.load(urllib.request.urlopen(urllib.request.Request(
        "https://api.polyhaven.com/files/" + slug, headers=UA), timeout=120))
    url = info["hdri"]["2k"]["hdr"]["url"]
    raw = BW.fetch(url, slug + "_2k.hdr")
    c = av.open(raw)
    img = [f for f in c.decode(c.streams.video[0])][0].to_ndarray(format="gbrpf32le")
    img = np.maximum(img, 0.0)
    H, W = img.shape[:2]

    lum = img[:, :, 0] * 0.3 + img[:, :, 1] * 0.6 + img[:, :, 2] * 0.1
    iy, ix = np.unravel_index(np.argmax(lum), lum.shape)
    el0 = math.pi * (0.5 - (iy + 0.5) / H)
    az0 = TAU * ((ix + 0.5) / W - 0.5)

    # 1) تدوير أفقي حتى تقع الشمس على السمت المطلوب
    target_az = math.radians(SUN_AZ_DEG)
    shift = int(round((az0 - target_az) / TAU * W))
    img = np.roll(img, shift, axis=1)

    # 2) إعادة رسم عمودية (ثنائية الخطية) حتى تصل الشمس إلى ارتفاع اللعبة
    el_new = math.radians(SUN_EL_DEG)
    k = math.tan(el0) / math.tan(el_new)
    ys = (np.arange(H) + 0.5 - H / 2.0) * k + H / 2.0 - 0.5
    y0 = np.clip(np.floor(ys).astype(int), 0, H - 1)
    y1 = np.clip(y0 + 1, 0, H - 1)
    fy = np.clip(ys - np.floor(ys), 0, 1)[:, None, None]
    img = img[y0, :, :] * (1 - fy) + img[y1, :, :] * fy

    # 3) تدريج دافئ + سماء عليا أعمق زرقة + أفق دافئ
    v = (np.arange(H) + 0.5) / H
    elev = math.pi * (0.5 - v)                     # ارتفاع كل صف (راديان)
    u = (np.arange(W) + 0.5) / W
    az = TAU * (u - 0.5)
    AZ = az[None, :]
    EL = elev[:, None]
    sx, sy, sz = (math.cos(el_new) * math.sin(target_az), math.sin(el_new),
                  -math.cos(el_new) * math.cos(target_az))
    dx = np.cos(EL) * np.sin(AZ)
    dy = np.sin(EL) * np.ones_like(AZ) * np.ones((1, 1))
    dz = -np.cos(EL) * np.cos(AZ)
    cosang = np.clip(dx * sx + dy * sy + dz * sz, -1.0, 1.0)
    sunw = np.exp(-(np.arccos(cosang) ** 2) / (2 * math.radians(34.0) ** 2))

    horizon_w = np.exp(-np.maximum(elev - math.radians(1.0), 0.0) / math.radians(13.0))[:, None]
    up = np.clip(elev / math.radians(60.0), 0, 1)[:, None]
    # تعميق الأزرق في الأعلى + دفء قوي عند الأفق وحول الشمس
    tint = (np.array([1.30, 1.00, 0.74])[None, None, :] * horizon_w[:, :, None]
            + np.array([1.46, 0.92, 0.52])[None, None, :] * sunw[:, :, None] * 0.95
            + np.array([0.52, 0.66, 0.98])[None, None, :] * up[:, :, None])
    img = img * tint * 0.85
    # تحت الأفق: ضباب/بحر دافئ بدل أرضية الـHDRI
    haze = np.array([0.95, 0.62, 0.38]) * 1.15
    below = smoothstep_f(0.500, 0.545, v)[:, None, None]
    img = img * (1 - below) + (haze[None, None, :] * (1.0 - 0.35 * smoothstep_f(0.545, 1.0, v)[:, None, None])) * below
    # 4) تومان-مابينغ + تخزين sRGB
    exp = 0.92
    x = img * exp
    t = x / (1.0 + x)
    t = np.power(np.clip(t, 0, 1), 1 / 2.2)
    rgb = np.clip(t * 255.0, 0, 255).astype(np.uint8)
    out_path = os.path.join(TEX, "sky.jpg")
    oc = av.open(out_path, "w")
    st = oc.add_stream("mjpeg", rate=1)
    st.width, st.height, st.pix_fmt = W, H, "yuvj420p"
    import fractions
    st.time_base = fractions.Fraction(1, 1)
    for pkt in st.encode(av.VideoFrame.from_ndarray(rgb, format="rgb24")):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()

    sun = {"sunX": sx, "sunY": sy, "sunZ": sz,
           "elevDeg": SUN_EL_DEG, "azimDeg": SUN_AZ_DEG,
           "color": [1.0, 0.70, 0.42], "intensity": 3.4,
           "skyColor": [0.47, 0.55, 0.72], "haze": [0.86, 0.63, 0.44],
           "width": W, "height": H,
           "source": "Poly Haven — kloppenheim_06_puresky (CC0) + تدريج غروب"}
    open(os.path.join(OUT, "sun.json"), "w").write(json.dumps(sun, indent=2))
    print("   sky.jpg %dx%d  شمس: ارتفاع %.1f°  سمت %.1f°" % (W, H, SUN_EL_DEG, SUN_AZ_DEG))
    return sun


# ------------------------------------------------------------------ النُسخ
TEX_JOBS = [
    # (asset, kind, size, out, width)
    ("cliff_side", "Diffuse", "4k", "rock_albedo.jpg", 2048),
    ("cliff_side", "nor_gl", "4k", "rock_normal.jpg", 2048),
    ("cliff_side", "Rough", "4k", "rock_rough.jpg", 1024),
    ("aerial_sand", "Diffuse", "4k", "sand_albedo.jpg", 2048),
    ("aerial_sand", "nor_gl", "4k", "sand_normal.jpg", 2048),
    ("dry_ground_01", "Diffuse", "4k", "ground_albedo.jpg", 2048),
    ("dry_ground_01", "nor_gl", "4k", "ground_normal.jpg", 2048),
    ("dry_ground_01", "Rough", "4k", "ground_rough.jpg", 1024),
    ("asphalt_04", "Diffuse", "4k", "road_albedo.jpg", 2048),
    ("asphalt_04", "nor_gl", "4k", "road_normal.jpg", 2048),
    ("asphalt_04", "Rough", "4k", "road_rough.jpg", 1024),
]


def build_textures():
    for asset, kind, size, out, w in TEX_JOBS:
        try:
            info = BW.polyhaven(asset, kind, size)
            url = info["url"] if isinstance(info, dict) else info
            raw = BW.fetch(url, asset + "_" + kind + "_" + size + "." + url.rsplit(".", 1)[-1])
            BW.to_jpg(open(raw, "rb").read(), os.path.join(TEX, out), width=w, quality=90)
            print("   %-20s %6.1f كB  (%s %s)" % (out, os.path.getsize(os.path.join(TEX, out)) / 1024.0, asset, size))
        except Exception as e:
            print("   !! %s: %s" % (out, e))


def bake_road_marks():
    """أسفلت داكن متآكل + خط منتصف أصفر باهت + حافتان أبيضتان متآكلتان."""
    import av
    import fractions
    p = os.path.join(TEX, "road_albedo.jpg")
    c = av.open(p)
    img = [f for f in c.decode(c.streams.video[0])][0].to_ndarray(format="rgb24")
    h, w = img.shape[:2]
    img = img.astype(np.float32)
    img = np.clip((img - 52.0) * 0.80 + 30.0, 0, 255)
    img = BW.blur3(img, 2)
    rng = np.random.default_rng(7)
    # تفاوت خشونة/لون على شكل رقع
    patch = gaussian_filter(rng.standard_normal((h, w)).astype(np.float32), 26)
    patch = np.clip(patch / (np.abs(patch).max() + 1e-6), -1, 1)
    img *= (1.0 + 0.055 * patch)[:, :, None]

    white = np.array([196.0, 194.0, 182.0], dtype=np.float32)
    yellow = np.array([196.0, 158.0, 62.0], dtype=np.float32)
    x = np.arange(w)
    # حافتان بيضاوان
    for c0, c1 in [(0.021, 0.044), (0.956, 0.979)]:
        m = (x >= c0 * w) & (x < c1 * w)
        wear = 0.55 + 0.45 * gaussian_filter(rng.random((h, m.sum())).astype(np.float32), 3)
        img[:, m, :] = img[:, m, :] * (1 - 0.80 * wear[:, :, None]) + white * (0.80 * wear[:, :, None])
    # منتصف أصفر متقطع (3 م خط / 6 م فراغ على تكرار 18 م)
    m = (x > 0.489 * w) & (x < 0.511 * w)
    y = np.arange(h)
    pos_m = (y / h) * 18.0
    dash = ((pos_m % 9.0) < 3.2)
    wear = 0.62 + 0.38 * gaussian_filter(rng.random((h, int(m.sum()))).astype(np.float32), 4)
    seg = img[:, m, :]
    wgt = (dash[:, None] * wear * 0.86)[:, :, None]
    seg[:] = seg * (1 - wgt) + yellow * wgt
    img[:, m, :] = seg
    out = p
    oc = av.open(out, "w")
    st = oc.add_stream("mjpeg", rate=1)
    st.width, st.height, st.pix_fmt = w, h, "yuvj420p"
    st.time_base = fractions.Fraction(1, 1)
    for pkt in st.encode(av.VideoFrame.from_ndarray(np.clip(img, 0, 255).astype(np.uint8), format="rgb24")):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()
    print("   خطوط الطريق: منتصف أصفر باهت + حواف بيضاء متآكلة")


# ------------------------------------------------------------------ نباتات
def _png_rgba(arr, path):
    import av
    import fractions
    h, w = arr.shape[:2]
    oc = av.open(path, "w")
    st = oc.add_stream("png", rate=1)
    st.width, st.height, st.pix_fmt = w, h, "rgba"
    st.time_base = fractions.Fraction(1, 1)
    for pkt in st.encode(av.VideoFrame.from_ndarray(arr, format="rgba")):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()


def _canvas(w, h):
    a = np.zeros((h, w, 4), dtype=np.uint8)
    a[:, :, 3] = 0
    return a


def _shade(img, lit=1.0):
    """إضاءة جانبية + حافة مضيئة (rim) تعطي عمقاً للصورة الرمزية."""
    h, w = img.shape[:2]
    xs = np.linspace(0, 1, w)[None, :, None]
    ys = np.linspace(0, 1, h)[:, None, None]
    light = 0.55 + 0.65 * (1 - xs) * lit + 0.25 * (1 - ys)
    rgb = img[:, :, :3].astype(np.float32) * light
    out = img.copy()
    out[:, :, :3] = np.clip(rgb, 0, 255).astype(np.uint8)
    return out


def veg_sprites():
    import numpy as np

    # ---------- صبار ساجوارو ----------
    W, H = 256, 512
    a = _canvas(W, H)
    cx = W // 2
    trunk_top, trunk_bot = 40, H - 6

    def column(x0, x1, y0, y1, col, rib=1.0):
        for y in range(max(0, y0), min(H, y1)):
            for x in range(max(0, x0), min(W, x1)):
                dx = (x - (x0 + x1) / 2) / max(1.0, (x1 - x0) / 2)
                if abs(dx) > 1.0:
                    continue
                body = (1.0 - dx * dx) ** 0.55
                stripe = 0.80 + 0.20 * math.cos(dx * 9.0)
                a[y, x, 0] = int(col[0] * body * stripe)
                a[y, x, 1] = int(col[1] * body * stripe)
                a[y, x, 2] = int(col[2] * body * stripe)
                a[y, x, 3] = 255 if body > 0.28 else int(255 * body / 0.28)

    col = (46, 78, 52)
    column(cx - 21, cx + 21, trunk_top, trunk_bot, col)      # الساق الرئيسي
    # ذراع يسار: صاعد ثم ينحني ويتصل بالساق
    column(cx - 64, cx - 42, 196, 292, col)
    column(cx - 64, cx - 21, 272, 296, col)
    # ذراع يمين
    column(cx + 42, cx + 64, 150, 250, col)
    column(cx + 21, cx + 64, 230, 254, col)
    # أشواك
    rng = np.random.default_rng(3)
    for _ in range(900):
        x = int(rng.integers(0, W)); y = int(rng.integers(0, H))
        if a[y, x, 3] > 120:
            a[y, x, :3] = np.clip(a[y, x, :3].astype(np.int32) + rng.integers(18, 52), 0, 255)
    a = _shade(a, 1.25)
    _png_rgba(a, os.path.join(TEX, "cactus.png"))

    # ---------- أغاف ----------
    W = H = 256
    a = _canvas(W, H)
    cx, cy = W // 2, int(H * 0.80)
    rng = np.random.default_rng(5)
    n = 17
    for i in range(n):
        ang = -math.pi * 0.92 + math.pi * 0.84 * i / (n - 1) + rng.normal(0, 0.05)
        ln = 105 + rng.normal(0, 16)
        wdt = 12 + rng.normal(0, 2.4)
        for t in range(int(ln)):
            f = t / ln
            x = cx + math.cos(ang) * ln * f
            y = cy + math.sin(ang) * ln * f * 0.92
            wid = wdt * (1 - 0.75 * f)
            for sx in range(int(-wid), int(wid) + 1):
                px = int(x + sx * math.cos(ang + math.pi / 2))
                py = int(y + sx * math.sin(ang + math.pi / 2) * 0.6)
                if 0 <= px < W and 0 <= py < H:
                    g = 0.62 + 0.38 * math.cos(sx / max(wid, 1) * 1.6)
                    a[py, px, 0] = int(120 * g * (0.35 + 0.65 * f))
                    a[py, px, 1] = int(150 * g * (0.35 + 0.65 * f))
                    a[py, px, 2] = int(118 * g * (0.35 + 0.65 * f))
                    a[py, px, 3] = 255
    a = _shade(a, 1.2)
    _png_rgba(a, os.path.join(TEX, "agave.png"))

    # ---------- شجيرة جافة ----------
    W = H = 256
    a = _canvas(W, H)
    rng = np.random.default_rng(9)
    for _ in range(320):
        x0 = W // 2 + rng.normal(0, 26)
        y0 = H - 8
        ang = -math.pi / 2 + rng.normal(0, 0.85)
        ln = rng.uniform(40, 120)
        col = (110 + rng.integers(-18, 22), 96 + rng.integers(-18, 20), 62 + rng.integers(-14, 18))
        for t in np.linspace(0, 1, int(ln)):
            x = x0 + math.cos(ang) * ln * t + math.sin(t * 9) * 5 * (1 - t)
            y = y0 + math.sin(ang) * ln * t
            for ox in (-1, 0, 1):
                px, py = int(x) + ox, int(y)
                if 0 <= px < W and 0 <= py < H:
                    a[py, px, :3] = col
                    a[py, px, 3] = int(210 * (1 - 0.5 * t))
    a = _shade(a, 1.1)
    _png_rgba(a, os.path.join(TEX, "bush.png"))

    # ---------- عشب جاف ----------
    W, H = 128, 128
    a = _canvas(W, H)
    rng = np.random.default_rng(13)
    for _ in range(150):
        x0 = W // 2 + rng.normal(0, 16)
        ang = -math.pi / 2 + rng.normal(0, 0.55)
        ln = rng.uniform(30, 96)
        col = (128 + rng.integers(-20, 24), 116 + rng.integers(-20, 24), 74 + rng.integers(-16, 20))
        for t in np.linspace(0, 1, int(ln)):
            x = x0 + math.cos(ang) * ln * t * 1.4
            y = H - 4 + math.sin(ang) * ln * t
            for ox in (-1, 0, 1):
                px, py = int(x) + ox, int(y)
                if 0 <= px < W and 0 <= py < H:
                    a[py, px, :3] = col
                    a[py, px, 3] = int(215 * (1 - 0.35 * t))
    a = _shade(a, 1.05)
    _png_rgba(a, os.path.join(TEX, "grass.png"))
    print("   نباتات: cactus/agave/bush/grass (PNG ألفا)")


# ------------------------------------------------------------------ الظل
def shade_maps(near, far, sun):
    print("   ظل التضاريس الطويل (شمس منخفضة)…")
    sh_near = np.minimum(BW.sun_shadow(near, NEAR_STEP, sun), BW.sky_occlusion(near, NEAR_STEP))
    sh_far = np.minimum(BW.sun_shadow(far, FAR_STEP, sun), BW.sky_occlusion(far, FAR_STEP))
    # ظل الغروب أعمق وأكثر دفئاً
    sh_near = np.clip(sh_near ** 1.22, 0.12, 1.0)
    sh_far = np.clip(sh_far ** 1.22, 0.12, 1.0)
    print("   متوسط الإضاءة المُخبوزة: قريب %.2f  بعيد %.2f" % (sh_near.mean(), sh_far.mean()))
    return sh_near.astype(np.float32), sh_far.astype(np.float32)


# ------------------------------------------------------------------ الرسم البياني
def preview_png(grid, step, path, shade=None):
    """صورة إسقاط ملوّنة سريعة للتحقق البصري."""
    import av
    import fractions
    n = grid.shape[0]
    if shade is None:
        gz, gx = np.gradient(grid, step)
        nrm = np.stack([-gx, np.ones_like(grid), -gz], -1)
        nrm /= np.linalg.norm(nrm, axis=-1, keepdims=True)
        L = np.array([0.24, 0.95, -0.19])
        L /= np.linalg.norm(L)
        shade = np.clip((nrm * L).sum(-1), 0, 1) * 0.85 + 0.15
    h = grid
    sea = h < 0.05
    sand = (h >= 0.05) & (h < 4.5)
    rock = (h >= 4.5) & (h < 60)
    high = h >= 60
    col = np.zeros((n, n, 3), dtype=np.float32)
    col[sea] = np.array([0.16, 0.36, 0.52])
    col[sand] = np.array([0.80, 0.71, 0.52])
    col[rock] = np.array([0.62, 0.42, 0.30])
    col[high] = np.array([0.52, 0.32, 0.24])
    col *= shade[:, :, None]
    rgb = np.clip(np.power(col, 1 / 2.2) * 255, 0, 255).astype(np.uint8)
    w = 900
    oc = av.open(path, "w")
    st = oc.add_stream("mjpeg", rate=1)
    st.width, st.height, st.pix_fmt = w, w, "yuvj420p"
    st.time_base = fractions.Fraction(1, 1)
    for pkt in st.encode(av.VideoFrame.from_ndarray(rgb, format="rgb24").reformat(width=w, height=w)):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()


def main():
    what = sys.argv[1] if len(sys.argv) > 1 else "all"
    print("=== APEX DRIVE 3.0 — عالم ساحلي صحراوي ===")
    if what in ("all", "sky"):
        print("1) سماء الغروب:")
        build_sky()
    if what in ("all", "tex"):
        print("2) النُسخ الصحراوية (Poly Haven CC0):")
        build_textures()
        bake_road_marks()
        print("3) نباتات صحراوية إجرائية:")
        veg_sprites()
    if what in ("all", "terrain"):
        print("4) التضاريس الساحلية:")
        near, X, Z = build_grid(NEAR_N, NEAR_STEP, "قريبة")
        far, XF, ZF = build_grid(FAR_N, FAR_STEP, "بعيدة")
        print("   مدى الارتفاع: قريب %.0f → %.0f م  بعيد %.0f → %.0f م"
              % (near.min(), near.max(), far.min(), far.max()))
        px, pz, N, step, total = track_points()
        print("   الحلبة: N=%d طول %.2f كم" % (N, total / 1000.0))
        prof = BW.road_profile(near, px, pz, N, step)
        grade = np.abs(np.diff(np.append(prof, prof[0]))) / step
        print("   ميل الطريق: أقصى %.1f%% متوسط %.1f%%  ارتفاع %.0f→%.0f م"
              % (grade.max() * 100, grade.mean() * 100, prof.min(), prof.max()))
        baked = BW.bake(near, px, pz, prof, N, step, NEAR_N, NEAR_STEP)
        sun = json.load(open(os.path.join(OUT, "sun.json")))
        sunv = (sun["sunX"], sun["sunY"], sun["sunZ"])
        print("5) الظلال:")
        shN, shF = shade_maps(baked, far, sunv)
        print("6) الكتابة:")
        BW.write_heightmap(os.path.join(OUT, "heightmap.bin"), baked, NEAR_STEP, shN)
        BW.write_heightmap(os.path.join(OUT, "heightmap_far.bin"), far, FAR_STEP, shF)
        BW.write_profile(os.path.join(OUT, "track_profile.bin"), prof, step)
        preview_png(baked, NEAR_STEP, os.path.join(OUT, "preview_terrain.jpg"), shN)
        preview_png(far, FAR_STEP, os.path.join(OUT, "preview_far.jpg"), shF)
        np.save(os.path.join(BW.CACHE, "desert_profile.npy"), prof)
        np.save(os.path.join(BW.CACHE, "desert_centerline.npy"), np.stack([px, pz]))
    print("تم.")


if __name__ == "__main__":
    main()
