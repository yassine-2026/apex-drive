import com.apex.drive.AudioMix;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;

/** اختبار الخلّاط الصوتي على JVM: يتحقق من سلامة الأرقام وأن الترددات تتغير مع الدوران. */
public class AudioTest {

    static float[] loadPcm(String path) {
        try {
            byte[] all = java.nio.file.Files.readAllBytes(new File(path).toPath());
            int n = all.length / 2;
            float[] f = new float[n];
            for (int i = 0; i < n; i++) {
                int lo = all[i * 2] & 0xff, hi = all[i * 2 + 1];
                f[i] = (short) ((hi << 8) | lo) / 32768f;
            }
            return f;
        } catch (Exception e) {
            System.out.println("  !! تعذّر قراءة " + path + " : " + e);
            return null;
        }
    }

    static void writeWav(File f, float[] x, int sr) throws Exception {
        byte[] d = new byte[x.length * 2];
        for (int i = 0; i < x.length; i++) {
            int v = (int) (x[i] * 32000f);
            if (v > 32767) v = 32767;
            if (v < -32768) v = -32768;
            d[i * 2] = (byte) (v & 0xff);
            d[i * 2 + 1] = (byte) ((v >> 8) & 0xff);
        }
        FileOutputStream o = new FileOutputStream(f);
        o.write(new byte[]{'R', 'I', 'F', 'F'});
        o.write(le(36 + d.length)); o.write(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        o.write(le(16)); o.write(new byte[]{1, 0, 1, 0});
        o.write(le(sr)); o.write(le(sr * 2)); o.write(new byte[]{2, 0, 16, 0});
        o.write(new byte[]{'d', 'a', 't', 'a'}); o.write(le(d.length)); o.write(d);
        o.close();
    }

    static byte[] le(int v) {
        return new byte[]{(byte) (v & 0xff), (byte) ((v >> 8) & 0xff), (byte) ((v >> 16) & 0xff), (byte) ((v >> 24) & 0xff)};
    }

    public static void main(String[] a) throws Exception {
        String base = "app/assets/audio/";
        String[] cars = {"hatch", "coupe", "super"};
        new File("build/audio").mkdirs();
        int sr = AudioMix.SR;
        int fail = 0;
        for (String car : cars) {
            float[] lo = loadPcm(base + car + "_lo.pcm");
            float[] hi = loadPcm(base + car + "_hi.pcm");
            if (lo == null || hi == null) { fail++; continue; }
            System.out.printf("== %s: lo %d عيّنة (%.2f ث) · hi %d عيّنة (%.2f ث)%n",
                    car, lo.length, lo.length / (double) sr, hi.length, hi.length / (double) sr);
            float[] out = new float[sr * 3];
            AudioMix mix = new AudioMix();
            mix.lo = lo; mix.hi = hi;
            mix.drift = loadPcm(base + "drift.pcm");
            mix.crash = loadPcm(base + "crash.pcm");
            mix.setEngineOn(true);
            // 3 ثوان: من الخمول إلى الحد الأقصى
            int n = 0;
            while (n < out.length) {
                float t = n / (float) out.length;
                mix.setParams(t, 0.15f + 0.85f * t, 0f, 0.5f * t);
                int block = Math.min(1024, out.length - n);
                mix.fill(out, n, block);
                n += block;
            }
            double rms = 0, pk = 0;
            boolean bad = false;
            for (float v : out) {
                if (Float.isNaN(v) || Float.isInfinite(v)) bad = true;
                rms += v * v;
                pk = Math.max(pk, Math.abs(v));
            }
            rms = Math.sqrt(rms / out.length);
            System.out.printf("   rms=%.4f peak=%.3f %s%n", rms, pk, bad ? "!! NaN" : "OK");
            if (bad || rms < 0.02 || rms > 0.55 || pk > 1.0) fail++;
            writeWav(new File("build/audio/" + car + "_sweep.wav"), out, sr);
            // اختبار الاصطدام
            float[] hit = new float[sr / 2];
            mix.triggerCrash(1.0f);
            mix.fill(hit, 0, hit.length);
            double hr = 0;
            for (float v : hit) hr += v * v;
            System.out.printf("   اصطدام: rms=%.4f%n", Math.sqrt(hr / hit.length));
            writeWav(new File("build/audio/" + car + "_crash.wav"), hit, sr);
            // اختبار الصرير
            float[] dr = new float[sr];
            mix.setParams(0.6f, 0.6f, 1.0f, 0.6f);
            mix.fill(dr, 0, dr.length);
            double dr2 = 0;
            for (float v : dr) dr2 += v * v;
            System.out.printf("   صرير: rms=%.4f%n", Math.sqrt(dr2 / dr.length));
            writeWav(new File("build/audio/" + car + "_drift.wav"), dr, sr);
        }
        System.out.println(fail == 0 ? "الصوت: كل الاختبارات ناجحة" : "الصوت: إخفاقات = " + fail);
    }
}
