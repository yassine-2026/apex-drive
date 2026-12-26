package com.apex.drive;

/** اختبار حلقة اللعبة كاملة (نفس كود APK) على JVM بدون رسوميات */
public class LogicTest {
    static int fails = 0;
    static void check(boolean ok, String what) {
        System.out.println((ok ? "  PASS " : "  FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] a) {
        Renderer.HEADLESS = true;
        Game g = new Game();
        g.renderer = new Renderer(g, g.track);
        g.forcedDt = 1f / 60f;

        System.out.println("— القائمة → سباق");
        check(g.phase == Game.PH_MENU, "البداية في القائمة");
        // تنقّل في القائمة: تغيير الوضع/السيارة/المساعدات
        g.mode = Game.MODE_RACE; g.carIdx = 1; g.laps = 1;
        g.assists.tcs = true; g.assists.esp = true;
        g.requestStart();
        g.update();
        check(g.phase == Game.PH_COUNT, "العد التنازلي بدأ");
        check(g.cars.size() == 6, "6 سيارات على الشبكة");
        check(g.player != null && g.player.isPlayer, "اللاعب موجود");

        System.out.println("— عد تنازلي → سباق");
        for (int i = 0; i < 240; i++) g.update();
        check(g.phase == Game.PH_RACE, "السباق بدأ بعد العد");

        System.out.println("— 240 ثانية سياقة كاملة (تحكم تلقائي على المسار)");
        g.ctl.throttle = 1;
        float maxKmh = 0; int bad = 0; float minLap = 0;
        for (int i = 0; i < 60 * 260; i++) {
            // سائق بسيط يبقى على المسار
            Core.Track t = g.track;
            int idx = t.idx(g.player.s);
            float pathH = (float) Math.atan2(t.TX[idx], t.TZ[idx]);
            float psi = Core.normAngle(pathH - g.player.h);
            g.ctl.steer = Core.clamp(1.3f * psi + Core.clamp(0.13f * g.player.off, -0.55f, 0.55f) - 0.06f * g.player.r, -1, 1);
            g.update();
            maxKmh = Math.max(maxKmh, g.player.kmh());
            if (!finite(g.player.x) || !finite(g.player.u) || !finite(g.player.h) || !finite(g.cam[0])) bad++;
            if (g.phase == Game.PH_FINISH) break;
        }
        check(bad == 0, "لا قيم غير رقمية في 260 ث (" + bad + " خطأ)");
        check(maxKmh > 120, "سرعة قصوى واقعية: " + (int) maxKmh + " كم/س");
        check(g.phase == Game.PH_FINISH, "السباق انتهى وظهرت النتائج");
        check(g.player.lap >= g.laps, "اللاعب أكمل " + g.player.lap + " لفات");
        check(g.bestLap > 30 && g.bestLap < 300, "أفضل لفة: " + HudView.fmt(g.bestLap));
        check(g.position() >= 1 && g.position() <= 6, "المركز: " + g.position() + "/6");
        check(g.standings().size() == 6, "جدول النتائج 6 سيارات");
        boolean sorted = true;
        java.util.List<Core.Car> st = g.standings();
        for (int i = 1; i < st.size(); i++) {
            Core.Car p0 = st.get(i - 1), p1 = st.get(i);
            if (p0.finished && p1.finished && p1.finishTime < p0.finishTime) sorted = false;
        }
        check(sorted, "ترتيب النتائج صحيح");

        System.out.println("— إيقاف مؤقت / استئناف / قائمة");
        g.phase = Game.PH_PAUSE;
        g.update();
        check(g.phase == Game.PH_PAUSE, "توقف مؤقت");
        g.requestResume(); g.update();
        check(g.phase == Game.PH_RACE, "استئناف");
        g.requestMenu(); g.update();
        check(g.phase == Game.PH_MENU && g.cars.isEmpty(), "عودة للقائمة وتفريغ السيارات");

        System.out.println("— وضع الدرِفت وضد الساعة");
        g.mode = Game.MODE_DRIFT; g.carIdx = 2; g.laps = 3;
        g.requestStart(); g.update();
        for (int i = 0; i < 300; i++) g.update();
        check(g.cars.size() == 6, "درِفت: 6 سيارات");
        g.requestMenu(); g.update();
        g.mode = Game.MODE_TT; g.carIdx = 0;
        g.requestStart(); g.update();
        check(g.cars.size() == 1, "ضد الساعة: سيارة واحدة");
        for (int i = 0; i < 60 * 30; i++) { g.ctl.throttle = 1; g.update(); }
        check(finite(g.player.x), "ضد الساعة يعمل بدون أخطاء");

        System.out.println("— كاميرات + HUD");
        for (int m = 0; m < 3; m++) { g.camMode = m; g.update(); check(finite(g.cam[1]) && g.cam[1] > 0, "كاميرا " + m); }
        check(HudView.fmt(0).equals("--:--.---"), "تنسيق زمن فارغ");
        check(HudView.fmt(75.5f).equals("1:15.500"), "تنسيق 75.5 = " + HudView.fmt(75.5f));

        System.out.println(fails == 0 ? "\nالنتيجة: كل الفحوص نجحت ✓" : "\nالنتيجة: " + fails + " فشل ✗");
        if (fails > 0) System.exit(1);
    }

    static boolean finite(float f) { return !Float.isNaN(f) && !Float.isInfinite(f); }
}
