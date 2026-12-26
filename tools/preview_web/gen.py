"""يبني صفحة WebGL2 تُصيّر المشهد بنفس شيدرات اللعبة + نسيج السماء والتضاريس الحقيقية.
تُستخدم للمعاينة البصرية فقط (ليست جزءاً من التطبيق)."""
import json, base64, struct, os, sys

ROOT = '/home/user/apex_mobile/'
S = json.load(open('/tmp/sh.json'))
S['FS_EMPTY'] = '#version 300 es\nprecision mediump float;\nvoid main(){}'
A = ROOT + 'app/assets/world/'


def b64(p):
    return base64.b64encode(open(p, 'rb').read()).decode()


def img(p):
    mime = 'image/jpeg' if p.endswith('.jpg') else 'image/png'
    return 'data:%s;base64,%s' % (mime, b64(p))


TEXS = {
    'sky': A + 'tex/sky.jpg',
    'rockA': A + 'tex/rock_albedo.jpg', 'rockN': A + 'tex/rock_normal.jpg',
    'sandA': A + 'tex/sand_albedo.jpg', 'sandN': A + 'tex/sand_normal.jpg',
    'gndA': A + 'tex/ground_albedo.jpg', 'gndN': A + 'tex/ground_normal.jpg',
    'roadA': A + 'tex/road_albedo.jpg', 'roadN': A + 'tex/road_normal.jpg',
}

d = open(A + 'heightmap.bin', 'rb').read()
n, step, base = struct.unpack('<iff', d[4:16])
H = [v / 100.0 + base for v in struct.unpack('<%dh' % (n * n), d[16:16 + n * n * 2])]
shade = list(d[16 + n * n * 2:16 + n * n * 3])
DATA = {'n': n, 'step': step, 'half': (n - 1) * step * 0.5, 'h': H, 'shade': shade}

JS = open(ROOT + 'tools/preview_web/scene.js').read()
html = """<!doctype html><meta charset="utf-8">
<body style="margin:0;background:#000"><canvas id=c width=1280 height=720></canvas>
<script>
const SH = %s;
const HM = %s;
const IMGS = %s;
const CFG = %s;
%s
</script>""" % (
    json.dumps(S),
    json.dumps(DATA),
    json.dumps({k: img(v) for k, v in TEXS.items()}),
    json.dumps({'idx': int(sys.argv[1]) if len(sys.argv) > 1 else 300,
                'post': int(sys.argv[3]) if len(sys.argv) > 3 else 1,
                'dbg': int(sys.argv[4]) if len(sys.argv) > 4 else 0}),
    JS)
out = sys.argv[2] if len(sys.argv) > 2 else '/tmp/pv/index.html'
os.makedirs(os.path.dirname(out), exist_ok=True)
open(out, 'w').write(html)
print('حجم الصفحة %.1f MB -> %s' % (os.path.getsize(out) / 1e6, out))
