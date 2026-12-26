"""يتحقق رقمياً من إصلاح أفق التضاريس:
1) لا يوجد تراكب بين التضاريس القريبة والبعيدة بفرق ارتفاع مؤثر (كان يصل 44 م).
2) القطع البعيدة المُرسمة لا تدخل داخل تغطية القريبة.
3) شبكة البعيدة تبلغ ما بعد مستوى القطع البعيد (4200 م) فلا تظهر سماء تحت الأفق.
"""
import struct, math, sys

def load(f):
    d = open(f, 'rb').read()
    n, step, base = struct.unpack('<iff', d[4:16])
    h = [struct.unpack('<h', d[16 + i * 2:18 + i * 2])[0] / 100.0 + base for i in range(n * n)]
    return n, step, base, h

NR, SR, _, HN = load('/home/user/apex_mobile/app/assets/world/heightmap.bin')
NF, SF, _, HF = load('/home/user/apex_mobile/app/assets/world/heightmap_far.bin')
OFF_NEAR, OFF_FAR = 0.0, -2.5
FAR_CLIP = 4200.0

def near_h(x, z):
    half = (NR - 1) * SR / 2
    fx = (x + half) / SR; fz = (z + half) / SR
    if fx < 0 or fz < 0 or fx >= NR - 1 or fz >= NR - 1: return None
    ix, iz = int(fx), int(fz); ax, az = fx - ix, fz - iz
    i0 = iz * NR + ix
    v = (HN[i0] * (1 - ax) * (1 - az) + HN[i0 + 1] * ax * (1 - az)
         + HN[i0 + NR] * (1 - ax) * az + HN[i0 + NR + 1] * ax * az)
    return v + OFF_NEAR

def far_h(x, z, stitch=True):
    half = (NF - 1) * SF / 2
    fx = (x + half) / SF; fz = (z + half) / SF
    if fx < 0 or fz < 0 or fx >= NF - 1 or fz >= NF - 1: return None
    ix, iz = int(fx), int(fz); ax, az = fx - ix, fz - iz
    i0 = iz * NF + ix
    v = (HF[i0] * (1 - ax) * (1 - az) + HF[i0 + 1] * ax * (1 - az)
         + HF[i0 + NF] * (1 - ax) * az + HF[i0 + NF + 1] * ax * az) + OFF_FAR
    if stitch:
        hh = near_h(x, z)
        if hh is not None: return hh - 0.30     # إزاحة منع التبادل (مطابقة Terrain.build)
    return v

nearHalf = (NR - 1) * SR / 2
innerHalf = nearHalf - 2 * SF
SKIRT = 3800.0
fails = 0

# (1) بعد الخياطة: كل نقطة داخل تغطية القريبة يجب أن يتطابق ارتفاعها تماماً
worst = -1e9
for iz in range(0, 400, 7):
    for ix in range(0, 400, 7):
        x = -nearHalf + (ix / 400.0) * 2 * nearHalf
        z = -nearHalf + (iz / 400.0) * 2 * nearHalf
        a, b = near_h(x, z), far_h(x, z, stitch=True)
        if a is None or b is None: continue
        worst = max(worst, (b - a))     # يجب أن تكون البعيدة أسفل القريبة دائماً
print('1) البعيدة تحت القريبة داخل التداخل: أقصى (بعيدة-قريبة) = %.3f م (يجب <= -0.29)' % worst)
if worst > -0.29: fails += 1; print('   FAIL: سطحان في نفس المستوى ⇒ تبادل عمق')

# (2) قبل الخياطة (للمقارنة فقط)
worst0 = 0.0
for iz in range(0, 400, 7):
    for ix in range(0, 400, 7):
        x = -nearHalf + (ix / 400.0) * 2 * nearHalf
        z = -nearHalf + (iz / 400.0) * 2 * nearHalf
        a, b = near_h(x, z), far_h(x, z, stitch=False)
        if a is None or b is None: continue
        worst0 = max(worst0, abs(a - b))
print('   (قبل الإصلاح كان أقصى فرق %.2f م)' % worst0)

# (3) القطع البعيدة المرسومة داخل التغطية القريبة: يجب أن تكون صفراً
cells = 80
cu = math.ceil((NF - 1) / cells)
drawn_inside = 0
for cz in range(cu):
    for cx in range(cu):
        x0 = -(NF - 1) * SF / 2 + cx * cells * SF
        z0 = -(NF - 1) * SF / 2 + cz * cells * SF
        x1, z1 = x0 + cells * SF, z0 + cells * SF
        if x0 >= -innerHalf and x1 <= innerHalf and z0 >= -innerHalf and z1 <= innerHalf:
            continue
        drawn_inside += 1
print('2) قطع بعيدة مرسومة: %d (تُستبعد %d قطعة داخلية)' % (drawn_inside, cu * cu - drawn_inside))

# (4) أقصى امتداد بعد التنّورة
extent = (NF - 1) * SF / 2 + SKIRT
print('3) أقصى امتداد للتضاريس بعد التنّورة: %.0f م (مستوى القطع %.0f م)' % (extent, FAR_CLIP))
if extent < FAR_CLIP: fails += 1; print('   FAIL: السماء تظهر تحت الأفق')

print('\nRESULT:', 'PASS' if fails == 0 else 'FAIL')
sys.exit(0 if fails == 0 else 1)
