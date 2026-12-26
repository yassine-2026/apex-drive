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
    private int uProj, uView, uModel, uSun, uCam, uFogC, uFogD, uUnlit, uSpec;
    private int suInvVP, suSun, suSky;

    // تضاريس وأسفلت حقيقيان
    Terrain terrNear, terrFar;
    private int progTerr;
    private int tuProj, tuView, tuSun, tuCam, tuFogC, tuFogD, tuMode;
    private int tuTA, tuTB, tuTC, tuTD, tuTE, tuTF;
    private int texGroundA, texGroundN, texRockA, texRockN, texRoadA, texRoadN, texSky;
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

    // اتجاه الشمس مشتق من HDRI الحقيقي (alps_field): ارتفاع 42.1°، سمت 36.1°
    static final float[] SUN = {0.437f, 0.670f, -0.599f};
    static final float[] FOG = {0.60f, 0.65f, 0.70f};
    static final float FOGDENS = 0.00040f;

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
            "in vec3 vDir; uniform sampler2D uSky; uniform vec3 uSunDir; out vec4 oc;\n" +
            "void main(){\n" +
            "  vec3 d=normalize(vDir);\n" +
            "  float u=atan(d.z,d.x)/6.2831853+0.5;\n" +
            "  float v=acos(clamp(d.y,-1.0,1.0))/3.1415926;\n" +
            "  vec3 col=texture(uSky,vec2(u,v)).rgb;\n" +
            "  col=pow(col,vec3(1.06));\n" +
            "  float s=max(dot(d,normalize(uSunDir)),0.0);\n" +
            "  col+=vec3(1.0,0.88,0.66)*pow(s,260.0)*1.35;\n" +
            "  col+=vec3(1.0,0.82,0.58)*pow(s,16.0)*0.14;\n" +
            "  oc=vec4(col,1.0);\n" +
            "}\n";

    // ---------------- تضاريس حقيقية + أسفلت حقيقي ----------------
    static final String VS_TERR = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec3 aNrm;\n" +
            "layout(location=2) in float aShade;\n" +
            "layout(location=3) in vec2 aUV;\n" +
            "uniform mat4 uProj,uView;\n" +
            "out vec3 vN,vW; out float vSh; out vec2 vUV;\n" +
            "void main(){ vW=aPos; vN=aNrm; vSh=aShade; vUV=aUV;\n" +
            "  gl_Position=uProj*uView*vec4(aPos,1.0); }";

    static final String FS_TERR = "#version 300 es\n" +
            "precision highp float;\n" +
            "in vec3 vN,vW; in float vSh; in vec2 vUV;\n" +
            "uniform vec3 uSun,uCam,uFogC; uniform float uFogD,uMode;\n" +
            "uniform sampler2D uTA,uTB,uTC,uTD,uTE,uTF;\n" +
            "out vec4 oc;\n" +
            "vec3 s2l(vec3 c){ return pow(c,vec3(2.2)); }\n" +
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
            "    alb=s2l(texture(uTE,tuv,1.0).rgb)*0.80;\n" +
            "    nmp=texture(uTF,tuv*vec2(2.0,2.0)).rgb*2.0-1.0;\n" +
            "    gloss=0.45; nstr=0.55;\n" +
            "  } else {\n" +
            "    tuv=vUV*0.042;\n" +
            "    float slope=1.0-clamp(N.y,0.0,1.0);\n" +
            "    float rockW=smoothstep(0.32,0.74,slope);\n" +
            "    rockW=clamp(rockW+smoothstep(120.0,300.0,vW.y-1850.0)*0.45,0.0,1.0);\n" +
            "    vec3 gA=s2l(texture(uTA,tuv).rgb);\n" +
            "    vec3 gB=s2l(texture(uTA,tuv*0.317+vec2(0.37,0.61)).rgb);\n" +
            "    vec3 gC=s2l(texture(uTA,tuv*1.83+vec2(0.11,0.29)).rgb);\n" +
            "    gA=gA*0.62+gB*0.26+gC*0.12;\n" +
            "    float lum=dot(gA,vec3(0.30,0.59,0.11));\n" +
            "    gA=mix(vec3(lum),gA,0.80)*vec3(1.00,0.99,0.94);\n" +
            "    float macro=texture(uTA,vW.xz*0.0042).g;\n" +
            "    gA*=mix(0.74,1.20,macro);\n" +
            "    vec3 gN=texture(uTB,tuv).rgb*2.0-1.0;\n" +
            "    vec3 bw=pow(abs(N),vec3(4.0)); bw/=max(bw.x+bw.y+bw.z,1e-4);\n" +
            "    vec2 ux=vW.zy*0.075, uy=vW.xz*0.075, uz=vW.xy*0.075;\n" +
            "    vec3 rA=s2l(texture(uTC,ux).rgb)*bw.x+s2l(texture(uTC,uy).rgb)*bw.y+s2l(texture(uTC,uz).rgb)*bw.z;\n" +
            "    vec3 rN1=texture(uTD,ux).rgb*2.0-1.0, rN2=texture(uTD,uy).rgb*2.0-1.0, rN3=texture(uTD,uz).rgb*2.0-1.0;\n" +
            "    rA*=vec3(0.86,0.84,0.80);\n" +
            "    alb=mix(gA,rA,rockW);\n" +
            "    nmp=mix(gN,(rN1*bw.x+rN2*bw.y+rN3*bw.z),rockW);\n" +
            "    gloss=0.10; nstr=0.95;\n" +
            "  }\n" +
            "  float fade=clamp(1.0-dist/190.0,0.0,1.0);\n" +
            "  mat3 tf=cotFrame(N,vW,tuv*7.0);\n" +
            "  vec3 Nm=normalize(tf*vec3(nmp.xy*nstr*mix(0.22,1.0,fade),max(nmp.z,0.30)));\n" +
            "  if(!gl_FrontFacing) Nm=-Nm;\n" +
            "  float ndl=max(dot(Nm,L),0.0);\n" +
            "  float sh=clamp(vSh,0.0,1.0);\n" +
            "  if(uMode>0.5) sh=max(sh,0.88);\n" +
            "  vec3 skyA=mix(vec3(0.038,0.042,0.040),vec3(0.090,0.120,0.170),clamp(N.y*0.5+0.5,0.0,1.0));\n" +
            "  vec3 sunC=vec3(1.00,0.94,0.84)*2.05;\n" +
            "  vec3 col=alb*(skyA*sh*1.55+sunC*ndl*sh);\n" +
            "  vec3 H=normalize(L+V);\n" +
            "  float sp=pow(max(dot(Nm,H),0.0),mix(10.0,300.0,gloss));\n" +
            "  col+=vec3(1.0,0.96,0.90)*sp*(uMode>0.5?0.55:0.05)*ndl*sh;\n" +
            "  col=col/(1.0+col)*1.12;\n" +
            "  col=pow(clamp(col,0.0,1.0),vec3(1.0/2.2));\n" +
            "  float f=1.0-exp(-pow(dist*uFogD,1.75)*1.25);\n" +
            "  col=mix(col,uFogC,clamp(f,0.0,0.985));\n" +
            "  oc=vec4(col,1.0);\n" +
            "}\n";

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
            "  vec3 env=mix(vec3(0.30,0.28,0.25),vec3(0.62,0.74,0.98),up)*1.02;\n" +
            "  env+=vec3(1.0,0.74,0.44)*pow(max(dot(R,L),0.0),26.0)*1.15;\n" +
            "  vec3 diff=base.rgb*(1.0-metal*0.85);\n" +
            "  float shin=exp2(11.0*(1.0-rough));\n" +
            "  vec3 H=normalize(L+V);\n" +
            "  float spec=pow(max(dot(N,H),0.0),shin)*(shin+8.0)/22.0;\n" +
            "  float rim=pow(1.0-NdotV,3.0);\n" +
            "  float clear=clamp((0.16-rough)*5.2,0.0,1.0)*(1.0-metal*0.75);\n" +   // زجاج/طلاء لامع
            "  vec3 refl=F*env*(0.58-rough*0.26);\n" +            // انعكاس مضبوط: لا يشبّع أبيض
            "  refl=min(refl,vec3(0.72));\n" +
            "  vec3 specC=vec3(1.0,0.95,0.88)*spec*0.26*(0.35+0.65*metal);\n" +
            "  specC=specC/(vec3(1.0)+specC);\n" +                     // عزل اللمعة (لا أبيض محروق)
            "  vec3 col=diff*(0.48+0.58*ndl)*vec3(1.05,1.00,0.94)\n" +
            "          +diff*vec3(0.13,0.15,0.21)*max(N.y,0.0)\n" +
            "          +refl\n" +
            "          +env*rim*0.09\n" +
            "          +specC\n" +
            "          +uEmis;\n" +
            "  col*=mix(1.0,0.62,clear);\n" +
            "  if(col.r>0.78||col.g>0.78||col.b>0.78){ vec3 k=max(col-vec3(0.78),vec3(0.0)); col=min(col,vec3(0.78))+k/(vec3(1.0)+k*2.2); }\n" +
            "  float d=length(uCam-vW);\n" +
            "  float f=1.0-exp(-pow(d*uFogD,2.0));\n" +
            "  col=mix(col,uFogC,clamp(f,0.0,0.97));\n" +
            "  oc=vec4(col,a);\n" +
            "}";

    /* ---- آثار إطارات شبه شفافة بحواف ناعمة (كانت مستطيلات سوداء معتمة) ---- */
    static final String VS_SKID = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec2 aUV;\n" +
            "layout(location=2) in float aA;\n" +
            "uniform mat4 uProj,uView;\n" +
            "out vec2 vUV; out float vA; out vec3 vW;\n" +
            "void main(){ vUV=aUV; vA=aA; vW=aPos; gl_Position=uProj*uView*vec4(aPos,1.0); }";

    static final String FS_SKID = "#version 300 es\n" +
            "precision highp float;\n" +
            "in vec2 vUV; in float vA; in vec3 vW;\n" +
            "uniform vec3 uCam,uFogC; uniform float uFogD;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  float edge=1.0-smoothstep(0.30,0.5,abs(vUV.x-0.5));\n" +   // تلاشي عند الحافتين
            "  float a=vA*edge;\n" +
            "  if(a<0.01) discard;\n" +
            "  float d=length(uCam-vW);\n" +
            "  float f=1.0-exp(-pow(d*uFogD,2.0));\n" +
            "  vec3 c=mix(vec3(0.075,0.072,0.070),uFogC,clamp(f,0.0,0.85));\n" +
            "  oc=vec4(c,a);\n" +
            "}";

    /* ---- ظلال ناعمة حقيقية + دخان: قناع إشعاعي في الشيدر (لا مستطيلات سوداء) ---- */
    static final String VS_SOFT = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec2 aUV;\n" +
            "layout(location=2) in vec4 aCol;\n" +
            "uniform mat4 uProj,uView;\n" +
            "out vec2 vUV; out vec4 vCol; out vec3 vW;\n" +
            "void main(){ vUV=aUV; vCol=aCol; vW=aPos; gl_Position=uProj*uView*vec4(aPos,1.0); }";

    static final String FS_SOFT = "#version 300 es\n" +
            "precision highp float;\n" +
            "in vec2 vUV; in vec4 vCol; in vec3 vW;\n" +
            "uniform vec3 uCam,uFogC; uniform float uFogD,uSoft;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec2 d=vUV-0.5; float r=length(d)*2.0;\n" +
            "  float mask=1.0-smoothstep(0.25,1.0,r);\n" +
            "  float a=vCol.a*mask*uSoft;\n" +
            "  if(a<0.004) discard;\n" +
            "  float dist=length(uCam-vW);\n" +
            "  float f=1.0-exp(-pow(dist*uFogD,2.0));\n" +
            "  oc=vec4(mix(vCol.rgb,uFogC,clamp(f,0.0,0.9)),a);\n" +
            "}";

    /* ---- شجر: sprite نباتي باختبار شفافية وحجب ظل بسيط ---- */
    static final String VS_VEG = "#version 300 es\n" +
            "layout(location=0) in vec3 aPos;\n" +
            "layout(location=1) in vec2 aUV;\n" +
            "layout(location=2) in float aTint;\n" +
            "uniform mat4 uProj,uView;\n" +
            "out vec2 vUV; out vec3 vW; out float vT;\n" +
            "void main(){ vUV=aUV; vT=aTint; vW=aPos; gl_Position=uProj*uView*vec4(aPos,1.0); }";

    static final String FS_VEG = "#version 300 es\n" +
            "precision highp float;\n" +
            "in vec2 vUV; in vec3 vW; in float vT;\n" +
            "uniform sampler2D uTex; uniform vec3 uSun,uCam,uFogC; uniform float uFogD;\n" +
            "out vec4 oc;\n" +
            "void main(){\n" +
            "  vec4 tx=texture(uTex,vUV);\n" +
            "  if(tx.a<0.35) discard;\n" +
            "  vec3 base=tx.rgb*vT*vec3(0.74,1.00,0.62);\n" +
            "  vec3 L=normalize(uSun);\n" +
            "  float ndl=0.62+0.38*abs(L.y);\n" +
            "  vec3 col=base*(0.55+0.75*ndl)*vec3(1.05,1.00,0.92)*1.05;\n" +
            "  float dist=length(uCam-vW);\n" +
            "  float f=1.0-exp(-pow(dist*uFogD,2.0));\n" +
            "  col=mix(col,uFogC,clamp(f,0.0,0.95));\n" +
            "  oc=vec4(col,1.0);\n" +
            "}";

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
    }

    /** يُحمّل التضاريس الحقيقية والنُسخ الحقيقية من الأصول. */
    void loadWorldAssets() {
        texGroundA = loadTex("world/tex/ground_albedo.jpg", true);
        texGroundN = loadTex("world/tex/ground_normal.jpg", false);
        texRockA = loadTex("world/tex/rock_albedo.jpg", true);
        texRockN = loadTex("world/tex/rock_normal.jpg", false);
        texRoadA = loadTex("world/tex/road_albedo.jpg", true);
        texRoadN = loadTex("world/tex/road_normal.jpg", false);
        texSky = loadTex("world/tex/sky.jpg", true);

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
            float[] steel = {0.56f, 0.575f, 0.60f};
            float[] post = {0.30f, 0.31f, 0.33f};
            float o = t.wall - 0.45f;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float off = o * sgn;
                for (int i = 0; i < t.N; i++) {
                    int j = (i + 1) % t.N;
                    float ax = t.PX[i] + t.NX[i] * off, az = t.PZ[i] + t.NZ[i] * off;
                    float bx = t.PX[j] + t.NX[j] * off, bz = t.PZ[j] + t.NZ[j] * off;
                    float ay = t.PY[i] - 0.10f, by = t.PY[j] - 0.10f;
                    // حزام معدني بارتفاع 34 سم وثلاث طبقات (يعطي انعكاساً جانبياً)
                    for (int k = 0; k < 3; k++) {
                        float h0 = 0.42f + k * 0.115f, h1 = h0 + 0.105f;
                        float[] c2 = (k == 1) ? new float[]{steel[0] * 0.86f, steel[1] * 0.86f, steel[2] * 0.88f} : steel;
                        float[] p0 = {ax, ay + h0, az}, p1 = {bx, by + h0, bz};
                        float[] p2 = {bx, by + h1, bz}, p3 = {ax, ay + h1, az};
                        mb.quad(p0, p1, p2, p3, c2);
                    }
                }
                // أعمدة كل 4 أمتار
                for (int i = 0; i < t.N; i += 2) {
                    float yaw = (float) Math.atan2(t.TX[i], t.TZ[i]);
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
            float[] c = {0.255f, 0.300f, 0.255f};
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
        float nearP = (game.camMode == 1) ? 0.12f : 0.25f;
        Matrix.perspectiveM(proj, 0, fov, (float) wpx / Math.max(1, hpx), nearP, 4200f);
        Matrix.multiplyMM(vpTmp, 0, proj, 0, view, 0);
        Terrain.frustumPlanes(vpTmp, frustum);

        // السماء (HDRI حقيقية من جبال الألب)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthMask(false);
        GLES30.glUseProgram(progSky);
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
        drawVegetation(cam);

        GLES30.glUseProgram(progMain);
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
    }

    /** يرسم التضاريس الحقيقية (قريبة + بعيدة) ثم سطح الأسفلت الحقيقي. */
    void drawTerrain(float[] cam, float[] fr) {
        if (progTerr == 0) return;
        GLES30.glUseProgram(progTerr);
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
        int[] ids = {texGroundA, texGroundN, texRockA, texRockN, texRoadA, texRoadN};
        int[] loc = {tuTA, tuTB, tuTC, tuTD, tuTE, tuTF};
        for (int i = 0; i < 6; i++) {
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
        GLES30.glUseProgram(progSkid);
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

    /** يرسم كل الظلال الناعمة — يُستدعى قبل السيارات. */
    void drawShadows() {
        if (progSoft == 0 || game.player == null) return;
        softBuf.clear();
        softN = 0;
        float sunY = Math.max(0.25f, SUN[1]);
        for (Core.Car c : game.cars) {
            float dxs = -SUN[0] / sunY * 0.75f, dzs = -SUN[2] / sunY * 0.75f;
            float y = c.y + 0.045f;
            // ظل مزدوج: نواة داكنة + هالة أوسع = انتقال ناعم واقعي
            softQuad(c.x + dxs * 0.5f, y, c.z + dzs * 0.5f, 1.55f, 2.9f, c.h, 0.02f, 0.02f, 0.03f, 0.72f);
            softQuad(c.x + dxs * 0.9f, y - 0.012f, c.z + dzs * 0.9f, 2.15f, 3.9f, c.h, 0.03f, 0.03f, 0.04f, 0.34f);
        }
        flushSoft(true);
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
            float sz = sm[6] * (0.6f + sm[5] * 1.4f) * 1.6f;
            float a = Math.max(0f, 1f - sm[5]) * 0.42f;
            float gg = sm[7];
            softQuad(sm[0], sm[1], sm[2], sz, sz, 0f, gg, gg * 0.98f, gg * 0.96f, a);
        }
        flushSoft(false);
    }

    void flushSoft(boolean depthWrite) {
        if (softN == 0) return;
        softBuf.position(0);
        GLES30.glUseProgram(progSoft);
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
        texVeg = loadTex("world/tex/tree_pine.png", true);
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
        modelStatus += ("شجر " + planted + " · ");
    }

    int plant(java.util.ArrayList<Float> buf, Terrain terr, float step, float half, int stride, float scale) {
        int planted = 0;
        for (float z = -half; z <= half; z += step) {
            for (float x = -half; x <= half; x += step) {
                int ix = (int) (x / step), iz = (int) (z / step);
                float jx = x + (hash2(ix, iz) - 0.5f) * step * 0.95f;
                float jz = z + (hash2(ix + 977, iz - 331) - 0.5f) * step * 0.95f;
                float forest = vnoise(jx / 210f, jz / 210f) * 0.65f + vnoise(jx / 70f, jz / 70f) * 0.35f;
                float dens = Core.clamp((forest - 0.34f) * 2.1f, 0f, 1f);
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
                float hgt = (5.0f + hash2(ix * 3, iz * 7) * 8.5f) * scale;
                hgt *= 0.85f + Math.min(0.35f, (dmin - near) / 220f);
                float wid = hgt * 0.433f;
                float tint = 0.80f + hash2(ix + 7, iz + 13) * 0.42f;
                float rot = hash2(ix - 5, iz + 29) * 6.2831f;
                float by = y - 0.18f;
                for (int k = 0; k < 3; k++) {
                    double ang = rot + k * Math.PI / 3.0;
                    float ax = (float) Math.cos(ang) * wid * 0.5f;
                    float az = (float) Math.sin(ang) * wid * 0.5f;
                    float[] vx = {jx - ax, jx + ax, jx + ax, jx - ax, jx + ax, jx - ax};
                    float[] vy = {by, by, by + hgt, by, by + hgt, by + hgt};
                    float[] vz = {jz - az, jz + az, jz + az, jz - az, jz + az, jz - az};
                    float[] tu = {0f, 1f, 1f, 0f, 1f, 0f};
                    float[] tv = {1f, 1f, 0f, 1f, 0f, 0f};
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
        GLES30.glUseProgram(progVeg);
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
