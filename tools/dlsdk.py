"""تنزيل أجزاء SDK أندرويد (Range) إلى /var/tmp — يجب أن تكون الاستجابة 206."""
import urllib.request, sys, os, zipfile

def get(url, out):
    CH = 4 * 1024 * 1024
    pos = os.path.getsize(out) if os.path.exists(out) else 0
    total = int(os.environ.get('TOTAL', '0'))
    while True:
        req = urllib.request.Request(url, headers={
            'User-Agent': 'Mozilla/5.0', 'Range': 'bytes=%d-%d' % (pos, pos + CH - 1)})
        r = urllib.request.urlopen(req, timeout=120)
        if r.status != 206:
            raise RuntimeError('الخادم لا يدعم Range (status %d)' % r.status)
        d = r.read()
        cr = r.headers.get('Content-Range', '')
        if '/' in cr:
            total = int(cr.split('/')[-1])
        with open(out, 'ab') as f:
            f.write(d)
        pos += len(d)
        print('  %d/%d' % (pos, total), flush=True)
        if total and pos >= total:
            break
        if not d:
            break
    return total

if __name__ == '__main__':
    url, out, target = sys.argv[1], sys.argv[2], sys.argv[3]
    if os.path.exists(out) and os.path.getsize(out) == int(target):
        print('موجود مسبقاً', out)
    else:
        if os.path.exists(out):
            os.remove(out)
        get(url, out)
        print('تم', out, os.path.getsize(out))
    with zipfile.ZipFile(out) as z:
        z.extractall(os.path.dirname(out))
    print('فُكّ في', os.path.dirname(out))
