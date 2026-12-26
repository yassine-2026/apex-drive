"""يفحص ترجمة/ربط كل أزواج الشيدرات في WebGL2 (ES 3.0) داخل Chromium."""
import json, sys
from playwright.sync_api import sync_playwright

PAIRS = [('VS_SHADOW','FS_EMPTY'),('VS_MAIN','FS_MAIN'),('VS_SKY','FS_SKY'),('VS_TERR','FS_TERR'),('VS_CAR','FS_CAR'),
         ('VS_WATER','FS_WATER'),('VS_SKID','FS_SKID'),('VS_SOFT','FS_SOFT'),('VS_RAIN','FS_RAIN'),
         ('VS_VEG','FS_VEG'),('VS_BIRD','FS_BIRD'),('VS_CUBE','FS_CUBE'),
         ('VS_POST','FS_LUM'),('VS_POST','FS_ADAPT'),('VS_POST','FS_SSAO'),('VS_POST','FS_SSR'),
         ('VS_POST','FS_COMBINE'),('VS_POST','FS_TAA'),('VS_POST','FS_GOD'),('VS_POST','FS_BRIGHT'),
         ('VS_POST','FS_COPY'),('VS_POST','FS_BLUR'),('VS_POST','FS_FINAL'),('VS_POST','FS_FXAA')]

sh = json.load(open('/tmp/sh.json', encoding='utf-8'))
sh['FS_EMPTY'] = '#version 300 es\nprecision mediump float;\nout vec4 oc;\nvoid main(){ oc = vec4(1.0); }\n'
jobs = [{'vs': sh[v].replace('#version 300 es\n', '', 1), 'fs': sh[f].replace('#version 300 es\n', '', 1),
         'name': f} for v, f in PAIRS]

HTML = """<!doctype html><meta charset=utf-8><canvas id=c></canvas><script>
const jobs = %s;
const gl = document.getElementById('c').getContext('webgl2');
const out = [];
function cmp(type, src) {
  const s = gl.createShader(type);
  gl.shaderSource(s, '#version 300 es\\n' + src);
  gl.compileShader(s);
  if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) return [s, gl.getShaderInfoLog(s)];
  return [s, null];
}
for (const j of jobs) {
  const [vs, verr] = cmp(gl.VERTEX_SHADER, j.vs);
  const [fs, ferr] = cmp(gl.FRAGMENT_SHADER, j.fs);
  if (verr || ferr) { out.push(j.name + ' | V: ' + verr + ' | F: ' + ferr); continue; }
  const p = gl.createProgram();
  gl.attachShader(p, vs); gl.attachShader(p, fs); gl.linkProgram(p);
  if (!gl.getProgramParameter(p, gl.LINK_STATUS)) out.push(j.name + ' | LINK: ' + gl.getProgramInfoLog(p));
}
window.__res = out; window.__done = 1;
</script>""" % json.dumps(jobs)

open('/tmp/chk.html', 'w', encoding='utf-8').write(HTML)

with sync_playwright() as p:
    b = p.chromium.launch(args=['--use-gl=swiftshader', '--enable-unsafe-swiftshader', '--no-sandbox',
                                '--disable-gpu-sandbox', '--ignore-gpu-blocklist'])
    pg = b.new_page()
    pg.goto('file:///tmp/chk.html')
    pg.wait_for_function('window.__done === 1', timeout=120000)
    res = pg.evaluate('window.__res')
    b.close()

if res:
    print('FAILED', len(res))
    for r in res:
        print('---', r[:900])
    sys.exit(1)
print('ALL OK')
