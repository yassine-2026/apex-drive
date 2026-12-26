package com.apex.drive;

/** يتحقق أن السيارة ترجع للخلف عند الضغط على الفرامل وهي واقفة، وتعود للأمام بالوقود. */
public class ReverseTest {
    public static void main(String[] a) {
        Core.Track t = new Core.Track();
        Core.Car c = new Core.Car(Core.Spec.CARS[0], t);
        Core.Input in = new Core.Input();
        in.allowRev = true;
        Core.Assist as = new Core.Assist();
        float dt = 1f / 300f;

        // 1) وقوف تام مع فرامل 1.2 ثانية
        for (int i = 0; i < 360; i++) { in.brake = 1f; in.throttle = 0f; c.step(dt, in, as); }
        System.out.printf("بعد 1.2 ث فرامل: inReverse=%s  سرعة=%.2f م/ث (%.1f كم/س)  مسافة=%.2f م%n",
                c.inReverse, c.u, c.kmh(), c.s);
        boolean ok1 = c.inReverse;

        // 2) الاستمرار بالفرامل 3 ثوانٍ → يجب أن يتراجع فعلياً
        float s0 = c.s;
        for (int i = 0; i < 900; i++) { in.brake = 1f; in.throttle = 0f; c.step(dt, in, as); }
        float moved = c.s - s0;
        System.out.printf("رجوع 3 ث: u=%.2f م/ث · إزاحة على المسار=%.2f م · ترس=%d%n", c.u, moved, c.gear);
        boolean ok2 = c.u < -0.5f;

        // 3) الوقود يعيد الترس الأول ويتحرك للأمام
        for (int i = 0; i < 600; i++) { in.brake = 0f; in.throttle = 1f; c.step(dt, in, as); }
        System.out.printf("بعد 2 ث وقود: inReverse=%s  u=%.2f م/ث (%.1f كم/س)%n", c.inReverse, c.u, c.kmh());
        boolean ok3 = !c.inReverse && c.u > 0.5f;

        // 4) في الرجوع: السرعة القصوى محدودة
        Core.Car c2 = new Core.Car(Core.Spec.CARS[2], t);
        float maxBack = 0;
        for (int i = 0; i < 3000; i++) {
            in.brake = 1f; in.throttle = 0f; c2.step(dt, in, as);
            maxBack = Math.min(maxBack, c2.u);
        }
        System.out.printf("أقصى سرعة رجوع (سوبركار): %.1f كم/س%n", -maxBack * 3.6f);
        boolean ok4 = -maxBack * 3.6f < 40f;

        boolean pass = ok1 && ok2 && ok3 && ok4;
        System.out.println(pass ? "ReverseTest: PASS" : "ReverseTest: FAIL");
    }
}
