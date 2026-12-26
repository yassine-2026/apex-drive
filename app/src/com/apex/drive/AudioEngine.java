package com.apex.drive;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/**
 * صوت المحرك إجرائياً عبر AudioTrack (بدون أي ملفات صوتية).
 * موجة سنّية متعددة التوافقيات مرتبطة بدوران المحرك + صرير الإطارات + هبوب الريح + تصادم.
 */
public class AudioEngine {
    static final int SR = 22050;
    AudioTrack at;
    Thread th;
    volatile boolean run = false, engineOn = false, muted = false, susp = false;

    // معاملات مشتركة (تكتب من خيط الرسوميات)
    volatile float rpm = 900, load = 0, speed = 0, slip = 0;
    volatile float hitEnv = 0;

    final float[] noise = new float[2048];
    int noiseIdx = 0;

    public void start() {
        if (run) return;
        int minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) minBuf = 4096;
        try {
            at = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SR)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(Math.max(minBuf, 4096) * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        } catch (Throwable t) { at = null; return; }
        if (at.getState() != AudioTrack.STATE_INITIALIZED) { at.release(); at = null; return; }
        for (int i = 0; i < noise.length; i++) noise[i] = (float) (Math.random() * 2 - 1);
        run = true;
        try { at.play(); } catch (Throwable t) { at = null; run = false; return; }
        th = new Thread(this::loop, "apex-audio");
        th.setPriority(Thread.NORM_PRIORITY + 1);
        th.start();
    }

    public void pause() { susp = true; }
    public void resume() { susp = false; }

    public void stop() {
        run = false;
        try { if (th != null) th.join(300); } catch (InterruptedException ignored) { }
        th = null;
        try { if (at != null) { at.pause(); at.flush(); at.release(); } } catch (Exception ignored) { }
        at = null;
    }

    public void startEngine() { engineOn = true; }
    public void update(Core.Car pl, boolean racing, boolean mute) {
        muted = mute;
        if (pl == null) { load = 0; return; }
        rpm = pl.rpm;
        load = Math.max(pl.throttle, pl.speed() < 1 ? 0f : 0.12f);
        speed = pl.speed();
        slip = Math.abs(pl.v);
        engineOn = racing;
    }
    public void hit(float strength) { hitEnv = Math.max(hitEnv, strength); }

    void loop() {
        short[] buf = new short[1024];
        double ph1 = 0, ph2 = 0, ph3 = 0, lp = 0, squeal = 0, sqPh = 0, windLp = 0;
        while (run) {
            float r = rpm, ld = muted ? 0f : load, sp = speed, sl = muted ? 0f : slip;
            float amp = engineOn && !susp ? 1f : 0f;
            // ترددات المحرك (4 أسطوانات: نبضتان لكل دورة)
            double f0 = r / 60.0 * 2.0;
            double f1 = f0 * 2, f2 = f0 * 3.02, f3 = f0 * 0.5;
            for (int i = 0; i < buf.length; i++) {
                float s = 0;
                if (amp > 0) {
                    ph1 += f0 / SR * 2 * Math.PI;
                    ph2 += f1 / SR * 2 * Math.PI;
                    ph3 += f2 / SR * 2 * Math.PI;
                    if (ph1 > 6.2832) ph1 -= 6.2832;
                    if (ph2 > 6.2832) ph2 -= 6.2832;
                    if (ph3 > 6.2832) ph3 -= 6.2832;
                    double saw = (ph1 / Math.PI) - 1.0;
                    double v = Math.sin(ph1) * 0.55 + Math.sin(ph2) * 0.28 * ld + Math.sin(ph3) * 0.12
                            + saw * 0.22 * (0.35 + ld);
                    lp += (v - lp) * 0.28;
                    float vol = (0.10f + 0.26f * ld) * (0.55f + 0.45f * (r / 7200f));
                    s += (float) lp * vol;
                    // صرير الإطارات
                    if (sl > 2.6f && sp > 4) {
                        sqPh += (620 + sl * 42) / (double) SR * 2 * Math.PI;
                        if (sqPh > 6.2832) sqPh -= 6.2832;
                        squeal = Math.sin(sqPh) * 0.5 + Math.sin(sqPh * 1.51) * 0.3;
                        s += (float) squeal * Math.min(0.16f, (sl - 2.6f) * 0.05f);
                    }
                    // هبوب
                    windLp += (noise[noiseIdx = (noiseIdx + 1) & 2047] - windLp) * 0.06;
                    s += windLp * Math.min(0.09f, sp / 400f);
                    // تصادم
                    if (hitEnv > 0.01f) {
                        s += noise[noiseIdx] * hitEnv * 0.5f;
                        hitEnv *= 0.9993f;
                    } else hitEnv = 0;
                }
                int iv = (int) (s * 32000);
                if (iv > 32000) iv = 32000;
                if (iv < -32000) iv = -32000;
                buf[i] = (short) iv;
            }
            try {
                if (at != null) at.write(buf, 0, buf.length);
            } catch (Exception e) { break; }
        }
    }
}
