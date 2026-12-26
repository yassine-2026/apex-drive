package com.apex.drive;

/**
 * APEX DRIVE — نواة المحاكاة (Java خالص، بلا أي اعتماد على أندرويد)
 *
 * مكوّنات النموذج:
 *  - حلبة إجرائية بإحداثيات قوسية + تضاريس (صعود/هبوط).
 *  - إطار Magic Formula بالتزامن الطولي/الجانبي (قرص احتكاك).
 *  - أربع عجلات مستقلة: سرعة دوران، انزلاق طولي (slip ratio)، زاوية انزلاق.
 *  - نقل حمل طولي وجانبي مع توزيع صلابة ميل، وحمل هوائي.
 *  - محرك بعزم ومنحنى، علبة 7 سرعات، تفاضل محدود الانزلاق (LSD).
 *  - ABS و TCS و ESP تعمل على العجلات فعلياً (عزم فرملة/قطع عزم).
 */
final class Core {

    static final float G = 9.81f, RHO = 1.225f, TAU = (float) (Math.PI * 2);

    static float clamp(float v, float a, float b) { return v < a ? a : (v > b ? b : v); }
    static float lerp(float a, float b, float t) { return a + (b - a) * t; }
    static float sign(float v) { return v < 0 ? -1f : 1f; }
    static float rad(float d) { return d * (float) Math.PI / 180f; }
    static float normAngle(float a) {
        while (a > Math.PI) a -= TAU;
        while (a < -Math.PI) a += TAU;
        return a;
    }

    /* ==================================================================
       1) منحنى الإطار — Magic Formula موحّد للطولية والجانبية
       ================================================================== */
    static float magic(float slip, float B, float C, float E) {
        float bs = B * slip;
        return (float) Math.sin(C * Math.atan(bs - E * (bs - Math.atan(bs))));
    }

    /* ==================================================================
       2) الحلبة
       ================================================================== */
    static final class Track {
        int N;
        float step, length;
        float[] PX, PZ, PY;      // نقاط مركز الخط
        float[] TX, TZ;          // مماسات (وحدة)
        float[] NX, NZ;          // عمودي يسار
        float[] K;               // انحناء (1/م، بإشارة)
        float[] SLOPE;           // ميل طولي (راديان)
        final float half = 8.0f, curb = 1.4f, wall = 11.0f;
        /** ارتفاع سطح الإسفلت المرئي فوق منحنى الحلبة PY — مرجع واحد للرسم والفيزياء. */
        static final float ROAD_LIFT = 0.06f;
        /** ارتفاع سطح الطريق الفعلي عند موضع طولي (م). كل تماس العجلات يُقاس منه. */
        float surfaceY(float sPos) { return PY[idx(sPos)] + ROAD_LIFT; }

        Track() {
            final int RAW = 2400;
            float[] rx = new float[RAW], rz = new float[RAW], rd = new float[RAW];
            for (int i = 0; i < RAW; i++) {
                // 3.0: حلبة ساحلية — انعكاس z حتى تكون البحر على يمين السائق
                double th = TAU * i / RAW;
                double r = 540 + 128 * Math.sin(3 * th) + 58 * Math.sin(5 * th + 1.15)
                        + 30 * Math.cos(2 * th - 0.4) + 16 * Math.sin(9 * th + 2.1);
                rx[i] = (float) (Math.cos(th) * r);
                rz[i] = (float) (-Math.sin(th) * r);
            }
            float total = 0;
            for (int i = 0; i < RAW; i++) {
                int j = (i + 1) % RAW;
                rd[i] = (float) Math.hypot(rx[j] - rx[i], rz[j] - rz[i]);
                total += rd[i];
            }
            float target = 2.0f;
            N = Math.max(64, (int) (total / target));
            step = total / N;
            length = step * N;
            PX = new float[N]; PZ = new float[N]; PY = new float[N];
            TX = new float[N]; TZ = new float[N];
            NX = new float[N]; NZ = new float[N];
            K = new float[N]; SLOPE = new float[N];
            int seg = 0; float segPos = 0;
            for (int i = 0; i < N; i++) {
                float tg = i * step;
                while (segPos + rd[seg] < tg) { segPos += rd[seg]; seg = (seg + 1) % RAW; }
                int j = (seg + 1) % RAW;
                float t = (tg - segPos) / Math.max(rd[seg], 1e-4f);
                PX[i] = rx[seg] + (rx[j] - rx[seg]) * t;
                PZ[i] = rz[seg] + (rz[j] - rz[seg]) * t;
            }
            for (int i = 0; i < N; i++) {
                int i0 = (i - 1 + N) % N, i1 = (i + 1) % N;
                float tx = PX[i1] - PX[i0], tz = PZ[i1] - PZ[i0];
                float L = (float) Math.hypot(tx, tz);
                if (L < 1e-5f) L = 1;
                TX[i] = tx / L; TZ[i] = tz / L;
                NX[i] = -TZ[i]; NZ[i] = TX[i];
            }
            float[] k0 = new float[N];
            for (int i = 0; i < N; i++) {
                int a = (i - 6 + N) % N, b = (i + 6) % N;
                float cross = TX[a] * TZ[b] - TZ[a] * TX[b];
                float dot = TX[a] * TX[b] + TZ[a] * TZ[b];
                k0[i] = (float) Math.atan2(cross, dot) / (12 * step);
            }
            for (int i = 0; i < N; i++) {
                float s = 0;
                for (int k = -8; k <= 8; k++) s += k0[(i + k + N) % N];
                K[i] = s / 17f;
            }
            // تضاريس: تلال لطيفة (تلال ±14 متر)
            for (int i = 0; i < N; i++) {
                double ph = (double) i / N * TAU;
                PY[i] = (float) (5.5 * Math.sin(2 * ph + 0.6) + 3.0 * Math.sin(3.7 * ph + 2.0)
                        + 1.2 * Math.sin(7 * ph + 1.0));
            }
            // تنعيم التضاريس
            float[] py2 = new float[N];
            for (int i = 0; i < N; i++) {
                float s = 0;
                for (int k = -12; k <= 12; k++) s += PY[(i + k + N) % N];
                py2[i] = s / 25f;
            }
            System.arraycopy(py2, 0, PY, 0, N);
            for (int i = 0; i < N; i++) {
                int i1 = (i + 1) % N;
                SLOPE[i] = clamp((float) Math.atan2(PY[i1] - PY[i], step), -0.055f, 0.055f);
            }
            float[] sl = new float[N];
            for (int i = 0; i < N; i++) {
                float s = 0;
                for (int k = -10; k <= 10; k++) s += SLOPE[(i + k + N) % N];
                sl[i] = s / 21f;
            }
            System.arraycopy(sl, 0, SLOPE, 0, N);
        }

        int idx(float s) {
            float ss = ((s % length) + length) % length;
            int i = (int) (ss / step);
            if (i < 0) i = 0;
            if (i >= N) i = N - 1;
            return i;
        }

