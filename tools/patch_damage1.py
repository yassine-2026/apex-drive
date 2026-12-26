"""3.2: نظام تلف حقيقي — حالة دائمة تُغيّر الشكل والأداء، مشتقة من التصادم الفعلي."""
P = '/home/user/apex_mobile/app/src/com/apex/drive/Core.java'
s = open(P, encoding='utf-8').read()

# ---------- 1) حقول التلف داخل Car ----------
old = """        boolean absOn, tcsOn, espOn;"""
new = """        boolean absOn, tcsOn, espOn;
        // ===== 3.2: تلف دائم ناتج عن التصادم الفعلي =====
        static final int MAX_DENTS = 8;
        final float[] dentX = new float[MAX_DENTS], dentY = new float[MAX_DENTS],
                dentZ = new float[MAX_DENTS], dentR = new float[MAX_DENTS],
                dentD = new float[MAX_DENTS];      // مركز الانبعاج، نصف قطره، عمقه (م)
        int dentN = 0;
        float engineHealth = 1f;                    // 1 = سليم، 0 = متضرر كلياً
        float bodyHealth = 1f;
        float glassCrack = 0f;                      // 0..1 تشقق الزجاج
        boolean[] lightBroken = new boolean[4];     // FL, FR, RL, RR
        final float[] wheelHealth = {1f, 1f, 1f, 1f};
        float steerPull = 0f;                       // ميل التوجيه بعد ضربة أمامية
        float damageTotal = 0f;                     // 0..1 مؤشر عام للواجهة"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 2) تصفيرها في reset ----------
old = """            absOn = tcsOn = espOn = false;"""
new = """            absOn = tcsOn = espOn = false;
            dentN = 0; engineHealth = 1f; bodyHealth = 1f; glassCrack = 0f;
            java.util.Arrays.fill(lightBroken, false);
            java.util.Arrays.fill(wheelHealth, 1f);
            steerPull = 0f; damageTotal = 0f;"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 3) تسجيل الضرر عند التصادم بالحاجز ----------
old = """                    impact = Math.min(1f, Math.abs(vn) / 12f);
                    scrape = 0.35f;"""
new = """                    impact = Math.min(1f, Math.abs(vn) / 12f);
                    scrape = 0.35f;
                    // تلف حقيقي مشتق من طاقة الاصطدام (لا رسوم عشوائية)
                    applyImpact(Math.abs(vn), nx * n, nz * n, Math.abs(off) > lim * 0.9f);"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 4) دالة التلف + تأثيرها الفيزيائي ----------
old = """        interface LapListener { void run(Car c); }"""
new = """        /**
         * يسجّل ضرراً حقيقياً من تصادم: انبعاج هندسي عند نقطة اللمس + أضرار ميكانيكية.
         * كل القيم مشتقة من سرعة الاقتراب الفعلية، لا من مؤقتات عشوائية.
         */
        void applyImpact(float vn, float nx, float nz, boolean wall) {
            float energy = vn * vn * 0.5f;                      // ~J/kg
            if (vn < 1.2f) return;
            // نقطة الاصطدام بالنسبة للسيارة (أمام/خلف حسب إشارة السرعة الطولية)
            float sh = (float) Math.sin(h), ch = (float) Math.cos(h);
            float lx = (nx * sh + nz * ch) * 2.1f;              // طولي
            float lz = (-nx * ch + nz * sh) * 0.95f;            // عرضي
            float px = x + sh * lx + ch * lz;
            float pz = z + ch * lx - sh * lz;
            float py = y + 0.55f;
            float depth = clamp(energy / 260f, 0.008f, 0.22f);  // 8 مم .. 22 سم
            float radius = clamp(0.35f + energy / 900f, 0.35f, 1.4f);
            addDent(px, py, pz, radius, depth);
            // أضرار ميكانيكية
            bodyHealth = Math.max(0f, bodyHealth - depth * 1.1f);
            engineHealth = Math.max(0.25f, engineHealth - depth * 0.55f);
            damageTotal = clamp(1f - bodyHealth, 0f, 1f);
            if (energy > 55f) glassCrack = Math.min(1f, glassCrack + energy / 900f);
            // مصابيح: تنكسر عند ضربة قوية من الأمام/الخلف
            if (energy > 40f) {
                if (lx > 0.6f) { lightBroken[0] = true; lightBroken[1] = true; }
                if (lx < -0.6f) { lightBroken[2] = true; lightBroken[3] = true; }
            }
            // تلف عجلة قريبة من الضربة ⇒ تماسك أقل واستدارة أسوأ
            int wi = (lz > 0 ? 0 : 1) + (lx < 0 ? 2 : 0);
            wheelHealth[wi] = Math.max(0.25f, wheelHealth[wi] - depth * 1.6f);
            // ميل توجيه تدريجي عند الضربات الأمامية
            if (lx > 0.5f) steerPull = clamp(steerPull + depth * (lz > 0 ? 0.05f : -0.05f), -0.12f, 0.12f);
        }

        void addDent(float px, float py, float pz, float rad, float depth) {
            if (dentN < MAX_DENTS) {
                dentX[dentN] = px; dentY[dentN] = py; dentZ[dentN] = pz;
                dentR[dentN] = rad; dentD[dentN] = depth; dentN++;
            } else {
                // إن امتلأ السجل نُعمّق الانبعاج الأقرب بدل تجاهل الضربة
                int best = 0; float bd = 1e9f;
                for (int i = 0; i < MAX_DENTS; i++) {
                    float d = (dentX[i] - px) * (dentX[i] - px) + (dentZ[i] - pz) * (dentZ[i] - pz);
                    if (d < bd) { bd = d; best = i; }
                }
                dentD[best] = Math.min(0.26f, dentD[best] + depth * 0.7f);
                dentR[best] = Math.min(1.6f, dentR[best] + rad * 0.3f);
            }
        }

        interface LapListener { void run(Car c); }"""
assert s.count(old) == 1
s = s.replace(old, new)
open(P, 'w', encoding='utf-8').write(s)
print('core damage ok')
