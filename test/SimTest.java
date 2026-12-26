package com.apex.drive;

/**
 * اختبار محاكاة شامل بدون رسوميات (نفس كود اللعبة):
 * تسارع، فرملة، تعشيق، تماس العجلات، تصادم، حدود المسار، لفّات، ذكاء الخصوم،
 * الكاميرات، الواجهة، الحفظ/التحميل، استقرار القيم.
 *
 * التشغيل: java -cp build/t:<android.jar> com.apex.drive.SimTest
 */
public class SimTest {
    static int pass = 0, fail = 0, blocked = 0;

    /** توجيه بسيط يحافظ على المسار: تتبّع نقطة أمامية على خط المركز (لاختبارات القيادة). */
    static void laneSteer(Game g, float look) {
        Core.Car c = g.player;
        int i = g.track.idx(c.s + look);
        float dx = g.track.PX[i] - c.x, dz = g.track.PZ[i] - c.z;
        float psi = Core.normAngle((float) Math.atan2(dx, dz) - c.h);
        g.ctl.steer = Core.clamp(2.2f * psi - 0.10f * c.r, -1f, 1f);
    }

    static void check(boolean ok, String what, String detail) {
        if (ok) { pass++; System.out.println("  PASS  " + what + (detail.isEmpty() ? "" : "  [" + detail + "]")); }
        else { fail++; System.out.println("  FAIL  " + what + (detail.isEmpty() ? "" : "  [" + detail + "]")); }
    }

    static void check(boolean ok, String what) { check(ok, what, ""); }

    static boolean finite(float v) { return !Float.isNaN(v) && !Float.isInfinite(v); }

    /** نفس قانون التوجيه المستخدم في ذكاء الخصوم (Core.AIDriver) ليبقى اللاعب على المسار. */
    /**
     * يعيد بناء سلسلة تحويل الرسم كما في Renderer.bodyMatrix + drawGltfCar
     * ويحسب أدنى نقطة في الإطار في العالم. مستقلة عن دوال التماس في Core
     * لالتقاط أي انحراف بين ما يُرسم وما يُحسب.
     */
    static float wheelBottomWorld(Core.Car c, int w) {
        float[] body = new float[16], wheel = new float[16], full = new float[16], pt = new float[16];
        M4.identity(body);
        M4.translate(body, c.x, c.y - c.avgComp(), c.z);
        M4.rotate(body, (float) Math.toDegrees(c.h), 0, 1, 0);
        M4.rotate(body, (float) Math.toDegrees(c.bodyRoll()), 0, 0, 1);
        M4.rotate(body, (float) Math.toDegrees(c.bodyPitch()), 1, 0, 0);
        float[] p = c.spec.wheelNode[w];
        float dy = c.wheelPlantDyAt(p[0], p[1], p[2], w, c.bodyRoll(), c.bodyPitch());
        M4.identity(wheel);
        M4.translate(wheel, p[0], p[1] + dy, p[2]);
        M4.multiply(full, body, wheel);
        M4.mulVec(pt, full, 0f, -c.spec.wheelR, 0f);
        return pt[1];
    }

    /** مصفوفات عمودية (OpenGL) مطابقة لدلالات android.opengl.Matrix، مكتوبة هنا
     *  لأن نسخة android.jar على JVM هي Stub. */
    static final class M4 {
        static void identity(float[] m) {
            for (int i = 0; i < 16; i++) m[i] = 0f;
            m[0] = m[5] = m[10] = m[15] = 1f;
        }
        static void translate(float[] m, float x, float y, float z) {
            m[12] += m[0] * x + m[4] * y + m[8] * z;
            m[13] += m[1] * x + m[5] * y + m[9] * z;
            m[14] += m[2] * x + m[6] * y + m[10] * z;
            m[15] += m[3] * x + m[7] * y + m[11] * z;
        }
        static void rotate(float[] m, float deg, float ax, float ay, float az) {
            float r = (float) Math.toRadians(deg);
            float c = (float) Math.cos(r), s2 = (float) Math.sin(r);
            float l = (float) Math.sqrt(ax * ax + ay * ay + az * az);
            if (l < 1e-6f) return;
            ax /= l; ay /= l; az /= l;
            float[] rm = new float[16];
            identity(rm);
            float ic = 1f - c;
            rm[0] = c + ax * ax * ic;      rm[4] = ax * ay * ic - az * s2;  rm[8] = ax * az * ic + ay * s2;
            rm[1] = ay * ax * ic + az * s2; rm[5] = c + ay * ay * ic;       rm[9] = ay * az * ic - ax * s2;
            rm[2] = az * ax * ic - ay * s2; rm[6] = az * ay * ic + ax * s2;  rm[10] = c + az * az * ic;
            float[] out = new float[16];
            multiply(out, m, rm);
            System.arraycopy(out, 0, m, 0, 16);
        }
        static void multiply(float[] out, float[] a, float[] b) {
            float[] t = new float[16];
            for (int c = 0; c < 4; c++)
                for (int r = 0; r < 4; r++)
                    t[c * 4 + r] = a[r] * b[c * 4] + a[4 + r] * b[c * 4 + 1]
                            + a[8 + r] * b[c * 4 + 2] + a[12 + r] * b[c * 4 + 3];
            System.arraycopy(t, 0, out, 0, 16);
        }
        static void mulVec(float[] out, float[] m, float x, float y, float z) {
            out[0] = m[0] * x + m[4] * y + m[8] * z + m[12];
            out[1] = m[1] * x + m[5] * y + m[9] * z + m[13];
            out[2] = m[2] * x + m[6] * y + m[10] * z + m[14];
            out[3] = m[3] * x + m[7] * y + m[11] * z + m[15];
        }
    }

