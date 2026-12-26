package com.apex.drive;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;

/** واجهة اللاعب (Canvas) + أدوات التحكم باللمس */
public class HudView extends View {

    final Game g;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);   // نص
    final Paint ps = new Paint(Paint.ANTI_ALIAS_FLAG);   // صلب
    final RectF r = new RectF();
    final Path path = new Path();
    float W, H, dp;
    Typeface tfBlack, tfMed, tfNum;
    Path mapPath;
    float mapMinX, mapMinZ, mapScale;

    // أزرار
    final RectF btnStart = new RectF(), btnResume = new RectF(), btnMenu = new RectF(),
            btnAgain = new RectF(), btnRestart = new RectF();
    final RectF[] btnMode = {new RectF(), new RectF(), new RectF()};
    final RectF[] btnCar = {new RectF(), new RectF(), new RectF()};
    final RectF[] btnLaps = {new RectF(), new RectF(), new RectF()};
    final RectF[] btnAssist = {new RectF(), new RectF(), new RectF()};
    final RectF btnPause = new RectF(), btnCam = new RectF(), btnSound = new RectF();

    // تحكم
    float padX, padY, padR, gasX, gasY, gasR, brkX, brkY, brkR, hbX, hbY, hbR;
    int pidSteer = -1, pidGas = -1, pidBrk = -1, pidHand = -1;
    float steerDownX = 0, steerDown = 0;
    float steerVis = 0;

    public HudView(Context c, Game game) {
        super(c);
        g = game;
        setFocusable(true);
        setClickable(true);
        tfBlack = Typeface.create("sans-serif-black", Typeface.BOLD);
        tfMed = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        tfNum = Typeface.create("sans-serif-condensed", Typeface.BOLD);
        dp = getResources().getDisplayMetrics().density;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        W = w; H = h;
        layout();
        buildMap();
    }

    void layout() {
        float s = Math.min(W, H);
        padR = s * 0.145f;
        padX = padR * 1.20f;
        padY = H - padR * 1.18f;
        gasR = s * 0.105f;
        gasX = W - gasR * 1.30f; gasY = H - gasR * 1.25f;
        brkR = s * 0.082f;
        brkX = gasX - gasR - brkR * 1.35f; brkY = H - brkR * 1.45f;
        hbR = s * 0.052f;
        hbX = brkX - brkR - hbR * 1.25f; hbY = H - hbR * 1.9f;

        float bw = Math.min(W * 0.30f, 300 * dp), bh = 62 * dp;
        btnStart.set(W / 2 - bw / 2, H - bh - 26 * dp, W / 2 + bw / 2, H - 26 * dp);
        float cx = W / 2;
        float cy = H * 0.44f;
        float mw = Math.min(W * 0.26f, 250 * dp), mh = 58 * dp;
        for (int i = 0; i < 3; i++)
            btnMode[i].set(cx - mw * 1.5f - 10 * dp + i * (mw + 10 * dp), cy, cx - mw * 1.5f - 10 * dp + i * (mw + 10 * dp) + mw, cy + mh);
        float cw = mw * 0.94f, chh = 96 * dp;
        for (int i = 0; i < 3; i++)
            btnCar[i].set(cx - cw * 1.5f - 8 * dp + i * (cw + 8 * dp), cy + mh + 70 * dp,
                    cx - cw * 1.5f - 8 * dp + i * (cw + 8 * dp) + cw, cy + mh + 70 * dp + chh);
        for (int i = 0; i < 3; i++) {
            btnLaps[i].set(cx + mw * 1.5f + 6 * dp - (3 - i) * (46 * dp + 6 * dp), cy + mh + 30 * dp,
                    cx + mw * 1.5f + 6 * dp - (3 - i) * (46 * dp + 6 * dp) + 46 * dp, cy + mh + 30 * dp + 40 * dp);
        }
        for (int i = 0; i < 3; i++) {
            btnAssist[i].set(cx + mw * 1.5f + 6 * dp - (3 - i) * (46 * dp + 6 * dp), cy + mh + 86 * dp,
                    cx + mw * 1.5f + 6 * dp - (3 - i) * (46 * dp + 6 * dp) + 46 * dp, cy + mh + 86 * dp + 40 * dp);
        }
        btnPause.set(W - 52 * dp, 14 * dp, W - 14 * dp, 52 * dp);
        btnCam.set(W - 52 * dp, 58 * dp, W - 14 * dp, 96 * dp);
        btnSound.set(W - 52 * dp, 102 * dp, W - 14 * dp, 140 * dp);
        btnResume.set(cx - 130 * dp, H * 0.52f, cx + 130 * dp, H * 0.52f + 58 * dp);
        btnRestart.set(cx - 130 * dp, H * 0.52f + 70 * dp, cx + 130 * dp, H * 0.52f + 128 * dp);
        btnMenu.set(cx - 130 * dp, H * 0.52f + 140 * dp, cx + 130 * dp, H * 0.52f + 198 * dp);
        btnAgain.set(cx - 150 * dp, H - 86 * dp, cx - 10 * dp, H - 26 * dp);
    }

    void buildMap() {
        if (g.track == null) return;
        Core.Track t = g.track;
        float minX = 1e9f, maxX = -1e9f, minZ = 1e9f, maxZ = -1e9f;
        for (int i = 0; i < t.N; i++) {
            minX = Math.min(minX, t.PX[i]); maxX = Math.max(maxX, t.PX[i]);
            minZ = Math.min(minZ, t.PZ[i]); maxZ = Math.max(maxZ, t.PZ[i]);
        }
        mapMinX = minX; mapMinZ = minZ;
        float spanX = Math.max(1, maxX - minX), spanZ = Math.max(1, maxZ - minZ);
        mapScale = 1f / Math.max(spanX, spanZ);
        mapPath = new Path();
        for (int i = 0; i < t.N; i += 4) {
            float x = (t.PX[i] - minX) / Math.max(spanX, spanZ);
            float z = (t.PZ[i] - minZ) / Math.max(spanX, spanZ);
            if (i == 0) mapPath.moveTo(x, z); else mapPath.lineTo(x, z);
        }
        mapPath.close();
    }

    /* ================= الرسم ================= */
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (W == 0) return;
        switch (g.phase) {
            case Game.PH_MENU: drawMenu(c); break;
            case Game.PH_COUNT: drawHud(c); drawCountdown(c); break;
            case Game.PH_RACE: drawHud(c); break;
            case Game.PH_PAUSE: drawHud(c); drawPause(c); break;
            case Game.PH_FINISH: drawHud(c); drawResults(c); break;
        }
    }

    void text(Canvas c, String s, float x, float y, float size, int col, Typeface tf, Paint.Align al) {
        pt.setTextSize(size); pt.setColor(col); pt.setTypeface(tf); pt.setTextAlign(al);
        c.drawText(s, x, y, pt);
    }

    void roundRect(Canvas c, RectF rr, float rad, int fill, int stroke, float sw) {
        ps.setStyle(Paint.Style.FILL); ps.setColor(fill);
        c.drawRoundRect(rr, rad, rad, ps);
        if (stroke != 0) {
            ps.setStyle(Paint.Style.STROKE); ps.setColor(stroke); ps.setStrokeWidth(sw);
            c.drawRoundRect(rr, rad, rad, ps);
        }
        ps.setStyle(Paint.Style.FILL);
    }

    /* --------- القائمة --------- */
    void drawMenu(Canvas c) {
        // خلفية شفافة داكنة متدرجة
        p.setShader(new LinearGradient(0, 0, 0, H, new int[]{0xE6101826, 0xF00A0D14}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);

        float cx = W / 2;
        text(c, "APEX DRIVE", cx, H * 0.26f, Math.min(W * 0.10f, 74 * dp), 0xFFF2B33D, tfBlack, Paint.Align.CENTER);
        text(c, "سباق سيارات واقعي — محرك فيزياء رباعي العجلات", cx, H * 0.26f + 30 * dp,
                Math.min(W * 0.026f, 17 * dp), 0xFFB9C4D4, tfMed, Paint.Align.CENTER);

        String[] modes = {"سباق", "ضد الساعة", "درِفت"};
        String[] modesEn = {"RACE", "TIME TRIAL", "DRIFT"};
        for (int i = 0; i < 3; i++) {
            boolean sel = g.mode == i;
            roundRect(c, btnMode[i], 12 * dp, sel ? 0xFFF2B33D : 0x33FFFFFF, sel ? 0x00FFFFFF : 0x55FFFFFF, 1.5f * dp);
            text(c, modes[i], btnMode[i].centerX(), btnMode[i].centerY() + 2 * dp, 19 * dp,
                    sel ? 0xFF101722 : 0xFFE8EDF5, tfMed, Paint.Align.CENTER);
            text(c, modesEn[i], btnMode[i].centerX(), btnMode[i].centerY() + 19 * dp, 10 * dp,
                    sel ? 0xCC101722 : 0x99C8D2E0, tfNum, Paint.Align.CENTER);
        }

        // اختيار السيارة
        for (int i = 0; i < 3; i++) {
            Core.Spec sp = Core.Spec.CARS[i];
            boolean sel = g.carIdx == i;
            roundRect(c, btnCar[i], 12 * dp, sel ? 0x33F2B33D : 0x22000000, sel ? 0xFFF2B33D : 0x44FFFFFF, sel ? 2 * dp : 1 * dp);
            // لون السيارة
            ps.setColor(Color.rgb((int) (sp.color[0] * 255), (int) (sp.color[1] * 255), (int) (sp.color[2] * 255)));
            float sw = btnCar[i].width() * 0.30f;
            c.drawRoundRect(btnCar[i].left + 8 * dp, btnCar[i].top + 8 * dp,
                    btnCar[i].left + 8 * dp + sw, btnCar[i].top + 8 * dp + sw * 0.42f, 4 * dp, 4 * dp, ps);
            text(c, sp.name, btnCar[i].left + sw + 16 * dp, btnCar[i].top + 26 * dp, 14 * dp,
                    sel ? 0xFFF2B33D : 0xFFE8EDF5, tfMed, Paint.Align.LEFT);
            text(c, (int) sp.mass + " كغ · " + (sp.awd ? "دفع رباعي" : "دفع خلفي"),
                    btnCar[i].left + sw + 16 * dp, btnCar[i].top + 46 * dp, 10.5f * dp, 0xFF9FAEC2, tfMed, Paint.Align.LEFT);
            int hp = (int) (sp.torqueMax * 1.3558f * 1.02f);
            text(c, hp + " حصان · " + (int) (sp.torqueMax) + " نيوتن.م",
                    btnCar[i].left + sw + 16 * dp, btnCar[i].top + 64 * dp, 10.5f * dp, 0xFF9FAEC2, tfMed, Paint.Align.LEFT);
            text(c, "تماسك " + String.format("%.2f", sp.muF), btnCar[i].left + sw + 16 * dp,
                    btnCar[i].top + 82 * dp, 10.5f * dp, 0xFF7FD1A8, tfMed, Paint.Align.LEFT);
        }

        // لفات
        text(c, "اللفات", btnLaps[0].left - 8 * dp, btnLaps[0].centerY() + 5 * dp, 12 * dp, 0xFFB9C4D4, tfMed, Paint.Align.RIGHT);
        for (int i = 0; i < 3; i++) {
            int val = i + 1;
            boolean sel = g.laps == val;
            roundRect(c, btnLaps[i], 8 * dp, sel ? 0xFFF2B33D : 0x33FFFFFF, 0, 0);
            text(c, "" + val, btnLaps[i].centerX(), btnLaps[i].centerY() + 6 * dp, 17 * dp, sel ? 0xFF101722 : 0xFFE8EDF5, tfNum, Paint.Align.CENTER);
        }
        // المساعدات
        String[] an = {"ABS", "TCS", "ESP"};
        boolean[] av = {g.assists.abs, g.assists.tcs, g.assists.esp};
        for (int i = 0; i < 3; i++) {
            roundRect(c, btnAssist[i], 8 * dp, av[i] ? 0xFF2FA36B : 0x33FFFFFF, 0, 0);
            text(c, an[i], btnAssist[i].centerX(), btnAssist[i].centerY() + 5 * dp, 11 * dp,
                    av[i] ? 0xFF08120C : 0xFFB9C4D4, tfNum, Paint.Align.CENTER);
        }
        text(c, "المساعدات", btnAssist[0].left - 8 * dp, btnAssist[0].centerY() + 5 * dp, 12 * dp, 0xFFB9C4D4, tfMed, Paint.Align.RIGHT);

        // زر البدء
        roundRect(c, btnStart, 16 * dp, 0xFFF2B33D, 0x00FFFFFF, 0);
        text(c, "ابدأ السباق", btnStart.centerX(), btnStart.centerY() + 11 * dp, 24 * dp, 0xFF101722, tfBlack, Paint.Align.CENTER);
        text(c, "سيارات: vinish.dev (CC BY 4.0) · أصوات محركات حقيقية: Wikimedia Commons (CC BY 3.0)",
                cx, H - 12 * dp, 9 * dp, 0x77FFFFFF, tfNum, Paint.Align.CENTER);
        text(c, "إطارات واصطدام: OpenGameArt · نسخ ونصوص وسماء: Poly Haven (CC0) · تضاريس: DEM حقيقي (AWS Open Data)",
                cx, H - 5 * dp, 9 * dp, 0x66FFFFFF, tfNum, Paint.Align.CENTER);
    }

    /* --------- HUD --------- */
    void drawHud(Canvas c) {
        Core.Car pl = g.player;
        if (pl == null) return;

        // سرعة + ترس (أسفل يمين، فوق الأزرار)
        float spd = pl.kmh();
        float gx = gasX, gy = gasY - gasR - 34 * dp;
        text(c, "" + (int) spd, gx + gasR * 0.55f, gy, 46 * dp, 0xFFFFFFFF, tfBlack, Paint.Align.RIGHT);
        text(c, "كم/س", gx + gasR * 0.62f, gy - 4 * dp, 12 * dp, 0xFFB9C4D4, tfMed, Paint.Align.LEFT);
        // ترس
        float rgx = gx + gasR * 1.15f;
        ps.setColor(0xCC0B1018); c.drawCircle(rgx, gy - 12 * dp, 22 * dp, ps);
        ps.setStyle(Paint.Style.STROKE); ps.setColor(0xFFF2B33D); ps.setStrokeWidth(2 * dp);
        float frac = Math.min(1f, pl.rpm / pl.spec.redline);
        c.drawArc(new RectF(rgx - 22 * dp, gy - 34 * dp, rgx + 22 * dp, gy + 10 * dp), 200, 140 * frac, false, ps);
        ps.setStyle(Paint.Style.FILL);
        text(c, "" + pl.gear, rgx, gy - 4 * dp, 22 * dp, 0xFFFFFFFF, tfBlack, Paint.Align.CENTER);
        text(c, "ترس", rgx, gy + 10 * dp, 8 * dp, 0xFF9FAEC2, tfNum, Paint.Align.CENTER);

        // شريط دورات أعلى الشاشة
        float bw = W * 0.34f, bx = W / 2 - bw / 2, by = 10 * dp;
        ps.setColor(0x66101824); c.drawRoundRect(bx, by, bx + bw, by + 7 * dp, 3 * dp, 3 * dp, ps);
        int segs = 26;
        for (int i = 0; i < segs; i++) {
            float f0 = i / (float) segs;
            if (f0 > frac) break;
            int col = f0 < 0.6f ? 0xFF3ED08A : (f0 < 0.85f ? 0xFFF2C33D : 0xFFE8503A);
            ps.setColor(col);
            float sx = bx + bw * f0, sw = bw / segs - 2 * dp;
            c.drawRect(sx, by, sx + sw, by + 7 * dp, ps);
        }

        // موضع + لفة
        text(c, "الموضع " + g.position() + "/" + g.cars.size(), W - 16 * dp, 88 * dp, 15 * dp, 0xFFFFFFFF, tfNum, Paint.Align.RIGHT);
        text(c, "لفة " + Math.min(g.laps, Math.max(1, pl.lap + 1)) + "/" + g.laps, W - 16 * dp, 110 * dp, 15 * dp, 0xFFF2B33D, tfNum, Paint.Align.RIGHT);

        // الأزمنة (أعلى يسار)
        text(c, "الحالية  " + fmt(g.raceTime - g.lapStart), 16 * dp, 28 * dp, 15 * dp, 0xFFFFFFFF, tfNum, Paint.Align.LEFT);
        text(c, "أفضل    " + (g.bestLap > 0 ? fmt(g.bestLap) : "--:--.---"), 16 * dp, 48 * dp, 14 * dp, 0xFF9FE0B8, tfNum, Paint.Align.LEFT);
        float d = g.delta();
        if (!Float.isNaN(d)) {
            int col = d < 0 ? 0xFF7FE0A0 : 0xFFE86B58;
            text(c, (d < 0 ? "-" : "+") + String.format("%.2f", Math.abs(d)), 16 * dp, 68 * dp, 14 * dp, col, tfNum, Paint.Align.LEFT);
        }

        // خريطة مصغرة (أعلى يسار تحت الأزمنة)
        drawMinimap(c, 16 * dp, 84 * dp, 92 * dp);

        // شريط درِفت
        if (g.mode == Game.MODE_DRIFT && pl.driftScore > 1) {
            text(c, (int) pl.driftScore + " ×" + String.format("%.1f", 1f + Math.min(4f, pl.driftScore / 900f)),
                    W / 2, 44 * dp, 26 * dp, 0xFFF2B33D, tfBlack, Paint.Align.CENTER);
            text(c, "سلسلة انزلاق", W / 2, 62 * dp, 11 * dp, 0xFFB9C4D4, tfMed, Paint.Align.CENTER);
        }

        // أزرار جانبية
        drawerBtn(c, btnPause, "II");
        drawerBtn(c, btnCam, "CAM");
        drawerBtn(c, btnSound, g.muted ? "MUTE" : "SND");

        // أدوات التحكم
        drawControls(c, pl);
    }

    void drawerBtn(Canvas c, RectF b, String label) {
        roundRect(c, b, 8 * dp, 0x66101824, 0x33FFFFFF, 1 * dp);
        text(c, label, b.centerX(), b.centerY() + 5 * dp, 12 * dp, 0xFFE8EDF5, tfNum, Paint.Align.CENTER);
    }

    void drawMinimap(Canvas c, float x, float y, float size) {
        if (mapPath == null) return;
        ps.setColor(0x99101824);
        c.drawCircle(x + size / 2, y + size / 2, size / 2, ps);
        c.save();
        c.clipRect(x, y, x + size, y + size);
        c.translate(x + size * 0.06f, y + size * 0.06f);
        c.scale(size * 0.88f, size * 0.88f);
        p.setStyle(Paint.Style.STROKE); p.setColor(0xFF8FA3BB); p.setStrokeWidth(0.012f / (size / 100f));
        p.setStrokeWidth(1.6f * dp / size);
        c.drawPath(mapPath, p);
        p.setStyle(Paint.Style.FILL);
        // السيارات
        for (Core.Car cc : g.cars) {
            float mx = (cc.x - mapMinX) * mapScale, mz = (cc.z - mapMinZ) * mapScale;
            ps.setColor(cc.isPlayer ? 0xFFF2B33D : 0xFFE8EDF5);
            float rr = (cc.isPlayer ? 3.2f : 2.2f) * dp / size;
            c.drawCircle(mx, mz, rr, ps);
        }
        c.restore();
    }

    void drawControls(Canvas c, Core.Car pl) {
        // عجلة القيادة
        ps.setColor(0x55101824); c.drawCircle(padX, padY, padR, ps);
        ps.setStyle(Paint.Style.STROKE); ps.setColor(0x66FFFFFF); ps.setStrokeWidth(2 * dp);
        c.drawCircle(padX, padY, padR, ps);
        ps.setStyle(Paint.Style.FILL);
        c.save();
        c.rotate(steerVis * 38f, padX, padY);
        ps.setColor(0xCC1A2230); c.drawCircle(padX, padY, padR * 0.52f, ps);
        ps.setColor(0xCCE8EDF5);
        c.drawRoundRect(padX - padR * 0.50f, padY - padR * 0.09f, padX + padR * 0.50f, padY + padR * 0.09f, 4 * dp, 4 * dp, ps);
        c.drawRoundRect(padX - padR * 0.08f, padY - padR * 0.50f, padX + padR * 0.08f, padY + padR * 0.12f, 4 * dp, 4 * dp, ps);
        c.restore();
        // مؤشر
        ps.setColor(0xFFF2B33D);
        c.drawCircle(padX + steerVis * padR * 0.78f, padY, 6 * dp, ps);

        // دواسة الوقود
        boolean gasOn = pidGas >= 0;
        ps.setColor(gasOn ? 0xFF3ED08A : 0x66101824);
        c.drawCircle(gasX, gasY, gasR, ps);
        text(c, "وقود", gasX, gasY + 6 * dp, 14 * dp, gasOn ? 0xFF08120C : 0xFFE8EDF5, tfMed, Paint.Align.CENTER);

        // فرامل
        boolean brkOn = pidBrk >= 0;
        ps.setColor(brkOn ? 0xFFE8503A : 0x66101824);
        c.drawCircle(brkX, brkY, brkR, ps);
        text(c, "فرامل", brkX, brkY + 5 * dp, 12 * dp, brkOn ? 0xFFFFFFFF : 0xFFE8EDF5, tfMed, Paint.Align.CENTER);

        // فرامل يد
        boolean hbOn = pidHand >= 0;
        ps.setColor(hbOn ? 0xFFF2C33D : 0x44101824);
        c.drawCircle(hbX, hbY, hbR, ps);
        text(c, "يد", hbX, hbY + 4 * dp, 11 * dp, hbOn ? 0xFF101722 : 0xFFB9C4D4, tfMed, Paint.Align.CENTER);

        // شارات ABS/TCS/ESP
        float bx = gasX - gasR * 2.6f, by = gasY + gasR * 0.52f;
        String[] n = {"ABS", "TCS", "ESP"};
        boolean[] on = {pl.absOn, pl.tcsOn, pl.espOn};
        for (int i = 0; i < 3; i++) {
            roundRect(c, new RectF(bx + i * 34 * dp, by, bx + i * 34 * dp + 30 * dp, by + 17 * dp), 4 * dp,
                    on[i] ? 0xCCF2C33D : 0x33101824, 0, 0);
            text(c, n[i], bx + i * 34 * dp + 15 * dp, by + 12.5f * dp, 9 * dp,
                    on[i] ? 0xFF101722 : 0x66FFFFFF, tfNum, Paint.Align.CENTER);
        }
    }

    void drawCountdown(Canvas c) {
        float t = g.countdown;
        int n = (int) Math.ceil(t - 0.6f);
        String s = n > 3 ? "" : (n <= 0 ? "انطلق!" : "" + n);
        if (s.isEmpty()) return;
        float a = t - (float) Math.floor(t);
        text(c, s, W / 2, H * 0.42f, Math.min(W * 0.16f, 130 * dp), 0xFFF2B33D, tfBlack, Paint.Align.CENTER);
    }

    void drawPause(Canvas c) {
        ps.setColor(0xCC080C12); c.drawRect(0, 0, W, H, ps);
        text(c, "توقف مؤقت", W / 2, H * 0.40f, 34 * dp, 0xFFF2B33D, tfBlack, Paint.Align.CENTER);
        roundRect(c, btnResume, 12 * dp, 0xFFF2B33D, 0, 0);
        text(c, "متابعة", btnResume.centerX(), btnResume.centerY() + 8 * dp, 20 * dp, 0xFF101722, tfBlack, Paint.Align.CENTER);
        roundRect(c, btnRestart, 12 * dp, 0x33FFFFFF, 0x55FFFFFF, 1.5f * dp);
        text(c, "إعادة السباق", btnRestart.centerX(), btnRestart.centerY() + 8 * dp, 18 * dp, 0xFFE8EDF5, tfMed, Paint.Align.CENTER);
        roundRect(c, btnMenu, 12 * dp, 0x33FFFFFF, 0x55FFFFFF, 1.5f * dp);
        text(c, "القائمة الرئيسية", btnMenu.centerX(), btnMenu.centerY() + 8 * dp, 18 * dp, 0xFFE8EDF5, tfMed, Paint.Align.CENTER);
    }

    void drawResults(Canvas c) {
        ps.setColor(0xCC080C12); c.drawRect(0, 0, W, H, ps);
        int pos = 1;
        for (Core.Car cc : g.standings()) if (cc == g.player) break; else pos++;
        String head = pos == 1 ? "فوز!" : ("المركز " + pos);
        text(c, head, W / 2, H * 0.18f, 42 * dp, pos == 1 ? 0xFFF2B33D : 0xFFFFFFFF, tfBlack, Paint.Align.CENTER);
        text(c, "الزمن الكلي " + fmt(g.player.finishTime > 0 ? g.player.finishTime : g.raceTime)
                        + "   ·   أفضل لفة " + (g.bestLap > 0 ? fmt(g.bestLap) : "--"),
                W / 2, H * 0.18f + 30 * dp, 14 * dp, 0xFFB9C4D4, tfMed, Paint.Align.CENTER);

        java.util.List<Core.Car> st = g.standings();
        float y0 = H * 0.30f, rh = 26 * dp;
        for (int i = 0; i < Math.min(st.size(), 8); i++) {
            Core.Car cc = st.get(i);
            boolean me = cc.isPlayer;
            if (me) {
                ps.setColor(0x33F2B33D);
                c.drawRoundRect(W / 2 - 190 * dp, y0 + i * rh - 18 * dp, W / 2 + 190 * dp, y0 + i * rh + 6 * dp, 6 * dp, 6 * dp, ps);
            }
            text(c, "" + (i + 1), W / 2 - 170 * dp, y0 + i * rh, 15 * dp, me ? 0xFFF2B33D : 0xFF9FAEC2, tfNum, Paint.Align.LEFT);
            text(c, cc.name, W / 2 - 140 * dp, y0 + i * rh, 15 * dp, me ? 0xFFFFFFFF : 0xFFD5DEE9, tfMed, Paint.Align.LEFT);
            text(c, cc.spec.name, W / 2 + 10 * dp, y0 + i * rh, 13 * dp, 0xFF9FAEC2, tfMed, Paint.Align.LEFT);
            String tm = cc.finished ? fmt(cc.finishTime) : ("لفة " + (cc.lap + 1));
            text(c, tm, W / 2 + 170 * dp, y0 + i * rh, 14 * dp, me ? 0xFFF2B33D : 0xFFD5DEE9, tfNum, Paint.Align.RIGHT);
        }
        roundRect(c, btnAgain, 12 * dp, 0xFFF2B33D, 0, 0);
        text(c, "سباق جديد", btnAgain.centerX(), btnAgain.centerY() + 8 * dp, 19 * dp, 0xFF101722, tfBlack, Paint.Align.CENTER);
    }

    static String fmt(float t) {
        if (t <= 0) return "--:--.---";
        int m = (int) (t / 60);
        float s = t - m * 60;
        return String.format("%d:%06.3f", m, s);
    }

    /* ================= اللمس ================= */
    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        int id = e.getPointerId(idx);
        float x = e.getX(idx), y = e.getY(idx);

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (g.phase == Game.PH_MENU) { menuTap(x, y); return true; }
                if (g.phase == Game.PH_PAUSE) { pauseTap(x, y); return true; }
                if (g.phase == Game.PH_FINISH) {
                    if (btnAgain.contains(x, y)) { g.requestStart(); invalidate(); }
                    return true;
                }
                // أزرار
                if (btnPause.contains(x, y)) { g.phase = Game.PH_PAUSE; return true; }
                if (btnCam.contains(x, y)) { g.camMode = (g.camMode + 1) % 3; return true; }
                if (btnSound.contains(x, y)) { g.muted = !g.muted; return true; }
                // تحكم
                float dpad = (float) Math.hypot(x - padX, y - padY);
                float dgas = (float) Math.hypot(x - gasX, y - gasY);
                float dbrk = (float) Math.hypot(x - brkX, y - brkY);
                float dhb = (float) Math.hypot(x - hbX, y - hbY);
                if (dhb < hbR * 1.5f) { pidHand = id; g.ctl.hand = 1; }
                else if (dbrk < brkR * 1.5f) { pidBrk = id; g.ctl.brake = 1; }
                else if (dgas < gasR * 1.5f) { pidGas = id; g.ctl.throttle = 1; }
                else if (dpad < padR * 1.7f || x < W * 0.42f) {
                    pidSteer = id; steerDownX = x; steerDown = g.ctl.steer;
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int pid = e.getPointerId(i);
                    float px = e.getX(i), py = e.getY(i);
                    if (pid == pidSteer) {
                        float st = Core.clamp(steerDown + (px - steerDownX) / (padR * 0.85f), -1f, 1f);
                        g.ctl.steer = st; steerVis = st;
                    }
                    if (pid == pidGas) {
                        float d2 = (float) Math.hypot(px - gasX, py - gasY);
                        g.ctl.throttle = d2 < gasR * 2.4f ? 1f : 0f;
                    }
                    if (pid == pidBrk) {
                        float d2 = (float) Math.hypot(px - brkX, py - brkY);
                        g.ctl.brake = d2 < brkR * 2.2f ? 1f : 0f;
                    }
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL:
                if (id == pidSteer) { pidSteer = -1; g.ctl.steer = 0; steerVis = 0; }
                if (id == pidGas) { pidGas = -1; g.ctl.throttle = 0; }
                if (id == pidBrk) { pidBrk = -1; g.ctl.brake = 0; }
                if (id == pidHand) { pidHand = -1; g.ctl.hand = 0; }
                if (action == MotionEvent.ACTION_CANCEL) {
                    pidSteer = pidGas = pidBrk = pidHand = -1;
                    g.ctl.steer = g.ctl.throttle = g.ctl.brake = g.ctl.hand = 0; steerVis = 0;
                }
                return true;
        }
        return super.onTouchEvent(e);
    }

    void menuTap(float x, float y) {
        for (int i = 0; i < 3; i++) {
            if (btnMode[i].contains(x, y)) { g.mode = i; break; }
            if (btnCar[i].contains(x, y)) { g.carIdx = i; break; }
            if (btnLaps[i].contains(x, y)) { g.laps = i + 1; break; }
        }
        if (btnAssist[0].contains(x, y)) g.assists.abs = !g.assists.abs;
        if (btnAssist[1].contains(x, y)) g.assists.tcs = !g.assists.tcs;
        if (btnAssist[2].contains(x, y)) g.assists.esp = !g.assists.esp;
        if (btnStart.contains(x, y)) { g.requestStart(); }
        if (g.mode == Game.MODE_TT) g.laps = Math.max(g.laps, 3);
        invalidate();
    }

    void pauseTap(float x, float y) {
        if (btnResume.contains(x, y)) { g.requestResume(); }
        if (btnRestart.contains(x, y)) { g.requestStart(); }
        if (btnMenu.contains(x, y)) { g.requestMenu(); }
        invalidate();
    }
}
