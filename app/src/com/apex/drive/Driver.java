package com.apex.drive;

/**
 * سائق مجسّم متحرّك بالكامل (بدون أي ملف خارجي).
 *
 * هيكل عظمي مبسّط يُبنى هندسياً كل إطار في إحداثيات السيارة المحلية:
 *   حوض → عمود فقري → صدر → رقبة → رأس، وأكتاف → عضد → ساعد → يد، وورك → فخذ → ساق → قدم.
 *
 * الحركة مربوطة بفيزياء اللعبة الحقيقية:
 *   • اليدان ممسكتان بعجلة القيادة التي تدور بنسبة توجيه حقيقية (≈12:1) مع زاوية الإطارات.
 *   • اليد اليمنى تنتقل إلى ناقل الحركة عند كل تبديل سرعة ثم تعود (مدة 0.28 ث).
 *   • القدمان على الدواسات: الوقود والفرامل بحسب قيم اللاعب الفعلية، مع دوران الكاحل.
 *   • الجذع يميل مع التسارع الجانبي والرأس يلتفت قليلاً مع التوجيه.
 *
 * كل المجسم من كبسولات/كرات مُولّدة رياضياً (لا تكسير، لا صور) — يُرسم بشيدر اللعبة نفسه.
 */
final class Driver {

    /* ---- أبعاد الجسم (متر) ---- */
    static final float TORSO_R = 0.140f, ARM_R = 0.060f, FORE_R = 0.050f, THIGH_R = 0.076f,
            SHIN_R = 0.060f, HEAD_R = 0.103f, HAND_L = 0.085f, FOOT_L = 0.135f;
    /** مسافة المقعد خلف مركز المقود. المحور الأمامي للسيارة هو +z (العجلات الأمامية z=+1.32).
     *  0.58 تجعل المسافة كتف→مقود ≈ 0.50 م أي أن الذراع تنثني قليلاً كما في الواقع
     *  (0.80 السابقة كانت تمدّ الذراعين كالتمثال لأن طول الذراع 0.58 م فقط). */
    static final float SEAT_BACK = 0.58f;
    /** ارتفاع المقعد تحت مركز المقود. */
    static final float SEAT_DROP = 0.36f;
    /** الدواسات أمام المقود. */
    static final float PEDAL_FWD = 0.16f;

    /* ---- ألوان (تُغذّى للشيدر كما هي) ---- */
    static final float[] SKIN = {0.50f, 0.385f, 0.315f};
    static final float[] SUIT = {0.105f, 0.115f, 0.135f};
    static final float[] SUIT2 = {0.145f, 0.155f, 0.185f};
    static final float[] GLOVE = {0.065f, 0.065f, 0.075f};
    static final float[] SHOE = {0.06f, 0.06f, 0.07f};
    static final float[] HAIR = {0.045f, 0.035f, 0.030f};
    static final float[] BELT = {0.130f, 0.038f, 0.040f};       // حزام أمان داكن
    static final float[] BUCKLE = {0.32f, 0.33f, 0.35f};        // إبزيم معدني
    static final float[] BROW = {0.085f, 0.070f, 0.062f};

    /* ---- موضع المقود وناقل الحركة في كل سيارة (من مجسم glTF) ---- */
    float wheelX = 0.36f, wheelY = 0.78f, wheelZ = 0.25f;   // مركز المقود
    float wheelR = 0.175f;                                   // نصف قطر حافة المقود
    static final float RATIO = 6.0f;                         // نسبة تدوير المقود
    static final float TILT = 0.38f;                          // ميل عمود المقود (راديان)
    float shifterX = 0.30f, shifterY = 0.42f, shifterZ = -0.05f;

    void setWheel(float x, float y, float z) { wheelX = x; wheelY = y; wheelZ = z; }

    /* ناقل الحركة يمين السائق وأمامه قليلاً */
    void fitShifter() {
        shifterX = wheelX - 0.14f;
        shifterY = wheelY - 0.40f;
        shifterZ = wheelZ - 0.44f;
    }