        float yAt(float s) { return PY[idx(s)] + ROAD_LIFT; }

        /** يستبدل المنحدر الإجرائي بملف ارتفاع طريق حقيقي (من DEM حقيقي) ويعيد حساب الميل. */
        void applyProfile(float[] prof, float pstep) {
            int m = prof.length;
            if (m < 8) return;
            for (int i = 0; i < N; i++) {
                float t = (float) i / N * m;
                int j = (int) t;
                float f = t - j;
                if (j < 0) j = 0;
                if (j >= m) j = m - 1;
                int j1 = (j + 1) % m;
                PY[i] = prof[j] * (1 - f) + prof[j1] * f;
            }
            for (int i = 0; i < N; i++) {
                int i1 = (i + 1) % N;
                SLOPE[i] = clamp((float) Math.atan2(PY[i1] - PY[i], step), -0.13f, 0.13f);
            }
        }
        float slopeAt(float s) { return SLOPE[idx(s)]; }
        float headingAt(float s) { int i = idx(s); return (float) Math.atan2(TX[i], TZ[i]); }

        void pointAt(float s, float off, float[] out) {
            float ss = ((s % length) + length) % length;
            float f = ss / step;
            int i = (int) f; if (i >= N) i = N - 1;
            int j = (i + 1) % N;
            float t = f - i;
            out[0] = lerp(PX[i], PX[j], t) + lerp(NX[i], NX[j], t) * off;
            out[1] = lerp(PZ[i], PZ[j], t) + lerp(NZ[i], NZ[j], t) * off;
            out[2] = lerp(PY[i], PY[j], t);
        }

        /** إسقاط نقطة على المسار → s, off (+يسار), فهرس، ومتجه عمودي */
        final float[] pr = new float[6];
        void project(float x, float z, int lastIdx) {
            int best = lastIdx, W = 40;
            float bestD = Float.MAX_VALUE;
            for (int k = -W; k <= W; k++) {
                int i = ((lastIdx + k) % N + N) % N;
                float dx = x - PX[i], dz = z - PZ[i];
                float d = dx * dx + dz * dz;
                if (d < bestD) { bestD = d; best = i; }
            }
            if (bestD > 60f * 60f) {
                for (int i = 0; i < N; i += 2) {
                    float dx = x - PX[i], dz = z - PZ[i];
                    float d = dx * dx + dz * dz;
                    if (d < bestD) { bestD = d; best = i; }
                }
            }
            float dx = x - PX[best], dz = z - PZ[best];
            float along = dx * TX[best] + dz * TZ[best];
            float off = dx * NX[best] + dz * NZ[best];
            float s = (best * step + along);
            s = ((s % length) + length) % length;
            pr[0] = s; pr[1] = off; pr[2] = best; pr[3] = NX[best]; pr[4] = NZ[best]; pr[5] = K[best];
        }
    }

    /* ==================================================================
       3) مواصفات السيارة
       ================================================================== */
    static final class Spec {
        String id, name, desc;
        float mass, wheelbase, cgH, tw, torqueMax, torquePeakRpm, redline, idle;
        float[] gears; float finalDrive, eff, CdA, ClA, brakeF, brakeR, handbrake;
        float muF, muR, wheelR, steerMax, lsd, engineInertia;
        boolean awd; float rollFront;
        float[] color, accent;
        /** موضع عين السائق داخل السيارة (إحداثيات محلية: +x يسار، +z أمام، y من الأرض). */
        float[] eye = {0.36f, 1.16f, -0.28f};
        /**
         * مواضع عقد العجلات داخل المجسم (مقيسة من ملفات GLB نفسها — انظر tools/wheel_check.py).
         * ترتيب: 0=FL 1=FR 2=RL 3=RR. y = نصف قطر الإطار ⇒ الأسفل عند 0 بالضبط.
         */
        float[][] wheelNode;

        /** مواضع عقد العجلات لكل مجسم — تُطابق GLB حرفياً ويتحقق منها tools/wheel_check.py. */
        static float[][] nodesFor(String id) {
            if ("super".equals(id)) return new float[][]{
                    {0.830f, 0.330f, 1.300f}, {-0.830f, 0.330f, 1.300f},
                    {0.825f, 0.355f, -1.340f}, {-0.825f, 0.355f, -1.340f}};
            if ("coupe".equals(id)) return new float[][]{
                    {0.772f, 0.335f, 1.240f}, {-0.772f, 0.335f, 1.240f},
                    {0.785f, 0.350f, -1.220f}, {-0.785f, 0.350f, -1.220f}};
            return new float[][]{
                    {0.775f, 0.325f, 1.320f}, {-0.775f, 0.325f, 1.320f},
                    {0.775f, 0.325f, -1.280f}, {-0.775f, 0.325f, -1.280f}};
        }

        Spec(String id, String name, String desc, float mass, float wb, float cgH, float tw,
             float torqueMax, float peakRpm, float redline, float idle,
             float[] gears, float fin, float eff, boolean awd, float lsd,
             float CdA, float ClA, float brakeF, float brakeR, float handbrake,
             float muF, float muR, float wheelR, float steerDeg, float rollFront, float engInertia,
             float[] color, float[] accent) {
            this.id = id; this.name = name; this.desc = desc;
            this.mass = mass; this.wheelbase = wb; this.cgH = cgH; this.tw = tw;
            this.torqueMax = torqueMax; this.torquePeakRpm = peakRpm;
            this.redline = redline; this.idle = idle;
            this.gears = gears; this.finalDrive = fin; this.eff = eff;
            this.awd = awd; this.lsd = lsd;
            this.CdA = CdA; this.ClA = ClA;
            this.brakeF = brakeF; this.brakeR = brakeR; this.handbrake = handbrake;
            this.muF = muF; this.muR = muR; this.wheelR = wheelR;
            this.steerMax = rad(steerDeg); this.rollFront = rollFront; this.engineInertia = engInertia;
            this.color = color; this.accent = accent;
            this.wheelNode = nodesFor(id);
        }

