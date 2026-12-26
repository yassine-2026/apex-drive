"""جلب ارتفاعات حقيقية (Mapzen Terrarium on AWS Open Data) — بيانات DEM حقيقية بلا مفاتيح."""
import math
import os
import struct
import urllib.request
import zlib

import numpy as np

UA = {"User-Agent": "ApexDriveGame/1.0"}
BASE = os.path.dirname(os.path.abspath(__file__))
CACHE = os.path.join(BASE, "tiles")
os.makedirs(CACHE, exist_ok=True)


def tile_xy(lat, lon, z):
    n = 2 ** z
    x = (lon + 180.0) / 360.0 * n
    y = (1.0 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2.0 * n
    return x, y


def get_tile(z, tx, ty):
    p = os.path.join(CACHE, "%d_%d_%d.png" % (z, tx, ty))
    if os.path.exists(p) and os.path.getsize(p) > 1000:
        return p
    u = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/%d/%d/%d.png" % (z, tx, ty)
    for _ in range(3):
        try:
            d = urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=90).read()
            open(p, "wb").write(d)
            return p
        except Exception as e:
            print("  retry", e)
    return None


def decode_png(path):
    d = open(path, "rb").read()
    assert d[:8] == b"\x89PNG\r\n\x1a\n"
    i = 8
    idat = b""
    w = h = bd = ct = None
    while i < len(d):
        ln = struct.unpack(">I", d[i:i + 4])[0]
        typ = d[i + 4:i + 8]
        data = d[i + 8:i + 8 + ln]
        i += 12 + ln
        if typ == b"IHDR":
            w, h, bd, ct = struct.unpack(">IIBB", data[:10])
        elif typ == b"IDAT":
            idat += data
        elif typ == b"IEND":
            break
    raw = zlib.decompress(idat)
    ch = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[ct]
    bpp = ch * (bd // 8)
    stride = w * bpp
    out = np.zeros((h, stride), dtype=np.uint8)
    prev = np.zeros(stride, dtype=np.int32)
    pos = 0
    for y in range(h):
        f = raw[pos]
        pos += 1
        line = np.frombuffer(raw[pos:pos + stride], dtype=np.uint8).astype(np.int32).copy()
        pos += stride
        if f == 0:
            cur = line
        elif f == 1:
            cur = line
            for x in range(bpp, stride):
                cur[x] = (cur[x] + cur[x - bpp]) & 0xff
        elif f == 2:
            cur = (line + prev) & 0xff
        elif f == 3:
            cur = line
            for x in range(stride):
                a = cur[x - bpp] if x >= bpp else 0
                cur[x] = (cur[x] + ((a + int(prev[x])) >> 1)) & 0xff
        elif f == 4:
            cur = line
            for x in range(stride):
                a = int(cur[x - bpp]) if x >= bpp else 0
                b = int(prev[x])
                c = int(prev[x - bpp]) if x >= bpp else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pr = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                cur[x] = (cur[x] + pr) & 0xff
        out[y] = cur.astype(np.uint8)
        prev = out[y].astype(np.int32)
    return out.reshape(h, w, ch)


def terrarium_height(img):
    return (img[:, :, 0] * 256.0 + img[:, :, 1] + img[:, :, 2] / 256.0) - 32768.0


def height_at(lat, lon, z=15):
    x, y = tile_xy(lat, lon, z)
    tx, ty = int(x), int(y)
    img = decode_png(get_tile(z, tx, ty))
    h = terrarium_height(img)
    return float(h[int((y - ty) * 256), int((x - tx) * 256)])
