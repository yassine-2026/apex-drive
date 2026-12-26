#!/usr/bin/env python3
"""يبني عالم اللعبة من بيانات حقيقية:
  1) تضاريس من DEM حقيقي (Mapzen Terrarium / AWS Open Data) حول Passo Falzarego في الدولوميت.
  2) مسار الحلبة يُسقَط على التضاريس الحقيقية مع تسوية الممر (cut & fill) وحد أقصى للميل 9%.
  3) نسيج أسفلت/عشب/صخر حقيقي من Poly Haven (CC0) + سماء HDRI حقيقية من جبال الألب.

المخرجات في app/assets/world/.
"""
import io
import json
import math
import os
import sys

import numpy as np
import av

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from dem import get_tile, decode_png, tile_xy, terrarium_height  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "app", "assets", "world")
CACHE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "tiles")
UA = {"User-Agent": "ApexDriveGame/1.0"}

LAT, LON = 46.54788, 11.66800          # Val di Fassa — الدولوميت، إيطاليا
NEAR_N = 901                            # عقد التضاريس القريبة 901×901
NEAR_STEP = 2.1                         # متر بين العقد  (≈1.89 كم)
FAR_N = 401                             # شبكة بعيدة 401×401
FAR_STEP = 12.0                         # متر  (≈4.8 كم)  
MAX_GRADE = 0.09                        # أقصى ميل طولي للطريق

TAU = math.pi * 2


# ------------------------------------------------------------------ helpers
def dem_sample(lat, lon, z):
    x, y = tile_xy(lat, lon, z)
    tx, ty = int(x), int(y)
    img = decode_png(get_tile(z, tx, ty))
    h = terrarium_height(img)
    fx = (x - tx) * 256.0
    fy = (y - ty) * 256.0
    x0, y0 = int(fx), int(fy)
    ax, ay = fx - x0, fy - y0
    x1 = min(255, x0 + 1)
    y1 = min(255, y0 + 1)
    return float(h[y0, x0] * (1 - ax) * (1 - ay) + h[y0, x1] * ax * (1 - ay)
                 + h[y1, x0] * (1 - ax) * ay + h[y1, x1] * ax * ay)


def build_dem_grid(n, step, zoom, cache_name):
    p = os.path.join(CACHE, cache_name)
    if os.path.exists(p):
        d = np.load(p)
        if d.shape == (n, n):
            print("   (ذاكرة) %s %s" % (cache_name, d.shape))
            return d
    # ‏مركز الشبكة على (LAT,LON)، الإحداثيات المحلية x شرق، z جنوب
    m_per_deg_lat = 111132.0
    m_per_deg_lon = 111320.0 * math.cos(math.radians(LAT))
    half = (n - 1) * step / 2.0
    # ‏نطاق خطوط الطول/العرض المطلوب
    lat0 = LAT + half / m_per_deg_lat
    lat1 = LAT - half / m_per_deg_lat
    lon0 = LON - half / m_per_deg_lon
    lon1 = LON + half / m_per_deg_lon
    x0, y0 = tile_xy(lat0, lon0, zoom)
    x1, y1 = tile_xy(lat1, lon1, zoom)
    tx0, ty0, tx1, ty1 = int(x0), int(y0), int(x1), int(y1)
    nx, ny = tx1 - tx0 + 1, ty1 - ty0 + 1
    print("   تحميل DEM z%d: %d×%d بلاطة" % (zoom, nx, ny))
    canvas = np.zeros((ny * 256, nx * 256), dtype=np.float32)
    for j in range(ny):
        for i in range(nx):
            img = decode_png(get_tile(zoom, tx0 + i, ty0 + j))
            canvas[j * 256:(j + 1) * 256, i * 256:(i + 1) * 256] = terrarium_height(img)
    g = np.zeros((n, n), dtype=np.float32)
    for j in range(n):
        lat_j = lat0 - (j * step) / m_per_deg_lat
        for i in range(n):
            lon_i = lon0 + (i * step) / m_per_deg_lon
            gx, gy = tile_xy(lat_j, lon_i, zoom)
            px = (gx - tx0) * 256.0
            py = (gy - ty0) * 256.0
            ix, iy = int(px), int(py)
            ax, ay = px - ix, py - iy
            ix1 = min(canvas.shape[1] - 1, ix + 1)
            iy1 = min(canvas.shape[0] - 1, iy + 1)
            g[j, i] = (canvas[iy, ix] * (1 - ax) * (1 - ay) + canvas[iy, ix1] * ax * (1 - ay)
                       + canvas[iy1, ix] * (1 - ax) * ay + canvas[iy1, ix1] * ax * ay)
    np.save(p, g)
    return g