        static final Spec[] CARS = {
            // 0: هاتش الساخن — نظير فولكسفاغن Golf 8 R (رباعي الدفع، 2.60 م قاعدة عجلات)
            new Spec("hatch", "HATCH R", "رباعي الدفع · 300 حصان · نظير Golf 8 R",
                    1520, 2.60f, 0.52f, 1.55f, 420, 4200, 7000, 900,
                    new float[]{3.42f, 2.16f, 1.56f, 1.21f, 0.98f, 0.82f, 0.68f},
                    3.72f, 0.92f, true, 0.42f, 0.74f, 1.35f, 14500, 9000, 12000,
                    1.28f, 1.26f, 0.325f, 34f, 0.56f, 0.22f,
                    new float[]{0.62f, 0.055f, 0.06f}, new float[]{0.05f, 0.05f, 0.06f}),
            // 1: كوبيه بمحرك خلفي — نظير بورشه 911 (دفع خلفي، 2.46 م)
            new Spec("coupe", "COUPE RS", "دفع خلفي · محرك خلفي · 2.46 م قاعدة عجلات",
                    1500, 2.46f, 0.47f, 1.54f, 450, 4600, 7600, 850,
                    new float[]{3.30f, 2.05f, 1.50f, 1.18f, 0.96f, 0.80f, 0.66f},
                    3.85f, 0.92f, false, 0.55f, 0.72f, 1.32f, 14800, 9200, 7000,
                    1.30f, 1.28f, 0.335f, 33f, 0.60f, 0.20f,
                    new float[]{0.10f, 0.23f, 0.17f}, new float[]{0.05f, 0.06f, 0.07f}),
            // 2: سوبركار بمحرك أوسط — 2.64 م، دفع خلفي، تماسك أعلى
            new Spec("super", "SUPER GT", "محرك أوسط · 560 نيوتن.م · تماسك أقصى",
                    1450, 2.64f, 0.44f, 1.66f, 560, 5200, 8200, 950,
                    new float[]{3.55f, 2.20f, 1.60f, 1.24f, 1.00f, 0.83f, 0.70f},
                    3.55f, 0.93f, false, 0.62f, 0.78f, 1.45f, 15500, 10000, 11000,
                    1.34f, 1.32f, 0.340f, 32f, 0.54f, 0.24f,
                    new float[]{0.90f, 0.66f, 0.06f}, new float[]{0.06f, 0.06f, 0.06f})
        };

        static {
            // مواضع عيون السائقين الحقيقية (مشتقة من موضع عجلة القيادة في كل مجسم glTF)
            // (5) العيون مقيسة على مجسمات glTF نفسها بـ tools/camera_check.py:
            // نقطة العين في الكابينة تبعد ≥ 0.13 م عن أقرب سطح أمام/تحت العين،
            // أي أكبر من قرب مستوى الرسم في وضع الكابينة (0.12 م) ⇒ لا قصّ داخل الشبكة.
            CARS[0].eye = new float[]{0.36f, 1.20f, -0.34f};   // هاتش: خلوص 0.191 م
            CARS[1].eye = new float[]{0.34f, 1.11f, -0.33f};   // كوبيه: خلوص 0.142 م
            CARS[2].eye = new float[]{0.34f, 0.94f, -0.23f};   // سوبركار (منخفضة): خلوص ~0.18 م
        }
    }

    /** allowRev: الرجوع للخلف مسموح فقط لقائد حقيقي أثناء السباق (ليس للـAI ولا في القوائم). */
    static final class Input { float steer, throttle, brake, hand; boolean auto = true, allowRev = false; }
    static final class Assist { boolean abs = true, tcs = true, esp = true; }

    /* ==================================================================
       4) السيارة — نموذج رباعي العجلات
       ================================================================== */
    static final class Car {
        Spec spec; Track track;
        // حالة الجسم
        float x, z, y, h;            // موضع + اتجاه
        float u, v, r;               // سرعات في إطار الجسم
        float vx, vz;                // سرعة عالمية (للكاميرا والتصادم)
        float ax, ay;                // تسارعات (مُرشَّحة)
        float steerAngle, throttle, brake, hand;
        boolean inReverse;
        float revHold = 0f;
        int gear = 1; float rpm, shiftTimer;
        float axF, ayF;              // تسارع مُرشَّح لنقل الحمل
        // عجلات: 0=أمامي يسار، 1=أمامي يمين، 2=خلفي يسار، 3=خلفي يمين
        final float[] omega = new float[4];
        final float[] slipRatio = new float[4];
        final float[] slipAngleW = new float[4];
        final float[] load = new float[4];
        final float[] spin = new float[4];   // عرض بصري لدوران العجلة
        final float[] alphaRelax = new float[4];  // زاوية انزلاق مُرخّاة (طول استرخاء الإطار)
        float wheelAngleVis;
        // الحلبة
        int idx; float s, off, lapDist; int lap;
        float travelled, impact, scrape, driftScore, driftActive;
        boolean absOn, tcsOn, espOn;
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
        float damageTotal = 0f;                     // 0..1 مؤشر عام للواجهة
        boolean finished; float finishTime, bestLapT, lastLapT, lastCross;
        float lapClock;      // زمن اللفّة الحالية (يُصفَّر عند العبور)
        // ===== 3.3: تعليق مرئي + حركة رأسية حقيقية =====
        final float[] wheelComp = new float[4];   // انضغاط التعليق (م) لكل عجلة، موجب = انضغاط
        float vy;                                  // سرعة رأسية (م/ث)
        float airTime;                             // زمن الطيران (ث)
        float landImpact;                          // شدة آخر هبوط 0..1
        float rideHeight = 1f;
        float bodyRollVis, bodyPitchVis;   // ميلان/ميل الهيكل المستخدم في الرسم (للتعليق البصري)
        float maxImpactVn;                 // أقصى سرعة اقتراب في تصادم (م/ث) — للتشخيص والاختبار
        boolean isPlayer; String name;
        int lapLast;                 // آخر لفة معروفة (للواجهة)
        float wheelSpinVis[] = new float[4];
        Input input = new Input();
        final Track trackRef;
        float surfaceMuCache = 1f;
        final float[] dbg = new float[16];   // تشخيص

        Car(Spec spec, Track track) {
            this.spec = spec; this.track = track; this.trackRef = track;
            reset(0, 0);
        }

        void reset(float s0, float off0) {
            float[] p = new float[3];
            track.pointAt(s0, off0, p);
            x = p[0]; z = p[1]; y = p[2];
            idx = track.idx(s0);
            h = track.headingAt(s0);
            u = v = r = 0; vx = vz = 0; ax = ay = axF = ayF = 0;
            gear = 1; rpm = spec.idle; shiftTimer = 0;
            steerAngle = 0; throttle = 0; brake = 0; hand = 0; inReverse = false;
            s = ((s0 % track.length) + track.length) % track.length;
            off = off0; lapDist = 0; lap = 0; travelled = 0;
            impact = 0; scrape = 0; driftScore = 0; driftActive = 0;
            for (int i = 0; i < 4; i++) { omega[i] = 0; spin[i] = 0; slipRatio[i] = 0; slipAngleW[i] = 0; alphaRelax[i] = 0; }
            absOn = tcsOn = espOn = false;
            java.util.Arrays.fill(wheelComp, 0f);
            vy = 0f; airTime = 0f; landImpact = 0f; rideHeight = 1f; maxImpactVn = 0f;
            dentN = 0; engineHealth = 1f; bodyHealth = 1f; glassCrack = 0f;
            lapClock = 0f; lastLapT = 0f; bestLapT = 0f;
            java.util.Arrays.fill(lightBroken, false);
            java.util.Arrays.fill(wheelHealth, 1f);
            steerPull = 0f; damageTotal = 0f;
            lastCross = -1; lapLast = 0;
        }

        float speed() { return (float) Math.hypot(u, v); }
        float kmh() { return speed() * 3.6f; }

