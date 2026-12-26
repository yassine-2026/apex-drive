"""رقعة الاستقرار 3.1 (جزء 2): تقرير الأخطاء + مقياس التصيير + بدائل آمنة + حارس الإطار."""
P = '/home/user/apex_mobile/app/src/com/apex/drive/Renderer.java'
s = open(P, encoding='utf-8').read()

# ---------- 1) حقول ----------
old = "    private int wpx = 1080, hpx = 1920;"
new = """    private int wpx = 1080, hpx = 1920;
    int surfW = 1080, surfH = 1920;                 // مقاس السطح الحقيقي
    float renderScale = 1f;                          // مقياس التصيير الداخلي
    static final int MAX_PIXELS = 2_200_000;         // سقف بكسلات المخازن الوسيطة"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 2) حارس الإطار + تسجيل الخطأ ----------
old = """    @Override public void onDrawFrame(GL10 gl) {
        game.update();
        draw(game.cam, game.camTarget, game.fov);
    }"""
new = """    @Override public void onDrawFrame(GL10 gl) {
        if (fatalMsg != null) {
            GLES30.glClearColor(0.06f, 0.07f, 0.09f, 1f);
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);
            return;
        }
        try {
            game.update();
            draw(game.cam, game.camTarget, game.fov);
        } catch (Throwable t) {
            fatal("frame", t);
        }
    }

    /** يسجّل خطأً قاتلاً ويوقف الرسم بدل إسقاط التطبيق. */
    static void fatal(String where, Throwable t) {
        StringBuilder b = new StringBuilder();
        b.append(where).append(": ").append(t.getClass().getSimpleName());
        if (t.getMessage() != null) b.append(" — ").append(t.getMessage());
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; i < Math.min(4, st.length); i++) b.append("\\n  at ").append(st[i].toString());
        if (ERR.length() > 0) b.append("\\n--- سجل الشيدرات ---\\n").append(ERR);
        fatalMsg = b.toString();
        android.util.Log.e("APEX-DRIVE", fatalMsg);
    }"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 3) مقياس التصيير عند تغيّر السطح ----------
old = """    @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
        wpx = w; hpx = h;
        GLES30.glViewport(0, 0, w, h);
        createFBOs(w, h);
        float aspect = (float) w / Math.max(1, h);
        Matrix.perspectiveM(proj, 0, 62f, aspect, 0.25f, 4200f);
    }"""
new = """    @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
        surfW = w; surfH = h;
        GLES30.glViewport(0, 0, w, h);
        float sc = 1f;
        long px = (long) w * (long) h;
        if (px > MAX_PIXELS) sc = (float) Math.sqrt((double) MAX_PIXELS / (double) px);
        renderScale = Math.max(0.55f, Math.min(1f, sc));
        int rw = Math.max(360, (int) (w * renderScale));
        int rh = Math.max(360, (int) (h * renderScale));
        try {
            createFBOs(rw, rh);
        } catch (Throwable t) {
            fatal("fbo", t);
        }
        float aspect = (float) w / Math.max(1, h);
        Matrix.perspectiveM(proj, 0, 62f, aspect, 0.25f, 4200f);
    }"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 4) في postProcess: الربط النهائي بحجم السطح ----------
old = """        // ---- 9) FXAA → شاشة
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, w, h);"""
new = """        // ---- 9) FXAA → شاشة (تُمدَّد إلى مقاس السطح الحقيقي)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, surfW, surfH);"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 5) بديل آمن: إن نقص برنامج أساسي نرسم المشهد مباشرة بلا معالجة لاحقة ----------
old = """        qualityHigh = ssrFbo != 0 && taaFbo != 0 && progSsr != 0 && progTaa != 0 && hdrFbo != 0;"""
new = """        // إن فشل أي برنامج أساسي في المعالجة اللاحقة: نرسم المشهد مباشرة إلى الشاشة
        if (hdrFbo != 0 && (progFinal == 0 || progCombine == 0 || progBlur == 0
                || progBright == 0 || progCopy == 0 || progMain == 0)) {
            note("fallback", "المعالجة اللاحقة غير متاحة — رسم مباشر");
            releaseFBOs();
            hdrFbo = 0;
        }
        qualityHigh = ssrFbo != 0 && taaFbo != 0 && progSsr != 0 && progTaa != 0 && hdrFbo != 0;"""
assert s.count(old) == 1
s = s.replace(old, new)

open(P, 'w', encoding='utf-8').write(s)
print('part2 ok')