# ------------------------------------------------------------------ الحلبة
def track_points():
    """نسخة مطابقة تماماً لـ Core.Track في الجافا (خطوة 2.0 م)."""
    RAW = 2400
    rx = np.zeros(RAW)
    rz = np.zeros(RAW)
    for i in range(RAW):
        th = TAU * i / RAW
        r = (615 + 138 * math.sin(3 * th) + 66 * math.sin(5 * th + 1.15)
             + 34 * math.cos(2 * th - 0.4) + 18 * math.sin(9 * th + 2.1))
        rx[i] = math.cos(th) * r
        rz[i] = math.sin(th) * r
    rd = np.hypot(np.roll(rx, -1) - rx, np.roll(rz, -1) - rz)
    total = float(rd.sum())
    N = max(64, int(total / 2.0))
    step = total / N
    px = np.zeros(N)
    pz = np.zeros(N)
    seg = 0
    segpos = 0.0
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


def bilinear(grid, n, step, x, z):
    """x,z إحداثيات عالمية (متر) → ارتفاع من الشبكة المتمركزة على الأصل."""
    half = (n - 1) * step / 2.0
    fx = (x + half) / step
    fz = (z + half) / step
    if fx < 0 or fz < 0 or fx >= n - 1 or fz >= n - 1:
        return None
    ix, iz = int(fx), int(fz)
    ax, az = fx - ix, fz - iz
    return float(grid[iz, ix] * (1 - ax) * (1 - az) + grid[iz, ix + 1] * ax * (1 - az)
                 + grid[iz + 1, ix] * (1 - ax) * az + grid[iz + 1, ix + 1] * ax * az)


def road_profile(near, px, pz, N, step):
    """ارتفاع الطريق الحقيقي: عيّنات DEM على المحور ثم تنعيم واسع + حدّ الميل."""
    raw = np.zeros(N)
    for i in range(N):
        h = bilinear(near, NEAR_N, NEAR_STEP, px[i], pz[i])
        raw[i] = h if h is not None else float(near.mean())
    # تنعيم دوري واسع (سيغما ≈ 220 م) — يمحو الانحدارات الحادة ويقرّب الطريق من متوسط الوادي
    sig = 220.0 / step
    k = np.exp(-0.5 * (np.arange(-int(4 * sig), int(4 * sig) + 1) / sig) ** 2)
    k /= k.sum()
    pad = int(4 * sig)
    y = np.convolve(np.concatenate([raw[-pad:], raw, raw[:pad]]), k, mode="same")[pad:-pad]
    # فرض حدّ الميل الأقصى بشكل تكراري (كل العمليات دورية)
    for _ in range(600):
        g = (np.roll(y, -1) - y) / step
        over = np.abs(g) - MAX_GRADE
        if not (over > 1e-4).any():
            break
        y = y + 0.30 * np.sign(g) * np.minimum(over, np.abs(g)) * step
        y = 0.6 * y + 0.4 * 0.5 * (np.roll(y, 1) + np.roll(y, -1))
    # تنعيم خفيف أخير
    k2 = np.exp(-0.5 * (np.arange(-18, 19) / 7.0) ** 2)
    k2 /= k2.sum()
    y = np.convolve(np.concatenate([y[-24:], y, y[:24]]), k2, mode="same")[24:-24]
    return y


