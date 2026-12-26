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

    static void check(boolean ok, String what, String detail) {
        if (ok) { pass++; System.out.println("  PASS  " + what + (detail.isEmpty() ? "" : "  [" + detail + "]")); }
        else { fail++; System.out.println("  FAIL  " + what + (detail.isEmpty() ? "" : "  [" + detail + "]")); }
    }

    static void check(boolean ok, String what) { check(ok, what, ""); }

    static boolean finite(float v) { return !Float.isNaN(v) && !Float.isInfinite(v); }

    /** نفس قانون التوجيه المستخدم في ذكاء الخصوم (Core.AIDriver) ليبقى اللاعب على المسار. */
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
                "مصباح=" + anyBroken + " زجاج=" + String.format("%.2f", p.glassCrack));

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
