"""تحميل ملف كبير على أجزاء (Range) — لأن النقل المتصل يُقطع في هذه البيئة."""
import urllib.request, sys, os

url, out = sys.argv[1], sys.argv[2]
CH = 524288
pos = os.path.getsize(out) if os.path.exists(out) else 0
total = -1
for attempt in range(600):
    req = urllib.request.Request(url, headers={
        'User-Agent': 'Mozilla/5.0', 'Range': 'bytes=%d-%d' % (pos, pos + CH - 1)})
    try:
        r = urllib.request.urlopen(req, timeout=45)
        data = r.read()
        cr = r.headers.get('Content-Range')
        if cr and '/' in cr:
            total = int(cr.split('/')[-1])
    except Exception as e:
        if '416' in str(e):
            break
        print('retry', attempt, e)
        continue
    if not data:
        break
    with open(out, 'ab') as f:
        f.write(data)
    pos += len(data)
    if total > 0 and pos >= total:
        break
    if len(data) < CH:
        break
print('done', out, os.path.getsize(out), 'of', total)
