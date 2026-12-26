"""يولّد كتلة الشيدرات في Renderer.java من ملفات tools/sh/*.glsl.

كل شيدر = "#version 300 es\\n" + GLSL_COMMON (+ كتلة GBUF لشيدرات المشهد) + نص الملف.
يستبدل ما بين أول `static final String VS_MAIN` وتعليق «تصدير الشيدرات».
"""
import os, re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SH = os.path.join(ROOT, 'tools', 'sh')
TARGET = os.path.join(ROOT, 'app', 'src', 'com', 'apex', 'drive', 'Renderer.java')

COMMON = open(os.path.join(SH, 'common.glsl'), encoding='utf-8').read()
POST_COMMON = open(os.path.join(SH, 'post_common.glsl'), encoding='utf-8').read()

# (اسم, ملف, هل يضيف الكتلة المشتركة, هل هو رأس)
ORDER = [
    ('VS_SHADOW', 'vs_shadow.glsl', False, True),
    ('VS_MAIN', 'vs_main.glsl', False, True),
    ('FS_MAIN', 'fs_main.glsl', True, False),
    ('VS_SKY', 'vs_sky.glsl', False, True),
    ('FS_SKY', 'fs_sky.glsl', True, False),
    ('VS_TERR', 'vs_terr.glsl', False, True),
    ('FS_TERR', 'fs_terr.glsl', True, False),
    ('VS_CAR', 'vs_car.glsl', False, True),
    ('FS_CAR', 'fs_car.glsl', True, False),
    ('VS_WATER', 'vs_water.glsl', False, True),
    ('FS_WATER', 'fs_water.glsl', True, False),
    ('VS_SKID', 'vs_skid.glsl', False, True),
    ('FS_SKID', 'fs_skid.glsl', True, False),
    ('VS_SOFT', 'vs_soft.glsl', False, True),
    ('FS_SOFT', 'fs_soft.glsl', True, False),
    ('VS_RAIN', 'vs_rain.glsl', False, True),
    ('FS_RAIN', 'fs_rain.glsl', True, False),
    ('VS_VEG', 'vs_veg.glsl', False, True),
    ('FS_VEG', 'fs_veg.glsl', True, False),
    ('VS_BIRD', 'vs_bird.glsl', False, True),
    ('FS_BIRD', 'fs_bird.glsl', True, False),
    ('VS_CUBE', 'vs_post.glsl', False, True),
    ('FS_CUBE', 'fs_cube.glsl', True, False),
    ('VS_POST', 'vs_post.glsl', False, True),
    ('FS_LUM', 'fs_lum.glsl', 'post', False),
    ('FS_ADAPT', 'fs_adapt.glsl', True, False),
    ('FS_SSAO', 'fs_ssao.glsl', True, False),
    ('FS_SSR', 'fs_ssr.glsl', True, False),
    ('FS_COMBINE', 'fs_combine.glsl', 'post', False),
    ('FS_TAA', 'fs_taa.glsl', True, False),
    ('FS_GOD', 'fs_god.glsl', True, False),
    ('FS_BRIGHT', 'fs_bright.glsl', 'post', False),
    ('FS_COPY', 'fs_copy.glsl', 'post', False),
    ('FS_EMPTY', 'fs_empty.glsl', 'post', False),
    ('FS_BLUR', 'fs_blur.glsl', 'post', False),
    ('FS_FINAL', 'fs_final.glsl', True, False),
    ('FS_FXAA', 'fs_fxaa.glsl', 'post', False),
]


def jstr(name, text, version=True):
    lines = text.strip('\n').split('\n')
    parts = []
    for ln in lines:
        esc = ln.replace('\\', '\\\\').replace('"', '\\"')
        parts.append('            "%s\\n"' % esc)
    head = '    static final String %s = ' % name
    if version:
        head += '"#version 300 es\\n" +\n'
    body = ' +\n'.join(parts) + ';\n'
    return head + body


blocks = []
blocks.append('    static final String GLSL_COMMON = "" +\n' +
              ' +\n'.join('            "%s\\n"' % ln.replace('\\', '\\\\').replace('"', '\\"')
                          for ln in COMMON.strip('\n').split('\n')) + ';\n\n')

for name, fname, use_common, is_head in ORDER:
    src = open(os.path.join(SH, fname), encoding='utf-8', errors='replace').read()
    # نحن ندمج النص فعلياً في جافا بدل الإشارة، حتى يبقى كل شيدر مستقلاً
    if use_common is True:
        full = COMMON.rstrip('\n') + '\n' + src.strip('\n') + '\n'
        blocks.append(jstr(name, full, version=True))
    elif use_common == 'post':
        full = POST_COMMON.rstrip('\n') + '\n' + src.strip('\n') + '\n'
        blocks.append(jstr(name, full, version=True))
    else:
        blocks.append(jstr(name, src, version=True))
    if name == 'FS_SKY':
        pass

block = '\n'.join(blocks)

s = open(TARGET, encoding='utf-8').read()
start = s.index('    static final String GLSL_COMMON')
end = s.index('    /** تصدير الشيدرات')
s = s[:start] + block + '\n' + s[end:]
open(TARGET, 'w', encoding='utf-8').write(s)
print('كُتبت %d شيدراً في %s' % (len(ORDER) + 1, os.path.basename(TARGET)))