def bake(near, px, pz, profile, N, step, n, gstep):
    """يبني خريطة الارتفاع النهائية: تضاريس حقيقية + ممر طريق مسوّى (cut & fill) بدون أي جدار.

    الطريقة السابقة كانت تُعدّل العقد القريبة فقط (حتى 29 م) ثم تتوقف، فيبقى فرق ارتفاع
    حقيقي بين الممر والتضاريس المحيطة → «ستارة» عمودية على جانب الطريق.
    الآن نحسب مسافة وحقل ارتفاع الطريق على كل الشبكة (تحويل مسافة دقيق) ثم ندمج
    بانحدار متدرّج يحترم الطبيعة: القطع/الردم يمتد أفقياً بمقدار يتناسب مع فرق الارتفاع.
    """
    from scipy.ndimage import distance_transform_edt

    nz, nx = near.shape
    half = (n - 1) * gstep / 2.0
    # 1) رسم محور الطريق على شبكة المخرجات مع ارتفاعه
    mask = np.zeros((n, n), dtype=bool)
    hroad = np.zeros((n, n), dtype=np.float64)
    ii = np.clip(np.round((px + half) / gstep).astype(int), 0, n - 1)
    jj = np.clip(np.round((pz + half) / gstep).astype(int), 0, n - 1)
    mask[jj, ii] = True
    # لا تُفقد أي عقدة (نقطتان في نفس الخلية → نحتفظ بمتوسط الارتفاع)
    acc = np.zeros((n, n)); cnt = np.zeros((n, n))
    np.add.at(acc, (jj, ii), profile)
    np.add.at(cnt, (jj, ii), 1.0)
    hroad = np.where(cnt > 0, acc / np.maximum(cnt, 1.0), 0.0)

    # 2) مسافة أفقية حقيقية لكل عقدة + ارتفاع الطريق الأقرب
    d, idx = distance_transform_edt(~mask, return_indices=True)
    d = d * gstep
    hr = hroad[idx[0], idx[1]]

    # 3) دمج متدرّج: عرض الانتقال ينمو مع فرق الارتفاع (انحدار ≈ 30%)
    FLAT = 9.4
    diff = near - hr
    fall = np.clip(26.0 + np.abs(diff) * 3.2, 26.0, 260.0)
    t = np.clip((d - FLAT) / np.maximum(fall - FLAT, 1.0), 0.0, 1.0)
    t = t * t * (3.0 - 2.0 * t)
    # كتف الطريق: أخفض 25 سم تحت الأسفلت ثم خندق خفيف (تصريف) ثم يبدأ الصعود
    shoulder = hr - 0.25 - np.minimum(0.16 * (d - FLAT), 1.4)
    out = shoulder * (1.0 - t) + near * t
    out = np.where(d <= FLAT, hr - 0.25, out)
    # 4) تنعيم موضعي خفيف لمنع أي نتوء حاد على حواف الممر
    flat = 1.0 - t
    k = np.array([[1.0, 2.0, 1.0], [2.0, 4.0, 2.0], [1.0, 2.0, 1.0]])
    k /= k.sum()
    from scipy.ndimage import convolve
    sm = convolve(out, k, mode="nearest")
    w = np.clip((flat - 0.35) / 0.65, 0.0, 1.0) * 0.8
    out = out * (1.0 - w) + sm * w
    out = np.where(d <= FLAT, hr - 0.25, out)
    print("   الممر: أقصى انحدار جانبي %.0f%%  عرض الانتقال الأقصى %.0f م"
          % (100 * float(np.max(np.abs(diff) / np.maximum(fall, 1.0))), float(fall.max())))
    print("   عُدّلت %d عقدة حول الممر" % int((d <= fall).sum()))
    return out


# ------------------------------------------------------------------ الكتابة
def write_heightmap(path, grid, step, shade=None):
    n = grid.shape[0]
    base = float(np.floor(grid.min())) - 5.0
    q = np.clip(np.round((grid - base) * 100.0), 0, 65535).astype("<u2")
    if shade is None:
        shade = np.full((n, n), 255, dtype=np.uint8)
    sh = np.clip(np.round(shade * 255.0), 0, 255).astype(np.uint8)
    with open(path, "wb") as f:
        f.write(b"AHM2")
        f.write(np.array([n], dtype="<i4").tobytes())
        f.write(np.array([step, base], dtype="<f4").tobytes())
        f.write(q.tobytes())
        f.write(sh.tobytes())
    print("   %s : %d×%d خطوة %.2f م  قاعدة %.1f م  %.1f كB"
          % (os.path.basename(path), n, n, step, base, os.path.getsize(path) / 1024.0))