    /* ================= بناء المجسم ================= */
    /**
     * @param mb    مخزن المثلثات (pos3,nrm3,col3)
     * @param c     السيارة (فيزياء + زوايا)
     * @param hideHead  إخفاء الرأس والجذع (كاميرا الكابينة للاعب)
     */
    void build(Renderer.MeshBuilder mb, Core.Car c, boolean hideHead) {
        // ---------- الهيكل الأساسي في الفراغ المحلي ----------
        float hx = wheelX;                     // محور السيارة الجانبي (مقعد السائق يسار)
        float hipY = wheelY - SEAT_DROP; if (hipY < 0.24f) hipY = 0.24f;
        float hipZ = wheelZ - SEAT_BACK;

        // ميل الجذع مع التسارع + التوجيه
        float leanLat = Core.clamp(-c.ay * 0.012f, -0.10f, 0.10f);
        float leanLong = Core.clamp(c.ax * 0.010f, -0.09f, 0.09f);
        float[] hip = {hx, hipY, hipZ};
        float[] chest = {hx - leanLat * 0.35f, hipY + 0.44f, hipZ + 0.05f - leanLong * 0.25f};
        float[] shoulderC = {chest[0], hipY + 0.545f, chest[2] + 0.02f};

        // الرأس: يلتفت مع التوجيه
        float headYaw = Core.clamp(c.steerAngle * 0.55f, -0.30f, 0.30f);
        float[] neck = {shoulderC[0], shoulderC[1] + 0.11f, shoulderC[2] + 0.01f};
        float[] head = {neck[0] + (float) Math.sin(headYaw) * 0.02f,
                neck[1] + 0.14f, neck[2] + (float) Math.cos(headYaw) * 0.02f};

        // ---------- عجلة القيادة الحقيقية ----------
        // الأيدي تتبع دوران المقود الحقيقي (نفس الزاوية المستخدمة في رسم المقود نفسه)
        float phi0 = -c.steerAngle * RATIO;
        float[] handL = onWheel(phi0);
        float[] handR = onWheel(phi0 + (float) Math.PI);

        // اليد اليمنى تنتقل إلى الناقل أثناء التبديل
        float shift = 0f;
        if (c.shiftTimer > 0f) shift = Core.clamp(1f - Math.abs(c.shiftTimer - 0.10f) / 0.10f, 0f, 1f);
        if (shift > 0f) {
            handR[0] += (shifterX - handR[0]) * shift;
            handR[1] += (shifterY - handR[1]) * shift;
            handR[2] += (shifterZ - handR[2]) * shift;
        }

        // ---------- الأرجل على الدواسات ----------
        float thr = c.throttle, brk = c.brake;
        // الدواسة اليمنى للوقود، واليسرى للفرامل (ناقل حركة أوتوماتيكي في اللعبة)
        float pedZ = wheelZ + PEDAL_FWD, pedY = 0.12f;
        float[] footR = {hx + 0.14f, pedY - thr * 0.05f, pedZ + thr * 0.05f};
        float[] footL = {hx - 0.16f, pedY - brk * 0.05f, pedZ + brk * 0.05f};
        float[] ankleR = {footR[0], footR[1] + 0.075f, footR[2] - 0.085f};
        float[] ankleL = {footL[0], footL[1] + 0.075f, footL[2] - 0.085f};
        float[] kneeR = ikElbow(new float[]{hx + 0.10f, hipY, hipZ}, ankleR, 0.42f, 0.40f, 0f, 0.35f, 1f);
        float[] kneeL = ikElbow(new float[]{hx - 0.12f, hipY, hipZ}, ankleL, 0.42f, 0.40f, 0f, 0.35f, 1f);

        // ---------- الأذرع ----------
        float[] shL = {shoulderC[0] + 0.19f, shoulderC[1] - 0.02f, shoulderC[2]};
        float[] shR = {shoulderC[0] - 0.19f, shoulderC[1] - 0.02f, shoulderC[2]};
        float[] elbL = ikElbow(shL, handL, 0.30f, 0.28f, 0.55f, -0.55f, 0f);
        float[] elbR = ikElbow(shR, handR, 0.30f, 0.28f, -0.55f, -0.55f, 0f);

        // ================= الرسم =================
        if (!hideHead) {
            // الحوض والجذع
            capsule(mb, hip, chest, TORSO_R * 1.10f, TORSO_R * 1.02f, SUIT);
            capsule(mb, chest, shoulderC, TORSO_R * 1.02f, TORSO_R * 1.16f, SUIT);   // صدر أعرض من الخصر
            sphere(mb, new float[]{hip[0], hip[1] + 0.02f, hip[2]}, TORSO_R * 1.16f, SUIT2);
            // كتفان مع عضلة دالية (تُخفي وصلات الأسطوانات وتُخرج الشكل عن التمثال)
            capsule(mb, shL, shR, 0.088f, 0.088f, SUIT);
            sphere(mb, new float[]{shL[0], shL[1] + 0.005f, shL[2]}, 0.082f, SUIT);
            sphere(mb, new float[]{shR[0], shR[1] + 0.005f, shR[2]}, 0.082f, SUIT);
            // رقبة
            capsule(mb, shoulderC, neck, 0.052f, 0.048f, SKIN);
            // رأس (كرة مع شعر)
            sphere(mb, head, HEAD_R, SKIN);
            sphereUp(mb, new float[]{head[0], head[1] + HEAD_R * 0.35f, head[2]}, HEAD_R * 0.98f, HAIR);
            // أنف صغير (يحسّن الصورة الجانبية)
            mb.box(head[0], head[1] - 0.005f, head[2] + HEAD_R * 0.92f, 0.035f, 0.045f, 0.045f, SKIN);
            // فكّ وأذنان: يخرجان الرأس عن شكل الكرة
            sphere(mb, new float[]{head[0], head[1] - HEAD_R * 0.55f, head[2] + HEAD_R * 0.30f}, HEAD_R * 0.62f, SKIN);
            sphere(mb, new float[]{head[0] + HEAD_R * 0.98f, head[1] + HEAD_R * 0.02f, head[2]}, HEAD_R * 0.26f, SKIN);
            sphere(mb, new float[]{head[0] - HEAD_R * 0.98f, head[1] + HEAD_R * 0.02f, head[2]}, HEAD_R * 0.26f, SKIN);
            // شعر يغطّي القفا والجانبين
            sphereUp(mb, new float[]{head[0], head[1] + HEAD_R * 0.10f, head[2] - HEAD_R * 0.42f}, HEAD_R * 0.86f, HAIR);
            // حواجب داكنة خفيفة
            mb.box(head[0] + HEAD_R * 0.34f, head[1] + HEAD_R * 0.30f, head[2] + HEAD_R * 0.95f,
                    0.050f, 0.016f, 0.030f, BROW);
            mb.box(head[0] - HEAD_R * 0.34f, head[1] + HEAD_R * 0.30f, head[2] + HEAD_R * 0.95f,
                    0.050f, 0.016f, 0.030f, BROW);
            // ياقة القميص
            capsule(mb, new float[]{shoulderC[0], shoulderC[1] - 0.02f, shoulderC[2]},
                    new float[]{neck[0], neck[1] - 0.02f, neck[2]}, 0.075f, 0.060f, SUIT2);
            // ================= حزام الأمان (أقوى إشارة واقعية داخل المقصورة) =================
            float[] bTop = {shL[0] + 0.010f, shL[1] + 0.045f, shL[2] + 0.055f};
            float[] bMid = {chest[0] + 0.020f, hipY + 0.26f, chest[2] + TORSO_R * 0.92f};
            float[] bBot = {hip[0] - 0.16f, hipY + 0.02f, hip[2] + TORSO_R * 0.80f};
            capsule(mb, bTop, bMid, 0.026f, 0.026f, BELT);
            capsule(mb, bMid, bBot, 0.026f, 0.026f, BELT);
            // حزام الحِجر
            capsule(mb, new float[]{hip[0] - 0.17f, hipY + 0.03f, hip[2] + TORSO_R * 0.80f},
                    new float[]{hip[0] + 0.17f, hipY + 0.03f, hip[2] + TORSO_R * 0.80f},
                    0.026f, 0.026f, BELT);
            mb.box(bMid[0], bMid[1], bMid[2] + 0.012f, 0.055f, 0.055f, 0.020f, BUCKLE);
        }
        // أرجل
        capsule(mb, new float[]{hx + 0.10f, hipY, hipZ}, kneeR, THIGH_R, SHIN_R, SUIT);
        capsule(mb, kneeR, ankleR, SHIN_R, SHIN_R * 0.78f, SUIT2);
        capsule(mb, new float[]{hx - 0.12f, hipY, hipZ}, kneeL, THIGH_R, SHIN_R, SUIT);
        capsule(mb, kneeL, ankleL, SHIN_R, SHIN_R * 0.78f, SUIT2);
        // قدمان + كاحل يصل الساق بالحذاء
        capsule(mb, ankleR, new float[]{footR[0], footR[1] + 0.035f, footR[2] + 0.02f}, SHIN_R * 0.62f, 0.045f, SHOE);
        capsule(mb, ankleL, new float[]{footL[0], footL[1] + 0.035f, footL[2] + 0.02f}, SHIN_R * 0.62f, 0.045f, SHOE);
        foot(mb, footR, 1f);
        foot(mb, footL, -1f);
        // أذرع (مع مفاصل مرفق تكسر استقامة الأسطوانة)
        capsule(mb, shL, elbL, ARM_R * 1.15f, ARM_R, SUIT);
        sphere(mb, elbL, ARM_R * 1.02f, SUIT);
        capsule(mb, elbL, handL, FORE_R, FORE_R * 0.86f, SUIT2);
        capsule(mb, shR, elbR, ARM_R * 1.15f, ARM_R, SUIT);
        sphere(mb, elbR, ARM_R * 1.02f, SUIT);
        capsule(mb, elbR, handR, FORE_R, FORE_R * 0.86f, SUIT2);
        // رُكب
        sphere(mb, kneeR, SHIN_R * 1.12f, SUIT2);
        sphere(mb, kneeL, SHIN_R * 1.12f, SUIT2);
        // أيدي (قفازات) — تُرسم دائماً حتى في كاميرا الكابينة
        sphere(mb, handL, 0.055f, GLOVE);
        sphere(mb, handR, 0.055f, GLOVE);
    }

