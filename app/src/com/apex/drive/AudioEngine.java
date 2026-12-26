package com.apex.drive;

import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

import java.io.InputStream;

/**
 * محرّك الصوت الحقيقي.
 *
 * جميع الأصوات مسجّلة فعلياً (محركات سيارات حقيقية، صرير إطارات حقيقي، اصطدام حقيقي)
 * وتُشغَّل عبر AudioMix بإعادة أخذ عيّنات مرتبطة بدوران المحرك.
 * لا يوجد أي تخليق صناعي للمحرك أو الإطارات أو الاصطدام — التسجيل هو المصدر.
 */
public class AudioEngine {
    static final int SR = AudioMix.SR;

    AudioTrack at;
    Thread th;
    AssetManager assets;
    final AudioMix mix = new AudioMix();

    volatile boolean run = false, engineOn = false, muted = false, susp = false;
    volatile float rpmNorm = 0, load = 0, slipNorm = 0, speedNorm = 0;
    volatile float pendingHit = 0;

    String carKey = "hatch";
    String loadedKey = null;
    String pendingKey = "hatch";

    public void setAssets(AssetManager a) {
        assets = a;
    }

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
        } catch (Throwable t) {
            at = null;
            return;
        }
        if (at.getState() != AudioTrack.STATE_INITIALIZED) {
            try { at.release(); } catch (Throwable ignored) { }
            at = null;
            return;
        }
        run = true;
        try { at.play(); } catch (Throwable t) { at = null; run = false; return; }
        th = new Thread(this::loop, "apex-audio");
        th.setPriority(Thread.NORM_PRIORITY + 2);
        th.start();
    }

    public void pause() { susp = true; }
    public void resume() { susp = false; }

    public void stop() {
        run = false;
        try { if (th != null) th.join(400); } catch (InterruptedException ignored) { }
        th = null;
        try { if (at != null) { at.pause(); at.flush(); at.release(); } } catch (Throwable ignored) { }
        at = null;
    }

    public void startEngine() { engineOn = true; }

    /** يُنادى كل إطار من خيط الرسوميات — لا يلمس AudioTrack. */
    public void update(Core.Car pl, boolean racing, boolean mute) {
        muted = mute;
        engineOn = racing;
        if (pl == null) { load = 0; rpmNorm = 0; slipNorm = 0; return; }
        Core.Spec sp = pl.spec;
        if (sp != null && sp.id != null) pendingKey = sp.id;
        float span = Math.max(1f, sp.redline - sp.idle);
        rpmNorm = (pl.rpm - sp.idle) / span;
        if (rpmNorm < 0) rpmNorm = 0;
        if (rpmNorm > 1.15f) rpmNorm = 1.15f;
        load = Math.max(pl.throttle, pl.speed() < 1f ? 0.10f : 0.16f);
        if (pl.shiftTimer > 0f) load *= 0.35f;          // قطع الإشعال أثناء تغيير السرعة
        float lat = Math.abs(pl.v);
        slipNorm = (lat - 1.6f) / 7.0f;
        if (slipNorm < 0) slipNorm = 0;
        if (slipNorm > 1) slipNorm = 1;
        if (pl.hand > 0.5f && pl.speed() > 6f) slipNorm = Math.max(slipNorm, 0.55f);
        if (pl.brake > 0.9f && pl.speed() < 4f) slipNorm = 0f;
        speedNorm = pl.speed() / 62f;
    }

    public void hit(float strength) {
        if (strength > pendingHit) pendingHit = strength;
    }

    // ---------------------------------------------------------------- الخيط
    void loop() {
        float[] buf = new float[1024];
        short[] pcm = new short[1024];
        long frame = 0;
        while (run) {
            // تحميل عيّنات السيارة عند تغيّرها (مرة واحدة لكل سيارة)
            if (assets != null && !pendingKey.equals(loadedKey)) {
                String k = pendingKey;
                float[] lo = readPcm(k + "_lo.pcm"), hi = readPcm(k + "_hi.pcm");
                if (lo != null && hi != null) {
                    mix.lo = lo; mix.hi = hi; loadedKey = k; carKey = k;
                    mix.pLo = 0; mix.pHi = 0;
                }
            }
            if (assets != null && mix.drift == null) mix.drift = readPcm("drift.pcm");
            if (assets != null && mix.crash == null) mix.crash = readPcm("crash.pcm");

            if (susp) {
                try { Thread.sleep(20); } catch (InterruptedException e) { return; }
                continue;
            }
            mix.setEngineOn(engineOn);
            mix.setMuted(muted);
            mix.setParams(rpmNorm, load, slipNorm, speedNorm);
            float h = pendingHit;
            pendingHit = 0;
            if (h > 0.03f) mix.triggerCrash(h);
            mix.fill(buf, 0, buf.length);
            for (int i = 0; i < buf.length; i++) {
                int v = (int) (buf[i] * 30000f);
                if (v > 32767) v = 32767;
                if (v < -32768) v = -32768;
                pcm[i] = (short) v;
            }
            try {
                if (at != null) at.write(pcm, 0, pcm.length);
            } catch (Throwable e) {
                break;
            }
            if ((++frame & 63) == 0) Thread.yield();
        }
    }

    float[] readPcm(String name) {
        if (assets == null) return null;
        InputStream in = null;
        try {
            in = assets.open("audio/" + name);
            byte[] all = readAll(in);
            if (all == null || all.length < 64) return null;
            int n = all.length / 2;
            float[] f = new float[n];
            for (int i = 0; i < n; i++) {
                int lo = all[i * 2] & 0xff, hi = all[i * 2 + 1];
                f[i] = (short) ((hi << 8) | lo) / 32768f;
            }
            return f;
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(200000);
        byte[] b = new byte[8192];
        int r;
        while ((r = in.read(b)) > 0) bo.write(b, 0, r);
        return bo.toByteArray();
    }
}
