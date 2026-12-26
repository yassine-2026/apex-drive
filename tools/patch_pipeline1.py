"""رقعة جافا: تستبدل برامج/مخازن/مسار الرسم في Renderer.java بخط أنابيب 3.0 الكامل.
يُشغَّل مرة واحدة (idempotent عبر العلامات)."""
import re

P = '/home/user/apex_mobile/app/src/com/apex/drive/Renderer.java'
s = open(P, encoding='utf-8').read()

# ---------- 1) الحقول ----------
anchor = "    float bloomThresh = 0.85f;\n    float speedBlur = 0f;"
fields = anchor + """
    // ===== 3.0: ظلال متعددة الطبقات + SSAO/SSR/TAA/DOF/تكيّف تعريض/LUT =====
    private int progShadow, progCube, progLum, progAdapt, progSsaoObj, progSsr, progCombine,
            progTaa, progGod, progFinal, progFxaa, progRain, progBird;
    private int quadVao, gbufTex, hdrDepthTex;
    private int msaaFbo, msaaColorRb, msaaGbufRb, msaaDepthRb;
    boolean msaaOn = false;
    private int ssaoFbo, ssaoTex, ssaoFbo2, ssaoTex2, ssrFbo, ssrTex,
            combineFbo, combineTex, taaFbo, taaTex, taaHistFbo, taaHistTex,
            godFbo, godTex, lumFbo, lumTex, expFbo, expTexA, expTexB,
            finalFbo, finalTex, shadowFbo, shadowTex, cubeTex, lutTex;
    boolean taaReset = true;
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
"""
assert s.count(anchor) == 1
s = s.replace(anchor, fields)

# ---------- 2) البرامج ----------
old_prog = s[s.index("        progBright = compile(VS_POST, FS_BRIGHT);"):
             s.index("        poSunScreen = GLES30.glGetUniformLocation(progPost, \"uSunScreen\");") + len('        poSunScreen = GLES30.glGetUniformLocation(progPost, "uSunScreen");')]
new_prog = """        progShadow = compile(VS_SHADOW, "", true);
        progCube = compile(VS_CUBE, FS_CUBE);
        progLum = compile(VS_POST, FS_LUM);
        progAdapt = compile(VS_POST, FS_ADAPT);
        progSsaoObj = compile(VS_POST, FS_SSAO);
        progSsr = compile(VS_POST, FS_SSR);
        progCombine = compile(VS_POST, FS_COMBINE);
        progTaa = compile(VS_POST, FS_TAA);
        progGod = compile(VS_POST, FS_GOD);
        progBright = compile(VS_POST, FS_BRIGHT);
        progBlur = compile(VS_POST, FS_BLUR);
        progFinal = compile(VS_POST, FS_FINAL);
        progFxaa = compile(VS_POST, FS_FXAA);
        progRain = compile(VS_RAIN, FS_RAIN);
        progBird = compile(VS_BIRD, FS_BIRD);
        progPost = progFinal;"""
s = s.replace(old_prog, new_prog)

open(P, 'w', encoding='utf-8').write(s)
print('الحقول والبرامج: تم')
