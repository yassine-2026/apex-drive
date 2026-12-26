"""تحقق حسابي من تخطيط الـ HUD: يحاكي نفس معادلات HudView.layout()/drawHud()
على عدة مقاسات شاشات ويتأكد أنه لا يوجد أي تراكب بين العناصر."""
import itertools


def layout(W, H, dp):
    pad = 20 * dp
    padR = min(H * 0.195, 138 * dp)
    padX = pad + padR * 1.02
    padY = H - pad - padR * 1.02
    pedH = min(H * 0.32, 150 * dp)
    pedW = min(W * 0.115, 104 * dp)
    rGas = (W - pad - pedW, H - pad - pedH, W - pad, H - pad)
    rBrk = (rGas[0] - 14 * dp - pedW, H - pad - pedH * 0.94, rGas[0] - 14 * dp, H - pad)
    hbR = min(pedW * 0.42, 42 * dp)
    rHand = (rBrk[0] - 18 * dp - hbR * 2, H - pad - pedH * 0.5 - hbR, rBrk[0] - 18 * dp, H - pad - pedH * 0.5 + hbR)
    speedW = min(W * 0.30, 250 * dp)
    speedH = min(H * 0.21, 104 * dp)
    speedX = rGas[2] - speedW
    speedY = rGas[1] - 10 * dp - speedH
    rLook = (padX + padR * 1.15, H * 0.16, rHand[0] - 12 * dp, H - pad)

    b = min(H * 0.082, 44 * dp)
    btnPause = (pad + 2 * dp, pad * 0.7, pad + 2 * dp + b, pad * 0.7 + b)
    btnCam = (btnPause[2] + 10 * dp, pad * 0.7, btnPause[2] + 10 * dp + b, pad * 0.7 + b)
    btnSound = (btnCam[2] + 10 * dp, pad * 0.7, btnCam[2] + 10 * dp + b, pad * 0.7 + b)

    wheel = (padX - padR, padY - padR, padX + padR, padY + padR)
    mmS = min(W * 0.26, H * 0.165)
    mmX = min(W * 0.045, 20 * dp)
    mmY = max(H * 0.20, padY - padR - 8 * dp - mmS)
    minimap = (mmX, mmY, mmX + mmS, mmY + mmS)

    baseY = rGas[1] - 14 * dp
    numSize = min(H * 0.115, 88 * dp)
    R0 = min(H * 0.105, 84 * dp)
    cx = W - min(W * 0.20, 92 * dp)
    arc = (cx - R0, baseY - R0 * 1.30 - numSize * 0.30, cx + R0, baseY + R0 * 0.10 - numSize * 0.10)
    digits = (W - min(W * 0.055, 26 * dp) - numSize * 1.9, baseY - numSize * 0.74,
              W - min(W * 0.055, 26 * dp), baseY + 13 * dp)
    speedo = (min(arc[0], digits[0]), min(arc[1], digits[1]), max(arc[2], digits[2]), max(arc[3], digits[3]))

    rx = W - min(W * 0.045, 22 * dp)
    ry = max(18 * dp, H * 0.028) + 14 * dp
    pos = (rx - max(W * 0.18, 120 * dp), ry - 10 * dp, rx, ry + 24 * dp)
    lap = (rx - max(W * 0.18, 120 * dp), ry + 44 * dp, rx, ry + 78 * dp)
    tY = btnSound[3] + 18 * dp
    time = (btnPause[0], tY - 14 * dp, btnPause[0] + 96 * dp, tY + 30 * dp)
    drift = (W / 2 - 120 * dp, H * 0.155 - 40 * dp, W / 2 + 120 * dp, H * 0.155 + 20 * dp)

    # ===== عناصر 3.4 الجديدة: يجب أن تبقى داخل الشاشة وبلا تراكب =====
    posPill = (rx - 96 * dp, ry - 15 * dp, rx + 2 * dp, ry + 86 * dp)
    timePill = (btnPause[0] + 2 * dp - 6 * dp, tY - 15 * dp, btnPause[0] + 2 * dp + 118 * dp, tY + 36 * dp)
    speedPill = (cx - R0 - 10 * dp, baseY - numSize * 1.02 - 26 * dp, W - 4 * dp, rGas[1] - 3 * dp)
    # صفّ واحد أسفل لوحة الموضع/اللفة: مساعدات + ضرر + تحذير
    ay = max(18 * dp, H * 0.028) + 14 * dp + 92 * dp
    ax = W - min(W * 0.045, 22 * dp) - 334 * dp
    assists = (ax, ay, ax + 120 * dp, ay + 16 * dp)
    damage = (ax + 126 * dp, ay, ax + 242 * dp, ay + 16 * dp)
    warn = (ax + 248 * dp, ay, ax + 332 * dp, ay + 16 * dp)

    return dict(wheel=wheel, minimap=minimap, speedo=speedo, pedGas=rGas, pedBrk=rBrk,
                handbrake=rHand, look=rLook, btnPause=btnPause, btnCam=btnCam, btnSound=btnSound,
                position=pos, lap=lap, time=time, drift=drift,
                posPill=posPill, timePill=timePill, speedPill=speedPill,
                assists=assists, damage=damage, warn=warn)


