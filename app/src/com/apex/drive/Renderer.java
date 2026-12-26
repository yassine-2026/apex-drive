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
    private int waterVao, waterVbo;
    private int texShore;
    private int hdrFbo, hdrColor, hdrDepth, bloomFboA, bloomFboB, bloomTexA, bloomTexB;
    private int curProg = 0;
    private final java.util.HashMap<String, Integer> uniCache = new java.util.HashMap<>();
    private final float[] sunScreen = new float[3];
    float bloomThresh = 0.85f;
    float speedBlur = 0f;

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

    // ===== 3.0: شمس غروب منخفضة (10°) فوق البحر + ضباب جوي دافئ =====
    static final float[] SUN = {0.9936f, 0.1736f, -0.1051f};     // سمت 96°، ارتفاع 10°
    static final float[] SUNC = {3.10f, 2.05f, 1.10f};           // لون الشمس × الشدة (HDR)
    static final float[] SKYC = {0.150f, 0.185f, 0.260f};        // إضاءة السماء المحيطة
    static final float[] HAZE = {0.880f, 0.615f, 0.400f};        // ضباب الأفق الدافئ
    static final float[] FOG = {0.88f, 0.62f, 0.40f};
    static final float FOGDENS = 0.00042f;
    static final float EXPOSURE = 1.05f;
    static final float BLOOM_AMT = 0.62f;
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
            "uniform vec3 uSun,uSunC,uSkyC,uHazeC,uCam;\n" +
            "uniform float uFogD,uTime;\n" +
            "const float PI=3.14159265359;\n" +
            "float hash21(vec2 p){ p=fract(p*vec2(123.34,456.21)); p+=dot(p,p+45.32); return fract(p.x*p.y); }\n" +
            "float vn(vec2 p){ vec2 i=floor(p); vec2 f=fract(p); f=f*f*(3.0-2.0*f);\n" +
            "  float a=hash21(i), b=hash21(i+vec2(1.0,0.0)), c=hash21(i+vec2(0.0,1.0)), d=hash21(i+vec2(1.0,1.0));\n" +
            "  return mix(mix(a,b,f.x),mix(c,d,f.x),f.y); }\n" +
            "float fbm5(vec2 p){ float s=0.0; float a=0.5; for(int i=0;i<5;i++){ s+=a*vn(p); p*=2.03; a*=0.5; } return s; }\n" +
            "vec3 srgb(vec3 c){ return pow(max(c,vec3(0.0)),vec3(2.2)); }\n" +
            "vec3 aces(vec3 x){ return clamp((x*(2.51*x+0.03))/(x*(2.43*x+0.59)+0.14),0.0,1.0); }\n" +
            "vec2 skyUV(vec3 d){ return vec2(atan(d.z,d.x)/6.2831853+0.5, acos(clamp(d.y,-1.0,1.0))/3.1415926); }\n" +
            "vec3 hazeCol(vec3 wp){\n" +
            "  vec3 vr = normalize(wp-uCam);\n" +
            "  float d = length(uCam-wp);\n" +
            "  float f = 1.0-exp(-pow(d*uFogD,1.9));\n" +
            "  float fwd = max(dot(vr,normalize(uSun)),0.0);\n" +
            "  return mix(vec3(0.0), uHazeC*(1.0+1.9*pow(fwd,5.0)), clamp(f,0.0,0.97));\n" +
            "}\n" +
            "vec3 applyHaze(vec3 col, vec3 wp){ vec3 h=hazeCol(wp); float k=clamp(length(h)/max(length(uHazeC),1e-4),0.0,1.0); return col*(1.0-k)+h; }\n";

    static final String VS_MAIN = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec3 aNrm;\n" +
            "layout(location=2) in vec3 aCol;\n" +
            "uniform mat4 uProj,uView,uModel;\n" +
            "out vec3 vN,vC,vW;\n" +
            "void main(){ vec4 w=uModel*vec4(aPos,1.0); vW=w.xyz; vN=mat3(uModel)*aNrm; vC=aCol;\n" +
            "  gl_Position=uProj*uView*w; }\n";

    static final String FS_MAIN = "#version 300 es\n" + GLSL_COMMON +
            "in vec3 vN,vC,vW;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec3 N=normalize(vN); vec3 V=normalize(uCam-vW); if(dot(N,V)<0.0) N=-N;\n" +
            "  vec3 L=normalize(uSun);\n" +
            "  float ndl=max(dot(N,L),0.0);\n" +
            "  vec3 base=srgb(vC);\n" +
            "  vec3 col=base*(uSunC*ndl*0.95+uSkyC*(0.42+0.58*N.y));\n" +
            "  vec3 H=normalize(L+V);\n" +
            "  float sp=pow(max(dot(N,H),0.0),70.0);\n" +
            "  col+=uSunC*sp*0.30*(0.35+0.65*base.g);\n" +
            "  col=applyHaze(col,vW);\n" +
            "  oc=vec4(col,1.0);\n" +
            "}\n";

    static final String VS_SKY = "#version 300 es\n" +
            "layout(location=0) in vec2 aPos;\n" +
            "uniform mat4 uInvVP; out vec3 vDir;\n" +
            "void main(){ vec4 p=uInvVP*vec4(aPos,1.0,1.0); vDir=p.xyz/p.w; gl_Position=vec4(aPos,0.9999,1.0); }\n";

    static final String FS_SKY = "#version 300 es\n" + GLSL_COMMON +
            "in vec3 vDir;\n" +
            "uniform sampler2D uSky;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec3 d=normalize(vDir);\n" +
            "  vec3 L=normalize(uSun);\n" +
            "  vec3 c=srgb(texture(uSky,skyUV(d)).rgb)*1.55;\n" +
            "  float s=max(dot(d,L),0.0);\n" +
            "  c+=uSunC*pow(s,2200.0)*26.0;                       // قرص الشمس (HDR → بلوم)\n" +
            "  c+=uSunC*pow(s,42.0)*0.62;                         // هالة حول الشمس\n" +
            "  c+=uSunC*pow(s,6.0)*0.10;\n" +
            "  c+=uHazeC*exp(-max(d.y,0.0)*7.0)*0.55;             // ضباب الأفق\n" +
            "  c=mix(c,uHazeC*1.1,clamp(-d.y*3.0,0.0,0.85));      // تحت الأفق\n" +
            "  oc=vec4(c,1.0);\n" +
            "}\n";

    static final String VS_TERR = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec3 aNrm;\n" +
            "layout(location=2) in float aShade;\n" +
            "layout(location=3) in vec2 aUV;\n" +
            "uniform mat4 uProj,uView;\n" +
            "out vec3 vN,vW; out float vSh; out vec2 vUV;\n" +
            "void main(){ vW=aPos; vN=aNrm; vSh=aShade; vUV=aUV;\n" +
            "  gl_Position=uProj*uView*vec4(aPos,1.0); }\n";

    static final String FS_TERR = "#version 300 es\n" + GLSL_COMMON +
            "in vec3 vN,vW; in float vSh; in vec2 vUV;\n" +
            "uniform float uMode;\n" +
            "uniform sampler2D uTA,uTB,uTC,uTD,uTE,uTF,uTG,uTH;\n" +
            "out vec4 oc;\n" +
            "mat3 cotFrame(vec3 N,vec3 p,vec2 uv){\n" +
            "  vec3 dp1=dFdx(p),dp2=dFdy(p); vec2 du1=dFdx(uv),du2=dFdy(uv);\n" +
            "  vec3 dp2p=cross(dp2,N),dp1p=cross(N,dp1);\n" +
            "  vec3 T=dp2p*du1.x+dp1p*du2.x, B=dp2p*du1.y+dp1p*du2.y;\n" +
            "  float inv=max(dot(T,T),dot(B,B)); inv=inversesqrt(max(inv,1e-8));\n" +
            "  return mat3(T*inv,B*inv,N);\n" +
            "}\n" +
            "void main(){\n" +
            "  vec3 V=normalize(uCam-vW);\n" +
            "  vec3 N=normalize(vN); if(dot(N,V)<0.0) N=-N;\n" +
            "  vec3 L=normalize(uSun);\n" +
            "  float dist=length(uCam-vW);\n" +
            "  vec3 alb; vec3 nmp; float gloss; float nstr; vec2 tuv;\n" +
            "  if(uMode>0.5){\n" +
            "    tuv=vUV;\n" +
            "    alb=srgb(texture(uTE,tuv).rgb);\n" +
            "    nmp=texture(uTF,tuv*vec2(2.0,2.0)).rgb*2.0-1.0;\n" +
            "    gloss=0.40; nstr=0.50;\n" +
            "  } else {\n" +
            "    tuv=vUV*0.040;\n" +
            "    float slope=1.0-clamp(N.y,0.0,1.0);\n" +
            "    float hgt=vW.y;\n" +
            "    vec3 sandA=srgb(texture(uTG,tuv*0.85).rgb);\n" +
            "    vec3 sandB=srgb(texture(uTG,tuv*2.70+vec2(0.37,0.19)).rgb);\n" +
            "    vec3 sandC=mix(sandA,sandB,0.42)*vec3(1.34,1.20,0.99);\n" +
            "    vec3 gnd=srgb(texture(uTA,tuv*1.45).rgb)*vec3(1.04,0.95,0.80);\n" +
            "    vec3 bw=pow(abs(N),vec3(4.0)); bw/=max(bw.x+bw.y+bw.z,1e-4);\n" +
            "    vec2 ux=vW.zy*0.085, uy=vW.xz*0.085, uz=vW.xy*0.085;\n" +
            "    vec3 rA=srgb(texture(uTC,ux).rgb)*bw.x+srgb(texture(uTC,uy).rgb)*bw.y+srgb(texture(uTC,uz).rgb)*bw.z;\n" +
            "    vec3 rN1=texture(uTD,ux).rgb*2.0-1.0, rN2=texture(uTD,uy).rgb*2.0-1.0, rN3=texture(uTD,uz).rgb*2.0-1.0;\n" +
            "    float band=fbm5(vec2(hgt*0.26,(vW.x+vW.z)*0.0030));\n" +
            "    float band2=fbm5(vec2(hgt*1.15,(vW.z-vW.x)*0.010));\n" +
            "    vec3 rockTint=mix(vec3(1.14,0.83,0.63),vec3(0.99,0.88,0.78),smoothstep(0.18,0.82,band));\n" +
            "    rockTint=mix(rockTint,vec3(1.16,0.72,0.48),smoothstep(0.55,0.95,band)*0.35);\n" +
            "    vec3 rockW2=rockTint*(0.80+0.34*smoothstep(0.25,0.75,band2))*(0.90+0.20*band);\n" +
            "    vec3 rock=rA*rockW2*vec3(0.98,0.94,0.92);\n" +
            "    float rockW=smoothstep(0.26,0.62,slope);\n" +
            "    rockW=clamp(rockW+smoothstep(60.0,150.0,hgt)*0.35,0.0,1.0);\n" +
            "    alb=mix(mix(sandC,gnd,smoothstep(7.0,34.0,hgt)*0.45),rock,rockW);\n" +
            "    float wet=smoothstep(1.6,0.05,hgt);\n" +
            "    alb*=mix(1.0,0.58,wet);\n" +
            "    alb=mix(alb,sandC*vec3(0.80,0.78,0.76),smoothstep(1.1,0.25,hgt)*0.70);\n" +
            "    nmp=mix(mix(texture(uTH,tuv).rgb,texture(uTB,tuv).rgb,0.35)*2.0-1.0,\n" +
            "            (rN1*bw.x+rN2*bw.y+rN3*bw.z),rockW);\n" +
            "    gloss=mix(0.08,0.30,wet); nstr=0.90;\n" +
            "  }\n" +
            "  float fade=clamp(1.0-dist/210.0,0.0,1.0);\n" +
            "  mat3 tf=cotFrame(N,vW,tuv*7.0);\n" +
            "  vec3 Nm=normalize(tf*vec3(nmp.xy*nstr*mix(0.20,1.0,fade),max(nmp.z,0.30)));\n" +
            "  if(!gl_FrontFacing) Nm=-Nm;\n" +
            "  float ndl=max(dot(Nm,L),0.0);\n" +
            "  float sh=clamp(vSh,0.0,1.0);\n" +
            "  if(uMode>0.5) sh=max(sh,0.90);\n" +
            "  vec3 sunTint=uSunC*ndl*sh;\n" +
            "  vec3 skyTint=uSkyC*(0.45+0.55*clamp(Nm.y,0.0,1.0))*mix(0.55,1.0,sh);\n" +
            "  vec3 col=alb*(sunTint+skyTint);\n" +
            "  vec3 H=normalize(L+V);\n" +
            "  float sp=pow(max(dot(Nm,H),0.0),mix(14.0,260.0,gloss));\n" +
            "  col+=uSunC*sp*(uMode>0.5?0.30:0.10)*ndl*sh;\n" +
            "  col=applyHaze(col,vW);\n" +
            "  oc=vec4(col,1.0);\n" +
            "}\n";

    static final String VS_CAR = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec3 aNrm;\n" +
            "layout(location=2) in vec2 aUV;\n" +
            "uniform mat4 uProj,uView,uModel; uniform mat3 uNrmM;\n" +
            "out vec3 vN; out vec3 vW; out vec2 vUV;\n" +
            "void main(){ vec4 w=uModel*vec4(aPos,1.0); vW=w.xyz; vN=uNrmM*aNrm; vUV=aUV;\n" +
            "  gl_Position=uProj*uView*w; }\n";

    static final String FS_CAR = "#version 300 es\n" + GLSL_COMMON +
            "in vec3 vN; in vec3 vW; in vec2 vUV;\n" +
            "uniform vec4 uBase; uniform sampler2D uTex; uniform sampler2D uSky;\n" +
            "uniform vec4 uPaint;\n" +
            "uniform vec3 uEmis;\n" +
            "uniform float uMetal,uRough,uAlpha,uCutoff,uHasTex,uPaintOn,uClear,uEmisK;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec4 texel = uHasTex>0.5 ? texture(uTex,vUV) : vec4(1.0);\n" +
            "  vec4 base = uBase*texel;\n" +
            "  vec3 alb = srgb(base.rgb);\n" +
            "  float metal = clamp(uMetal,0.0,1.0);\n" +
            "  if(uPaintOn>0.5){ alb = uPaint.rgb; metal = uPaint.a; }\n" +
            "  float rough = clamp(uRough,0.055,1.0);\n" +
            "  vec3 N=normalize(vN); vec3 V=normalize(uCam-vW); if(dot(N,V)<0.0) N=-N;\n" +
            "  vec3 L=normalize(uSun); vec3 H=normalize(L+V);\n" +
            "  float ndl=max(dot(N,L),0.0), ndv=max(dot(N,V),0.0), ndh=max(dot(N,H),0.0);\n" +
            "  float a=max(rough*rough,0.0025);\n" +
            "  float a2=a*a;\n" +
            "  float D=a2/(PI*pow(ndh*ndh*(a2-1.0)+1.0,2.0));\n" +
            "  float G=0.25/max(ndv*ndl,0.02);\n" +
            "  vec3 F0=mix(vec3(0.042),alb,metal);\n" +
            "  vec3 F=F0+(vec3(1.0)-F0)*pow(1.0-max(dot(V,H),0.0),5.0);\n" +
            "  vec3 spec=uSunC*D*G*F*ndl*0.85;\n" +
            "  float fres=pow(1.0-ndv,5.0);\n" +
            "  vec3 R=reflect(-V,N);\n" +
            "  vec3 env=srgb(textureLod(uSky,skyUV(R),rough*5.5+0.6).rgb)*1.45;\n" +
            "  vec3 diff=alb*(1.0-metal);\n" +
            "  vec3 col=diff*(uSunC*ndl*0.92+uSkyC*(0.42+0.58*N.y)*0.95);\n" +
            "  col+=env*(F0+(vec3(1.0)-F0)*fres)*(1.0-rough*0.55)*0.95;\n" +
            "  col+=spec;\n" +
            "  if(uClear>0.5){                                   // طبقة ورنيش (clearcoat) على الطلاء والزجاج\n" +
            "    float ac=0.0216; float Dc=ac/(PI*pow(ndh*ndh*(ac-1.0)+1.0,2.0));\n" +
            "    vec3 Fc=vec3(0.05)+(vec3(1.0)-vec3(0.05))*pow(1.0-ndv,5.0);\n" +
            "    col+=uSunC*Dc*G*Fc*ndl*1.15;\n" +
            "    col+=env*Fc*(1.0-ndv*0.4)*0.55;\n" +
            "  }\n" +
            "  col+=alb*2.6*uEmisK + uEmis*6.0*uEmisK;           // مصابيح LED متوهجة (أحمر)\n" +
            "  float rim = pow(1.0-ndv,3.2);                     // ضوء حدّي دافئ من الشمس المنخفضة\n" +
            "  col += uSunC*rim*0.30*(0.35+0.65*max(dot(N,normalize(vec3(uSun.x,0.0,uSun.z))),0.0));\n" +
            "  col=applyHaze(col,vW);\n" +
            "  float aout=base.a*uAlpha;\n" +
            "  if(aout<uCutoff) discard;\n" +
            "  oc=vec4(col,aout);\n" +
            "}\n";

    static final String VS_WATER = "#version 300 es\n" +
            "layout(location=0) in vec2 aXZ;\n" +
            "uniform mat4 uProj,uView;\n" +
            "out vec3 vW;\n" +
            "void main(){ vec3 w=vec3(aXZ.x,0.0,aXZ.y); vW=w; gl_Position=uProj*uView*vec4(w,1.0); }\n";

    static final String FS_WATER = "#version 300 es\n" + GLSL_COMMON +
            "in vec3 vW;\n" +
            "uniform sampler2D uSky,uShore;\n" +
            "uniform float uShoreHalf;\n" +
            "uniform vec3 uDeepC,uShallowC;\n" +
            "out vec4 oc;\n" +
            "vec3 waveN(vec2 p,float t){\n" +
            "  vec3 n=vec3(0.0,1.0,0.0);\n" +
            "  vec2 d1=normalize(vec2(1.0,0.35)), d2=normalize(vec2(-0.4,1.0)), d3=normalize(vec2(0.7,-0.8));\n" +
            "  float amp=1.0;\n" +
            "  n.xz+=d1*0.060*cos(dot(p,d1)*0.34+t*1.25)*amp;\n" +
            "  n.xz+=d2*0.042*cos(dot(p,d2)*0.71+t*1.75)*amp;\n" +
            "  n.xz+=d3*0.024*cos(dot(p,d3)*1.65+t*2.90)*amp;\n" +
            "  n.xz+=(vec2(vn(p*0.30+t*0.10),vn(p*0.30+13.7-t*0.12))-0.5)*0.085;\n" +
            "  return normalize(n);\n" +
            "}\n" +
            "void main(){\n" +
            "  vec2 p=vW.xz;\n" +
            "  vec3 N=waveN(p,uTime);\n" +
            "  vec3 V=normalize(uCam-vW);\n" +
            "  vec3 L=normalize(uSun);\n" +
            "  vec2 suv=p/(uShoreHalf*2.0)+0.5;\n" +
            "  float hgt=texture(uShore,clamp(suv,0.001,0.999)).r*70.0-24.0;\n" +
            "  float deep=smoothstep(-1.0,-16.0,hgt);\n" +
            "  vec3 body=mix(uShallowC,uDeepC,deep);\n" +
            "  float fres=0.022+0.978*pow(1.0-max(dot(N,V),0.0),5.0);\n" +
            "  vec3 R=reflect(-V,N);\n" +
            "  vec3 refl=srgb(textureLod(uSky,skyUV(R),2.5).rgb)*1.30;\n" +
            "  vec3 col=mix(body,refl,clamp(fres,0.0,0.95));\n" +
            "  float glit=pow(max(dot(reflect(-L,N),V),0.0),820.0);\n" +
            "  float sheen=pow(max(dot(reflect(-L,N),V),0.0),64.0);\n" +
            "  col+=uSunC*glit*7.0;\n" +
            "  col+=uSunC*sheen*0.16;\n" +
            "  float foamBand=smoothstep(1.1,-0.2,hgt)*smoothstep(-2.6,-0.1,hgt);\n" +
            "  float foam=foamBand*smoothstep(0.38,0.78,fbm5(p*0.55+vec2(uTime*0.22,uTime*0.13)));\n" +
            "  foam+=smoothstep(0.55,0.90,fbm5(p*1.9-uTime*0.35))*smoothstep(0.6,0.0,hgt)*0.55;\n" +
            "  col=mix(col,vec3(0.92,0.90,0.86)*(0.65+0.45*uSunC.g),clamp(foam,0.0,0.85));\n" +
            "  col=applyHaze(col,vW);\n" +
            "  oc=vec4(col,1.0);\n" +
            "}\n";

    static final String VS_SKID = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec2 aUV;\n" +
            "layout(location=2) in float aA;\n" +
            "uniform mat4 uProj,uView;\n" +
            "out vec2 vUV; out float vA; out vec3 vW;\n" +
            "void main(){ vUV=aUV; vA=aA; vW=aPos; gl_Position=uProj*uView*vec4(aPos,1.0); }\n";

    static final String FS_SKID = "#version 300 es\n" + GLSL_COMMON +
            "in vec2 vUV; in float vA; in vec3 vW;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  float edge=1.0-smoothstep(0.30,0.5,abs(vUV.x-0.5));\n" +
            "  float a=vA*edge;\n" +
            "  if(a<0.01) discard;\n" +
            "  vec3 c=vec3(0.030,0.028,0.026);\n" +
            "  vec3 h=hazeCol(vW);\n" +
            "  float k=length(h)/max(length(uHazeC),1e-4);\n" +
            "  oc=vec4(c*(1.0-k)+h,a);\n" +
            "}\n";

    static final String VS_SOFT = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec2 aUV;\n" +
            "layout(location=2) in vec4 aCol;\n" +
            "uniform mat4 uProj,uView;\n" +
            "out vec2 vUV; out vec4 vC; out vec3 vW;\n" +
            "void main(){ vUV=aUV; vC=aCol; vW=aPos; gl_Position=uProj*uView*vec4(aPos,1.0); }\n";

    static final String FS_SOFT = "#version 300 es\n" + GLSL_COMMON +
            "in vec2 vUV; in vec4 vC; in vec3 vW;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec2 d=vUV*2.0-1.0;\n" +
            "  float r=length(d);\n" +
            "  float m=1.0-smoothstep(0.15,1.0,r);\n" +
            "  m*=m;\n" +
            "  float a=vC.a*m;\n" +
            "  if(a<0.004) discard;\n" +
            "  vec3 c=vC.rgb;\n" +
            "  vec3 h=hazeCol(vW);\n" +
            "  float k=length(h)/max(length(uHazeC),1e-4);\n" +
            "  oc=vec4(c*(1.0-k)+h,a);\n" +
            "}\n";

    static final String VS_VEG = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec2 aUV;\n" +
            "layout(location=2) in float aTint;\n" +
            "uniform mat4 uProj,uView;\n" +
            "out vec2 vUV; out vec3 vW; out float vT;\n" +
            "void main(){ vUV=aUV; vT=aTint; vW=aPos; gl_Position=uProj*uView*vec4(aPos,1.0); }\n";

    static final String FS_VEG = "#version 300 es\n" + GLSL_COMMON +
            "in vec2 vUV; in vec3 vW; in float vT;\n" +
            "uniform sampler2D uTex;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec4 tx=texture(uTex,vUV);\n" +
            "  if(tx.a<0.34) discard;\n" +
            "  vec3 base=srgb(tx.rgb)*vT;\n" +
            "  vec3 L=normalize(uSun);\n" +
            "  float ndl=0.55+0.45*abs(L.y);\n" +
            "  vec3 V=normalize(uCam-vW);\n" +
            "  float back=pow(max(dot(-V,L),0.0),2.5);          // إضاءة خلفية (غروب)\n" +
            "  vec3 col=base*(uSunC*ndl*0.90+uSkyC*0.55);\n" +
            "  col+=base*uSunC*back*0.85;\n" +
            "  col=applyHaze(col,vW);\n" +
            "  oc=vec4(col,1.0);\n" +
            "}\n";

    static final String VS_POST = "#version 300 es\n" +
            "out vec2 vUV;\n" +
            "void main(){ vec2 p=vec2(float((gl_VertexID<<1)&2),float(gl_VertexID&2));\n" +
            "  vUV=p; gl_Position=vec4(p*2.0-1.0,0.0,1.0); }\n";

    static final String FS_BRIGHT = "#version 300 es\n" + GLSL_COMMON + GLSL_COMMON +
            "in vec2 vUV;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform float uThresh;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec3 c=texture(uTex,vUV).rgb;\n" +
            "  float l=max(max(c.r,c.g),c.b);\n" +
            "  float w=max(l-uThresh,0.0)/max(l,1e-4);\n" +
            "  oc=vec4(c*w,1.0);\n" +
            "}\n";

    static final String FS_BLUR = "#version 300 es\n" + GLSL_COMMON + GLSL_COMMON +
            "in vec2 vUV;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform vec2 uDir;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec3 s=texture(uTex,vUV).rgb*0.2270;\n" +
            "  s+=texture(uTex,vUV+uDir*1.3846).rgb*0.3162;\n" +
            "  s+=texture(uTex,vUV-uDir*1.3846).rgb*0.3162;\n" +
            "  s+=texture(uTex,vUV+uDir*3.2308).rgb*0.0703;\n" +
            "  s+=texture(uTex,vUV-uDir*3.2308).rgb*0.0703;\n" +
            "  oc=vec4(s,1.0);\n" +
            "}\n";

    static final String FS_POST = "#version 300 es\n" + GLSL_COMMON + GLSL_COMMON +
            "in vec2 vUV;\n" +
            "uniform sampler2D uTex,uBloom;\n" +
            "uniform float uExpo,uBloomAmt,uBlur,uVig,uGrain,uSat;\n" +
            "uniform vec3 uSunScreen;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec2 dir=(vUV-vec2(0.5))*uBlur;\n" +
            "  vec3 c=vec3(0.0);\n" +
            "  float wsum=0.0;\n" +
            "  for(int i=0;i<7;i++){\n" +
            "    float t=float(i)/6.0;\n" +
            "    float w=1.0-t*0.65;\n" +
            "    c+=texture(uTex,vUV-dir*t).rgb*w;\n" +
            "    wsum+=w;\n" +
            "  }\n" +
            "  c/=wsum;\n" +
            "  c+=texture(uBloom,vUV).rgb*uBloomAmt;\n" +
            "  // شعلة عدسة من موضع الشمس على الشاشة\n" +
            "  if(uSunScreen.z>0.001){\n" +
            "    vec2 asp=vec2(1.0);\n" +
            "    vec2 d=(vUV-uSunScreen.xy);\n" +
            "    float r=length(d);\n" +
            "    float halo=exp(-r*9.0)*0.55+exp(-r*2.4)*0.16;\n" +
            "    c+=uSunScreen.z*uSunScreen.z*(vec3(1.0,0.72,0.44)*halo);\n" +
            "    vec2 g=-d*1.7;\n" +
            "    float gr=length(vUV-(uSunScreen.xy+g));\n" +
            "    c+=uSunScreen.z*vec3(0.55,0.75,1.0)*exp(-gr*26.0)*0.10;\n" +
            "    vec2 g2=-d*2.9;\n" +
            "    float gr2=length(vUV-(uSunScreen.xy+g2));\n" +
            "    c+=uSunScreen.z*vec3(1.0,0.55,0.35)*exp(-gr2*34.0)*0.07;\n" +
            "  }\n" +
            "  c*=uExpo;\n" +
            "  c=aces(c);\n" +
            "  float l=dot(c,vec3(0.299,0.587,0.114));\n" +
            "  c=mix(vec3(l),c,uSat);\n" +
            "  c=mix(c,c*vec3(1.04,1.00,0.95),0.6);              // تدرّج دافئ\n" +
            "  vec2 vv=(vUV-0.5)*2.0;\n" +
            "  float vig=1.0-dot(vv,vv)*uVig;\n" +
            "  c*=clamp(vig,0.0,1.0);\n" +
            "  float g=fract(sin(dot(vUV*vec2(1234.5,7654.3),vec2(12.9898,78.233)))*43758.5453);\n" +
            "  c+=(g-0.5)*uGrain;\n" +
            "  oc=vec4(pow(max(c,0.0),vec3(1.0/2.2)),1.0);\n" +
            "}\n";

    /** تصدير الشيدرات الحقيقية لاختبارها في WebGL (مرآة مطابقة لما يعمل على الجهاز). */
    public static String shaderBundle() {
        return "==VS_TERR==\n" + VS_TERR + "\n==FS_TERR==\n" + FS_TERR
                + "\n==VS_SKY==\n" + VS_SKY + "\n==FS_SKY==\n" + FS_SKY
                + "\n==VS_CAR==\n" + VS_CAR + "\n==FS_CAR==\n" + FS_CAR
                + "\n==VS_MAIN==\n" + VS_MAIN + "\n==FS_MAIN==\n" + FS_MAIN + "\n";
    }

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
        cuSky = GLES30.glGetUniformLocation(progCar, "uSky");
        cuPaint = GLES30.glGetUniformLocation(progCar, "uPaint");
        cuPaintOn = GLES30.glGetUniformLocation(progCar, "uPaintOn");
        cuClear = GLES30.glGetUniformLocation(progCar, "uClear");
        cuEmisK = GLES30.glGetUniformLocation(progCar, "uEmisK");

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
        progBright = compile(VS_POST, FS_BRIGHT);
        brTex = GLES30.glGetUniformLocation(progBright, "uTex");
        brThresh = GLES30.glGetUniformLocation(progBright, "uThresh");
        progBlur = compile(VS_POST, FS_BLUR);
        blTex = GLES30.glGetUniformLocation(progBlur, "uTex");
        blDir = GLES30.glGetUniformLocation(progBlur, "uDir");
        progPost = compile(VS_POST, FS_POST);
        poTex = GLES30.glGetUniformLocation(progPost, "uTex");
        poBloom = GLES30.glGetUniformLocation(progPost, "uBloom");
        poExpo = GLES30.glGetUniformLocation(progPost, "uExpo");
        poBloomAmt = GLES30.glGetUniformLocation(progPost, "uBloomAmt");
        poBlur = GLES30.glGetUniformLocation(progPost, "uBlur");
        poVig = GLES30.glGetUniformLocation(progPost, "uVig");
        poGrain = GLES30.glGetUniformLocation(progPost, "uGrain");
        poSat = GLES30.glGetUniformLocation(progPost, "uSat");
        poSunScreen = GLES30.glGetUniformLocation(progPost, "uSunScreen");
        buildWater();
        buildShoreTex();
        createFBOs(wpx, hpx);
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

    /** FBO الإضاءة العالية (RGBA16F) + نصفتا بلوم بدقة الربع. */
    void createFBOs(int w, int h) {
        if (w <= 0 || h <= 0) return;
        releaseFBOs();
        int[] o = new int[1];
        GLES30.glGenFramebuffers(1, o, 0); hdrFbo = o[0];
        GLES30.glGenTextures(1, o, 0); hdrColor = o[0];
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColor);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, w, h, 0,
                GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        int[] rb = new int[1];
        GLES30.glGenRenderbuffers(1, rb, 0); hdrDepth = rb[0];
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, hdrDepth);
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, w, h);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hdrFbo);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, hdrColor, 0);
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
                GLES30.GL_RENDERBUFFER, hdrDepth);
        int stF = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        if (stF != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            // احتياط: RGBA8 لو الجهاز لا يدعم 16F
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColor);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hdrFbo);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                    GLES30.GL_TEXTURE_2D, hdrColor, 0);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        }
        int bw = Math.max(2, w / 4), bh = Math.max(2, h / 4);
        int[] texs = new int[2], fbs = new int[2];
        GLES30.glGenTextures(2, texs, 0);
        GLES30.glGenFramebuffers(2, fbs, 0);
        bloomTexA = texs[0]; bloomTexB = texs[1];
        bloomFboA = fbs[0]; bloomFboB = fbs[1];
        for (int i = 0; i < 2; i++) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texs[i]);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, bw, bh, 0,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbs[i]);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                    GLES30.GL_TEXTURE_2D, texs[i], 0);
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, w, h);
    }

    void releaseFBOs() {
        if (hdrFbo != 0) { int[] a = {hdrFbo}; GLES30.glDeleteFramebuffers(1, a, 0); hdrFbo = 0; }
        if (hdrColor != 0) { int[] a = {hdrColor}; GLES30.glDeleteTextures(1, a, 0); hdrColor = 0; }
        if (hdrDepth != 0) { int[] a = {hdrDepth}; GLES30.glDeleteRenderbuffers(1, a, 0); hdrDepth = 0; }
        if (bloomFboA != 0) { int[] a = {bloomFboA, bloomFboB}; GLES30.glDeleteFramebuffers(2, a, 0); bloomFboA = bloomFboB = 0; }
        if (bloomTexA != 0) { int[] a = {bloomTexA, bloomTexB}; GLES30.glDeleteTextures(2, a, 0); bloomTexA = bloomTexB = 0; }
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
        GLES30.glUniform1f(uni("uFogD"), FOGDENS);
        GLES30.glUniform1f(uni("uTime"), timeSec);
        if (game != null) GLES30.glUniform3f(uni("uCam"), game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniformMatrix4fv(uni("uProj"), 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uni("uView"), 1, false, view, 0);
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
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
        }

        terrNear = Terrain.load(assets, "world/heightmap.bin", 56, 0f);
        terrFar = Terrain.load(assets, "world/heightmap_far.bin", 80, -2.5f);
        if (terrNear != null) { terrNear.drawDistance = 2200f; terrNear.build(); }
        if (terrFar != null) { terrFar.drawDistance = 4200f; terrFar.build(); }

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

    @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
        wpx = w; hpx = h;
        GLES30.glViewport(0, 0, w, h);
        createFBOs(w, h);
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

    void buildFarRing() {
        // حلقة جبال بعيدة (صور ظلية)
        MeshBuilder mb = farMesh = new MeshBuilder();
        int segs = 128;
        float R0 = 2380f, R1 = 3300f;
        Random rnd = new Random(7);
        for (int i = 0; i < segs; i++) {
            double a0 = Math.PI * 2 * i / segs, a1 = Math.PI * 2 * (i + 1) / segs;
            float h = 180f + 320f * (float) Math.abs(Math.sin(i * 0.7) * Math.cos(i * 0.31) * Math.sin(i * 0.13 + 1.7));
            float[] c = {0.360f, 0.245f, 0.180f};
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
        timeSec += game != null ? (float) Math.min(game.lastDt, 0.05f) : 0.016f;
        if (game != null) speedBlur = game.speedBlur;
        // نحوّل المشهد كاملاً إلى FBO إضاءة عالية (HDR) ثم نمرّره بمعالجة لاحقة
        if (hdrFbo != 0) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hdrFbo);
            GLES30.glViewport(0, 0, wpx, hpx);
        }
        GLES30.glClearColor(0f, 0f, 0f, 1f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);

        // مصفوفة العرض
        Matrix.setLookAtM(view, 0, cam[0], cam[1], cam[2], target[0], target[1], target[2], 0, 1, 0);
        float nearP = (game.camMode == 1) ? 0.12f : 0.25f;
        Matrix.perspectiveM(proj, 0, fov, (float) wpx / Math.max(1, hpx), nearP, 4200f);
        Matrix.multiplyMM(vpTmp, 0, proj, 0, view, 0);
        Terrain.frustumPlanes(vpTmp, frustum);

        // السماء (HDRI حقيقية من جبال الألب)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthMask(false);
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
        GLES30.glUniform1f(uFogD, FOGDENS);

        // العالم
        GLES30.glUniform1f(uUnlit, 0f);
        GLES30.glUniform1f(uSpec, 0.10f);
        bindMesh(worldVbo);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, worldCount);

        // آثار الإطارات
        drawSkids();
        // ظلال + دخان + سيارات
        drawCarsAndFx();

        // اتجاه النظر لشعلة العدسة
        float[] fwd = {target[0] - cam[0], target[1] - cam[1], target[2] - cam[2]};
        float fl = (float) Math.sqrt(fwd[0] * fwd[0] + fwd[1] * fwd[1] + fwd[2] * fwd[2]);
        if (fl > 1e-4f) { fwd[0] /= fl; fwd[1] /= fl; fwd[2] /= fl; }
        updateSunScreen(cam, fwd);

        // ===== ما بعد المعالجة: بلوم + ACES + شعلة عدسة + ضباب حركة + فينييت =====
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, wpx, hpx);
        postProcess();
    }

    /** البحر: مربّع واحد عند y=0، الأمواج والانعكاس والزبد في الشيدر. */
    void drawWater() {
        if (progWater == 0 || texSky == 0) return;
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
    }

    /** المسار الكامل: سطوع → تمويه أفقي/عمودي → تركيب ACES على الشاشة. */
    void postProcess() {
        if (progPost == 0 || bloomTexA == 0) return;
        int bw = Math.max(2, wpx / 4), bh = Math.max(2, hpx / 4);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glBindVertexArray(0);
        // 1) استخراج المناطق الساطعة
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA);
        GLES30.glViewport(0, 0, bw, bh);
        use(progBright);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColor);
        GLES30.glUniform1i(brTex, 0);
        GLES30.glUniform1f(brThresh, bloomThresh);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        // 2) تمويه قابل للفصل (أفقي ثم عمودي)
        use(progBlur);
        GLES30.glUniform1i(blTex, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA);
        GLES30.glUniform2f(blDir, 1.0f / bw, 0f);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexB);
        GLES30.glUniform2f(blDir, 0f, 1.0f / bh);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        // 3) التركيب النهائي
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, wpx, hpx);
        use(progPost);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColor);
        GLES30.glUniform1i(poTex, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA);
        GLES30.glUniform1i(poBloom, 1);
        GLES30.glUniform1f(poExpo, EXPOSURE);
        GLES30.glUniform1f(poBloomAmt, BLOOM_AMT);
        GLES30.glUniform1f(poBlur, speedBlur);
        GLES30.glUniform1f(poVig, 0.42f);
        GLES30.glUniform1f(poGrain, 0.012f);
        GLES30.glUniform1f(poSat, 1.10f);
        GLES30.glUniform3f(poSunScreen, sunScreen[0], sunScreen[1], sunScreen[2]);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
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
        use(progTerr);
        setCommon();
        GLES30.glUniformMatrix4fv(tuProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(tuView, 1, false, view, 0);
        GLES30.glUniform3f(tuSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(tuCam, cam[0], cam[1], cam[2]);
        GLES30.glUniform3f(tuFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(tuFogD, FOGDENS);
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
        GLES30.glUniform1f(skFogD, FOGDENS);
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
        GLES30.glUniform1f(uFogD, FOGDENS);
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
            float roll = Core.clamp(-c.ay * 0.006f, -0.09f, 0.09f);
            float pitch2 = Core.clamp(c.ax * 0.005f, -0.07f, 0.07f);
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
        GLES30.glUniform1f(soFogD, FOGDENS);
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
        use(progVeg);
        setCommon();
        GLES30.glUniformMatrix4fv(veProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(veView, 1, false, view, 0);
        GLES30.glUniform3f(veSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(veCam, cam[0], cam[1], cam[2]);
        GLES30.glUniform3f(veFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(veFogD, FOGDENS);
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
    }

    void drawCarsAndFx() {
        List<Core.Car> cars = game.cars;
        drawShadows();

        // --- السيارات
        List<Core.Car> list = cars;
        // (أ) النماذج الواقعية — تمريرة معتمة
        use(progCar); setCommon();
        GLES30.glUniformMatrix4fv(cuProj, 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(cuView, 1, false, view, 0);
        GLES30.glUniform3f(cuSun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform3f(cuCam, game.cam[0], game.cam[1], game.cam[2]);
        GLES30.glUniform3f(cuFogC, FOG[0], FOG[1], FOG[2]);
        GLES30.glUniform1f(cuFogD, FOGDENS);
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
            float roll = Core.clamp(-c.ay * 0.006f, -0.09f, 0.09f);
            float pitch2 = Core.clamp(c.ax * 0.005f, -0.07f, 0.07f);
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
            float roll = Core.clamp(-c.ay * 0.006f, -0.09f, 0.09f);
            float pitch2 = Core.clamp(c.ax * 0.005f, -0.07f, 0.07f);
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
        String mn = mt == null || mt.name == null ? "" : mt.name;
        boolean isPaint = mn.startsWith("Paint");
        boolean isGlass = mn.startsWith("Glass") || mn.startsWith("Lens") || mn.startsWith("Screens");
        boolean isLamp = mn.startsWith("Lamp_Red") || mn.startsWith("LED") || mn.startsWith("Lens_Red")
                || mn.startsWith("Frit");
        boolean isCarbon = mn.startsWith("Carbon") || mn.startsWith("Piano") || mn.startsWith("Mesh_Hex");
        boolean clear = isPaint || isGlass;
        GLES30.glUniform1f(cuClear, clear ? 1f : 0f);
        GLES30.glUniform1f(cuEmisK, isLamp ? 1f : 0f);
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
