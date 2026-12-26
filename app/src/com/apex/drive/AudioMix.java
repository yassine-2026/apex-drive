package com.apex.drive;

/**
 * خلّاط الصوت (DSP نقي بلا أي اعتماد على أندرويد) — يعمل على JVM للاختبار وعلى الجهاز.
 *
 * كل الأصوات مأخوذة من تسجيلات حقيقية (PCM16 أحادي 44100 هرتز في app/assets/audio):
 *  - lo/hi : طبقتان من تسجيل محرك السيارة نفسها (حمل منخفض / حمل مرتفع)
 *  - drift : صرير إطارات حقيقي مسجّل
 *  - crash : صوت اصطدام حقيقي مسجّل
 *
 * تُشغَّل العينات بإعادة أخذ عيّنات (resampling) مرتبطة بدوران المحرك، وتُمزج الطبقتان
 * حسب الخانق، ثم يُضاف مرشّح تمرير-منخفض متغيّر + هبوب ريح + ليمتر ناعم.
 */
public final class AudioMix {
    public static final int SR = 44100;

    // عينات PCM (float أحادي، القيمة بين -1 و 1)
    public float[] lo, hi, drift, crash;

    // مواضع التشغيل
    double pLo, pHi, pDr, pCr;
    boolean crashOn;
    float crashGain;

    // معاملات مُنعَّمة
    float sRpm, sLoad, sSlip, sSpeed, sEngGain, sDrGain;
    float engLp, engHp, drHp, windLp;
    int rng = 0x2545F491;
    float master = 1f;
    boolean engineOn, muted;

    public void setParams(float rpmNorm, float load, float slipNorm, float speedNorm) {
        sRpm = clamp01(rpmNorm);
        sLoad = clamp01(load);
        sSlip = clamp01(slipNorm);
        sSpeed = clamp01(speedNorm);
    }

    public void setEngineOn(boolean on) { engineOn = on; }
    public void setMuted(boolean m) { muted = m; }
    public void setMaster(float m) { master = m; }

    public void triggerCrash(float strength) {
        if (crash == null) return;
        float g = clamp01(strength);
        if (g <= 0.02f) return;
        if (!crashOn || crashGain < g) { crashOn = true; pCr = 0; crashGain = Math.max(0.25f, g); }
    }

    public boolean hasEngine() { return lo != null && hi != null; }

    static float clamp01(float x) { return x < 0 ? 0 : (x > 1 ? 1 : x); }

    /** يملأ المصدر بأسطوانات (n عيّنات) في out[off..off+n) */
    public void fill(float[] out, int off, int n) {
        final float rNorm = sRpm, ld = sLoad, sl = sSlip, sp = sSpeed;
        final float engTarget = (engineOn && !muted) ? (0.42f + 0.58f * ld) : 0f;
        final float drTarget = (muted ? 0f : sl * sl * 0.9f);
        if (!engineOn || muted) { /* fading out */ }
        final double rateLo = 0.50 + 1.35 * rNorm;
        final double rateHi = 0.72 + 1.95 * rNorm;
        final double rateDr = 0.85 + 0.55 * sl;
        // ترددات المرشّحات
        final float cut = 700f + 6200f * rNorm * (0.35f + 0.65f * ld);
        final float aLp = (float) (1.0 - Math.exp(-2.0 * Math.PI * cut / SR));
        final float aHp = (float) (1.0 - Math.exp(-2.0 * Math.PI * 320.0 / SR));
        final float aDr = (float) (1.0 - Math.exp(-2.0 * Math.PI * 700.0 / SR));
        final float aWind = (float) (1.0 - Math.exp(-2.0 * Math.PI * 420.0 / SR));
        final float nLo = lo != null ? lo.length : 1, nHi = hi != null ? hi.length : 1;
        final float nDr = drift != null ? drift.length : 1, nCr = crash != null ? crash.length : 1;

        for (int i = 0; i < n; i++) {
            float s = 0f;
            // ---- المحرك: طبقتان
            if (engineOn && !muted && lo != null && hi != null) {
                sEngGain += (engTarget - sEngGain) * 0.0015f;
                float gLo = 1f - 0.72f * ld;
                float gHi = 0.30f + 0.70f * ld;
                float a = sample(lo, pLo, nLo), b = sample(hi, pHi, nHi);
                float v = (a * gLo + b * gHi) * 0.78f;
                pLo += rateLo; if (pLo >= nLo) pLo -= nLo;
                pHi += rateHi; if (pHi >= nHi) pHi -= nHi;
                // مرشّح تمرير-منخفض من الدرجة الثانية (ناعم)
                engLp += (v - engLp) * aLp;
                engHp += (engLp - engHp) * aLp;
                float bright = 0.35f + 0.65f * ld;     // يفتح الصوت مع الخانق
                float e = engHp * bright + (engLp - engHp) * 0.25f;
                s += e * sEngGain;
            } else {
                sEngGain += (0f - sEngGain) * 0.002f;
                if (sEngGain > 0.001f && lo != null) {
                    float v = sample(lo, pLo, nLo);
                    pLo += rateLo; if (pLo >= nLo) pLo -= nLo;
                    engLp += (v - engLp) * aLp;
                    s += engLp * sEngGain * 0.5f;
                }
            }
            // ---- صرير الإطارات (حقيقي)
            if (drift != null) {
                sDrGain += (drTarget - sDrGain) * 0.006f;
                if (sDrGain > 0.0008f) {
                    float d = sample(drift, pDr, nDr);
                    pDr += rateDr; if (pDr >= nDr) pDr -= nDr;
                    drHp += (d - drHp) * aDr;   // تمرير-عالٍ لإبراز الصرير
                    float hp = d - drHp;
                    s += hp * sDrGain * 0.52f;
                }
            }
            // ---- اصطدام حقيقي (مرة واحدة)
            if (crashOn && crash != null) {
                float c = sample(crash, pCr, nCr);
                pCr += 1.0; if (pCr >= nCr) { pCr = 0; crashOn = false; }
                s += c * crashGain * 0.9f;
            }
            // ---- هبوب الهواء (إجرائي، يغطّي ضجيج الريح فقط)
            if (!muted && sp > 0.02f) {
                rng = rng * 1664525 + 1013904223;
                float w = (rng >> 8) * (1f / 8388608f) - 1f;
                windLp += (w - windLp) * aWind;
                s += windLp * Math.min(0.10f, sp * 0.12f) * sSpeed;
            }
            // ---- ليمتر ناعم
            s = s * master;
            if (s > 0.9f || s < -0.9f) s = (float) Math.tanh(s);
            out[off + i] = s;
        }
    }

    static float sample(float[] buf, double pos, float len) {
        int i0 = (int) pos;
        if (i0 < 0) i0 = 0;
        if (i0 >= (int) len) i0 = (int) len - 1;
        int i1 = i0 + 1; if (i1 >= (int) len) i1 = 0;
        float f = (float) (pos - i0);
        return buf[i0] * (1f - f) + buf[i1] * f;
    }
}