def sun_shadow(grid, step, sun):
    """ظل الشمس من التضاريس الحقيقية: ray-march باتجاه الشمس على الشبكة.

    grid[row, col] حيث row ↔ z و col ↔ x.  الشمس s=(sx,sy,sz) نحو السماء.
    النقطة مظللة إذا اصطدم الشعاع P+t*s بتضاريس أعلى منه.
    """
    sx, sy, sz = sun
    n = grid.shape[0]
    if sy <= 0.05:
        return np.full(grid.shape, 0.35, dtype=np.float32)
    ii, jj = np.meshgrid(np.arange(n), np.arange(n), indexing="ij")
    shadow = np.zeros((n, n), dtype=np.float32)
    kx = sx / sy            # أعمدة لكل خطوة رأسية
    kz = sz / sy
    for k in range(1, 520):
        h = k * step                    # ارتفاع الشعاع فوق نقطة البداية
        col2 = np.clip(np.round(jj + kx * k).astype(np.int32), 0, n - 1)
        row2 = np.clip(np.round(ii + kz * k).astype(np.int32), 0, n - 1)
        occl = (grid[row2, col2] - grid) > h
        if occl.any():
            # ظل ناعم: كلما كان الحاجز أبعد كان الظل أضعف (نصف ظل)
            shadow = np.maximum(shadow, np.where(occl, np.exp(-k / 140.0), 0.0))
    return np.clip(1.0 - shadow * 1.35, 0.22, 1.0)


def sky_occlusion(grid, step):
    """إضاءة بيئية تقريبية من تقوّس التضاريس (AO) — تُضاف على ظل الشمس."""
    n = grid.shape[0]
    occ = np.zeros_like(grid, dtype=np.float32)
    dirs = [(1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (-1, -1), (1, -1), (-1, 1)]
    cnt = 0
    for r_m in (3.0, 9.0, 22.0, 55.0, 130.0):
        r = max(1, int(r_m / step))
        for (dx, dz) in dirs:
            col2 = np.clip(np.arange(n)[None, :] + dx * r, 0, n - 1)
            row2 = np.clip(np.arange(n)[:, None] + dz * r, 0, n - 1)
            tan = (grid[row2, col2] - grid) / (r * step)
            occ += np.clip(tan, 0.0, 3.0)
        cnt += len(dirs)
    occ /= cnt
    ao = np.clip(1.0 - occ * 1.15, 0.35, 1.0)
    return ao


def build_sky_geom():
    """يجهّز بيانات الشمس أولاً حتى نتمكن من احتساب الظلال."""
    p = os.path.join(OUT, "sun.json")
    if os.path.exists(p):
        d = json.load(open(p))
        return (d["sunX"], d["sunY"], d["sunZ"])


def write_profile(path, profile, step):
    with open(path, "wb") as f:
        f.write(b"ATP1")
        f.write(np.array([profile.size], dtype="<i4").tobytes())
        f.write(np.array([step], dtype="<f4").tobytes())
        f.write(profile.astype("<f4").tobytes())
    print("   %s : %d نقطة  %.1f كB" % (os.path.basename(path), profile.size,
                                        os.path.getsize(path) / 1024.0))


# ------------------------------------------------------------------ نُسخ
def fetch(url, name):
    p = os.path.join(CACHE, name)
    if os.path.exists(p) and os.path.getsize(p) > 2000:
        return p
    import urllib.request
    d = urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=180).read()
    open(p, "wb").write(d)
    return p