        float torqueAt(float rpmIn) {
            float rp = clamp(rpmIn, spec.idle, spec.redline);
            float xx = (rp - spec.torquePeakRpm) / (spec.redline - spec.idle);
            float curve = Math.max(0, 1 - 1.85f * xx * xx - 0.25f * Math.max(0, xx));
            float low = clamp((rp - spec.idle) / (spec.torquePeakRpm - spec.idle), 0, 1);
            return spec.torqueMax * curve * (0.55f + 0.45f * (float) Math.pow(low, 0.7));
        }

        float gearRatio() {
            if (inReverse) return -3.40f * spec.finalDrive;      // ترس الرجوع
            int g = (int) clamp((float) gear, 1f, (float) spec.gears.length) - 1;
            g = Math.max(0, Math.min(spec.gears.length - 1, g));
            return spec.gears[g] * spec.finalDrive;
        }

        float surfaceMu() {
            float a = Math.abs(off);
            if (a < track.half - 0.5f) return 1.0f;
            if (a < track.half + track.curb) return 0.90f;
            if (a < track.wall - 2.2f) return 0.52f;
            return 0.40f;
        }

        String gearLabel() {
            if (u < -1f) return "R";
            if (gear == 1 && throttle < 0.02f && speed() < 1f) return "N";
            return String.valueOf(gear);
        }

        /* ---------- خطوة فيزيائية واحدة ---------- */
        void step(float dt, Input in, Assist as) {
            step(dt, in, as, 12000f);
        }

