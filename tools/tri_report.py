"""تقرير أعداد المثلثات المرسومة لكل إطار + حصيلة الخَبز عالي الكثافة."""
import json, struct, glob, os
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

def hm(p):
    d = open(p, 'rb').read()
    n, step, base = struct.unpack('<iff', d[4:16])
    return n, step, 2 * (n - 1) ** 2

def glb_tris(p):
    d = open(p, 'rb').read(); off = 12; js = None
    while off < len(d):
        ln, ty = struct.unpack('<II', d[off:off + 8])
        if ty == 0x4E4F534A: js = json.loads(d[off + 8:off + 8 + ln])
        off += 8 + ln
    t = 0
    for m in js['meshes']:
        for pr in m['primitives']:
            a = js['accessors'][pr['indices'] if 'indices' in pr else pr['attributes']['POSITION']]
            t += a['count'] // (3 if 'indices' in pr else 3)
    return t

near_n, near_s, near_t = hm(os.path.join(ROOT, 'app/assets/world/heightmap.bin'))
far_n, far_s, far_t = hm(os.path.join(ROOT, 'app/assets/world/heightmap_far.bin'))
cars = [(os.path.basename(p), glb_tris(p)) for p in sorted(glob.glob(os.path.join(ROOT, 'app/assets/cars/*.glb')))]
car_tot = sum(c[1] for c in cars)

print('التضاريس القريبة  %4d² خطوة %.1f م → %9d مثلث' % (near_n, near_s, near_t))
print('التضاريس البعيدة  %4d² خطوة %.1f م → %9d مثلث' % (far_n, far_s, far_t))
for n, t in cars:
    print('  %-30s %8d مثلث' % (n, t))
print('السيارات (3 نماذج) → %d مثلث' % car_tot)
print('حدبة تظليل: كل طبقة ظل ترسم التضاريس + السيارات (×3)' % ())
veg = 1200 * 2
road = 2015 * 4
print('النبات (1200×2) %d + الأسفلت (~%d) + الماء 2 + السماء 1' % (veg, road))
scene = near_t + far_t + 6 * car_tot // 3 * 1 + veg + road
print('\nمثلثات المشهد المرسومة في إطار واحد (بلا كولنج): ~%d (%.2f مليون)' % (scene, scene / 1e6))
shadow = 3 * (near_t + 6 * car_tot // 3)
print('مثلثات مرور الظلال (3 طبقات): ~%d (%.2f مليون)' % (shadow, shadow / 1e6))
print('الإجمالي المُقدَّم لكل إطار: ~%d (%.1f مليون)' % (scene + shadow, (scene + shadow) / 1e6))
hi = 0
for p in sorted(glob.glob(os.path.join(ROOT, 'app/assets/cars/*.glb'))):
    hi += glb_tris(p) * 16
print('\nخَبز التفاصيل عالي الكثافة (×16): %d مثلث (%.2f مليون) → 6 خرائط 5.4 MB' % (hi, hi / 1e6))
