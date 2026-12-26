"""يضبط سماء HDRI على اتجاه الشمس المستخدم في المحرّك (10° ارتفاعاً، 96° سمتاً)
ويطبّق تدريجاً دافئاً للساعة الذهبية. الكتابة على نفس الملف world/tex/sky.jpg."""
import av, fractions, math, sys
import numpy as np

SRC = 'app/assets/world/tex/sky.jpg'
SUN_ELEV = 10.0
SUN_AZIM = 96.0     # نفس اتجاه المتجه (cos, sin) في Renderer.SUN

def load(p):
    c = av.open(p)
    return [f for f in c.decode(c.streams.video[0])][0].to_ndarray(format='rgb24').astype(np.float32) / 255.0

def save(p, img):
    oc = av.open(p, 'w')
    st = oc.add_stream('mjpeg', rate=1)
    st.width, st.height, st.pix_fmt = img.shape[1], img.shape[0], 'yuvj420p'
    st.options = {'qscale': '2', 'qmin': '1', 'qmax': '4'}
    st.time_base = fractions.Fraction(1, 1)
    frame = av.VideoFrame.from_ndarray((np.clip(img, 0, 1) * 255).astype(np.uint8), format='rgb24')
    for pkt in st.encode(frame):
        oc.mux(pkt)
    for pkt in st.encode():
        oc.mux(pkt)
    oc.close()

img = load(SRC)
H, W, _ = img.shape
lum = img @ np.array([0.299, 0.587, 0.114], dtype=np.float32)

# --- 1) موضع الشمس الحقيقي = مركز أثقل بقعة ساطعة فوق الأفق
# قرص الشمس: أقصى سطوع خام داخل نطاق الأفق (بعد تنعيم صغير لتجاهل ضجيج JPEG)
band = lum[int(H * 0.28):int(H * 0.52)]
k = 3
pad = np.pad(band, ((k, k), (k, k)), mode='edge')
sm = np.zeros_like(band)
for i in range(2 * k + 1):
    for j in range(2 * k + 1):
        sm += pad[i:i + band.shape[0], j:j + band.shape[1]]
sm /= (2 * k + 1) ** 2
y0, x0 = np.unravel_index(int(np.argmax(sm)), sm.shape)
y0 += int(H * 0.28)
u_sun = x0 / (W - 1)
v_sun = y0 / (H - 1)
print('الشمس الحالية: u=%.4f v=%.4f (ارتفاع %.1f°، سمت %.1f°)' % (
    u_sun, v_sun, (0.5 - v_sun) * 180, (u_sun - 0.5) * 360))

# اتجاه الشمس كما في المحرّك: (0.9936, 0.1736, -0.1051)
SX, SY, SZ = 0.9936, 0.1736, -0.1051
u_t = math.atan2(SZ, SX) / (2 * math.pi) + 0.5
v_t = math.acos(SY) / math.pi
print('الهدف: u=%.4f v=%.4f' % (u_t, v_t))

# --- 2) إزاحة أفقية (التفاف) لضبط السمت بدقة
shift = int(round((u_sun - u_t) * W))
img = np.roll(img, shift, axis=1)
v_sun_after = v_sun

# --- 3) إعادة تعيين رأسية متعدّدة القطع: تثبيت الأفق عند 0.5 ووضع الشمس عند v_t
rows = np.arange(H, dtype=np.float32) / (H - 1)
src = np.empty_like(rows)
for i, v in enumerate(rows):
    if v <= v_t:
        src[i] = v * (v_sun_after / max(v_t, 1e-4))
    elif v <= 0.5:
        src[i] = v_sun_after + (v - v_t) * ((0.5 - v_sun_after) / max(0.5 - v_t, 1e-4))
    else:
        src[i] = v
idx = np.clip((src * (H - 1)).astype(np.int32), 0, H - 1)
img = img[idx]

# --- 4) تدريج دافئ + تعميق النصف السفلي (انعكاس البحر)
v01 = (np.arange(H, dtype=np.float32) / (H - 1))[:, None, None]
warm_top = np.array([0.96, 0.99, 1.05], np.float32)
warm_hor = np.array([1.16, 1.03, 0.88], np.float32)
t = np.clip(v01 / 0.46, 0, 1) ** 0.85
grade = warm_top * (1 - t) + warm_hor * t
img *= grade
# تحت الأفق: تحويل تدريجي لوني إلى بحر داكن دافئ
# تحت الأفق: تعويض تحليلي ناعم (انعكاس بحر) — يمنع أي شرائط أو خطوط
seaMask = (v01 >= 0.5).astype(np.float32)
ts = np.clip((v01 - 0.5) / 0.34, 0, 1) ** 0.62
warm = np.array([0.58, 0.44, 0.31], np.float32)
deep = np.array([0.052, 0.088, 0.115], np.float32)
sea = warm[None, None, :] * (1 - ts) + deep[None, None, :] * ts
du_s = (np.arange(W, dtype=np.float32)[None, :] / (W - 1) - u_t) * 2.0
vv = (np.arange(H, dtype=np.float32) / (H - 1))[:, None]
glit = np.exp(-(du_s / 0.085) ** 2) * np.exp(-np.clip(vv - 0.5, 0, 9) / 0.055)
sea = sea + glit[:, :, None] * np.array([1.0, 0.68, 0.36], np.float32) * 0.85
img = img * (1 - seaMask) + sea * seaMask
# تعزيز الهالة الدافئة حول الشمس
yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
du = (xx / (W - 1) - u_t) * 2.0          # تصحيح نسبة الأبعاد
dv = (yy / (H - 1) - v_t)
r = np.sqrt(du * du + dv * dv)
glow = np.exp(-(r / 0.085) ** 2) * 1.35 + np.exp(-(r / 0.26) ** 2) * 0.30
img += glow[:, :, None] * np.array([1.0, 0.72, 0.42], np.float32) * (yy[:, :, None] < H * 0.62)
# إزالة خط التماس الأفقي (u=0/u=1): جعل الحافتين متطابقتين بتدرّج
k = 20
for i in range(k):
    w = (k - i) / (k + 1.0)
    a = img[:, i, :].copy()
    b = img[:, W - 1 - i, :].copy()
    c = a * (1 - w) + b * w
    img[:, i, :] = c
    img[:, W - 1 - i, :] = c

# تباين لطيف
img = np.clip(img, 0.0, 1.6)
img = img ** 0.96
img = np.clip(img, 0, 1)
save(SRC, img)
print('تم تحديث', SRC)
