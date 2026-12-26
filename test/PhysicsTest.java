package com.apex.drive;

import java.util.ArrayList;
import java.util.List;

/** اختبار الفيزياء على JVM — نفس الكود الذي يُشحن في APK */
public class PhysicsTest {
    static Core.Assist ASSIST = new Core.Assist();
    static final float DT = 1f / 600f;

    /** تحكم بسيط يبقي السيارة على المسار (كي لا تخرج في اختبارات الخط المستقيم) */
    static float steerToTrack(Core.Car c, Core.Track t) {
        int i = t.idx(c.s);
        float pathH = (float) Math.atan2(t.TX[i], t.TZ[i]);
        float psi = Core.normAngle(pathH - c.h);
        return Core.clamp(1.3f * psi + Core.clamp(0.13f * c.off, -0.55f, 0.55f) - 0.06f * c.r, -1, 1);
    }

    static void accel() {
        Core.Track t = new Core.Track();
        Core.Car c = new Core.Car(Core.Spec.CARS[0], t);
        c.reset(0, 0);
        Core.Input in = new Core.Input();
        float t100 = -1, vmax = 0, t200 = -1;
        for (int i = 0; i < (int) (60 / DT); i++) {
            in.throttle = 1; in.brake = 0; in.steer = steerToTrack(c, t);
            c.step(DT, in, ASSIST);
            if (t100 < 0 && c.kmh() >= 100) t100 = i * DT;
            if (t200 < 0 && c.kmh() >= 200) t200 = i * DT;
            vmax = Math.max(vmax, c.kmh());
            if (!Float.isFinite(c.u)) { System.out.println("NAN!"); return; }
        }
        System.out.printf("تسارع Apex GT-R: 0-100=%.2f ث | 0-200=%.2f ث | سرعة قصوى=%.0f كم/س | ترس=%d%n",
                t100, t200, vmax, c.gear);
        // سيارة رباعية الدفع
        Core.Car v = new Core.Car(Core.Spec.CARS[1], t);
        v.reset(0, 0);
        float t100b = -1;
        for (int i = 0; i < (int) (30 / DT); i++) {
            in.throttle = 1; in.steer = steerToTrack(v, t);
            v.step(DT, in, ASSIST);
            if (t100b < 0 && v.kmh() >= 100) t100b = i * DT;
        }
        System.out.printf("تسارع Vortex 4S (AWD): 0-100=%.2f ث%n", t100b);
    }

    static void braking() {
        Core.Track t = new Core.Track();
        Core.Car c = new Core.Car(Core.Spec.CARS[0], t);
        c.reset(0, 0);
        Core.Input in = new Core.Input();
        for (int i = 0; i < (int) (30 / DT) && c.kmh() < 100; i++) {
            in.throttle = 1; in.steer = steerToTrack(c, t); c.step(DT, in, ASSIST);
        }
        float v0 = c.kmh(), x0 = c.x, z0 = c.z, maxG = 0;
        int i = 0;
        while (c.kmh() > 2 && i < (int) (20 / DT)) {
            in.throttle = 0; in.brake = 1; in.steer = steerToTrack(c, t);
            c.step(DT, in, ASSIST);
            maxG = Math.max(maxG, Math.abs(c.ax) / 9.81f);
            i++;
        }
        float dist = (float) Math.hypot(c.x - x0, c.z - z0);
        System.out.printf("كبح %.0f-0: %.1f م في %.2f ث | أقصى تباطؤ %.2f g | ABS=%s%n",
                v0, dist, i * DT, maxG, c.absOn);
    }

