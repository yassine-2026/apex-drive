package com.apex.drive;

import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.List;
import java.util.Random;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * محرر OpenGL ES 3.0 — مشهد إجرائي (حلبة + تضاريس + غروب + جبال) وسيارات.
 */
public class Renderer implements GLSurfaceView.Renderer {

    /* ---------------- شبكة بسيطة (موقع، قياس، عمودي) ---------------- */
    static final class MeshBuilder {
        float[] data = new float[9 * 4096];
        int n = 0;                       // عدد القيم

        void ensure(int add) {
            if (n + add <= data.length) return;
            int cap = Math.max(data.length * 2, n + add);
            float[] d = new float[cap];
            System.arraycopy(data, 0, d, 0, n);
            data = d;
        }

        void v(float x, float y, float z, float nx, float ny, float nz, float r, float g, float b) {
            ensure(9);
            data[n++] = x; data[n++] = y; data[n++] = z;
            data[n++] = nx; data[n++] = ny; data[n++] = nz;
            data[n++] = r; data[n++] = g; data[n++] = b;
        }

        /** مستطيل بسيط (نقاط بترتيب: a,b,c ثم a,c,d) */
        void quad(float[] a, float[] b, float[] c, float[] d, float[] col) {
            float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
            float vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len < 1e-6f) { nx = 0; ny = 1; nz = 0; len = 1; }
            nx /= len; ny /= len; nz /= len;
            v(a[0], a[1], a[2], nx, ny, nz, col[0], col[1], col[2]);
            v(b[0], b[1], b[2], nx, ny, nz, col[0], col[1], col[2]);
            v(c[0], c[1], c[2], nx, ny, nz, col[0], col[1], col[2]);
            v(a[0], a[1], a[2], nx, ny, nz, col[0], col[1], col[2]);
            v(c[0], c[1], c[2], nx, ny, nz, col[0], col[1], col[2]);
            v(d[0], d[1], d[2], nx, ny, nz, col[0], col[1], col[2]);
        }

        /** صندوق (بدون دوران) */
        void box(float cx, float cy, float cz, float sx, float sy, float sz, float[] col) {
            float hx = sx / 2, hy = sy / 2, hz = sz / 2;
            quad(new float[]{cx - hx, cy + hy, cz + hz}, new float[]{cx + hx, cy + hy, cz + hz},
                 new float[]{cx + hx, cy + hy, cz - hz}, new float[]{cx - hx, cy + hy, cz - hz}, col);
            quad(new float[]{cx - hx, cy - hy, cz - hz}, new float[]{cx + hx, cy - hy, cz - hz},
                 new float[]{cx + hx, cy - hy, cz + hz}, new float[]{cx - hx, cy - hy, cz + hz}, col);
            quad(new float[]{cx - hx, cy - hy, cz + hz}, new float[]{cx + hx, cy - hy, cz + hz},
                 new float[]{cx + hx, cy + hy, cz + hz}, new float[]{cx - hx, cy + hy, cz + hz}, col);
            quad(new float[]{cx + hx, cy - hy, cz - hz}, new float[]{cx - hx, cy - hy, cz - hz},
                 new float[]{cx - hx, cy + hy, cz - hz}, new float[]{cx + hx, cy + hy, cz - hz}, col);
            quad(new float[]{cx - hx, cy - hy, cz - hz}, new float[]{cx - hx, cy - hy, cz + hz},
                 new float[]{cx - hx, cy + hy, cz + hz}, new float[]{cx - hx, cy + hy, cz - hz}, col);
            quad(new float[]{cx + hx, cy - hy, cz + hz}, new float[]{cx + hx, cy - hy, cz - hz},
                 new float[]{cx + hx, cy + hy, cz - hz}, new float[]{cx + hx, cy + hy, cz + hz}, col);
        }

        void boxRot(float cx, float cy, float cz, float sx, float sy, float sz, float yaw, float[] col) {
            float cs = (float) Math.cos(yaw), sn = (float) Math.sin(yaw);
            float hx = sx / 2, hy = sy / 2, hz = sz / 2;
            float[][] p = new float[8][];
            int k = 0;
            for (int iy = 0; iy < 2; iy++) for (int ix = 0; ix < 2; ix++) for (int iz = 0; iz < 2; iz++) {
                float lx = (ix == 0 ? -hx : hx), lz = (iz == 0 ? -hz : hz), ly = (iy == 0 ? -hy : hy);
                p[k++] = new float[]{cx + lx * cs + lz * sn, cy + ly, cz - lx * sn + lz * cs};
            }
            // p index: (iy,ix,iz) → iy*4+ix*2+iz
            quad(p[1], p[3], p[7], p[5], col);   // علوي
            quad(p[0], p[4], p[6], p[2], col);   // سفلي
            quad(p[4], p[5], p[7], p[6], col);
            quad(p[0], p[2], p[3], p[1], col);
            quad(p[2], p[6], p[7], p[3], col);
            quad(p[0], p[1], p[5], p[4], col);
        }

        /** أسطوانة محورها Z (عوادم) */
        void cylinder2(float cx, float cy, float cz, float r, float len, int seg, float[] col) {
            for (int i = 0; i < seg; i++) {
                double a0 = Math.PI * 2 * i / seg, a1 = Math.PI * 2 * (i + 1) / seg;
                float x0 = (float) Math.cos(a0) * r, y0 = (float) Math.sin(a0) * r;
                float x1 = (float) Math.cos(a1) * r, y1 = (float) Math.sin(a1) * r;
                quad(new float[]{cx + x0, cy + y0, cz}, new float[]{cx + x1, cy + y1, cz},
                     new float[]{cx + x1, cy + y1, cz - len}, new float[]{cx + x0, cy + y0, cz - len}, col);
            }
        }

