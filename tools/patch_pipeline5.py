"""رقعة جافا 5: الجو/الوقت + ظلال متعددة الطبقات + المطر + الطيور + ربط الأنسجة."""
P = '/home/user/apex_mobile/app/src/com/apex/drive/Renderer.java'
s = open(P, encoding='utf-8').read()

# ---- 1) حقول جديدة
old = "    private int poTex, poBloom, poExpo, poBloomAmt, poBlur, poVig, poGrain, poSat, poSunScreen;"
new = old + """
    private int progCopy;
    final float[] invProj = new float[16], jitterOff = new float[2];
    final float[] lview = new float[16], lproj = new float[16], lvp = new float[16];
    final float[] shadowEnd = {26f, 78f, 240f}, shadowStart = {0f, 26f, 78f};
    // الوقت والطقس
    float todHours = 17.35f, weatherT = 0f, wetTarget = 0f, sandTarget = 0f;
    boolean dayCycle = true, autoWeather = true;
    int birdVaoB = 0, birdVboB = 0, birdCountB = 0;
    int rainVaoB = 0;"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---- 2) برنامج النسخ
old = "        progBright = compile(VS_POST, FS_BRIGHT);"
new = old + "\n        progCopy = compile(VS_POST, FS_COPY);"
assert s.count(old) == 1
s = s.replace(old, new)
old = "        buildWater();\n        buildShoreTex();"
assert s.count(old) == 1
s = s.replace(old, "        buildWater();\n        buildShoreTex();\n        buildRain();\n        buildBirds();")

# ---- 3) استبدال استخدام progBright كنسخ صرف
s = s.replace("""            use(progBright);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, taaTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            GLES30.glUniform1f(uni("uThresh"), -1f);
            quad();""", """            use(progCopy);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, taaTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            quad();""")
s = s.replace("""            use(progBright);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, combineTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            GLES30.glUniform1f(uni("uThresh"), -1f);
            quad();""", """            use(progCopy);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, combineTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            quad();""")
s = s.replace("""            use(progBright);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, finalTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            GLES30.glUniform1f(uni("uThresh"), -1f);
            quad();""", """            use(progCopy);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, finalTex);
            GLES30.glUniform1i(uni("uTex"), 0);
            quad();""")

# ---- 4) ارتجاف TAA + invProj
old = "        Matrix.multiplyMM(vpTmp, 0, proj, 0, view, 0);"
new = """        // ارتجاف بكسلي (Halton) لـ TAA + مقلوب الإسقاط لـ SSAO/SSR/DOF
        jitterOff[0] = (halton(frameNo, 2) - 0.5f) * 2f / Math.max(1, wpx);
        jitterOff[1] = (halton(frameNo, 3) - 0.5f) * 2f / Math.max(1, hpx);
        proj[8] += jitterOff[0];
        proj[9] += jitterOff[1];
        invertM(proj, invProj);
        Matrix.multiplyMM(vpTmp, 0, proj, 0, view, 0);"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---- 5) استدعاء المطر والطيور داخل المشهد
old = """        // نحفظ المصفوفة السابقة لـ TAA
        System.arraycopy(vpTmp, 0, prevVP, 0, 16);"""
new = """        // جزيئات الطقس + الطيور
        drawRain(cam);
        drawBirds(cam);

        // نحفظ المصفوفة السابقة لـ TAA
        System.arraycopy(vpTmp, 0, prevVP, 0, 16);"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---- 6) كثافة الضباب المتغيّرة
s = s.replace(", FOGDENS);", ", fogDens);")

# ---- 7) توسيع setCommon
old = """        GLES30.glUniformMatrix4fv(uni("uProj"), 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uni("uView"), 1, false, view, 0);
    }
"""
new = """        GLES30.glUniformMatrix4fv(uni("uProj"), 1, false, proj, 0);
        GLES30.glUniformMatrix4fv(uni("uView"), 1, false, view, 0);
        // ظلال متعددة الطبقات + إضاءة بيئية مسبقة الترشيح + طقس
        GLES30.glUniformMatrix4fv(uni("uLightVP"), CASCADES, false, lightVP, 0);
        GLES30.glUniform4f(uni("uCascadeSplit"), cascadeSplit[0], cascadeSplit[1], cascadeSplit[2], CASCADES);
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
"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---- 8) الأساليب الجديدة: الجو/الظلال/المطر/الطيور
anchor = "    /** يحسب موضع الشمس على الشاشة (لشعلة العدسة) ومدى قوة البلوم/التمويه الحراري. */"
assert s.count(anchor) == 1
block = r'''    static float halton(int i, int b) {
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
        if (shadowTex == 0 || shadowFbo == 0 || progShadow == 0) return;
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
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glDrawBuffers(1, new int[]{GLES30.GL_COLOR_ATTACHMENT0}, 0);
        GLES30.glEnable(GLES30.GL_CULL_FACE);
    }

    /** إسقاط ظل السيارات (هيئات + عجلات) بدون مواد. */
    void drawCarsShadow() {
        if (game == null) return;
        for (Core.Car c : allCars()) {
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
        for (int i = 0; i < birdCountB; i++) {
            float ph = (float) i / birdCountB;
            float t = timeSec * (0.14f + ph * 0.03f) + ph * 6.2832f;
            float rad = 46f + ph * 70f;
            float bx = cam[0] + (float) Math.cos(t) * rad;
            float bz = cam[2] + (float) Math.sin(t) * rad;
            float by = 16f + ph * 26f + (float) Math.sin(timeSec * 0.7f + ph * 4f) * 1.6f;
            float flap = (float) Math.sin(timeSec * 7.5f + ph * 5f);
            Matrix.setIdentityM(model, 0);
            Matrix.translateM(model, 0, bx, by, bz);
            Matrix.rotateM(model, 0, (float) Math.toDegrees(-t) - 90f, 0, 1, 0);
            Matrix.scaleM(model, 0, 1.6f, 1.0f + flap * 0.55f, 1.6f);
            GLES30.glUniformMatrix4fv(uni("uModel"), 1, false, model, 0);
            normalMat3(model, nm);
            GLES30.glUniformMatrix3fv(uni("uNrmM"), 1, false, nm, 0);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 18);
        }
        GLES30.glBindVertexArray(0);
        GLES30.glEnable(GLES30.GL_CULL_FACE);
    }

'''
s = s.replace(anchor, block + anchor)
open(P, 'w', encoding='utf-8').write(s)
print('الجو/الظلال/المطر/الطيور: تم')
