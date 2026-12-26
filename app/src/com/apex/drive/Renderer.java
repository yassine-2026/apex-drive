package com.apex.drive;

import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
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
    private int uProj, uView, uModel, uSun, uCam, uFogC, uFogD, uUnlit, uSpec;
    private int suInvVP, suSun;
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

    static final float[] SUN = {0.42f, 0.34f, 0.86f};
    static final float[] FOG = {0.92f, 0.70f, 0.52f};
    static final float FOGDENS = 0.00060f;

    Core.Track track;
    Game game;
    static boolean HEADLESS = false;   // للاختبار على JVM بدون GL

    /* ===== مجسمات glTF الواقعية ===== */
    public static final String[] MODEL_FILES = {
            "cars/hot-hatchback.glb", "cars/rear-engine-sports-coupe.glb", "cars/mid-engine-supercar.glb"};
    public Gltf.Model[] models = new Gltf.Model[3];
    GpuModel[] gpu = new GpuModel[3];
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
    static final String VS_MAIN = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec3 aNrm;\n" +
            "layout(location=2) in vec3 aCol;\n" +
            "uniform mat4 uProj,uView,uModel;\n" +
            "out vec3 vN; out vec3 vC; out vec3 vW;\n" +
            "void main(){ vec4 w=uModel*vec4(aPos,1.0); vW=w.xyz;\n" +
            "  vN=mat3(uModel)*aNrm; vC=aCol; gl_Position=uProj*uView*w; }";

    static final String FS_MAIN = "#version 300 es\n" +
            "precision highp float;\n" +
            "in vec3 vN; in vec3 vC; in vec3 vW;\n" +
            "uniform vec3 uSun,uCam,uFogC; uniform float uFogD,uUnlit,uSpec;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec3 base=vC;\n" +
            "  vec3 col;\n" +
            "  if(uUnlit>0.5){ col=base; }\n" +
            "  else{\n" +
            "    vec3 N=normalize(vN); vec3 L=normalize(uSun);\n" +
            "    vec3 Vv=normalize(uCam-vW);\n" +
            "    if(dot(N,Vv)<0.0) N=-N;\n" +
            "    float ndl=max(dot(N,L),0.0);\n" +
            "    vec3 skyC=vec3(0.42,0.50,0.68), grdC=vec3(0.22,0.17,0.12);\n" +
            "    vec3 amb=mix(grdC,skyC,N.y*0.5+0.5)*1.02;\n" +
            "    float fill=max(dot(N,normalize(vec3(-L.x,0.30,-L.z))),0.0);\n" +
            "    vec3 V=Vv; vec3 H=normalize(L+V);\n" +
            "    float sp=pow(max(dot(N,H),0.0),48.0)*uSpec;\n" +
            "    col=base*(amb+ndl*vec3(1.55,1.16,0.80)*1.30+fill*vec3(0.30,0.34,0.44))\n" +
            "        +vec3(1.0,0.86,0.62)*sp;\n" +
            "    float fres=pow(1.0-max(dot(N,Vv),0.0),4.0);\n" +
            "    vec3 refl=mix(vec3(0.30,0.30,0.34),vec3(1.02,0.70,0.42),0.60);\n" +
            "    col=mix(col,refl,clamp(fres*uSpec*0.72,0.0,0.45));\n" +
            "  }\n" +
            "  float d=length(uCam-vW);\n" +
            "  float f=1.0-exp(-pow(d*uFogD,2.0));\n" +
            "  col=mix(col,uFogC,clamp(f,0.0,0.97));\n" +
            "  oc=vec4(col,1.0);\n" +
            "}";

    static final String VS_SKY = "#version 300 es\n" +
            "layout(location=0) in vec2 aPos;\n" +
            "uniform mat4 uInvVP; out vec3 vDir;\n" +
            "void main(){ vec4 p=uInvVP*vec4(aPos,1.0,1.0); vDir=p.xyz/p.w; gl_Position=vec4(aPos,0.9999,1.0); }";

    static final String FS_SKY = "#version 300 es\n" +
            "precision highp float;\n" +
            "in vec3 vDir; uniform vec3 uSunDir; out vec4 oc;\n" +
            "void main(){\n" +
            "  vec3 d=normalize(vDir);\n" +
            "  float h=clamp(d.y,-1.0,1.0);\n" +
            "  vec3 zen=vec3(0.10,0.20,0.46);\n" +
            "  vec3 hor=vec3(1.05,0.62,0.34);\n" +
            "  vec3 low=vec3(0.42,0.30,0.24);\n" +
            "  vec3 col = h>0.0 ? mix(hor,zen,pow(h,0.48)) : mix(hor,low,pow(-h,0.40));\n" +
            "  float s=max(dot(d,normalize(uSunDir)),0.0);\n" +
            "  col += vec3(1.0,0.72,0.42)*pow(s,900.0)*2.4;\n" +
            "  col += vec3(1.0,0.60,0.32)*pow(s,14.0)*0.34;\n" +
            "  col += vec3(1.0,0.52,0.26)*pow(s,3.0)*0.10;\n" +
            "  oc=vec4(col,1.0);\n" +
            "}";

    static final String VS_CAR = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec3 aNrm;\n" +
            "layout(location=2) in vec2 aUV;\n" +
            "uniform mat4 uProj,uView,uModel; uniform mat3 uNrmM;\n" +
            "out vec3 vN; out vec3 vW; out vec2 vUV;\n" +
            "void main(){ vec4 w=uModel*vec4(aPos,1.0); vW=w.xyz; vN=uNrmM*aNrm; vUV=aUV;\n" +
            "  gl_Position=uProj*uView*w; }";

    static final String FS_CAR = "#version 300 es\n" +
            "precision highp float;\n" +
            "in vec3 vN; in vec3 vW; in vec2 vUV;\n" +
            "uniform vec3 uSun,uCam,uFogC,uEmis;\n" +
            "uniform float uFogD,uMetal,uRough,uAlpha,uCutoff,uHasTex;\n" +
            "uniform vec4 uBase; uniform sampler2D uTex;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec4 texel = uHasTex>0.5 ? texture(uTex,vUV) : vec4(1.0);\n" +
            "  vec4 base = uBase*texel;\n" +
            "  float a = base.a*uAlpha;\n" +
            "  if(a < uCutoff) discard;\n" +
            "  vec3 N=normalize(vN); vec3 V=normalize(uCam-vW);\n" +
            "  if(dot(N,V)<0.0) N=-N;\n" +
            "  vec3 L=normalize(uSun);\n" +
            "  float ndl=max(dot(N,L),0.0);\n" +
            "  float metal=clamp(uMetal,0.0,1.0), rough=clamp(uRough,0.07,1.0);\n" +
            "  vec3 F0=mix(vec3(0.045),base.rgb,metal);\n" +
            "  float NdotV=max(dot(N,V),0.0);\n" +
            "  vec3 F=F0+(vec3(1.0)-F0)*pow(1.0-NdotV,5.0);\n" +
            "  vec3 R=reflect(-V,N);\n" +
            "  float up=clamp(R.y*0.5+0.5,0.0,1.0);\n" +
            "  vec3 env=mix(vec3(0.40,0.27,0.19),vec3(0.52,0.64,0.92),up);\n" +
            "  env+=vec3(1.0,0.72,0.42)*pow(max(dot(R,L),0.0),20.0)*1.6;\n" +
            "  vec3 diff=base.rgb*(1.0-metal*0.85);\n" +
            "  float shin=exp2(11.0*(1.0-rough));\n" +
            "  vec3 H=normalize(L+V);\n" +
            "  float spec=pow(max(dot(N,H),0.0),shin)*(shin+8.0)/22.0;\n" +
            "  vec3 col=diff*(0.30+0.60*ndl)*vec3(1.08,1.00,0.90)\n" +
            "          +diff*vec3(0.10,0.12,0.18)*max(N.y,0.0)\n" +
            "          +F*env*(1.15-rough*0.5)\n" +
            "          +vec3(1.0,0.90,0.72)*spec*0.6*(0.35+0.65*metal)\n" +
            "          +uEmis;\n" +
            "  float d=length(uCam-vW);\n" +
            "  float f=1.0-exp(-pow(d*uFogD,2.0));\n" +
            "  col=mix(col,uFogC,clamp(f,0.0,0.97));\n" +
            "  oc=vec4(col,a);\n" +
            "}";

    static int compile(String vs, String fs) {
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
    }

    /* ================= دورة الحياة ================= */
    @Override public void onSurfaceCreated(GL10 gl, EGLConfig cfg) {
        if (HEADLESS) return;
        GLES30.glClearColor(FOG[0], FOG[1], FOG[2], 1f);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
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

        progSky = compile(VS_SKY, FS_SKY);
        suInvVP = GLES30.glGetUniformLocation(progSky, "uInvVP");
        suSun = GLES30.glGetUniformLocation(progSky, "uSunDir");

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
    }

    @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
        wpx = w; hpx = h;
        GLES30.glViewport(0, 0, w, h);
        float aspect = (float) w / Math.max(1, h);
        Matrix.perspectiveM(proj, 0, 62f, aspect, 0.25f, 4200f);
    }

    @Override public void onDrawFrame(GL10 gl) {
        game.update();
        draw(game.cam, game.camTarget, game.fov);
    }

    /* ================= بناء العالم ================= */
    MeshBuilder worldMesh;
    void buildWorld() {
        MeshBuilder mb = buildWorldMesh();
        worldCount = mb.n / 9;
        worldVbo = upload(mb.data, mb.n);
    }

    public MeshBuilder buildWorldMesh() {
        MeshBuilder mb = new MeshBuilder();
        Core.Track t = track;
        Random rnd = new Random(20260715L);

        // ---- الأرض المحيطة: شرائط تتبع الحلبة (تضاريس متناسقة)
        float[] col = new float[3];
        int STEP = 3;                       // كل 3 عينات ≈ 6 م
        float[] laterals = {12f, 16f, 21f, 28f, 37f, 50f, 68f, 92f, 125f, 170f, 230f, 310f};
        for (int i = 0; i < t.N; i += STEP) {
            int j = (i + STEP) % t.N;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                for (int k = 0; k < laterals.length - 1; k++) {
                    float l0 = laterals[k] * sgn, l1 = laterals[k + 1] * sgn;
                    float y0 = t.PY[i], y1 = t.PY[j];
                    float h0 = hillside(t, i, l0), h1 = hillside(t, j, l0);
                    float h2 = hillside(t, i, l1), h3 = hillside(t, j, l1);
                    float shade = 0.90f + 0.14f * (float) Math.sin(i * 0.31 + k * 1.7);
                    float n = (float) Math.sin(i * 0.09 + k * 2.3) * 0.5f + 0.5f;
                    float n2 = (float) Math.sin(i * 0.023 - k * 0.9) * 0.5f + 0.5f;
                    float tt = Math.min(1f, Math.abs(l1) / 310f);
                    float r = lerp(lerp(0.58f, 0.33f, Math.min(1f, tt * 3.2f)), 0.44f, Math.max(0f, tt - 0.55f) * 2.2f);
                    float g = lerp(lerp(0.47f, 0.36f, Math.min(1f, tt * 3.2f)), 0.28f, Math.max(0f, tt - 0.55f) * 2.2f);
                    float bl = lerp(lerp(0.29f, 0.20f, Math.min(1f, tt * 3.2f)), 0.21f, Math.max(0f, tt - 0.55f) * 2.2f);
                    float nz = 0.86f + 0.22f * n * n2;
                    col[0] = r * nz * shade; col[1] = g * nz * shade; col[2] = bl * nz * shade;
                    float[] a = {t.PX[i] + t.NX[i] * l0, y0 + h0, t.PZ[i] + t.NZ[i] * l0};
                    float[] b = {t.PX[j] + t.NX[j] * l0, y1 + h1, t.PZ[j] + t.NZ[j] * l0};
                    float[] c = {t.PX[j] + t.NX[j] * l1, y1 + h3, t.PZ[j] + t.NZ[j] * l1};
                    float[] d = {t.PX[i] + t.NX[i] * l1, y0 + h2, t.PZ[i] + t.NZ[i] * l1};
                    mb.quad(a, b, c, d, col);
                }
            }
        }

        // ---- الأسفلت + الحواف + الخطوط
        float hw = t.half, cb = t.curb, y = 0.02f;
        for (int i = 0; i < t.N; i++) {
            int j = (i + 1) % t.N;
            float y0 = t.PY[i] + y, y1 = t.PY[j] + y;
            float sh = 0.92f + 0.08f * (float) Math.sin(i * 0.7f);
            col[0] = 0.255f * sh; col[1] = 0.250f * sh; col[2] = 0.255f * sh;   // أسفلت
            float[] aL = {t.PX[i] + t.NX[i] * hw, y0, t.PZ[i] + t.NZ[i] * hw};
            float[] aR = {t.PX[i] - t.NX[i] * hw, y0, t.PZ[i] - t.NZ[i] * hw};
            float[] bL = {t.PX[j] + t.NX[j] * hw, y1, t.PZ[j] + t.NZ[j] * hw};
            float[] bR = {t.PX[j] - t.NX[j] * hw, y1, t.PZ[j] - t.NZ[j] * hw};
            mb.quad(aL, bL, bR, aR, col);

            // حواف مسننة (أحمر/أبيض)
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float i0 = hw * sgn, i1 = (hw + cb) * sgn;
                boolean red = (i / 4) % 2 == 0;
                float[] cc = red ? new float[]{0.62f, 0.16f, 0.14f} : new float[]{0.86f, 0.85f, 0.82f};
                float[] p0 = {t.PX[i] + t.NX[i] * i0, t.PY[i] + 0.05f, t.PZ[i] + t.NZ[i] * i0};
                float[] p1 = {t.PX[j] + t.NX[j] * i0, t.PY[j] + 0.05f, t.PZ[j] + t.NZ[j] * i0};
                float[] p2 = {t.PX[j] + t.NX[j] * i1, t.PY[j] + 0.04f, t.PZ[j] + t.NZ[j] * i1};
                float[] p3 = {t.PX[i] + t.NX[i] * i1, t.PY[i] + 0.04f, t.PZ[i] + t.NZ[i] * i1};
                mb.quad(p0, p1, p2, p3, cc);
            }
            // خطوط بيضاء على الحافتين
            if (true) {
                for (int sgn = -1; sgn <= 1; sgn += 2) {
                    float w = 0.22f;
                    float i0 = (hw - w) * sgn, i1 = hw * sgn;
                    float[] wc = {0.90f, 0.90f, 0.86f};
                    float[] p0 = {t.PX[i] + t.NX[i] * i0, t.PY[i] + 0.035f, t.PZ[i] + t.NZ[i] * i0};
                    float[] p1 = {t.PX[j] + t.NX[j] * i0, t.PY[j] + 0.035f, t.PZ[j] + t.NZ[j] * i0};
                    float[] p2 = {t.PX[j] + t.NX[j] * i1, t.PY[j] + 0.035f, t.PZ[j] + t.NZ[j] * i1};
                    float[] p3 = {t.PX[i] + t.NX[i] * i1, t.PY[i] + 0.035f, t.PZ[i] + t.NZ[i] * i1};
                    mb.quad(p0, p1, p2, p3, wc);
                }
            }
            // خط منتصف متقطع أصفر
            if ((i / 6) % 2 == 0) {
                float w = 0.16f;
                float[] yc = {0.92f, 0.78f, 0.30f};
                float[] p0 = {t.PX[i] + t.NX[i] * w, t.PY[i] + 0.035f, t.PZ[i] + t.NZ[i] * w};
                float[] p1 = {t.PX[j] + t.NX[j] * w, t.PY[j] + 0.035f, t.PZ[j] + t.NZ[j] * w};
                float[] p2 = {t.PX[j] - t.NX[j] * w, t.PY[j] + 0.035f, t.PZ[j] - t.NZ[j] * w};
                float[] p3 = {t.PX[i] - t.NX[i] * w, t.PY[i] + 0.035f, t.PZ[i] - t.NZ[i] * w};
                mb.quad(p0, p1, p2, p3, yc);
            }
        }

        // ---- الحواجز
        for (int i = 0; i < t.N; i += 2) {
            int j = (i + 2) % t.N;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float o = t.wall * sgn;
                float yaw = (float) Math.atan2(t.TX[i], t.TZ[i]);
                float[] cc = ((i / 10) % 2 == 0)
                        ? new float[]{0.70f, 0.16f, 0.14f} : new float[]{0.82f, 0.82f, 0.80f};
                mb.boxRot(t.PX[i] + t.NX[i] * o, t.PY[i] + 0.42f, t.PZ[i] + t.NZ[i] * o,
                        t.step * 2.6f, 0.84f, 0.26f, yaw, cc);
                mb.boxRot(t.PX[i] + t.NX[i] * o, t.PY[i] + 0.88f, t.PZ[i] + t.NZ[i] * o,
                        t.step * 2.6f, 0.07f, 0.32f, yaw, new float[]{0.55f, 0.56f, 0.58f});
            }
        }

        // ---- منصة البداية
        {
            int i = 0;
            float yaw = (float) Math.atan2(t.TX[i], t.TZ[i]);
            float px = t.PX[i], pz = t.PZ[i], py = t.PY[i];
            float cs = (float) Math.cos(yaw), sn = (float) Math.sin(yaw);
            for (int sgn : new int[]{-1, 1}) {
                float ox = t.NX[i] * 10.2f * sgn, oz = t.NZ[i] * 10.2f * sgn;
                mb.boxRot(px + ox, py + 4.6f, pz + oz, 0.46f, 9.2f, 0.46f, yaw, new float[]{0.78f, 0.79f, 0.80f});
            }
            // عارضة علوية + لافتة
            mb.boxRot(px, py + 8.7f, pz, 20.8f, 0.55f, 0.55f, yaw, new float[]{0.78f, 0.79f, 0.80f});
            mb.boxRot(px, py + 7.55f, pz, 13.0f, 1.55f, 0.22f, yaw, new float[]{0.06f, 0.08f, 0.12f});
            mb.boxRot(px, py + 7.62f, pz + 0.10f, 11.6f, 0.75f, 0.06f, yaw, new float[]{0.95f, 0.70f, 0.24f});
            // خط بداية/نهاية مربّع
            for (int k = 0; k < 16; k++) {
                for (int row = 0; row < 2; row++) {
                    float l0 = -t.half + k * (2 * t.half / 16f), l1 = l0 + (2 * t.half / 16f);
                    float a0 = l0, a1 = l1;
                    boolean white = ((k + row) % 2) == 0;
                    float[] cc = white ? new float[]{0.95f, 0.95f, 0.93f} : new float[]{0.07f, 0.07f, 0.08f};
                    float yy = t.PY[i] + 0.05f;
                    float[] p0 = {px + t.NX[i] * a0 - t.TX[i] * 0.55f + t.TX[i] * row * 1.1f, yy, pz + t.NZ[i] * a0 - t.TZ[i] * 0.55f + t.TZ[i] * row * 1.1f};
                    float[] p1 = {px + t.NX[i] * a1 - t.TX[i] * 0.55f + t.TX[i] * row * 1.1f, yy, pz + t.NZ[i] * a1 - t.TZ[i] * 0.55f + t.TZ[i] * row * 1.1f};
                    float[] p2 = {px + t.NX[i] * a1 - t.TX[i] * 0.55f + t.TX[i] * (row + 1) * 1.1f, yy, pz + t.NZ[i] * a1 - t.TZ[i] * 0.55f + t.TZ[i] * (row + 1) * 1.1f};
                    float[] p3 = {px + t.NX[i] * a0 - t.TX[i] * 0.55f + t.TX[i] * (row + 1) * 1.1f, yy, pz + t.NZ[i] * a0 - t.TZ[i] * 0.55f + t.TZ[i] * (row + 1) * 1.1f};
                    mb.quad(p0, p1, p2, p3, cc);
                }
            }
        }

        // ---- أشجار وصخور على الجانبين
        for (int i = 0; i < t.N; i += 7) {
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                if (rnd.nextFloat() < 0.45f) continue;
                float off = (16f + rnd.nextFloat() * 120f) * sgn;
                float px = t.PX[i] + t.NX[i] * off, pz = t.PZ[i] + t.NZ[i] * off;
                float py = t.PY[i] + hillside(t, i, off);
                float h = 3.5f + rnd.nextFloat() * 5.5f;
                if (rnd.nextFloat() < 0.7f) {
                    // شجرة
                    mb.cylinder(px, py, pz, 0.16f, h * 0.45f, 3, new float[]{0.24f, 0.16f, 0.10f}, 1);
                    float gr = 0.85f + rnd.nextFloat() * 0.3f;
                    for (int k = 0; k < 3; k++) {
                        float rr = (1.9f - k * 0.45f) * gr;
                        float yy = py + h * 0.35f + k * h * 0.22f;
                        mb.boxRot(px, yy, pz, rr, h * 0.30f, rr, rnd.nextFloat() * 3f,
                                new float[]{0.14f * gr, 0.30f * gr, 0.12f * gr});
                    }
                } else {
                    // صخرة
                    float s = 2.2f + rnd.nextFloat() * 4.5f;
                    mb.boxRot(px, py + s * 0.3f, pz, s, s * 0.75f, s * 0.85f, rnd.nextFloat() * 3f,
                            new float[]{0.42f, 0.30f, 0.22f});
                }
            }
        }

        // ---- مدرجات على المقاطع المستقيمة
        for (int i = 0; i < t.N; i += 260) {
            int sgn = (i / 260) % 2 == 0 ? 1 : -1;
            float off = (46f) * sgn;
            float px = t.PX[i] + t.NX[i] * off, pz = t.PZ[i] + t.NZ[i] * off;
            float yaw = (float) Math.atan2(t.TX[i], t.TZ[i]);
            float gy = t.PY[i] + hillside(t, i, off);
            mb.boxRot(px, gy + 2.6f, pz, 16f, 5.2f, 26f, yaw, new float[]{0.34f, 0.35f, 0.40f});
            mb.boxRot(px, gy + 5.6f, pz, 17f, 0.6f, 27f, yaw, new float[]{0.62f, 0.20f, 0.18f});
            for (int k = 0; k < 5; k++)
                mb.boxRot(px + t.NX[i] * off * 0.06f, gy + 0.6f + k * 1.05f, pz + t.NZ[i] * off * 0.06f,
                        15f, 0.32f, 24f, yaw, new float[]{0.44f + 0.03f * k, 0.45f + 0.03f * k, 0.48f + 0.03f * k});
        }

        // ---- أرضية بعيدة (تمنع انقطاع الأفق)
        {
            float[] radii = {310f, 620f, 1100f, 1800f, 2700f};
            int segs = 72;
            for (int a = 0; a < segs; a++) {
                double a0 = Math.PI * 2 * a / segs, a1 = Math.PI * 2 * (a + 1) / segs;
                for (int k = 0; k < radii.length - 1; k++) {
                    float r0 = radii[k], r1 = radii[k + 1];
                    float t0 = k / (float) radii.length, t1 = (k + 1) / (float) radii.length;
                    float c0 = 0.52f - 0.20f * t0, c1 = 0.52f - 0.20f * t1;
                    float[] cc = {c0, c0 * 0.80f, c0 * 0.58f};
                    float y0 = -9f + (k == 0 ? 6f : 0f) - t0 * 3f;
                    float y1 = -9f - t1 * 3f;
                    float x0 = (float) Math.cos(a0) * r0, z0 = (float) Math.sin(a0) * r0;
                    float x1 = (float) Math.cos(a1) * r0, z1 = (float) Math.sin(a1) * r0;
                    float x0b = (float) Math.cos(a0) * r1, z0b = (float) Math.sin(a0) * r1;
                    float x1b = (float) Math.cos(a1) * r1, z1b = (float) Math.sin(a1) * r1;
                    mb.quad(new float[]{x0, y0, z0}, new float[]{x0b, y1, z0b},
                            new float[]{x1b, y1, z1b}, new float[]{x1, y0, z1}, cc);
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

    void buildFarRing() {
        // حلقة جبال بعيدة (صور ظلية)
        MeshBuilder mb = farMesh = new MeshBuilder();
        int segs = 128;
        float R0 = 2600f, R1 = 3400f;
        Random rnd = new Random(7);
        for (int i = 0; i < segs; i++) {
            double a0 = Math.PI * 2 * i / segs, a1 = Math.PI * 2 * (i + 1) / segs;
            float h = 120f + 190f * (float) Math.abs(Math.sin(i * 0.7) * Math.cos(i * 0.31));
            float[] c = {0.36f, 0.31f, 0.34f};
            float x0 = (float) Math.cos(a0) * R0, z0 = (float) Math.sin(a0) * R0;
            float x1 = (float) Math.cos(a1) * R0, z1 = (float) Math.sin(a1) * R0;
            float x0b = (float) Math.cos(a0) * R1, z0b = (float) Math.sin(a0) * R1;
            float x1b = (float) Math.cos(a1) * R1, z1b = (float) Math.sin(a1) * R1;
            mb.quad(new float[]{x0, -20, z0}, new float[]{x0b, h, z0b},
                    new float[]{x1b, h, z1b}, new float[]{x1, -20, z1}, c);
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

    void draw(float[] cam, float[] target, float fov) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);

        // مصفوفة العرض
        Matrix.setLookAtM(view, 0, cam[0], cam[1], cam[2], target[0], target[1], target[2], 0, 1, 0);
        Matrix.perspectiveM(proj, 0, fov, (float) wpx / Math.max(1, hpx), 0.25f, 4200f);

        // السماء
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthMask(false);
        GLES30.glUseProgram(progSky);
        Matrix.multiplyMM(tmp, 0, proj, 0, view, 0);
        invertM(tmp, invVP);
        GLES30.glUniformMatrix4fv(suInvVP, 1, false, invVP, 0);
        GLES30.glUniform3f(suSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glBindVertexArray(skyVao);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        GLES30.glBindVertexArray(0);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthMask(true);

        GLES30.glUseProgram(progMain);
        GLES30.glUniformMatrix4fv(uProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uView, 1, false, view, 0);
        GLES30.glUniform3f(uSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(uCam, cam[0], cam[1], cam[2]);
        GLES30.glUniform3f(uFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(uFogD, FOGDENS);

        // جبال بعيدة
        Matrix.setIdentityM(model, 0);
        GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0);
        GLES30.glUniform1f(uUnlit, 1f);
        GLES30.glUniform1f(uSpec, 0f);
        bindMesh(farVbo);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, farCount);

        // العالم
        GLES30.glUniform1f(uUnlit, 0f);
        GLES30.glUniform1f(uSpec, 0.10f);
        bindMesh(worldVbo);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, worldCount);

        // آثار الإطارات
        drawSkids();
        // ظلال + دخان + سيارات
        drawCarsAndFx();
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
        float shade = 1f - alpha * 0.75f;
        float[] c = {0.06f * shade + 0.02f, 0.06f * shade + 0.02f, 0.07f * shade + 0.02f};
        float[] a = {x0 + nx, y, z0 + nz}, b = {x1 + nx, y, z1 + nz};
        float[] cc = {x1 - nx, y, z1 - nz}, d = {x0 - nx, y, z0 - nz};
        float[] tri = {a[0], a[1], a[2], 0, 1, 0, c[0], c[1], c[2],
                b[0], b[1], b[2], 0, 1, 0, c[0], c[1], c[2],
                cc[0], cc[1], cc[2], 0, 1, 0, c[0], c[1], c[2],
                a[0], a[1], a[2], 0, 1, 0, c[0], c[1], c[2],
                cc[0], cc[1], cc[2], 0, 1, 0, c[0], c[1], c[2],
                d[0], d[1], d[2], 0, 1, 0, c[0], c[1], c[2]};
        skidBuf.position(skidCursor * 54);
        skidBuf.put(tri);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skidVbo);
        skidBuf.position(skidCursor * 54);
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, skidCursor * 54 * 4, 54 * 4, skidBuf);
        skidCursor = (skidCursor + 1) % skidCapQuads;
    }

    void drawSkids() {
        GLES30.glUniform1f(uUnlit, 1f);
        GLES30.glUniform1f(uSpec, 0f);
        Matrix.setIdentityM(model, 0);
        GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0);
        bindMesh(skidVbo);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, skidCapQuads * 6);
    }

    float[] camArr = new float[3];
    int carIdxCounter = 0;

    void drawCarsAndFx() {
        List<Core.Car> cars = game.cars;
        // --- بناء ديناميكي واحد: ظلال + دخان
        MeshBuilder dyn = new MeshBuilder();
        for (Core.Car c : cars) {
            float y = c.y;
            float[] sc = {0.08f, 0.07f, 0.06f};
            float sh = (float) Math.sin(c.h), ch = (float) Math.cos(c.h);
            float hw = 1.15f, hl = 2.4f;
            float[] a = {c.x - hw * ch - hl * sh, y + 0.03f, c.z + hw * sh - hl * ch};
            float[] b = {c.x + hw * ch - hl * sh, y + 0.03f, c.z - hw * sh - hl * ch};
            float[] cc = {c.x + hw * ch + hl * sh, y + 0.03f, c.z - hw * sh + hl * ch};
            float[] d = {c.x - hw * ch + hl * sh, y + 0.03f, c.z + hw * sh + hl * ch};
            dyn.quad(a, b, cc, d, sc);
        }
        // دخان
        for (int i = 0; i < game.smokeN; i++) {
            float[] s = game.smoke[i];
            float sz = s[6] * (0.6f + s[5] * 1.4f);
            float alpha = Math.max(0f, 1f - s[5]);
            float g = s[7];
            float[] col = {g, g * 0.98f, g * 0.95f};
            // بيلبورد بسيط (مستوى موازٍ للكاميرا تقريباً)
            float cx = game.cam[0] - s[0], cz = game.cam[2] - s[2];
            float l = (float) Math.hypot(cx, cz);
            if (l < 1e-3f) l = 1;
            float rx = -cz / l * sz * 0.5f, rz = cx / l * sz * 0.5f;
            float[] a = {s[0] - rx, s[1] - sz * 0.5f, s[2] - rz};
            float[] b = {s[0] + rx, s[1] - sz * 0.5f, s[2] + rz};
            float[] c2 = {s[0] + rx, s[1] + sz * 0.5f, s[2] + rz};
            float[] d2 = {s[0] - rx, s[1] + sz * 0.5f, s[2] - rz};
            dyn.quad(a, b, c2, d2, new float[]{col[0], col[1], col[2]});
        }
        if (dyn.n > 0) {
            vertTmp.clear();
            vertTmp.put(dyn.data, 0, dyn.n);
            vertTmp.position(0);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, dynVbo);
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, dyn.n * 4, vertTmp, GLES30.GL_DYNAMIC_DRAW);
            GLES30.glUniform1f(uUnlit, 1f);
            GLES30.glUniform1f(uSpec, 0f);
            Matrix.setIdentityM(model, 0);
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0);
            GLES30.glDisable(GLES30.GL_DEPTH_TEST);
            GLES30.glEnable(GLES30.GL_BLEND);
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
            bindMesh(dynVbo);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, dyn.n / 9);
            GLES30.glDisable(GLES30.GL_BLEND);
            GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        }

        // --- السيارات
        List<Core.Car> list = cars;
        // (أ) النماذج الواقعية — تمريرة معتمة
        GLES30.glUseProgram(progCar);
        GLES30.glUniformMatrix4fv(cuProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(cuView, 1, false, view, 0);
        GLES30.glUniform3f(cuSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(cuCam, game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniform3f(cuFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(cuFogD, FOGDENS);
        GLES30.glUniform1f(cuAlpha, 1f);
        for (Core.Car c : list) {
            int ci = specIndex(c);
            if (gpu[ci] == null) continue;
            if (!nearCamera(c, 95f)) continue;
            float roll = Core.clamp(-c.ay * 0.006f, -0.09f, 0.09f);
            float pitch2 = Core.clamp(c.ax * 0.005f, -0.07f, 0.07f);
            bodyMatrix(model, c, roll, pitch2);
            drawGltfCar(ci, c, model, 0);
        }
        // (ب) الزجاج والشفاف
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glDepthMask(false);
        for (Core.Car c : list) {
            int ci = specIndex(c);
            if (gpu[ci] == null) continue;
            if (!nearCamera(c, 95f)) continue;
            float roll = Core.clamp(-c.ay * 0.006f, -0.09f, 0.09f);
            float pitch2 = Core.clamp(c.ax * 0.005f, -0.07f, 0.07f);
            bodyMatrix(model, c, roll, pitch2);
            drawGltfCar(ci, c, model, 1);
        }
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);

        // (ج) البديل الإجرائي للسيارات البعيدة أو إذا فشل تحميل النموذج
        GLES30.glUseProgram(progMain);
        GLES30.glUniformMatrix4fv(uProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uView, 1, false, view, 0);
        GLES30.glUniform3f(uSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(uCam, game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniform3f(uFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(uFogD, FOGDENS);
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
    void drawGltfCar(int ci, Core.Car c, float[] bodyM, int pass) {
        GpuModel g = gpu[ci];
        Gltf.Model m = g.m;
        int[] order = (pass == 0) ? g.opaque : g.blend;
        if (order.length == 0) return;
        float[] nm = new float[9];
        GLES30.glUniformMatrix4fv(cuModel, 1, false, bodyM, 0);
        normalMat3(bodyM, nm);
        GLES30.glUniformMatrix3fv(cuNrm, 1, false, nm, 0);
        drawRange(g, 0, m.meshes[0].prims.length, order);

        String[] wn = {"Wheel_FL", "Wheel_FR", "Wheel_RL", "Wheel_RR"};
        for (int w = 0; w < 4; w++) {
            Gltf.Node nd = m.node(wn[w]);
            if (nd == null || nd.mesh <= 0) continue;
            boolean front = w < 2;
            float steer = front ? c.steerAngle : 0f;
            float spin = front ? c.spin[0] : c.spin[2];
            float[] wm = new float[16];
            Matrix.setIdentityM(wm, 0);
            Matrix.translateM(wm, 0, nd.t[0], nd.t[1], nd.t[2]);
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
        float[] bc = mt == null ? new float[]{0.7f, 0.7f, 0.72f, 1} : mt.baseColor;
        int img = mt == null ? -1 : mt.baseImage;
        boolean hasTex = img >= 0 && img < g.tex.length && g.tex[img] != 0;
        GLES30.glUniform4f(cuBase, bc[0], bc[1], bc[2], bc[3]);
        GLES30.glUniform1f(cuHasTex, hasTex ? 1f : 0f);
        GLES30.glUniform1f(cuMetal, mt == null ? 0.2f : mt.metallic);
        GLES30.glUniform1f(cuRough, mt == null ? 0.6f : mt.roughness);
        GLES30.glUniform1f(cuCutoff, mt == null ? 0f : (mt.alphaMode == 1 ? mt.alphaCutoff : 0f));
        GLES30.glUniform3f(cuEmis, mt == null ? 0 : mt.emissive[0], mt == null ? 0 : mt.emissive[1], mt == null ? 0 : mt.emissive[2]);
        if (hasTex) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, g.tex[img]);
            GLES30.glUniform1i(cuTex, 0);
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
        Matrix.setIdentityM(out, 0);
        Matrix.translateM(out, 0, c.x, c.y + 0.02f, c.z);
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