def to_jpg(src_bytes, out_path, width=None, height=None, quality=88):
    c = av.open(io.BytesIO(src_bytes))
    s = c.streams.video[0]
    frames = [f for f in c.decode(s)]
    if not frames:
        raise SystemExit("فشل فك الصورة")
    img = frames[0].to_ndarray(format="rgb24")
    h, w = img.shape[:2]
    if width is None:
        width = w
    if height is None:
        height = round(h * width / w)
    oc = av.open(out_path, "w")
    st = oc.add_stream("mjpeg", rate=1)
    st.width = width
    st.height = height
    st.pix_fmt = "yuvj420p"
    st.options = {"qscale": str(max(2, min(20, int((100 - quality) / 4))))}
    import fractions
    st.time_base = fractions.Fraction(1, 1)
    f = av.VideoFrame.from_ndarray(img, format="rgb24").reformat(width=width, height=height)
    for pkt in st.encode(f):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()


def polyhaven(name, kind, size, fmt="jpg"):
    d = json.load(__import__("urllib.request", fromlist=["x"]).urlopen(
        __import__("urllib.request", fromlist=["x"]).Request(
            "https://api.polyhaven.com/files/" + name, headers=UA), timeout=90))
    return d[kind][size][fmt]


def download_textures():
    import urllib.request
    tex = os.path.join(OUT, "tex")
    os.makedirs(tex, exist_ok=True)
    jobs = [
        # (asset, kind, size, ملف الخروج, عرض)
        ("asphalt_04", "Diffuse", "4k", "road_albedo.jpg", 2048),
        ("asphalt_04", "nor_gl", "4k", "road_normal.jpg", 2048),
        ("asphalt_04", "Rough", "4k", "road_rough.jpg", 1024),
        ("aerial_grass_rock", "Diffuse", "4k", "ground_albedo.jpg", 2048),
        ("aerial_grass_rock", "nor_gl", "4k", "ground_normal.jpg", 2048),
        ("aerial_grass_rock", "Rough", "4k", "ground_rough.jpg", 1024),
        ("rocky_terrain_02", "Diffuse", "4k", "rock_albedo.jpg", 2048),
        ("rocky_terrain_02", "nor_gl", "4k", "rock_normal.jpg", 2048),
    ]
    for asset, kind, size, out_name, w in jobs:
        info = polyhaven(asset, kind, size)
        url = info["url"] if isinstance(info, dict) else info
        raw = fetch(url, asset + "_" + kind + "_" + size + "." + url.rsplit(".", 1)[-1])
        to_jpg(open(raw, "rb").read(), os.path.join(tex, out_name), width=w)
        print("   %-20s %6.1f كB  (%s %s)" % (out_name,
              os.path.getsize(os.path.join(tex, out_name)) / 1024.0, asset, size))


def blur3(img, passes=2):
    """تنعيم خفيف لنسيج الأسفلت — يقلل التلألؤ والتخطيط عند الزوايا الحادة."""
    a = img.astype(np.float32)
    for _ in range(passes):
        b = a.copy()
        b[1:-1, 1:-1] = (a[:-2, 1:-1] + a[2:, 1:-1] + a[1:-1, :-2] + a[1:-1, 2:] + a[1:-1, 1:-1] * 2.0) / 6.0
        a = b
    return a


def bake_road_markings():
    """يرسم خطوط الطريق على نسيج الأسفلت (حافتان بيضاوان + منتصف متقطع)."""
    p = os.path.join(OUT, "tex", "road_albedo.jpg")
    c = av.open(p)
    img = [f for f in c.decode(c.streams.video[0])][0].to_ndarray(format="rgb24")
    h, w = img.shape[:2]
    img = img.astype(np.float32)
    # الأسفلت الحقيقي قد يكون فاتحاً/غامقاً — نعيد ضبطه لإضاءة اللعبة
    img = np.clip((img - 58.0) * 0.86 + 34.0, 0, 255)   # أسفلت أغمق وأقرب للواقع
    img = blur3(img, 2)
    white = np.array([198.0, 198.0, 190.0], dtype=np.float32)
    x = np.arange(w)
    # حافتان (الطريق يمتد على كامل العرض)
    for c0, c1 in [(0.020, 0.045), (0.955, 0.980)]:
        m = (x >= c0 * w) & (x < c1 * w)
        img[:, m, :] = img[:, m, :] * 0.42 + white * 0.58
    # منتصف متقطع: دورتان في التكرار — خط 3 م وفراغ 6 م (تكرار النسيج كل 18 م)
    m = (x > 0.490 * w) & (x < 0.510 * w)
    y = np.arange(h)
    cyc = 9.0                                   # مدة الدورة بالمتر
    pos_m = (y / h) * 18.0
    dash = ((pos_m % cyc) < 3.0)
    seg = img[:, m, :]
    seg[dash] = seg[dash] * 0.22 + white * 0.78
    img[:, m, :] = seg
    # انحراف بسيط في حافة الخط (تآكل واقعي)
    seg[:, :, :] = seg
    out = os.path.join(OUT, "tex", "road_albedo.jpg")
    oc = av.open(out, "w")
    st = oc.add_stream("mjpeg", rate=1)
    st.width, st.height, st.pix_fmt = w, h, "yuvj420p"
    st.options = {"qscale": "2"}
    import fractions
    st.time_base = fractions.Fraction(1, 1)
    f = av.VideoFrame.from_ndarray(np.clip(img, 0, 255).astype(np.uint8), format="rgb24")
    for pkt in st.encode(f):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()
    print("   خطوط الطريق مرسومة على الأسفلت")


