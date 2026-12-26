"""رقعة جافا 3: إعادة هيكلة draw() — ظلال ثم مشهد ثم حل MSAA ثم سلسلة ما بعد المعالجة."""
P = '/home/user/apex_mobile/app/src/com/apex/drive/Renderer.java'
s = open(P, encoding='utf-8').read()

old_head = """    void draw(float[] cam, float[] target, float fov) {
        timeSec += game != null ? (float) Math.min(game.lastDt, 0.05f) : 0.016f;
        if (game != null) speedBlur = game.speedBlur;
        // نحوّل المشهد كاملاً إلى FBO إضاءة عالية (HDR) ثم نمرّره بمعالجة لاحقة
        if (hdrFbo != 0) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hdrFbo);
            GLES30.glViewport(0, 0, wpx, hpx);
        }
        GLES30.glClearColor(0f, 0f, 0f, 1f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);"""
new_head = """    /** المُنسّق: جو → ظلال → مشهد → حل MSAA → ما بعد المعالجة. */
    void draw(float[] cam, float[] target, float fov) {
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
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);"""
assert s.count(old_head) == 1
s = s.replace(old_head, new_head)

old_tail = """        // اتجاه النظر لشعلة العدسة
        float[] fwd = {target[0] - cam[0], target[1] - cam[1], target[2] - cam[2]};
        float fl = (float) Math.sqrt(fwd[0] * fwd[0] + fwd[1] * fwd[1] + fwd[2] * fwd[2]);
        if (fl > 1e-4f) { fwd[0] /= fl; fwd[1] /= fl; fwd[2] /= fl; }
        updateSunScreen(cam, fwd);

        // ===== ما بعد المعالجة: بلوم + ACES + شعلة عدسة + ضباب حركة + فينييت =====
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, wpx, hpx);
        postProcess();
    }"""
new_tail = """        // نحفظ المصفوفة السابقة لـ TAA
        System.arraycopy(vpTmp, 0, prevVP, 0, 16);
        havePrevVP = true;
        GLES30.glDrawBuffers(1, new int[]{GLES30.GL_COLOR_ATTACHMENT0}, 0);
    }"""
assert s.count(old_tail) == 1
s = s.replace(old_tail, new_tail)

# نستبدل postProcess القديم بالكامل
i0 = s.index("    /** المسار الكامل: سطوع → تمويه أفقي/عمودي → تركيب ACES على الشاشة. */")
i1 = s.index("    /** يحسب موضع الشمس على الشاشة (لشعلة العدسة) ومدى قوة البلوم/التمويه الحراري. */")
new_post = r'''    /** رسم رباعي ملء الشاشة (بلا سمات: gl_VertexID). */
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
        for (int i = 0; i < 2; i++) {
            bindTarget(ssaoFbo2, ssaoTex2, hw, hh);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ssaoTex);
            GLES30.glUniform2f(uni("uDir"), (i == 0 ? 1f : 0f) / hw * 1.6f, (i == 0 ? 0f : 1f) / hh * 1.6f);
            quad();
            // تبديل
            int t = ssaoTex; ssaoTex = ssaoTex2; ssaoTex2 = t;
            int f = ssaoFbo; ssaoFbo = ssaoFbo2; ssaoFbo2 = f;
        }

        // ---- 2) SSR (انعكاسات شاشة) نصف الدقة
        if (qualityHigh) {
            bindTarget(ssrFbo, ssrTex, hw, hh);
            use(progSsr);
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
            use(progBright);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, taaTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            GLES30.glUniform1f(uni("uThresh"), -1f);
            quad();
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, taaHistFbo);
            GLES30.glViewport(0, 0, w, h);
            use(progBright);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, combineTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            GLES30.glUniform1f(uni("uThresh"), -1f);
            quad();
            colorForBloom = combineTex;
        }

        // ---- 5) أشعة الشمس الحجمية (ربع الدقة)
        bindTarget(godFbo, godTex, qw, qh);
        use(progGod);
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
        for (int i = 0; i < 2; i++) {
            bindTarget(bloomFboB, bloomTexB, qw, qh);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA);
            GLES30.glUniform2f(uni("uDir"), (i == 0 ? 1f : 0f) / qw * 1.4f, (i == 0 ? 0f : 1f) / qh * 1.4f);
            quad();
            int t = bloomTexA; bloomTexA = bloomTexB; bloomTexB = t;
            int f = bloomFboA; bloomFboA = bloomFboB; bloomFboB = f;
        }

        // ---- 8) التركيب النهائي (ACES + LUT + CA + DOF + فينييت + حبيبات)
        bindTarget(finalFbo, finalTex, w, h);
        use(progFinal);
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
        GLES30.glUniform4f(uni("uParams3"), focusDist, 26f, 0.55f, 0f);
        quad();

        // ---- 9) FXAA → شاشة
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, w, h);
        if (progFxaa != 0 && !msaaOn) {
            use(progFxaa);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, finalTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            GLES30.glUniform2f(uni("uTexel"), texel[0], texel[1]);
            quad();
        } else {
            use(progBright);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, finalTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            GLES30.glUniform1f(uni("uThresh"), -1f);
            quad();
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
    }

'''
s = s[:i0] + new_post + s[i1:]
open(P, 'w', encoding='utf-8').write(s)
print('draw/post: تم')
