"""يبحث عن هضبة جبلية حقيقية (تضاريس معقولة الميل) مع قمم قريبة للمنظر."""
import math
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from dem import get_tile, decode_png, tile_xy, terrarium_height  # noqa: E402

Z = 12
LAT0, LAT1 = 46.30, 46.82
LON0, LON1 = 11.55, 12.35

x0, y0 = tile_xy(LAT1, LON0, Z)
x1, y1 = tile_xy(LAT0, LON1, Z)
tx0, ty0, tx1, ty1 = int(x0), int(y0), int(x1), int(y1)
nx, ny = tx1 - tx0 + 1, ty1 - ty0 + 1
print("بلاطات %d×%d عند z%d" % (nx, ny, Z))
canvas = np.zeros((ny * 256, nx * 256), dtype=np.float32)
for j in range(ny):
    for i in range(nx):
        p = get_tile(Z, tx0 + i, ty0 + j)
        canvas[j * 256:(j + 1) * 256, i * 256:(i + 1) * 256] = terrarium_height(decode_png(p))

# حجم البكسل بالأمتار
m_per_deg_lat = 111132.0
m_per_deg_lon = 111320.0 * math.cos(math.radians((LAT0 + LAT1) / 2))
px_lat = 360.0 / (2 ** Z) / 256 * m_per_deg_lat
px_lon = 360.0 / (2 ** Z) / 256 * m_per_deg_lon
print("حجم البكسل: %.1f م (شرق) × %.1f م (شمال)" % (px_lon, px_lat))

R = 950.0
ky = max(1, int(R / px_lat))
kx = max(1, int(R / px_lon))

# صندوق منزلق (max/min) بحجم 2R
from numpy.lib.stride_tricks import sliding_window_view
pad = np.pad(canvas, ((ky, ky), (kx, kx)), mode="edge")
win = sliding_window_view(pad, (2 * ky + 1, 2 * kx + 1))
relief = win.max(axis=(2, 3)) - win.min(axis=(2, 3))
print("شكل خريطة التضرس:", relief.shape)

flat = (relief < 130) & (canvas > 1500)
ys, xs = np.where(flat)
print("نقاط مسطّحة مرشّحة:", len(ys))
if len(ys) == 0:
    sys.exit("لا نتائج")

# تجميع إلى مجموعات واختيار الأفضل
order = np.argsort(relief[ys, xs])
picked = []
for k in order:
    j, i = ys[k], xs[k]
    if any(abs(j - p[0]) < 40 and abs(i - p[1]) < 40 for p in picked):
        continue
    picked.append((j, i, float(relief[j, i]), float(canvas[j, i])))
    if len(picked) >= 8:
        break

print("\nأفضل المواقع:")
for (j, i, r, h) in picked:
    gx = tx0 + (i + 0.5) / 256.0
    gy = ty0 + (j + 0.5) / 256.0
    n = 2 ** Z
    lon = gx / n * 360.0 - 180.0
    lat = math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * gy / n))))
    # تضرس داخل 4.8 كم (للمنظر)
    jy0, jy1 = max(0, j - int(4800 / px_lat)), min(canvas.shape[0], j + int(4800 / px_lat))
    jx0, jx1 = max(0, i - int(4800 / px_lon)), min(canvas.shape[1], i + int(4800 / px_lon))
    near = canvas[jy0:jy1, jx0:jx1]
    print("  %.5f, %.5f  ارتفاع %.0f م  تضرس 1.9كم %.0f م  تضرس 4.8كم %.0f م"
          % (lat, lon, h, r, near.max() - near.min()))