    static void grip() {
        Core.Track t = new Core.Track();
        for (int idx = 0; idx < 3; idx++) {
            Core.Car c = new Core.Car(Core.Spec.CARS[idx], t);
            c.reset(0, 0);
            Core.Input in = new Core.Input();
            // تسريع إلى 80 كم/س على المسار
            for (int i = 0; i < (int) (25 / DT) && c.kmh() < 80; i++) {
                in.throttle = 0.6f; in.steer = steerToTrack(c, t); c.step(DT, in, ASSIST);
            }
            // بدء منعطف وقياس أقصى تسارع جانبي قبل فقدان المسار
            float maxAy = 0, maxSlip = 0;
            for (int i = 0; i < (int) (1.6f / DT); i++) {
                in.throttle = 0.15f; in.steer = 0.75f;
                c.step(DT, in, ASSIST);
                maxAy = Math.max(maxAy, Math.abs(c.ay) / 9.81f);
                maxSlip = Math.max(maxSlip, (float) Math.toDegrees(Math.abs(Math.atan2(c.v, Math.abs(c.u)))));
            }
            System.out.printf("%-10s: تماسك جانبي أقصى %.2f g | انزلاق %.0f° | ثبات=%s%n",
                    c.spec.name, maxAy, maxSlip, (c.speed() > 5 && Float.isFinite(c.v)) ? "مستقر" : "انهيار");
        }
    }

    static void crashTest() {
        Core.Track t = new Core.Track();
        Core.Car c = new Core.Car(Core.Spec.CARS[0], t);
        c.reset(0, 0);
        c.h += 0.55f;                    // يتجه نحو الحاجز عمداً
        Core.Input in = new Core.Input();
        float maxOff = 0;
        for (int i = 0; i < (int) (8 / DT); i++) {
            in.throttle = 1; c.step(DT, in, ASSIST);
            maxOff = Math.max(maxOff, Math.abs(c.off));
        }
        System.out.printf("اختبار الحاجز: أقصى إزاحة=%.2f م (الحاجز عند %.1f) | سرعة=%.0f | تأثير=%.2f%n",
                maxOff, t.wall, c.kmh(), c.impact);
    }

    static void aiLaps() {
        Core.Track t = new Core.Track();
        System.out.printf("الحلبة: %.2f كم | %d عينة | خطوة %.2f م | أضيق منعطف %.0f م | أعلى فرق ارتفاع %.1f م%n",
                t.length / 1000f, t.N, t.step, minRadius(t), maxElev(t));
        for (int carIdx = 0; carIdx < 3; carIdx++) {
            Core.Car c = new Core.Car(Core.Spec.CARS[carIdx], t);
            c.reset(t.length - 15, 0);
            Core.AIDriver ai = new Core.AIDriver(c, 0.95f);
            List<Core.Car> lst = new ArrayList<>(); lst.add(c);
            float maxOff = 0, offT = 0, sumSpd = 0; int n = 0;
            float lapStart = 0, best = 1e9f;
            int lastLap = 0;
            for (int i = 0; i < (int) (180 / DT); i++) {
                ai.update(DT, lst);
                c.step(DT, c.input, ASSIST);
                maxOff = Math.max(maxOff, Math.abs(c.off));
                if (Math.abs(c.off) > t.half + 1.4f) offT += DT;
                sumSpd += c.kmh(); n++;
                if (c.lap > lastLap) {
                    float lapT = i * DT - lapStart;
                    if (lapT > 8) { best = Math.min(best, lapT); }
                    lapStart = i * DT; lastLap = c.lap;
                }
            }
            System.out.printf("%-10s: لفات=%d | أفضل لفة=%.2f ث | متوسط=%.0f كم/س | أقصى خروج=%.1f م | خارج=%.1f ث%n",
                    c.spec.name, c.lap, best, sumSpd / n, maxOff, offT);
        }
    }

    static float minRadius(Core.Track t) {
        float min = 1e9f;
        for (int i = 0; i < t.N; i++) { float k = Math.abs(t.K[i]); if (k > 1e-6f) min = Math.min(min, 1 / k); }
        return min;
    }
    static float maxElev(Core.Track t) {
        float mn = 1e9f, mx = -1e9f;
        for (int i = 0; i < t.N; i++) { mn = Math.min(mn, t.PY[i]); mx = Math.max(mx, t.PY[i]); }
        return mx - mn;
    }