    /** نقطة على حافة المقود عند زاوية phi (0 = جهة يسار السائق) مع ميل العمود. */
    float[] onWheel(float phi) {
        float cT = (float) Math.cos(TILT), sT = (float) Math.sin(TILT);
        float cx = (float) Math.cos(phi) * wheelR * 0.94f;
        float cu = (float) Math.sin(phi) * wheelR * 0.94f;
        return new float[]{wheelX + cx,
                wheelY + cu * cT + 0.01f,
                wheelZ + cu * sT - 0.02f};
    }

    void foot(Renderer.MeshBuilder mb, float[] foot, float side) {
        // قدم + كاحل
        mb.box(foot[0], foot[1] + 0.030f, foot[2] + 0.045f, 0.090f, 0.062f, FOOT_L, SHOE);
    }

    /**
     * عظمتان (IK): يعيد موضع المفصل الأوسط بين A وB بأطوال L1/L2.
     * (poleX/poleY/poleZ) يحدّد اتجاه انحناء المفصل.
     */
    static float[] ikElbow(float[] a, float[] b, float l1, float l2,
                           float poleX, float poleY, float poleZ) {
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d < 1e-4f) d = 1e-4f;
        float dd = Math.min(d, (l1 + l2) * 0.999f);
        // المسافة من A إلى مسقط المفصل على الخط
        float along = (l1 * l1 - l2 * l2 + dd * dd) / (2f * dd);
        float hgt = (float) Math.sqrt(Math.max(0f, l1 * l1 - along * along));
        float ux = dx / d, uy = dy / d, uz = dz / d;
        // متجه عمودي باتجاه pole
        float px = poleX, py = poleY, pz = poleZ;
        float dot = px * ux + py * uy + pz * uz;
        px -= ux * dot; py -= uy * dot; pz -= uz * dot;
        float pl = (float) Math.sqrt(px * px + py * py + pz * pz);
        if (pl < 1e-4f) { px = 0; py = -1; pz = 0; pl = 1; }
        px /= pl; py /= pl; pz /= pl;
        return new float[]{a[0] + ux * along + px * hgt,
                a[1] + uy * along + py * hgt,
                a[2] + uz * along + pz * hgt};
    }

    /* ================= أدوات هندسية ================= */

    /** كبسولة بين نقطتين (أسطوانة + قبّتان) بنصف قطر متغيّر. */
    static void capsule(Renderer.MeshBuilder mb, float[] a, float[] b, float ra, float rb, float[] col) {
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-5f) return;
        float ux = dx / len, uy = dy / len, uz = dz / len;
        // متجهان عموديان
        float[] p1 = ortho(ux, uy, uz);
        float[] p2 = {uy * p1[2] - uz * p1[1], uz * p1[0] - ux * p1[2], ux * p1[1] - uy * p1[0]};
        int seg = 10;
        float[][] A = new float[seg + 1][], Bv = new float[seg + 1][];
        for (int i = 0; i <= seg; i++) {
            float ang = (float) (i * Math.PI * 2 / seg);
            float cA = (float) Math.cos(ang), sA = (float) Math.sin(ang);
            float nx = p1[0] * cA + p2[0] * sA, ny = p1[1] * cA + p2[1] * sA, nz = p1[2] * cA + p2[2] * sA;
            A[i] = new float[]{a[0] + nx * ra, a[1] + ny * ra, a[2] + nz * ra};
            Bv[i] = new float[]{b[0] + nx * rb, b[1] + ny * rb, b[2] + nz * rb};
        }
        for (int i = 0; i < seg; i++) {
            quadN(mb, A[i], A[i + 1], Bv[i + 1], Bv[i], p1, p2, col);
        }
        // قبّتان نصف كرويتين
        cap(mb, a, p1, p2, ux, uy, uz, ra, -1, col);
        cap(mb, b, p1, p2, ux, uy, uz, rb, 1, col);
    }

    static void cap(Renderer.MeshBuilder mb, float[] c, float[] p1, float[] p2,
                    float ux, float uy, float uz, float r, int dir, float[] col) {
        if (r < 0.02f) return;
        int rings = 3, seg = 10;
        for (int k = 0; k < rings; k++) {
            float t0 = k / (float) rings, t1 = (k + 1) / (float) rings;
            float r0 = (float) Math.cos(t0 * 1.5708) * r, o0 = (float) Math.sin(t0 * 1.5708) * r * dir;
            float r1 = (float) Math.cos(t1 * 1.5708) * r, o1 = (float) Math.sin(t1 * 1.5708) * r * dir;
            for (int i = 0; i < seg; i++) {
                float a0 = (float) (i * Math.PI * 2 / seg), a1 = (float) ((i + 1) * Math.PI * 2 / seg);
                float[] q0 = {c[0] + (p1[0] * (float) Math.cos(a0) + p2[0] * (float) Math.sin(a0)) * r0 + ux * o0,
                        c[1] + (p1[1] * (float) Math.cos(a0) + p2[1] * (float) Math.sin(a0)) * r0 + uy * o0,
                        c[2] + (p1[2] * (float) Math.cos(a0) + p2[2] * (float) Math.sin(a0)) * r0 + uz * o0};
                float[] q1 = {c[0] + (p1[0] * (float) Math.cos(a1) + p2[0] * (float) Math.sin(a1)) * r0 + ux * o0,
                        c[1] + (p1[1] * (float) Math.cos(a1) + p2[1] * (float) Math.sin(a1)) * r0 + uy * o0,
                        c[2] + (p1[2] * (float) Math.cos(a1) + p2[2] * (float) Math.sin(a1)) * r0 + uz * o0};
                float[] q2 = {c[0] + (p1[0] * (float) Math.cos(a1) + p2[0] * (float) Math.sin(a1)) * r1 + ux * o1,
                        c[1] + (p1[1] * (float) Math.cos(a1) + p2[1] * (float) Math.sin(a1)) * r1 + uy * o1,
                        c[2] + (p1[2] * (float) Math.cos(a1) + p2[2] * (float) Math.sin(a1)) * r1 + uz * o1};
                float[] q3 = {c[0] + (p1[0] * (float) Math.cos(a0) + p2[0] * (float) Math.sin(a0)) * r1 + ux * o1,
                        c[1] + (p1[1] * (float) Math.cos(a0) + p2[1] * (float) Math.sin(a0)) * r1 + uy * o1,
                        c[2] + (p1[2] * (float) Math.cos(a0) + p2[2] * (float) Math.sin(a0)) * r1 + uz * o1};
                quadN(mb, q0, q1, q2, q3, c, c, col);
            }
        }
    }

    static void quadN(Renderer.MeshBuilder mb, float[] a, float[] b, float[] c, float[] d,
                      float[] n1, float[] n2, float[] col) {
        mb.quad(a, b, c, d, col);
    }

    /** كرة بسطح كروي (تُستخدم للرأس واليدين). */
    static void sphere(Renderer.MeshBuilder mb, float[] c, float r, float[] col) {
        int rings = 6, seg = 12;
        for (int k = 0; k < rings; k++) {
            float t0 = (float) (Math.PI * k / rings), t1 = (float) (Math.PI * (k + 1) / rings);
            for (int i = 0; i < seg; i++) {
                float a0 = (float) (i * Math.PI * 2 / seg), a1 = (float) ((i + 1) * Math.PI * 2 / seg);
                float[] p0 = sph(c, r, t0, a0), p1 = sph(c, r, t0, a1),
                        p2 = sph(c, r, t1, a1), p3 = sph(c, r, t1, a0);
                mb.quad(p0, p1, p2, p3, col);
                mb.quad(p3, p2, p1, p0, col);
            }
        }
    }

    /** نصف كرة علوي (شعر). */
    static void sphereUp(Renderer.MeshBuilder mb, float[] c, float r, float[] col) {
        int rings = 3, seg = 12;
        for (int k = 0; k < rings; k++) {
            float t0 = (float) (Math.PI * 0.5 * k / rings), t1 = (float) (Math.PI * 0.5 * (k + 1) / rings);
            for (int i = 0; i < seg; i++) {
                float a0 = (float) (i * Math.PI * 2 / seg), a1 = (float) ((i + 1) * Math.PI * 2 / seg);
                float[] p0 = sph(c, r, t0, a0), p1 = sph(c, r, t0, a1),
                        p2 = sph(c, r, t1, a1), p3 = sph(c, r, t1, a0);
                mb.quad(p0, p1, p2, p3, col);
                mb.quad(p3, p2, p1, p0, col);
            }
        }
    }

    static float[] sph(float[] c, float r, float theta, float phi) {
        float st = (float) Math.sin(theta);
        return new float[]{c[0] + (float) Math.cos(phi) * st * r,
                c[1] + (float) Math.cos(theta) * r,
                c[2] + (float) Math.sin(phi) * st * r};
    }

    static float[] ortho(float ux, float uy, float uz) {
        float ax = Math.abs(ux) < 0.9f ? 1f : 0f, ay = Math.abs(ux) < 0.9f ? 0f : 1f;
        float px = uy * 0f - uz * ay, py = uz * ax - ux * 0f, pz = ux * ay - uy * ax;
        float l = (float) Math.sqrt(px * px + py * py + pz * pz);
        if (l < 1e-5f) return new float[]{1, 0, 0};
        return new float[]{px / l, py / l, pz / l};
    }
}
