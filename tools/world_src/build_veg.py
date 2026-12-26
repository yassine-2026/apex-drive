#!/usr/bin/env python3
"""يبني أصول الشجر من صور Poly Haven الحقيقية (CC0).

المصدر: pine_tree_01 (Poly Haven) — نستخرج غصن صنوبر مصوّر بدقة 1K مع قناة الشفافية
الحقيقية (twig_diff + twig_alpha) ونبنيه كـ sprite نباتي يُرسم في اللعبة بأربع
مستويات تقاطع (cross-quads) مع اختبار شفافية — نفس تقنية الغابات في الألعاب الكبيرة
لكن بصور ممسوحة ضوئياً حقيقية بدل رسم يدوي.

المخرجات: app/assets/world/tex/tree_pine.png  (RGBA)
          app/assets/world/tex/tree_bark.jpg
"""
import json
import os
import urllib.request

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
TEX = os.path.join(ROOT, "app", "assets", "world", "tex")
SRC = os.path.join(os.path.dirname(os.path.abspath(__file__)), "tiles", "veg")
UA = {"User-Agent": "ApexDriveGame/1.0"}
ASSET = "pine_tree_01"


def api(url):
    return json.load(urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=120))


def fetch(url, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    if os.path.exists(path) and os.path.getsize(path) > 1024:
        return path
    d = urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=300).read()
    open(path, "wb").write(d)
    return path


def main():
    os.makedirs(TEX, exist_ok=True)
    files = api("https://api.polyhaven.com/files/" + ASSET)
    diff = fetch(files["twig_diff"]["1k"]["jpg"]["url"], os.path.join(SRC, "twig_diff.jpg"))
    alpha = fetch(files["twig_alpha"]["1k"]["jpg"]["url"], os.path.join(SRC, "twig_alpha.jpg"))
    bark = fetch(files["bark_diff"]["1k"]["jpg"]["url"], os.path.join(SRC, "bark_diff.jpg"))

    rgb = Image.open(diff).convert("RGB")
    a = Image.open(alpha).convert("L")
    atlas = Image.merge("RGBA", (*rgb.split(), a))

    # غصن صنوبر كامل (جذع + إبر) معزول في الأطلس — إحداثيات مقاسة يدوياً
    shot = atlas.crop((38, 34, 116, 214))
    w, h = shot.size
    px = shot.load()
    # تنظيف زاوية أطلس مجاورة
    for y in range(h):
        for x in range(w):
            if x >= 62 and y >= 138:
                r, g, b, al = px[x, y]
                px[x, y] = (r, g, b, 0)
    # تكبير مع الحفاظ على الحواف (الشجرة تُرى من 5 م إلى 900 م)
    shot = shot.resize((w * 4, h * 4), Image.LANCZOS)
    shot.save(os.path.join(TEX, "tree_pine.png"), optimize=True)
    Image.open(bark).convert("RGB").resize((256, 256), Image.LANCZOS).save(
        os.path.join(TEX, "tree_bark.jpg"), quality=88)
    print("tree_pine.png %d×%d  %.0f كB" % (shot.width, shot.height,
          os.path.getsize(os.path.join(TEX, "tree_pine.png")) / 1024.0))
    print("tree_bark.jpg %.0f كB" % (os.path.getsize(os.path.join(TEX, "tree_bark.jpg")) / 1024.0))


if __name__ == "__main__":
    main()
