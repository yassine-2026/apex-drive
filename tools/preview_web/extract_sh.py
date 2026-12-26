"""يستخرج كل الشيدرات من Renderer.java إلى /tmp/sh.json مع دمج GLSL_COMMON."""
import re, json

s = open('/home/user/apex_mobile/app/src/com/apex/drive/Renderer.java', encoding='utf-8').read()
blocks = {}
for m in re.finditer(r'static final String (VS_[A-Z]+|FS_[A-Z]+|GLSL_COMMON)\s*=\s*(.*?);\n\n', s, re.S):
    name, body = m.group(1), m.group(2)
    body = body.replace('"#version 300 es\\n" +', '').replace('GLSL_COMMON +', '')
    lits = re.findall(r'"((?:[^"\\]|\\.)*)"', body)
    src = ''.join(lits).replace('\\n', '\n').replace('\\t', '\t').replace('\\"', '"')
    blocks[name] = src
common = blocks['GLSL_COMMON']
out = {}
for k, v in blocks.items():
    out[k] = v if k == 'GLSL_COMMON' else '#version 300 es\n' + common + v
json.dump(out, open('/tmp/sh.json', 'w'))
print('استُخرج', len(out), 'شيدر؛  FS_POST أول سطرين:', repr(out['FS_POST'][:60]))