        /** ‏subRate: عدد خطوات نموذج الإطار في الثانية (12000 للاعب، أقل للسيارات البعيدة). */
        void step(float dt, Input in, Assist as, float subRate) {
            if (!finished) lapClock += dt;
            final Spec sp = spec;
            final float m = sp.mass, L = sp.wheelbase, aF = L * 0.47f, bR = L * 0.53f;
            final float tw = sp.tw, R = sp.wheelR;
            final float Iz = m * L * L / 12f * 1.35f + 90f;

            // ---- تنعيم المدخلات (بدالات وسكان)
            float kIn = 1 - (float) Math.exp(-dt * 14);
            throttle += (in.throttle - throttle) * kIn;
            brake += (in.brake - brake) * kIn;
            hand += (in.hand - hand) * kIn;
            throttle = clamp(throttle, 0, 1);
            brake = clamp(brake, 0, 1);
            hand = clamp(hand, 0, 1);

            // ---- توجيه: حد يقل بالسرعة + معدل دوران محدود
            float spd = speed();
            float speedFactor = lerp(1f, 0.42f, clamp(spd / 58f, 0, 1));
            float maxSteer = sp.steerMax * speedFactor;
            // ميل توجيه دائم بعد ضربة أمامية (يجب تصحيحه بالسكانية)
            float targetSteer = clamp(in.steer + steerPull, -1.15f, 1.15f) * maxSteer;
            float rate = rad(360) * dt;
            steerAngle += clamp(targetSteer - steerAngle, -rate, rate);
            float delta = steerAngle;

            // ---- ميل الطريق (جاذبية طولية)
            float slope = track.slopeAt(s);
            float gSlope = -m * G * (float) Math.sin(slope);

            // ---- أحمال العجلات: ساكن + هوائي + نقل حمل (مُرشَّح)
            float aero = 0.5f * RHO * sp.ClA * spd * spd;
            float FzF = m * G * bR / L + aero * 0.44f;
            float FzR = m * G * aF / L + aero * 0.56f;
            float dLong = m * axF * sp.cgH / L;
            float dLat = m * ayF * sp.cgH / tw;
            float rollF = sp.rollFront, rollR = 1 - rollF;
            float Nfl = FzF * 0.5f - dLong * 0.5f - dLat * rollF;
            float Nfr = FzF * 0.5f - dLong * 0.5f + dLat * rollF;
            float Nrl = FzR * 0.5f + dLong * 0.5f - dLat * rollR;
            float Nrr = FzR * 0.5f + dLong * 0.5f + dLat * rollR;
            load[0] = Math.max(60f, Nfl); load[1] = Math.max(60f, Nfr);
            load[2] = Math.max(60f, Nrl); load[3] = Math.max(60f, Nrr);

            // ---- المحرك ودوران المحرك
            if (shiftTimer > 0) shiftTimer -= dt;
            float avgOmegaDriven = 0; int nd = 0;
            for (int i = 0; i < 4; i++) {
                boolean driven = sp.awd || i >= 2;
                if (driven) { avgOmegaDriven += omega[i]; nd++; }
            }
            if (nd > 0) avgOmegaDriven /= nd;
            float rpmWheel = Math.abs(avgOmegaDriven) / TAU * Math.abs(gearRatio()) * 60f;
            rpm = clamp(Math.max(sp.idle, rpmWheel), sp.idle, sp.redline);

            // ---- ترس الرجوع: اضغط الفرامل والسيارة واقفة → تمشي للخلف. دواسة الوقود تعيدك للأمام.
            if (in.auto && shiftTimer <= 0) {
                if (in.allowRev && !inReverse && speed() < 1.2f && brake > 0.30f && throttle < 0.08f) {
                    inReverse = true; gear = 1; shiftTimer = 0.12f; revHold = 0.35f;
                } else if (inReverse && (throttle > 0.08f || u > 1.6f)) {
                    inReverse = false; gear = 1; shiftTimer = 0.12f;
                }
            }
            if (inReverse) revHold = Math.max(0f, revHold - dt);
            if (in.auto && shiftTimer <= 0 && !inReverse) {
                if (rpm > sp.redline - 420 && gear < sp.gears.length) { gear++; shiftTimer = 0.20f; }
                else if (rpm < 3100 && gear > 1) { gear--; shiftTimer = 0.14f; }
            }

            float surf = surfaceMu();
            surfaceMuCache = surf;
            // التلف يُضعف التماسك (عجلة متضررة = تماسك أقل)
            float whF = (wheelHealth[0] + wheelHealth[1]) * 0.5f;
            float whR = (wheelHealth[2] + wheelHealth[3]) * 0.5f;
            float airK = airTime > 0.02f ? 0.06f : 1f;   // لا تماسك في الهواء
            float muF = sp.muF * surf * (0.55f + 0.45f * whF) * airK;
            float muR = sp.muR * surf * (0.55f + 0.45f * whR) * airK;

            // ---- TCS: قطع عزم عند فرط دوران العجلات المدفوعة
            float driveIn = inReverse ? brake : throttle;
            if (inReverse && u < -9f) driveIn = 0f;              // حدّ سرعة الرجوع
            float engineTorque = torqueAt(rpm) * driveIn * (shiftTimer > 0 ? 0.15f : 1f)
                    * (0.45f + 0.55f * engineHealth);   // محرك متضرر = عزم أقل
            if (inReverse) engineTorque *= 0.72f;
            tcsOn = false;
            if (as.tcs && driveIn > 0.05f) {
                float maxSlip = 0;
                for (int i = 0; i < 4; i++) if (sp.awd || i >= 2) maxSlip = Math.max(maxSlip, slipRatio[i]);
                if (maxSlip > 0.16f) {
                    float cut = clamp(1f - (maxSlip - 0.16f) * 2.4f, 0.15f, 1f);
                    engineTorque *= cut;
                    tcsOn = true;
                }
            }
            // مضاعف انطلاق (قابض/محوّل عزم): يضاعف العزم عند السرعات المنخفضة في الترس الأول
            float launch = (gear == 1 && !inReverse) ? clamp(1.90f - speed() / 26f, 1.0f, 1.90f) : 1.0f;
            float axleTorque = engineTorque * gearRatio() * sp.eff * launch;

            // ---- ESP: كبح انتقائي + قطع عزم عند فرط الدوران
            espOn = false;
            float brakeBias = 0.62f;
            float[] brakeTorque = new float[4];
            float slipBody = (float) Math.atan2(v, Math.max(Math.abs(u), 3f));
            if (as.esp) {
                float over = Math.abs(r) * L / Math.max(Math.abs(u), 4f);
                if (Math.abs(slipBody) > rad(12) || over > 0.62f) {
                    espOn = true;
                    engineTorque *= 0.60f;
                    float fix = clamp((Math.abs(slipBody) - rad(12)) * 2.0f + (over - 0.62f) * 1.5f, 0f, 1f);
                    if (r > 0) {   // دوران يمين زائد → كبح العجلة الأمامية اليسرى والخلفية اليسرى
                        brakeTorque[0] += sp.brakeF * 0.30f * fix;
                        brakeTorque[2] += sp.brakeR * 0.16f * fix;
                    } else {
                        brakeTorque[1] += sp.brakeF * 0.30f * fix;
                        brakeTorque[3] += sp.brakeR * 0.16f * fix;
                    }
                }
            }

            // ---- عزم الفرامل على العجلات
            for (int i = 0; i < 4; i++) {
                boolean front = i < 2;
                float pedalBrake = inReverse ? 0f : brake;
                brakeTorque[i] += pedalBrake * (front ? sp.brakeF : sp.brakeR) * (front ? brakeBias : (1 - brakeBias)) * 2f;
                if (!front) brakeTorque[i] += hand * sp.handbrake;
            }

            // ---- توزيع عزم المحرك على العجلات (تفاضل محدود الانزلاق)
            float[] driveTorque = new float[4];
            if (sp.awd) {
                float frontShare = 0.42f, rearShare = 0.58f;
                float wAvgF = (omega[0] + omega[1]) * 0.5f, wAvgR = (omega[2] + omega[3]) * 0.5f;
                float dF = (omega[0] - omega[1]) * sp.lsd * 26f;
                driveTorque[0] = axleTorque * frontShare * 0.5f - dF;
                driveTorque[1] = axleTorque * frontShare * 0.5f + dF;
                float dR = (omega[2] - omega[3]) * sp.lsd * 26f;
                driveTorque[2] = axleTorque * rearShare * 0.5f - dR;
                driveTorque[3] = axleTorque * rearShare * 0.5f + dR;
            } else {
                float dR = (omega[2] - omega[3]) * sp.lsd * 34f;
                driveTorque[2] = axleTorque * 0.5f - dR;
                driveTorque[3] = axleTorque * 0.5f + dR;
            }

            // ---- لكل عجلة: انزلاق، قوى، دوران — بخطوات فرعية لدقة الاستقرار
            float Fx = 0, Fy = 0, Mz = 0;
            float cosD = (float) Math.cos(delta), sinD = (float) Math.sin(delta);
            final float IwBase = 1.15f;
            float ratio = gearRatio();
            float reflected = sp.engineInertia * ratio * ratio;      // قصور المحرك المنعكس
            float[] Ieff = new float[4];
            for (int i = 0; i < 4; i++) {
                boolean driven = sp.awd || i >= 2;
                float share = sp.awd ? 0.25f : 0.5f;
                Ieff[i] = IwBase + (driven ? reflected * share : 0f);
            }
            int nSub = Math.max(1, Math.round(dt * subRate));
            float subDt = dt / nSub;
            float[] fxW = new float[4], fybW = new float[4];
            for (int sIdx = 0; sIdx < nSub; sIdx++) {
                for (int i = 0; i < 4; i++) {
                    boolean front = i < 2;
                    float e = (i % 2 == 0) ? tw * 0.5f : -tw * 0.5f;   // +يسار
                    float ai = front ? aF : -bR;
                    float vLong = u + r * e;
                    float vLat = v - ai * r;
                    float cd = front ? cosD : 1f, sd = front ? sinD : 0f;
                    float vLongW = vLong * cd - vLat * sd;
                    float vLatW = vLong * sd + vLat * cd;

                    float absLong = Math.max(Math.abs(vLongW), 1.4f);
                    float kappa = clamp((omega[i] * R - vLongW) / absLong, -4f, 4f);
                    float alphaRaw = (float) Math.atan2(vLatW, absLong);
                    // استرخاء الإطار: طول استرخاء ≈ 0.45 م → ثابت زمني = طول/سرعة
                    float tauRelax = clamp(0.45f / Math.max(absLong, 2.5f), 0.012f, 0.09f);
                    alphaRelax[i] += (alphaRaw - alphaRelax[i]) * (1 - (float) Math.exp(-subDt / tauRelax));
                    float alpha = alphaRelax[i];

                    float mu = (front ? muF : muR) * (float) Math.pow(1400f / Math.max(load[i], 220f), 0.085f);
                    float N = load[i];
                    float peak = Math.max(1f, mu * N);

                    float fx0 = peak * magic(kappa, 11.5f, 1.62f, 0.92f);
                    float fy0 = -peak * magic(alpha, 10.2f, 1.38f, 0.96f);
                    float mag = (float) Math.hypot(fx0 / peak, fy0 / peak);
                    if (mag > 1f) { fx0 /= mag; fy0 /= mag; }

                    // عزم الفرملة مع تعديل ABS
                    float bt = brakeTorque[i];
                    if (as.abs && (brake > 0.05f || inReverse) && Math.abs(kappa) > 0.17f && Math.abs(omega[i]) > 0.8f) {
                        bt *= clamp(1f - (Math.abs(kappa) - 0.17f) * 3.0f, 0.16f, 1f);
                        absOn = true;
                    }
                    // ---- تكامل ضمني لدوران العجلة (يستقر عند الانزلاق الصفري)
                    float ks = peak * 11.5f * 1.62f;               // ميل منحنى الإطار عند الصفر
                    float tq = driveTorque[i] - bt * sign(omega[i] == 0 ? 1f : omega[i]);
                    float iDt = Ieff[i] / subDt;
                    float denom = iDt + ks * R * R / absLong;
                    omega[i] = (iDt * omega[i] + tq + ks * vLongW * R / absLong) / Math.max(denom, 1e-3f);
                    // إعادة حساب الانزلاق والقوة بالمنحنى الحقيقي بعد التحديث
                    kappa = clamp((omega[i] * R - vLongW) / absLong, -4f, 4f);
                    fx0 = peak * magic(kappa, 11.5f, 1.62f, 0.92f);
                    mag = (float) Math.hypot(fx0 / peak, fy0 / peak);
                    if (mag > 1f) { fx0 /= mag; fy0 /= mag; }
                    if (Math.abs(omega[i]) < 0.25f && driveIn < 0.02f && brake > 0.3f && !inReverse) omega[i] = 0;

                    fxW[i] = fx0;
                    fybW[i] = -fx0 * sd + fy0 * cd;
                    slipRatio[i] = kappa; slipAngleW[i] = alpha;
                }
            }
            for (int i = 0; i < 4; i++) {
                boolean front = i < 2;
                float e = (i % 2 == 0) ? tw * 0.5f : -tw * 0.5f;
                float ai = front ? aF : -bR;
                float cd = front ? cosD : 1f, sd = front ? sinD : 0f;
                float fx0 = fxW[i];
                float fxb = fx0 * cd + fybW[i] * 0f;   // fy0 سبق تحويله
                float fy0 = fybW[i];                    // قوة جانبية في إطار الجسم (تقريب جيد)
                Fx += fxb; Fy += fy0;
                Mz += (ai * fy0 - e * fxb);
                dbg[i] = fx0; dbg[4 + i] = fy0;
                spin[i] += omega[i] * dt;
            }
            if (brake < 0.05f && !inReverse) absOn = false;

            // ---- مقاومة هوائية + دحرجة + ميل
            float drag = 0.5f * RHO * sp.CdA * u * Math.abs(u);
            float roll = 0.016f * m * G * sign(u);
            float engineBrake = (driveIn < 0.05f && Math.abs(u) > 1f) ? 0.10f * m * G * sign(u) : 0f;
            float FxTotal = Fx - drag - roll - engineBrake + gSlope;
            dbg[8] = Fx; dbg[9] = driveTorque[2]; dbg[10] = brakeTorque[2]; dbg[11] = engineTorque;
            dbg[12] = axleTorque; dbg[13] = rpm;
            dbg[14] = Fy; dbg[15] = Mz;
            float FyTotal = Fy;

            // ---- ديناميكا الجسم
            float du = FxTotal / m - v * r;
            float dv = FyTotal / m + u * r;
            float dr = -Mz / Iz;

            u += du * dt; v += dv * dt; r += dr * dt;
            if (!Float.isFinite(u)) u = 0;
            if (!Float.isFinite(v)) v = 0;
            if (!Float.isFinite(r)) r = 0;
            if (Math.abs(u) < 0.4f) v *= 0.92f;
            r *= (1f - 0.35f * dt);          // إخماد ياو أساسي (احتكاك الإطارات)
            v *= (1f - 0.10f * dt);

            float axNow = FxTotal / m, ayNow = FyTotal / m;
            ax = axNow; ay = ayNow;
            float kF = 1 - (float) Math.exp(-dt / 0.055f);
            axF += (axNow - axF) * kF;
            ayF += (ayNow - ayF) * kF;

            // ---- تكامل الموضع
            float sinH = (float) Math.sin(h), cosH = (float) Math.cos(h);
            vx = u * sinH - v * cosH;
            vz = u * cosH + v * sinH;
            x += vx * dt; z += vz * dt; h += r * dt;
            travelled += (float) Math.hypot(vx, vz) * dt;
            wheelAngleVis += u / R * dt;

            // ---- الحلبة: موضع، سطح، حواجز، لفات
            track.project(x, z, idx);
            float pS = track.pr[0], pOff = track.pr[1];
            int pIdx = (int) track.pr[2];
            float nx = track.pr[3], nz = track.pr[4];
            off = pOff; idx = pIdx;
            float ds = pS - s;
            if (ds < -track.length * 0.5f) ds += track.length;
            if (ds > track.length * 0.5f) ds -= track.length;
            lapDist += ds;
            s = pS;
            if (lapDist >= track.length) {
                lapDist -= track.length;
                lap++;
                // زمن اللفّة الفعلي لهذه السيارة (كان غير مسجَّل قبل 3.2)
                lastLapT = lapClock;
                if (lastLapT > 1f && (bestLapT <= 0f || lastLapT < bestLapT)) bestLapT = lastLapT;
                lapClock = 0f;
                if (onLap != null) onLap.run(this);
            }
            if (lapDist < 0) lapDist = 0;

            // ================= 3.3: الحركة الرأسية والتعليق =================
            // قبل 3.3 كان y يُساوى سطح المسار كل خطوة ⇒ لا طيران ولا هبوط ولا تعليق.
            float surfY = track.yAt(s);
            float slopeV = (float) Math.tan(track.slopeAt(s)) * u;   // سرعة رأسية منحدرة على المنحدر
            if (y <= surfY + 0.001f) {
                // ---- على الأرض (أو صعدنا منحدراً): السطح يحمل السيارة
                float impactV = Math.max(0f, -vy);
                if (airTime > 0.02f && impactV > 1.0f) {
                    landImpact = clamp(impactV / 9f, 0f, 1f);
                    for (int wi = 0; wi < 4; wi++)
                        wheelComp[wi] = Math.min(0.10f, 0.015f + landImpact * 0.085f);
                    // لا ضرر إلا لهبوط حقيقي عنيف: سرعة رأسية > 6 م/ث (سقوط > 1.8 م)
                    // قبل ذلك كان كل تعرّض بسيط فوق تلال الطريق يُنتج 3% ضرر بلا أي تصادم.
                    if (impactV > 6.0f && airTime > 0.35f) applyLandingDamage(impactV);
                }
                y = surfY;
                vy = Math.max(0f, slopeV);
                airTime = 0f;
            } else {
                float gap = y - surfY;
                if (gap < 0.03f && vy <= 0.35f) {
                    // فوق السطح بمسافة صغيرة ⇒ نتبع السطح، لكن الهبوط السريع صدمة حقيقية
                    if (vy < -1.0f) {
                        landImpact = clamp(-vy / 9f, 0f, 1f);
                        for (int wi = 0; wi < 4; wi++)
                            wheelComp[wi] = Math.min(0.10f, 0.015f + landImpact * 0.085f);
                        if (landImpact > 0.30f) applyImpact(landImpact * 5f, 0f, 0f, false);
                    }
                    y = surfY;
                    vy = Math.max(0f, slopeV);
                    airTime = 0f;
                } else {
                    // ---- في الهواء: جاذبية حقيقية فقط، ولا قوى إطارات
                    vy -= G * dt;
                    y += vy * dt;
                    airTime += dt;
                    if (y <= surfY) {
                        float impactV = Math.max(0f, -vy);
                        landImpact = clamp(impactV / 9f, 0f, 1f);
                        for (int wi = 0; wi < 4; wi++)
                            wheelComp[wi] = Math.min(0.10f, 0.015f + landImpact * 0.085f);
                        y = surfY;
                        vy = 0f;
                        airTime = 0f;
                        if (impactV > 6.0f) applyLandingDamage(impactV);
                    }
                }
            }
            landImpact = Math.max(0f, landImpact - dt * 1.5f);
            // انضغاط التعليق من الحمل الفعلي: حمل أكبر ⇒ انضغاط أكبر (موجب)
            float staticLoad = m * G * 0.25f;
            for (int wi = 0; wi < 4; wi++) {
                float f = load[wi] / Math.max(200f, staticLoad);
                float target = clamp((f - 1f) * 0.05f, -0.055f, 0.095f);
                if (airTime > 0.02f) target = -0.055f;          // في الهواء: التعليق ممتد تماماً
                wheelComp[wi] += (target - wheelComp[wi]) * (1f - (float) Math.exp(-dt / 0.05f));
            }
            // حواجز
            float lim = track.wall - 0.95f;
            if (Math.abs(off) > lim) {
                float n = sign(off);
                float push = Math.abs(off) - lim;
                x -= nx * n * push; z -= nz * n * push;
                float sh = (float) Math.sin(h), ch = (float) Math.cos(h);
                float vxw = u * sh - v * ch, vzw = u * ch + v * sh;
                float vn = vxw * nx * n + vzw * nz * n;
                if (vn > 0) {
                    float rest = 0.16f;
                    float nvx = vxw - nx * n * vn * (1 + rest);
                    float nvz = vzw - nz * n * vn * (1 + rest);
                    u = nvx * sh + nvz * ch;
                    v = -nvx * ch + nvz * sh;
                    impact = Math.min(1f, Math.abs(vn) / 12f);
                    scrape = 0.35f;
                    // تلف حقيقي مشتق من طاقة الاصطدام (لا رسوم عشوائية)
                    applyImpact(Math.abs(vn), nx * n, nz * n, Math.abs(off) > lim * 0.9f);
                    u *= 1 - Math.min(0.25f, Math.abs(vn) / 60f);
                } else scrape = 0;
                r *= 1 - Math.min(0.3f, Math.abs(vn) / 45f);
                for (int i = 0; i < 4; i++) omega[i] *= 1 - Math.min(0.4f, Math.abs(vn) / 40f);
            } else scrape = Math.max(0, scrape - dt * 3f);
            if (impact > 0) impact = Math.max(0, impact - dt * 1.8f);

            // نقاط انزلاق
            boolean drifting = Math.abs(v) > 3.2f && speed() > 9f;
            if (drifting) { driftActive += dt; driftScore += speed() * Math.abs(v) * dt * 0.42f; }
            else {
                driftActive = Math.max(0, driftActive - dt * 2f);
                if (driftActive <= 0) driftScore *= (float) Math.pow(0.35, dt);
            }
        }

