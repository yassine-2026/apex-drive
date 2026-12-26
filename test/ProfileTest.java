package com.apex.drive;

import java.nio.*;

/** يتحقق من ملف ارتفاع الطريق الحقيقي: عدد النقاط، الميل الأقصى، والتطابق مع الحلبة. */
public class ProfileTest {
    public static void main(String[] a) throws Exception {
        byte[] d = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/assets/world/track_profile.bin"));
        ByteBuffer bb = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        if (d[0] != 'A' || d[1] != 'T' || d[2] != 'P') throw new RuntimeException("نوع ملف خاطئ");
        int n = bb.getInt(4);
        float step = bb.getFloat(8);
        float[] prof = new float[n];
        for (int i = 0; i < n; i++) prof[i] = bb.getFloat(12 + i * 4);
        float maxG = 0, min = 1e9f, max = -1e9f;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            maxG = Math.max(maxG, Math.abs(prof[j] - prof[i]) / step);
            min = Math.min(min, prof[i]);
            max = Math.max(max, prof[i]);
        }
        System.out.printf("ملف الطريق: %d نقطة · خطوة %.2f م · ارتفاع %.1f→%.1f م · أقصى ميل %.1f%%%n",
                n, step, min, max, maxG * 100);
        Core.Track t = new Core.Track();
        t.applyProfile(prof, step);
        float smax = 0;
        for (int i = 0; i < t.N; i++) {
            int j = (i + 1) % t.N;
            smax = Math.max(smax, Math.abs(t.PY[j] - t.PY[i]) / t.step);
        }
        float dmax = 0;
        for (int i = 0; i < t.N; i++) dmax = Math.max(dmax, Math.abs(t.PY[i] - prof[(int) ((float) i / t.N * n)]));
        System.out.printf("الحلبة بعد التطبيق: N=%d · PY=%.1f→%.1f · ميل أقصى %.1f%% · أقصى فرق عن الملف %.2f م%n",
                t.N, minOf(t.PY), maxOf(t.PY), smax * 100, dmax);
        boolean ok = maxG < 0.135f && smax < 0.14f && dmax < 3.0f;
        System.out.println(ok ? "الطريق: مطابقة سليمة" : "الطريق: إخفاق");
        if (!ok) System.exit(1);
    }

    static float minOf(float[] x) { float m = 1e9f; for (float v : x) m = Math.min(m, v); return m; }
    static float maxOf(float[] x) { float m = -1e9f; for (float v : x) m = Math.max(m, v); return m; }
}
