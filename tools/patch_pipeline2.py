"""رقعة جافا 2: مخازن FBO الكاملة، بناء LUT وIBL، الظلال المتعددة، وسلسلة ما بعد المعالجة."""
P = '/home/user/apex_mobile/app/src/com/apex/drive/Renderer.java'
s = open(P, encoding='utf-8').read()

# ============ 1) compile صحح: دعم شيدر عمق بدون FS ============
s = s.replace('progShadow = compile(VS_SHADOW, "", true);', 'progShadow = compileDepth(VS_SHADOW);')
s = s.replace("""    static int compile(String vs, String fs) {""",
"""    static int compileDepth(String vs) {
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
    }

    static int compile(String vs, String fs) {""")

# ============ 2) استبدال createFBOs / releaseFBOs ============
i0 = s.index('    /** FBO الإضاءة العالية (RGBA16F) + نصفتا بلوم بدقة الربع. */')
i1 = s.index('    /** موضع أي يونيفورم في البرنامج الحالي (مع تخزين مؤقت). */')
new_fbo = r'''    /* ================= إنشاء المخازن ================= */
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

        // --- MSAA 4× (يُختبر فعلياً؛ يُلغى تلقائياً عند أي فشل)
        msaaOn = false;
        if (hdrFbo != 0) {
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
        expFbo = mkFbo(expTexA);
        bloomTexA = mkTex(qw, qh, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        bloomTexB = mkTex(qw, qh, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT);
        bloomFboA = mkFbo(bloomTexA);
        bloomFboB = mkFbo(bloomTexB);
        finalTex = mkTex(w, h, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE);
        finalFbo = mkFbo(finalTex);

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
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0);
        GLES30.glViewport(0, 0, w, h);
        taaReset = true;
        if (lutTex == 0) buildLUT();
        if (cubeTex == 0) buildIBL();
        modelStatus += ("HDR" + (msaaOn ? "+MSAA4" : "") + " · ");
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

'''
s = s[:i0] + new_fbo + s[i1:]
open(P, 'w', encoding='utf-8').write(s)
print('FBO/LUT/IBL: تم')
