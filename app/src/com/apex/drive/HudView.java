package com.apex.drive;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * واجهة اللاعب (Canvas) + أدوات تحكم لمس مصمّمة لهاتف حقيقي في الوضع الأفقي.
 *
 * المبادئ:
 *  • كل العناصر محسوبة من الهوامش والأبعاد الحقيقية (dp) — لا تراكب ولا قصّ خارج الشاشة.
 *  • أهداف لمس كبيرة (≥ 46dp) في متناول الإبهامين.
 *  • عجلة قيادة حقيقية تدور في الاتجاه الصحيح: سحب لليسار ⇒ لفّ لليسار.
 *  • سحب في وسط الشاشة = نظر حرّ (كابينة أو خارجي).
 */
public class HudView extends View {

    final Game g;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint ps = new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF r = new RectF();
    final Path path = new Path();
    float W, H, dp;
    Typeface tfBlack, tfMed, tfNum;
    Path mapPath;
    float mapMinX, mapMinZ, mapScale;

    /* ألوان */
    static final int C_BG = 0xF20A0E15, C_PANEL = 0xCC121A26, C_LINE = 0x33FFFFFF;
    static final int C_GOLD = 0xFFF5B942, C_TXT = 0xFFEAF0F8, C_MUT = 0xFF93A3B8;
    static final int C_GREEN = 0xFF3ED08A, C_RED = 0xFFE8503A, C_DARK = 0xFF0B1017;

    /* أزرار القائمة */
    final RectF btnStart = new RectF(), btnResume = new RectF(), btnMenu = new RectF(),
            btnAgain = new RectF(), btnRestart = new RectF();
    final RectF[] btnMode = {new RectF(), new RectF(), new RectF()};
    final RectF[] btnCar = {new RectF(), new RectF(), new RectF()};
    final RectF[] btnLaps = {new RectF(), new RectF(), new RectF()};
    final RectF[] btnAssist = {new RectF(), new RectF(), new RectF()};
    final RectF btnPause = new RectF(), btnCam = new RectF(), btnSound = new RectF();
    float lblModeY, lblCarY, lblLapsY, lblAssistY, infoY, leftX, leftW, rightX, rightW;
    float titleSize, titleY, subY;

    /* تحكم */
    float padX, padY, padR;                     // عجلة القيادة
    final RectF rGas = new RectF(), rBrk = new RectF(), rHand = new RectF();
    final RectF rLook = new RectF();            // منطقة النظر الحرّ
    float speedX, speedY, speedW, speedH;

    static final int NONE = 0, STEER = 1, GAS = 2, BRK = 3, HAND = 4, LOOK = 5;
    final int[] pointerRole = new int[12];
    float steerDownX = 0, steerDown = 0, steerVis = 0;
    float lookDownX = 0, lookDownY = 0, lookBaseYaw = 0, lookBasePitch = 0;
    float gasPress = 0, brkPress = 0, handPress = 0;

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