def build_sky():
    import urllib.request
    d = json.load(urllib.request.urlopen(urllib.request.Request(
        "https://api.polyhaven.com/files/alps_field", headers=UA), timeout=90))
    url = d["hdri"]["2k"]["hdr"]["url"]
    raw = fetch(url, "alps_field_2k.hdr")
    c = av.open(raw)
    img = [f for f in c.decode(c.streams.video[0])][0].to_ndarray(format="gbrpf32le")
    img = np.maximum(img, 0.0)
    H, W = img.shape[:2]
    # اتجاه الشمس = أسطع نقطة
    lum = img[:, :, 0] * 0.3 + img[:, :, 1] * 0.6 + img[:, :, 2] * 0.1
    iy, ix = np.unravel_index(np.argmax(lum), lum.shape)
    u = (ix + 0.5) / W
    v = (iy + 0.5) / H
    el = math.pi * (0.5 - v)
    az = TAU * (u - 0.5)
    sx = math.cos(el) * math.sin(az)
    sy = math.sin(el)
    sz = -math.cos(el) * math.cos(az)
    # تومان-مابينغ بسيط (Reinhard) ثم ترميز JPEG
    exp = 1.60
    x = img * exp
    t = x / (1.0 + x)
    t = np.power(np.clip(t, 0, 1), 1 / 2.2)
    out_img = np.clip(t * 255.0, 0, 255).astype(np.uint8)
    out_path = os.path.join(OUT, "tex", "sky.jpg")
    oc = av.open(out_path, "w")
    st = oc.add_stream("mjpeg", rate=1)
    st.width, st.height, st.pix_fmt = W, H, "yuvj420p"
    st.options = {"qscale": "3"}
    import fractions
    st.time_base = fractions.Fraction(1, 1)
    f = av.VideoFrame.from_ndarray(out_img, format="rgb24")
    for pkt in st.encode(f):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()
    info = {"sunX": sx, "sunY": sy, "sunZ": sz, "elevDeg": math.degrees(el),
            "azimDeg": math.degrees(az), "width": W, "height": H,
            "source": "Poly Haven — alps_field (CC0)"}
    open(os.path.join(OUT, "sun.json"), "w").write(json.dumps(info, indent=2))
    print("   sky.jpg %dx%d  شمس: ارتفاع %.1f° سمت %.1f°" % (W, H, math.degrees(el), math.degrees(az)))


def preview_shade(sh, path):
    n = sh.shape[0]
    rgb = np.stack([sh, sh * 0.98, sh * 0.95], -1)
    oc = av.open(path, "w")
    st = oc.add_stream("mjpeg", rate=1)
    st.width, st.height, st.pix_fmt = n, n, "yuvj420p"
    import fractions
    st.time_base = fractions.Fraction(1, 1)
    f = av.VideoFrame.from_ndarray((np.clip(rgb, 0, 1) * 255).astype(np.uint8), format="rgb24")
    for pkt in st.encode(f):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()


