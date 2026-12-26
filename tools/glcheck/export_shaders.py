"""يستخرج الشيدرات كما تُمرَّر فعلياً إلى glShaderSource (كل ثابت مستقل ويحتوي GLSL_COMMON).
يستخدمه glcheck للتحقق الحقيقي على سياق GLES3."""
import re, json, os

P = '/home/user/apex_mobile/app/src/com/apex/drive/Renderer.java'
OUT = '/home/user/apex_mobile/tools/glcheck/sh'
s = open(P, encoding='utf-8').read()

# 1) كل الثوابت النصية
consts = {}
for m in re.finditer(r'static final String ([A-Z_0-9]+)\s*=\s*(.*?);\n', s, re.S):
    name, expr = m.group(1), m.group(2)
    lits = re.findall(r'"((?:[^"\\]|\\.)*)"', expr)
    src = ''.join(lits)
    src = src.encode('utf-8').decode('unicode_escape')
    consts[name] = src

# 2) أزواج compile(VS, FS)
pairs = sorted(set((a, b) for a, b in re.findall(r'compile\((VS_[A-Z0-9_]+),\s*(FS_[A-Z0-9_]+)\)', s)))
os.makedirs(OUT, exist_ok=True)
man = []
declared = set()
for a, b in pairs:
    for n in (a, b):
        if n in declared:
            continue
        if n not in consts:
            raise SystemExit('missing constant ' + n)
        src = consts[n]
        if not src.lstrip().startswith('#version'):
            raise SystemExit('no #version in ' + n)
        open(os.path.join(OUT, n + '.glsl'), 'w', encoding='utf-8').write(src)
        declared.add(n)
    man.append((a, b))
with open('/home/user/apex_mobile/tools/glcheck/manifest.txt', 'w') as f:
    for a, b in man:
        f.write('%s/%s.glsl %s/%s.glsl\n' % (OUT, a, OUT, b))
print('constants', len(consts), 'programs', len(man), 'files', len(declared))
