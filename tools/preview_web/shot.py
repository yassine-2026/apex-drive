"""يصوّر صفحة المعاينة ويحفظ PNG. الاستخدام: python3 shot.py <index> <out.png> [angleOffset]"""
import sys, os
from playwright.sync_api import sync_playwright

idx = sys.argv[1] if len(sys.argv) > 1 else '300'
out = sys.argv[2] if len(sys.argv) > 2 else '/home/user/apex_mobile/docs/preview_3d.png'

with sync_playwright() as p:
    b = p.chromium.launch(args=['--use-gl=swiftshader', '--enable-unsafe-swiftshader', '--no-sandbox',
                                '--disable-gpu-sandbox', '--ignore-gpu-blocklist'])
    pg = b.new_page(viewport={'width': 1280, 'height': 720})
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)))
    pg.on('console', lambda m: errs.append(m.text) if m.type == 'error' else None)
    pg.goto('file:///tmp/pv/index.html')
    try:
        pg.wait_for_function('window.__done === 1', timeout=180000)
    except Exception as e:
        print('TIMEOUT', e)
    pg.screenshot(path=out)
    print('errors:', errs[:5])
    b.close()
print('حُفظ', out)