        /**
         * يسجّل ضرراً حقيقياً من تصادم: انبعاج هندسي عند نقطة اللمس + أضرار ميكانيكية.
         * كل القيم مشتقة من سرعة الاقتراب الفعلية، لا من مؤقتات عشوائية.
         */
        void applyImpact(float vn, float nx, float nz, boolean wall) {
            float energy = vn * vn * 0.5f;                      // ~J/kg
            if (vn < 2.6f) return;      // أقل من 9.4 كم/س: احتكاك لا ضرر (كان 1.2 م/ث ⇒ ضرر وهمي)
            maxImpactVn = Math.max(maxImpactVn, vn);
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
            if (energy > 45f) glassCrack = Math.min(1f, glassCrack + energy / 900f);   // ≈34 كم/س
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

        /** ضرر الهبوط العنيف فقط (سقوط/قفزة حقيقية)، مستقل عن انبعاجات الجسم. */
        void applyLandingDamage(float impactV) {
            float k = clamp((impactV - 6.0f) / 10f, 0f, 1f);
            if (k <= 0f) return;
            bodyHealth = Math.max(0f, bodyHealth - k * 0.10f);
            engineHealth = Math.max(0.35f, engineHealth - k * 0.05f);
            damageTotal = clamp(1f - bodyHealth, 0f, 1f);
            for (int wi = 0; wi < 4; wi++) wheelHealth[wi] = Math.max(0.3f, wheelHealth[wi] - k * 0.12f);
            addDent(x, y + 0.12f, z, 0.9f, 0.02f + k * 0.05f);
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

        /**
         * إزاحة العجلة رأسياً داخل مساحة الجسم لتثبيت نقطة تماسها على الطريق.
         * تُستخدم في Renderer.drawGltfCar وفي اختبارات التماس — نفس الدالة تماماً.
         * @param w رقم العجلة 0=FL 1=FR 2=RL 3=RR
         * @param roll ميلان الجسم (راديان)، pitch ميله الطولي
         */
        /** ميلان الهيكل المرئي (roll) من التسارع الجانبي الفعلي — مصدر واحد للرسم والاختبار. */
        float bodyRoll() { return clamp(-ay * 0.006f, -0.09f, 0.09f); }
        /** ميل الهيكل الطولي (pitch) من التسارع الطولي الفعلي. */
        float bodyPitch() { return clamp(ax * 0.005f, -0.07f, 0.07f); }

        /** متوسط انضغاط التعليق: يخفض الهيكل فعلياً (غطس/قرفصاء) */
        float avgComp() {
            return (wheelComp[0] + wheelComp[1] + wheelComp[2] + wheelComp[3]) * 0.25f;
        }

        float wheelPlantDy(int w, float roll, float pitch) {
            float[] p = spec.wheelNode[w];
            return wheelPlantDyAt(p[0], p[1], p[2], w, roll, pitch);
        }

        /** نفس الحساب لكن بموضع العجلة الفعلي من المجسم (يضمن التطابق مع GLB). */
        float wheelPlantDyAt(float px, float py, float pz, int w, float roll, float pitch) {
            // تدوير حول محور z (roll) ثم x (pitch) — نفس ترتيب bodyMatrix
            float cr = (float) Math.cos(roll), sr = (float) Math.sin(roll);
            float cp = (float) Math.cos(pitch), spp = (float) Math.sin(pitch);
            float y1 = px * sr + py * cr;
            float z1 = pz;
            float y2 = y1 * cp - z1 * spp;
            // الهيكل نزل بمتوسط الانضغاط ⇒ نرفع كل عجلة ليبقى تماسها على السطح،
            // مع اختلاف لكل زاوية حسب حملها (فرق الانضغاط).
            return spec.wheelR - y2 + avgComp();
        }

        /** ارتفاع أسفل الإطار في العالم (يجب أن يساوي سطح الطريق عند التماس). */
        float wheelBottomY(int w, float roll, float pitch) {
            return y + wheelPlantDy(w, roll, pitch) + (spec.wheelNode[w][1] - spec.wheelR);
        }

        interface LapListener { void run(Car c); }
        LapListener onLap;

        /** تطبيق نبضة تصادم عالمية */
        void impulse(float jx, float jz) {
            float sh = (float) Math.sin(h), ch = (float) Math.cos(h);
            u += jx * sh + jz * ch;
            v += -jx * ch + jz * sh;
        }
    }

    /* ==================================================================
       5) السائق الآلي — Stanley + تخطيط سرعة
       ================================================================== */
    static final class AIDriver {
        Car car; float skill, lineOffset = 0, aggro;
        float offT, wrongT, stuckT, revT;
        AIDriver(Car c, float skill) { car = c; this.skill = skill; aggro = 0.6f; }

        void update(float dt, java.util.List<Car> cars) {
            Car c = car; Track t = c.track;
            float L = t.length, step = t.step;

            // ---- عداد توقّف مستقل عن offT (الخلط بينهما كان يمنع الاستعادة نهائياً
            //      فتبقى بعض السيارات واقفة عند الحائط طوال السباق)
            if (c.speed() < 2.2f) stuckT += dt; else stuckT = 0f;
            boolean nearWall = Math.abs(c.off) > t.half - 1.0f;
            if (revT > 0f) revT -= dt;
            else if (stuckT > 1.6f && nearWall && c.speed() < 2.2f) revT = 1.25f;   // تراجع للخلف للخروج
            if (stuckT > 5.0f) {
                int lap = c.lap; float ld = c.lapDist, tr = c.travelled;
                // إعادة الوضع على الجانب الحر بدل منتصف المسار (كان يُعيده أمام نفس العائق)
                float side = c.off >= 0 ? 1f : -1f;
                c.reset(c.s, side * t.half * 0.45f);
                c.lap = lap; c.lapDist = ld; c.travelled = tr;
                c.u = 9; c.gear = 2; c.rpm = c.spec.idle + 1200;
                stuckT = 0; revT = 0; lineOffset = 0;
            }

            float spd = c.speed();
            // خط السباق
            float lookA = 8f + spd * 0.55f;
            int idxA = t.idx(c.s + lookA);
            int i7 = ((idxA + 7) % t.N + t.N) % t.N;
            float kA = t.K[i7];
            float line = clamp(kA * 85f, -1, 1) * t.half * 0.52f;
            lineOffset = lerp(lineOffset, line, 1 - (float) Math.exp(-dt * 2.2f));

            // توجيه
            int idxNow = t.idx(c.s);
            float pathH = (float) Math.atan2(t.TX[idxNow], t.TZ[idxNow]);
            float psi = normAngle(pathH - c.h);
            float e = c.off - lineOffset;
            float steer = 1.30f * psi + clamp(0.13f * e, -0.55f, 0.55f) - 0.07f * c.r;
            if (Math.abs(c.off) > t.half - 1.3f) steer += (c.off > 0 ? 1 : -1) * 0.26f;
            if (Math.abs(c.v) > 3.0f) steer -= sign(c.v) * 0.14f;
            steer = clamp(steer, -1, 1);

            // استعادة عند الخروج/الاتجاه المعاكس
            offT = Math.abs(c.off) > t.half + 2.0f ? offT + dt : 0;
            wrongT = Math.abs(psi) > 1.75f ? wrongT + dt : 0;
            if (offT > 2.2f || wrongT > 1.2f) {
                int lap = c.lap; float ld = c.lapDist, tr = c.travelled;
                c.reset(c.s, 0); c.lap = lap; c.lapDist = ld; c.travelled = tr;
                c.u = 11; c.gear = 2;
                offT = 0; wrongT = 0; lineOffset = 0;
            }

            // تخطيط السرعة
            float muCar = Math.min(c.spec.muF, c.spec.muR);
            float muPlan = muCar * 0.72f * (0.90f + 0.10f * skill);
            float decel = 3.4f;
            float vSafe = 95f;
            for (float d = 6; d <= 280; d += 5) {
                int ii = t.idx(c.s + d);
                float kk = 0;
                for (int o = -4; o <= 4; o++) {
                    int q = ((ii + o) % t.N + t.N) % t.N;
                    kk = Math.max(kk, Math.abs(t.K[q]));
                }
                float vc = kk > 2.5e-4f ? (float) Math.sqrt(muPlan * G / kk) : 95f;
                float dd = Math.max(0, d - 16);
                float allowed = (float) Math.sqrt(vc * vc + 2 * decel * dd);
                if (allowed < vSafe) vSafe = allowed;
            }
            int iNow = t.idx(c.s);
            float kNow = Math.abs(t.K[iNow]);
            float vNow = kNow > 2.5e-4f ? (float) Math.sqrt(muPlan * G / kNow) : 95f;
            float vTarget = clamp(Math.min(vSafe, vNow * 1.02f) * (0.86f + 0.14f * skill), 12, 95);

            // تجنّب السيارات + تجاوز العوائق الثابتة
            boolean blockedHard = false;
            for (Car o : cars) {
                if (o == c) continue;
                float d = (float) Math.hypot(o.x - c.x, o.z - c.z);
                if (d < 26) {
                    float rel = ((o.s - c.s) % L + L) % L;
                    if (rel > 0 && rel < 24) {
                        float side = o.off >= c.off ? 1f : -1f;
                        boolean slow = o.speed() < 3.0f;
                        // البحث عن الجانب الأوسع للتجاوز
                        float room = side > 0 ? (t.half * 0.82f - o.off) : (o.off + t.half * 0.82f);
                        if (slow && room < 2.4f) side = -side;
                        float push = slow ? 4.6f : 2.2f;
                        lineOffset = clamp(lineOffset - side * push, -t.half * 0.86f, t.half * 0.86f);
                        if (!slow && o.speed() < c.speed() + 4)
                            vTarget = Math.min(vTarget, Math.max(o.speed() * 0.94f, 8f));
                        if (slow && rel < 16f) {
                            blockedHard = true;
                            // لا نتوقف تماماً: نُبقي سرعة تجاوز آمنة بدل التوقف خلف العائق
                            vTarget = Math.max(vTarget, Math.min(22f, 8f + skill * 12f));
                        }
                    }
                }
            }

            float thr = 0, brk = 0;
            float dv = vTarget - spd;
            if (dv > 0.6f) thr = clamp(dv / 6f, 0.22f, 1f);
            else brk = clamp(-dv / 4f, 0, 1);
            if (spd > vTarget + 2.5f) brk = 1;
            if (Math.abs(c.off) > t.half - 0.5f) { thr = Math.min(thr, 0.35f); brk = Math.max(brk, 0.05f); }
            if (blockedHard) { thr = Math.max(thr, 0.55f); brk = Math.min(brk, 0.15f); }

            if (revT > 0f) {
                // استعادة: يرجع للخلف مع عكس التوجيه ثم يعود
                c.input.steer = clamp(-steer, -1f, 1f);
                c.input.throttle = 0f; c.input.brake = 1f;
                c.input.hand = 0f; c.input.auto = true; c.input.allowRev = true;
                return;
            }
            c.input.steer = steer; c.input.throttle = thr; c.input.brake = brk;
            c.input.hand = 0; c.input.auto = true; c.input.allowRev = false;
        }
    }
}
