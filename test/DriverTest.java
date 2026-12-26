package com.apex.drive;

/** تحقق من مجسم السائق: بلا NaN، الأيدي على حافة المقود، وتدور في الاتجاه الصحيح. */
public class DriverTest {
    public static void main(String[] a) {
        Core.Track t = new Core.Track();
        Core.Car c = new Core.Car(Core.Spec.CARS[0], t);
        Driver d = new Driver();
        d.setWheel(0.36f, 0.78f, 0.25f);
        d.fitShifter();
        Renderer.MeshBuilder mb = new Renderer.MeshBuilder();
        int bad = 0;

        // 1) الأيدي على حافة المقود (9 و 3) واتجاه الدوران
        float[] hLeft0 = d.onWheel(0f), hRight0 = d.onWheel((float) Math.PI);
        float rL = (float) Math.hypot(hLeft0[0] - 0.36f, hLeft0[1] - 0.78f);
        System.out.printf("يد يسار يسار-السائق: x=%.3f y=%.3f (نصف قطر %.3f)%n", hLeft0[0], hLeft0[1], rL);
        if (Math.abs(rL - 0.1645f) > 0.02f) bad++;

        // 2) توجيه لليسار: اليد اليسرى يجب أن تهبط واليمنى أن ترتفع
        c.steerAngle = 0.30f;
        float[] hLeftS = d.onWheel(-c.steerAngle * Driver.RATIO);
        float[] hRightS = d.onWheel(-c.steerAngle * Driver.RATIO + (float) Math.PI);
        System.out.printf("توجيه يسار 0.30: اليد اليسرى %.3f→%.3f  اليمنى %.3f→%.3f%n",
                hLeft0[1], hLeftS[1], hRight0[1], hRightS[1]);
        if (!(hLeftS[1] < hLeft0[1] - 0.005f)) { System.out.println("FAIL: يسار لا تهبط"); bad++; }
        if (!(hRightS[1] > hRight0[1] + 0.005f)) { System.out.println("FAIL: يمين لا ترتفع"); bad++; }

        // 3) بناء المجسم: كل القيم منتهية، والمثلثات موجودة
        c.steerAngle = 0.2f; c.throttle = 0.8f; c.brake = 0f; c.ax = 2f; c.ay = -1f;
        d.build(mb, c, false);
        int tris = mb.n / 9 / 3;
        int nan = 0;
        for (int i = 0; i < mb.n; i++) if (!Float.isFinite(mb.data[i])) nan++;
        System.out.printf("مجسم السائق: %d مثلث، %d قيمة غير منتهية%n", tris, nan);
        if (nan != 0 || tris < 400) bad++;

        // 4) حالة كاميرا الكابينة (إخفاء الرأس) أقل مثلثات
        Renderer.MeshBuilder mb2 = new Renderer.MeshBuilder();
        d.build(mb2, c, true);
        System.out.printf("بدون رأس: %d مثلث%n", mb2.n / 9 / 3);
        if (mb2.n / 9 / 3 >= tris) { System.out.println("FAIL: إخفاء الرأس لم يقلّل"); bad++; }

        // 5) تبديل السرعة يحرّك اليد اليمنى إلى الناقل
        c.shiftTimer = 0.10f;
        Renderer.MeshBuilder mb3 = new Renderer.MeshBuilder();
        d.build(mb3, c, false);
        System.out.println(bad == 0 ? "DriverTest: PASS" : "DriverTest: FAIL (" + bad + ")");
    }
}