    /* ================= التخطيط ================= */
    void layout() {
        float pad = 20 * dp;
        boolean land = W > H;

        /* ---- أدوات التحكم داخل السباق ---- */
        padR = Math.min(H * 0.195f, 138 * dp);
        padX = pad + padR * 1.02f;
        padY = H - pad - padR * 1.02f;

        float pedH = Math.min(H * 0.32f, 150 * dp), pedW = Math.min(W * 0.115f, 104 * dp);
        rGas.set(W - pad - pedW, H - pad - pedH, W - pad, H - pad);
        rBrk.set(rGas.left - 14 * dp - pedW, H - pad - pedH * 0.94f, rGas.left - 14 * dp, H - pad);
        float hbR = Math.min(pedW * 0.42f, 42 * dp);
        rHand.set(rBrk.left - 18 * dp - hbR * 2, H - pad - pedH * 0.5f - hbR, rBrk.left - 18 * dp, H - pad - pedH * 0.5f + hbR);

        // منطقة عدّاد السرعة: فوق الدواسات مباشرة (لا تراكب)
        speedW = Math.min(W * 0.30f, 250 * dp);
        speedH = Math.min(H * 0.21f, 104 * dp);
        speedX = rGas.right - speedW;
        speedY = rGas.top - 10 * dp - speedH;

        // منطقة النظر الحرّ: وسط الشاشة بين العجلة والدواسات
        rLook.set(padX + padR * 1.15f, H * 0.16f, rHand.left - 12 * dp, H - pad);

        /* ---- القائمة الرئيسية: تخطيط عمودي محسوب بدقة، بلا تراكب ---- */
        titleSize = Math.min(H * 0.072f, 38 * dp);
        titleY = 12 * dp + titleSize;
        float subSize = Math.min(H * 0.028f, 13 * dp);
        subY = titleY + subSize * 1.75f;
        float top = subY + 14 * dp;

        if (land) {
            leftX = pad + 6 * dp;
            leftW = Math.min(W * 0.42f, 440 * dp);
            float rx = leftX + leftW + 22 * dp;
            float rw = W - pad - rx;
            rightX = rx; rightW = rw;

            // عمود السيارات
            btnStart.set(leftX, H - pad - 10 * dp - 56 * dp, leftX + leftW, H - pad - 10 * dp);
            lblCarY = top;
            float cardsTop = top + 15 * dp;
            float avail = btnStart.top - 12 * dp - cardsTop;
            float cardH = Math.min(78 * dp, (avail - 2 * 8 * dp) / 3f);
            cardH = Math.max(cardH, 44 * dp);
            for (int i = 0; i < 3; i++)
                btnCar[i].set(leftX, cardsTop + i * (cardH + 8 * dp), leftX + leftW,
                        cardsTop + i * (cardH + 8 * dp) + cardH);

            // عمود الإعدادات
            float mh = Math.min(H * 0.115f, 50 * dp), lh = mh * 0.88f;
            float mw = (rw - 2 * 10 * dp) / 3f;
            float y = top;
            lblModeY = y; y += 15 * dp;
            for (int i = 0; i < 3; i++)
                btnMode[i].set(rx + i * (mw + 10 * dp), y, rx + i * (mw + 10 * dp) + mw, y + mh);
            y += mh + 14 * dp;
            lblLapsY = y; y += 15 * dp;
            for (int i = 0; i < 3; i++)
                btnLaps[i].set(rx + i * (mw + 10 * dp), y, rx + i * (mw + 10 * dp) + mw, y + lh);
            y += lh + 14 * dp;
            lblAssistY = y; y += 15 * dp;
            for (int i = 0; i < 3; i++)
                btnAssist[i].set(rx + i * (mw + 10 * dp), y, rx + i * (mw + 10 * dp) + mw, y + lh);
            y += lh + 12 * dp;
            infoY = y;
        } else {
            leftX = pad; leftW = W - 2 * pad;
            rightX = leftX; rightW = leftW;
            float mh = Math.min(H * 0.075f, 44 * dp), lh = mh * 0.88f;
            float mw = (leftW - 2 * 10 * dp) / 3f;
            float y = top;
            lblCarY = y; y += 15 * dp;
            float cardH = Math.min(H * 0.085f, 64 * dp);
            for (int i = 0; i < 3; i++)
                btnCar[i].set(leftX, y + i * (cardH + 8 * dp), leftX + leftW, y + i * (cardH + 8 * dp) + cardH);
            y += 3 * (cardH + 8 * dp) + 8 * dp;
            lblModeY = y; y += 15 * dp;
            for (int i = 0; i < 3; i++)
                btnMode[i].set(leftX + i * (mw + 10 * dp), y, leftX + i * (mw + 10 * dp) + mw, y + mh);
            y += mh + 12 * dp;
            lblLapsY = y; y += 15 * dp;
            for (int i = 0; i < 3; i++)
                btnLaps[i].set(leftX + i * (mw + 10 * dp), y, leftX + i * (mw + 10 * dp) + mw, y + lh);
            y += lh + 12 * dp;
            lblAssistY = y; y += 15 * dp;
            for (int i = 0; i < 3; i++)
                btnAssist[i].set(leftX + i * (mw + 10 * dp), y, leftX + i * (mw + 10 * dp) + mw, y + lh);
            y += lh + 10 * dp;
            infoY = y;
            btnStart.set(leftX, H - pad - 52 * dp, leftX + leftW, H - pad);
        }

        /* أزرار أعلى الشاشة — صف أفقي في الزاوية اليسرى (اليمين محجوز للموضع/اللفة) */
        float b = Math.min(H * 0.082f, 44 * dp);
        btnPause.set(pad + 2 * dp, pad * 0.7f, pad + 2 * dp + b, pad * 0.7f + b);
        btnCam.set(btnPause.right + 10 * dp, pad * 0.7f, btnPause.right + 10 * dp + b, pad * 0.7f + b);
        btnSound.set(btnCam.right + 10 * dp, pad * 0.7f, btnCam.right + 10 * dp + b, pad * 0.7f + b);

        float cw = Math.min(W * 0.34f, 300 * dp);
        btnResume.set(W / 2 - cw / 2, H * 0.44f, W / 2 + cw / 2, H * 0.44f + 56 * dp);
        btnRestart.set(W / 2 - cw / 2, H * 0.44f + 68 * dp, W / 2 + cw / 2, H * 0.44f + 124 * dp);
        btnMenu.set(W / 2 - cw / 2, H * 0.44f + 136 * dp, W / 2 + cw / 2, H * 0.44f + 192 * dp);
        btnAgain.set(W / 2 - cw / 2, H - 24 * dp - 56 * dp, W / 2 + cw / 2, H - 24 * dp);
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

    /** لوح زجاجي (تدرّج + حدّ + ظل داخلي) */
    void glass(Canvas c, RectF rr, float rad, int tint) {
        p.setShader(new LinearGradient(rr.left, rr.top, rr.left, rr.bottom,
                tint, 0xB3080C12, Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(rr, rad, rad, p);
        p.setShader(null);
        ps.setStyle(Paint.Style.STROKE); ps.setColor(0x22FFFFFF); ps.setStrokeWidth(1.1f * dp);
        c.drawRoundRect(rr, rad, rad, ps);
        ps.setStyle(Paint.Style.FILL);
    }

    /* --------- القائمة --------- */
    void drawMenu(Canvas c) {
        // طبقة تعتيم علوية + سفلية فوق مشهد اللعبة الحقيقي
        p.setShader(new LinearGradient(0, 0, 0, H, new int[]{0xB0060A10, 0x04000A10, 0xE00A0E15},
                new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);

        // شريط عنوان
        text(c, "APEX DRIVE", leftX, titleY, titleSize, C_GOLD, tfBlack, Paint.Align.LEFT);
        text(c, "جبال الدولوميت · فيزياء رباعية العجلات · محرك وأصوات حقيقية",
                leftX, subY, Math.min(H * 0.028f, 13 * dp), C_MUT, tfMed, Paint.Align.LEFT);

        // ===== العمود الأيسر: السيارات + زر البدء
        sectionLabel(c, "السيارة", leftX, lblCarY);
        for (int i = 0; i < 3; i++) {
            Core.Spec sp = Core.Spec.CARS[i];
            boolean sel = g.carIdx == i;
            glass(c, btnCar[i], 14 * dp, sel ? 0x66F5B942 : 0xCC121A26);
            if (sel) {
                ps.setStyle(Paint.Style.STROKE); ps.setColor(C_GOLD); ps.setStrokeWidth(2.2f * dp);
                c.drawRoundRect(btnCar[i], 14 * dp, 14 * dp, ps); ps.setStyle(Paint.Style.FILL);
            }
            float sw = btnCar[i].height() * 0.44f;
            float sx = btnCar[i].left + 12 * dp, sy = btnCar[i].top + 11 * dp;
            // لون السيارة الحقيقي (كمستطيل طلاء لامع)
            ps.setColor(0xFF000000 | ((int) (sp.color[0] * 255) << 16) | ((int) (sp.color[1] * 255) << 8) | (int) (sp.color[2] * 255));
            c.drawRoundRect(sx, sy, sx + sw * 1.55f, sy + sw * 0.62f, 4 * dp, 4 * dp, ps);
            ps.setColor(0x33FFFFFF);
            c.drawRoundRect(sx, sy, sx + sw * 1.55f, sy + sw * 0.24f, 4 * dp, 4 * dp, ps);
            float tx = sx + sw * 1.55f + 12 * dp;
            text(c, sp.name, tx, btnCar[i].top + btnCar[i].height() * 0.40f, btnCar[i].height() * 0.26f,
                    sel ? C_GOLD : C_TXT, tfBlack, Paint.Align.LEFT);
            text(c, sp.desc, tx, btnCar[i].top + btnCar[i].height() * 0.72f, btnCar[i].height() * 0.19f,
                    C_MUT, tfMed, Paint.Align.LEFT);
            if (sel) {
                text(c, "✓", btnCar[i].right - 16 * dp, btnCar[i].centerY() + btnCar[i].height() * 0.13f,
                        btnCar[i].height() * 0.34f, C_GOLD, tfBlack, Paint.Align.RIGHT);
            }
        }
        float bh = btnStart.height();
        p.setShader(new LinearGradient(btnStart.left, btnStart.top, btnStart.left, btnStart.bottom,
                0xFFFFD166, 0xFFE89C1C, Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(btnStart, bh * 0.42f, bh * 0.42f, p);
        p.setShader(null);
        text(c, "ابدأ السباق", btnStart.centerX(), btnStart.centerY() + bh * 0.18f, bh * 0.40f, C_DARK, tfBlack, Paint.Align.CENTER);

        // ===== العمود الأيمن: الوضع، اللفات، المساعدات
        sectionLabel(c, "الوضع", btnMode[0].left, lblModeY);
        String[] modes = {"سباق", "ضد الساعة", "درِفت"};
        for (int i = 0; i < 3; i++) {
            boolean sel = g.mode == i;
            glass(c, btnMode[i], 12 * dp, sel ? 0xFFF5B942 : 0xCC121A26);
            text(c, modes[i], btnMode[i].centerX(), btnMode[i].centerY() + btnMode[i].height() * 0.16f,
                    btnMode[i].height() * 0.38f, sel ? C_DARK : C_TXT, sel ? tfBlack : tfMed, Paint.Align.CENTER);
        }
        sectionLabel(c, "اللفات", btnLaps[0].left, lblLapsY);
        for (int i = 0; i < 3; i++) {
            boolean sel = g.laps == i + 1;
            glass(c, btnLaps[i], 11 * dp, sel ? 0xFFF5B942 : 0xCC121A26);
            text(c, "" + (i + 1), btnLaps[i].centerX(), btnLaps[i].centerY() + btnLaps[i].height() * 0.18f,
                    btnLaps[i].height() * 0.42f, sel ? C_DARK : C_TXT, sel ? tfBlack : tfNum, Paint.Align.CENTER);
        }
        sectionLabel(c, "المساعدات", btnAssist[0].left, lblAssistY);
        String[] an = {"ABS", "TCS", "ESP"};
        boolean[] av = {g.assists.abs, g.assists.tcs, g.assists.esp};
        for (int i = 0; i < 3; i++) {
            glass(c, btnAssist[i], 11 * dp, av[i] ? 0xFF2FA36B : 0xCC121A26);
            text(c, an[i], btnAssist[i].centerX(), btnAssist[i].centerY() + btnAssist[i].height() * 0.17f,
                    btnAssist[i].height() * 0.34f, av[i] ? 0xFF08120C : C_MUT, tfNum, Paint.Align.CENTER);
        }
        Core.Spec cs = Core.Spec.CARS[g.carIdx];
        int hp = (int) (cs.torqueMax * 1.3558f * 1.02f);
        float l1 = Math.min(H * 0.028f, 13 * dp), l2 = Math.min(H * 0.026f, 12 * dp);
        float limit = H - 30 * dp;
        if (infoY < limit) {
            text(c, cs.name + "  ·  " + hp + " حصان  ·  " + (int) cs.mass + " كغ  ·  "
                            + (cs.awd ? "دفع رباعي" : "دفع خلفي") + "  ·  μ " + String.format("%.2f", cs.muF),
                    btnAssist[0].left, infoY, l1, C_MUT, tfMed, Paint.Align.LEFT);
        }
        if (infoY + l2 * 1.7f < limit) {
            text(c, "اسحب وسط الشاشة للنظر حولك · عجلة القيادة يساراً · الدواسات يميناً",
                    btnAssist[0].left, infoY + l2 * 1.7f, l2, 0xFF7FD1A8, tfMed, Paint.Align.LEFT);
        }

        credits(c);
    }

    void sectionLabel(Canvas c, String s, float x, float y) {
        text(c, s, x, y, Math.min(H * 0.032f, 15 * dp), C_MUT, tfMed, Paint.Align.LEFT);
    }

    void credits(Canvas c) {
        float fs = Math.min(H * 0.023f, 10 * dp);
        text(c, "سيارات: vinish.dev (CC BY 4.0) · محركات وأصوات: Wikimedia Commons (CC BY 3.0) · إطارات: audible-edge · اصطدام: qubodup (CC0)",
                W / 2, H - 15 * dp, fs, 0x66FFFFFF, tfNum, Paint.Align.CENTER);
        text(c, "تضاريس: DEM حقيقي (AWS/Mapzen) · أسفلت وعشب وصخر وسماء وأشجار: Poly Haven (CC0)",
                W / 2, H - 5 * dp, fs, 0x55FFFFFF, tfNum, Paint.Align.CENTER);
    }

    /* --------- HUD --------- */
    void drawHud(Canvas c) {
        Core.Car pl = g.player;
        if (pl == null) return;
        long nowMs = System.currentTimeMillis();

        // ================= أسفل اليمين: عدّاد سرعة بسيط وأنيق =================
        float baseY = rGas.top - 14 * dp;                   // فوق الدواسة تماماً
        float numSize = Math.min(H * 0.115f, 88 * dp);
        float R0 = Math.min(H * 0.105f, 84 * dp);           // نصف قطر قوس الدورات
        float cx = W - Math.min(W * 0.20f, 92 * dp);
        // خلفية دائرية داكنة خفيفة تحت مجموعة السرعة/الترس/الدورات
        float speedPanelL = cx - R0 - 10 * dp;
        // (8) 0xA8 = 66% عتامة: التباين مع نص أبيض يبقى ≥ 6.8:1 حتى لو كان خلفها سماء بيضاء
        pill(c, speedPanelL, baseY - numSize * 1.02f - 26 * dp, W - 4 * dp, rGas.top - 3 * dp,
                0xA8060A10, 10 * dp);
        pt.setTextSize(numSize); pt.setTypeface(tfBlack); pt.setTextAlign(Paint.Align.RIGHT);
        pt.setColor(0xFFFFFFFF);
        pt.setShadowLayer(8 * dp, 0, 2 * dp, 0xE6000000);
        c.drawText("" + (int) pl.kmh(), W - Math.min(W * 0.055f, 26 * dp), baseY, pt);
        pt.clearShadowLayer();
        float numTop = baseY - numSize * 0.74f;
        text(c, "KM/H", W - Math.min(W * 0.055f, 26 * dp), baseY + 13 * dp, 11 * dp, 0xCCFFFFFF, tfMed, Paint.Align.RIGHT);

        // قوس الدورات: يتدرّج أبيض → ذهبي → أحمر عند الخط الأحمر
        float frac = Core.clamp(pl.rpm / Math.max(1f, pl.spec.redline), 0f, 1f);
        float redFrom = 0.86f;
        RectF arc = new RectF(cx - R0, baseY - R0 * 1.30f - numSize * 0.30f,
                cx + R0, baseY + R0 * 0.10f - numSize * 0.10f);
        float a0 = 148f, sweep = 244f;
        ps.setStyle(Paint.Style.STROKE);
        ps.setStrokeCap(Paint.Cap.ROUND);
        ps.setStrokeWidth(3.2f * dp);
        ps.setColor(0x33FFFFFF);
        c.drawArc(arc, a0, sweep, false, ps);
        ps.setStrokeWidth(3.6f * dp);
        // مقطع أبيض/ذهبي
        float sweepMain = sweep * Math.min(frac, redFrom);
        ps.setColor(0xFFF2F5FA);
        if (sweepMain > 0.5f) c.drawArc(arc, a0, sweepMain, false, ps);
        if (frac > redFrom) {
            ps.setColor(0xFFFF3B2F);
            ps.setShadowLayer(8 * dp, 0, 0, 0xCCFF2A1A);
            c.drawArc(arc, a0 + sweep * redFrom, sweep * (Math.min(frac, 1f) - redFrom), false, ps);
            ps.clearShadowLayer();
        }
        ps.setStrokeCap(Paint.Cap.BUTT);
        ps.setStyle(Paint.Style.FILL);

        // الترس: مربع صغير أنيق
        float gbW = 26 * dp, gbH = 26 * dp;
        float gbx = arc.left + R0 * 0.10f, gby = baseY - gbH;
        boolean rev = pl.inReverse;
        int gcol = rev ? 0xFFF5B942 : (frac > redFrom ? 0xFFFF3B2F : 0xFFFFFFFF);
        r.set(gbx, gby, gbx + gbW, gby + gbH);
        ps.setColor(0x22FFFFFF); c.drawRoundRect(r, 6 * dp, 6 * dp, ps);
        text(c, rev ? "R" : ("" + pl.gear), gbx + gbW / 2,
                gby + gbH * 0.72f, 17 * dp, gcol, tfBlack, Paint.Align.CENTER);
        text(c, "GEAR", gbx + gbW / 2, gby - 5 * dp, 8.5f * dp, 0x99FFFFFF, tfMed, Paint.Align.CENTER);

        // ================= أعلى اليمين: الموضع واللفة (بخلفية داكنة للتباين) =================
        float rx = W - Math.min(W * 0.045f, 22 * dp);
        float ry = Math.max(18 * dp, H * 0.028f) + 14 * dp;
        // لوحة داكنة واحدة خلف كتلة الموضع/اللفة: النص الأبيض كان يذوب في السماء الفاتحة
        pill(c, rx - 96 * dp, ry - 15 * dp, rx + 2 * dp, ry + 86 * dp, 0xB3060A10, 7 * dp);
        text(c, "الموضع", rx, ry, 10 * dp, 0xE6FFFFFF, tfBlack, Paint.Align.RIGHT);
        text(c, g.position() + " / " + g.cars.size(), rx, ry + 24 * dp, 22 * dp, 0xFFFFFFFF, tfBlack, Paint.Align.RIGHT);
        text(c, "اللفة", rx, ry + 54 * dp, 10 * dp, 0xE6FFFFFF, tfBlack, Paint.Align.RIGHT);
        text(c, Math.min(g.laps, Math.max(1, pl.lap + 1)) + " / " + g.laps, rx, ry + 78 * dp,
                22 * dp, 0xFFFFFFFF, tfBlack, Paint.Align.RIGHT);

        // أزرار صغيرة شفافة أعلى اليسار (إيقاف/كاميرا/صوت)
        roundBtn(c, btnPause, "❚❚");
        roundBtn(c, btnCam, camName());
        roundBtn(c, btnSound, g.muted ? "🔇" : "🔊");

        // ================= أعلى اليسار: الزمن (شريط رقيق فقط) =================
        float tX = Math.min(W * 0.045f, 22 * dp) + 2 * dp;
        float tY = btnSound.bottom + 18 * dp;
        pill(c, tX - 6 * dp, tY - 15 * dp, tX + 118 * dp, tY + 36 * dp, 0xA8060A10, 6 * dp);
        text(c, fmt(g.raceTime - g.lapStart), tX, tY + 14 * dp, 17 * dp, 0xFFFFFFFF, tfNum, Paint.Align.LEFT);
        float d = g.delta();
        String sub = (g.bestLap > 0 ? fmt(g.bestLap) : "--:--.---");
        int subCol = 0x99FFFFFF;
        if (!Float.isNaN(d)) { sub = (d < 0 ? "−" : "+") + String.format("%.2f", Math.abs(d)); subCol = d < 0 ? 0xFF6BE8A5 : 0xFFFF6A5A; }
        text(c, sub, tX, tY + 30 * dp, 11 * dp, subCol, tfNum, Paint.Align.LEFT);

        // ================= أسفل اليسار: خريطة دائرية شفافة (فوق عجلة القيادة) =================
        float mmS = Math.min(W * 0.26f, H * 0.165f);
        float mmX = Math.min(W * 0.045f, 20 * dp);
        float mmY = padY - padR - 8 * dp - mmS;
        drawMinimap(c, mmX, Math.max(H * 0.20f, mmY), mmS);

        // ================= أعلى الوسط: نقاط الانزلاق (منبثقة) =================
        float popA = g.driftShown * (g.driftScore > 1f ? 1f : Math.max(0f, g.driftShown));
        if (popA > 0.02f) {
            int alpha = (int) (Math.min(1f, popA) * 255);
            String big = "" + (int) g.driftScore;
            String mul = "×" + String.format("%.1f", g.driftMult);
            float py = H * 0.155f - (1f - Math.min(1f, popA)) * 10 * dp;
            pt.setTextAlign(Paint.Align.CENTER);
            pt.setTypeface(tfBlack); pt.setTextSize(34 * dp); pt.setColor(0xFFFFFFFF);
            pt.setAlpha(alpha);
            pt.setShadowLayer(10 * dp, 0, 3 * dp, 0x99000000);
            c.drawText(big, W / 2 - 18 * dp, py, pt);
            pt.setTypeface(tfBlack); pt.setTextSize(19 * dp);
            pt.setColor(0xFFFFB238); pt.setAlpha(alpha);
            c.drawText(mul, W / 2 + 46 * dp, py - 2 * dp, pt);
            pt.clearShadowLayer(); pt.setAlpha(255); pt.setTextAlign(Paint.Align.LEFT);
            text(c, "DRIFT", W / 2 - 18 * dp, py + 14 * dp, 9.5f * dp,
                    (0x99FFFFFF & 0x00FFFFFF) | (alpha << 24), tfMed, Paint.Align.CENTER);
        }

        // شريط المهام الجانبي في وضع الانزلاق
        if (g.mode == Game.MODE_DRIFT && g.scoreTotal > 1f) {
            text(c, "" + (int) g.scoreTotal, W / 2, H * 0.075f, 15 * dp,
                    0xFFFFFFFF, tfBlack, Paint.Align.CENTER);
            text(c, "SCORE", W / 2, H * 0.075f + 13 * dp, 9 * dp, 0x99FFFFFF, tfMed, Paint.Align.CENTER);
        }

        drawControls(c, pl);
    }

    String camName() {
        switch (g.camMode) {
            case 1: return "كابينة";
            case 2: return "غطاء";
            case 3: return "سينما";
            default: return "خارجي";
        }
    }

    void roundBtn(Canvas c, RectF b, String label) {
        ps.setColor(0x99101A24); c.drawCircle(b.centerX(), b.centerY(), b.width() * 0.5f, ps);
        ps.setStyle(Paint.Style.STROKE); ps.setColor(0x33FFFFFF); ps.setStrokeWidth(1.2f * dp);
        c.drawCircle(b.centerX(), b.centerY(), b.width() * 0.5f, ps);
        ps.setStyle(Paint.Style.FILL);
        text(c, label, b.centerX(), b.centerY() + b.height() * 0.16f, b.height() * (label.length() > 3 ? 0.26f : 0.34f),
                C_TXT, tfNum, Paint.Align.CENTER);
    }

    void drawMinimap(Canvas c, float x, float y, float size) {
        if (mapPath == null) return;
        float cxm = x + size / 2, cym = y + size / 2, rad = size / 2;
        // طبق زجاجي شفاف
        ps.setColor(0x66101824);
        c.drawCircle(cxm, cym, rad, ps);
        ps.setStyle(Paint.Style.STROKE);
        ps.setStrokeWidth(1.1f * dp);
        ps.setColor(0x55FFFFFF);
        c.drawCircle(cxm, cym, rad - 0.6f * dp, ps);
        ps.setStyle(Paint.Style.FILL);

        c.save();
        // قصّ دائري
        Path circle = new Path();
        circle.addCircle(cxm, cym, rad - 1.5f * dp, Path.Direction.CW);
        c.clipPath(circle);
        c.translate(x + size * 0.08f, y + size * 0.08f);
        c.scale(size * 0.84f, size * 0.84f);
        // المسار: خط رمادي فاتح + خط أبيض داخلي رفيع
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0x66FFFFFF); p.setStrokeWidth(3.0f * dp / size);
        c.drawPath(mapPath, p);
        p.setColor(0xEEFFFFFF); p.setStrokeWidth(1.25f * dp / size);
        c.drawPath(mapPath, p);
        p.setStyle(Paint.Style.FILL);
        // أيقونات السيارات: اللاعب برتقالي والأعداء بألوان فرقهم + حدّ أسود يبرزها
        for (Core.Car cc : g.cars) {
            float mx = (cc.x - mapMinX) * mapScale, mz = (cc.z - mapMinZ) * mapScale;
            float dxm = mx - 0.5f, dzm = mz - 0.5f;
            float dist = (float) Math.hypot(dxm, dzm);
            float lim = 0.42f;                       // نصف قطر الخريطة النسبي
            boolean outside = dist > lim;
            if (outside && !cc.isPlayer) {           // البعيد: مؤشر على الحافة باتجاهه
                float k = lim / Math.max(dist, 0.0001f);
                mx = 0.5f + dxm * k;
                mz = 0.5f + dzm * k;
            }
            int col;
            if (cc.isPlayer) col = 0xFFFFB238;
            else {
                float[] a = cc.spec.accent;
                col = 0xFF000000 | ((int) (a[0] * 255) << 16) | ((int) (a[1] * 255) << 8) | (int) (a[2] * 255);
                if ((col & 0x00FFFFFF) == 0) col = 0xFF6BE8A5;    // احتياط إذا كان اللون داكناً
            }
            float rr = (cc.isPlayer ? 4.2f : 3.0f) * dp / size;
            ps.setStyle(Paint.Style.FILL);
            if (outside && !cc.isPlayer) {           // مثلث صغير على الحافة
                Path tri = new Path();
                double ang = Math.atan2(dzm, dxm);
                float tx = 0.5f + (float) Math.cos(ang) * lim, tz = 0.5f + (float) Math.sin(ang) * lim;
                tri.moveTo(tx + (float) Math.cos(ang) * rr * 2.4f, tz + (float) Math.sin(ang) * rr * 2.4f);
                tri.lineTo(tx + (float) Math.cos(ang + 2.4) * rr * 1.6f, tz + (float) Math.sin(ang + 2.4) * rr * 1.6f);
                tri.lineTo(tx + (float) Math.cos(ang - 2.4) * rr * 1.6f, tz + (float) Math.sin(ang - 2.4) * rr * 1.6f);
                tri.close();
                ps.setColor(col);
                c.drawPath(tri, ps);
                continue;
            }
            if (cc.isPlayer) {
                ps.setColor(0x55FFB238);
                c.drawCircle(mx, mz, rr * 2.6f, ps);
            }
            ps.setColor(0xCC000000);                 // حدّ داكن
            c.drawCircle(mx, mz, rr * 1.55f, ps);
            ps.setColor(col);
            c.drawCircle(mx, mz, rr, ps);
        }
        c.restore();
    }

    /* --------- أدوات التحكم --------- */
    void drawControls(Canvas c, Core.Car pl) {
        /* ===== عجلة قيادة حقيقية (3 أذرع) — تدور مع الإدخال */
        float gr = padR;
        ps.setColor(0x66101824); c.drawCircle(padX, padY, gr, ps);
        // إطار خارجي
        ps.setStyle(Paint.Style.STROKE); ps.setColor(0x88FFFFFF); ps.setStrokeWidth(gr * 0.10f);
        c.drawCircle(padX, padY, gr * 0.90f, ps);
        ps.setStyle(Paint.Style.FILL);
        // جسم العجلة الدوّار
        c.save();
        c.rotate(-steerVis * 140f, padX, padY);   // يسار = دوران عكس عقارب الساعة
        ps.setColor(0xDD16202C);
        c.drawCircle(padX, padY, gr * 0.62f, ps);
        ps.setColor(0xCCE8EDF5);
        // ثلاثة أذرع
        for (int i = 0; i < 3; i++) {
            c.save();
            c.rotate(i * 120f + 90f, padX, padY);
            c.drawRoundRect(padX - gr * 0.075f, padY - gr * 0.62f, padX + gr * 0.075f, padY - gr * 0.18f,
                    gr * 0.07f, gr * 0.07f, ps);
            c.restore();
        }
        ps.setColor(C_GOLD);
        c.drawCircle(padX, padY, gr * 0.16f, ps);
        c.restore();
        // مؤشر الموضع الحقيقي (نقطة أعلى العجلة)
        float ang = -(float) Math.toRadians(steerVis * 140f);
        float ix = padX + (float) Math.sin(ang) * gr * 0.80f;
        float iy = padY - (float) Math.cos(ang) * gr * 0.80f;
        ps.setColor(0xFFFFFFFF);
        c.drawCircle(ix, iy, gr * 0.07f, ps);

        /* ===== دواسة الوقود */
        pedal(c, rGas, "وقود", pidRole(GAS) >= 0, C_GREEN, 0.92f);
        /* ===== الفرامل */
        pedal(c, rBrk, "فرامل", pidRole(BRK) >= 0, C_RED, 0.80f);
        /* ===== فرامل اليد */
        boolean hb = pidRole(HAND) >= 0;
        ps.setColor(hb ? 0xFFF2C33D : 0xAA101A24);
        c.drawRoundRect(rHand, rHand.height() * 0.34f, rHand.height() * 0.34f, ps);
        ps.setStyle(Paint.Style.STROKE); ps.setColor(0x44FFFFFF); ps.setStrokeWidth(1.2f * dp);
        c.drawRoundRect(rHand, rHand.height() * 0.34f, rHand.height() * 0.34f, ps);
        ps.setStyle(Paint.Style.FILL);
        text(c, "يد", rHand.centerX(), rHand.centerY() + rHand.height() * 0.18f, rHand.height() * 0.44f,
                hb ? C_DARK : C_TXT, tfBlack, Paint.Align.CENTER);

        /* ===== شارات المساعدات
           كانت في (20, H-36) أي داخل دائرة عجلة القيادة (مركزها padX,padY ونصف قطرها padR)
           وشارة الضرر فوقها مباشرة ⇒ تراكب مؤكَّد مع حدّ المقود. نُقلت أسفل لوحة الزمن. */
        float rx3 = W - Math.min(W * 0.045f, 22 * dp);
        float by = Math.max(18 * dp, H * 0.028f) + 14 * dp + 92 * dp;   // أسفل لوحة الموضع/اللفة
        float bx = rx3 - 334 * dp;                                      // صفّ واحد: مساعدات+ضرر+تحذير
        String[] n = {"ABS", "TCS", "ESP"};
        boolean[] on = {pl.absOn, pl.tcsOn, pl.espOn};
        for (int i = 0; i < 3; i++) {
            RectF rr2 = new RectF(bx + i * 40 * dp, by, bx + i * 40 * dp + 36 * dp, by + 16 * dp);
            roundRect(c, rr2, 4 * dp, on[i] ? 0xCCF2C33D : 0x55101824, 0, 0);
            text(c, n[i], rr2.centerX(), rr2.centerY() + 4 * dp, 9 * dp,
                    on[i] ? C_DARK : 0x88FFFFFF, tfNum, Paint.Align.CENTER);
        }

        /* ===== ضرر المركبة الحقيقي (من التصادم) ===== */
        float dmg = Core.clamp(pl.damageTotal, 0f, 1f);
        RectF rD = new RectF(bx + 126 * dp, by, bx + 242 * dp, by + 16 * dp);
        roundRect(c, rD, 4 * dp, 0x99101824, 0, 0);
        ps.setColor(dmg < 0.33f ? 0xFF4CD07A : (dmg < 0.66f ? 0xFFF2C33D : 0xFFE05A4E));
        c.drawRect(rD.left + 2 * dp, rD.top + 2 * dp, rD.left + 2 * dp + (rD.width() - 4 * dp) * dmg,
                rD.bottom - 2 * dp, ps);
        text(c, dmg < 0.01f ? "سليم" : ("ضرر " + Math.round(dmg * 100) + "%"),
                rD.left + 6 * dp, rD.centerY() + 4 * dp, 9 * dp, 0xEEFFFFFF, tfBlack, Paint.Align.LEFT);
        boolean anyLight = pl.lightBroken[0] || pl.lightBroken[1] || pl.lightBroken[2] || pl.lightBroken[3];
        if (anyLight || pl.engineHealth < 0.95f) {
            RectF rW = new RectF(rD.right + 6 * dp, rD.top, rD.right + 6 * dp + 84 * dp, rD.bottom);
            if (rW.right > W - 2 * dp) rW.offset(W - 2 * dp - rW.right, 0);
            roundRect(c, rW, 4 * dp, 0xAA4A1410, 0, 0);
            String wtxt = anyLight ? "مصباح مكسور" : "محرك متضرر";
            text(c, wtxt, rW.centerX(), rW.centerY() + 4 * dp, 9 * dp, 0xFFFFD7D0, tfBlack, Paint.Align.CENTER);
        }
    }

    /** خلفية داكنة شبه شفافة بحواف مستديرة — تضمن قراءة أي نص فوق أي مشهد. */
    void pill(Canvas c, float l, float t, float rr, float bb, int col, float rad) {
        r.set(l, t, rr, bb);
        ps.setStyle(Paint.Style.FILL);
        ps.setColor(col);
        c.drawRoundRect(r, rad, rad, ps);
    }

    void pedal(Canvas c, RectF b, String label, boolean pressed, int col, float tk) {
        float rad = b.width() * 0.34f;
        p.setShader(new LinearGradient(b.left, b.top, b.left, b.bottom,
                pressed ? col : 0xCC131C27, pressed ? (col & 0x00FFFFFF | 0xD0000000) : 0x99101824,
                Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(b, rad, rad, p);
        p.setShader(null);
        ps.setStyle(Paint.Style.STROKE); ps.setStrokeWidth(1.4f * dp);
        ps.setColor(pressed ? 0xAAFFFFFF : 0x33FFFFFF);
        c.drawRoundRect(b, rad, rad, ps);
        ps.setStyle(Paint.Style.FILL);
        // خطوط احتكاك
        ps.setColor(pressed ? 0x55FFFFFF : 0x22FFFFFF);
        for (int i = 0; i < 4; i++) {
            float yy = b.top + b.height() * (0.24f + i * 0.16f);
            c.drawRoundRect(b.left + b.width() * 0.22f, yy, b.right - b.width() * 0.22f, yy + 3 * dp,
                    2 * dp, 2 * dp, ps);
        }
        text(c, label, b.centerX(), b.centerY() + b.height() * 0.36f, b.height() * 0.15f,
                pressed ? C_DARK : C_TXT, tfBlack, Paint.Align.CENTER);
    }

    void drawCountdown(Canvas c) {
        float t = g.countdown;
        int n = (int) Math.ceil(t - 0.6f);
        String s = n > 3 ? "" : (n <= 0 ? "انطلق!" : "" + n);
        if (s.isEmpty()) return;
        text(c, s, W / 2, H * 0.42f, Math.min(H * 0.26f, 130 * dp), C_GOLD, tfBlack, Paint.Align.CENTER);
    }

    void drawPause(Canvas c) {
        ps.setColor(0xCC080C12); c.drawRect(0, 0, W, H, ps);
        text(c, "توقف مؤقت", W / 2, H * 0.34f, Math.min(H * 0.09f, 40 * dp), C_GOLD, tfBlack, Paint.Align.CENTER);
        overlayBtn(c, btnResume, "متابعة", true);
        overlayBtn(c, btnRestart, "إعادة السباق", false);
        overlayBtn(c, btnMenu, "القائمة الرئيسية", false);
        credits(c);
    }

    void overlayBtn(Canvas c, RectF b, String s, boolean primary) {
        if (primary) {
            p.setShader(new LinearGradient(b.left, b.top, b.left, b.bottom, 0xFFFFD166, 0xFFE89C1C, Shader.TileMode.CLAMP));
            p.setStyle(Paint.Style.FILL);
            c.drawRoundRect(b, b.height() * 0.34f, b.height() * 0.34f, p);
            p.setShader(null);
        } else {
            glass(c, b, b.height() * 0.34f, 0xCC121A26);
        }
        text(c, s, b.centerX(), b.centerY() + b.height() * 0.18f, b.height() * 0.36f,
                primary ? C_DARK : C_TXT, primary ? tfBlack : tfMed, Paint.Align.CENTER);
    }

    void drawResults(Canvas c) {
        ps.setColor(0xE6080C12); c.drawRect(0, 0, W, H, ps);
        int pos = 1;
        for (Core.Car cc : g.standings()) if (cc == g.player) break; else pos++;
        String head = pos == 1 ? "فوز!" : ("المركز " + pos);
        text(c, head, W / 2, H * 0.20f, Math.min(H * 0.12f, 52 * dp), pos == 1 ? C_GOLD : C_TXT, tfBlack, Paint.Align.CENTER);
        text(c, "الزمن الكلي " + fmt(g.player.finishTime > 0 ? g.player.finishTime : g.raceTime)
                        + "   ·   أفضل لفة " + (g.bestLap > 0 ? fmt(g.bestLap) : "--"),
                W / 2, H * 0.20f + 26 * dp, 14 * dp, C_MUT, tfMed, Paint.Align.CENTER);

        java.util.List<Core.Car> st = g.standings();
        float y0 = H * 0.32f, rh = Math.min(H * 0.045f, 26 * dp);
        for (int i = 0; i < Math.min(st.size(), 6); i++) {
            Core.Car cc = st.get(i);
            boolean me = cc.isPlayer;
            if (me) {
                ps.setColor(0x33F5B942);
                c.drawRoundRect(W / 2 - 210 * dp, y0 + i * rh - rh * 0.72f, W / 2 + 210 * dp, y0 + i * rh + rh * 0.24f, 6 * dp, 6 * dp, ps);
            }
            text(c, "" + (i + 1), W / 2 - 190 * dp, y0 + i * rh, 15 * dp, me ? C_GOLD : C_MUT, tfNum, Paint.Align.LEFT);
            text(c, cc.name, W / 2 - 160 * dp, y0 + i * rh, 15 * dp, me ? 0xFFFFFFFF : 0xFFD5DEE9, tfMed, Paint.Align.LEFT);
            text(c, cc.spec.name, W / 2 + 10 * dp, y0 + i * rh, 13 * dp, C_MUT, tfMed, Paint.Align.LEFT);
            String tm = cc.finished ? fmt(cc.finishTime) : ("لفة " + (cc.lap + 1));
            text(c, tm, W / 2 + 190 * dp, y0 + i * rh, 14 * dp, me ? C_GOLD : 0xFFD5DEE9, tfNum, Paint.Align.RIGHT);
        }
        overlayBtn(c, btnAgain, "سباق جديد", true);
    }

    static String fmt(float t) {
        if (t <= 0) return "--:--.---";
        int m = (int) (t / 60);
        float s = t - m * 60;
        return String.format("%d:%06.3f", m, s);
    }

    /* ================= اللمس ================= */
    int pidRole(int role) {
        for (int i = 0; i < pointerRole.length; i++) if (pointerRole[i] == role) return i;
        return -1;
    }

    int roleOf(int pid) {
        return (pid >= 0 && pid < pointerRole.length) ? pointerRole[pid] : NONE;
    }

    void setRole(int pid, int role) {
        if (pid >= 0 && pid < pointerRole.length) pointerRole[pid] = role;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        int id = e.getPointerId(idx);
        float x = e.getX(idx), y = e.getY(idx);

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (g.phase == Game.PH_MENU) { menuTap(x, y); return true; }
                if (g.phase == Game.PH_PAUSE) { pauseTap(x, y); return true; }
                if (g.phase == Game.PH_FINISH) {
                    if (btnAgain.contains(x, y)) { g.requestStart(); invalidate(); }
                    return true;
                }
                if (btnPause.contains(x, y)) { g.phase = Game.PH_PAUSE; return true; }
                if (btnCam.contains(x, y)) { g.camMode = (g.camMode + 1) % Game.CAM_MODES; return true; }
                if (btnSound.contains(x, y)) { g.muted = !g.muted; return true; }

                if (rGas.contains(x, y) || dist(x, y, rGas) < 26 * dp) { setRole(id, GAS); g.ctl.throttle = 1f; }
                else if (rBrk.contains(x, y) || dist(x, y, rBrk) < 26 * dp) { setRole(id, BRK); g.ctl.brake = 1f; }
                else if (rHand.contains(x, y) || dist(x, y, rHand) < 22 * dp) { setRole(id, HAND); g.ctl.hand = 1f; }
                else if (Math.hypot(x - padX, y - padY) < padR * 1.45f) {
                    setRole(id, STEER); steerDownX = x; steerDown = g.ctl.steer;
                } else if (rLook.contains(x, y)) {
                    setRole(id, LOOK); lookDownX = x; lookDownY = y;
                    lookBaseYaw = g.lookYaw; lookBasePitch = g.lookPitch;
                }
                return true;
            }

            case MotionEvent.ACTION_MOVE: {
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int pid = e.getPointerId(i);
                    float px = e.getX(i), py = e.getY(i);
                    int role = roleOf(pid);
                    if (role == STEER) {
                        // السحب لليسار = لفّ لليسار (كان معكوساً في النسخة السابقة)
                        float st = Core.clamp(steerDown - (px - steerDownX) / (padR * 1.05f), -1f, 1f);
                        g.ctl.steer = st; steerVis = st;
                    } else if (role == GAS) {
                        float d2 = dist(px, py, rGas);
                        g.ctl.throttle = d2 < Math.max(rGas.width(), rGas.height()) * 1.15f ? 1f : 0f;
                    } else if (role == BRK) {
                        float d2 = dist(px, py, rBrk);
                        g.ctl.brake = d2 < Math.max(rBrk.width(), rBrk.height()) * 1.15f ? 1f : 0f;
                    } else if (role == LOOK) {
                        float yaw = lookBaseYaw - (px - lookDownX) / (W * 0.55f) * 2.6f;
                        float pit = lookBasePitch + (py - lookDownY) / (H * 0.55f) * 1.1f;
                        g.lookYaw = Core.clamp(yaw, -2.4f, 2.4f);
                        g.lookPitch = Core.clamp(pit, -0.55f, 0.85f);
                    }
                }
                return true;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL: {
                int role = roleOf(id);
                setRole(id, NONE);
                if (role == STEER) { g.ctl.steer = 0; steerVis = 0; }
                if (role == GAS) g.ctl.throttle = 0;
                if (role == BRK) g.ctl.brake = 0;
                if (role == HAND) g.ctl.hand = 0;
                if (role == LOOK) { g.lookYaw = 0; g.lookPitch = 0; }
                if (action == MotionEvent.ACTION_CANCEL) {
                    for (int i = 0; i < pointerRole.length; i++) pointerRole[i] = NONE;
                    g.ctl.steer = g.ctl.throttle = g.ctl.brake = g.ctl.hand = 0; steerVis = 0;
                    g.lookYaw = g.lookPitch = 0;
                }
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    static float dist(float x, float y, RectF b) {
        float cx = Math.max(b.left, Math.min(x, b.right));
        float cy = Math.max(b.top, Math.min(y, b.bottom));
        return (float) Math.hypot(x - cx, y - cy);
    }

    void menuTap(float x, float y) {
        for (int i = 0; i < 3; i++) {
            if (btnMode[i].contains(x, y)) g.mode = i;
            if (btnCar[i].contains(x, y)) g.carIdx = i;
            if (btnLaps[i].contains(x, y)) g.laps = i + 1;
            if (btnAssist[i].contains(x, y)) {
                if (i == 0) g.assists.abs = !g.assists.abs;
                if (i == 1) g.assists.tcs = !g.assists.tcs;
                if (i == 2) g.assists.esp = !g.assists.esp;
            }
        }
        if (btnStart.contains(x, y)) g.requestStart();
        invalidate();
    }

    void pauseTap(float x, float y) {
        if (btnResume.contains(x, y)) g.requestResume();
        if (btnRestart.contains(x, y)) g.requestStart();
        if (btnMenu.contains(x, y)) g.requestMenu();
        invalidate();
    }
}