def preview(grid, path, step):
    """صورة ظل-تضاريس للتحقق البصري."""
    n = grid.shape[0]
    gy, gx = np.gradient(grid, step)
    inv = 1.0 / np.sqrt(gx * gx + gy * gy + 1.0)
    lx, ly, lz = 0.52, 0.58, 0.63
    sh = np.clip((-gx * lx - gy * ly + lz) * inv * 1.15, 0.03, 1.0)
    h = (grid - grid.min()) / max(1e-6, grid.max() - grid.min())
    rgb = np.stack([sh * (0.35 + 0.5 * h), sh * (0.45 + 0.4 * h), sh * (0.3 + 0.45 * h)], -1)
    rgb = np.clip(rgb, 0, 1)
    oc = av.open(path, "w")
    st = oc.add_stream("mjpeg", rate=1)
    st.width, st.height, st.pix_fmt = n, n, "yuvj420p"
    st.options = {"qscale": "3"}
    import fractions
    st.time_base = fractions.Fraction(1, 1)
    f = av.VideoFrame.from_ndarray((rgb * 255).astype(np.uint8), format="rgb24")
    for pkt in st.encode(f):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()


def main():
    os.makedirs(OUT, exist_ok=True)
    print("1) شبكة التضاريس القريبة (DEM حقيقي):")
    near = build_dem_grid(NEAR_N, NEAR_STEP, 15, "grid_near_15.npy")
    print("   مدى الارتفاع: %.0f → %.0f م  (فرق %.0f م)"
          % (near.min(), near.max(), near.max() - near.min()))
    print("2) شبكة بعيدة (أفق حقيقي):")
    far = build_dem_grid(FAR_N, FAR_STEP, 13, "grid_far_13.npy")
    print("   مدى الارتفاع: %.0f → %.0f م" % (far.min(), far.max()))
    print("3) مسار الحلبة:")
    px, pz, N, step, total = track_points()
    print("   N=%d  طول=%.2f كم  خطوة=%.2f م" % (N, total / 1000.0, step))
    prof = road_profile(near, px, pz, N, step)
    grade = np.abs(np.diff(np.append(prof, prof[0]))) / step
    print("   ميل الطريق: أقصى %.1f%%  متوسط %.1f%%" % (grade.max() * 100, grade.mean() * 100))
    print("   نطاق ارتفاع الطريق: %.0f → %.0f م" % (prof.min(), prof.max()))
    print("4) تسوية الممر ودمج التضاريس:")
    baked = bake(near, px, pz, prof, N, step, NEAR_N, NEAR_STEP)
    preview(baked, os.path.join(OUT, "preview_terrain.jpg"), NEAR_STEP)
    print("5) السماء HDRI الحقيقية (أولاً لمعرفة اتجاه الشمس):")
    build_sky()
    sun = build_sky_geom()
    print("   الشمس: (%.3f, %.3f, %.3f)" % sun)
    print("6) احتساب ظل التضاريس من الشمس الحقيقية:")
    sh_near = np.minimum(sun_shadow(baked, NEAR_STEP, sun), sky_occlusion(baked, NEAR_STEP))
    sh_far = np.minimum(sun_shadow(far, FAR_STEP, sun), sky_occlusion(far, FAR_STEP))
    print("   متوسط الإضاءة المُخبوزة: %.2f  (أدنى %.2f)" % (float(sh_near.mean()), float(sh_near.min())))
    preview_shade(sh_near, os.path.join(OUT, "preview_shade.jpg"))
    print("7) كتابة الملفات:")
    write_heightmap(os.path.join(OUT, "heightmap.bin"), baked, NEAR_STEP, sh_near)
    write_heightmap(os.path.join(OUT, "heightmap_far.bin"), far, FAR_STEP, sh_far)
    write_profile(os.path.join(OUT, "track_profile.bin"), prof, step)
    print("8) النُسخ الحقيقية (Poly Haven CC0):")
    download_textures()
    bake_road_markings()
    np.save(os.path.join(CACHE, "profile.npy"), prof)
    np.save(os.path.join(CACHE, "centerline.npy"), np.stack([px, pz]))
    print("تم.")


if __name__ == "__main__":
    main()