    static void autoSteer(Game g, float targetOff) {
        Core.Car c = g.player;
        Core.Track t = g.track;
        int i = t.idx(c.s);
        float pathH = (float) Math.atan2(t.TX[i], t.TZ[i]);
        float psi = Core.normAngle(pathH - c.h);
        float e = c.off - targetOff;
        float steer = 1.30f * psi + Core.clamp(0.13f * e, -0.55f, 0.55f) - 0.07f * c.r;
        g.ctl.steer = Core.clamp(steer, -1f, 1f);
    }

    public static void main(String[] args) {
        Renderer.HEADLESS = true;
        Game g = new Game();
        g.renderer = new Renderer(g, g.track);
        g.forcedDt = 1f / 120f;

        System.out.println("=========== 1) الإقلاع والقائمة ===========");
        check(g.phase == Game.PH_MENU, "اللعبة تبدأ في القائمة");
        check(g.track.N > 100 && g.track.length > 1000, "الحلبة محمّلة",
                "N=" + g.track.N + " طول=" + (int) g.track.length + " م");

        System.out.println("=========== 2) بدء السباق وتوزيع السيارات ===========");
        g.mode = Game.MODE_RACE;
        g.carIdx = 0;
        g.laps = 1;
        g.requestStart();
        for (int i = 0; i < 120 * 10 && g.phase != Game.PH_RACE; i++) g.update();
        check(g.phase == Game.PH_RACE, "المرحلة = سباق");
        check(g.cars.size() >= 2, "عدد السيارات >= 2", "" + g.cars.size());
        boolean allOnTrack = true;
        float minGap = 1e9f;
        for (int i = 0; i < g.cars.size(); i++) {
            Core.Car a = g.cars.get(i);
            if (Math.abs(a.off) > g.track.half + 3f) allOnTrack = false;
            for (int j = i + 1; j < g.cars.size(); j++) {
                Core.Car b = g.cars.get(j);
                float d = (float) Math.hypot(a.x - b.x, a.z - b.z);
                if (d < minGap) minGap = d;
            }
        }
        check(allOnTrack, "كل السيارات على المسار عند الانطلاق");
        check(minGap > 1.5f, "لا تراكب بين السيارات", String.format("أقرب مسافة %.2f م", minGap));

        System.out.println("=========== 3) تسارع 0→100 كم/س ===========");
        Core.Car p = g.player;
        for (Core.Car c : g.cars) if (!c.isPlayer) c.throttle = 0.55f;   // خصوم هادئون
        float t = 0, t100 = -1, vmax = 0;
        g.ctl.throttle = 1f; g.ctl.brake = 0; g.ctl.hand = 0;
        for (int i = 0; i < 120 * 20; i++) {
            autoSteer(g, 0);
            g.update();
            t += g.forcedDt;
            float kmh = p.u * 3.6f;
            if (kmh > vmax) vmax = kmh;
            if (t100 < 0 && kmh >= 100f) t100 = t;
        }
        check(t100 > 0 && t100 < 12f, "تسارع 0→100 ضمن نطاق معقول",
                t100 > 0 ? String.format("%.2f ث", t100) : "لم يبلغ 100");
        check(vmax > 150f, "سرعة قصوى > 150 كم/س", String.format("%.0f كم/س", vmax));

        System.out.println("=========== 4) فرملة 100→0 ===========");
        // تسريع طبيعي حتى 100 كم/س ثم كبح كامل (لا قفز في الحالة)
        p.reset(0, 0);
        g.ctl.brake = 0; g.ctl.throttle = 1f;
        for (int i = 0; i < 120 * 20 && p.kmh() < 100f; i++) { autoSteer(g, 0); g.update(); }
        float v100 = p.kmh();
        float dist = 0, tb = 0;
        g.ctl.throttle = 0; g.ctl.brake = 1f; g.ctl.hand = 0;
        for (int i = 0; i < 120 * 15 && p.u > 0.6f; i++) {
            autoSteer(g, 0);
            float u0 = p.u;
            g.update();
            dist += Math.max(0f, (u0 + p.u) * 0.5f * g.forcedDt);
            tb += g.forcedDt;
        }
        float gDec = (v100 / 3.6f) / Math.max(tb, 0.001f) / 9.81f;
        check(dist > 25f && dist < 75f, "مسافة الفرملة من 100 كم/س",
                String.format("%.1f م في %.2f ث (=%.2f g، بداية %.0f كم/س)", dist, tb, gDec, v100));

        System.out.println("=========== 5) ناقل الحركة ===========");
        boolean gearUp = false, gearDown = false;
        int g0 = p.gear;
        g.ctl.brake = 0; g.ctl.throttle = 1f;
        for (int i = 0; i < 120 * 6; i++) { autoSteer(g, 0); g.update(); if (p.gear > g0) gearUp = true; }
        int gHigh = p.gear;
        g.ctl.throttle = 0; g.ctl.brake = 0.7f;
        for (int i = 0; i < 120 * 8; i++) { autoSteer(g, 0); g.update(); if (p.gear < gHigh) gearDown = true; }
        check(gearUp, "يصعد بالتعشيق مع التسارع", "ترس أعلى=" + gHigh);
        check(gearDown, "ينزل بالتعشيق مع التباطؤ", "ترس الآن=" + p.gear);
        boolean rpmOk = p.rpm > 600 && p.rpm < 9000;
        check(rpmOk, "دوران المحرك ضمن نطاق واقعي", String.format("%.0f لفة/د", p.rpm));

        System.out.println("=========== 6) تماس العجلات مع الأرض ===========");
        float worstGap = 0;
        for (int i = 0; i < 120 * 5; i++) { g.ctl.throttle = 0.5f; g.ctl.brake = 0; autoSteer(g, 0); g.update();
            for (int w = 0; w < 4; w++) {
                float gap = Math.abs(p.load[w]);
                if (gap > 1e6f) worstGap = 1e6f;
            }
        }
        boolean wheelsGrounded = true;
        for (int w = 0; w < 4; w++) if (p.load[w] <= 0f) wheelsGrounded = false;
        check(wheelsGrounded, "أربع عجلات محمّلة (لا طفو)",
                String.format("أحمال %.0f/%.0f/%.0f/%.0f N", p.load[0], p.load[1], p.load[2], p.load[3]));
        float yTerrain = g.renderer != null && g.renderer.terrNear != null
                ? g.renderer.terrNear.heightAt(p.x, p.z) : p.y;
        check(Math.abs(p.y - (p.track.PY[p.track.idx(p.s)])) < 1.2f, "السيارة ملتصقة بسطح المسار",
                String.format("y=%.2f سطح=%.2f", p.y, p.track.PY[p.track.idx(p.s)]));

        System.out.println("=========== 7) ثبات السرعة العالية ===========");
        float maxDev = 0;
        for (int i = 0; i < 120 * 25; i++) {
            g.ctl.throttle = 1f;
            autoSteer(g, 0);
            g.update();
            maxDev = Math.max(maxDev, Math.abs(p.off));
            if (!finite(p.x) || !finite(p.z) || !finite(p.u)) break;
        }
        check(finite(p.x) && finite(p.u) && finite(p.r), "لا قيم NaN/∞ في حالة السيارة");
        check(maxDev < g.track.half + 6f, "السيارة تبقى قريبة من المسار بسرعة عالية",
                String.format("أقصى انحراف %.1f م (نصف العرض %.1f)", maxDev, g.track.half));

        System.out.println("=========== 8) التصادم والحدود ===========");
        float beforeX = p.x, beforeZ = p.z;
        p.u = 40f;
        for (int i = 0; i < 120 * 6; i++) {
            g.ctl.steer = 1f;          // انحراف متعمّد نحو الحاجز
            g.ctl.throttle = 1f;
            g.update();
        }
        check(finite(p.x) && finite(p.z), "لا انفجار قيم بعد التصادم");
        float offAfter = Math.abs(p.off);
        check(offAfter < g.track.half + 12f, "الحواجز تمنع الخروج الحر",
                String.format("انحراف بعد 6 ث من الانحراف الكامل = %.1f م", offAfter));
        float moved = (float) Math.hypot(p.x - beforeX, p.z - beforeZ);
        check(moved > 5f, "السيارة ما زالت قابلة للحركة بعد التصادم",
                String.format("تحرّكت %.1f م", moved));

        System.out.println("=========== 8ب) التلف الحقيقي من التصادم ===========");
        check(p.dentN > 0, "التصادم أنتج انبعاجات هندسية", "عدد الانبعاجات=" + p.dentN);
        check(p.damageTotal > 0.02f, "مؤشر الضرر > 0", String.format("%.1f%%", p.damageTotal * 100));
        check(p.engineHealth < 1.0f, "المحرك فقد جزءاً من صحته",
                String.format("%.0f%%", p.engineHealth * 100));
        boolean anyBroken = p.lightBroken[0] || p.lightBroken[1] || p.lightBroken[2] || p.lightBroken[3];
        check(anyBroken || p.glassCrack > 0f, "أضرار بصرية مسجّلة (مصباح/زجاج)",
                "مصباح=" + anyBroken + " زجاج=" + String.format("%.2f", p.glassCrack)
                        + " · أقصى سرعة اقتراب " + String.format("%.1f م/ث (%.0f كم/س)",
                        p.maxImpactVn, p.maxImpactVn * 3.6f));

        // وحدة تلف مصابيح/زجاج: تصادم أمامي مباشر (لا يعتمد على زاوية الاصطدام في السيناريو)
        Core.Car dc = new Core.Car(Core.Spec.CARS[0], g.track);
        dc.reset(200f, 0);
        float sh = (float) Math.sin(dc.h), ch = (float) Math.cos(dc.h);
        dc.applyImpact(11f, sh, ch, true);                     // ضربة أمامية 40 كم/س
        boolean frontLight = dc.lightBroken[0] && dc.lightBroken[1];
        boolean rearLight = dc.lightBroken[2] || dc.lightBroken[3];
        float crackFront = dc.glassCrack;
        Core.Car dc2 = new Core.Car(Core.Spec.CARS[0], g.track);
        dc2.reset(200f, 0);
        dc2.applyImpact(11f, -sh, -ch, true);                   // ضربة خلفية
        boolean rearLight2 = dc2.lightBroken[2] && dc2.lightBroken[3];
        check(frontLight && !rearLight, "ضربة أمامية تكسر المصابيح الأمامية فقط",
                "أمامي=" + frontLight + " خلفي=" + rearLight);
        check(rearLight2, "ضربة خلفية تكسر المصابيح الخلفية", "خلفي=" + rearLight2);
        check(crackFront > 0.03f, "ضربة قوية تشقّق الزجاج", String.format("%.2f", crackFront));

        System.out.println("=========== 8ج) السيارة تبقى قابلة للقيادة بعد التلف ===========");
        float hp0 = p.engineHealth;
        g.ctl.steer = 0; g.ctl.throttle = 1f; g.ctl.brake = 0;
        for (int i = 0; i < 120 * 6; i++) { autoSteer(g, 0); g.update(); }
        check(p.kmh() > 40f, "تسارع ممكن بعد التلف (أداء أقل لا توقف)",
                String.format("%.0f كم/س، صحة المحرك %.0f%%", p.kmh(), hp0 * 100));

        System.out.println("=========== 9) عدّ اللفّات والإنهاء ===========");
        check(p.lap >= 0 && p.lap <= 3, "عدّاد اللفّات منطقي", "lap=" + p.lap);

        System.out.println("=========== 9ب) إكمال لفّة كاملة على المسار ===========");
        // إعادة ضبط السيارة على المسار ثم القيادة حتى خط البداية/النهاية
        p.reset(0, 0);
        p.lap = 0;
        float lapStart = 0;
        int laps0 = p.lap;
        boolean crossed = false;
        for (int i = 0; i < 120 * 220 && !crossed; i++) {
            autoSteer(g, 0);
            g.ctl.throttle = 1f;
            // كبح عند المنحنيات الحادة (نفس منطق الذكاء)
            int i7 = ((g.track.idx(p.s + 30) + 7) % g.track.N);
            g.ctl.brake = Math.abs(g.track.K[i7]) > 0.016f ? 0.35f : 0f;
            g.update();
            if (p.lap > laps0) crossed = true;
            lapStart += g.forcedDt;
        }
        check(crossed, "عبور خط البداية/النهاية واحتساب اللفّة",
                "زمن اللفّة " + String.format("%.1f ث", lapStart) + " · lap=" + p.lap);
        check(g.bestLap > 0f, "تسجيل أفضل زمن لفّة", String.format("%.2f ث", g.bestLap));

        System.out.println("=========== 10) ذكاء الخصوم بعد 90 ثانية ===========");
        int aiOnTrack = 0, aiTotal = 0;
        for (Core.Car c : g.cars) {
            if (c.isPlayer) continue;
            aiTotal++;
            if (Math.abs(c.off) < g.track.half + 4f && finite(c.s)) aiOnTrack++;
        }
        check(aiOnTrack == aiTotal, "كل الخصوم على المسار", aiOnTrack + "/" + aiTotal);
        boolean aiMoving = false;
        float maxTrav = 0;
        for (Core.Car c : g.cars) {
            if (c.isPlayer) continue;
            maxTrav = Math.max(maxTrav, c.travelled);
            if (c.travelled > 50f) aiMoving = true;
        }
        check(aiMoving, "الخصوم قطعوا مسافة فعلية", String.format("أقصى مسافة %.0f م", maxTrav));

        System.out.println("=========== 10ب) سباق كامل حتى خط النهاية ===========");
        // سباق لفّة واحدة من الصفر: يجب أن ينتهي بمرحلة النهاية وترتيب واضح
        Game gr = new Game();
        gr.renderer = new Renderer(gr, gr.track);
        gr.forcedDt = 1f / 120f;
        gr.mode = Game.MODE_RACE; gr.laps = 1; gr.carIdx = 0;
        gr.requestStart();
        for (int i = 0; i < 120 * 10 && gr.phase != Game.PH_RACE; i++) gr.update();
        int steps = 0;
        while (gr.phase == Game.PH_RACE && steps < 120 * 260) {
            Core.Car pl = gr.player;
            int idx = gr.track.idx(pl.s);
            float pathH = (float) Math.atan2(gr.track.TX[idx], gr.track.TZ[idx]);
            float psi = Core.normAngle(pathH - pl.h);
            gr.ctl.steer = Core.clamp(1.30f * psi + Core.clamp(0.13f * pl.off, -0.55f, 0.55f), -1f, 1f);
            gr.ctl.throttle = 1f;
            int i7 = ((idx + 7) % gr.track.N);
            gr.ctl.brake = Math.abs(gr.track.K[i7]) > 0.016f ? 0.3f : 0f;
            gr.update();
            steps++;
        }
        boolean raceDone = gr.phase == Game.PH_FINISH;
        check(raceDone, "السباق ينتهي بمرحلة النهاية", "زمن=" + Math.round(steps / 120f) + " ث");
        int finishers = 0;
        for (Core.Car c : gr.cars) if (c.finished) finishers++;
        check(gr.player != null && gr.player.finished, "اللاعب يُسجّل إنهاء السباق", "finished=" + finishers);
        check(gr.player != null && gr.player.bestLapT > 0f, "أفضل زمن لفّة للاعب مسجّل",
                gr.player != null ? String.format("%.2f ث", gr.player.bestLapT) : "-");

        System.out.println("=========== 10ج) الذكاء يتجاوز سيارة متوقفة على خط السباق ===========");
        // سيناريو كانت تفشل فيه: اللاعب يقف على الخط، فتصطف السيارات خلفه للأبد
        Game gb = new Game();
        gb.renderer = new Renderer(gb, gb.track);
        gb.forcedDt = 1f / 120f;
        gb.mode = Game.MODE_RACE; gb.laps = 1; gb.carIdx = 0;
        gb.requestStart();
        for (int i = 0; i < 120 * 10 && gb.phase != Game.PH_RACE; i++) gb.update();
        gb.ctl.throttle = 0f; gb.ctl.brake = 0f;          // اللاعب ساكن عمداً
        for (int i = 0; i < 120 * 70; i++) gb.update();
        int passed = 0;
        for (Core.Car c : gb.cars) if (!c.isPlayer && c.travelled > 400f) passed++;
        check(passed >= 4, "تجاوز عقبة ثابتة دون توقف دائم",
                passed + "/" + (gb.cars.size() - 1) + " عبروا 400 م، اللاعب في s="
                        + Math.round(gb.player.s) + " م");

        System.out.println("=========== 14) تماس العجلات والتعليق (Rule 2) ===========");
        Game gc = new Game();
        gc.renderer = new Renderer(gc, gc.track);
        gc.forcedDt = 1f / 120f;
        gc.mode = Game.MODE_RACE; gc.laps = 3; gc.carIdx = 0;
        gc.requestStart();
        for (int i = 0; i < 120 * 10 && gc.phase != Game.PH_RACE; i++) gc.update();
        final Core.Car cc = gc.player;

        // (1) ساكن على سطح مستوٍ: العجلات الأربع تلامس
        gc.ctl.throttle = 0; gc.ctl.brake = 0; gc.ctl.steer = 0; gc.ctl.hand = 0;
        cc.u = 0; cc.v = 0; cc.r = 0;
        for (int i = 0; i < 120 * 3; i++) gc.update();
        float maxGapFlat = 0;
        for (int w = 0; w < 4; w++)
            maxGapFlat = Math.max(maxGapFlat,
                    Math.abs(wheelBottomWorld(cc, w) - gc.track.yAt(cc.s)));
        check(maxGapFlat < 0.002f, "العجلات الأربع تلامس الأرض على سطح مستوٍ",
                String.format("أقصى فرق %.4f م", maxGapFlat));
        check(Math.abs(cc.vy) < 0.05f && cc.airTime == 0f, "السيارة لا تطفو وهي واقفة",
                String.format("vy=%.4f طيران=%.2f ث", cc.vy, cc.airTime));
        check(Math.abs(cc.y - gc.track.yAt(cc.s)) < 0.002f, "السيارة لا تغوص في الطريق",
                String.format("y=%.4f سطح=%.4f", cc.y, gc.track.yAt(cc.s)));

        // (2) التعليق ينضغط تحت الفرملة ويمتد تحت التسارع
        gc.ctl.throttle = 0; gc.ctl.brake = 1f;
        for (int i = 0; i < 120; i++) gc.update();      // تسريع سابق؟ لا: نكبح من سكون
        cc.u = 26f;
        for (int i = 0; i < 90; i++) gc.update();
        float compFrontBrake = (cc.wheelComp[0] + cc.wheelComp[1]) * 0.5f;
        gc.ctl.brake = 0; gc.ctl.throttle = 1f;
        for (int i = 0; i < 150; i++) { autoSteer(gc, 0); gc.update(); }
        float compRearAccel = (cc.wheelComp[2] + cc.wheelComp[3]) * 0.5f;
        check(compFrontBrake > 0.004f, "التعليق ينضغط عند الفرملة (مقدمة)",
                String.format("انضغاط أمامي %.1f مم", compFrontBrake * 1000));
        check(compRearAccel > 0.004f, "التعليق ينضغط عند التسارع (خلف)",
                String.format("انضغاط خلفي %.1f مم", compRearAccel * 1000));

        // (3) على المنحدر: التماس محفوظ وpitch يعمل
        float steepIdx = 0, steep = 0;
        for (int i = 0; i < gc.track.N; i++) {
            float sl = Math.abs(gc.track.slopeAt(i * gc.track.step));
            if (sl > steep) { steep = sl; steepIdx = i * gc.track.step; }
        }
        cc.reset(steepIdx, 0); cc.u = 0;
        for (int i = 0; i < 60; i++) gc.update();
        float gapSlope = 0;
        for (int w = 0; w < 4; w++)
            gapSlope = Math.max(gapSlope,
                    Math.abs(wheelBottomWorld(cc, w) - gc.track.yAt(cc.s)));
        check(gapSlope < 0.003f, "التماس محفوظ على أشد منحدر",
                String.format("ميل %.1f° · فرق %.4f م", Math.toDegrees(steep), gapSlope));

        // (4) لفّة كاملة: لا غوص/طفو في أي لحظة
        cc.reset(0, 0);
        gc.ctl.throttle = 1f; gc.ctl.brake = 0;
        float worstLow = 0, worstHigh = 0, maxAir = 0;
        for (int i = 0; i < 120 * 130; i++) {
            autoSteer(gc, 0);
            int i7 = ((gc.track.idx(cc.s + 30) + 7) % gc.track.N);
            gc.ctl.brake = Math.abs(gc.track.K[i7]) > 0.016f ? 0.35f : 0f;
            gc.update();
            float surf = gc.track.yAt(cc.s);
            if (cc.airTime == 0f) {           // على الأرض فقط: الطفو في الهواء سلوك فيزيائي سليم
                for (int w = 0; w < 4; w++) {
                    float g2 = wheelBottomWorld(cc, w) - surf;
                    worstLow = Math.min(worstLow, g2);
                    worstHigh = Math.max(worstHigh, g2);
                }
            }
            maxAir = Math.max(maxAir, cc.airTime);
        }
        check(worstLow > -0.004f, "لا غوص للإطارات خلال لفّة كاملة",
                String.format("أقصى غوص %.1f مم", -worstLow * 1000));
        check(worstHigh < 0.006f, "لا طفو للإطارات خلال لفّة كاملة",
                String.format("أقصى طفو %.1f مم (طيران أقصى %.2f ث)", worstHigh * 1000, maxAir));

        // (5) الهبوط بعد قفزة
        cc.reset(400f, 0);
        cc.y = gc.track.yAt(cc.s) + 1.4f;      // 1.4 م في الهواء
        cc.vy = 0f; cc.airTime = 0f;
        float airFrames = 0, landV = 0;
        boolean landed = false;
        for (int i = 0; i < 120 * 5 && !landed; i++) {
            gc.update();
            if (cc.airTime > 0) airFrames += gc.forcedDt;
            else if (airFrames > 0) { landed = true; landV = cc.landImpact; }
        }
        check(landed && Math.abs(cc.y - gc.track.yAt(cc.s)) < 0.01f,
                "الهبوط بعد قفزة يعيد السيارة للسطح",
                String.format("طيران %.2f ث · صدمة الهبوط %.2f · y=%.3f", airFrames, landV, cc.y));
        boolean finite = !Float.isNaN(cc.x) && !Float.isNaN(cc.y) && !Float.isNaN(cc.u);
        check(finite, "لا قيم غير منتهية بعد الهبوط", "u=" + String.format("%.1f", cc.u));

        System.out.println("=========== 15) الزمن الحقيقي (Rule: slow-motion) ===========");
        {
            // جهاز بطيء: إطار كل 0.333 ث (3 FPS). 1 ثانية لعبة == 1 ثانية حقيقية.
            Renderer.HEADLESS = true;
            Game gt = new Game();
            gt.renderer = new Renderer(gt, gt.track);
            gt.mode = Game.MODE_RACE; gt.laps = 3; gt.carIdx = 0;
            gt.requestStart();
            for (int i = 0; i < 400 && gt.phase != Game.PH_RACE; i++) gt.update(0.016f);
            float t0 = gt.raceTime;
            int frames = 30;
            for (int i = 0; i < frames; i++) gt.update(0.3333f);
            float elapsed = gt.raceTime - t0;
            float wall = frames * 0.3333f;
            float ratio = elapsed / wall;
            check(ratio > 0.99f && ratio < 1.01f, "زمن اللعبة = الزمن الحقيقي عند 3 إطارات/ثانية",
                    String.format("%.2f ث لعبة / %.2f ث حقيقية = %.0f%%", elapsed, wall, ratio * 100));

            // والتسارع لا يتباطأ: 8 ث حقيقية عند 3 FPS تعطي أكثر من 100 كم/س
            Game ga = new Game();
            ga.renderer = new Renderer(ga, ga.track);
            ga.mode = Game.MODE_RACE; ga.laps = 3; ga.carIdx = 0;
            ga.requestStart();
            for (int i = 0; i < 400 && ga.phase != Game.PH_RACE; i++) ga.update(0.016f);
            ga.ctl.throttle = 1f;
            Core.Car pc = ga.player;
            float s0 = pc.travelled;
            for (int i = 0; i < 24; i++) { laneSteer(ga, 25); ga.update(0.3333f); }   // 8 ث حقيقية
            float dist8 = pc.travelled - s0;
            check(pc.kmh() > 100f, "التسارع لا يتباطأ مع بطء الإطارات",
                    String.format("بعد 8 ث حقيقية: %.0f كم/س · %.0f م", pc.kmh(), dist8));
        }

        System.out.println("=========== 16) لا ضرر وهمي على الطريق (Rule: phantom damage) ===========");
        {
            // (أ) عتبات الضرر نفسها: احتكاك بطيء بلا ضرر، ارتطام/هبوط عنيف يضرّ
            Renderer.HEADLESS = true;
            Game gu = new Game();
            gu.renderer = new Renderer(gu, gu.track);
            gu.forcedDt = 1f / 120f;
            gu.mode = Game.MODE_RACE; gu.laps = 3; gu.carIdx = 0;
            gu.requestStart();
            for (int i = 0; i < 120 * 10 && gu.phase != Game.PH_RACE; i++) gu.update();
            Core.Car cu = gu.player;
            float d0 = cu.damageTotal;
            cu.applyImpact(2.0f, 0f, 1f, true);      // ~7 كم/س احتكاك بالحاجز
            cu.applyLandingDamage(4.5f);             // هبوط خفيف
            check(cu.damageTotal <= d0 + 0.0001f, "احتكاك 7 كم/س وهبوط 4.5 م/ث لا يضرّان",
                    String.format("ضرر %.2f%% ← %.2f%%", d0 * 100, cu.damageTotal * 100));
            float d1 = cu.damageTotal;
            cu.applyImpact(11.0f, 0f, 1f, true);     // 40 كم/س ارتطام حقيقي
            cu.applyLandingDamage(9.0f);
            check(cu.damageTotal > d1 + 0.01f, "ارتطام 40 كم/س وهبوط 9 م/ث يضرّان فعلاً",
                    String.format("ضرر %.2f%% ← %.2f%%", d1 * 100, cu.damageTotal * 100));

            // (ب) دقيقة كاملة قيادة في المسار بلا أي تصادم ⇒ صفر ضرر
            Game gn = new Game();
            gn.renderer = new Renderer(gn, gn.track);
            gn.forcedDt = 1f / 120f;
            gn.mode = Game.MODE_RACE; gn.laps = 3; gn.carIdx = 0;
            gn.requestStart();
            for (int i = 0; i < 120 * 10 && gn.phase != Game.PH_RACE; i++) gn.update();
            Core.Car pn = gn.player;
            float maxOff = 0;
            for (int i = 0; i < 120 * 60; i++) {         // 60 ث قيادة محافظة داخل المسار
                laneSteer(gn, 25);
                gn.ctl.throttle = pn.u > 20f ? 0f : 0.7f;
                gn.ctl.brake = pn.u > 24f ? 0.12f : 0f;
                gn.update();
                maxOff = Math.max(maxOff, Math.abs(pn.off));
            }
            check(maxOff < 7.0f, "القيادة بقيت داخل المسار (اختبار صالح)",
                    String.format("أقصى انحراف %.2f م من المركز", maxOff));
            check(pn.damageTotal < 0.001f, "صفر ضرر خلال 60 ث قيادة نظيفة",
                    String.format("ضرر %.2f%% · انبعاجات %d", pn.damageTotal * 100, pn.dentN));
            check(pn.dentN == 0, "لا انبعاجات من القيادة العادية", "عدد=" + pn.dentN);
        }

        System.out.println("=========== 17) الخصوم موجودون ويظهرون في الترتيب ===========");
        {
            Renderer.HEADLESS = true;
            Game go = new Game();
            go.renderer = new Renderer(go, go.track);
            go.forcedDt = 1f / 120f;
            go.mode = Game.MODE_RACE; go.laps = 3; go.carIdx = 0;
            go.requestStart();
            for (int i = 0; i < 120 * 10 && go.phase != Game.PH_RACE; i++) go.update();
            int n = go.cars.size();
            for (int i = 0; i < 120 * 20; i++) go.update();
            int move = 0;
            for (Core.Car c : go.cars) if (!c.isPlayer && c.travelled > 100f) move++;
            check(n == 6 && move >= 5, "6 سيارات و5 خصوم يتحركون فعلاً",
                    n + " سيارات · " + move + " خصوم قطعوا >100 م");
            int pos = go.position();
            check(pos >= 1 && pos <= n, "الترتيب ضمن عدد السيارات", pos + "/" + n);
            check(go.activeCount >= 1, "عدّاد السيارات النشطة يعمل", "نشطة=" + go.activeCount);
            int before = go.position();
            go.player.lap = 2; go.player.lapDist = 0f;
            int after = go.position();
            check(after <= before, "الترتيب يتحسّن بالتقدّم في السباق",
                    "قبل=" + before + " بعد=" + after);
        }

        System.out.println("=========== 18) حلقة الجبال ناعمة بلا سلالم (Rule 6) ===========");
        {
            Renderer.HEADLESS = true;
            Game gm = new Game();
            Renderer rm = new Renderer(gm, gm.track);
            gm.renderer = rm;
            rm.buildFarRing();
            float[] d = rm.farMesh.data;
            int nv = rm.farMesh.n / 9;
            int nan = 0;
            // رؤوس حرف الجبال: على أبعد حلقة (نصف قطر > 3150 م)
            float[] ang = new float[nv], hy = new float[nv];
            int m = 0;
            for (int i = 0; i < nv; i++) {
                float x = d[i * 9], y = d[i * 9 + 1], z = d[i * 9 + 2];
                if (Float.isNaN(x) || Float.isNaN(y) || Float.isNaN(z)) { nan++; continue; }
                if (Math.abs(x) + Math.abs(z) < 0) continue;
                float r = (float) Math.hypot(x, z);
                if (r > 3150f) { ang[m] = (float) Math.atan2(z, x); hy[m] = y; m++; }
            }
            Integer[] ord = new Integer[m];
            for (int i = 0; i < m; i++) ord[i] = i;
            final float[] A = ang; final float[] H2 = hy;
            java.util.Arrays.sort(ord, new java.util.Comparator<Integer>() {
                public int compare(Integer a, Integer b) { return Float.compare(A[a], A[b]); }
            });
            float maxJump = 0, ylo = 1e9f, yhi = -1e9f;
            int ridgeSteps = 0;
            float prevY = Float.NaN, prevA = Float.NaN;
            for (int i = 0; i < m; i++) {
                float y = H2[ord[i]], a2 = A[ord[i]];
                ylo = Math.min(ylo, y); yhi = Math.max(yhi, y);
                if (!Float.isNaN(prevY) && Math.abs(a2 - prevA) > 1e-4f) {
                    maxJump = Math.max(maxJump, Math.abs(y - prevY));
                    ridgeSteps++;
                }
                prevY = y; prevA = a2;
            }
            float arc = (float) (2 * Math.PI * 3300.0 / 384);
            check(nan == 0, "لا قيم غير منتهية في حلقة الجبال", "NaN=" + nan + " رأس=" + nv);
            check(m >= 700, "حرف الجبال مبنيّ برؤوس كافية", "رؤوس الحرف=" + m + " خطوات=" + ridgeSteps);
            check(maxJump / arc < 0.75f, "حرف الجبال مستمر بلا سلالم",
                    String.format("أقصى فرق %.1f م على %.0f م = ميل %.2f · ارتفاع %.0f..%.0f م",
                            maxJump, arc, maxJump / arc, ylo, yhi));
            check(yhi > 380f, "قمم الجبال مرتفعة كفاية لتكوّن أفقاً", String.format("أعلى قمّة %.0f م", yhi));
        }

        System.out.println("=========== 11) الكاميرات ===========");
        boolean camOk = true;
        StringBuilder camInfo = new StringBuilder();
        for (int m = 0; m < 4; m++) {
            g.camMode = m;
            g.update();
            float above = g.cam[1] - g.track.PY[g.track.idx(p.s)];
            if (!finite(g.cam[0]) || !finite(g.cam[2]) || above < -1.5f) camOk = false;
            camInfo.append(String.format("m%d:%.1f ", m, above));
        }
        check(camOk, "كل أنماط الكاميرا صالحة وفوق الأرض", camInfo.toString().trim());

        System.out.println("=========== 12) الواجهة والقيم ===========");
        check(p.u * 3.6f >= 0 && p.u * 3.6f < 500, "السرعة المعروضة منطقية",
                String.format("%.0f كم/س", p.u * 3.6f));
        check(g.lapInfo() != null, "نص معلومات اللفّة متاح");

        System.out.println("=========== 13) الحفظ والتحميل ===========");
        Save.dir = new java.io.File(System.getProperty("java.io.tmpdir", "."));
        g.bestLap = 61.234f; g.carIdx = 2; g.laps = 5; g.camMode = 3;
        boolean saved = Save.save(g);
        check(saved, "الحفظ إلى القرص ينفّذ بلا استثناء");
        Game g2 = new Game();
        g2.bestLap = 0; g2.carIdx = 0; g2.laps = 1; g2.camMode = 0;
        boolean loaded = Save.load(g2);
        check(loaded && Math.abs(g2.bestLap - 61.234f) < 0.01f && g2.carIdx == 2
                && g2.laps == 5 && g2.camMode == 3, "التحميل يعيد القيم المحفوظة",
                String.format("best=%.3f car=%d laps=%d cam=%d", g2.bestLap, g2.carIdx, g2.laps, g2.camMode));

        System.out.println();
        System.out.println("================ الحصيلة ================");
        System.out.println("PASS=" + pass + "  FAIL=" + fail + "  BLOCKED=" + blocked);
        if (fail > 0) System.exit(1);
    }
}
