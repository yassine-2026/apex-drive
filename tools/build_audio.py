#!/usr/bin/env python3
"""يبني أصول الصوت الحقيقية للعبة من التسجيلات الأصلية (Commons / OpenGameArt).

المدخلات في tools/audio_src/  →  المخرجات في app/assets/audio/*.pcm
كل ملف: PCM16 أحادي 44100 هرتز، حلقة نظيفة (crossfade 80 مللي ثانية).
"""
import os
import sys

import av
import numpy as np

SR = 44100
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "tools", "audio_src")
OUT = os.path.join(ROOT, "app", "assets", "audio")


def load(path, sr=SR):
    c = av.open(path)
    s = c.streams.audio[0]
    rs = av.AudioResampler(format="flt", layout="mono", rate=sr)
    out = []
    for fr in c.decode(s):
        for f in rs.resample(fr):
            out.append(np.frombuffer(f.to_ndarray(), dtype=np.float32).reshape(-1))
    return np.concatenate(out) if out else np.zeros(0)


def highpass(x, sr=SR, fc=32.0):
    a = np.exp(-2.0 * np.pi * fc / sr)
    y = np.empty_like(x)
    prev_x = 0.0
    prev_y = 0.0
    for i in range(x.size):
        prev_y = a * (prev_y + x[i] - prev_x)
        prev_x = x[i]
        y[i] = prev_y
    return y


def flatten_envelope(x, sr=SR, win=0.05, strength=0.75, limit=6.0):
    """تسوية الغلاف الصوتي: يقلل تموّج المسافة/الريح فيبقى صوت المحرك ثابتاً."""
    n = max(8, int(win * sr))
    env = np.sqrt(np.convolve(x * x, np.ones(n) / n, mode="same")) + 1e-6
    ref = np.median(env)
    gain = np.clip(ref / env, 10 ** (-limit / 20), 10 ** (limit / 20))
    return x * (1.0 - strength + strength * gain)


def loop_fade(seg, sr=SR, fade=0.08):
    """يجعل الحلقة سلسة: نهاية المقطع تُخلط على بدايته (equal-power)."""
    f = int(fade * sr)
    if seg.size <= 3 * f:
        return seg
    body = seg[: seg.size - f].copy()
    tail = seg[seg.size - f:]
    head = body[:f].copy()
    t = np.linspace(0.0, 1.0, f, endpoint=False)
    body[:f] = head * np.cos(t * np.pi / 2) + tail[:f] * np.sin(t * np.pi / 2)
    return body


def prep(path, t, dur=2.0, hp=32.0, flat=0.75, peak=0.85):
    x = load(os.path.join(SRC, path))
    i = int(t * SR)
    seg = x[i: i + int(dur * SR)].astype(np.float64)
    if seg.size < int(dur * SR):
        raise SystemExit("مقطع قصير جداً: %s @ %s" % (path, t))
    seg = seg - seg.mean()
    seg = highpass(seg, SR, hp)
    seg = flatten_envelope(seg, SR, strength=flat)
    seg = loop_fade(seg, SR)
    m = np.max(np.abs(seg)) + 1e-9
    seg = seg / m * peak
    return seg


def write_pcm(name, x):
    os.makedirs(OUT, exist_ok=True)
    p = os.path.join(OUT, name)
    pcm = np.clip(x * 32767.0, -32768, 32767).astype("<i2")
    pcm.tofile(p)
    print("  %-18s %7.3f s  %6.1f KB" % (name, x.size / SR, pcm.nbytes / 1024.0))


def main():
    print("بناء أصول الصوت الحقيقية:")
    # --- محركات (طبقتان لكل سيارة: حمل منخفض / حمل مرتفع)
    cars = [
        # (اسم, ملف, t_lo, t_hi) — المقاطع مختارة بتحليل دورية/طيف
        ("hatch", "cupra_leon.opus", 22.0, 17.5),   # 2.0 TSI (EA888) — نظير Golf R
        ("coupe", "cayman_gt4.opus", 23.0, 40.0),   # فلات-6 — نظير 911/GT4
        ("super", "huracan_perf.opus", 203.0, 268.0),  # V10 — محرك أوسط
    ]
    for key, f, tlo, thi in cars:
        write_pcm("%s_lo.pcm" % key, prep(f, tlo, 2.0, flat=0.7))
        write_pcm("%s_hi.pcm" % key, prep(f, thi, 2.0, flat=0.9))
    # --- صرير الإطارات الحقيقي (حلقة أصلية 3 ثوان)
    d = load(os.path.join(SRC, "tires_squal_loop.wav"))
    d = d - d.mean()
    d = highpass(d, SR, 120.0)
    d = flatten_envelope(d, SR, strength=0.5)
    d = loop_fade(d, SR)
    d = d / (np.max(np.abs(d)) + 1e-9) * 0.85
    write_pcm("drift.pcm", d)
    # --- اصطدام حقيقي (لقطة واحدة)
    c = load(os.path.join(SRC, "crash.ogg"))
    c = c - c.mean()
    c = highpass(c, SR, 30.0)
    c = c / (np.max(np.abs(c)) + 1e-9) * 0.95
    write_pcm("crash.pcm", c)
    print("تم. المجلد:", OUT)


if __name__ == "__main__":
    sys.exit(main())
