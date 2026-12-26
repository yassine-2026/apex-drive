"""يتحقق أن جدول رؤوس العجلات في Core.Spec مطابق لمواضع العقد في ملفات GLB فعلياً.
يمنع انحراف التماس البصري عن التماس المحسوب في الاختبارات."""
import json, struct, glob, re, sys

def load_glb(path):
    d = open(path, 'rb').read()
    ln = struct.unpack('<I', d[12:16])[0]
    js = json.loads(d[20:20+ln])
    return js

def spec_tables():
    """يقرأ جداول Core.Spec.nodesFor(id) لكل سيارة."""
    s = open('/home/user/apex_mobile/app/src/com/apex/drive/Core.java', encoding='utf-8').read()
    m = re.search(r'static float\[\]\[\] nodesFor\(String id\) \{(.*?)\n        \}', s, re.S)
    body = m.group(1)
    out = {}
    for block in re.finditer(r'(?:if \("(\w+)"\.equals\(id\)\) return|return) new float\[\]\[\]\{(.*?)\};', body, re.S):
        key = block.group(1) or 'hatch'
        rows = re.findall(r'\{([-\d.f]+),\s*([-\d.f]+),\s*([-\d.f]+)\}', block.group(2))
        out[key] = [[float(x.rstrip('f')) for x in r] for r in rows]
    return out

spec_by_id = spec_tables()
print('Core.Spec.nodesFor:', spec_by_id)
GLB = {'hatch': 'hot-hatchback.glb', 'coupe': 'rear-engine-sports-coupe.glb', 'super': 'mid-engine-supercar.glb'}
want = ['Wheel_FL', 'Wheel_FR', 'Wheel_RL', 'Wheel_RR']
bad = 0
for sid, fname in GLB.items():
    p = '/home/user/apex_mobile/app/assets/cars/' + fname
    js = load_glb(p)
    byname = {n.get('name'): n for n in js['nodes']}
    name = fname
    spec = spec_by_id[sid]
    for i, wn in enumerate(want):
        t = byname[wn]['translation']
        d = max(abs(t[k] - spec[i][k]) for k in range(3))
        ok = d < 5e-4
        if not ok:
            bad += 1
        print('  %-28s %-9s glb=(%.3f,%.3f,%.3f) spec=(%.3f,%.3f,%.3f) %s'
              % (name, wn, t[0], t[1], t[2], spec[i][0], spec[i][1], spec[i][2],
                 'OK' if ok else 'MISMATCH'))
print('\nRESULT:', 'PASS' if bad == 0 else 'FAIL (%d)' % bad)
sys.exit(0 if bad == 0 else 1)