    static void race() {
        Core.Track t = new Core.Track();
        List<Core.Car> cars = new ArrayList<>();
        List<Core.AIDriver> ais = new ArrayList<>();
        String[] names = {"أنت", "Rex", "Kira", "Volt", "Nova", "Zed"};
        for (int i = 0; i < 6; i++) {
            Core.Car c = new Core.Car(Core.Spec.CARS[i % 3], t);
            c.reset(t.length - 15 - i * 8, ((i % 2 == 0) ? 1 : -1) * (2.5f + (i / 2) * 2.2f));
            c.isPlayer = (i == 0); c.name = names[i];
            cars.add(c); ais.add(new Core.AIDriver(c, 0.92f + 0.02f * i));
        }
        final int laps = 3;
        float[] finish = new float[6];
        java.util.Arrays.fill(finish, -1);
        float tt = 0;
        for (int i = 0; i < (int) (420 / DT); i++) {
            tt += DT;
            for (Core.AIDriver ai : ais) ai.update(DT, cars);
            for (Core.Car c : cars) c.step(DT, c.input, ASSIST);
            for (int a = 0; a < 6; a++) for (int b = a + 1; b < 6; b++) {
                Core.Car A = cars.get(a), B = cars.get(b);
                float dx = B.x - A.x, dz = B.z - A.z;
                float d = (float) Math.hypot(dx, dz), minD = 3.15f;
                if (d < minD && d > 0.001f) {
                    float nx = dx / d, nz = dz / d, push = (minD - d) * 0.5f;
                    A.x -= nx * push; A.z -= nz * push; B.x += nx * push; B.z += nz * push;
                    float vn = (B.vx - A.vx) * nx + (B.vz - A.vz) * nz;
                    if (vn < 0) {
                        float jm = -1.15f * vn * 0.5f;
                        A.impulse(-jm * nx, -jm * nz);
                        B.impulse(jm * nx, jm * nz);
                    }
                }
            }
            for (int k = 0; k < 6; k++) {
                Core.Car c = cars.get(k);
                if (finish[k] < 0 && c.lap >= laps) finish[k] = tt;
            }
            boolean all = true;
            for (int k = 0; k < 6; k++) if (finish[k] < 0) all = false;
            if (all) break;
        }
        System.out.println("سباق 6 سيارات — 3 لفات:");
        Integer[] order = {0, 1, 2, 3, 4, 5};
        final float[] fin = finish;
        java.util.Arrays.sort(order, (x, y) -> {
            float fx = fin[x] < 0 ? 1e9f : fin[x], fy = fin[y] < 0 ? 1e9f : fin[y];
            return Float.compare(fx, fy);
        });
        for (int k : order) {
            Core.Car c = cars.get(k);
            System.out.printf("  %-6s %-11s لفات=%d | إنهاء=%.2f ث | مسافة=%.0f م%n",
                    c.name, c.spec.name, c.lap, finish[k], c.lap * t.length + c.lapDist);
        }
        boolean nan = false;
        for (Core.Car c : cars) if (!Float.isFinite(c.x) || !Float.isFinite(c.u)) nan = true;
        System.out.println("قيم غير رقمية: " + (nan ? "نعم (خطأ!)" : "لا"));
    }

    /** زمن حساب خطوة واحدة (أداء الهاتف) */
    static void perf() {
        Core.Track t = new Core.Track();
        List<Core.Car> cars = new ArrayList<>();
        List<Core.AIDriver> ais = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Core.Car c = new Core.Car(Core.Spec.CARS[i % 3], t);
            c.reset(t.length - 15 - i * 8, (i % 2 == 0) ? 3 : -3);
            cars.add(c); ais.add(new Core.AIDriver(c, 0.94f));
        }
        for (int i = 0; i < 2000; i++) { for (Core.AIDriver ai : ais) ai.update(DT, cars); for (Core.Car c : cars) c.step(DT, c.input, ASSIST); }
        int N = 6000;
        long t0 = System.nanoTime();
        for (int i = 0; i < N; i++) { for (Core.AIDriver ai : ais) ai.update(DT, cars); for (Core.Car c : cars) c.step(DT, c.input, ASSIST); }
        double ms = (System.nanoTime() - t0) / 1e6;
        System.out.printf("أداء: %.3f مللي ثانية لكل خطوة 6 سيارات (%.0f%% من إطار 16.6ms)%n",
                ms / N, 100.0 * (ms / N) / 16.6);
    }

    public static void main(String[] args) {
        System.out.println("=== APEX DRIVE — اختبار الفيزياء (JVM) ===");
        accel(); braking(); grip(); crashTest(); aiLaps(); race(); perf();
    }
}
