"""رقعة الاستقرار 3.1: ترجمة شيدرات غير قاتلة + تقرير أخطاء + مقياس تصيير + بدائل آمنة."""
P = '/home/user/apex_mobile/app/src/com/apex/drive/Renderer.java'
s = open(P, encoding='utf-8').read()

# ---------- 1) ترجمة غير قاتلة + تسجيل الأخطاء ----------
old = """    static int compileDepth(String vs) {
        int v = GLES30.glCreateShader(GLES30.GL_VERTEX_SHADER);
        GLES30.glShaderSource(v, vs); GLES30.glCompileShader(v);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(v, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("vsc: " + GLES30.glGetShaderInfoLog(v));
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, v);
        GLES30.glLinkProgram(p);
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("link: " + GLES30.glGetProgramInfoLog(p));
        GLES30.glDeleteShader(v);
        return p;
    }"""
new = """    /** آخر الأخطاء المُجمَّعة من الشيدرات/الملفات (تُعرض على الشاشة إذا فشل شيء). */
    static final StringBuilder ERR = new StringBuilder();
    static volatile String fatalMsg = null;

    static void note(String what, String log) {
        if (ERR.length() < 4000) ERR.append(what).append(": ").append(log).append('\\n');
        android.util.Log.e("APEX-DRIVE", what + " -> " + log);
    }

    static int compileDepth(String vs) {
        int v = GLES30.glCreateShader(GLES30.GL_VERTEX_SHADER);
        GLES30.glShaderSource(v, vs); GLES30.glCompileShader(v);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(v, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) { note("vsc", GLES30.glGetShaderInfoLog(v)); return 0; }
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, v);
        GLES30.glLinkProgram(p);
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        GLES30.glDeleteShader(v);
        if (ok[0] == 0) { note("link", GLES30.glGetProgramInfoLog(p)); return 0; }
        return p;
    }"""
assert s.count(old) == 1
s = s.replace(old, new)

old = """    static int compile(String vs, String fs) {
        int v = GLES30.glCreateShader(GLES30.GL_VERTEX_SHADER);
        GLES30.glShaderSource(v, vs); GLES30.glCompileShader(v);
        int f = GLES30.glCreateShader(GLES30.GL_FRAGMENT_SHADER);
        GLES30.glShaderSource(f, fs); GLES30.glCompileShader(f);
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, v); GLES30.glAttachShader(p, f);
        GLES30.glLinkProgram(p);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("link: " + GLES30.glGetProgramInfoLog(p));
        GLES30.glDeleteShader(v); GLES30.glDeleteShader(f);
        return p;
    }"""
new = """    static int compile(String vs, String fs) {
        int v = GLES30.glCreateShader(GLES30.GL_VERTEX_SHADER);
        GLES30.glShaderSource(v, vs); GLES30.glCompileShader(v);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(v, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) { note("vsc", GLES30.glGetShaderInfoLog(v)); return 0; }
        int f = GLES30.glCreateShader(GLES30.GL_FRAGMENT_SHADER);
        GLES30.glShaderSource(f, fs); GLES30.glCompileShader(f);
        GLES30.glGetShaderiv(f, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) { note("fsc", GLES30.glGetShaderInfoLog(f)); return 0; }
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, v); GLES30.glAttachShader(p, f);
        GLES30.glLinkProgram(p);
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        GLES30.glDeleteShader(v); GLES30.glDeleteShader(f);
        if (ok[0] == 0) { note("link", GLES30.glGetProgramInfoLog(p)); return 0; }
        return p;
    }"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 2) حارس الأخطاء حول التهيئة والإطار ----------
old = """    @Override public void onSurfaceCreated(GL10 gl, EGLConfig cfg) {
        if (HEADLESS) return;"""
new = """    @Override public void onSurfaceCreated(GL10 gl, EGLConfig cfg) {
        if (HEADLESS) return;
        try { initGL(); } catch (Throwable t) { fatal("init", t); }
    }

    /** كل تحضير OpenGL: البرامج والمخازن والأصول. */
    void initGL() {"""
assert s.count(old) == 1
s = s.replace(old, new)
open(P, 'w', encoding='utf-8').write(s)
print('part1 ok')