        void cylinder(float cx, float cy, float cz, float r, float h, int seg, float[] col, int axis) {
            for (int i = 0; i < seg; i++) {
                double a0 = Math.PI * 2 * i / seg, a1 = Math.PI * 2 * (i + 1) / seg;
                float x0 = (float) Math.cos(a0) * r, z0 = (float) Math.sin(a0) * r;
                float x1 = (float) Math.cos(a1) * r, z1 = (float) Math.sin(a1) * r;
                if (axis == 0) {  // محور X (عجلة)
                    quad(new float[]{cx - h / 2, cy + x0, cz + z0}, new float[]{cx + h / 2, cy + x0, cz + z0},
                         new float[]{cx + h / 2, cy + x1, cz + z1}, new float[]{cx - h / 2, cy + x1, cz + z1}, col);
                } else {          // محور Y
                    quad(new float[]{cx + x0, cy, cz + z0}, new float[]{cx + x1, cy, cz + z1},
                         new float[]{cx + x1, cy + h, cz + z1}, new float[]{cx + x0, cy + h, cz + z0}, col);
                }
            }
        }
    }

    /* ---------------- GL ---------------- */
    private int progMain, progSky, progCar;
    private int cuProj, cuView, cuModel, cuNrm, cuSun, cuCam, cuFogC, cuFogD,
            cuBase, cuTex, cuHasTex, cuMetal, cuRough, cuAlpha, cuCutoff, cuEmis;
    private int cuSky, cuPaint, cuPaintOn, cuClear, cuEmisK;
    Core.Car curCar = null;   // السيارة التي تُرسم الآن (لتمييز طلاء اللاعب)
    private int uProj, uView, uModel, uSun, uCam, uFogC, uFogD, uUnlit, uSpec;
    private int suInvVP, suSun, suSky;
    // ===== 3.0: خط أنابيب HDR + ماء + ما بعد المعالجة =====
    private int progWater, progBright, progBlur, progPost;
    private int wProj, wView, wSky, wShore, wShoreHalf, wDeep, wShallow;
    private int brTex, brThresh, blTex, blDir;
    private int poTex, poBloom, poExpo, poBloomAmt, poBlur, poVig, poGrain, poSat, poSunScreen;
    private int progCopy;
    final float[] invProj = new float[16], jitterOff = new float[2];
    final float[] lview = new float[16], lproj = new float[16], lvp = new float[16];
    final float[] shadowEnd = {26f, 78f, 240f}, shadowStart = {0f, 26f, 78f};
    // الوقت والطقس
    float todHours = 17.35f, weatherT = 0f, wetTarget = 0f, sandTarget = 0f;
    boolean dayCycle = true, autoWeather = true;
    int birdVaoB = 0, birdVboB = 0, birdCountB = 0;
    int rainVaoB = 0;
    private int waterVao, waterVbo;
    private int texShore;
    private int hdrFbo, hdrColor, hdrDepth, bloomFboA, bloomFboB, bloomTexA, bloomTexB;
    private int curProg = 0;
    private final java.util.HashMap<String, Integer> uniCache = new java.util.HashMap<>();
    private final float[] sunScreen = new float[3];
    float bloomThresh = 1.65f;              // عتبة HDR أعلى من الأبيض (كان 0.85 ⇒ كل سطح مضيء يتوهج)
    float speedBlur = 0f;
    // ===== 3.0: ظلال متعددة الطبقات + SSAO/SSR/TAA/DOF/تكيّف تعريض/LUT =====
    private int progShadow, progCube, progLum, progAdapt, progSsaoObj, progSsr, progCombine,
            progTaa, progGod, progFinal, progFxaa, progRain, progBird;
    private int quadVao, gbufTex, hdrDepthTex;
    private int msaaFbo, msaaColorRb, msaaGbufRb, msaaDepthRb;
    boolean msaaOn = false;
    boolean shadowsOn = false;
    private int ssaoFbo, ssaoTex, ssaoFbo2, ssaoTex2, ssrFbo, ssrTex,
            combineFbo, combineTex, taaFbo, taaTex, taaHistFbo, taaHistTex,
            godFbo, godTex, lumFbo, lumTex, expFbo, expTexA, expTexB,
            finalFbo, finalTex, shadowFbo, shadowTex, cubeTex, lutTex;
    boolean taaReset = true;
    boolean camModeChangedFlag = false;
    int lastCamMode = -1;
    boolean camModeChanged = false;
    int expPing = 0, frameNo = 0;
    static final int SHADOW_SIZE = 1024, CASCADES = 3;
    static final int UNIT_SHADOW = 8, UNIT_IBL = 9, UNIT_SKY = 10, UNIT_DEPTH = 11, UNIT_GBUF = 12,
            UNIT_LUT = 13;
    final float[] lightVP = new float[CASCADES * 16];
    final float[] prevVP = new float[16];
    final float[] cascadeSplit = new float[4];
    boolean havePrevVP = false;
    float focusDist = 14f, autoExp = 1.0f;
    boolean qualityHigh = true;      // SSR/TAA/أشعة الشمس — تُخفَّض تلقائياً عند بطء الجهاز
    long gpuNanosAvg = 0;
    // حالة الجو/الوقت
    float nightK = 0f, wetK = 0f, sandK = 0f;
    final float[] sunDir = {0.9936f, 0.1736f, -0.1051f};
    final float[] sunCol = {3.10f, 2.05f, 1.10f};
    final float[] skyCol = {0.150f, 0.185f, 0.260f};
    final float[] hazeCol = {0.880f, 0.615f, 0.400f};
    float fogDens = 0.00042f;
    // مطر وجزيئات
    int rainVbo = 0, rainN = 0;
    java.nio.FloatBuffer rainBuf;
    final float[] windVec = {2.2f, 0f, 0.9f};
    // حيوانات/جماهير
    int birdVbo = 0, birdCount = 0, crowdVbo = 0, crowdCount = 0;


    // تضاريس وأسفلت حقيقيان
    Terrain terrNear, terrFar;
    private int progTerr;
    private int tuProj, tuView, tuSun, tuCam, tuFogC, tuFogD, tuMode;
    private int tuTA, tuTB, tuTC, tuTD, tuTE, tuTF;
    private int texGroundA, texGroundN, texRockA, texRockN, texRoadA, texRoadN, texSky;
    private int texSandA, texSandN, tuTG, tuTH;
    private int roadVbo, roadCount, roadVao, roadIbo;
    private android.graphics.Bitmap[] bmpKeep = new android.graphics.Bitmap[8];
    private final FloatBuffer vertTmp;

    // المشهد
    private int worldVbo, worldCount;
    private int farVbo, farCount;
    MeshBuilder farMesh;
    private int skyVao;
    private int[] carBodyVbo = new int[3], carBodyCount = new int[3];
    private int[] carWheelVbo = new int[3], carWheelCount = new int[3];

    // ديناميكي
    private int dynVbo, dynCap = 0;
    private FloatBuffer dynBuf;
    private int skidVbo, skidCapQuads = 2400, skidCursor = 0;
    private FloatBuffer skidBuf;

    private final float[] proj = new float[16], view = new float[16], model = new float[16], tmp = new float[16];
    private final float[] invVP = new float[16];
    private int wpx = 1080, hpx = 1920;
    int surfW = 1080, surfH = 1920;                 // مقاس السطح الحقيقي
    float renderScale = 1f;                          // مقياس التصيير الداخلي
    static final int MAX_PIXELS = 1_800_000;         // سقف بكسلات المخازن الوسيطة

    // ===== 3.0: شمس غروب منخفضة (10°) فوق البحر + ضباب جوي دافئ =====
    static final float[] SUN = {0.9936f, 0.1736f, -0.1051f};     // سمت 96°، ارتفاع 10°
    static final float[] SUNC = {3.10f, 2.05f, 1.10f};           // لون الشمس × الشدة (HDR)
    static final float[] SKYC = {0.150f, 0.185f, 0.260f};        // إضاءة السماء المحيطة
    static final float[] HAZE = {0.880f, 0.615f, 0.400f};        // ضباب الأفق الدافئ
    static final float[] FOG = {0.88f, 0.62f, 0.40f};
    static final float FOGDENS = 0.00042f;
    static final float EXPOSURE = 0.18f;   // مفتاح ACE (رمادي متوسط 0.18) — كان 1.05 ⇒ تعريض 5×
    static final float BLOOM_AMT = 0.22f;   // كان 0.62 ⇒ توهّج أبيض يغمر الطريق
    static final float[] PAINT = {0.86f, 0.235f, 0.045f, 0.72f};  // برتقالي معدني (linear, alpha=metal)
    float timeSec = 0f;

    Core.Track track;
    Game game;
    static boolean HEADLESS = false;   // للاختبار على JVM بدون GL

    /* ===== مجسمات glTF الواقعية ===== */
    public static final String[] MODEL_FILES = {
            "cars/hot-hatchback.glb", "cars/rear-engine-sports-coupe.glb", "cars/mid-engine-supercar.glb"};
    public Gltf.Model[] models = new Gltf.Model[3];
    GpuModel[] gpu = new GpuModel[3];
    int[] texHiNrm = new int[3], texHiCav = new int[3];   // تفاصيل السطح المكثّفة
    float detailK = 7.0f;
    android.content.res.AssetManager assets;
    public String modelStatus = "";

    static final class GpuModel {
        int[] vbo, ibo, icount, matOf;
        int[] tex;                 // لكل صورة
        Gltf.Model m;
        int[] opaque, blend;
    }

    public Renderer(Game game, Core.Track track) {
        this.game = game;
        this.track = track;
        vertTmp = ByteBuffer.allocateDirect(9 * 4 * 20000).order(ByteOrder.nativeOrder()).asFloatBuffer();
        skidBuf = ByteBuffer.allocateDirect(6 * 9 * 4 * skidCapQuads).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    /* ================= الشيدرات ================= */
    /* ============ شيدرات 3.0 — HDR خطّي + غروب ذهبي + ماء + ما بعد المعالجة ============ */
    static final String GLSL_COMMON = "" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n";


    static final String VS_SHADOW = "#version 300 es\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "uniform mat4 uLightVP;\n" +
            "uniform mat4 uModel;\n" +
            "void main() {\n" +
            "  gl_Position = uLightVP * uModel * vec4(aPos, 1.0);\n" +
            "}\n";

    static final String VS_MAIN = "#version 300 es\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec3 aNrm;\n" +
            "layout(location = 2) in vec3 aCol;\n" +
            "uniform mat4 uProj, uView, uModel;\n" +
            "uniform mat3 uNrmM;\n" +
            "out vec3 vN; out vec3 vW; out vec3 vCol;\n" +
            "void main() {\n" +
            "  vec4 w = uModel * vec4(aPos, 1.0);\n" +
            "  vW = w.xyz; vN = uNrmM * aNrm; vCol = aCol;\n" +
            "  gl_Position = uProj * uView * w;\n" +
            "}\n";

    static final String FS_MAIN = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec3 vN; in vec3 vW; in vec3 vCol;\n" +
            "uniform mat4 uModel;\n" +
            "uniform mat3 uNrmM;\n" +
            "uniform float uUnlit, uSpec;\n" +
            "layout(location = 0) out vec4 oc;\n" +
            "layout(location = 1) out vec4 og;\n" +
            "void main() {\n" +
            "  vec3 V = normalize(uCam - vW);\n" +
            "  vec3 N = normalize(vN); if (dot(N, V) < 0.0) N = -N;\n" +
            "  vec3 L = normalize(uSun);\n" +
            "  float ndl = max(dot(N, L), 0.0);\n" +
            "  if (uUnlit > 0.5) {\n" +
            "    oc = vec4(vCol, 1.0);\n" +
            "    og = vec4(N * 0.5 + 0.5, 4.7 / 5.0);\n" +
            "    return;\n" +
            "  }\n" +
            "  float sh = sunShadow(vW, N);\n" +
            "  vec3 alb = srgb(vCol);\n" +
            "  vec3 lit = alb * (uSunC * ndl * sh + uSkyC * (0.45 + 0.55 * N.y) * mix(0.45, 1.0, sh));\n" +
            "  lit += alb * iblDiff(N) * 0.28 * mix(0.3, 1.0, sh);\n" +
            "  vec3 H = normalize(L + V);\n" +
            "  lit += uSunC * pow(max(dot(N, H), 0.0), 42.0) * uSpec * 0.25 * ndl * sh;\n" +
            "  lit += iblSpec(reflect(-V, N), 0.55) * uSpec * 0.25;\n" +
            "  // صدأ/غبار خفيف على الحواجز\n" +
            "  lit = applyHaze(lit, vW);\n" +
            "  oc = vec4(lit, 1.0);\n" +
            "  og = vec4(N * 0.5 + 0.5, 4.6 / 5.0);\n" +
            "}\n";

    static final String VS_SKY = "#version 300 es\n" +
            "layout(location = 0) in vec2 aPos;\n" +
            "uniform mat4 uInvVP;\n" +
            "out vec3 vDir;\n" +
            "void main() {\n" +
            "  vec4 p = uInvVP * vec4(aPos, 1.0, 1.0);\n" +
            "  vDir = p.xyz / p.w;\n" +
            "  gl_Position = vec4(aPos, 0.9999, 1.0);\n" +
            "}\n";

    static final String FS_SKY = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec3 vDir;\n" +
            "uniform sampler2D uSky;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  vec3 d = normalize(vDir);\n" +
            "  vec3 L = normalize(uSun);\n" +
            "  vec3 c = srgb(texture(uSky, skyUV(d)).rgb) * mix(1.12, 0.28, uNight);\n" +
            "  // ليل: تحويل تدريجي إلى سماء داكنة + نجوم\n" +
            "  vec3 nightSky = vec3(0.010, 0.016, 0.040) * (0.6 + 0.8 * clamp(d.y, 0.0, 1.0));\n" +
            "  float starMask = smoothstep(0.9955, 1.0, vn(d.xz * 420.0 + d.y * 90.0)) * smoothstep(0.0, 0.25, d.y);\n" +
            "  nightSky += vec3(0.9, 0.95, 1.0) * starMask * 2.4 * uNight;\n" +
            "  c = mix(c, nightSky, uNight * 0.92);\n" +
            "\n" +
            "  float s = max(dot(d, L), 0.0);\n" +
            "  c += uSunC * pow(s, 2200.0) * 6.0;\n" +
            "  c += uSunC * pow(s, 42.0) * 0.40;\n" +
            "  c += uSunC * pow(s, 6.0) * 0.07;\n" +
            "  // القمر مقابل الشمس ليلاً\n" +
            "  vec3 moonDir = normalize(vec3(-uSun.x, max(uSun.y, 0.22), -uSun.z));\n" +
            "  float ms = max(dot(d, moonDir), 0.0);\n" +
            "  c += vec3(0.55, 0.65, 0.95) * (pow(ms, 3000.0) * 3.2 + pow(ms, 60.0) * 0.10) * uNight;\n" +
            "  // ضباب الأفق + عاصفة رملية\n" +
            "  vec3 hazeSky = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.6 * uSand);\n" +
            "  c += hazeSky * exp(-max(d.y, 0.0) * 9.0) * 0.30;\n" +
            "  c = mix(c, srgb(texture(uSky, skyUV(vec3(d.x, 0.02, d.z))).rgb) * mix(0.55, 0.20, uNight),\n" +
            "          clamp(-d.y * 3.0, 0.0, 0.85));\n" +
            "  c = mix(c, hazeSky * 0.95, uSand * 0.55 * smoothstep(0.35, 0.0, d.y));\n" +
            "  oc = vec4(c, 1.0);\n" +
            "}\n";

    static final String VS_TERR = "#version 300 es\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec3 aNrm;\n" +
            "layout(location = 2) in float aShade;\n" +
            "layout(location = 3) in vec2 aUV;\n" +
            "uniform mat4 uProj, uView;\n" +
            "out vec3 vN; out vec3 vW; out vec2 vUV; out float vSh;\n" +
            "void main() {\n" +
            "  vec4 w = vec4(aPos, 1.0);\n" +
            "  vW = w.xyz; vN = aNrm; vUV = aUV; vSh = aShade;\n" +
            "  gl_Position = uProj * uView * w;\n" +
            "}\n";

    static final String FS_TERR = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec3 vN; in vec3 vW; in vec2 vUV; in float vSh;\n" +
            "uniform float uMode;\n" +
            "uniform sampler2D uTA, uTB, uTC, uTD, uTE, uTF, uTG, uTH;\n" +
            "layout(location = 0) out vec4 oc;\n" +
            "layout(location = 1) out vec4 og;\n" +
            "\n" +
            "mat3 cotFrame(vec3 N, vec3 p, vec2 uv) {\n" +
            "  vec3 dp1 = dFdx(p), dp2 = dFdy(p); vec2 du1 = dFdx(uv), du2 = dFdy(uv);\n" +
            "  vec3 dp2p = cross(dp2, N), dp1p = cross(N, dp1);\n" +
            "  vec3 T = dp2p * du1.x + dp1p * du2.x, B = dp2p * du1.y + dp1p * du2.y;\n" +
            "  float inv = inversesqrt(max(max(dot(T, T), dot(B, B)), 1e-8));\n" +
            "  return mat3(T * inv, B * inv, N);\n" +
            "}\n" +
            "\n" +
            "void main() {\n" +
            "  vec3 V = normalize(uCam - vW);\n" +
            "  vec3 N = normalize(vN); if (dot(N, V) < 0.0) N = -N;\n" +
            "  vec3 L = normalize(uSun);\n" +
            "  float dist = length(uCam - vW);\n" +
            "  vec3 alb; vec3 nmp; float gloss; float nstr; vec2 tuv; float matID;\n" +
            "  float wetK = uWet;\n" +
            "\n" +
            "  if (uMode > 0.5) {                              // ===== الأسفلت\n" +
            "    tuv = vUV;\n" +
            "    alb = srgb(texture(uTE, tuv).rgb);\n" +
            "    nmp = texture(uTF, tuv * vec2(2.0, 2.0)).rgb * 2.0 - 1.0;\n" +
            "    gloss = mix(0.42, 0.78, wetK); nstr = mix(0.50, 0.30, wetK);\n" +
            "    matID = 1.0;\n" +
            "    alb *= mix(1.0, 0.62, wetK);\n" +
            "  } else {                                        // ===== صحراء / شاطئ\n" +
            "    tuv = vUV * 0.040;\n" +
            "    float slope = 1.0 - clamp(N.y, 0.0, 1.0);\n" +
            "    float hgt = vW.y;\n" +
            "    vec3 sandA = srgb(texture(uTG, tuv * 0.85).rgb);\n" +
            "    vec3 sandB = srgb(texture(uTG, tuv * 2.70 + vec2(0.37, 0.19)).rgb);\n" +
            "    vec3 sandC = mix(sandA, sandB, 0.42) * vec3(1.34, 1.20, 0.99);\n" +
            "    vec3 gnd = srgb(texture(uTA, tuv * 1.45).rgb) * vec3(1.04, 0.95, 0.80);\n" +
            "    vec3 bw = pow(abs(N), vec3(4.0)); bw /= max(bw.x + bw.y + bw.z, 1e-4);\n" +
            "    vec2 ux = vW.zy * 0.085, uy = vW.xz * 0.085, uz = vW.xy * 0.085;\n" +
            "    vec3 rA = srgb(texture(uTC, ux).rgb) * bw.x + srgb(texture(uTC, uy).rgb) * bw.y + srgb(texture(uTC, uz).rgb) * bw.z;\n" +
            "    vec3 rN1 = texture(uTD, ux).rgb * 2.0 - 1.0, rN2 = texture(uTD, uy).rgb * 2.0 - 1.0, rN3 = texture(uTD, uz).rgb * 2.0 - 1.0;\n" +
            "    float band = fbm5(vec2(hgt * 0.26, (vW.x + vW.z) * 0.0030));\n" +
            "    float band2 = fbm5(vec2(hgt * 1.15, (vW.z - vW.x) * 0.010));\n" +
            "    vec3 rockTint = mix(vec3(1.14, 0.83, 0.63), vec3(0.99, 0.88, 0.78), smoothstep(0.18, 0.82, band));\n" +
            "    rockTint = mix(rockTint, vec3(1.16, 0.72, 0.48), smoothstep(0.55, 0.95, band) * 0.35);\n" +
            "    vec3 rockW2 = rockTint * (0.80 + 0.34 * smoothstep(0.25, 0.75, band2)) * (0.90 + 0.20 * band);\n" +
            "    vec3 rock = rA * rockW2 * vec3(0.98, 0.94, 0.92);\n" +
            "    float rockW = smoothstep(0.26, 0.62, slope);\n" +
            "    rockW = clamp(rockW + smoothstep(60.0, 150.0, hgt) * 0.35, 0.0, 1.0);\n" +
            "    alb = mix(mix(sandC, gnd, smoothstep(7.0, 34.0, hgt) * 0.45), rock, rockW);\n" +
            "    float beach = smoothstep(1.6, 0.05, hgt);\n" +
            "    float wet = smoothstep(1.6, 0.05, hgt) * 0.75 + wetK * 0.55 * (1.0 - rockW);\n" +
            "    wet = clamp(wet, 0.0, 1.0);\n" +
            "    alb *= mix(1.0, 0.58, wet);\n" +
            "    alb = mix(alb, sandC * vec3(0.80, 0.78, 0.76), beach * 0.70);\n" +
            "    nmp = mix(mix(texture(uTH, tuv).rgb, texture(uTB, tuv).rgb, 0.35) * 2.0 - 1.0,\n" +
            "              (rN1 * bw.x + rN2 * bw.y + rN3 * bw.z), rockW);\n" +
            "    gloss = mix(mix(0.08, 0.30, beach), 0.62, wet);\n" +
            "    nstr = mix(0.90, 0.45, wet);\n" +
            "    matID = rockW > 0.5 ? 2.0 : 3.0;\n" +
            "  }\n" +
            "\n" +
            "  float fade = clamp(1.0 - dist / 210.0, 0.0, 1.0);\n" +
            "  mat3 tf = cotFrame(N, vW, tuv * 7.0);\n" +
            "  vec3 Nm = normalize(tf * vec3(nmp.xy * nstr * mix(0.20, 1.0, fade), max(nmp.z, 0.30)));\n" +
            "  if (!gl_FrontFacing) Nm = -Nm;\n" +
            "\n" +
            "  float ndl = max(dot(Nm, L), 0.0);\n" +
            "  float sh = clamp(vSh, 0.0, 1.0);\n" +
            "  sh = mix(1.0, sh, uBakeK);\n" +
            "  if (uMode > 0.5) sh = max(sh, 0.90);\n" +
            "  sh *= sunShadow(vW, Nm);\n" +
            "\n" +
            "  vec3 sunTint = uSunC * ndl * sh;\n" +
            "  vec3 skyTint = uSkyC * (0.45 + 0.55 * clamp(Nm.y, 0.0, 1.0)) * mix(0.55, 1.0, sh);\n" +
            "  // إضاءة بيئية مُصفّاة من الـHDRI (تتناسب مع لون/سطوع السماء الحقيقي)\n" +
            "  skyTint += iblDiff(Nm) * 0.30 * mix(0.35, 1.0, sh);\n" +
            "  vec3 col = alb * (sunTint + skyTint);\n" +
            "  vec3 H = normalize(L + V);\n" +
            "  float sp = pow(max(dot(Nm, H), 0.0), mix(14.0, 320.0, gloss));\n" +
            "  col += uSunC * sp * (uMode > 0.5 ? 0.55 : 0.10) * ndl * sh;\n" +
            "  col += iblSpec(reflect(-V, Nm), max(1.0 - gloss, 0.42)) * (uMode > 0.5 ? 0.22 + wetK * 0.45 : 0.035 + wetK * 0.10);\n" +
            "  col = applyHaze(col, vW);\n" +
            "  og = vec4(Nm * 0.5 + 0.5, (matID + clamp(1.0 - gloss, 0.0, 0.999)) / 5.0);\n" +
            "  oc = vec4(col, 1.0);\n" +
            "}\n";

    static final String VS_CAR = "#version 300 es\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec3 aNrm;\n" +
            "layout(location = 2) in vec2 aUV;\n" +
            "uniform mat4 uProj, uView, uModel;\n" +
            "uniform mat3 uNrmM;\n" +
            "// انبعاجات ناتجة عن تصادم فعلي (مساحة الجسم): xyz المركز، w نصف القطر\n" +
            "uniform vec4 uDent[8];\n" +
            "uniform float uDentDepth[8];\n" +
            "uniform int uDentN;\n" +
            "out vec3 vN; out vec3 vW; out vec2 vUV;\n" +
            "out float vDent;\n" +
            "void main() {\n" +
            "  vec3 p = aPos;\n" +
            "  vec3 n = aNrm;\n" +
            "  float dentK = 0.0;\n" +
            "  for (int i = 0; i < 8; i++) {\n" +
            "    if (i >= uDentN) break;\n" +
            "    vec3 c = uDent[i].xyz;\n" +
            "    float r = uDent[i].w;\n" +
            "    float d = distance(p, c);\n" +
            "    if (d < r) {\n" +
            "      float f = 1.0 - d / r;\n" +
            "      f = f * f * (3.0 - 2.0 * f);          // منحنى ناعم\n" +
            "      p -= n * (uDentDepth[i] * f);\n" +
            "      dentK = max(dentK, f * clamp(uDentDepth[i] * 6.0, 0.0, 1.0));\n" +
            "    }\n" +
            "  }\n" +
            "  vDent = dentK;\n" +
            "  vec4 w = uModel * vec4(p, 1.0);\n" +
            "  vW = w.xyz; vN = uNrmM * aNrm; vUV = aUV;\n" +
            "  gl_Position = uProj * uView * w;\n" +
            "}\n";

    static final String FS_CAR = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec3 vN; in vec3 vW; in vec2 vUV;\n" +
            "uniform vec4 uBase;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform vec4 uPaint;\n" +
            "uniform vec3 uEmis;\n" +
            "uniform float uMetal, uRough, uAlpha, uCutoff, uHasTex, uPaintOn, uClear, uEmisK, uEnvK;\n" +
            "uniform float uDirt;      // 0 = نظيف، 1 = غبار الصحراء\n" +
            "uniform sampler2D uNrmMap;   // تفاصيل سطح مكثّفة (ملايين المثلثات مخبوزة في نسيج)\n" +
            "uniform sampler2D uCavMap;   // تجاويف/خطوط لحام\n" +
            "uniform mat3 uNrmM;\n" +
            "uniform float uDetail;       // 0 = مطفأ\n" +
            "uniform float uLightBroken;  // 1 = مصباح مكسور\n" +
            "uniform float uCrack;        // 0..1 تشقق الزجاج\n" +
            "uniform float uBodyDent;     // 0..1 أثر انبعاج عند هذه القطعة\n" +
            "layout(location = 0) out vec4 oc;\n" +
            "layout(location = 1) out vec4 og;\n" +
            "\n" +
            "void main() {\n" +
            "  vec4 texel = uHasTex > 0.5 ? texture(uTex, vUV) : vec4(1.0);\n" +
            "  vec4 base = uBase * texel;\n" +
            "  vec3 alb = srgb(base.rgb);\n" +
            "  float metal = clamp(uMetal, 0.0, 1.0);\n" +
            "  if (uPaintOn > 0.5) { alb = uPaint.rgb; metal = uPaint.a; }\n" +
            "  float rough = clamp(uRough, 0.055, 1.0);\n" +
            "  vec3 N = normalize(vN); vec3 V = normalize(uCam - vW); if (dot(N, V) < 0.0) N = -N;\n" +
            "  float cav = 1.0;\n" +
            "  if (uDetail > 0.001) {\n" +
            "    // تفاصيل السطح من الخَبز عالي الكثافة (خطوط لحام، حواف ألواح، تجاويف)\n" +
            "    vec3 dN = texture(uNrmMap, vUV).rgb * 2.0 - 1.0;\n" +
            "    N = normalize(N + (uNrmM * dN) * uDetail);\n" +
            "    cav = texture(uCavMap, vUV).r;\n" +
            "  }\n" +
            "  vec3 L = normalize(uSun); vec3 H = normalize(L + V);\n" +
            "  float ndl = max(dot(N, L), 0.0), ndv = max(dot(N, V), 0.0), ndh = max(dot(N, H), 0.0);\n" +
            "  float sh = sunShadow(vW, N);\n" +
            "  float a = max(rough * rough, 0.0025), a2 = a * a;\n" +
            "  float D = a2 / (PI * pow(ndh * ndh * (a2 - 1.0) + 1.0, 2.0));\n" +
            "  float G = 0.25 / max(ndv * ndl, 0.02);\n" +
            "  vec3 F0 = mix(vec3(0.042), alb, metal);\n" +
            "  vec3 F = F0 + (vec3(1.0) - F0) * pow(1.0 - max(dot(V, H), 0.0), 5.0);\n" +
            "  vec3 spec = uSunC * D * G * F * ndl * 0.85 * sh;\n" +
            "\n" +
            "  float fres = pow(1.0 - ndv, 5.0);\n" +
            "  vec3 R = reflect(-V, N);\n" +
            "  vec3 env = iblSpec(R, rough) * uEnvK;\n" +
            "  // مصباح مكسور: ينطفئ ويصير زجاجاً معتماً\n" +
            "  if (uLightBroken > 0.5) {\n" +
            "    alb *= vec3(0.35, 0.30, 0.28);\n" +
            "    rough = max(rough, 0.55);\n" +
            "  }\n" +
            "  // تشقق الزجاج: خطوط عشوائية رقيقة تُعتم الزجاج\n" +
            "  if (uCrack > 0.01) {\n" +
            "    float ck = fbm5(vUV * 26.0) * fbm5(vUV * 61.0 + 3.7);\n" +
            "    float line = smoothstep(0.72 - uCrack * 0.35, 0.80, ck);\n" +
            "    alb = mix(alb, alb * 0.45 + vec3(0.06), line * uCrack);\n" +
            "    rough = mix(rough, 0.55, line * uCrack * 0.7);\n" +
            "  }\n" +
            "  float ao = mix(0.55, 1.0, cav);\n" +
            "  ao *= mix(1.0, 0.72, uBodyDent);        // انبعاج = ظل ذاتي خفيف   // التجاويف تُظلم الانتشار فقط (الطلاء يبقى لامعاً)\n" +
            "  vec3 col = alb * (1.0 - metal) * (uSunC * ndl * sh * 0.92 + uSkyC * (0.42 + 0.58 * N.y) * 0.95) * ao;\n" +
            "  col += alb * (1.0 - metal) * iblDiff(N) * 0.55 * mix(0.35, 1.0, sh) * ao;\n" +
            "  col += env * (F0 + (vec3(1.0) - F0) * fres) * (1.0 - rough * 0.55) * 0.95;\n" +
            "  col += spec;\n" +
            "  if (uClear > 0.5) {                       // ورنيش (clearcoat)\n" +
            "    float ac = 0.0196;\n" +
            "    float Dc = ac / (PI * pow(ndh * ndh * (ac - 1.0) + 1.0, 2.0));\n" +
            "    vec3 Fc = vec3(0.05) + (vec3(1.0) - vec3(0.05)) * pow(1.0 - ndv, 5.0);\n" +
            "    col += uSunC * Dc * G * Fc * ndl * 1.15 * sh;\n" +
            "    col += iblSpec(R, 0.05) * Fc * (1.0 - ndv * 0.4) * 0.60 * uEnvK;\n" +
            "  }\n" +
            "  // طبقة معدنية دقيقة (flakes) على الطلاء\n" +
            "  if (uPaintOn > 0.5) {\n" +
            "    float flake = hash21(floor(vW.xz * 900.0) + floor(vW.y * 900.0));\n" +
            "    col *= 0.94 + 0.14 * flake;\n" +
            "  }\n" +
            "  // غبار الصحراء على الأسطح المائلة للأعلى\n" +
            "  if (uDirt > 0.001) {\n" +
            "    float d = uDirt * smoothstep(0.15, 0.85, N.y) * (0.55 + 0.45 * fbm5(vW.xz * 2.4 + vW.y));\n" +
            "    col = mix(col, srgb(vec3(0.62, 0.52, 0.38)) * (uSunC * ndl * 0.6 + uSkyC), d * 0.75);\n" +
            "  }\n" +
            "  // (3) المصابيح: كان المعامل 2.4/6.0 يجعل ضوء الفرامل قيمة HDR عالية جداً\n" +
            "  // فتمرّ عبر البلوم وتنزف حمراء على الأسفلت تحت السيارة. الآن ذروة ~3 فقط.\n" +
            "  col += alb * 1.10 * uEmisK + uEmis * 2.20 * uEmisK;\n" +
            "  float rim = pow(1.0 - ndv, 3.2);\n" +
            "  col += uSunC * rim * 0.30 * (0.35 + 0.65 * max(dot(N, normalize(vec3(uSun.x, 0.0, uSun.z))), 0.0)) * mix(0.25, 1.0, sh);\n" +
            "  col = applyHaze(col, vW);\n" +
            "  float aout = base.a * uAlpha;\n" +
            "  if (aout < uCutoff) discard;\n" +
            "  og = vec4(N * 0.5 + 0.5, (0.0 + clamp(rough, 0.0, 0.999)) / 5.0);\n" +
            "  oc = vec4(col, aout);\n" +
            "}\n";

    static final String VS_WATER = "#version 300 es\n" +
            "layout(location = 0) in vec2 aXZ;\n" +
            "uniform mat4 uProj, uView;\n" +
            "out vec3 vW;\n" +
            "void main() {\n" +
            "  vec3 w = vec3(aXZ.x, 0.0, aXZ.y);\n" +
            "  vW = w;\n" +
            "  gl_Position = uProj * uView * vec4(w, 1.0);\n" +
            "}\n";

    static final String FS_WATER = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec3 vW;\n" +
            "uniform mat4 uProj, uView;\n" +
            "uniform sampler2D uShore, uSkyT;\n" +
            "uniform float uShoreHalf;\n" +
            "uniform vec3 uDeepC, uShallowC;\n" +
            "layout(location = 0) out vec4 oc;\n" +
            "layout(location = 1) out vec4 og;\n" +
            "\n" +
            "float wave(vec2 p, vec2 dir, float amp, float freq, float spd) {\n" +
            "  return amp * sin(dot(p, normalize(dir)) * freq + uTime * spd);\n" +
            "}\n" +
            "void main() {\n" +
            "  vec3 V = normalize(uCam - vW);\n" +
            "  vec2 p = vW.xz;\n" +
            "  float wind = 1.0 + uSand * 1.6;\n" +
            "  // ثلاث موجات تحليلية + ضجيج\n" +
            "  float e = 0.45;\n" +
            "  float h0 = wave(p, vec2(1.0, 0.25), 0.075 * wind, 0.42, 1.15)\n" +
            "           + wave(p, vec2(-0.6, 1.0), 0.048 * wind, 0.78, 1.6)\n" +
            "           + wave(p, vec2(0.3, -0.9), 0.026 * wind, 1.7, 2.3)\n" +
            "           + (fbm5(p * 0.20 + vec2(uTime * 0.25, uTime * 0.12)) - 0.5) * 0.10;\n" +
            "  float hx = wave(p + vec2(e, 0.0), vec2(1.0, 0.25), 0.075 * wind, 0.42, 1.15)\n" +
            "           + wave(p + vec2(e, 0.0), vec2(-0.6, 1.0), 0.048 * wind, 0.78, 1.6)\n" +
            "           + wave(p + vec2(e, 0.0), vec2(0.3, -0.9), 0.026 * wind, 1.7, 2.3)\n" +
            "           + (fbm5((p + vec2(e, 0.0)) * 0.20 + vec2(uTime * 0.25, uTime * 0.12)) - 0.5) * 0.10;\n" +
            "  float hz = wave(p + vec2(0.0, e), vec2(1.0, 0.25), 0.075 * wind, 0.42, 1.15)\n" +
            "           + wave(p + vec2(0.0, e), vec2(-0.6, 1.0), 0.048 * wind, 0.78, 1.6)\n" +
            "           + wave(p + vec2(0.0, e), vec2(0.3, -0.9), 0.026 * wind, 1.7, 2.3)\n" +
            "           + (fbm5((p + vec2(0.0, e)) * 0.20 + vec2(uTime * 0.25, uTime * 0.12)) - 0.5) * 0.10;\n" +
            "  vec3 N = normalize(vec3(-(hx - h0) / e, 1.0, -(hz - h0) / e));\n" +
            "  // تفاصيل عالية التردد\n" +
            "  float rip = fbm5(p * 1.7 + vec2(uTime * 0.9, -uTime * 0.5));\n" +
            "  N = normalize(N + vec3((rip - 0.5) * 0.24, 0.0, (fbm5(p * 1.9 - uTime * 0.3) - 0.5) * 0.24));\n" +
            "\n" +
            "  // عمق الماء من خريطة الشاطئ\n" +
            "  vec2 suv = (vW.xz / (2.0 * uShoreHalf)) + 0.5;\n" +
            "  float gh = texture(uShore, clamp(suv, 0.0, 1.0)).r * 70.0 - 24.0;\n" +
            "  float depthW = clamp(-gh, 0.0, 30.0);\n" +
            "\n" +
            "  vec3 L = normalize(uSun);\n" +
            "  float ndv = max(dot(N, V), 0.0);\n" +
            "  float fres = 0.02 + 0.98 * pow(1.0 - ndv, 5.0);\n" +
            "  vec3 R = reflect(-V, N);\n" +
            "  R.y = abs(R.y) + 0.02;\n" +
            "  vec3 refl = iblSpec(R, 0.06 + uWet * 0.0);\n" +
            "  vec3 deep = srgb(uDeepC), shallow = srgb(uShallowC);\n" +
            "  vec3 body = mix(deep, shallow, smoothstep(9.0, 0.4, depthW));\n" +
            "  body *= (uSunC * max(dot(N, L), 0.0) * 0.35 + uSkyC * 0.8);\n" +
            "  vec3 col = mix(body, refl * 1.25, clamp(fres * 1.15, 0.0, 0.92));\n" +
            "  // لمعان الشمس (glitter)\n" +
            "  vec3 H = normalize(L + V);\n" +
            "  float spec = pow(max(dot(N, H), 0.0), 820.0) * 7.0;\n" +
            "  spec += pow(max(dot(N, H), 0.0), 60.0) * 0.20;\n" +
            "  col += uSunC * spec * max(dot(N, L), 0.0);\n" +
            "  // زبد الشاطئ\n" +
            "  float foamBand = smoothstep(1.2, -0.25, gh) * smoothstep(-2.8, -0.15, gh);\n" +
            "  float foamN = fbm5(p * 2.6 + vec2(uTime * 0.6, -uTime * 0.4));\n" +
            "  col = mix(col, vec3(0.92, 0.95, 0.96) * (uSunC * 0.45 + uSkyC * 1.2), clamp(foamBand * (0.45 + 0.9 * foamN), 0.0, 1.0));\n" +
            "  col = mix(col, hazeCol(vW) + col * 0.35, clamp(length(hazeCol(vW)) / max(length(uHazeC), 1e-4), 0.0, 0.95));\n" +
            "  og = vec4(N * 0.5 + 0.5, (4.0 + clamp(0.10 + uWet * 0.05, 0.0, 0.999)) / 5.0);\n" +
            "  oc = vec4(col, 1.0);\n" +
            "}\n";

    static final String VS_SKID = "#version 300 es\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec2 aUV;\n" +
            "layout(location = 2) in float aA;\n" +
            "uniform mat4 uProj, uView;\n" +
            "out vec2 vUV; out float vA;\n" +
            "void main() {\n" +
            "  vUV = aUV; vA = aA;\n" +
            "  gl_Position = uProj * uView * vec4(aPos, 1.0);\n" +
            "}\n";

    static final String FS_SKID = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV; in float vA;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  float across = abs(vUV.y * 2.0 - 1.0);\n" +
            "  float edge = smoothstep(1.0, 0.35, across);\n" +
            "  float grain = 0.82 + 0.18 * vn(vUV * vec2(140.0, 24.0));\n" +
            "  float a = vA * edge * grain;\n" +
            "  if (a < 0.01) discard;\n" +
            "  vec3 c = vec3(0.045, 0.043, 0.040) * (0.9 + 0.2 * grain);\n" +
            "  oc = vec4(c, a);\n" +
            "}\n";

    static final String VS_SOFT = "#version 300 es\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec2 aUV;\n" +
            "layout(location = 2) in vec4 aCol;\n" +
            "uniform mat4 uProj, uView;\n" +
            "out vec2 vUV; out vec4 vCol; out vec3 vW;\n" +
            "void main() {\n" +
            "  vUV = aUV; vCol = aCol; vW = aPos;\n" +
            "  gl_Position = uProj * uView * vec4(aPos, 1.0);\n" +
            "}\n";

    static final String FS_SOFT = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV; in vec4 vCol; in vec3 vW;\n" +
            "uniform float uSoft;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  vec2 d = vUV * 2.0 - 1.0;\n" +
            "  float r2 = dot(d, d);\n" +
            "  if (r2 > 1.0) discard;\n" +
            "  float mask = pow(1.0 - r2, mix(2.2, 3.4, uSoft));\n" +
            "  // تفتيت الحواف بضجيج لتبدو سحابة لا قرصاً\n" +
            "  mask *= 0.72 + 0.55 * fbm5(vUV * 4.0 + vW.xz * 0.6 - uTime * 0.15);\n" +
            "  float a = clamp(vCol.a * mask, 0.0, 1.0);\n" +
            "  if (a < 0.004) discard;\n" +
            "  vec3 c = vCol.rgb * (uSunC * 0.22 + uSkyC * 0.9 + iblDiff(vec3(0.0, 1.0, 0.0)) * 0.35);\n" +
            "  c = applyHaze(c, vW);\n" +
            "  oc = vec4(c, a);\n" +
            "}\n";

    static final String VS_RAIN = "#version 300 es\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec2 aUV;\n" +
            "layout(location = 2) in vec4 aCol;\n" +
            "uniform mat4 uProj, uView;\n" +
            "uniform vec3 uWind;\n" +
            "out vec2 vUV; out vec4 vCol; out vec3 vW;\n" +
            "void main() {\n" +
            "  vUV = aUV; vCol = aCol; vW = aPos;\n" +
            "  gl_Position = uProj * uView * vec4(aPos + uWind * aUV.y * 0.04, 1.0);\n" +
            "}\n";

    static final String FS_RAIN = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV; in vec4 vCol; in vec3 vW;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  float x = abs(vUV.x * 2.0 - 1.0);\n" +
            "  float taper = 1.0 - abs(vUV.y * 2.0 - 1.0);\n" +
            "  float a = vCol.a * smoothstep(1.0, 0.0, x) * smoothstep(0.0, 0.35, taper);\n" +
            "  if (a < 0.01) discard;\n" +
            "  vec3 c = vec3(0.72, 0.78, 0.86) * (uSunC * 0.10 + uSkyC * 1.5);\n" +
            "  oc = vec4(c, a);\n" +
            "}\n";

    static final String VS_VEG = "#version 300 es\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec2 aUV;\n" +
            "layout(location = 2) in float aTint;\n" +
            "uniform mat4 uProj, uView;\n" +
            "uniform vec3 uCam;   // كان مستخدماً في vN بدون تعريف → فشل ترجمة برنامج النباتات بالكامل\n" +
            "out vec2 vUV; out float vTint; out vec3 vW; out vec3 vN;\n" +
            "void main() {\n" +
            "  vW = aPos; vUV = aUV; vTint = aTint;\n" +
            "  vN = normalize(vec3(aPos.x - uCam.x, 0.15, aPos.z - uCam.z));\n" +
            "  gl_Position = uProj * uView * vec4(aPos, 1.0);\n" +
            "}\n";

    static final String FS_VEG = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV; in float vTint; in vec3 vW; in vec3 vN;\n" +
            "uniform sampler2D uTex;\n" +
            "layout(location = 0) out vec4 oc;\n" +
            "layout(location = 1) out vec4 og;\n" +
            "void main() {\n" +
            "  vec4 t = texture(uTex, vUV);\n" +
            "  if (t.a < 0.42) discard;\n" +
            "  vec3 V = normalize(uCam - vW);\n" +
            "  vec3 N = normalize(vN); if (dot(N, V) < 0.0) N = -N;\n" +
            "  N = normalize(mix(N, vec3(0.0, 1.0, 0.0), 0.55));\n" +
            "  vec3 L = normalize(uSun);\n" +
            "  float ndl = max(dot(N, L), 0.0);\n" +
            "  float sh = sunShadow(vW, N);\n" +
            "  float sway = sin(uTime * 1.7 + vW.x * 0.35 + vW.z * 0.21) * 0.5 + 0.5;\n" +
            "  vec3 alb = srgb(t.rgb) * vTint * (0.92 + 0.16 * sway);\n" +
            "  vec3 col = alb * (uSunC * (0.35 + 0.65 * ndl) * sh + uSkyC * 1.05 * mix(0.5, 1.0, sh));\n" +
            "  col += alb * iblDiff(N) * 0.25;\n" +
            "  // ضوء خلفي يخترق أوراق النبات عند الشمس المنخفضة (translucency)\n" +
            "  float back = pow(max(dot(-V, L), 0.0), 2.5);\n" +
            "  col += alb * uSunC * back * 0.55 * sh;\n" +
            "  col = applyHaze(col, vW);\n" +
            "  og = vec4(N * 0.5 + 0.5, 4.9 / 5.0);\n" +
            "  oc = vec4(col, 1.0);\n" +
            "}\n";

    static final String VS_BIRD = "#version 300 es\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec3 aNrm;\n" +
            "layout(location = 2) in vec3 aCol;\n" +
            "uniform mat4 uProj, uView, uModel;\n" +
            "uniform mat3 uNrmM;\n" +
            "out vec3 vN; out vec3 vW; out vec3 vCol;\n" +
            "void main() {\n" +
            "  vec4 w = uModel * vec4(aPos, 1.0);\n" +
            "  vW = w.xyz; vN = uNrmM * aNrm; vCol = aCol;\n" +
            "  gl_Position = uProj * uView * w;\n" +
            "}\n";

    static final String FS_BIRD = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec3 vN; in vec3 vW; in vec3 vCol;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  vec3 N = normalize(vN);\n" +
            "  vec3 V = normalize(uCam - vW);\n" +
            "  if (dot(N, V) < 0.0) N = -N;\n" +
            "  vec3 L = normalize(uSun);\n" +
            "  float ndl = max(dot(N, L), 0.0);\n" +
            "  // ريش: شفافية رقيقة عند الأطراف + ضوء خلفي\n" +
            "  vec3 col = vCol * (uSunC * (0.30 + 0.70 * ndl) * 0.6 + uSkyC * 1.1);\n" +
            "  float back = pow(max(dot(-V, L), 0.0), 2.0);\n" +
            "  col += vCol * uSunC * back * 0.5;\n" +
            "  col = applyHaze(col, vW);\n" +
            "  oc = vec4(col, 1.0);\n" +
            "}\n";

    static final String VS_CUBE = "#version 300 es\n" +
            "uniform vec2 uTexel;\n" +
            "out vec2 vUV;\n" +
            "void main() {\n" +
            "  vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);\n" +
            "  vUV = p;\n" +
            "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n" +
            "}\n";

    static final String FS_CUBE = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uSkyTex;\n" +
            "uniform int uFace;\n" +
            "uniform float uRough;\n" +
            "uniform float uGain;\n" +
            "out vec4 oc;\n" +
            "vec3 dirForFace(int f, vec2 uv) {\n" +
            "  if (f == 0) return vec3(1.0, -uv.y, -uv.x);\n" +
            "  if (f == 1) return vec3(-1.0, -uv.y, uv.x);\n" +
            "  if (f == 2) return vec3(uv.x, 1.0, uv.y);\n" +
            "  if (f == 3) return vec3(uv.x, -1.0, -uv.y);\n" +
            "  if (f == 4) return vec3(uv.x, -uv.y, 1.0);\n" +
            "  return vec3(-uv.x, -uv.y, -1.0);\n" +
            "}\n" +
            "void main() {\n" +
            "  vec2 uv = vUV * 2.0 - 1.0;\n" +
            "  vec3 d = normalize(dirForFace(uFace, uv));\n" +
            "  if (uRough < 0.001) {\n" +
            "    oc = vec4(srgb(texture(uSkyTex, skyUV(d)).rgb) * uGain, 1.0);\n" +
            "  } else {\n" +
            "    // تنعيم مسبق تقريبي: متوسط مخروطي حول الاتجاه (استيراد GGX مبسّط)\n" +
            "    vec3 sum = vec3(0.0);\n" +
            "    float wsum = 0.0;\n" +
            "    float spread = 0.06 + uRough * 0.85;\n" +
            "    vec3 t = normalize(abs(d.y) < 0.9 ? cross(vec3(0.0, 1.0, 0.0), d) : cross(vec3(1.0, 0.0, 0.0), d));\n" +
            "    vec3 b = cross(d, t);\n" +
            "    for (int i = 0; i < 24; i++) {\n" +
            "      float fi = float(i);\n" +
            "      float a = fi * 2.39996;\n" +
            "      float r = sqrt((fi + 0.5) / 24.0) * spread;\n" +
            "      vec3 dd = normalize(d + t * cos(a) * r + b * sin(a) * r);\n" +
            "      sum += srgb(texture(uSkyTex, skyUV(dd)).rgb);\n" +
            "      wsum += 1.0;\n" +
            "    }\n" +
            "    oc = vec4(sum / wsum * uGain, 1.0);\n" +
            "  }\n" +
            "}\n";

    static final String VS_POST = "#version 300 es\n" +
            "uniform vec2 uTexel;\n" +
            "out vec2 vUV;\n" +
            "void main() {\n" +
            "  vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);\n" +
            "  vUV = p;\n" +
            "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n" +
            "}\n";

    static final String FS_LUM = "#version 300 es\n" +
            "/* رأس إلزامي لشيدرات ما بعد المعالجة.\n" +
            "   GLSL ES 3.0 يوجب تحديد دقة الفاصلة العائمة في الشيدر المجزّأ؛ غيابه كان\n" +
            "   يمنع ترجمة FS_COPY/FS_FXAA/FS_BLUR/FS_BRIGHT/FS_LUM/FS_COMBINE على أي تعريف صارم. */\n" +
            "precision highp float;\n" +
            "precision highp int;\n" +
            "precision highp sampler2D;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "float hash21(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "vec3 aces(vec3 x){ return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform vec2 uTexel;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  vec3 c = vec3(0.0);\n" +
            "  c += texture(uTex, vUV + uTexel * vec2(-1, -1)).rgb;\n" +
            "  c += texture(uTex, vUV + uTexel * vec2(1, -1)).rgb;\n" +
            "  c += texture(uTex, vUV + uTexel * vec2(-1, 1)).rgb;\n" +
            "  c += texture(uTex, vUV + uTexel * vec2(1, 1)).rgb;\n" +
            "  c *= 0.25;\n" +
            "  float l = dot(c, vec3(0.2126, 0.7152, 0.0722));\n" +
            "  oc = vec4(l, l, l, 1.0);\n" +
            "}\n";

    static final String FS_ADAPT = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uLum;     // 64×64\n" +
            "uniform sampler2D uPrev;    // 1×1 الإضاءة السابقة\n" +
            "uniform float uDt;\n" +
            "uniform float uKey;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  float sum = 0.0;\n" +
            "  for (int y = 0; y < 8; y++) {\n" +
            "    for (int x = 0; x < 8; x++) {\n" +
            "      vec2 uv = (vec2(float(x), float(y)) + 0.5) / 8.0;\n" +
            "      sum += log(max(texture(uLum, uv).r, 0.0008));\n" +
            "    }\n" +
            "  }\n" +
            "  float avgL = exp(sum / 64.0);\n" +
            "  // مفتاح ACE: الهدف رمادي متوسط ≈ 0.18 في الفضاء الخطي.\n" +
            "  // قبل الإصلاح كان uKey=1.05 و avgL≈0.2 ⇒ target≈5.2 ⇒ الصورة مضروبة 5× (بياض كامل).\n" +
            "  float target = uKey / max(avgL, 0.0008);\n" +
            "  float prev = texture(uPrev, vec2(0.5)).r;\n" +
            "  if (prev < 0.0001) prev = target;\n" +
            "  float k = 1.0 - exp(-uDt * (target < prev ? 2.2 : 1.1));\n" +
            "  float e = mix(prev, target, k);\n" +
            "  oc = vec4(clamp(e, 0.35, 3.0));   // نطاق مغلق: لا أبيض محروق ولا ظلام دامس\n" +
            "}\n";

    static final String FS_SSAO = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uDepth;\n" +
            "uniform sampler2D uGBuf;\n" +
            "uniform mat4 uInvProj;\n" +
            "uniform mat4 uProj;\n" +
            "uniform vec2 uTexel;\n" +
            "uniform float uRadius;\n" +
            "out vec4 oc;\n" +
            "\n" +
            "vec3 viewPos(vec2 uv, float d) {\n" +
            "  vec4 p = vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);\n" +
            "  vec4 v = uInvProj * p;\n" +
            "  return v.xyz / v.w;\n" +
            "}\n" +
            "void main() {\n" +
            "  float d = texture(uDepth, vUV).r;\n" +
            "  if (d >= 0.9999) { oc = vec4(1.0); return; }\n" +
            "  vec3 P = viewPos(vUV, d);\n" +
            "  vec4 g = texture(uGBuf, vUV);\n" +
            "  vec3 N = normalize(g.xyz * 2.0 - 1.0);\n" +
            "  float ang = hash21(vUV * 412.0 + uTime) * 6.2831853;\n" +
            "  vec3 rnd = vec3(cos(ang), sin(ang), 0.55);\n" +
            "  float radius = uRadius;\n" +
            "  float occ = 0.0;\n" +
            "  for (int i = 0; i < 12; i++) {\n" +
            "    float fi = float(i);\n" +
            "    float a = fi * 2.39996 + ang;\n" +
            "    float rad = radius * (0.15 + 0.85 * sqrt((fi + 0.5) / 12.0));\n" +
            "    float z = 0.25 + 0.75 * (fi / 12.0);\n" +
            "    vec3 dir = normalize(vec3(cos(a), sin(a), z));\n" +
            "    vec3 sp = P + dir * rad;\n" +
            "    vec4 cp = uProj * vec4(sp, 1.0);\n" +
            "    vec2 suv = (cp.xy / cp.w) * 0.5 + 0.5;\n" +
            "    if (suv.x < 0.0 || suv.x > 1.0 || suv.y < 0.0 || suv.y > 1.0) continue;\n" +
            "    float sd = texture(uDepth, suv).r;\n" +
            "    vec3 spv = viewPos(suv, sd);\n" +
            "    float rangeOK = smoothstep(0.0, 1.0, radius / max(abs(spv.z - P.z), 0.0001));\n" +
            "    occ += (spv.z > sp.z + 0.03) ? rangeOK : 0.0;\n" +
            "    occ += 0.0;\n" +
            "  }\n" +
            "  float ao = clamp(1.0 - occ / 12.0 * 1.55, 0.0, 1.0);\n" +
            "  oc = vec4(ao, ao, ao, 1.0);\n" +
            "}\n";

    static final String FS_SSR = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uColor;\n" +
            "uniform sampler2D uDepth;\n" +
            "uniform sampler2D uGBuf;\n" +
            "uniform mat4 uProj;\n" +
            "uniform mat4 uInvProj;\n" +
            "uniform vec2 uTexel;\n" +
            "uniform float uMaxDist;\n" +
            "out vec4 oc;\n" +
            "\n" +
            "vec3 viewPos(vec2 uv, float d) {\n" +
            "  vec4 p = vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);\n" +
            "  vec4 v = uInvProj * p;\n" +
            "  return v.xyz / v.w;\n" +
            "}\n" +
            "void main() {\n" +
            "  float d = texture(uDepth, vUV).r;\n" +
            "  if (d >= 0.9999) { oc = vec4(0.0); return; }\n" +
            "  vec4 g = texture(uGBuf, vUV);\n" +
            "  vec3 N = normalize(g.xyz * 2.0 - 1.0);\n" +
            "  float packv = g.a * 5.0;\n" +
            "  float matID = floor(packv);\n" +
            "  float rgh = fract(packv);\n" +
            "  // فقط المواد العاكسة: ماء (4)، أسفلت (1)، طلاء (0)\n" +
            "  if (!(matID > 3.5 || matID < 1.5)) { oc = vec4(0.0); return; }\n" +
            "  vec3 P = viewPos(vUV, d);\n" +
            "  vec3 V = normalize(P);\n" +
            "  vec3 R = refract(-V, N, 0.75);\n" +
            "  if (length(R) < 0.001) R = reflect(-V, N);\n" +
            "  R = normalize(mix(R, reflect(-V, N), 0.65));\n" +
            "  float stepLen = uMaxDist / 18.0;\n" +
            "  vec3 pos = P + N * 0.05;\n" +
            "  float hit = 0.0;\n" +
            "  vec2 hitUV = vec2(0.0);\n" +
            "  for (int i = 0; i < 18; i++) {\n" +
            "    pos += R * stepLen;\n" +
            "    vec4 cp = uProj * vec4(pos, 1.0);\n" +
            "    if (cp.w <= 0.0) break;\n" +
            "    vec2 suv = (cp.xy / cp.w) * 0.5 + 0.5;\n" +
            "    if (suv.x < 0.0 || suv.x > 1.0 || suv.y < 0.0 || suv.y > 1.0) break;\n" +
            "    float sd = texture(uDepth, suv).r;\n" +
            "    vec3 spv = viewPos(suv, sd);\n" +
            "    if (spv.z > pos.z + 0.02 && spv.z < pos.z + 1.4) { hit = 1.0; hitUV = suv; break; }\n" +
            "  }\n" +
            "  if (hit < 0.5) { oc = vec4(0.0); return; }\n" +
            "  vec3 refl = texture(uColor, hitUV).rgb;\n" +
            "  vec2 edge = smoothstep(0.0, 0.12, hitUV) * smoothstep(1.0, 0.88, hitUV);\n" +
            "  float fade = clamp(1.0 - length(P) / 260.0, 0.0, 1.0);\n" +
            "  float conf = edge.x * edge.y * fade * (1.0 - rgh) * (matID > 3.5 ? 1.0 : 0.55);\n" +
            "  oc = vec4(refl, clamp(conf, 0.0, 1.0));\n" +
            "}\n";

    static final String FS_COMBINE = "#version 300 es\n" +
            "/* رأس إلزامي لشيدرات ما بعد المعالجة.\n" +
            "   GLSL ES 3.0 يوجب تحديد دقة الفاصلة العائمة في الشيدر المجزّأ؛ غيابه كان\n" +
            "   يمنع ترجمة FS_COPY/FS_FXAA/FS_BLUR/FS_BRIGHT/FS_LUM/FS_COMBINE على أي تعريف صارم. */\n" +
            "precision highp float;\n" +
            "precision highp int;\n" +
            "precision highp sampler2D;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "float hash21(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "vec3 aces(vec3 x){ return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uColor;\n" +
            "uniform sampler2D uAO;\n" +
            "uniform sampler2D uSSR;\n" +
            "uniform float uAOStrength;\n" +
            "uniform float uSSRStrength;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  vec3 c = texture(uColor, vUV).rgb;\n" +
            "  float ao = texture(uAO, vUV).r;\n" +
            "  ao = mix(1.0, ao, uAOStrength);\n" +
            "  vec4 s = texture(uSSR, vUV);\n" +
            "  // ‏SSR يضاف فوق الانعكاس البيئي بنسبة الثقة\n" +
            "  c = c * ao + s.rgb * s.a * uSSRStrength;\n" +
            "  oc = vec4(c, 1.0);\n" +
            "}\n";

    static final String FS_TAA = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uCur;\n" +
            "uniform sampler2D uHist;\n" +
            "uniform sampler2D uDepth;\n" +
            "uniform mat4 uInvVP;\n" +
            "uniform mat4 uPrevVP;\n" +
            "uniform vec2 uJitter;\n" +
            "uniform float uBlend;\n" +
            "uniform float uReset;\n" +
            "out vec4 oc;\n" +
            "\n" +
            "vec3 reproject(vec2 uv) {\n" +
            "  float d = texture(uDepth, uv).r;\n" +
            "  vec4 p = vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);\n" +
            "  vec4 w = uInvVP * p;\n" +
            "  w /= w.w;\n" +
            "  vec4 pc = uPrevVP * w;\n" +
            "  return vec3((pc.xy / max(pc.w, 0.0001)) * 0.5 + 0.5, clamp(pc.w, 0.0, 1.0));\n" +
            "}\n" +
            "void main() {\n" +
            "  vec3 cur = texture(uCur, vUV).rgb;\n" +
            "  if (uReset > 0.5) { oc = vec4(cur, 1.0); return; }\n" +
            "  vec3 pr = reproject(vUV);\n" +
            "  if (pr.x < 0.0 || pr.x > 1.0 || pr.y < 0.0 || pr.y > 1.0) { oc = vec4(cur, 1.0); return; }\n" +
            "  vec3 hist = texture(uHist, pr.xy).rgb;\n" +
            "  // حدّ الجوار لمنع الظلال الشبحية\n" +
            "  vec3 mn = cur, mx = cur;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      vec3 s = texture(uCur, vUV + vec2(x, y) * 0.0012).rgb;\n" +
            "      mn = min(mn, s); mx = max(mx, s);\n" +
            "    }\n" +
            "  }\n" +
            "  hist = clamp(hist, mn - 0.02, mx + 0.02);\n" +
            "  // وزن أقل عند الحركة السريعة\n" +
            "  float vel = length((pr.xy - vUV) * vec2(1280.0, 720.0));\n" +
            "  float w = clamp(uBlend / (1.0 + vel * 0.06), 0.05, 0.92);\n" +
            "  oc = vec4(mix(cur, hist, w), 1.0);\n" +
            "}\n";

    static final String FS_GOD = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uDepth;\n" +
            "uniform sampler2D uColor;\n" +
            "uniform vec3 uSunScreen;   // xy = موضع الشمس (0..1)، z = الشدة\n" +
            "uniform vec2 uTexel;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  vec2 dir = (uSunScreen.xy - vUV) / 26.0;\n" +
            "  vec2 uv = vUV;\n" +
            "  vec3 sum = vec3(0.0);\n" +
            "  float wsum = 0.0;\n" +
            "  for (int i = 0; i < 26; i++) {\n" +
            "    uv += dir;\n" +
            "    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) break;\n" +
            "    float d = texture(uDepth, uv).r;\n" +
            "    // السماء فقط تُنتج أشعة\n" +
            "    float isSky = smoothstep(0.9993, 1.0, d);\n" +
            "    vec3 c = texture(uColor, uv).rgb;\n" +
            "    float w = isSky * (0.35 + 0.65 * pow(1.0 - float(i) / 26.0, 1.6));\n" +
            "    sum += min(c, vec3(6.0)) * w;\n" +
            "    wsum += w;\n" +
            "  }\n" +
            "  vec3 shafts = wsum > 0.001 ? sum / wsum : vec3(0.0);\n" +
            "  oc = vec4(shafts * uSunScreen.z, 1.0);\n" +
            "}\n";

    static final String FS_BRIGHT = "#version 300 es\n" +
            "/* رأس إلزامي لشيدرات ما بعد المعالجة.\n" +
            "   GLSL ES 3.0 يوجب تحديد دقة الفاصلة العائمة في الشيدر المجزّأ؛ غيابه كان\n" +
            "   يمنع ترجمة FS_COPY/FS_FXAA/FS_BLUR/FS_BRIGHT/FS_LUM/FS_COMBINE على أي تعريف صارم. */\n" +
            "precision highp float;\n" +
            "precision highp int;\n" +
            "precision highp sampler2D;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "float hash21(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "vec3 aces(vec3 x){ return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform float uThresh;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  vec3 c = texture(uTex, vUV).rgb;\n" +
            "  float l = dot(c, vec3(0.2126, 0.7152, 0.0722));\n" +
            "  float w = smoothstep(uThresh, uThresh * 2.2, l);\n" +
            "  oc = vec4(c * w, 1.0);\n" +
            "}\n";

    static final String FS_COPY = "#version 300 es\n" +
            "/* رأس إلزامي لشيدرات ما بعد المعالجة.\n" +
            "   GLSL ES 3.0 يوجب تحديد دقة الفاصلة العائمة في الشيدر المجزّأ؛ غيابه كان\n" +
            "   يمنع ترجمة FS_COPY/FS_FXAA/FS_BLUR/FS_BRIGHT/FS_LUM/FS_COMBINE على أي تعريف صارم. */\n" +
            "precision highp float;\n" +
            "precision highp int;\n" +
            "precision highp sampler2D;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "float hash21(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "vec3 aces(vec3 x){ return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uTex;\n" +
            "out vec4 oc;\n" +
            "void main() { oc = vec4(texture(uTex, vUV).rgb, 1.0); }\n";

    static final String FS_EMPTY = "#version 300 es\n" +
            "/* رأس إلزامي لشيدرات ما بعد المعالجة.\n" +
            "   GLSL ES 3.0 يوجب تحديد دقة الفاصلة العائمة في الشيدر المجزّأ؛ غيابه كان\n" +
            "   يمنع ترجمة FS_COPY/FS_FXAA/FS_BLUR/FS_BRIGHT/FS_LUM/FS_COMBINE على أي تعريف صارم. */\n" +
            "precision highp float;\n" +
            "precision highp int;\n" +
            "precision highp sampler2D;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "float hash21(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "vec3 aces(vec3 x){ return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "precision mediump float;\n" +
            "out vec4 oc;\n" +
            "void main() { oc = vec4(1.0); }\n";

    static final String FS_BLUR = "#version 300 es\n" +
            "/* رأس إلزامي لشيدرات ما بعد المعالجة.\n" +
            "   GLSL ES 3.0 يوجب تحديد دقة الفاصلة العائمة في الشيدر المجزّأ؛ غيابه كان\n" +
            "   يمنع ترجمة FS_COPY/FS_FXAA/FS_BLUR/FS_BRIGHT/FS_LUM/FS_COMBINE على أي تعريف صارم. */\n" +
            "precision highp float;\n" +
            "precision highp int;\n" +
            "precision highp sampler2D;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "float hash21(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "vec3 aces(vec3 x){ return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform vec2 uDir;\n" +
            "out vec4 oc;\n" +
            "void main() {\n" +
            "  vec3 sum = texture(uTex, vUV).rgb * 0.227;\n" +
            "  sum += (texture(uTex, vUV + uDir * 1.3846).rgb + texture(uTex, vUV - uDir * 1.3846).rgb) * 0.316;\n" +
            "  sum += (texture(uTex, vUV + uDir * 3.2308).rgb + texture(uTex, vUV - uDir * 3.2308).rgb) * 0.070;\n" +
            "  oc = vec4(sum, 1.0);\n" +
            "}\n";

    static final String FS_FINAL = "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DArray;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "// ===== النظام المشترك: سماء/ضباب + ظلال متعددة الطبقات + IBL =====\n" +
            "uniform vec3 uSun;        // اتجاه الشمس (وحدة)\n" +
            "uniform vec3 uSunC;       // لون الشمس × الشدة\n" +
            "uniform vec3 uSkyC;       // إضاءة السماء المحيطة\n" +
            "uniform vec3 uHazeC;      // لون الضباب الدافئ\n" +
            "uniform vec3 uCam;\n" +
            "uniform float uFogD;\n" +
            "uniform float uTime;\n" +
            "uniform float uNight;     // 0 = نهار، 1 = ليل\n" +
            "uniform float uWet;       // 0 = جاف، 1 = مطر\n" +
            "uniform float uSand;      // شدة العاصفة الرملية 0..1\n" +
            "uniform float uBakeK;     // وزن الإضاءة المخبوزة (يقلّ ليلاً)\n" +
            "uniform mat4 uLightVP[3];\n" +
            "uniform vec4 uCascadeSplit;      // x,y,z = نهاية كل طبقة (م)، w = العدد\n" +
            "uniform sampler2DArray uShadow;\n" +
            "uniform samplerCube uIBL;\n" +
            "\n" +
            "const float PI = 3.14159265359;\n" +
            "\n" +
            "float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "float vn(vec2 p) {\n" +
            "  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n" +
            "  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));\n" +
            "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
            "}\n" +
            "float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }\n" +
            "vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }\n" +
            "vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }\n" +
            "\n" +
            "vec3 hazeCol(vec3 wp) {\n" +
            "  vec3 vr = normalize(wp - uCam);\n" +
            "  float d = length(uCam - wp);\n" +
            "  float f = 1.0 - exp(-pow(d * uFogD, 1.9));\n" +
            "  float fwd = max(dot(vr, normalize(uSun)), 0.0);\n" +
            "  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);\n" +
            "  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp) {\n" +
            "  vec3 h = hazeCol(wp);\n" +
            "  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);\n" +
            "  return col * (1.0 - k) + h;\n" +
            "}\n" +
            "\n" +
            "// ===== ظلال متعددة الطبقات (3 cascades) =====\n" +
            "float pcfShadow(vec3 wp, vec3 N, float layer) {\n" +
            "  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);\n" +
            "  vec3 sc = sp.xyz / sp.w;\n" +
            "  sc = sc * 0.5 + 0.5;\n" +
            "  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;\n" +
            "  float ndl = max(dot(N, normalize(uSun)), 0.0);\n" +
            "  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);\n" +
            "  float sum = 0.0;\n" +
            "  float texel = 1.0 / 1024.0;\n" +
            "  for (int y = -1; y <= 1; y++) {\n" +
            "    for (int x = -1; x <= 1; x++) {\n" +
            "      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;\n" +
            "      sum += (sc.z - bias > d) ? 0.0 : 1.0;\n" +
            "    }\n" +
            "  }\n" +
            "  return sum / 9.0;\n" +
            "}\n" +
            "/** 1 = مضاء بالكامل، 0 = في الظل. يختار الطبقة حسب المسافة. */\n" +
            "float sunShadow(vec3 wp, vec3 N) {\n" +
            "  if (uCascadeSplit.w < 0.5) return 1.0;   // الظلال معطّلة على هذا الجهاز\n" +
            "  float d = length(wp - uCam);\n" +
            "  float layer = 0.0;\n" +
            "  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;\n" +
            "  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;\n" +
            "  float s = pcfShadow(wp, N, layer);\n" +
            "  // تنعيم الانتقال بين الطبقات\n" +
            "  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);\n" +
            "  if (layer < 1.5 && bandD > 1.0) {\n" +
            "    float f = smoothstep(bandD * 0.82, bandD, d);\n" +
            "    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {\n" +
            "      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);\n" +
            "    }\n" +
            "  }\n" +
            "  return mix(1.0, s, 0.94);\n" +
            "}\n" +
            "\n" +
            "// ===== إضاءة بيئية مُصفّاة مسبقاً من الـHDRI =====\n" +
            "vec3 iblSpec(vec3 R, float rough) {\n" +
            "  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;\n" +
            "}\n" +
            "vec3 iblDiff(vec3 N) {\n" +
            "  // أعلى مستويات الخريطة = إشعاع منتشر تقريبي\n" +
            "  return textureLod(uIBL, N, 7.0).rgb;\n" +
            "}\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uColor;\n" +
            "uniform sampler2D uBloom;\n" +
            "uniform sampler2D uGod;\n" +
            "uniform sampler2D uExposure;    // 1×1\n" +
            "uniform sampler2D uDepth;\n" +
            "uniform sampler3D uLUT;         // 3D 16³\n" +
            "uniform vec2 uTexel;\n" +
            "uniform mat4 uProj;\n" +
            "uniform vec3 uSunScreen;       // xy موضع، z شدة\n" +
            "uniform vec4 uParams;          // x=bloom, y=god, z=defocus dist, w=CA\n" +
            "uniform vec4 uParams2;         // x=vignette, y=grain, z=sat, w=speedBlur\n" +
            "uniform vec4 uParams3;         // x=مسافة التركيز، y=مدى العمق، z=أقصى CoC\n" +
            "uniform mat4 uInvProj;\n" +
            "out vec4 oc;\n" +
            "\n" +
            "// عمق ميداني سينمائي: 8 نقاط على قرص\n" +
            "vec3 depthOfField(vec2 uv, float coc) {\n" +
            "  if (coc < 0.0015) return texture(uColor, uv).rgb;\n" +
            "  vec3 sum = texture(uColor, uv).rgb;\n" +
            "  float wsum = 1.0;\n" +
            "  float radius = coc * 14.0;\n" +
            "  for (int i = 0; i < 8; i++) {\n" +
            "    float a = float(i) * 0.7853982 + 0.4;\n" +
            "    vec2 o = vec2(cos(a), sin(a)) * radius * uTexel;\n" +
            "    sum += texture(uColor, uv + o).rgb;\n" +
            "    wsum += 1.0;\n" +
            "  }\n" +
            "  return sum / wsum;\n" +
            "}\n" +
            "void main() {\n" +
            "  // حماية التعريض: قيمة صفر أو غير منتهية تعني انهيار سلسلة القياس (شاشة سوداء/محروقة)\n" +
            "  float expoRaw = texture(uExposure, vec2(0.5)).r;\n" +
            "  float expo = (expoRaw > 0.001 && expoRaw < 1000.0) ? expoRaw : 1.0;\n" +
            "  expo = clamp(expo, 0.06, 14.0);\n" +
            "  float depth = texture(uDepth, vUV).r;\n" +
            "  // ‏CoC من عمق المشهد الحقيقي\n" +
            "  vec4 vp = uInvProj * vec4(vUV * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);\n" +
            "  float viewZ = vp.z / max(vp.w, 0.0001);\n" +
            "  float coc = clamp(abs(-viewZ - uParams3.x) / max(uParams3.y, 0.01), 0.0, 1.0) * uParams3.z;\n" +
            "\n" +
            "  // ضباب حركة شعاعي (سرعة)\n" +
            "  vec2 fromC = vUV - 0.5;\n" +
            "  vec3 col = vec3(0.0);\n" +
            "  float blurAmt = uParams2.w;\n" +
            "  if (blurAmt > 0.0005) {\n" +
            "    float wsum = 0.0;\n" +
            "    for (int i = 0; i < 6; i++) {\n" +
            "      float t = float(i) / 5.0;\n" +
            "      vec2 uv = vUV - fromC * blurAmt * t * (0.35 + 0.65 * depth);\n" +
            "      float w = 1.0 - t * 0.55;\n" +
            "      col += texture(uColor, uv).rgb * w;\n" +
            "      wsum += w;\n" +
            "    }\n" +
            "    col /= wsum;\n" +
            "  } else {\n" +
            "    col = depthOfField(vUV, coc);\n" +
            "  }\n" +
            "\n" +
            "  // انحراف لوني (chromatic aberration) حسب البعد عن المركز\n" +
            "  float ca = uParams.w * dot(fromC, fromC);\n" +
            "  if (ca > 0.0002) {\n" +
            "    col.r = mix(col.r, texture(uColor, vUV + fromC * ca).r, 0.65);\n" +
            "    col.b = mix(col.b, texture(uColor, vUV - fromC * ca).b, 0.65);\n" +
            "  }\n" +
            "\n" +
            "  // بلوم + أشعة الشمس الحجمية + هالة عدسة\n" +
            "  vec3 bloom = texture(uBloom, vUV).rgb;\n" +
            "  col += bloom * uParams.x;\n" +
            "  vec3 god = texture(uGod, vUV * 0.5).rgb;\n" +
            "  col += god * uParams.y;\n" +
            "  if (uSunScreen.z > 0.001) {\n" +
            "    vec2 sp = uSunScreen.xy;\n" +
            "    float d = length((vUV - sp) * vec2(1.0, 1.6));\n" +
            "    // أشباح العدسة\n" +
            "    for (int i = 0; i < 3; i++) {\n" +
            "      float k = 0.55 + float(i) * 0.55;\n" +
            "      vec2 gp = sp + (vec2(0.5) - sp) * (1.0 + k * 2.2) * 1.0;\n" +
            "      float gd = length((vUV - gp) * vec2(1.0, 1.7));\n" +
            "      float ring = smoothstep(0.048, 0.030, gd) * smoothstep(0.006, 0.020, gd);\n" +
            "      float ghost = (smoothstep(0.026, 0.0, gd) * 0.55 + ring * 0.45) * 0.020 * (1.0 - float(i) * 0.26);\n" +
            "      col += vec3(1.0, 0.72, 0.38) * ghost * uSunScreen.z * 2.4;\n" +
            "    }\n" +
            "    float halo = exp(-d * 6.5) * 0.16 + exp(-d * 22.0) * 0.35;\n" +
            "    col += vec3(1.0, 0.74, 0.42) * halo * uSunScreen.z;\n" +
            "  }\n" +
            "\n" +
            "  col *= expo;\n" +
            "  // سقف HDR قبل ACES: يمنع أي مصدر فائق السطوع من حرق نصف الشاشة\n" +
            "  col = min(col, vec3(24.0));\n" +
            "\n" +
            "  // ===== تدريج لوني عبر LUT ثلاثي الأبعاد (16³) =====\n" +
            "  vec3 c01 = clamp(aces(col), 0.0, 1.0);\n" +
            "  vec3 lut = texture(uLUT, c01).rgb;\n" +
            "  col = mix(c01, lut, 0.85);\n" +
            "\n" +
            "  // تشبّع\n" +
            "  float l = dot(col, vec3(0.2126, 0.7152, 0.0722));\n" +
            "  col = mix(vec3(l), col, uParams2.z);\n" +
            "  // فينييت\n" +
            "  float vig = 1.0 - uParams2.x * dot(fromC, fromC) * 1.35;\n" +
            "  col *= clamp(vig, 0.0, 1.0);\n" +
            "  // حبيبات فيلم\n" +
            "  float g = hash21(vUV * vec2(1920.0, 1080.0) + uTime * 60.0) - 0.5;\n" +
            "  col += g * uParams2.y;\n" +
            "  // تصحيح غاما\n" +
            "  col = pow(max(col, vec3(0.0)), vec3(1.0 / 2.2));\n" +
            "  oc = vec4(col, 1.0);\n" +
            "}\n";

    static final String FS_FXAA = "#version 300 es\n" +
            "/* رأس إلزامي لشيدرات ما بعد المعالجة.\n" +
            "   GLSL ES 3.0 يوجب تحديد دقة الفاصلة العائمة في الشيدر المجزّأ؛ غيابه كان\n" +
            "   يمنع ترجمة FS_COPY/FS_FXAA/FS_BLUR/FS_BRIGHT/FS_LUM/FS_COMBINE على أي تعريف صارم. */\n" +
            "precision highp float;\n" +
            "precision highp int;\n" +
            "precision highp sampler2D;\n" +
            "precision highp sampler3D;\n" +
            "precision highp samplerCube;\n" +
            "float hash21(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n" +
            "vec3 aces(vec3 x){ return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform vec2 uTexel;\n" +
            "out vec4 oc;\n" +
            "float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }\n" +
            "void main() {\n" +
            "  vec3 rgbNW = texture(uTex, vUV + vec2(-1.0, -1.0) * uTexel).rgb;\n" +
            "  vec3 rgbNE = texture(uTex, vUV + vec2(1.0, -1.0) * uTexel).rgb;\n" +
            "  vec3 rgbSW = texture(uTex, vUV + vec2(-1.0, 1.0) * uTexel).rgb;\n" +
            "  vec3 rgbSE = texture(uTex, vUV + vec2(1.0, 1.0) * uTexel).rgb;\n" +
            "  vec3 rgbM = texture(uTex, vUV).rgb;\n" +
            "  float lNW = lum(rgbNW), lNE = lum(rgbNE), lSW = lum(rgbSW), lSE = lum(rgbSE), lM = lum(rgbM);\n" +
            "  float lMin = min(lM, min(min(lNW, lNE), min(lSW, lSE)));\n" +
            "  float lMax = max(lM, max(max(lNW, lNE), max(lSW, lSE)));\n" +
            "  float range = lMax - lMin;\n" +
            "  if (range < 0.055) { oc = vec4(rgbM, 1.0); return; }\n" +
            "  vec2 dir = vec2(-((lNW + lNE) - (lSW + lSE)), ((lNW + lSW) - (lNE + lSE)));\n" +
            "  float reduce = max((lNW + lNE + lSW + lSE) * 0.25 * 0.125, 1.0 / 128.0);\n" +
            "  float rcpMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + reduce);\n" +
            "  dir = clamp(dir * rcpMin, vec2(-8.0), vec2(8.0)) * uTexel;\n" +
            "  vec3 a = 0.5 * (texture(uTex, vUV + dir * (1.0 / 3.0 - 0.5)).rgb + texture(uTex, vUV + dir * (2.0 / 3.0 - 0.5)).rgb);\n" +
            "  vec3 b = a * 0.5 + 0.25 * (texture(uTex, vUV + dir * -0.5).rgb + texture(uTex, vUV + dir * 0.5).rgb);\n" +
            "  float lB = lum(b);\n" +
            "  oc = vec4((lB < lMin || lB > lMax) ? a : b, 1.0);\n" +
            "}\n";

    /** تصدير الشيدرات الحقيقية لاختبارها في WebGL (مرآة مطابقة لما يعمل على الجهاز). */
    public static String shaderBundle() {
        return "==VS_TERR==\n" + VS_TERR + "\n==FS_TERR==\n" + FS_TERR
                + "\n==VS_SKY==\n" + VS_SKY + "\n==FS_SKY==\n" + FS_SKY
                + "\n==VS_CAR==\n" + VS_CAR + "\n==FS_CAR==\n" + FS_CAR
                + "\n==VS_MAIN==\n" + VS_MAIN + "\n==FS_MAIN==\n" + FS_MAIN + "\n";
    }

    /** آخر الأخطاء المُجمَّعة من الشيدرات/الملفات (تُعرض على الشاشة إذا فشل شيء). */
    static final StringBuilder ERR = new StringBuilder();
    static volatile String fatalMsg = null;

    static void note(String what, String log) {
        if (ERR.length() < 4000) ERR.append(what).append(": ").append(log).append('\n');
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
    }

    /**
     * برنامج نسخ احتياطي لا يمكن أن يفشل: يُستخدم إذا فشل ترجمة FS_COPY على تعريف غريب،
     * حتى لا يبقى السطح الرسمي بلا رسم (سبب محتمل لمنطقة سوداء على الشاشة).
     */
    private int progBlitFallback;

    static final String VS_BLIT_FALLBACK = "#version 300 es\n" +
            "const vec2 P[3] = vec2[3](vec2(-1.0,-1.0), vec2(3.0,-1.0), vec2(-1.0,3.0));\n" +
            "out vec2 vUV;\n" +
            "void main(){ vec2 p = P[gl_VertexID]; vUV = p * 0.5 + 0.5; gl_Position = vec4(p, 0.0, 1.0); }\n";

    static final String FS_BLIT_FALLBACK = "#version 300 es\n" +
            "precision highp float;\n" +
            "uniform sampler2D uTex;\n" +
            "in vec2 vUV;\n" +
            "out vec4 oc;\n" +
            "void main(){ oc = vec4(texture(uTex, vUV).rgb, 1.0); }\n";

    static int compile(String vs, String fs) {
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
    }

    /* ================= دورة الحياة ================= */
    @Override public void onSurfaceCreated(GL10 gl, EGLConfig cfg) {
        if (HEADLESS) return;
        try { initGL(); } catch (Throwable t) { fatal("init", t); }
    }

    /** كل تحضير OpenGL: البرامج والمخازن والأصول. */
    void initGL() {
        GLES30.glClearColor(FOG[0], FOG[1], FOG[2], 1f);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        // كان مُعطّلاً عالمياً ⇒ تُرسم الأوجه الخلفية لكل المجسمات، فتظهر الأسطح الداخلية
        // للسيارة (جسم يشبه الزجاج/أشعة إكس) وتتضاعف تكلفة الرسم. الآن مُفعّل،
        // ويُعطّل لكل مادة doubleSided على حدة.
        GLES30.glEnable(GLES30.GL_CULL_FACE);
        GLES30.glCullFace(GLES30.GL_BACK);
        GLES30.glFrontFace(GLES30.GL_CCW);
        GLES30.glLineWidth(1f);

        progMain = compile(VS_MAIN, FS_MAIN);
        uProj = GLES30.glGetUniformLocation(progMain, "uProj");
        uView = GLES30.glGetUniformLocation(progMain, "uView");
        uModel = GLES30.glGetUniformLocation(progMain, "uModel");
        uSun = GLES30.glGetUniformLocation(progMain, "uSun");
        uCam = GLES30.glGetUniformLocation(progMain, "uCam");
        uFogC = GLES30.glGetUniformLocation(progMain, "uFogC");
        uFogD = GLES30.glGetUniformLocation(progMain, "uFogD");
        uUnlit = GLES30.glGetUniformLocation(progMain, "uUnlit");
        uSpec = GLES30.glGetUniformLocation(progMain, "uSpec");

        progCar = compile(VS_CAR, FS_CAR);
        cuProj = GLES30.glGetUniformLocation(progCar, "uProj");
        cuView = GLES30.glGetUniformLocation(progCar, "uView");
        cuModel = GLES30.glGetUniformLocation(progCar, "uModel");
        cuNrm = GLES30.glGetUniformLocation(progCar, "uNrmM");
        cuSun = GLES30.glGetUniformLocation(progCar, "uSun");
        cuCam = GLES30.glGetUniformLocation(progCar, "uCam");
        cuFogC = GLES30.glGetUniformLocation(progCar, "uFogC");
        cuFogD = GLES30.glGetUniformLocation(progCar, "uFogD");
        cuBase = GLES30.glGetUniformLocation(progCar, "uBase");
        cuTex = GLES30.glGetUniformLocation(progCar, "uTex");
        cuHasTex = GLES30.glGetUniformLocation(progCar, "uHasTex");
        cuMetal = GLES30.glGetUniformLocation(progCar, "uMetal");
        cuRough = GLES30.glGetUniformLocation(progCar, "uRough");
        cuAlpha = GLES30.glGetUniformLocation(progCar, "uAlpha");
        cuCutoff = GLES30.glGetUniformLocation(progCar, "uCutoff");
        cuEmis = GLES30.glGetUniformLocation(progCar, "uEmis");
        cuSky = GLES30.glGetUniformLocation(progCar, "uSky");
        cuPaint = GLES30.glGetUniformLocation(progCar, "uPaint");
        cuPaintOn = GLES30.glGetUniformLocation(progCar, "uPaintOn");
        cuClear = GLES30.glGetUniformLocation(progCar, "uClear");
        cuEmisK = GLES30.glGetUniformLocation(progCar, "uEmisK");
        // وحدات أنسجة تفاصيل السطح مثبّتة مسبقاً (2 = نواظم، 3 = تجاويف)
        GLES30.glUseProgram(progCar);
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progCar, "uNrmMap"), 2);
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progCar, "uCavMap"), 3);
        GLES30.glUseProgram(0);

        progSoft = compile(VS_SOFT, FS_SOFT);
        soProj = GLES30.glGetUniformLocation(progSoft, "uProj");
        soView = GLES30.glGetUniformLocation(progSoft, "uView");
        soCam = GLES30.glGetUniformLocation(progSoft, "uCam");
        soFogC = GLES30.glGetUniformLocation(progSoft, "uFogC");
        soFogD = GLES30.glGetUniformLocation(progSoft, "uFogD");
        soSoft = GLES30.glGetUniformLocation(progSoft, "uSoft");

        progSkid = compile(VS_SKID, FS_SKID);
        skProj = GLES30.glGetUniformLocation(progSkid, "uProj");
        skView = GLES30.glGetUniformLocation(progSkid, "uView");
        skCam = GLES30.glGetUniformLocation(progSkid, "uCam");
        skFogC = GLES30.glGetUniformLocation(progSkid, "uFogC");
        skFogD = GLES30.glGetUniformLocation(progSkid, "uFogD");

        progVeg = compile(VS_VEG, FS_VEG);
        veProj = GLES30.glGetUniformLocation(progVeg, "uProj");
        veView = GLES30.glGetUniformLocation(progVeg, "uView");
        veSun = GLES30.glGetUniformLocation(progVeg, "uSun");
        veCam = GLES30.glGetUniformLocation(progVeg, "uCam");
        veFogC = GLES30.glGetUniformLocation(progVeg, "uFogC");
        veFogD = GLES30.glGetUniformLocation(progVeg, "uFogD");
        veTex = GLES30.glGetUniformLocation(progVeg, "uTex");

        progSky = compile(VS_SKY, FS_SKY);
        suInvVP = GLES30.glGetUniformLocation(progSky, "uInvVP");
        suSun = GLES30.glGetUniformLocation(progSky, "uSunDir");
        suSky = GLES30.glGetUniformLocation(progSky, "uSky");

        progTerr = compile(VS_TERR, FS_TERR);
        tuProj = GLES30.glGetUniformLocation(progTerr, "uProj");
        tuView = GLES30.glGetUniformLocation(progTerr, "uView");
        tuSun = GLES30.glGetUniformLocation(progTerr, "uSun");
        tuCam = GLES30.glGetUniformLocation(progTerr, "uCam");
        tuFogC = GLES30.glGetUniformLocation(progTerr, "uFogC");
        tuFogD = GLES30.glGetUniformLocation(progTerr, "uFogD");
        tuMode = GLES30.glGetUniformLocation(progTerr, "uMode");
        tuTA = GLES30.glGetUniformLocation(progTerr, "uTA");
        tuTB = GLES30.glGetUniformLocation(progTerr, "uTB");
        tuTC = GLES30.glGetUniformLocation(progTerr, "uTC");
        tuTD = GLES30.glGetUniformLocation(progTerr, "uTD");
        tuTE = GLES30.glGetUniformLocation(progTerr, "uTE");
        tuTF = GLES30.glGetUniformLocation(progTerr, "uTF");
        tuTG = GLES30.glGetUniformLocation(progTerr, "uTG");
        tuTH = GLES30.glGetUniformLocation(progTerr, "uTH");

        if (assets != null) loadWorldAssets();
        buildWorld();
        buildCars();
        buildSky();
        if (assets != null) loadCarModels();

        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0); skidVbo = b[0];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skidVbo);
        skidBuf.position(0);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, skidCapQuads * 6 * 9 * 4, skidBuf,
                GLES30.GL_DYNAMIC_DRAW);
        GLES30.glGenBuffers(1, b, 0); dynVbo = b[0];
        GLES30.glGenBuffers(1, b, 0); drvVbo = b[0];
        drvBuf = ByteBuffer.allocateDirect(240000 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        GLES30.glGenBuffers(1, b, 0); softVbo = b[0];
        softBuf = ByteBuffer.allocateDirect(softCapVerts * 9 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        if (assets != null) buildVegetation();

        // ===== 3.0: برامج الماء وما بعد المعالجة =====
        progWater = compile(VS_WATER, FS_WATER);
        wProj = GLES30.glGetUniformLocation(progWater, "uProj");
        wView = GLES30.glGetUniformLocation(progWater, "uView");
        wSky = GLES30.glGetUniformLocation(progWater, "uSky");
        wShore = GLES30.glGetUniformLocation(progWater, "uShore");
        wShoreHalf = GLES30.glGetUniformLocation(progWater, "uShoreHalf");
        wDeep = GLES30.glGetUniformLocation(progWater, "uDeepC");
        wShallow = GLES30.glGetUniformLocation(progWater, "uShallowC");
        progShadow = compile(VS_SHADOW, FS_EMPTY);
        progCube = compile(VS_CUBE, FS_CUBE);
        progLum = compile(VS_POST, FS_LUM);
        progAdapt = compile(VS_POST, FS_ADAPT);
        progSsaoObj = compile(VS_POST, FS_SSAO);
        progSsr = compile(VS_POST, FS_SSR);
        progCombine = compile(VS_POST, FS_COMBINE);
        progTaa = compile(VS_POST, FS_TAA);
        progGod = compile(VS_POST, FS_GOD);
        progBright = compile(VS_POST, FS_BRIGHT);
        progCopy = compile(VS_POST, FS_COPY);
        if (progCopy == 0) {
            progBlitFallback = compile(VS_BLIT_FALLBACK, FS_BLIT_FALLBACK);
            if (progBlitFallback != 0) note("progCopy", "استُخدم برنامج نسخ احتياطي مدمج");
        }
        progBlur = compile(VS_POST, FS_BLUR);
        progFinal = compile(VS_POST, FS_FINAL);
        progFxaa = compile(VS_POST, FS_FXAA);
        progRain = compile(VS_RAIN, FS_RAIN);
        progBird = compile(VS_BIRD, FS_BIRD);
        progPost = progFinal;
        buildWater();
        buildShoreTex();
        buildRain();
        buildBirds();
        try {
            createFBOs(wpx, hpx);
        } catch (Throwable t) {
            note("createFBOs", String.valueOf(t));
            hdrFbo = 0;
        }
    }

    /** مربّع بحر ضخم عند y=0 (يغطيه التضاريس داخل البر) + أمواج في الشيدر. */
    void buildWater() {
        float R = 3900f;
        float[] v = {-R, -R, R, -R, R, R, -R, -R, R, R, -R, R};
        java.nio.FloatBuffer fb = ByteBuffer.allocateDirect(v.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(v).position(0);
        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0); waterVbo = b[0];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, waterVbo);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, v.length * 4, fb, GLES30.GL_STATIC_DRAW);
        int[] va = new int[1];
        GLES30.glGenVertexArrays(1, va, 0); waterVao = va[0];
        GLES30.glBindVertexArray(waterVao);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0);
        GLES30.glBindVertexArray(0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    /** نسيج أعماق الماء: ارتفاع التضاريس مُرمَّزاً (‑24 … +46 م) لحساب الشاطئ والزبد. */
    void buildShoreTex() {
        if (terrNear == null) return;
        try {
            int N = 512;
            byte[] px = new byte[N * N];
            for (int j = 0; j < N; j++) {
                for (int i = 0; i < N; i++) {
                    float h = terrNear.heightAt(terrNear.minX + (i + 0.5f) / N * (terrNear.n - 1) * terrNear.step,
                            terrNear.minZ + (j + 0.5f) / N * (terrNear.n - 1) * terrNear.step);
                    float v = (h + 24f) / 70f;
                    px[j * N + i] = (byte) (int) (Core.clamp(v, 0f, 1f) * 255f);
                }
            }
            ByteBuffer bb = ByteBuffer.allocateDirect(px.length).order(ByteOrder.nativeOrder());
            bb.put(px).position(0);
            int[] t = new int[1];
            GLES30.glGenTextures(1, t, 0); texShore = t[0];
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texShore);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, N, N, 0,
                    GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, bb);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        } catch (Throwable ignored) { }
    }

    /* ================= إنشاء المخازن ================= */
    int mkTex(int w, int h, int internal, int format, int type) {
        int[] o = new int[1];
        GLES30.glGenTextures(1, o, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, o[0]);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internal, w, h, 0, format, type, null);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        return o[0];
    }

    int mkFbo(int... texs) {
        int[] o = new int[1];
        GLES30.glGenFramebuffers(1, o, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, o[0]);
        for (int i = 0; i < texs.length; i++) {
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER,
                    GLES30.GL_COLOR_ATTACHMENT0 + i, GLES30.GL_TEXTURE_2D, texs[i], 0);
        }
        return o[0];
    }

    boolean fboOK() {
        return GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE;
    }

    /** مخزن المشهد: لون HDR + G-Buffer (عمق للظلال/SSAO/SSR/DOF) — مع MSAA اختياري. */
    void createFBOs(int w, int h) {
        if (w <= 0 || h <= 0) return;
        releaseFBOs();
        wpx = w; hpx = h;
        int hw = Math.max(2, w / 2), hh = Math.max(2, h / 2);
        int qw = Math.max(2, w / 4), qh = Math.max(2, h / 4);

        // VAO لرباعي ملء الشاشة
        int[] va = new int[1];
        GLES30.glGenVertexArrays(1, va, 0);
        quadVao = va[0];

        // --- لون HDR + G-buffer + عمق كنسيج
        hdrColor = mkTex(w, h, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        gbufTex = mkTex(w, h, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
        hdrDepthTex = mkTex(w, h, GLES30.GL_DEPTH_COMPONENT24, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT);
        hdrFbo = mkFbo(hdrColor, gbufTex);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
                GLES30.GL_TEXTURE_2D, hdrDepthTex, 0);
        boolean ok = fboOK();
        if (!ok) {
            // بديل: RGBA8 للون (أجهزة بلا تصيير عائم)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColor);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hdrFbo);
            ok = fboOK();
        }
        if (!ok) { GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); hdrFbo = 0; }

        // --- MSAA 4× (يُختبر فعلياً؛ يُلغى تلقائياً عند أي فشل أو عند التصيير المصغّر)
        msaaOn = false;
        boolean wantMsaa = renderScale > 0.985f && (long) w * h <= 1_600_000L;
        if (hdrFbo != 0 && wantMsaa) {
            int[] rb = new int[3], fb = new int[1];
            GLES30.glGenRenderbuffers(3, rb, 0);
            GLES30.glGenFramebuffers(1, fb, 0);
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb[0]);
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, 4, GLES30.GL_RGBA16F, w, h);
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb[1]);
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, 4, GLES30.GL_RGBA8, w, h);
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb[2]);
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, 4, GLES30.GL_DEPTH_COMPONENT24, w, h);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[0]);
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                    GLES30.GL_RENDERBUFFER, rb[0]);
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT1,
                    GLES30.GL_RENDERBUFFER, rb[1]);
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
                    GLES30.GL_RENDERBUFFER, rb[2]);
            if (fboOK()) {
                msaaOn = true;
                msaaFbo = fb[0]; msaaColorRb = rb[0]; msaaGbufRb = rb[1]; msaaDepthRb = rb[2];
            } else {
                GLES30.glDeleteFramebuffers(1, fb, 0);
                GLES30.glDeleteRenderbuffers(3, rb, 0);
                msaaFbo = 0;
            }
        }

        // --- مخازن مساعدة
        ssaoTex = mkTex(hw, hh, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
        ssaoFbo = mkFbo(ssaoTex);
        ssaoTex2 = mkTex(hw, hh, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
        ssaoFbo2 = mkFbo(ssaoTex2);
        ssrTex = mkTex(hw, hh, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        ssrFbo = mkFbo(ssrTex);
        combineTex = mkTex(w, h, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        combineFbo = mkFbo(combineTex);
        taaTex = mkTex(w, h, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        taaFbo = mkFbo(taaTex);
        taaHistTex = mkTex(w, h, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        taaHistFbo = mkFbo(taaHistTex);
        godTex = mkTex(qw, qh, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        godFbo = mkFbo(godTex);
        lumTex = mkTex(64, 64, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
        lumFbo = mkFbo(lumTex);
        expTexA = mkTex(1, 1, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        expTexB = mkTex(1, 1, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        // تعريض ابتدائي = 1: لو فشل مسار القياس لأي سبب، لا نضرب الصورة في صفر (شاشة سوداء)
        {
            float[] one = {1f, 1f, 1f, 1f};
            java.nio.FloatBuffer fb0 = java.nio.ByteBuffer.allocateDirect(16)
                    .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
            fb0.put(one).position(0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, expTexA);
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 1, 1, GLES30.GL_RGBA,
                    GLES30.GL_FLOAT, fb0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, expTexB);
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 1, 1, GLES30.GL_RGBA,
                    GLES30.GL_FLOAT, fb0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
        }
        expFbo = mkFbo(expTexA);
        bloomTexA = mkTex(qw, qh, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        bloomTexB = mkTex(qw, qh, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        bloomFboA = mkFbo(bloomTexA);
        bloomFboB = mkFbo(bloomTexB);
        finalTex = mkTex(w, h, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
        finalFbo = mkFbo(finalTex);

        // إذا لم يدعم الجهاز التصيير العائم (EXT_color_buffer_float) نعيد بناء مخازن
        // المعالجة اللاحقة بصيغة 8 بت حتى لا تفشل بصمت
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, combineFbo);
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            int[] old = {combineFbo, taaFbo, taaHistFbo, ssrFbo, godFbo, bloomFboA, bloomFboB};
            for (int f : old) if (f != 0) { int[] a = {f}; GLES30.glDeleteFramebuffers(1, a, 0); }
            int[] ot = {combineTex, taaTex, taaHistTex, ssrTex, godTex, bloomTexA, bloomTexB};
            for (int t : ot) if (t != 0) { int[] a = {t}; GLES30.glDeleteTextures(1, a, 0); }
            combineTex = mkTex(w, h, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
            combineFbo = mkFbo(combineTex);
            taaTex = mkTex(w, h, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
            taaFbo = mkFbo(taaTex);
            taaHistTex = mkTex(w, h, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
            taaHistFbo = mkFbo(taaHistTex);
            ssrTex = mkTex(hw, hh, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
            ssrFbo = mkFbo(ssrTex);
            godTex = mkTex(qw, qh, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
            godFbo = mkFbo(godTex);
            bloomTexA = mkTex(qw, qh, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
            bloomTexB = mkTex(qw, qh, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
            bloomFboA = mkFbo(bloomTexA);
            bloomFboB = mkFbo(bloomTexB);
        }

        // --- خرائط الظلال (مصفوفة نسيج 1024×1024×3)
        if (shadowTex == 0) {
            int[] t = new int[1], f = new int[1];
            GLES30.glGenTextures(1, t, 0);
            shadowTex = t[0];
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, shadowTex);
            GLES30.glTexImage3D(GLES30.GL_TEXTURE_2D_ARRAY, 0, GLES30.GL_DEPTH_COMPONENT24,
                    SHADOW_SIZE, SHADOW_SIZE, CASCADES, 0, GLES30.GL_DEPTH_COMPONENT,
                    GLES30.GL_UNSIGNED_INT, null);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glGenFramebuffers(1, f, 0);
            shadowFbo = f[0];
            // فحص فعلي: إن لم تكتمل مصفوفة الأعماق على هذا الجهاز نُطفئ الظلال
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo);
            GLES30.glFramebufferTextureLayer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
                    shadowTex, 0, 0);
            GLES30.glDrawBuffers(1, new int[]{GLES30.GL_NONE}, 0);
            shadowsOn = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
                    == GLES30.GL_FRAMEBUFFER_COMPLETE;
            if (!shadowsOn) note("shadow", "مصفوفة الأعماق غير مدعومة — تعطيل الظلال");
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0);
        GLES30.glViewport(0, 0, w, h);
        taaReset = true;
        if (lutTex == 0) buildLUT();
        if (cubeTex == 0) buildIBL();
        // إن فشل أي برنامج أساسي في المعالجة اللاحقة: نرسم المشهد مباشرة إلى الشاشة
        if (hdrFbo != 0 && (progFinal == 0 || progCombine == 0 || progBlur == 0
                || progBright == 0 || progCopy == 0 || progMain == 0)) {
            note("fallback", "المعالجة اللاحقة غير متاحة — رسم مباشر");
            releaseFBOs();
            hdrFbo = 0;
        }
        qualityHigh = ssrFbo != 0 && taaFbo != 0 && progSsr != 0 && progTaa != 0 && hdrFbo != 0;
        modelStatus += ("HDR" + (msaaOn ? "+MSAA4" : "") + " · CSM3 · IBL · SSAO"
                + (qualityHigh ? " · SSR · TAA" : "") + " · ");
    }

    void releaseFBOs() {
        int[] fb = {hdrFbo, msaaFbo, ssaoFbo, ssaoFbo2, ssrFbo, combineFbo, taaFbo, taaHistFbo,
                godFbo, lumFbo, expFbo, bloomFboA, bloomFboB, finalFbo};
        for (int f : fb) if (f != 0) { int[] a = {f}; GLES30.glDeleteFramebuffers(1, a, 0); }
        hdrFbo = msaaFbo = ssaoFbo = ssaoFbo2 = ssrFbo = combineFbo = taaFbo = taaHistFbo =
                godFbo = lumFbo = expFbo = bloomFboA = bloomFboB = finalFbo = 0;
        int[] tex = {hdrColor, gbufTex, hdrDepthTex, ssaoTex, ssaoTex2, ssrTex, combineTex,
                taaTex, taaHistTex, godTex, lumTex, expTexA, expTexB, bloomTexA, bloomTexB, finalTex};
        for (int t : tex) if (t != 0) { int[] a = {t}; GLES30.glDeleteTextures(1, a, 0); }
        hdrColor = gbufTex = hdrDepthTex = ssaoTex = ssaoTex2 = ssrTex = combineTex = taaTex =
                taaHistTex = godTex = lumTex = expTexA = expTexB = bloomTexA = bloomTexB = finalTex = 0;
        int[] rb = {msaaColorRb, msaaGbufRb, msaaDepthRb};
        for (int r : rb) if (r != 0) { int[] a = {r}; GLES30.glDeleteRenderbuffers(1, a, 0); }
        msaaColorRb = msaaGbufRb = msaaDepthRb = 0;
        if (quadVao != 0) { int[] a = {quadVao}; GLES30.glDeleteVertexArrays(1, a, 0); quadVao = 0; }
        msaaOn = false;
    }

    /** LUT تدريج لوني 16³: رفع الظلال، دفء الإضاءة العالية، ميل سينمائي. */
    void buildLUT() {
        final int N = 16;
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocateDirect(N * N * N * 3);
        for (int b = 0; b < N; b++) {
            for (int g = 0; g < N; g++) {
                for (int r = 0; r < N; r++) {
                    float rf = r / (float) (N - 1), gf = g / (float) (N - 1), bf = b / (float) (N - 1);
                    // رفع خفيف في الظلال (film lift) + انحناء ناعم
                    rf = 0.012f + rf * 0.985f;
                    gf = 0.010f + gf * 0.982f;
                    bf = 0.016f + bf * 0.972f;
                    rf = (float) Math.pow(rf, 0.96);
                    gf = (float) Math.pow(gf, 0.99);
                    bf = (float) Math.pow(bf, 1.045);
                    // دفء في الإضاءة العالية، برودة خفيفة في الظلال
                    float lumv = 0.2126f * rf + 0.7152f * gf + 0.0722f * bf;
                    float hi = Math.max(0f, lumv - 0.55f) / 0.45f;
                    float lo = Math.max(0f, 0.35f - lumv) / 0.35f;
                    rf += hi * 0.055f - lo * 0.012f;
                    gf += hi * 0.020f;
                    bf += -hi * 0.045f + lo * 0.020f;
                    buf.put((byte) (Core.clamp(rf, 0f, 1f) * 255f));
                    buf.put((byte) (Core.clamp(gf, 0f, 1f) * 255f));
                    buf.put((byte) (Core.clamp(bf, 0f, 1f) * 255f));
                }
            }
        }
        buf.position(0);
        int[] o = new int[1];
        GLES30.glGenTextures(1, o, 0);
        lutTex = o[0];
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex);
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB8, N, N, N, 0,
                GLES30.GL_RGB, GLES30.GL_UNSIGNED_BYTE, buf);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0);
    }

    /** IBL: مكعّب سماء 128² + سلسلة MIP = إضاءة بيئية مُصفّاة مسبقاً للانعكاسات والانتشار. */
    void buildIBL() {
        if (texSky == 0 || progCube == 0) return;
        final int SZ = 128;
        if (cubeTex == 0) {
            int[] o = new int[1];
            GLES30.glGenTextures(1, o, 0);
            cubeTex = o[0];
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, cubeTex);
        for (int f = 0; f < 6; f++) {
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + f, 0, GLES30.GL_RGBA8,
                    SZ, SZ, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
        }
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        int[] fb = new int[1], texId = new int[1];
        GLES30.glGenFramebuffers(1, fb, 0);
        texId[0] = cubeTex;
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[0]);
        use(progCube);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_SKY);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texSky);
        GLES30.glUniform1i(uni("uSkyTex"), UNIT_SKY);
        GLES30.glUniform1f(uni("uRough"), 0f);
        GLES30.glUniform1f(uni("uGain"), 1.35f);
        GLES30.glViewport(0, 0, SZ, SZ);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        for (int f = 0; f < 6; f++) {
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                    GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + f, cubeTex, 0);
            GLES30.glUniform1i(uni("uFace"), f);
            GLES30.glBindVertexArray(quadVao);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
            GLES30.glBindVertexArray(0);
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glDeleteFramebuffers(1, fb, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, cubeTex);
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_CUBE_MAP);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glViewport(0, 0, wpx, hpx);
        modelStatus += ("IBL " + SZ + "² · ");
    }

    /** موضع أي يونيفورم في البرنامج الحالي (مع تخزين مؤقت). */
    int uni(String name) {
        String k = curProg + ":" + name;
        Integer v = uniCache.get(k);
        if (v == null) {
            v = GLES30.glGetUniformLocation(curProg, name);
            uniCache.put(k, v);
        }
        return v;
    }

    void use(int prog) {
        if (prog == 0) return;
        GLES30.glUseProgram(prog);
        curProg = prog;
    }

    /** يونيفورمات مشتركة لكل الشيدرات (سماء/شمس/ضباب/كاميرا). */
    void setCommon() {
        GLES30.glUniform3f(uni("uSun"), SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(uni("uSunC"), SUNC[0], SUNC[1], SUNC[2]);
        GLES30.glUniform3f(uni("uSkyC"), SKYC[0], SKYC[1], SKYC[2]);
        GLES30.glUniform3f(uni("uHazeC"), HAZE[0], HAZE[1], HAZE[2]);
        GLES30.glUniform1f(uni("uFogD"), fogDens);
        GLES30.glUniform1f(uni("uTime"), timeSec);
        if (game != null) GLES30.glUniform3f(uni("uCam"), game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniformMatrix4fv(uni("uProj"), 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uni("uView"), 1, false, view, 0);
        // ظلال متعددة الطبقات + إضاءة بيئية مسبقة الترشيح + طقس
        GLES30.glUniformMatrix4fv(uni("uLightVP"), CASCADES, false, lightVP, 0);
        GLES30.glUniform4f(uni("uCascadeSplit"), cascadeSplit[0], cascadeSplit[1], cascadeSplit[2],
                shadowsOn ? CASCADES : 0f);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_SHADOW);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, shadowTex);
        GLES30.glUniform1i(uni("uShadow"), UNIT_SHADOW);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_IBL);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, cubeTex);
        GLES30.glUniform1i(uni("uIBL"), UNIT_IBL);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glUniform1f(uni("uNight"), nightK);
        GLES30.glUniform1f(uni("uWet"), wetK);
        GLES30.glUniform1f(uni("uSand"), sandK);
        GLES30.glUniform1f(uni("uBakeK"), 1f - nightK);
        GLES30.glUniform3f(uni("uWind"), windVec[0], windVec[1], windVec[2]);
    }

    /** يُحمّل التضاريس الحقيقية والنُسخ الحقيقية من الأصول. */
    void loadWorldAssets() {
        texGroundA = loadTex("world/tex/ground_albedo.jpg", true);
        texGroundN = loadTex("world/tex/ground_normal.jpg", false);
        texRockA = loadTex("world/tex/rock_albedo.jpg", true);
        texRockN = loadTex("world/tex/rock_normal.jpg", false);
        texRoadA = loadTex("world/tex/road_albedo.jpg", true);
        texSandA = loadTex("world/tex/sand_albedo.jpg", true);
        texSandN = loadTex("world/tex/sand_normal.jpg", false);
        texRoadN = loadTex("world/tex/road_normal.jpg", false);
        texSky = loadTex("world/tex/sky.jpg", true);
        if (texSky != 0) {
            // بدون MIP: يمنع خط التماس الرأسي على حدود u=0/1 في السماء متساوية الأبعاد
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texSky);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
        }

        terrNear = Terrain.load(assets, "world/heightmap.bin", 56, 0f);
        terrFar = Terrain.load(assets, "world/heightmap_far.bin", 80, -2.5f);
        if (terrNear != null) { terrNear.drawDistance = 2200f; terrNear.build(); }
        // 3.3: خياطة التضاريس البعيدة مع القريبة + تنّورة تبلغ ما بعد مستوى القطع
        if (terrFar != null) {
            if (terrNear != null) {
                terrFar.stitchFrom = terrNear;
                terrFar.innerHalf = (terrNear.n - 1) * terrNear.step * 0.5f - 2f * terrFar.step;
            }
            terrFar.skirtExt = 3800f;          // 2400 + 3800 = 6200 م > 4200 م (سطح القطع)
            terrFar.build();
        }
        if (terrFar != null) terrFar.drawDistance = 4200f;   // build تمّ أعلاه بعد الخياطة (تجنّب بناء مزدوج)

        // ملف ارتفاع الطريق الحقيقي → فيزياء الحلبة
        try {
            java.io.InputStream in = assets.open("world/track_profile.bin");
            byte[] d = AudioEngine.readAll(in);
            in.close();
            if (d.length > 12 && d[0] == 'A' && d[1] == 'T' && d[2] == 'P') {
                java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                int nn = bb.getInt(4);
                float st = bb.getFloat(8);
                float[] prof = new float[nn];
                for (int i = 0; i < nn; i++) prof[i] = bb.getFloat(12 + i * 4);
                track.applyProfile(prof, st);
                modelStatus += "طريق حقيقي: " + nn + " نقطة · ";
            }
        } catch (Throwable ignored) { }

        buildRoadMesh();
        modelStatus += (terrNear != null ? ("تضاريس " + terrNear.tris() + " مثلث · ") : "بلا تضاريس · ");
    }

    /** نسيج من الأصول (JPEG/PNG) عبر BitmapFactory — مع mipmaps وتكرار. */
    /** تحميل نسيج بحد أقصى للأبعاد (يوفّر ذاكرة GPU على الهواتف). */
    int loadTexScaled(String name, int maxSize) {
        try {
            java.io.InputStream in = assets.open(name);
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeStream(in, null, o);
            in.close();
            int ss = 1;
            int mx = Math.max(o.outWidth, o.outHeight);
            while (mx / (ss * 2) >= maxSize) ss *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = ss;
            in = assets.open(name);
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in, null, o2);
            in.close();
            if (bm == null) return 0;
            int[] id = new int[1];
            GLES30.glGenTextures(1, id, 0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0]);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, 0x84FE, 8);
            android.opengl.GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bm, 0);
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
            bm.recycle();
            return id[0];
        } catch (Throwable t) {
            return 0;
        }
    }

    int loadTex(String name, boolean srgb) {
        try {
            java.io.InputStream in = assets.open(name);
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in);
            in.close();
            if (bm == null) return 0;
            int[] id = new int[1];
            GLES30.glGenTextures(1, id, 0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0]);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, 0x84FE, 8);
            android.opengl.GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bm, 0);
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
            bm.recycle();
            return id[0];
        } catch (Throwable t) {
            return 0;
        }
    }

    /** سطح الأسفلت الحقيقي: شبكة مخطّطة بنسيج أسفلت حقيقي + خطوط مرسومة في النسيج. */
    void buildRoadMesh() {
        Core.Track t = track;
        int n = t.N * 2;                       // نصف خطوة لتفادي القطع الزاوي
        float[] v = new float[n * 2 * 9];
        short[] idx = new short[n * 2 * 3];
        float[] nrm = new float[3];
        int vp = 0, ip = 0;
        float arc = 0;
        float half = t.half + 0.35f;
        // ‏نقاط راستِرة (2 لكل خطوة) تُبنى من الحلبة
        float[] segX = new float[n], segZ = new float[n], segY = new float[n],
                segNX = new float[n], segNZ = new float[n], segV = new float[n];
        for (int k = 0; k < n; k++) {
            int i = k / 2;
            float f = (k % 2 == 0) ? 0f : 0.5f;
            int i0 = i, i1 = (i + 1) % t.N;
            float x = t.PX[i0] + (t.PX[i1] - t.PX[i0]) * f;
            float z = t.PZ[i0] + (t.PZ[i1] - t.PZ[i0]) * f;
            float y = t.PY[i0] + (t.PY[i1] - t.PY[i0]) * f;
            float nx = t.NX[i0] + (t.NX[i1] - t.NX[i0]) * f;
            float nz = t.NZ[i0] + (t.NZ[i1] - t.NZ[i0]) * f;
            float ln = (float) Math.sqrt(nx * nx + nz * nz);
            if (ln > 1e-5f) { nx /= ln; nz /= ln; }
            segX[k] = x; segZ[k] = z; segY[k] = y + 0.06f;
            segNX[k] = nx; segNZ[k] = nz;
            segV[k] = arc / 18f;
            if (k % 2 == 1) arc += t.step;
        }
        for (int k = 0; k < n; k++) {
            int k1 = (k + 1) % n;
            for (int side = 0; side < 2; side++) {
                float sg = side == 0 ? 1f : -1f;
                // ‏العمودي من اتجاه المقطع
                float tx = segX[k1] - segX[k], tz = segZ[k1] - segZ[k];
                float tl = (float) Math.sqrt(tx * tx + tz * tz);
                if (tl < 1e-5f) tl = 1;
                tx /= tl; tz /= tl;
                nrm[0] = 0; nrm[1] = 1; nrm[2] = 0;
                v[vp] = segX[k] + segNX[k] * half * sg;
                v[vp + 1] = segY[k];
                v[vp + 2] = segZ[k] + segNZ[k] * half * sg;
                v[vp + 3] = nrm[0]; v[vp + 4] = nrm[1]; v[vp + 5] = nrm[2];
                v[vp + 6] = 1f;
                v[vp + 7] = side == 0 ? 1f : 0f;
                v[vp + 8] = segV[k];
                vp += 9;
            }
        }
        for (int k = 0; k < n; k++) {
            int k1 = (k + 1) % n;
            int a = k * 2, b = k * 2 + 1, c = k1 * 2, d = k1 * 2 + 1;
            idx[ip++] = (short) a; idx[ip++] = (short) c; idx[ip++] = (short) b;
            idx[ip++] = (short) b; idx[ip++] = (short) c; idx[ip++] = (short) d;
        }
        roadCount = ip;
        int[] vaoBuf = new int[1];
        GLES30.glGenVertexArrays(1, vaoBuf, 0);
        roadVao = vaoBuf[0];
        int[] buf = new int[2];
        GLES30.glGenBuffers(2, buf, 0);
        roadVbo = buf[0];
        roadIbo = buf[1];
        FloatBuffer fb = ByteBuffer.allocateDirect(vp * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(v, 0, vp).position(0);
        GLES30.glBindVertexArray(roadVao);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, roadVbo);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vp * 4, fb, GLES30.GL_STATIC_DRAW);
        int stride = 9 * 4;
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0);
        GLES30.glEnableVertexAttribArray(1);
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12);
        GLES30.glEnableVertexAttribArray(2);
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, stride, 24);
        GLES30.glEnableVertexAttribArray(3);
        GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, stride, 28);
        ShortBuffer sb2 = ByteBuffer.allocateDirect(ip * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        sb2.put(idx, 0, ip).position(0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, roadIbo);
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, ip * 2, sb2, GLES30.GL_STATIC_DRAW);
        GLES30.glBindVertexArray(0);
    }

    /** يحدّثها الواجهة من خيط UI؛ تكشف أي اختلاف بين مقاس السطح ومقاس العرض الحقيقي
     *  (كان الاختلاف يترك جزءاً من السطح بلا رسم = منطقة سوداء). */
    volatile int requestedW = 0, requestedH = 0;

    /** يعيد بناء المخازن عند تغيّر المقاس — من onSurfaceChanged أو من مراقب الإطار. */
    void resize(int w, int h) {
        surfW = w; surfH = h;
        GLES30.glViewport(0, 0, w, h);
        float sc = 1f;
        long px = (long) w * (long) h;
        if (px > curMaxPixels) sc = (float) Math.sqrt((double) curMaxPixels / (double) px);
        renderScale = Math.max(0.45f, Math.min(1f, sc));
        int rw = (int) (w * renderScale);
        int rh = (int) (h * renderScale);
        // قصّ بنفس النسبة على المحورين (القصّ المستقل كان يشوّه النسبة على النوافذ الصغيرة)
        int minDim = 320;
        if (rw < minDim || rh < minDim) {
            float k = Math.min(1f, (float) Math.min(Math.max(rw, minDim), Math.max(rh, minDim)) / 1f);
            int lim = Math.min(rw, rh);
            if (lim < minDim && lim > 0) {
                float f = (float) minDim / lim;
                rw = (int) (rw * f); rh = (int) (rh * f);
            }
            renderScale = (float) rw / Math.max(1, w);
        }
        rw = Math.max(64, rw); rh = Math.max(64, rh);
        try {
            createFBOs(rw, rh);
        } catch (Throwable t) {
            fatal("fbo", t);
        }
        float aspect = (float) w / Math.max(1, h);
        Matrix.perspectiveM(proj, 0, 62f, aspect, 0.25f, 4200f);
    }

    @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
        resize(w, h);
    }

    // ===== حاكم الجودة: يمنع البطء على العتاد المتوسط ويحافظ على الحدّة =====
    float frameMsAvg = 16.7f;
    int qualityLevel = 2;                 // 0=منخفض 1=متوسط 2=عالي
    long lastFrameNanos = 0;
    static final long MAX_PIXELS_HI = 2_100_000L, MAX_PIXELS_MID = 1_300_000L, MAX_PIXELS_LO = 850_000L;

    /** يقيس زمن الإطار ويخفّض/يرفع الجودة تدريجياً (بلا تذبذب سريع). */
    void adaptQuality() {
        long now = System.nanoTime();
        if (lastFrameNanos != 0) {
            float ms = (now - lastFrameNanos) / 1e6f;
            if (ms > 0.05f && ms < 400f) frameMsAvg = frameMsAvg * 0.92f + ms * 0.08f;
        }
        lastFrameNanos = now;
        int want = qualityLevel;
        // تباطؤ تدريجي سريع، وترقية بطيئة + فترة تهدئة 2.5 ث لمنع التذبذب
        // (كل تغيير يعيد إنشاء FBO، فلا يجوز حدوثه كل إطار)
        if (frameMsAvg > 26f) want = Math.max(0, qualityLevel - 1);
        else if (frameMsAvg < 15f) want = Math.min(2, qualityLevel + 1);
        if (want != qualityLevel) {
            if (lastQualityChange != 0 && (now - lastQualityChange) < 2_500_000_000L) return;
            lastQualityChange = now;
            qualityLevel = want;
            long cap = qualityLevel == 2 ? MAX_PIXELS_HI : (qualityLevel == 1 ? MAX_PIXELS_MID : MAX_PIXELS_LO);
            curMaxPixels = cap;
            int rw = (int) Math.min(surfW, Math.sqrt((double) cap * surfW / Math.max(1, surfH)));
            int rh = (int) ((double) rw * surfH / Math.max(1, surfW));
            if (rw > 64 && rh > 64) {
                try { createFBOs(rw, rh); } catch (Throwable t) { note("quality", String.valueOf(t)); }
            }
        }
    }

    long curMaxPixels = MAX_PIXELS_MID;
    long lastQualityChange = 0;
    boolean shadowValid = false;      // بُنيت خرائط الظل مرة على الأقل

    @Override public void onDrawFrame(GL10 gl) {
        adaptQuality();
        // مراقب تغيير نمط الكاميرا (مطلوب لإعادة ضبط TAA ومنع الشبح)
        if (game != null && game.camMode != lastCamMode) {
            lastCamMode = game.camMode;
            camModeChanged = true;
        }
        // مراقب المقاس: إن اختلف مقاس السطح عن مقاس العرض الحقيقي نعيد البناء فوراً
        int rw0 = requestedW, rh0 = requestedH;
        if (rw0 > 0 && rh0 > 0 && (Math.abs(rw0 - surfW) > 1 || Math.abs(rh0 - surfH) > 1)) {
            try { resize(rw0, rh0); } catch (Throwable t) { note("resize", String.valueOf(t)); }
        }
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
        for (int i = 0; i < Math.min(4, st.length); i++) b.append("\n  at ").append(st[i].toString());
        if (ERR.length() > 0) b.append("\n--- سجل الشيدرات ---\n").append(ERR);
        fatalMsg = b.toString();
        android.util.Log.e("APEX-DRIVE", fatalMsg);
    }

    /* ================= بناء العالم ================= */
    MeshBuilder worldMesh;
    void buildWorld() {
        MeshBuilder mb = buildWorldMesh();
        worldCount = mb.n / 9;
        worldVbo = upload(mb.data, mb.n);
    }

    /** العالم: حواف مسننة + حواجز + بوابة البداية فقط (الأرض والأسفلت أصبحا حقيقيين). */
    public MeshBuilder buildWorldMesh() {
        MeshBuilder mb = new MeshBuilder();
        Core.Track t = track;
        float[] col = new float[3];

        // ---- حواف مسننة (أحمر/أبيض) على حافتي الأسفلت
        float hw = t.half, cb = t.curb;
        for (int i = 0; i < t.N; i++) {
            int j = (i + 1) % t.N;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float i0 = hw * sgn, i1 = (hw + cb) * sgn;
                boolean red = (i / 4) % 2 == 0;
                float[] cc = red ? new float[]{0.52f, 0.13f, 0.11f} : new float[]{0.72f, 0.71f, 0.68f};
                float[] p0 = {t.PX[i] + t.NX[i] * i0, t.PY[i] + 0.09f, t.PZ[i] + t.NZ[i] * i0};
                float[] p1 = {t.PX[j] + t.NX[j] * i0, t.PY[j] + 0.09f, t.PZ[j] + t.NZ[j] * i0};
                float[] p2 = {t.PX[j] + t.NX[j] * i1, t.PY[j] + 0.035f, t.PZ[j] + t.NZ[j] * i1};
                float[] p3 = {t.PX[i] + t.NX[i] * i1, t.PY[i] + 0.035f, t.PZ[i] + t.NZ[i] * i1};
                mb.quad(p0, p1, p2, p3, cc);
            }
        }

        // ---- حاجز معدني حقيقي (W-beam) + أعمدة — بدل الكتل الحمراء/البيضاء
        {
            // فولاذ صدئ متآكل قليلاً + أعمدة خشب/معدن
            float[] steel = {0.430f, 0.425f, 0.408f};
            float[] rust = {0.352f, 0.212f, 0.132f};
            float o = t.wall - 0.45f;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float off = o * sgn;
                for (int i = 0; i < t.N; i++) {
                    int j = (i + 1) % t.N;
                    float ax = t.PX[i] + t.NX[i] * off, az = t.PZ[i] + t.NZ[i] * off;
                    float bx = t.PX[j] + t.NX[j] * off, bz = t.PZ[j] + t.NZ[j] * off;
                    float ay = t.PY[i] - 0.10f, by = t.PY[j] - 0.10f;
                    // حزام معدني بارتفاع 34 سم وثلاث طبقات (يعطي انعكاساً جانبياً)
                    float rw = hash2(i * 7, sgn * 13);          // نسبة الصدأ على هذا المقطع
                    float dirt = 0.72f + hash2(i * 3 + 5, sgn) * 0.42f;
                    for (int k = 0; k < 3; k++) {
                        float h0 = 0.42f + k * 0.115f, h1 = h0 + 0.105f;
                        float[] c2 = {
                                (steel[0] * dirt) * (1f - rw * 0.55f) + rust[0] * rw * 0.55f,
                                (steel[1] * dirt) * (1f - rw * 0.55f) + rust[1] * rw * 0.55f,
                                (steel[2] * dirt) * (1f - rw * 0.55f) + rust[2] * rw * 0.55f};
                        if (k == 1) { c2[0] *= 0.86f; c2[1] *= 0.86f; c2[2] *= 0.90f; }
                        float[] p0 = {ax, ay + h0, az}, p1 = {bx, by + h0, bz};
                        float[] p2 = {bx, by + h1, bz}, p3 = {ax, ay + h1, az};
                        mb.quad(p0, p1, p2, p3, c2);
                    }
                }
                // أعمدة كل 4 أمتار
                for (int i = 0; i < t.N; i += 2) {
                    float yaw = (float) Math.atan2(t.TX[i], t.TZ[i]);
                    boolean wood = hash2(i * 11 + 3, sgn * 7) > 0.55f;
                    float[] post = wood ? new float[]{0.245f, 0.170f, 0.108f}
                            : new float[]{0.255f, 0.250f, 0.245f};
                    mb.boxRot(t.PX[i] + t.NX[i] * off, t.PY[i] + 0.30f, t.PZ[i] + t.NZ[i] * off,
                            0.12f, 0.82f, 0.16f, yaw, post);
                }
            }
        }

        // ---- بوابة البدء
        {
            int i = 0;
            float yaw = (float) Math.atan2(t.TX[i], t.TZ[i]);
            float px = t.PX[i], pz = t.PZ[i], py = t.PY[i];
            for (int sgn : new int[]{-1, 1}) {
                float ox = t.NX[i] * 10.2f * sgn, oz = t.NZ[i] * 10.2f * sgn;
                mb.boxRot(px + ox, py + 4.6f, pz + oz, 0.46f, 9.2f, 0.46f, yaw, new float[]{0.74f, 0.75f, 0.76f});
            }
            mb.boxRot(px, py + 8.7f, pz, 20.8f, 0.55f, 0.55f, yaw, new float[]{0.74f, 0.75f, 0.76f});
            mb.boxRot(px, py + 7.55f, pz, 13.0f, 1.55f, 0.22f, yaw, new float[]{0.05f, 0.07f, 0.10f});
            mb.boxRot(px, py + 7.62f, pz + 0.10f, 11.6f, 0.75f, 0.06f, yaw, new float[]{0.95f, 0.70f, 0.24f});
            // خط بداية/نهاية مربّع (فوق الأسفلت الحقيقي)
            for (int k = 0; k < 16; k++) {
                for (int row = 0; row < 2; row++) {
                    float l0 = -t.half + k * (2 * t.half / 16f), l1 = l0 + (2 * t.half / 16f);
                    boolean white = ((k + row) % 2) == 0;
                    float[] cc = white ? new float[]{0.90f, 0.90f, 0.88f} : new float[]{0.06f, 0.06f, 0.07f};
                    float yy = t.PY[i] + 0.075f;
                    float[] p0 = {px + t.NX[i] * l0 - t.TX[i] * 0.55f + t.TX[i] * row * 1.1f, yy, pz + t.NZ[i] * l0 - t.TZ[i] * 0.55f + t.TZ[i] * row * 1.1f};
                    float[] p1 = {px + t.NX[i] * l1 - t.TX[i] * 0.55f + t.TX[i] * row * 1.1f, yy, pz + t.NZ[i] * l1 - t.TZ[i] * 0.55f + t.TZ[i] * row * 1.1f};
                    float[] p2 = {px + t.NX[i] * l1 - t.TX[i] * 0.55f + t.TX[i] * (row + 1) * 1.1f, yy, pz + t.NZ[i] * l1 - t.TZ[i] * 0.55f + t.TZ[i] * (row + 1) * 1.1f};
                    float[] p3 = {px + t.NX[i] * l0 - t.TX[i] * 0.55f + t.TX[i] * (row + 1) * 1.1f, yy, pz + t.NZ[i] * l0 - t.TZ[i] * 0.55f + t.TZ[i] * (row + 1) * 1.1f};
                    mb.quad(p0, p1, p2, p3, cc);
                }
            }
        }
        return mb;
    }

    static float lerp(float a, float b, float t) { float x = t < 0 ? 0 : (t > 1 ? 1 : t); return a + (b - a) * x; }

    /** ارتفاع التضاريس الجانبية (تلال خارج الحلبة) */
    static float hillside(Core.Track t, int i, float off) {
        float a = Math.abs(off);
        float rise = (float) (Math.pow(a / 340f, 1.5) * 34f);
        float wav = (float) (Math.sin(i * 0.017 + off * 0.011) * 2.4 + Math.sin(i * 0.005 + off * 0.03) * 1.6);
        return rise * 0.35f + wav * Math.min(1f, a / 40f);
    }

    int upload(float[] data, int n) {
        if (HEADLESS) return 0;
        float[] a = new float[n];
        System.arraycopy(data, 0, a, 0, n);
        FloatBuffer fb = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(a).position(0);
        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b[0]);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, n * 4, fb, GLES30.GL_STATIC_DRAW);
        return b[0];
    }

    void buildSky() {
        if (!HEADLESS) {
            buildSkyQuad();
        }
        buildFarRing();
    }

    void buildSkyQuad() {
        int[] vao = new int[1], vbo = new int[1];
        GLES30.glGenVertexArrays(1, vao, 0);
        GLES30.glGenBuffers(1, vbo, 0);
        skyVao = vao[0];
        float[] tri = {-1, -1, 3, -1, -1, 3};
        FloatBuffer fb = ByteBuffer.allocateDirect(tri.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(tri).position(0);
        GLES30.glBindVertexArray(skyVao);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0]);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, tri.length * 4, fb, GLES30.GL_STATIC_DRAW);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0);
        GLES30.glBindVertexArray(0);
    }

    /** مُثلّث بألوان رؤوس مستقلة (للجبال: تدرّج من القاعدة إلى القمّة). */
    static void tri3(MeshBuilder mb, float[] a, float[] b, float[] c,
                     float[] ca, float[] cb, float[] cc) {
        float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
        float vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-6f) { nx = 0; ny = 1; nz = 0; } else { nx /= len; ny /= len; nz /= len; }
        mb.v(a[0], a[1], a[2], nx, ny, nz, ca[0], ca[1], ca[2]);
        mb.v(b[0], b[1], b[2], nx, ny, nz, cb[0], cb[1], cb[2]);
        mb.v(c[0], c[1], c[2], nx, ny, nz, cc[0], cc[1], cc[2]);
    }

    void buildFarRing() {
        // حلقة جبال بعيدة.
        //
        // العلّة التي أُصلحت (6): كانت 128 قطعة، كل قطعة رباعي مسطّح بقمّته **ثابتة**
        // بنفس ارتفاع طرفيه، وارتفاعها دالة في رقم القطعة i (Math.sin(i*0.7)...) وليس
        // في الزاوية ⇒ خط الأفق كان مدرّجاً (سلالم) ومكسوراً قطعاً مستقيمة.
        // الآن: 320 قطعة + ارتفاع مستمر لكل رأس H[i] (4 أوكتافات في الزاوية) ⇒ حرف
        // مستمر بلا سلالم، وحزامان (سفح + قمّة) بتدرّج لوني وثلج على القمم العالية.
        MeshBuilder mb = farMesh = new MeshBuilder();
        int segs = 384;
        float R0 = 2380f, Rm = 2820f, R1 = 3300f;
        float[] H = new float[segs + 1];
        float[] J = new float[segs + 1];
        for (int i = 0; i <= segs; i++) {
            double a = Math.PI * 2 * i / segs;
            double sl = 0.60 * Math.sin(a * 3.0 + 1.10) + 0.28 * Math.sin(a * 7.3 + 0.40)
                    + 0.10 * Math.sin(a * 13.7 + 2.20) + 0.045 * Math.sin(a * 23.1 + 5.00);
            float hh = (float) (sl * 0.75 + 0.55);            // 0..~1 ناعم
            if (hh < 0f) hh = 0f;
            H[i] = 170f + 380f * hh;                          // 170..550 م
            J[i] = 1f + 0.018f * (float) Math.sin(a * 5.7 + 0.9);   // تفاوت نصف قطر مستمر
        }
        float[] rockLo = {0.235f, 0.170f, 0.135f};
        float[] rockHi = {0.400f, 0.300f, 0.235f};
        float[] snow = {0.820f, 0.840f, 0.880f};
        for (int i = 0; i < segs; i++) {
            double a0 = Math.PI * 2 * i / segs, a1 = Math.PI * 2 * (i + 1) / segs;
            float ca0 = (float) Math.cos(a0), sa0 = (float) Math.sin(a0);
            float ca1 = (float) Math.cos(a1), sa1 = (float) Math.sin(a1);
            float[] b0 = {ca0 * R0 * J[i], -20f, sa0 * R0 * J[i]};
            float[] b1 = {ca1 * R0 * J[i + 1], -20f, sa1 * R0 * J[i + 1]};
            float[] m0 = {ca0 * Rm * J[i], H[i] * 0.56f, sa0 * Rm * J[i]};
            float[] m1 = {ca1 * Rm * J[i + 1], H[i + 1] * 0.56f, sa1 * Rm * J[i + 1]};
            float[] t0 = {ca0 * R1 * J[i], H[i], sa0 * R1 * J[i]};
            float[] t1 = {ca1 * R1 * J[i + 1], H[i + 1], sa1 * R1 * J[i + 1]};
            // ثلج أعلى من 420 م (تدريجي)
            float k0 = Core.clamp((H[i] - 420f) / 130f, 0f, 1f);
            float k1 = Core.clamp((H[i + 1] - 420f) / 130f, 0f, 1f);
            float[] t0c = {lerp(rockHi[0], snow[0], k0), lerp(rockHi[1], snow[1], k0), lerp(rockHi[2], snow[2], k0)};
            float[] t1c = {lerp(rockHi[0], snow[0], k1), lerp(rockHi[1], snow[1], k1), lerp(rockHi[2], snow[2], k1)};
            float[] m0c = {lerp(rockLo[0], rockHi[0], 0.55f), lerp(rockLo[1], rockHi[1], 0.55f), lerp(rockLo[2], rockHi[2], 0.55f)};
            float[] m1c = m0c;
            // السفح
            tri3(mb, b0, m0, m1, rockLo, m0c, m1c);
            tri3(mb, b0, m1, b1, rockLo, m1c, rockLo);
            // القمّة
            tri3(mb, m0, t0, t1, m0c, t0c, t1c);
            tri3(mb, m0, t1, m1, m0c, t1c, m1c);
        }
        farCount = mb.n / 9;
        if (!HEADLESS) farVbo = upload(mb.data, mb.n);
    }

    /* ================= بناء السيارات ================= */
    public final MeshBuilder[] carMeshes = new MeshBuilder[3], wheelMeshes = new MeshBuilder[3];
    void buildCars() {
        for (int ci = 0; ci < 3; ci++) {
            Core.Spec sp = Core.Spec.CARS[ci];
            MeshBuilder b = carMesh(sp.color, sp.accent, sp.name.contains("4S"), sp.name.contains("Slip"));
            carMeshes[ci] = b;
            carBodyCount[ci] = b.n / 9;
            if (!HEADLESS) carBodyVbo[ci] = upload(b.data, b.n);

            MeshBuilder w = new MeshBuilder();
            float R = sp.wheelR;
            wheelMesh(w, R);
            wheelMeshes[ci] = w;
            carWheelCount[ci] = w.n / 9;
            if (!HEADLESS) carWheelVbo[ci] = upload(w.data, w.n);
        }
    }

    /** جسم السيارة: مقاطع مستوية مع زجاج ومصابيح وتفاصيل — ~300 مثلث */
    MeshBuilder carMesh(float[] paint, float[] accent, boolean awd, boolean drift) {
        MeshBuilder b = new MeshBuilder();
        float[] glass = {0.055f, 0.075f, 0.10f};
        float[] dark = {0.045f, 0.045f, 0.05f};
        float[] chrome = {0.72f, 0.74f, 0.78f};
        float[] lightW = {1.0f, 0.96f, 0.82f};
        float[] lightR = {0.90f, 0.10f, 0.08f};
        float H = 0.52f;             // نصف ارتفاع الجسم السفلي
        float w0 = 0.90f, w1 = 0.86f; // عرض أسفل/أعلى
        float zF = 2.12f, zR = -2.06f;
        // ---- الجسم السفلي (مقطع شبه منحرف)
        quadTaper(b, -w0, -H, zR, w0, -H, zR, w1, H, zR, -w1, H, zR, paint);      // خلفي
        quadTaper(b, -w0, -H, zF, w0, -H, zF, w1, H, zF, -w1, H, zF, paint);      // أمامي
        // جوانب
        b.quad(new float[]{-w0, -H, zR}, new float[]{-w0, -H, zF}, new float[]{-w1, H, zF}, new float[]{-w1, H, zR}, paint);
        b.quad(new float[]{w0, -H, zF}, new float[]{w0, -H, zR}, new float[]{w1, H, zR}, new float[]{w1, H, zF}, paint);
        // أسفل
        b.quad(new float[]{-w0, -H, zF}, new float[]{-w0, -H, zR}, new float[]{w0, -H, zR}, new float[]{w0, -H, zF}, dark);
        // ---- غطاء المحرك المائل + السطح الخلفي
        b.quad(new float[]{-w1, H, zF}, new float[]{w1, H, zF}, new float[]{0.80f, 0.72f, 0.72f}, new float[]{-0.80f, 0.72f, 0.72f}, paint);
        b.quad(new float[]{-0.80f, 0.72f, 0.72f}, new float[]{0.80f, 0.72f, 0.72f}, new float[]{0.82f, 0.74f, -0.62f}, new float[]{-0.82f, 0.74f, -0.62f}, paint);
        b.quad(new float[]{-w1, H, zR}, new float[]{-0.84f, 0.78f, -1.28f}, new float[]{0.84f, 0.78f, -1.28f}, new float[]{w1, H, zR}, paint);
        b.quad(new float[]{-0.84f, 0.78f, -1.28f}, new float[]{-w1, H, zR}, new float[]{w1, H, zR}, new float[]{0.84f, 0.78f, -1.28f}, paint);
        // ---- الكابينة: زجاج أمامي مائل، سقف، زجاج خلفي
        float cR = 1.14f;            // ارتفاع السقف
        b.quad(new float[]{-0.80f, 0.72f, 0.72f}, new float[]{0.80f, 0.72f, 0.72f},
                new float[]{0.66f, cR, 0.06f}, new float[]{-0.66f, cR, 0.06f}, glass);      // زجاج أمامي
        b.quad(new float[]{-0.66f, cR, 0.06f}, new float[]{0.66f, cR, 0.06f},
                new float[]{0.68f, cR, -1.06f}, new float[]{-0.68f, cR, -1.06f}, paint);     // سقف
        b.quad(new float[]{0.68f, cR, -1.06f}, new float[]{0.84f, 0.80f, -1.44f},
                new float[]{-0.84f, 0.80f, -1.44f}, new float[]{-0.68f, cR, -1.06f}, glass); // زجاج خلفي
        // نوافذ جانبية
        b.quad(new float[]{-0.80f, 0.74f, 0.70f}, new float[]{-0.66f, cR, 0.06f},
                new float[]{-0.68f, cR, -1.02f}, new float[]{-0.83f, 0.76f, -1.36f}, glass);
        b.quad(new float[]{0.80f, 0.74f, 0.70f}, new float[]{0.83f, 0.76f, -1.36f},
                new float[]{0.68f, cR, -1.02f}, new float[]{0.66f, cR, 0.06f}, glass);
        // أعمدة الكابينة
        b.box(-0.735f, 0.93f, 0.38f, 0.05f, 0.44f, 0.62f, paint);
        b.box(0.735f, 0.93f, 0.38f, 0.05f, 0.44f, 0.62f, paint);
        // ---- مصد أمامي: فتحة تهوية + مشتت
        b.box(0, 0.34f, zF + 0.03f, 1.42f, 0.26f, 0.10f, dark);
        b.box(0, 0.20f, zF + 0.10f, 1.74f, 0.10f, 0.22f, dark);
        b.box(-0.62f, 0.52f, zF + 0.02f, 0.62f, 0.16f, 0.06f, lightW);      // مصابيح
        b.box(0.62f, 0.52f, zF + 0.02f, 0.62f, 0.16f, 0.06f, lightW);
        b.box(-0.72f, 0.30f, zF + 0.04f, 0.20f, 0.10f, 0.06f, lightW);      // كشافات ضباب
        b.box(0.72f, 0.30f, zF + 0.04f, 0.20f, 0.10f, 0.06f, lightW);
        // ---- مصد خلفي: مصابيح + عوادم
        b.box(-0.66f, 0.56f, zR - 0.02f, 0.60f, 0.15f, 0.06f, lightR);
        b.box(0.66f, 0.56f, zR - 0.02f, 0.60f, 0.15f, 0.06f, lightR);
        b.box(0, 0.28f, zR - 0.06f, 1.60f, 0.20f, 0.14f, dark);
        float[] pipe = {0.22f, 0.23f, 0.25f};
        b.cylinder2(-0.30f, 0.24f, zR - 0.10f, 0.052f, 0.12f, 8, pipe);
        b.cylinder2(0.30f, 0.24f, zR - 0.10f, 0.052f, 0.12f, 8, pipe);
        // ---- تنّورة جانبية + أقواس العجلات
        b.box(-0.88f, -0.20f, 0, 0.10f, 0.24f, 2.30f, dark);
        b.box(0.88f, -0.20f, 0, 0.10f, 0.24f, 2.30f, dark);
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{1, -1}) {
                float zz = sz > 0 ? 1.36f : -1.20f;
                b.boxRot(sx * 0.855f, -0.04f, zz, 0.10f, 0.38f, 1.06f, 0, paint);
            }
        }
        // ---- مرايا
        b.box(-0.94f, 0.92f, 0.58f, 0.20f, 0.10f, 0.14f, accent);
        b.box(0.94f, 0.92f, 0.58f, 0.20f, 0.10f, 0.14f, accent);
        // ---- فتحة هواء على الغطاء
        b.box(0, 0.735f, 1.28f, 0.86f, 0.05f, 0.44f, dark);
        // ---- جناح خلفي
        if (drift) {
            b.box(-0.52f, 1.10f, -1.92f, 0.07f, 0.30f, 0.10f, dark);
            b.box(0.52f, 1.10f, -1.92f, 0.07f, 0.30f, 0.10f, dark);
            b.box(0, 1.26f, -1.94f, 1.62f, 0.06f, 0.44f, accent);
        } else {
            b.box(0, 0.80f, -1.86f, 1.46f, 0.05f, 0.30f, accent);
        }
        // ---- شريط علوي (خط السباق)
        b.box(-0.5f, 0.735f, 0.30f, 0.26f, 0.02f, 3.0f, accent);
        b.box(0.5f, 0.735f, 0.30f, 0.26f, 0.02f, 3.0f, accent);
        return b;
    }

    static void quadTaper(MeshBuilder b, float ax, float ay, float az, float bx, float by, float bz,
                          float cx, float cy, float cz, float dx, float dy, float dz, float[] col) {
        b.quad(new float[]{ax, ay, az}, new float[]{bx, by, bz}, new float[]{cx, cy, cz}, new float[]{dx, dy, dz}, col);
    }

    /** عجلة: إطار مطاطي + جنط معدني + أقراص مكابح */
    void wheelMesh(MeshBuilder w, float R) {
        float[] tyre = {0.038f, 0.038f, 0.042f};
        float[] rim = {0.62f, 0.64f, 0.68f};
        float[] disc = {0.34f, 0.34f, 0.36f};
        w.cylinder(0, 0, 0, R, 0.30f, 20, tyre, 0);
        w.cylinder(0, 0, 0, R * 0.62f, 0.315f, 16, rim, 0);
        w.cylinder(0, 0, 0, R * 0.30f, 0.325f, 10, disc, 0);
        // أذرع الجنط
        for (int k = 0; k < 5; k++) {
            double a = Math.PI * 2 * k / 5;
            float x = 0, y = (float) Math.cos(a) * R * 0.34f, z = (float) Math.sin(a) * R * 0.34f;
            w.box(0, y, z, 0.33f, R * 0.30f, R * 0.16f, rim);
        }
    }

    /* ================= الرسم ================= */
    void bindMesh(int vbo) {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 36, 0);
        GLES30.glEnableVertexAttribArray(1);
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 36, 12);
        GLES30.glEnableVertexAttribArray(2);
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, 36, 24);
    }

    /** المُنسّق: جو → ظلال → مشهد → حل MSAA → ما بعد المعالجة. */
    void draw(float[] cam, float[] target, float fov) {
        frameNo++;
        timeSec += game != null ? (float) Math.min(game.lastDt, 0.05f) : 0.016f;
        if (game != null) speedBlur = game.speedBlur;
        updateAtmosphere();
        renderShadowMaps(cam, target, fov);
        drawScene(cam, target, fov);
        if (msaaOn) resolveMSAA();
        float[] fwd = {target[0] - cam[0], target[1] - cam[1], target[2] - cam[2]};
        float fl = (float) Math.sqrt(fwd[0] * fwd[0] + fwd[1] * fwd[1] + fwd[2] * fwd[2]);
        if (fl > 1e-4f) { fwd[0] /= fl; fwd[1] /= fl; fwd[2] /= fl; }
        updateSunScreen(cam, fwd);
        postProcess();
    }

    /** حلّ MSAA: نسخ اللون + G-buffer + العمق إلى نسيج عادي. */
    void resolveMSAA() {
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, msaaFbo);
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, hdrFbo);
        for (int i = 0; i < 2; i++) {
            GLES30.glReadBuffer(GLES30.GL_COLOR_ATTACHMENT0 + i);
            GLES30.glDrawBuffers(1, new int[]{GLES30.GL_COLOR_ATTACHMENT0 + i}, 0);
            GLES30.glBlitFramebuffer(0, 0, wpx, hpx, 0, 0, wpx, hpx,
                    GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST);
        }
        GLES30.glReadBuffer(GLES30.GL_NONE);
        GLES30.glDrawBuffers(1, new int[]{GLES30.GL_COLOR_ATTACHMENT0}, 0);
        GLES30.glBlitFramebuffer(0, 0, wpx, hpx, 0, 0, wpx, hpx,
                GLES30.GL_DEPTH_BUFFER_BIT, GLES30.GL_NEAREST);
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 0);
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
    }

    /** رسم المشهد (كانات/سمك/ماء/نبات/سيارات) إلى مخزن HDR + G-buffer. */
    void drawScene(float[] cam, float[] target, float fov) {
        if (hdrFbo != 0) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, msaaOn ? msaaFbo : hdrFbo);
            GLES30.glDrawBuffers(2, new int[]{GLES30.GL_COLOR_ATTACHMENT0,
                    GLES30.GL_COLOR_ATTACHMENT1}, 0);
            GLES30.glViewport(0, 0, wpx, hpx);
        }
        GLES30.glClearColor(0f, 0f, 0f, 1f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);

        // مصفوفة العرض
        Matrix.setLookAtM(view, 0, cam[0], cam[1], cam[2], target[0], target[1], target[2], 0, 1, 0);
        float nearP = (game.camMode == 1) ? 0.12f : 0.25f;
        Matrix.perspectiveM(proj, 0, fov, (float) wpx / Math.max(1, hpx), nearP, 4200f);
        // ارتجاف بكسلي (Halton) لـ TAA + مقلوب الإسقاط لـ SSAO/SSR/DOF
        jitterOff[0] = (halton(frameNo, 2) - 0.5f) * 2f / Math.max(1, wpx);
        jitterOff[1] = (halton(frameNo, 3) - 0.5f) * 2f / Math.max(1, hpx);
        proj[8] += jitterOff[0];
        proj[9] += jitterOff[1];
        invertM(proj, invProj);
        Matrix.multiplyMM(vpTmp, 0, proj, 0, view, 0);
        Terrain.frustumPlanes(vpTmp, frustum);

        // السماء (HDRI حقيقية من جبال الألب)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthMask(false);
        GLES30.glDisable(GLES30.GL_CULL_FACE);        // مثلث ملء الشاشة: لا إقصاء
        use(progSky); setCommon();
        Matrix.multiplyMM(tmp, 0, proj, 0, view, 0);
        invertM(tmp, invVP);
        GLES30.glUniformMatrix4fv(suInvVP, 1, false, invVP, 0);
        GLES30.glUniform3f(suSun, SUN[0], SUN[1], SUN[2]);
        if (texSky != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texSky);
            GLES30.glUniform1i(suSky, 0);
        }
        GLES30.glBindVertexArray(skyVao);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        GLES30.glBindVertexArray(0);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthMask(true);
        GLES30.glEnable(GLES30.GL_CULL_FACE);

        // ---- التضاريس الحقيقية + الأسفلت الحقيقي
        drawTerrain(cam, frustum);
        drawWater();
        drawVegetation(cam);

        use(progMain);
        setCommon();
        GLES30.glUniformMatrix4fv(uProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uView, 1, false, view, 0);
        GLES30.glUniform3f(uSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(uCam, cam[0], cam[1], cam[2]);
        GLES30.glUniform3f(uFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(uFogD, fogDens);

        // العالم
        GLES30.glUniform1f(uUnlit, 0f);
        GLES30.glUniform1f(uSpec, 0.10f);
        bindMesh(worldVbo);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, worldCount);

        // آثار الإطارات
        drawSkids();
        // ظلال + دخان + سيارات
        drawCarsAndFx();

        // جزيئات الطقس + الطيور
        drawRain(cam);
        drawBirds(cam);

        // TAA: لا نبني سجلاً تاريخياً أثناء الوقوف أو فور تغيير الكاميرا (شبح/ضبابية دائمة)
        if (playerSpeed() < 0.6f || camModeChanged) taaReset = true;
        camModeChanged = false;

        // نحفظ المصفوفة السابقة لـ TAA
        System.arraycopy(vpTmp, 0, prevVP, 0, 16);
        havePrevVP = true;
        if (hdrFbo != 0) GLES30.glDrawBuffers(1, new int[]{GLES30.GL_COLOR_ATTACHMENT0}, 0);
    }

    /** البحر: مربّع واحد عند y=0، الأمواج والانعكاس والزبد في الشيدر. */
    void drawWater() {
        if (progWater == 0 || texSky == 0) return;
        GLES30.glDisable(GLES30.GL_CULL_FACE);        // سطح الماء يُرى من الوجهين
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glDepthMask(true);
        use(progWater);
        setCommon();
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texSky);
        GLES30.glUniform1i(wSky, 0);
        if (texShore != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texShore);
            GLES30.glUniform1i(wShore, 1);
        }
        GLES30.glUniform1f(wShoreHalf, 945f);
        GLES30.glUniform3f(wDeep, 0.020f, 0.075f, 0.115f);
        GLES30.glUniform3f(wShallow, 0.085f, 0.330f, 0.340f);
        GLES30.glBindVertexArray(waterVao);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6);
        GLES30.glBindVertexArray(0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glEnable(GLES30.GL_CULL_FACE);
    }

    /** رسم رباعي ملء الشاشة (بلا سمات: gl_VertexID). */
    void quad() {
        GLES30.glBindVertexArray(quadVao);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        GLES30.glBindVertexArray(0);
    }

    void bindTarget(int fbo, int tex, int w, int h) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo);
        GLES30.glViewport(0, 0, w, h);
    }

    /* ============ سلسلة ما بعد المعالجة الكاملة ============
       SSAO → تمويه → SSR → دمج → TAA → أشعة شمس حجمية → تعريض تلقائي
       → بلوم (سطوع + تمويه) → LUT/ACES/CA/DOF/فينييت/حبيبات → FXAA → الشاشة */
    void postProcess() {
        if (hdrFbo == 0 || progFinal == 0) return;
        int w = wpx, h = hpx, hw = Math.max(2, w / 2), hh = Math.max(2, h / 2);
        int qw = Math.max(2, w / 4), qh = Math.max(2, h / 4);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glDisable(GLES30.GL_CULL_FACE);

        float[] texel = {1f / w, 1f / h};

        // ---- 1) SSAO نصف الدقة
        bindTarget(ssaoFbo, ssaoTex, hw, hh);
        use(progSsaoObj);
        setCommon();
        GLES30.glUniform2f(uni("uTexel"), texel[0], texel[1]);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_DEPTH);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrDepthTex);
        GLES30.glUniform1i(uni("uDepth"), UNIT_DEPTH);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_GBUF);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, gbufTex);
        GLES30.glUniform1i(uni("uGBuf"), UNIT_GBUF);
        GLES30.glUniformMatrix4fv(uni("uInvProj"), 1, false, invProj, 0);
        GLES30.glUniformMatrix4fv(uni("uProj"), 1, false, proj, 0);
        GLES30.glUniform1f(uni("uRadius"), 0.75f * (1f + (game != null ? Math.min(1f, game.player != null ? game.player.speed() / 40f : 0f) : 0f) * 0.6f));
        quad();
        // تنعيم SSAO (مرّتان)
        use(progBlur);
        GLES30.glUniform1i(uni("uTex"), 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        // أفقي: ssaoTex → ssaoTex2
        bindTarget(ssaoFbo2, ssaoTex2, hw, hh);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ssaoTex);
        GLES30.glUniform2f(uni("uDir"), 1.6f / hw, 0f);
        quad();
        // عمودي: ssaoTex2 → ssaoTex (النتيجة النهائية تبقى في ssaoTex)
        bindTarget(ssaoFbo, ssaoTex, hw, hh);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ssaoTex2);
        GLES30.glUniform2f(uni("uDir"), 0f, 1.6f / hh);
        quad();

        // ---- 2) SSR (انعكاسات شاشة) نصف الدقة
        if (qualityHigh) {
            bindTarget(ssrFbo, ssrTex, hw, hh);
            use(progSsr);
            setCommon();
            GLES30.glUniform2f(uni("uTexel"), texel[0], texel[1]);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColor);
            GLES30.glUniform1i(uni("uColor"), 0);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_DEPTH);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrDepthTex);
            GLES30.glUniform1i(uni("uDepth"), UNIT_DEPTH);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_GBUF);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, gbufTex);
            GLES30.glUniform1i(uni("uGBuf"), UNIT_GBUF);
            GLES30.glUniformMatrix4fv(uni("uProj"), 1, false, proj, 0);
            GLES30.glUniformMatrix4fv(uni("uInvProj"), 1, false, invProj, 0);
            GLES30.glUniform1f(uni("uMaxDist"), 40f);
            quad();
        }

        // ---- 3) دمج AO + SSR في صورة المشهد
        bindTarget(combineFbo, combineTex, w, h);
        use(progCombine);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColor);
        GLES30.glUniform1i(uni("uColor"), 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ssaoTex);
        GLES30.glUniform1i(uni("uAO"), 1);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, qualityHigh ? ssrTex : finalTex);
        GLES30.glUniform1i(uni("uSSR"), 2);
        GLES30.glUniform1f(uni("uAOStrength"), 0.85f);
        GLES30.glUniform1f(uni("uSSRStrength"), qualityHigh ? 0.85f : 0f);
        quad();

        // ---- 4) TAA (تاريخ + إعادة إسقاط)
        int colorForBloom = combineTex;
        if (qualityHigh && progTaa != 0) {
            bindTarget(taaFbo, taaTex, w, h);
            use(progTaa);
            setCommon();
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, combineTex);
            GLES30.glUniform1i(uni("uCur"), 0);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, taaHistTex);
            GLES30.glUniform1i(uni("uHist"), 1);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_DEPTH);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrDepthTex);
            GLES30.glUniform1i(uni("uDepth"), UNIT_DEPTH);
            GLES30.glUniformMatrix4fv(uni("uInvVP"), 1, false, invVP, 0);
            GLES30.glUniformMatrix4fv(uni("uPrevVP"), 1, false, prevVP, 0);
            GLES30.glUniform2f(uni("uJitter"), jitterOff[0], jitterOff[1]);
            GLES30.glUniform1f(uni("uBlend"), 0.80f);
            GLES30.glUniform1f(uni("uReset"), (taaReset || !havePrevVP) ? 1f : 0f);
            quad();
            taaReset = false;
            colorForBloom = taaTex;
            // نقل النتيجة إلى التاريخ
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, taaHistFbo);
            GLES30.glViewport(0, 0, w, h);
            use(progBlitFallback != 0 ? progBlitFallback : progCopy);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, taaTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            quad();
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, taaHistFbo);
            GLES30.glViewport(0, 0, w, h);
            use(progBlitFallback != 0 ? progBlitFallback : progCopy);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, combineTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            quad();
            colorForBloom = combineTex;
        }

        // ---- 5) أشعة الشمس الحجمية (ربع الدقة)
        bindTarget(godFbo, godTex, qw, qh);
        use(progGod);
        setCommon();
        GLES30.glUniform2f(uni("uTexel"), texel[0], texel[1]);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_DEPTH);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrDepthTex);
        GLES30.glUniform1i(uni("uDepth"), UNIT_DEPTH);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colorForBloom);
        GLES30.glUniform1i(uni("uColor"), 0);
        GLES30.glUniform2f(uni("uSunScreen"), sunScreen[0], sunScreen[1]);
        quad();

        // ---- 6) التعريض التلقائي
        bindTarget(lumFbo, lumTex, 64, 64);
        use(progLum);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colorForBloom);
        GLES30.glUniform1i(uni("uTex"), 0);
        GLES30.glUniform2f(uni("uTexel"), 1f / w * 4f, 1f / h * 4f);
        quad();
        int srcExp = (expPing == 0) ? expTexA : expTexB;
        int dstExp = (expPing == 0) ? expTexB : expTexA;
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, expFbo);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, dstExp, 0);
        GLES30.glViewport(0, 0, 1, 1);
        use(progAdapt);
        setCommon();
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, lumTex);
        GLES30.glUniform1i(uni("uLum"), 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcExp);
        GLES30.glUniform1i(uni("uPrev"), 1);
        GLES30.glUniform1f(uni("uDt"), game != null ? Math.max(0.008f, game.lastDt) : 0.016f);
        GLES30.glUniform1f(uni("uNight"), nightK);
        GLES30.glUniform1f(uni("uKey"), EXPOSURE);
        quad();
        expPing = 1 - expPing;
        int expTex = dstExp;

        // ---- 7) بلوم
        bindTarget(bloomFboA, bloomTexA, qw, qh);
        use(progBright);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colorForBloom);
        GLES30.glUniform1i(uni("uTex"), 0);
        GLES30.glUniform1f(uni("uThresh"), bloomThresh);
        quad();
        use(progBlur);
        GLES30.glUniform1i(uni("uTex"), 0);
        // أفقي: bloomTexA → bloomTexB
        bindTarget(bloomFboB, bloomTexB, qw, qh);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA);
        GLES30.glUniform2f(uni("uDir"), 1.4f / qw, 0f);
        quad();
        // عمودي: bloomTexB → bloomTexA (النتيجة النهائية في bloomTexA)
        bindTarget(bloomFboA, bloomTexA, qw, qh);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexB);
        GLES30.glUniform2f(uni("uDir"), 0f, 1.4f / qh);
        quad();

        // ---- 8) التركيب النهائي (ACES + LUT + CA + DOF + فينييت + حبيبات)
        bindTarget(finalFbo, finalTex, w, h);
        use(progFinal);
        setCommon();
        GLES30.glUniformMatrix4fv(uni("uProj"), 1, false, proj, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colorForBloom);
        GLES30.glUniform1i(uni("uColor"), 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA);
        GLES30.glUniform1i(uni("uBloom"), 1);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, godTex);
        GLES30.glUniform1i(uni("uGod"), 2);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, expTex);
        GLES30.glUniform1i(uni("uExposure"), 3);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_DEPTH);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrDepthTex);
        GLES30.glUniform1i(uni("uDepth"), UNIT_DEPTH);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + UNIT_LUT);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex);
        GLES30.glUniform1i(uni("uLUT"), UNIT_LUT);
        GLES30.glUniform2f(uni("uTexel"), texel[0], texel[1]);
        GLES30.glUniformMatrix4fv(uni("uInvProj"), 1, false, invProj, 0);
        GLES30.glUniform3f(uni("uSunScreen"), sunScreen[0], sunScreen[1], sunScreen[2]);
        GLES30.glUniform4f(uni("uParams"), BLOOM_AMT * (1f - nightK * 0.25f), 0.55f, 0f,
                0.0009f + speedBlur * 0.02f);
        GLES30.glUniform4f(uni("uParams2"), 0.42f, 0.012f, 1.10f, speedBlur);
        // DOF كان يعمل دائماً (أقصى CoC 0.55 ⇒ نصف قطر 7.7 بكسل) فتبقى الصورة ضبابية
        // حتى والسيارة واقفة على 0 كم/س. الآن: سينمائي فقط + أثناء الحركة + أضعف بكثير.
        float dofAmt = (game != null && game.camMode == 3 && playerSpeed() > 4f) ? 0.16f : 0f;
        GLES30.glUniform4f(uni("uParams3"), focusDist, 70f, dofAmt, 0f);
        quad();

        // ---- 9) FXAA → شاشة (تُمدَّد إلى مقاس السطح الحقيقي)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, surfW, surfH);
        if (progFxaa != 0 && !msaaOn) {
            use(progFxaa);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, finalTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            GLES30.glUniform2f(uni("uTexel"), texel[0], texel[1]);
            quad();
        } else {
            use(progBlitFallback != 0 ? progBlitFallback : progCopy);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, finalTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            quad();
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
    }

    static float halton(int i, int b) {
        float f = 1f, r = 0f;
        int k = i;
        while (k > 0) { f /= b; r += f * (k % b); k /= b; }
        return r;
    }

    static float mixf(float a, float b, float t) { return a + (b - a) * Math.max(0f, Math.min(1f, t)); }

    /** الوقت من اليوم + الطقس: يحسب اتجاه الشمس وألوان الجو والضباب. */
    void updateAtmosphere() {
        float dt = game != null ? (float) Math.min(game.lastDt, 0.05f) : 0.016f;
        if (dayCycle) {
            todHours += dt * 0.045f;          // ~دورة نهار كاملة في ٥ دقائق
            if (todHours > 22.5f) todHours = 5.2f;
        }
        // ارتفاع الشمس من خطي (6h..20h) إلى قوس جيبي
        float hAng = (todHours - 6f) / 14f;
        float elev = (float) Math.sin(Math.PI * Math.max(0f, Math.min(1f, hAng))) * 1.15f;
        float az = 1.18f + (float) (Math.PI * Math.max(0f, Math.min(1f, hAng))) * 0.82f;
        float ce = (float) Math.cos(elev), se = (float) Math.sin(elev);
        SUN[0] = (float) Math.cos(az) * ce;
        SUN[1] = Math.max(0.045f, se);
        SUN[2] = (float) Math.sin(az) * ce;
        float sl = (float) Math.sqrt(SUN[0] * SUN[0] + SUN[1] * SUN[1] + SUN[2] * SUN[2]);
        SUN[0] /= sl; SUN[1] /= sl; SUN[2] /= sl;

        float day = Math.max(0f, Math.min(1f, (SUN[1] - 0.02f) / 0.20f));
        nightK = 1f - day;
        // كسوف الغروب: الشمس المنخفضة أكثر دفئاً وأضعف
        float warm = 1f - Math.min(1f, SUN[1] * 2.2f);
        SUNC[0] = mixf(mixf(3.35f, 0.16f, nightK), 3.35f, 1f - warm * 0.35f);
        SUNC[1] = mixf(mixf(1.95f, 0.20f, nightK), 1.75f, 1f - warm * 0.55f);
        SUNC[2] = mixf(mixf(0.95f, 0.42f, nightK), 0.85f, 1f - warm * 0.35f);
        SKYC[0] = mixf(0.150f, 0.020f, nightK);
        SKYC[1] = mixf(0.185f, 0.028f, nightK);
        SKYC[2] = mixf(0.260f, 0.055f, nightK);
        HAZE[0] = mixf(0.880f, 0.028f, nightK);
        HAZE[1] = mixf(0.615f, 0.042f, nightK);
        HAZE[2] = mixf(0.400f, 0.082f, nightK);
        FOG[0] = HAZE[0]; FOG[1] = HAZE[1]; FOG[2] = HAZE[2];

        // الطقس: يتغيّر كل ٤٥ ثانية بين صحو/مطر/غبار
        if (autoWeather) {
            weatherT += dt;
            if (weatherT > 45f) {
                weatherT = 0f;
                int ph = (int) ((timeSec / 45f) % 4f);
                wetTarget = (ph == 1) ? 1f : 0f;
                sandTarget = (ph == 2) ? 1f : 0f;
            }
        }
        wetK += (wetTarget - wetK) * Math.min(1f, dt * 0.6f);
        sandK += (sandTarget - sandK) * Math.min(1f, dt * 0.6f);
        fogDens = FOGDENS * (1f + sandK * 3.4f) * (1f + wetK * 0.35f);
        windVec[0] = 2.2f + sandK * 9f + wetK * 3f;
        windVec[2] = 0.9f + sandK * 5f;
    }

    /** ثلاث طبقات ظلال متتابعة حول الكاميرا. */
    void renderShadowMaps(float[] cam, float[] target, float fov) {
        if (!shadowsOn || shadowTex == 0 || shadowFbo == 0 || progShadow == 0) {
            cascadeSplit[3] = 0f;
            return;
        }
        // (1) على الجهاز البطيء (مستوى جودة 0) نُحدّث خرائط الظل إطاراً بعد إطار.
        // الشمس ساكنة وحركة الكاميرا في إطار واحد صغيرة، فلا فرق بصرياً، والتوفّر كبير
        // (4 طبقات × تضاريس + سيارات). نخرج قبل أي ربط FBO كي تبقى الحالة والمصفوفات متسقة.
        if (qualityLevel == 0 && (frameNo & 1) == 1 && shadowValid) return;
        float fx = target[0] - cam[0], fy = target[1] - cam[1], fz = target[2] - cam[2];
        float fl = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fl < 1e-4f) { fx = 1f; fy = 0f; fz = 0f; fl = 1f; }
        fx /= fl; fy /= fl; fz /= fl;
        use(progShadow);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo);
        GLES30.glDrawBuffers(1, new int[]{GLES30.GL_NONE}, 0);
        GLES30.glViewport(0, 0, SHADOW_SIZE, SHADOW_SIZE);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        GLES30.glDisable(GLES30.GL_BLEND);
        float[] ident = new float[16];
        Matrix.setIdentityM(ident, 0);
        GLES30.glUniformMatrix4fv(uni("uModel"), 1, false, ident, 0);
        for (int c = 0; c < CASCADES; c++) {
            float end = shadowEnd[c], start = shadowStart[c];
            float mid = (start + end) * 0.5f;
            float radius = (end - start) * 0.60f + 9f;
            cascadeSplit[c] = end;
            float cx = cam[0] + fx * mid, cz = cam[2] + fz * mid;
            float cy = Math.max(0.5f, cam[1] + fy * mid);
            GLES30.glFramebufferTextureLayer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
                    shadowTex, 0, c);
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT);
            Matrix.setLookAtM(lview, 0,
                    cx + SUN[0] * radius * 2.0f, cy + SUN[1] * radius * 2.0f + 2f, cz + SUN[2] * radius * 2.0f,
                    cx, cy, cz, 0f, 1f, 0f);
            Matrix.orthoM(lproj, 0, -radius, radius, -radius, radius, 0.1f, radius * 5.0f);
            Matrix.multiplyMM(lvp, 0, lproj, 0, lview, 0);
            System.arraycopy(lvp, 0, lightVP, c * 16, 16);
            GLES30.glUniformMatrix4fv(uni("uLightVP"), 1, false, lvp, 0);
            if (terrNear != null) terrNear.drawShadow(cam[0], cam[2], end);
            if (terrFar != null && c == CASCADES - 1) terrFar.drawShadow(cam[0], cam[2], end * 1.6f);
            drawCarsShadow();
        }
        cascadeSplit[3] = CASCADES;
        shadowValid = true;
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glDrawBuffers(1, new int[]{GLES30.GL_COLOR_ATTACHMENT0}, 0);
        GLES30.glEnable(GLES30.GL_CULL_FACE);
    }

    /** إسقاط ظل السيارات (هيئات + عجلات) بدون مواد. */
    void drawCarsShadow() {
        if (game == null) return;
        for (Core.Car c : game.cars) {
            int ci = specIndex(c);
            if (gpu[ci] == null) continue;
            if (!nearCamera(c, 130f)) continue;
            float roll = Core.clamp(-c.ay * 0.006f, -0.09f, 0.09f);
            float pitch = Core.clamp(c.ax * 0.005f, -0.07f, 0.07f);
            bodyMatrix(model, c, roll, pitch);
            GLES30.glUniformMatrix4fv(uni("uModel"), 1, false, model, 0);
            GpuModel g = gpu[ci];
            for (int k = 0; k < g.vbo.length; k++) {
                if (g.icount[k] <= 0) continue;
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, g.vbo[k]);
                GLES30.glEnableVertexAttribArray(0);
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0);
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, g.ibo[k]);
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.icount[k], GLES30.GL_UNSIGNED_INT, 0);
            }
        }
    }

    /** مطر: ٧٠٠ قطرة كشرائط رأسية حول الكاميرا (تُزاح معها كل إطار). */
    void buildRain() {
        int n = 700;
        java.nio.FloatBuffer b = java.nio.ByteBuffer.allocateDirect(n * 6 * 9 * 4)
                .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
        java.util.Random r = new java.util.Random(12345);
        for (int i = 0; i < n; i++) {
            float x = (r.nextFloat() * 2f - 1f) * 24f;
            float z = (r.nextFloat() * 2f - 1f) * 24f;
            float y = r.nextFloat() * 20f;
            float len = 0.7f + r.nextFloat() * 0.9f;
            float w = 0.035f + r.nextFloat() * 0.03f;
            float a = 0.18f + r.nextFloat() * 0.32f;
            float ang = r.nextFloat() * 6.2832f;
            float dx = (float) Math.cos(ang) * w, dz = (float) Math.sin(ang) * w;
            // مثلثان يشكّلان شريطاً رأسياً
            putV(b, x - dx, y, z - dz, 0f, 0f, a);
            putV(b, x + dx, y, z + dz, 1f, 0f, a);
            putV(b, x + dx, y - len, z + dz, 1f, 1f, a);
            putV(b, x - dx, y, z - dz, 0f, 0f, a);
            putV(b, x + dx, y - len, z + dz, 1f, 1f, a);
            putV(b, x - dx, y - len, z - dz, 0f, 1f, a);
        }
        b.position(0);
        int[] v = new int[2];
        GLES30.glGenBuffers(1, v, 0);
        rainVbo = v[0];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, rainVbo);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, n * 6 * 9 * 4, b, GLES30.GL_STATIC_DRAW);
        GLES30.glGenVertexArrays(1, v, 0);
        rainVaoB = v[0];
        GLES30.glBindVertexArray(rainVaoB);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, rainVbo);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 36, 0);
        GLES30.glEnableVertexAttribArray(1);
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 36, 12);
        GLES30.glEnableVertexAttribArray(2);
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, 36, 20);
        GLES30.glBindVertexArray(0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        rainN = n * 6;
    }

    static void putV(java.nio.FloatBuffer b, float x, float y, float z, float u, float v, float a) {
        b.put(x).put(y).put(z).put(u).put(v).put(0f).put(0f).put(0f).put(a);
    }

    void drawRain(float[] cam) {
        if (rainVaoB == 0 || progRain == 0 || wetK < 0.04f) return;
        use(progRain);
        GLES30.glUniformMatrix4fv(uni("uProj"), 1, false, proj, 0);
        // نزيح العرض بمقدار موضع الكاميرا لتبقى القطرات حولها دائماً
        float[] v2 = new float[16];
        System.arraycopy(view, 0, v2, 0, 16);
        v2[12] += cam[0]; v2[13] += cam[1]; v2[14] += cam[2];
        GLES30.glUniformMatrix4fv(uni("uView"), 1, false, v2, 0);
        GLES30.glUniform3f(uni("uWind"), windVec[0], 0.4f, windVec[2]);
        GLES30.glUniform3f(uni("uSunC"), SUNC[0], SUNC[1], SUNC[2]);
        GLES30.glUniform3f(uni("uSkyC"), SKYC[0], SKYC[1], SKYC[2]);
        GLES30.glUniform3f(uni("uSun"), SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(uni("uCam"), cam[0], cam[1], cam[2]);
        GLES30.glUniform3f(uni("uHazeC"), HAZE[0], HAZE[1], HAZE[2]);
        GLES30.glUniform1f(uni("uFogD"), fogDens);
        GLES30.glUniform1f(uni("uTime"), timeSec);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glDepthMask(false);
        GLES30.glBindVertexArray(rainVaoB);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, rainN);
        GLES30.glBindVertexArray(0);
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);
    }

    /** طيور: جسم + جناحان، تطير في دوائر فوق البحر. */
    void buildBirds() {
        java.nio.FloatBuffer b = java.nio.ByteBuffer.allocateDirect(18 * 9 * 4)
                .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
        // جسم (مثلثان)
        float[][] body = {
                {0, 0, 0.30f, 0, 0.4f, 1}, {0.055f, 0, -0.10f, 0, 0.4f, 1}, {-0.055f, 0, -0.10f, 0, 0.4f, 1},
                {0, 0.02f, -0.06f, 0, 0.4f, 1}, {0, 0, -0.34f, 0, 0.4f, 1}, {0, -0.02f, -0.06f, 0, 0.4f, 1}};
        for (float[] v : body) b.put(v[0]).put(v[1]).put(v[2]).put(0f).put(v[3]).put(v[4]).put(v[5]).put(0.95f).put(0.93f);
        // جناح أيمن + أيسر (مثلث كل منهما)
        float[][] wing = {
                {0.05f, 0, 0.02f, 1}, {0.10f, 0, -0.10f, 0},
                {0.62f, 0.05f, -0.06f, 0}, {1f, 0.95f, 0.92f, 1}};
        b.put(wing[0][0]).put(wing[0][1]).put(wing[0][2]).put(0.3f).put(wing[0][3]).put(1f).put(1f).put(1f).put(0.95f);
        b.put(wing[1][0]).put(wing[1][1]).put(wing[1][2]).put(0.3f).put(wing[1][3]).put(1f).put(1f).put(1f).put(0.95f);
        b.put(wing[2][0]).put(wing[2][1]).put(wing[2][2]).put(0.3f).put(wing[2][3]).put(1f).put(1f).put(1f).put(0.95f);
        b.put(-wing[0][0]).put(wing[0][1]).put(wing[0][2]).put(-0.3f).put(wing[0][3]).put(1f).put(1f).put(1f).put(0.95f);
        b.put(-wing[2][0]).put(wing[2][1]).put(wing[2][2]).put(-0.3f).put(wing[2][3]).put(1f).put(1f).put(1f).put(0.95f);
        b.put(-wing[1][0]).put(wing[1][1]).put(wing[1][2]).put(-0.3f).put(wing[1][3]).put(1f).put(1f).put(1f).put(0.95f);
        b.position(0);
        int[] v = new int[2];
        GLES30.glGenBuffers(1, v, 0);
        birdVboB = v[0];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, birdVboB);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 18 * 9 * 4, b, GLES30.GL_STATIC_DRAW);
        GLES30.glGenVertexArrays(1, v, 0);
        birdVaoB = v[0];
        GLES30.glBindVertexArray(birdVaoB);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, birdVboB);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 36, 0);
        GLES30.glEnableVertexAttribArray(1);
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 36, 12);
        GLES30.glEnableVertexAttribArray(2);
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, 36, 24);
        GLES30.glBindVertexArray(0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        birdCountB = 14;
    }

    void drawBirds(float[] cam) {
        if (birdVaoB == 0 || progBird == 0) return;
        use(progBird);
        GLES30.glUniformMatrix4fv(uni("uProj"), 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uni("uView"), 1, false, view, 0);
        GLES30.glUniform3f(uni("uSun"), SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(uni("uSunC"), SUNC[0], SUNC[1], SUNC[2]);
        GLES30.glUniform3f(uni("uSkyC"), SKYC[0], SKYC[1], SKYC[2]);
        GLES30.glUniform3f(uni("uCam"), cam[0], cam[1], cam[2]);
        GLES30.glUniform3f(uni("uHazeC"), HAZE[0], HAZE[1], HAZE[2]);
        GLES30.glUniform1f(uni("uFogD"), fogDens);
        GLES30.glUniform1f(uni("uTime"), timeSec);
        GLES30.glUniform1f(uni("uNight"), nightK);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        GLES30.glBindVertexArray(birdVaoB);
        float[] nm = new float[9];
        // 3.3: كان السرب 14 طائراً على نصف قطر واحد وارتفاع شبه ثابت ⇒ يظهر كسطر نقاط
        //      عبر السماء (الخط المنقّط في الفيديو). الآن مجموعتان متفاوتتان بعيداً وعالياً.
        for (int i = 0; i < birdCountB; i++) {
            float ph = (float) i / birdCountB;
            // مواضع شبه عشوائية ثابتة (hash) بدل حلقة منتظمة
            float h1 = hash01(i * 12.9898f + 4.1f);
            float h2 = hash01(i * 78.233f + 11.7f);
            float h3 = hash01(i * 39.425f + 2.3f);
            float t = timeSec * (0.055f + h1 * 0.035f) + ph * 6.2832f;
            float rad = 110f + h2 * 90f;
            float bx = cam[0] + (float) Math.cos(t) * rad + (h1 - 0.5f) * 70f;
            float bz = cam[2] + (float) Math.sin(t) * rad + (h2 - 0.5f) * 70f;
            float by = 42f + h3 * 45f + (float) Math.sin(timeSec * 0.5f + ph * 4f) * 3.2f;
            float flap = (float) Math.sin(timeSec * 6.2f + ph * 5f);
            float sc = 1.1f + h3 * 0.9f;
            Matrix.setIdentityM(model, 0);
            Matrix.translateM(model, 0, bx, by, bz);
            Matrix.rotateM(model, 0, (float) Math.toDegrees(-t) - 90f, 0, 1, 0);
            Matrix.scaleM(model, 0, 1.6f * sc, (1.0f + flap * 0.55f) * sc, 1.6f * sc);
            GLES30.glUniformMatrix4fv(uni("uModel"), 1, false, model, 0);
            normalMat3(model, nm);
            GLES30.glUniformMatrix3fv(uni("uNrmM"), 1, false, nm, 0);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 18);
        }
        GLES30.glBindVertexArray(0);
        GLES30.glEnable(GLES30.GL_CULL_FACE);
    }

    /** يحسب موضع الشمس على الشاشة (لشعلة العدسة) ومدى قوة البلوم/التمويه الحراري. */
    void updateSunScreen(float[] cam, float[] fwd) {
        sunScreen[2] = 0f;
        float l = (float) Math.sqrt(SUN[0] * SUN[0] + SUN[1] * SUN[1] + SUN[2] * SUN[2]);
        float sx = SUN[0] / l, sy = SUN[1] / l, sz = SUN[2] / l;
        float fx = fwd[0], fy = fwd[1], fz = fwd[2];
        float d = sx * fx + sy * fy + sz * fz;
        if (d <= 0.05f) return;
        // إسقاط تقريبي كافٍ للشعلة
        float rx = -fz, rz = fx;
        float rl = (float) Math.hypot(rx, rz);
        if (rl < 1e-4f) { rx = 1; rz = 0; rl = 1; }
        rx /= rl; rz /= rl;
        float ux = sy * rz * 0 - 0, uy = 1;   // up تقريبي
        float px = sx * rx + sz * rz;
        float py = sy;
        float aspect = (float) wpx / Math.max(1, hpx);
        float tanH = (float) Math.tan(Math.toRadians(game.fov) * 0.5);
        float sxp = px / (tanH * aspect * Math.max(d, 0.15f));
        float syp = py / (tanH * Math.max(d, 0.15f));
        float vig = Core.clamp(1.0f - Math.max(Math.abs(sxp), Math.abs(syp)) * 0.75f, 0f, 1f);
        sunScreen[0] = 0.5f + sxp * 0.5f;
        sunScreen[1] = 0.5f + syp * 0.5f;
        sunScreen[2] = Core.clamp(d * 1.25f, 0f, 1f) * vig;
    }

    /** يرسم التضاريس الحقيقية (قريبة + بعيدة) ثم سطح الأسفلت الحقيقي. */
    void drawTerrain(float[] cam, float[] fr) {
        if (progTerr == 0) return;
        GLES30.glDisable(GLES30.GL_CULL_FACE);        // تضاريس مفتوحة + تنّورة مقطوعة
        use(progTerr);
        setCommon();
        GLES30.glUniformMatrix4fv(tuProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(tuView, 1, false, view, 0);
        GLES30.glUniform3f(tuSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(tuCam, cam[0], cam[1], cam[2]);
        GLES30.glUniform3f(tuFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(tuFogD, fogDens);
        bindTerrTex();
        float dirX = Math.abs(game.camTarget[0] - cam[0]) + Math.abs(game.camTarget[2] - cam[2]);
        float ddx = 0, ddz = 0;
        if (dirX > 1e-4f) {
            ddx = (game.camTarget[0] - cam[0]);
            ddz = (game.camTarget[2] - cam[2]);
            float l = (float) Math.sqrt(ddx * ddx + ddz * ddz);
            ddx /= l; ddz /= l;
        }
        // التضاريس
        GLES30.glUniform1f(tuMode, 0f);
        if (terrFar != null) terrFar.draw(cam[0], cam[2], ddx, ddz, fr);
        if (terrNear != null) terrNear.draw(cam[0], cam[2], ddx, ddz, fr);
        // الأسفلت
        if (roadVao != 0) {
            GLES30.glUniform1f(tuMode, 1f);
            GLES30.glBindVertexArray(roadVao);
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, roadCount, GLES30.GL_UNSIGNED_SHORT, 0);
            GLES30.glBindVertexArray(0);
        }
        GLES30.glEnable(GLES30.GL_CULL_FACE);
    }

    void bindTerrTex() {
        int[] ids = {texGroundA, texGroundN, texRockA, texRockN, texRoadA, texRoadN,
                texSandA != 0 ? texSandA : texGroundA, texSandN != 0 ? texSandN : texGroundN};
        int[] loc = {tuTA, tuTB, tuTC, tuTD, tuTE, tuTF, tuTG, tuTH};
        for (int i = 0; i < 8; i++) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[i]);
            GLES30.glUniform1i(loc[i], i);
        }
    }

    /* ---- آثار الإطارات ---- */
    void addSkidY(float x0, float z0, float x1, float z1, float w, float alpha, float yBase) {
        addSkidImpl(x0, z0, x1, z1, w, alpha, yBase);
    }

    void addSkidImpl(float x0, float z0, float x1, float z1, float w, float alpha, float yBase) {
        if (HEADLESS) return;
        float dx = x1 - x0, dz = z1 - z0;
        float len = (float) Math.hypot(dx, dz);
        if (len < 0.02f || len > 6f) return;
        float nx = -dz / len * w * 0.5f, nz = dx / len * w * 0.5f;
        float y = yBase + 0.03f;
        float a = Core.clamp(alpha, 0.05f, 0.55f);
        float[] v = {
                x0 + nx, y, z0 + nz, 0f, 0f, a,
                x1 + nx, y, z1 + nz, 0f, 1f, a,
                x1 - nx, y, z1 - nz, 1f, 1f, a,
                x0 + nx, y, z0 + nz, 0f, 0f, a,
                x1 - nx, y, z1 - nz, 1f, 1f, a,
                x0 - nx, y, z0 - nz, 1f, 0f, a,
        };
        int slot = skidCursor;
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skidVbo);
        skidBuf.position(slot * 36);
        skidBuf.put(v);
        skidBuf.position(slot * 36);
        skidBuf.limit((slot + 1) * 36);
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, slot * 36 * 4, 36 * 4, skidBuf);
        skidBuf.limit(skidBuf.capacity());
        skidCursor = (slot + 1) % skidCapQuads;
        skidWritten = Math.min(skidCapQuads, Math.max(skidWritten, slot + 1));
    }

    void drawSkids() {
        if (skidVbo == 0 || progSkid == 0 || skidWritten == 0) return;
        use(progSkid); setCommon();
        GLES30.glUniformMatrix4fv(skProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(skView, 1, false, view, 0);
        GLES30.glUniform3f(skCam, game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniform3f(skFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(skFogD, fogDens);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skidVbo);
        int st = 6 * 4;
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, st, 0);
        GLES30.glEnableVertexAttribArray(1);
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, st, 12);
        GLES30.glEnableVertexAttribArray(2);
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, st, 20);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glDepthMask(false);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, skidWritten * 6);
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    /* ---- برامج وموارد إضافية (ظل ناعم/آثار إطارات/نبات/سائق) ---- */
    int progSoft, progVeg, progSkid;
    int soProj, soView, soCam, soFogC, soFogD, soSoft;
    int skProj, skView, skCam, skFogC, skFogD;
    int veProj, veView, veSun, veCam, veFogC, veFogD, veTex;
    int softVbo, softCapVerts = 6000, softN = 0;
    java.nio.FloatBuffer softBuf;
    int vegVbo = 0, vegCount = 0, texVeg = 0;
    int skidWritten = 0;
    final float[] frustum = new float[24];
    final float[] vpTmp = new float[16];
    final Driver[] drivers = new Driver[3];
    final MeshBuilder drvMb = new MeshBuilder();
    int drvVbo = 0;
    java.nio.FloatBuffer drvBuf;

    float[] camArr = new float[3];
    int carIdxCounter = 0;

    /* ================= ظلال ناعمة + دخان (شيدر بقناع إشعاعي) ================= */
    void softQuad(float cx, float cy, float cz, float rx, float rz, float yaw,
                  float r, float g, float b, float a) {
        if (softN + 6 > softCapVerts) return;
        float ch = (float) Math.cos(yaw), sh = (float) Math.sin(yaw);
        // ‏المحوران: أمام (sh,ch) ويسار (ch,-sh)
        float ax = sh * rz, az = ch * rz, bx = ch * rx, bz = -sh * rx;
        float[] px = {cx - ax - bx, cx - ax + bx, cx + ax + bx, cx + ax - bx};
        float[] pz = {cz - az - bz, cz - az + bz, cz + az + bz, cz + az - bz};
        int[] order = {0, 1, 2, 0, 2, 3};
        float[] uu = {0f, 1f, 1f, 0f, 1f, 0f};
        float[] vv = {0f, 0f, 1f, 0f, 1f, 1f};
        for (int i = 0; i < 6; i++) {
            int k = order[i];
            softBuf.put(px[k]); softBuf.put(cy); softBuf.put(pz[k]);
            softBuf.put(uu[i]); softBuf.put(vv[i]);
            softBuf.put(r); softBuf.put(g); softBuf.put(b); softBuf.put(a);
        }
        softN += 6;
    }

    /** سحابة مواجِهة للكاميرا (غبار/دخان) — ليست مسطّحة على الأرض. */
    void softBillboard(float cx, float cy, float cz, float rad, float r, float g, float b, float a) {
        if (softN + 6 > softCapVerts) return;
        float[] cm = game != null ? game.cam : camArr;
        float vx = cx - cm[0], vy = cy - cm[1], vz = cz - cm[2];
        float vl = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (vl < 1e-3f) return;
        vx /= vl; vy /= vl; vz /= vl;
        // يمين = v × up
        float ux = 0f, uy = 1f, uz = 0f;
        float rx = vy * uz - vz * uy, ry = vz * ux - vx * uz, rz = vx * uy - vy * ux;
        float rl = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (rl < 1e-4f) { rx = 1f; ry = 0f; rz = 0f; rl = 1f; }
        rx /= rl; ry /= rl; rz /= rl;
        float upx = ry * vz - rz * vy, upy = rz * vx - rx * vz, upz = rx * vy - ry * vx;
        float[] px = {cx - rx * rad - upx * rad, cx + rx * rad - upx * rad,
                cx + rx * rad + upx * rad, cx - rx * rad + upx * rad};
        float[] py = {cy - ry * rad - upy * rad, cy + ry * rad - upy * rad,
                cy + ry * rad + upy * rad, cy - ry * rad + upy * rad};
        float[] pz = {cz - rz * rad - upz * rad, cz + rz * rad - upz * rad,
                cz + rz * rad + upz * rad, cz - rz * rad + upz * rad};
        int[] order = {0, 1, 2, 0, 2, 3};
        float[] uu = {0f, 1f, 1f, 0f, 1f, 0f};
        float[] vv = {1f, 1f, 0f, 1f, 0f, 0f};
        for (int i = 0; i < 6; i++) {
            int k = order[i];
            softBuf.put(px[k]); softBuf.put(py[k]); softBuf.put(pz[k]);
            softBuf.put(uu[i]); softBuf.put(vv[i]);
            softBuf.put(r); softBuf.put(g); softBuf.put(b); softBuf.put(a);
        }
        softN += 6;
    }

    /** يرسم كل الظلال الناعمة — يُستدعى قبل السيارات. */
    void drawShadows() {
        if (progSoft == 0 || game.player == null) return;
        softBuf.clear();
        softN = 0;
        // ظل طويل ناعم باتجاه الشمس المنخفضة (10°): 4 طبقات متلاشية
        float sunY = Math.max(0.10f, SUN[1]);
        float len = Math.min(8.0f, 1.25f / sunY);
        float dx0 = -SUN[0], dz0 = -SUN[2];
        float dl = (float) Math.sqrt(dx0 * dx0 + dz0 * dz0);
        if (dl < 1e-4f) { dx0 = 1; dz0 = 0; dl = 1; }
        dx0 /= dl; dz0 /= dl;
        float shadowYaw = (float) Math.atan2(dx0, dz0);
        for (Core.Car c : game.cars) {
            float y = c.y + 0.035f;
            // نواة ملامسة داكنة تحت الهيكل
            softQuad(c.x, y, c.z, 1.35f, 2.55f, c.h, 0.012f, 0.012f, 0.018f, 0.80f);
            for (int k = 0; k < 4; k++) {
                float t = (k + 0.5f) / 4f;
                float ox = c.x + dx0 * len * t, oz = c.z + dz0 * len * t;
                float rx = 1.30f + t * 1.05f;
                float rz = len * 0.16f * (1f + t * 0.45f);
                float a = 0.46f * (1f - t * 0.82f);
                softQuad(ox, y - 0.004f - k * 0.002f, oz, rx, rz, shadowYaw,
                        0.02f, 0.02f, 0.03f, a);
            }
        }
        flushSoft(false);
    }

    /** يرسم السائق المجسّم داخل كل سيارة قريبة (يدان على المقود، قدمان على الدواسات). */
    void drawDrivers() {
        if (drvVbo == 0 || game.player == null) return;
        GLES30.glUseProgram(progMain);
        GLES30.glUniformMatrix4fv(uProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uView, 1, false, view, 0);
        GLES30.glUniform3f(uSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(uCam, game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniform3f(uFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(uFogD, fogDens);
        GLES30.glUniform1f(uUnlit, 0f);
        GLES30.glUniform1f(uSpec, 0.08f);
        for (Core.Car c : game.cars) {
            if (!nearCamera(c, 16f)) continue;
            int ci = specIndex(c);
            Driver d = drivers[ci];
            if (d == null) {
                d = new Driver();
                Gltf.Node nd = (gpu[ci] != null) ? gpu[ci].m.node("Steering_Wheel") : null;
                if (nd != null) d.setWheel(nd.t[0], nd.t[1], nd.t[2]);
                d.fitShifter();
                drivers[ci] = d;
            }
            boolean hideHead = c.isPlayer && game.camMode == 1;
            float roll = c.bodyRoll();
            float pitch2 = c.bodyPitch();
            bodyMatrix(model, c, roll, pitch2);
            drvMb.n = 0;
            d.build(drvMb, c, hideHead);
            if (drvMb.n == 0) continue;
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, drvVbo);
            drvBuf.clear();
            int cnt = Math.min(drvMb.n, drvBuf.capacity());
            drvBuf.put(drvMb.data, 0, cnt);
            drvBuf.position(0);
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, cnt * 4, drvBuf, GLES30.GL_DYNAMIC_DRAW);
            bindMesh(drvVbo);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, cnt / 9);
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    /** دخان الإطارات — يُستدعى بعد السيارات. */
    void drawSmoke() {
        if (progSoft == 0 || game.player == null || game.smokeN == 0) return;
        softBuf.clear();
        softN = 0;
        for (int i = 0; i < game.smokeN; i++) {
            float[] sm = game.smoke[i];
            float life = sm[8] > 0.001f ? sm[5] / sm[8] : 1f;   // 0..1
            float sz = sm[6] * (0.45f + life * 2.15f);
            float a = Math.max(0f, 1f - life) * Math.max(0f, 1f - life) * 0.50f;
            float gg = sm[7];
            if (gg < 0.60f) {
                // غبار رمل صحراوي دافئ
                softBillboard(sm[0], sm[1], sm[2], sz, 0.66f * sm[7] * 1.35f,
                        0.54f * sm[7] * 1.30f, 0.39f * sm[7] * 1.22f, a);
            } else {
                // دخان إطارات رمادي فاتح
                softBillboard(sm[0], sm[1], sm[2], sz, gg * 1.02f, gg * 1.02f, gg, a * 0.9f);
            }
        }
        flushSoft(false);
    }

    void flushSoft(boolean depthWrite) {
        if (softN == 0) return;
        softBuf.position(0);
        use(progSoft); setCommon();
        GLES30.glUniformMatrix4fv(soProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(soView, 1, false, view, 0);
        GLES30.glUniform3f(soCam, game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniform3f(soFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(soFogD, fogDens);
        GLES30.glUniform1f(soSoft, 1f);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, softVbo);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, softN * 9 * 4, softBuf, GLES30.GL_DYNAMIC_DRAW);
        int st = 9 * 4;
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, st, 0);
        GLES30.glEnableVertexAttribArray(1);
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, st, 12);
        GLES30.glEnableVertexAttribArray(2);
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, st, 20);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glDepthMask(depthWrite);
        GLES30.glDepthFunc(GLES30.GL_LEQUAL);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, softN);
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    /* ================= الشجر (Poly Haven) ================= */

    static float hash2(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >> 13)) * 1274126177;
        h = h ^ (h >> 16);
        return (h & 0x7fffffff) / (float) 0x7fffffff;
    }

    static float vnoise(float x, float z) {
        int xi = (int) Math.floor(x), zi = (int) Math.floor(z);
        float fx = x - xi, fz = z - zi;
        fx = fx * fx * (3 - 2 * fx); fz = fz * fz * (3 - 2 * fz);
        float a = hash2(xi, zi), b = hash2(xi + 1, zi), c2 = hash2(xi, zi + 1), d = hash2(xi + 1, zi + 1);
        return (a * (1 - fx) + b * fx) * (1 - fz) + (c2 * (1 - fx) + d * fx) * fz;
    }

    /** يزرع غابات الصنوبر الحقيقية على سفوح الوادي (قريبة + بعيدة) بعيداً عن الأسفلت. */
    void buildVegetation() {
        if (terrNear == null) return;
        texVeg = loadTex("world/tex/veg_atlas.png", true);
        if (texVeg == 0) return;
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texVeg);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        java.util.ArrayList<Float> buf = new java.util.ArrayList<>();
        int planted = plant(buf, terrNear, 16f, 860f, 6, 1f);
        if (terrFar != null) planted += plant(buf, terrFar, 44f, 1750f, 24, 1.25f);
        int nf = buf.size();
        if (nf == 0) return;
        float[] arr = new float[nf];
        for (int i = 0; i < nf; i++) arr[i] = buf.get(i);
        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0);
        vegVbo = b[0];
        vegCount = nf / 6;
        FloatBuffer fb = ByteBuffer.allocateDirect(nf * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(arr).position(0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vegVbo);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, nf * 4, fb, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        modelStatus += ("نبات صحراوي " + planted + " · ");
    }

    int plant(java.util.ArrayList<Float> buf, Terrain terr, float step, float half, int stride, float scale) {
        int planted = 0;
        for (float z = -half; z <= half; z += step) {
            for (float x = -half; x <= half; x += step) {
                int ix = (int) (x / step), iz = (int) (z / step);
                float jx = x + (hash2(ix, iz) - 0.5f) * step * 0.95f;
                float jz = z + (hash2(ix + 977, iz - 331) - 0.5f) * step * 0.95f;
                float forest = vnoise(jx / 210f, jz / 210f) * 0.65f + vnoise(jx / 70f, jz / 70f) * 0.35f;
                float dens = Core.clamp((forest - 0.40f) * 1.55f, 0f, 1f);
                if (hash2(ix + 51, iz + 17) > dens * 0.92f) continue;
                float y = terr.heightAt(jx, jz);
                if (Float.isNaN(y)) continue;
                float hx = terr.heightAt(jx + step * 0.5f, jz), hz = terr.heightAt(jx, jz + step * 0.5f);
                if (Float.isNaN(hx) || Float.isNaN(hz)) continue;
                float slope = Math.max(Math.abs(hx - y), Math.abs(hz - y)) / (step * 0.5f);
                if (slope > 0.85f) continue;
                float dmin = 1e9f;
                for (int i = 0; i < track.N; i += stride) {
                    float ddx = track.PX[i] - jx, ddz = track.PZ[i] - jz;
                    float dd = ddx * ddx + ddz * ddz;
                    if (dd < dmin) dmin = dd;
                }
                dmin = (float) Math.sqrt(dmin);
                float near = Math.max(15f, step * 0.9f);
                if (dmin < near) continue;
                if (dmin < near * 2f && hash2(ix - 91, iz + 44) > 0.45f) continue;
                // ---- نوع النبات: 0 صبار، 1 أغاف، 2 شجيرة، 3 عشب جاف — داخل أطلس 2×2
                float kindR = hash2(ix * 11, iz * 13);
                int kind = kindR < 0.11f ? 0 : (kindR < 0.24f ? 1 : (kindR < 0.52f ? 2 : 3));
                float hgt, wid;
                if (kind == 0) {                    // ساجوارو
                    hgt = (3.4f + hash2(ix * 3, iz * 7) * 5.2f) * scale;
                    wid = hgt * 0.40f;
                } else if (kind == 1) {             // أغاف
                    hgt = (0.9f + hash2(ix * 3, iz * 7) * 1.1f) * scale;
                    wid = hgt * 1.75f;
                } else if (kind == 2) {             // شجيرة
                    hgt = (0.7f + hash2(ix * 3, iz * 7) * 1.0f) * scale;
                    wid = hgt * 1.45f;
                } else {                            // عشب
                    hgt = (0.35f + hash2(ix * 3, iz * 7) * 0.65f) * scale;
                    wid = hgt * 1.15f;
                }
                float tint = 0.72f + hash2(ix + 7, iz + 13) * 0.50f;
                float rot = hash2(ix - 5, iz + 29) * 6.2831f;
                float by = y - 0.10f;
                float cu0 = (kind == 1 || kind == 3) ? 0.5f : 0.0f;
                float cv0 = (kind >= 2) ? 0.5f : 0.0f;
                for (int k = 0; k < 3; k++) {
                    double ang = rot + k * Math.PI / 3.0;
                    float ax = (float) Math.cos(ang) * wid * 0.5f;
                    float az = (float) Math.sin(ang) * wid * 0.5f;
                    float[] vx = {jx - ax, jx + ax, jx + ax, jx - ax, jx + ax, jx - ax};
                    float[] vy = {by, by, by + hgt, by, by + hgt, by + hgt};
                    float[] vz = {jz - az, jz + az, jz + az, jz - az, jz + az, jz - az};
                    float[] tu = {cu0, cu0 + 0.5f, cu0 + 0.5f, cu0, cu0 + 0.5f, cu0};
                    float[] tv = {cv0 + 0.5f, cv0 + 0.5f, cv0, cv0 + 0.5f, cv0, cv0};
                    for (int q = 0; q < 6; q++) {
                        buf.add(vx[q]); buf.add(vy[q]); buf.add(vz[q]);
                        buf.add(tu[q]); buf.add(tv[q]); buf.add(tint);
                    }
                }
                planted++;
            }
        }
        return planted;
    }

    void drawVegetation(float[] cam) {
        if (vegVbo == 0 || texVeg == 0 || vegCount == 0) return;
        GLES30.glDisable(GLES30.GL_CULL_FACE);        // بطاقات نبات ثنائية الوجه
        use(progVeg);
        setCommon();
        GLES30.glUniformMatrix4fv(veProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(veView, 1, false, view, 0);
        GLES30.glUniform3f(veSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(veCam, cam[0], cam[1], cam[2]);
        GLES30.glUniform3f(veFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(veFogD, fogDens);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texVeg);
        GLES30.glUniform1i(veTex, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vegVbo);
        int st = 6 * 4;
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, st, 0);
        GLES30.glEnableVertexAttribArray(1);
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, st, 12);
        GLES30.glEnableVertexAttribArray(2);
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, st, 20);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vegCount);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        GLES30.glEnable(GLES30.GL_CULL_FACE);
    }

    /** العناصر التي تحجب رؤية السائق داخل الكابينة (تُشطب فقط في نمط الكابينة). */
    boolean cockpitOccluder(Gltf.Mat mt, Core.Car c) {
        if (game == null || game.camMode != 1 || c == null || !c.isPlayer || mt == null) return false;
        String n = mt.name == null ? "" : mt.name;
        return n.startsWith("Seat") || n.startsWith("Headliner") || n.startsWith("Skin")
                || n.startsWith("Carpet") || n.startsWith("Belt");
    }

    /** ظل تلامس ناعم تحت السيارة (كان غائباً تماماً ⇒ السيارة تبدو معلّقة بصرياً). */
    void drawContactShadows(List<Core.Car> cars) {
        if (progSoft == 0) return;
        use(progSoft);
        GLES30.glUniformMatrix4fv(soProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(soView, 1, false, view, 0);
        GLES30.glUniform1f(uni("uSoft"), 0.15f);
        GLES30.glUniform1f(uni("uTime"), timeSec);
        GLES30.glUniform3f(uni("uCam"), game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniform3f(uni("uSunC"), SUNC[0], SUNC[1], SUNC[2]);
        GLES30.glUniform3f(uni("uSkyC"), SKYC[0], SKYC[1], SKYC[2]);
        GLES30.glUniform3f(uni("uHazeC"), HAZE[0], HAZE[1], HAZE[2]);
        GLES30.glUniform1f(uni("uFogD"), fogDens);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glDepthMask(false);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        for (Core.Car c : cars) {
            if (!nearCamera(c, 120f)) continue;
            float up = 0.02f + Math.min(0.06f, Math.abs(c.y - game.track.yAt(c.s)));
            float rx = 2.55f, rz = 4.15f;              // رقعة بيضاوية أطول من عرض السيارة قليلاً
            float sy = c.y + up;                       // فوق الإسفلت قليلاً لتفادي التبادل
            float ch = (float) Math.cos(c.h), sh2 = (float) Math.sin(c.h);
            float[] quad = new float[6 * 9];
            int q = 0;
            for (int k = 0; k < 6; k++) {
                float lx = ((k == 0 || k == 3 || k == 5) ? -1f : 1f) * rx;
                float lz = ((k == 0 || k == 1 || k == 3) ? -1f : 1f) * rz;
                float wx = c.x + ch * lx + sh2 * lz;
                float wz = c.z - sh2 * lx + ch * lz;
                quad[q++] = wx; quad[q++] = sy; quad[q++] = wz;
                quad[q++] = (lx / rx) * 0.5f + 0.5f; quad[q++] = (lz / rz) * 0.5f + 0.5f;
                quad[q++] = 0f; quad[q++] = 0f; quad[q++] = 0f; quad[q++] = 0.62f;
            }
            java.nio.FloatBuffer fb = java.nio.ByteBuffer.allocateDirect(quad.length * 4)
                    .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
            fb.put(quad).position(0);
            int[] vv = new int[2];
            GLES30.glGenVertexArrays(1, vv, 0);
            GLES30.glGenBuffers(1, vv, 1);
            GLES30.glBindVertexArray(vv[0]);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vv[1]);
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.length * 4, fb, GLES30.GL_STREAM_DRAW);
            int st = 9 * 4;
            GLES30.glEnableVertexAttribArray(0);
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, st, 0);
            GLES30.glEnableVertexAttribArray(1);
            GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, st, 12);
            GLES30.glEnableVertexAttribArray(2);
            GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, st, 20);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6);
            GLES30.glBindVertexArray(0);
            GLES30.glDeleteVertexArrays(1, vv, 0);
            GLES30.glDeleteBuffers(1, vv, 1);
        }
        GLES30.glEnable(GLES30.GL_CULL_FACE);
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);
    }

    void drawCarsAndFx() {
        List<Core.Car> cars = game.cars;
        drawShadows();
        drawContactShadows(cars);

        // --- السيارات
        List<Core.Car> list = cars;
        // (أ) النماذج الواقعية — تمريرة معتمة
        use(progCar); setCommon();
        GLES30.glUniformMatrix4fv(cuProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(cuView, 1, false, view, 0);
        GLES30.glUniform3f(cuSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(cuCam, game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniform3f(cuFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(cuFogD, fogDens);
        GLES30.glUniform1f(cuAlpha, 1f);
        if (texSky != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texSky);
            GLES30.glUniform1i(cuSky, 1);
        }
        for (Core.Car c : list) {
            int ci = specIndex(c);
            if (gpu[ci] == null) continue;
            if (!nearCamera(c, 95f)) continue;
            float roll = c.bodyRoll();
            float pitch2 = c.bodyPitch();
            bodyMatrix(model, c, roll, pitch2);
            curCar = c;
            drawGltfCar(ci, c, model, 0);
            curCar = null;
        }
        // (ب) الزجاج والشفاف
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glDepthMask(false);
        for (Core.Car c : list) {
            int ci = specIndex(c);
            if (gpu[ci] == null) continue;
            if (!nearCamera(c, 95f)) continue;
            float roll = c.bodyRoll();
            float pitch2 = c.bodyPitch();
            bodyMatrix(model, c, roll, pitch2);
            curCar = c;
            drawGltfCar(ci, c, model, 1);
            curCar = null;
        }
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);

        // (ج) البديل الإجرائي للسيارات البعيدة أو إذا فشل تحميل النموذج
        use(progMain); setCommon();
        GLES30.glUniformMatrix4fv(uProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uView, 1, false, view, 0);
        GLES30.glUniform3f(uSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(uCam, game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniform3f(uFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(uFogD, fogDens);
        GLES30.glUniform1f(uUnlit, 0f);
        GLES30.glUniform1f(uSpec, 1.15f);
        for (Core.Car c : list) {
            if (c.isPlayer && game.hoodCam) continue;
            int ci = specIndex(c);
            if (gpu[ci] != null && nearCamera(c, 95f)) continue;
            float roll = Core.clamp(-c.ay * 0.006f, -0.09f, 0.09f);
            float pitch = Core.clamp(c.ax * 0.005f, -0.07f, 0.07f);
            bodyMatrix(model, c, roll, pitch);
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0);
            bindMesh(carBodyVbo[ci]);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, carBodyCount[ci]);

            float L = c.spec.wheelbase, a2 = L * 0.47f, b2 = L * 0.53f, tw2 = c.spec.tw;
            float wx = tw2 / 2 + 0.02f;
            float[][] wh = {{wx, a2, 1}, {-wx, a2, 1}, {wx, -b2, 0}, {-wx, -b2, 0}};
            for (float[] w : wh) {
                float st2 = w[2] > 0.5f ? c.steerAngle : 0;
                wheelMatrix(model, c, w[0], w[1], st2, c.spin[w[0] > 0 ? 0 : 1]);
                GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0);
                bindMesh(carWheelVbo[ci]);
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, carWheelCount[ci]);
            }
        }
        drawDrivers();
        drawSmoke();
    }

    int specIndex(Core.Car c) {
        for (int k = 0; k < 3; k++) if (Core.Spec.CARS[k] == c.spec) return k;
        return 0;
    }

    boolean nearCamera(Core.Car c, float d) {
        float dx = c.x - game.cam[0], dz = c.z - game.cam[2];
        return dx * dx + dz * dz < d * d;
    }

    /* ================= تحميل مجسمات glTF ================= */
    public void loadCarModels() {
        StringBuilder st = new StringBuilder();
        for (int ci = 0; ci < 3; ci++) {
            try {
                java.io.InputStream in = assets.open(MODEL_FILES[ci]);
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(4 << 20);
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
                in.close();
                Gltf.Model m = Gltf.load(bo.toByteArray());
                models[ci] = m;
                gpu[ci] = uploadModel(m);
                // خرائط التفاصيل المكثّفة (بديل المسح الليزري)
                String base = MODEL_FILES[ci].substring(0, MODEL_FILES[ci].length() - 4);
                String hi = base.replace("cars/", "cars/hi/");
                texHiNrm[ci] = loadTexScaled(hi + "_nrm.jpg", 1024);
                texHiCav[ci] = loadTexScaled(hi + "_cav.jpg", 1024);
                st.append(ci).append(":").append(m.totalTris()).append("t ");
            } catch (Throwable e) {
                st.append(ci).append(":FAIL(").append(e.getMessage()).append(") ");
                gpu[ci] = null;
            }
        }
        modelStatus = st.toString();
    }

    GpuModel uploadModel(Gltf.Model m) {
        GpuModel g = new GpuModel();
        g.m = m;
        int np = 0;
        for (Gltf.Mesh me : m.meshes) np += me.prims.length;
        g.vbo = new int[np];
        g.ibo = new int[np];
        g.icount = new int[np];
        g.matOf = new int[np];
        int k = 0;
        java.nio.FloatBuffer fb = null;
        java.nio.IntBuffer ib = null;
        int[] bb = new int[2];
        for (Gltf.Mesh me : m.meshes) {
            for (Gltf.Prim p : me.prims) {
                java.nio.ByteBuffer vb = java.nio.ByteBuffer.allocateDirect(p.v.length * 4)
                        .order(java.nio.ByteOrder.nativeOrder());
                fb = vb.asFloatBuffer();
                fb.put(p.v).position(0);
                GLES30.glGenBuffers(1, bb, 0);
                g.vbo[k] = bb[0];
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, g.vbo[k]);
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, p.v.length * 4, fb, GLES30.GL_STATIC_DRAW);

                java.nio.ByteBuffer ibb = java.nio.ByteBuffer.allocateDirect(p.idx.length * 4)
                        .order(java.nio.ByteOrder.nativeOrder());
                ib = ibb.asIntBuffer();
                ib.put(p.idx).position(0);
                GLES30.glGenBuffers(1, bb, 0);
                g.ibo[k] = bb[0];
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, g.ibo[k]);
                GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.idx.length * 4, ib, GLES30.GL_STATIC_DRAW);

                g.icount[k] = p.icount;
                g.matOf[k] = p.material;
                k++;
            }
        }
        // النصوص
        g.tex = new int[m.images.length];
        for (int i = 0; i < m.images.length; i++) {
            g.tex[i] = 0;
            if (m.images[i] == null) continue;
            try {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
                android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeByteArray(m.images[i], 0, m.images[i].length, o);
                if (bm == null) continue;
                GLES30.glGenTextures(1, bb, 0);
                g.tex[i] = bb[0];
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, g.tex[i]);
                android.opengl.GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bm, 0);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT);
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
                bm.recycle();
            } catch (Throwable ignored) { }
        }
        // ترتيب: معتم أولاً ثم شفاف
        int no = 0, nb = 0;
        for (int i = 0; i < np; i++) {
            Gltf.Mat mm = (g.matOf[i] >= 0 && g.matOf[i] < m.mats.length) ? m.mats[g.matOf[i]] : null;
            if (mm != null && mm.alphaMode == 2) nb++; else no++;
        }
        g.opaque = new int[no];
        g.blend = new int[nb];
        no = nb = 0;
        for (int i = 0; i < np; i++) {
            Gltf.Mat mm = (g.matOf[i] >= 0 && g.matOf[i] < m.mats.length) ? m.mats[g.matOf[i]] : null;
            if (mm != null && mm.alphaMode == 2) g.blend[nb++] = i; else g.opaque[no++] = i;
        }
        return g;
    }

    /** يرسم سيارة بمجسم glTF كامل — pass: 0 معتم، 1 شفاف */
    /** يرفع انبعاجات السيارة (مساحة الجسم) إلى شيدر الرسم. */
    void uploadDents(Core.Car c, float[] bodyM) {
        float[] inv = new float[16];
        invertM(bodyM, inv);
        float[] dents = new float[8 * 4], depths = new float[8];
        int n = Math.min(8, c.dentN);
        for (int i = 0; i < n; i++) {
            // من العالم إلى مساحة الجسم
            float wx = c.dentX[i], wy = c.dentY[i], wz = c.dentZ[i];
            float bx = inv[0] * wx + inv[4] * wy + inv[8] * wz + inv[12];
            float by = inv[1] * wx + inv[5] * wy + inv[9] * wz + inv[13];
            float bz = inv[2] * wx + inv[6] * wy + inv[10] * wz + inv[14];
            dents[i * 4] = bx; dents[i * 4 + 1] = by; dents[i * 4 + 2] = bz;
            dents[i * 4 + 3] = c.dentR[i];
            depths[i] = c.dentD[i];
        }
        GLES30.glUniform4fv(uni("uDent"), 8, dents, 0);
        GLES30.glUniform1fv(uni("uDentDepth"), 8, depths, 0);
        GLES30.glUniform1i(uni("uDentN"), n);
        GLES30.glUniform1f(uni("uCrack"), c.glassCrack);
        GLES30.glUniform1f(uni("uBodyDent"), Core.clamp(c.damageTotal, 0f, 1f));
    }

    void drawGltfCar(int ci, Core.Car c, float[] bodyM, int pass) {
        GpuModel g = gpu[ci];
        Gltf.Model m = g.m;
        int[] order = (pass == 0) ? g.opaque : g.blend;
        if (order.length == 0) return;
        uploadDents(c, bodyM);
        float[] nm = new float[9];
        GLES30.glUniformMatrix4fv(cuModel, 1, false, bodyM, 0);
        normalMat3(bodyM, nm);
        GLES30.glUniformMatrix3fv(cuNrm, 1, false, nm, 0);
        drawRange(g, 0, m.meshes[0].prims.length, order);

        // ---- المقود الحقيقي في المجسم يدور مع التوجيه (نفس اتجاه عجلة القيادة)
        Gltf.Node sw = m.node("Steering_Wheel");
        if (sw != null && sw.mesh > 0) {
            float[] wm = new float[16];
            Matrix.setIdentityM(wm, 0);
            Matrix.translateM(wm, 0, sw.t[0], sw.t[1], sw.t[2]);
            float ang = (float) -Math.toDegrees(c.steerAngle * Driver.RATIO);
            float ax = 0f, ay = -(float) Math.sin(Driver.TILT), az = (float) Math.cos(Driver.TILT);
            Matrix.rotateM(wm, 0, ang, ax, ay, az);
            float[] full = new float[16];
            Matrix.multiplyMM(full, 0, bodyM, 0, wm, 0);
            GLES30.glUniformMatrix4fv(cuModel, 1, false, full, 0);
            normalMat3(full, nm);
            GLES30.glUniformMatrix3fv(cuNrm, 1, false, nm, 0);
            int b0 = 0;
            for (int mi = 0; mi < sw.mesh; mi++) b0 += m.meshes[mi].prims.length;
            drawRange(g, b0, m.meshes[sw.mesh].prims.length, order);
        }

        String[] wn = {"Wheel_FL", "Wheel_FR", "Wheel_RL", "Wheel_RR"};
        for (int w = 0; w < 4; w++) {
            Gltf.Node nd = m.node(wn[w]);
            if (nd == null || nd.mesh <= 0) continue;
            boolean front = w < 2;
            float steer = front ? c.steerAngle : 0f;
            float spin = front ? c.spin[0] : c.spin[2];
            // 3.3: العجلة تتبع سطح الطريق فعلياً — إزاحة رأسية من تعليق السيارة
            float dy = c.wheelPlantDyAt(nd.t[0], nd.t[1], nd.t[2], w,
                    c.bodyRollVis, c.bodyPitchVis);
            float[] wm = new float[16];
            Matrix.setIdentityM(wm, 0);
            Matrix.translateM(wm, 0, nd.t[0], nd.t[1] + dy, nd.t[2]);
            Matrix.rotateM(wm, 0, (float) Math.toDegrees(steer), 0, 1, 0);
            Matrix.rotateM(wm, 0, (float) Math.toDegrees(spin), 1, 0, 0);
            float[] full = new float[16];
            Matrix.multiplyMM(full, 0, bodyM, 0, wm, 0);
            GLES30.glUniformMatrix4fv(cuModel, 1, false, full, 0);
            normalMat3(full, nm);
            GLES30.glUniformMatrix3fv(cuNrm, 1, false, nm, 0);
            int b0 = 0;
            for (int mi = 0; mi < nd.mesh; mi++) b0 += m.meshes[mi].prims.length;
            drawRange(g, b0, m.meshes[nd.mesh].prims.length, order);
        }
    }

    void drawRange(GpuModel g, int k0, int count, int[] order) {
        for (int q = 0; q < order.length; q++) {
            int k = order[q];
            if (k >= k0 && k < k0 + count) drawPrim(g, k, null);
        }
    }

    void drawPrim(GpuModel g, int k, Core.Car c) {
        Gltf.Mat mt = (g.matOf[k] >= 0 && g.matOf[k] < g.m.mats.length) ? g.m.mats[g.matOf[k]] : null;
        // مواد المجسم المعلَّمة doubleSided (زجاج/جلد) تُرسم بلا إقصاء، والباقي بإقصاء الخلفي
        // داخل الكابينة: نشطب عناصر تحجب الرؤية (مقعد/سقف/جلد) لسيارة اللاعب فقط
        if (cockpitOccluder(mt, c)) return;
        boolean twoSided = mt != null && mt.doubleSided;
        if (twoSided) GLES30.glDisable(GLES30.GL_CULL_FACE);
        else GLES30.glEnable(GLES30.GL_CULL_FACE);
        float[] bc = mt == null ? new float[]{0.7f, 0.7f, 0.72f, 1} : mt.baseColor;
        int img = mt == null ? -1 : mt.baseImage;
        boolean hasTex = img >= 0 && img < g.tex.length && g.tex[img] != 0;
        GLES30.glUniform4f(cuBase, bc[0], bc[1], bc[2], bc[3]);
        GLES30.glUniform1f(cuHasTex, hasTex ? 1f : 0f);
        GLES30.glUniform1f(cuMetal, mt == null ? 0.2f : mt.metallic);
        GLES30.glUniform1f(cuRough, mt == null ? 0.6f : mt.roughness);
        GLES30.glUniform1f(cuCutoff, mt == null ? 0f : (mt.alphaMode == 1 ? mt.alphaCutoff : 0f));
        String mn = mt == null || mt.name == null ? "" : mt.name;
        boolean isPaint = mn.startsWith("Paint");
        boolean isGlass = mn.startsWith("Glass") || mn.startsWith("Lens") || mn.startsWith("Screens");
        boolean isLamp = mn.startsWith("Lamp_Red") || mn.startsWith("LED") || mn.startsWith("Lens_Red")
                || mn.startsWith("Frit");
        boolean isCarbon = mn.startsWith("Carbon") || mn.startsWith("Piano") || mn.startsWith("Mesh_Hex");
        boolean clear = isPaint || isGlass;
        GLES30.glUniform1f(cuClear, clear ? 1f : 0f);
        boolean broken = false;
        if (curCar != null && (isLamp || isGlass)) {
            String low = mn.toLowerCase();
            if (isLamp) {
                // أي مصباح مكسور ⇒ نُطفئ مجموعة المصابيح الملائمة
                broken = curCar.lightBroken[0] || curCar.lightBroken[1]
                        || curCar.lightBroken[2] || curCar.lightBroken[3];
            }
            if (low.contains("lens") || low.contains("lamp") || low.contains("led")) {
                broken = curCar.lightBroken[0] || curCar.lightBroken[1]
                        || curCar.lightBroken[2] || curCar.lightBroken[3];
            }
        }
        GLES30.glUniform1f(uni("uLightBroken"), broken ? 1f : 0f);
        GLES30.glUniform1f(cuEmisK, (isLamp && !broken) ? 1f : 0f);
        float emisK = 0f;
        float[] e = mt == null ? null : mt.emissive;
        GLES30.glUniform3f(cuEmis, e == null ? 0f : e[0], e == null ? 0f : e[1], e == null ? 0f : e[2]);
        // طلاء اللاعب: برتقالي معدني (clearcoat) — والخصوم يحتفظون بطلاء مجسماتهم
        boolean playerPaint = isPaint && curCar != null && curCar.isPlayer;
        GLES30.glUniform1f(cuPaintOn, playerPaint ? 1f : 0f);
        GLES30.glUniform4f(cuPaint, PAINT[0], PAINT[1], PAINT[2], PAINT[3]);
        if (isCarbon) {
            GLES30.glUniform1f(cuMetal, 0.55f);
            GLES30.glUniform1f(cuRough, 0.34f);
            GLES30.glUniform4f(cuBase, 0.045f, 0.046f, 0.050f, 1f);
            GLES30.glUniform1f(cuHasTex, 0f);
        } else if (isPaint && !playerPaint) {
            GLES30.glUniform1f(cuMetal, 0.62f);
            GLES30.glUniform1f(cuRough, 0.26f);
        } else if (isGlass) {
            GLES30.glUniform1f(cuMetal, 0.10f);
            GLES30.glUniform1f(cuRough, 0.06f);
        } else if (isLamp) {
            GLES30.glUniform1f(cuEmisK, 1f);
        }
        if (hasTex) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, g.tex[img]);
            GLES30.glUniform1i(cuTex, 0);
        }
        // تفاصيل السطح عالية الكثافة (نسيج 2 = نواظم، 3 = تجاويف)
        int ci2 = specIndexFor(g);
        boolean hiOk = ci2 >= 0 && texHiNrm[ci2] != 0 && texHiCav[ci2] != 0;
        GLES30.glUniform1f(uni("uDetail"), hiOk ? detailK : 0f);
        if (hiOk) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texHiNrm[ci2]);
            GLES30.glUniform1i(uni("uNrmMap"), 2);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE3);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texHiCav[ci2]);
            GLES30.glUniform1i(uni("uCavMap"), 3);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, g.vbo[k]);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0);
        GLES30.glEnableVertexAttribArray(1);
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 32, 12);
        GLES30.glEnableVertexAttribArray(2);
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 32, 24);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, g.ibo[k]);
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.icount[k], GLES30.GL_UNSIGNED_INT, 0);
    }

    int specIndexFor(GpuModel g) {
        for (int i = 0; i < gpu.length; i++) if (gpu[i] == g) return i;
        return -1;
    }

    /** سرعة اللاعب (كم/س) — تُستخدم لتعطيل تأثيرات الحركة عند الوقوف. */
    float playerSpeed() {
        if (game == null || game.player == null) return 0f;
        return Math.abs(game.player.kmh());
    }

    static float hash01(float x) {
        float v = (float) Math.sin(x) * 43758.5453f;
        return v - (float) Math.floor(v);
    }

    static void normalMat3(float[] m4, float[] out) {
        // مقلوب منقول للمصفوفة 3×3
        float a = m4[0], b = m4[1], cc = m4[2];
        float d = m4[4], e = m4[5], f = m4[6];
        float g2 = m4[8], h = m4[9], i = m4[10];
        float det = a * (e * i - f * h) - d * (b * i - cc * h) + g2 * (b * f - cc * e);
        if (Math.abs(det) < 1e-9f) det = 1;
        float id = 1f / det;
        out[0] = (e * i - f * h) * id; out[1] = (cc * h - b * i) * id; out[2] = (b * f - cc * e) * id;
        out[3] = (f * g2 - d * i) * id; out[4] = (a * i - cc * g2) * id; out[5] = (cc * d - a * f) * id;
        out[6] = (d * h - e * g2) * id; out[7] = (b * g2 - a * h) * id; out[8] = (a * e - b * d) * id;
    }

    void bodyMatrix(float[] out, Core.Car c, float roll, float pitch) {
        c.bodyRollVis = roll;
        c.bodyPitchVis = pitch;
        Matrix.setIdentityM(out, 0);
        // 3.3: أصل الجسم = سطح الإسفلت المرئي، منخفضاً بمقدار انضغاط التعليق (غطس/قرفصاء حقيقي)
        // أصل الجسم = سطح الإسفلت تماماً (كان +0.02) ناقص انضغاط التعليق
        Matrix.translateM(out, 0, c.x, c.y - c.avgComp(), c.z);
        Matrix.rotateM(out, 0, (float) Math.toDegrees(c.h), 0, 1, 0);
        Matrix.rotateM(out, 0, (float) Math.toDegrees(roll), 0, 0, 1);
        Matrix.rotateM(out, 0, (float) Math.toDegrees(pitch), 1, 0, 0);
    }

    void wheelMatrix(float[] out, Core.Car c, float lx, float lz, float steer, float spin) {
        Matrix.setIdentityM(out, 0);
        float sh = (float) Math.sin(c.h), ch = (float) Math.cos(c.h);
        float px = c.x - lx * ch + lz * sh;
        float pz = c.z + lx * sh + lz * ch;
        float slope = track.slopeAt(c.s);
        Matrix.translateM(out, 0, px, c.y + c.spec.wheelR, pz);
        Matrix.rotateM(out, 0, (float) Math.toDegrees(c.h + steer), 0, 1, 0);
        Matrix.rotateM(out, 0, (float) Math.toDegrees(spin), 1, 0, 0);
        Matrix.rotateM(out, 0, (float) Math.toDegrees(-slope), 1, 0, 0);
    }

    static void invertM(float[] m, float[] inv) {
        float[] r = new float[16];
        Matrix.invertM(r, 0, m, 0);
        System.arraycopy(r, 0, inv, 0, 16);
    }
}