def _lin(c):
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def contrast_white_on_pill(alpha, pill_rgb=(0x06 / 255, 0x0A / 255, 0x10 / 255), bg=1.0):
    """أسوأ حالة: نص أبيض فوق لوحة داكنة شبه شفافة وخلفها أبيض ساطع (سماء/رصيف)."""
    comp = [alpha * pill_rgb[i] + (1 - alpha) * bg for i in range(3)]
    L = sum(w * _lin(c) for w, c in zip((0.2126, 0.7152, 0.0722), comp))
    return (1.05) / (L + 0.05)


def circle_hits_rect(cx, cy, rad, r):
    """أقرب نقطة على المستطيل لمركز الدائرة (فحص تقاطع دائرة/مستطيل)."""
    nx = min(max(cx, r[0]), r[2])
    ny = min(max(cy, r[1]), r[3])
    return (cx - nx) ** 2 + (cy - ny) ** 2 < rad * rad


def overlap(a, b):
    return not (a[2] <= b[0] or b[2] <= a[0] or a[3] <= b[1] or b[3] <= a[1])


SCREENS = [
    ("Pixel 7 2400×1080", 2400, 1080, 2.625),
    ("Galaxy A54 2340×1080", 2340, 1080, 2.75),
    ("19.5:9 small 1560×720", 1560, 720, 2.0),
    ("tablet 2560×1600", 2560, 1600, 2.0),
    ("old 16:9 1920×1080", 1920, 1080, 3.0),
]
bad = 0
for name, pw, ph, dens in SCREENS:
    W, H = pw / dens, ph / dens
    R = layout(W, H, 1.0)   # dp = 1 لأن W/H بالـ dp
    keys = list(R)
    hits = []
    CONTAIN = {("speedo", "speedPill"), ("position", "posPill"), ("lap", "posPill"),
               ("time", "timePill")}   # لوحة خلفية تحمل محتواها عمداً
    for a, b in itertools.combinations(keys, 2):
        if a == "look":          # منطقة النظر الحرّ عمداً خلف كل شيء (تُستهلك باللمس فقط)
            continue
        if (a, b) in CONTAIN or (b, a) in CONTAIN:
            continue
        if overlap(R[a], R[b]):
            hits.append("%s×%s" % (a, b))
    oob = []
    for k, r in R.items():
        if r[0] < -0.5 or r[1] < -0.5 or r[2] > W + 0.5 or r[3] > H + 0.5:
            oob.append(k)
    # فحص تقاطع دائرة المقود مع شارة الضرر/المساعدات/السرعة (كانت الشارة فوق حدّ المقود)
    padR = min(H * 0.195, 138.0)
    padX = 20.0 + padR * 1.02
    padY = H - 20.0 - padR * 1.02
    for k in ("damage", "warn", "assists"):
        if circle_hits_rect(padX, padY, padR, R[k]):
            hits.append("wheel×" + k)
    # (8) تباين النص الأبيض فوق اللوحات الداكنة في أسوأ خلفية (أبيض ساطع)
    c_speed = contrast_white_on_pill(0xA8 / 255.0)
    c_pos = contrast_white_on_pill(0xB3 / 255.0)
    c_time = contrast_white_on_pill(0xA8 / 255.0)
    cmin = min(c_speed, c_pos, c_time)
    if cmin < 4.5:
        hits.append("تباين ضعيف %.1f:1" % cmin)
    print("%-24s W=%.0f H=%.0f  تراكب: %-40s خارج الشاشة: %s  تباين: %.1f:1"
          % (name, W, H, ", ".join(hits) if hits else "لا شيء", ", ".join(oob) if oob else "لا شيء", cmin))
    bad += len(hits) + len(oob)
print("النتيجة:", "كل التخطيطات نظيفة" if bad == 0 else "%d مشكلة" % bad)
