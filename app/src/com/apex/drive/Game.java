package com.apex.drive;

import java.util.ArrayList;
import java.util.List;

/** حالة اللعبة والتحديث (تعمل على خيط الرسوميات) */
public class Game {

    static final int PH_MENU = 0, PH_COUNT = 1, PH_RACE = 2, PH_PAUSE = 3, PH_FINISH = 4;
    static final int MODE_RACE = 0, MODE_TT = 1, MODE_DRIFT = 2;

    Core.Track track = new Core.Track();
    final List<Core.Car> cars = new ArrayList<>();
    final List<Core.AIDriver> ais = new ArrayList<>();
    Core.Car player;
    Renderer renderer;
    AudioEngine audio;

    int phase = PH_MENU;
    int mode = MODE_RACE;
    int carIdx = 0;
    int laps = 3;
    final Core.Assist assists = new Core.Assist();
    boolean camManual = false;
    int camMode = 0;               // 0 مطاردة، 1 داخل الكابينة، 2 غطاء المحرك، 3 سينمائية
    boolean hoodCam = false;
    // نظر حرّ (سحب الإصبع) — يعمل في كل الكاميرات
    volatile float lookYaw = 0, lookPitch = 0;      // من خيط الواجهة
    float lookYawSm = 0, lookPitchSm = 0;            // مُنعَّم
    static final int CAM_MODES = 4;
    boolean muted = false;

    float raceTime, countdown;
    float bestLap, lastLap, lapStart, vmax, driftBest;

    /** حفظ الحالة إلى القرص وإنشاؤها (كان غير موجود قبل 3.2). */
    void saveProgress() { Save.save(this); }

    /** نص معلومات اللفّة/المركز للواجهة والاختبارات. */
    String lapInfo() {
        int lap = 1, pos = 1;
        if (player != null) {
            lap = Math.max(1, Math.min(laps, player.lap + 1));
            for (Core.Car c : cars) if (!c.isPlayer && c.lapDist > player.lapDist) pos++;
        }
        return "LAP " + lap + "/" + laps + "  POS " + pos + "/" + Math.max(1, cars.size());
    }
    float[] splits = new float[260];
    float[] bestSplits = null;
    int splitIdx = -1;
    int finishedCount = 0;
    String[] names = {"أنت", "Rex", "Kira", "Volt", "Nova", "Zed"};

    // كاميرا
    final float[] cam = new float[3], camTarget = new float[3];
    float fov = 62f, camFov = 62f;

    // دخان
    float lastDt = 0.016f;
    float lastT = 0f;               // زمن اللعبة الكلي (اهتزاز الكاميرا/الأمواج)
    float speedBlur = 0f;            // 0..1 شدة ضباب الحركة بحسب السرعة
    float driftScore = 0f, driftMult = 1f, driftTimer = 0f, driftShown = 0f;
    float scoreTotal = 0f;
    final float[][] smoke = new float[160][9];
    int smokeN = 0;
    final float[][] skidLast = new float[14][2];

    // مدخلات اللاعب
    final Controls ctl = new Controls();

    static class Controls {
        volatile float steer, throttle, brake, hand;
        volatile boolean gas;
    }

    // طلبات من خيط الواجهة (تُنفَّذ على خيط الرسوميات لتجنّب تعديل القوائم أثناء التحديث)
    static final int REQ_START = 1, REQ_MENU = 2, REQ_RESUME = 3;
    volatile int pendingReq = 0;

    public void requestStart() { pendingReq = REQ_START; }
    public void requestMenu() { pendingReq = REQ_MENU; }
    public void requestResume() { pendingReq = REQ_RESUME; }

    void handleRequests() {
        int q = pendingReq;
        if (q == 0) return;
        pendingReq = 0;
        if (q == REQ_START) { startRace(); }
        else if (q == REQ_MENU) {
            cars.clear(); ais.clear(); player = null; phase = PH_MENU; smokeN = 0;
        } else if (q == REQ_RESUME) { phase = PH_RACE; lastNanos = 0; }
    }

    // لمس أزرار الواجهة
    public void startRace() {
        setupRace();
        phase = PH_COUNT;
        countdown = 3.6f;
        raceTime = 0; bestLap = 0; lastLap = 0; lapStart = 0; vmax = 0;
        bestSplits = null; splitIdx = -1; java.util.Arrays.fill(splits, 0);
        driftBest = 0;
        if (audio != null) audio.startEngine();
    }

    void setupRace() {
        cars.clear(); ais.clear(); smokeN = 0;
        java.util.Arrays.fill(skidLast, null);
        int n = (mode == MODE_TT) ? 1 : 6;
        for (int i = 0; i < n; i++) {
            Core.Spec spec = (i == 0) ? Core.Spec.CARS[carIdx] : Core.Spec.CARS[(i + carIdx) % 3];
            Core.Car c = new Core.Car(spec, track);
            float s = track.length - 16 - i * 9;
            float off = (n == 1) ? 0 : (((i % 2 == 0) ? 1 : -1) * (2.6f + (i / 2) * 2.3f));
            c.reset(s, off);
            c.isPlayer = (i == 0);
            c.name = names[Math.min(i, names.length - 1)];
            cars.add(c);
            if (i > 0) ais.add(new Core.AIDriver(c, 0.92f + 0.02f * (i % 4)));
        }
        player = cars.get(0);
        camMode = 0;
        lookYaw = lookPitch = lookYawSm = lookPitchSm = 0f;
        fov = 62f;
        cam[0] = player.x; cam[1] = player.y + 3; cam[2] = player.z;
        camTarget[0] = player.x; camTarget[1] = player.y + 1; camTarget[2] = player.z;
    }

    /* ---------------- التحديث ---------------- */
    long lastNanos = 0;
    float accum = 0;
    static final float FIXED = 1f / 300f;      // 300 هرتز كافية تماماً مع خطوات فرعية 9000Hz

    float forcedDt = 0;      // للاختبار على JVM
    float lastRealDt = 1f / 60f;      // آخر خطوة زمنية حقيقية (للمصيّر والتشخيص)

    void update() {
        handleRequests();
        if (forcedDt > 0) {
            if (phase == PH_COUNT) { countdown -= forcedDt; if (countdown <= 0) phase = PH_RACE; }
            if (phase == PH_RACE) {
                raceTime += forcedDt;
                accum += forcedDt;
                int guard = 0;
                while (accum >= FIXED && guard++ < 200) { stepPhysics(FIXED); accum -= FIXED; }
            }
            updateVisuals(forcedDt);
            return;
        }
        long now = System.nanoTime();
        if (lastNanos == 0) lastNanos = now;
        float dt = (now - lastNanos) / 1e9f;
        lastNanos = now;
        update(dt);
    }

    /** سقف أمان لخطوة واحدة: قفزة أكبر من نصف ثانية تعني عودة من إيقاف/تعليق، لا إطاراً بطيئاً. */
    static final float MAX_FRAME_DT = 0.50f;   // سقف أمان فقط عند العودة من إيقاف
    /** أقصى عدد خطوات فيزيائية في الإطار الواحد (حدّ للتكلفة، لا لزمن اللعبة). */
    static final int MAX_SUBSTEPS = 32;

    /**
     * تحديث بزمن حقيقي مقيس.
     *
     * العلة التي أُصلحت هنا (كانت تسبب "بطئاً شديداً": 12.9 ث لعبة في 56.8 ث حقيقية ≈ 22%):
     *   dt = min(dt, 0.06)  ⇒ على جهاز يرسم 3-4 إطارات/ثانية (dt≈0.25-0.33 ث) كان كل إطار
     *   يقدّم 0.06 ث فقط من الزمن، فيتباطأ المؤقّت والفيزياء معاً بنفس النسبة.
     *   الإصلاح: لا نقصّ الزمن الحقيقي؛ نوزّعه على خطوات متساوية مجموعها == الزمن الحقيقي.
     */
    void update(float rawDt) {
        handleRequests();
        if (forcedDt > 0) {
            if (phase == PH_COUNT) { countdown -= forcedDt; if (countdown <= 0) phase = PH_RACE; }
            if (phase == PH_RACE) {
                raceTime += forcedDt;
                accum += forcedDt;
                int guard = 0;
                while (accum >= FIXED && guard++ < 200) { stepPhysics(FIXED); accum -= FIXED; }
            }
            updateVisuals(forcedDt);
            return;
        }
        float dt = rawDt;
        if (!(dt > 0f)) dt = 0f;
        if (dt > MAX_FRAME_DT) dt = MAX_FRAME_DT;      // عودة من إيقاف فقط
        lastRealDt = dt;

        if (phase == PH_COUNT) {
            countdown -= dt;
            if (countdown <= 0) phase = PH_RACE;
        }
        if (phase == PH_RACE) {
            raceTime += dt;                             // 1 ثانية لعبة == 1 ثانية حقيقية
            int n = Math.max(1, Math.min(MAX_SUBSTEPS, Math.round(dt / FIXED)));
            float h = dt / n;                           // مجموع الخطوات == dt بالضبط
            for (int i = 0; i < n; i++) stepPhysics(h);
            accum = 0f;
        }
        updateVisuals(dt);
        if (audio != null) audio.update(player, phase == PH_RACE, muted);
    }

    void stepPhysics(float dt) {
        // مدخلات اللاعب
        Core.Input in = player.input;
        in.steer = ctl.steer;
        if (phase == PH_RACE) {
            in.throttle = ctl.throttle;
            in.brake = ctl.brake;
            in.hand = ctl.hand;
        } else {
            in.throttle = 0; in.brake = 1; in.hand = 0;
        }
        in.auto = true;
        in.allowRev = (phase == PH_RACE);      // لا رجوع في القوائم/الإيقاف المؤقت

        for (Core.AIDriver ai : ais) ai.update(dt, cars);
        for (Core.Car c : cars) {
            if (c.finished) { c.input.throttle = 0; c.input.brake = 0.35f; }
            // اللاعب بدقة كاملة، السيارات الأخرى بأقل (يوفّر ~60% من زمن الفيزياء)
            c.step(dt, c.input, c.isPlayer ? assists : ASSIST_AI, c.isPlayer ? 9000f : 4200f);
            if (c.isPlayer) vmax = Math.max(vmax, c.kmh());
        }
        // تصادمات
        for (int i = 0; i < cars.size(); i++)
            for (int j = i + 1; j < cars.size(); j++) {
                Core.Car A = cars.get(i), B = cars.get(j);
                float dx = B.x - A.x, dz = B.z - A.z;
                float d = (float) Math.hypot(dx, dz), minD = 3.2f;
                if (d < minD && d > 0.001f) {
                    float nx = dx / d, nz = dz / d, push = (minD - d) * 0.5f;
                    A.x -= nx * push; A.z -= nz * push;
                    B.x += nx * push; B.z += nz * push;
                    float vn = (B.vx - A.vx) * nx + (B.vz - A.vz) * nz;
                    if (vn < 0) {
                        float jm = -1.15f * vn * 0.5f;
                        A.impulse(-jm * nx, -jm * nz);
                        B.impulse(jm * nx, jm * nz);
                        float imp = Math.min(1f, -vn / 22f);
                        A.impact = Math.max(A.impact, imp);
                        B.impact = Math.max(B.impact, imp);
                        if ((A.isPlayer || B.isPlayer) && audio != null) audio.hit(imp);
                    }
                }
            }
        // لفات
        for (Core.Car c : cars) {
            if (c != player && c.lapLast != c.lap) {
                c.lapLast = c.lap;
                if (c.lap >= laps && !c.finished) {
                    c.finished = true; c.finishTime = raceTime; finishedCount++;
                }
            }
        }
        // اللاعب
        if (player != null && player.lap != player.lapLast) {
            int prevLap = player.lapLast;
            player.lapLast = player.lap;
            {
                float lt = raceTime - lapStart;
                if (lt > 8f) {
                    lastLap = lt;
                    if (bestLap == 0 || lt < bestLap) {
                        bestLap = lt;
                        bestSplits = splits.clone();
                    }
                    splits = new float[260]; splitIdx = -1;
                }
            }
            lapStart = raceTime;
            if (player.lap >= laps && !player.finished) {
                player.finished = true; player.finishTime = raceTime;
                finishedCount++;
                phase = PH_FINISH;
            }
        }
    }

    static final Core.Assist ASSIST_AI = new Core.Assist();

    /* ---------------- مرئيات ---------------- */
    void updateVisuals(float dt) {
        lastDt = dt; lastT += dt;
        if (player == null) return;
        // ===== نقاط الدريفت (تظهر في منتصف الشاشة) =====
        {
            Core.Car c = player;
            float slip = Math.abs(c.slipAngleW[2]) + Math.abs(c.slipAngleW[3]);
            boolean drifting = c.speed() > 11f && (slip > 0.22f || Math.abs(c.v) > 2.6f)
                    && Math.abs(c.off) < track.half + 1.2f;
            if (drifting) {
                driftTimer += dt;
                driftMult = Math.min(5.0f, 1.0f + driftTimer * 0.55f);
                driftScore += dt * 260f * driftMult * Math.min(c.speed() / 22f, 1.6f);
                driftShown = 1f;
            } else {
                if (driftTimer > 0.15f) {
                    scoreTotal += driftScore;
                    if (driftScore > 60f) driftShown = 1f;   // يبقى معروضاً لحظة
                    driftScore = 0f; driftMult = 1f;
                }
                driftTimer = 0f;
                driftShown = Math.max(0f, driftShown - dt * 0.8f);
            }
        }
        // شدة ضباب الحركة تتزايد مع السرعة
        speedBlur = Core.clamp((player.speed() - 26f) / 62f, 0f, 1f) * 0.030f;
        // فرق التوقيت حسب الموضع
        if (phase == PH_RACE && player.lap < laps) {
            float prog = player.lapDist;
            int si = Math.max(0, Math.min(259, (int) (prog / 18f)));
            if (si != splitIdx) { splitIdx = si; if (si < splits.length) splits[si] = raceTime - lapStart; }
        }

        // ---- كاميرا (مع نظر حرّ سلس + كابينة حقيقية)
        float spd = player.speed();
        // تنعيم النظر + عودة تلقائية لاتجاه الحركة عند الإفلات
        float kLook = 1f - (float) Math.exp(-dt * 9f);
        lookYawSm += (lookYaw - lookYawSm) * kLook;
        lookPitchSm += (lookPitch - lookPitchSm) * kLook;
        float dx, dy, dz, tx, ty, tz;
        hoodCam = (camMode == 1 || camMode == 2);
        float hx = player.h + lookYawSm;
        float fxS = (float) Math.sin(hx), fzS = (float) Math.cos(hx);
        float pitchLook = lookPitchSm;
        if (camMode == 1) {
            // ===== داخل الكابينة: عين السائق (أعلى قليلاً وأبعد عن المقود لرؤية نظيفة)
            float ex = player.spec.eye[0], ey = player.spec.eye[1] + 0.045f,
                    ez = player.spec.eye[2] - 0.07f;
            float sh2 = (float) Math.sin(player.h), ch2 = (float) Math.cos(player.h);
            dx = player.x + ch2 * ex + sh2 * ez;
            dy = player.y + ey;
            dz = player.z - sh2 * ex + ch2 * ez;
            float cp = (float) Math.cos(pitchLook), sp2 = (float) Math.sin(pitchLook);
            tx = dx + fxS * 20f * cp;
            ty = dy + sp2 * 20f - 0.6f;
            tz = dz + fzS * 20f * cp;
            fov = 74f;
        } else if (camMode == 2) {
            // ===== غطاء المحرك: كانت على ارتفاع 1.16 م وأمام 0.55 م ⇒ داخل شبكة الغطاء نفسها
            // (ما ظهر في الفيديو كقصّ داخل الهيكل). الآن فوق الغطاء وأقرب للزجاج الأمامي.
            float sh2 = (float) Math.sin(player.h), ch2 = (float) Math.cos(player.h);
            dx = player.x + sh2 * 1.05f;
            dy = player.y + 1.27f;
            dz = player.z + ch2 * 1.05f;
            float cp = (float) Math.cos(pitchLook);
            tx = dx + fxS * 22f * cp;
            ty = dy + (float) Math.sin(pitchLook) * 22f - 0.45f;
            tz = dz + fzS * 22f * cp;
            fov = 70f;
        } else if (camMode == 3) {
            // ===== سينمائية بعيدة
            float az = player.h + 2.2f + lookYawSm;
            float r = 13f;
            dx = player.x - (float) Math.sin(az) * r;
            dy = player.y + 3.4f + lookPitchSm * 6f;
            dz = player.z - (float) Math.cos(az) * r;
            tx = player.x;
            ty = player.y + 1.0f;
            tz = player.z;
            fov = 58f;
        } else {
            // ===== مطاردة منخفضة خلف المصد الخلفي (أسلوب Forza)
            float back = 5.35f + Math.min(1f, spd / 62f) * 1.25f;
            float el = 0.108f + Math.min(1f, spd / 95f) * 0.022f - lookPitchSm * 0.85f;
            el = Core.clamp(el, -0.30f, 1.05f);
            float r = back / Math.max(0.35f, (float) Math.cos(el));
            // انزياح جانبي بسيط مع الانزلاق لإبراز الانحناء
            float side = Core.clamp(player.slipAngleW[2] * 0.55f, -0.9f, 0.9f);
            float rx2 = fzS, rz2 = -fxS;
            dx = player.x - fxS * r * (float) Math.cos(el) + rx2 * side;
            dz = player.z - fzS * r * (float) Math.cos(el) + rz2 * side;
            dy = player.y + 0.50f + r * (float) Math.sin(el);
            tx = player.x + fxS * 7.5f;
            ty = player.y + 1.05f;
            tz = player.z + fzS * 7.5f;
            // توسّع مجال الرؤية مع السرعة
            fov = 64f + Math.min(1f, spd / 68f) * 13f + Math.min(1f, spd / 40f) * 2f;
            // اهتزاز خفيف عند السرعات العالية
            float shk = Math.min(1f, Math.max(0f, (spd - 40f) / 55f)) * 0.035f;
            if (shk > 0f) {
                dx += (float) Math.sin(lastT * 37.1f) * shk;
                dy += (float) Math.sin(lastT * 51.7f) * shk * 0.7f;
            }
        }
        // ===== 3.2: منع الكاميرا من اختراق الأرض (كان ممكناً على التلال والمنحدرات) =====
        if (renderer != null && renderer.terrNear != null) {
            float th = renderer.terrNear.heightAt(dx, dz);
            if (!Float.isNaN(th) && dy < th + 0.42f) dy = th + 0.42f;      // الكاميرا نفسها
            float th2 = renderer.terrNear.heightAt(tx, tz);
            if (!Float.isNaN(th2) && ty < th2 + 0.10f) ty = th2 + 0.10f;   // نقطة النظر
        }
        // تعويض تأخر الكاميرا بالسرعة (ثبات بصري عند التسارع)
        if (camMode != 3) {
            float lamP = (camMode == 1 || camMode == 2) ? 30f : 13f;
            dx += player.vx / lamP; dz += player.vz / lamP;
            tx += player.vx / lamP * 0.9f; tz += player.vz / lamP * 0.9f;
        }
        float lam = (camMode == 1 || camMode == 2) ? 30f : 11f;
        float k = 1f - (float) Math.exp(-dt * lam);
        cam[0] += (dx - cam[0]) * k;
        cam[1] += (dy - cam[1]) * k;
        cam[2] += (dz - cam[2]) * k;
        camTarget[0] += (tx - camTarget[0]) * Math.min(1f, k * 1.6f);
        camTarget[1] += (ty - camTarget[1]) * Math.min(1f, k * 1.6f);
        camTarget[2] += (tz - camTarget[2]) * Math.min(1f, k * 1.6f);
        camFov += (fov - camFov) * (1f - (float) Math.exp(-dt * 5f));

        // ---- دخان + آثار إطارات
        for (int ci = 0; ci < cars.size(); ci++) {
            Core.Car c = cars.get(ci);
            float slip = Math.abs(c.v);
            boolean off = Math.abs(c.off) > track.half + 0.6f;
            if (c.speed() > 5f && (slip > 3.2f || (c.brake > 0.8f && c.speed() > 16f)) && renderer != null) {
                float L = c.spec.wheelbase, b = L * 0.53f, tw = c.spec.tw;
                float sh = (float) Math.sin(c.h), ch = (float) Math.cos(c.h);
                for (int side = -1; side <= 1; side += 2) {
                    float lx = side * tw / 2, lz = -b;
                    float px = c.x - lx * ch + lz * sh, pz = c.z + lx * sh + lz * ch;
                    int key = ci * 2 + (side > 0 ? 0 : 1);
                    if (key >= skidLast.length) continue;
                    float[] lastP = skidLast[key];
                    if (lastP == null) { skidLast[key] = new float[]{px, pz}; }
                    else {
                        float d = (float) Math.hypot(px - lastP[0], pz - lastP[1]);
                        if (d > 0.25f && d < 3.5f) {
                            renderer.addSkidY(lastP[0], lastP[1], px, pz, 0.26f,
                                    Core.clamp(slip / 14f, 0.18f, 0.62f), c.y);
                            skidLast[key][0] = px; skidLast[key][1] = pz;
                        } else if (d >= 3.5f) { skidLast[key][0] = px; skidLast[key][1] = pz; }
                    }
                }
                if (smokeN < smoke.length && Math.random() < 0.6) {
                    float[] s = smoke[smokeN++];
                    float lx = (float) (Math.random() - 0.5) * 1.7f;
                    s[0] = c.x - lx * ch - b * sh; s[1] = c.y + 0.22f; s[2] = c.z + lx * sh - b * ch;
                    s[3] = -sh * 2f + (float) (Math.random() - 0.5) * 1.4f;
                    s[4] = 0.8f + (float) Math.random() * 0.9f;
                    s[5] = 0f;                       // عمر
                    s[6] = 0.55f + (float) Math.random() * 0.5f;   // حجم
                    s[7] = off ? 0.52f : 0.82f;      // لون
                    s[8] = 1.1f + (float) Math.random() * 0.6f;    // عمر أقصى
                }
            } else {
                int key = ci * 2;
                if (key < skidLast.length) { skidLast[key] = null; if (key + 1 < skidLast.length) skidLast[key + 1] = null; }
            }
            // ---- غبار مستمر يتصاعد من الإطارات الخلفية (رمل / حصى)
            float cspd = c.speed();
            float offD = Math.abs(c.off) - track.half;
            boolean dusty = offD > 0.2f || Math.abs(c.v) > 1.8f;
            if (cspd > 6f && dusty) {
                float amount = (Math.abs(c.v) > 1.8f ? 1.0f : 0.55f) * (offD > 0.2f ? 1.25f : 0.8f);
                float chance = Math.min(0.95f, (cspd / 40f) * amount + 0.15f);
                float L2 = c.spec.wheelbase, b2 = L2 * 0.53f, tw2 = c.spec.tw;
                float sh2 = (float) Math.sin(c.h), ch2 = (float) Math.cos(c.h);
                int n = (chance > 0.7f) ? 2 : 1;
                for (int q = 0; q < n; q++) {
                    if (smokeN >= smoke.length || Math.random() > chance) break;
                    float[] s2 = smoke[smokeN++];
                    float lx = ((q == 0 ? -1f : 1f) * tw2 / 2f) + (float) (Math.random() - 0.5) * 0.35f;
                    s2[0] = c.x - lx * ch2 - b2 * sh2 + (float) (Math.random() - 0.5) * 0.3f;
                    s2[1] = c.y + 0.14f;
                    s2[2] = c.z + lx * sh2 - b2 * ch2 + (float) (Math.random() - 0.5) * 0.3f;
                    s2[3] = -sh2 * (1.2f + cspd * 0.05f) + (float) (Math.random() - 0.5) * 1.1f;
                    s2[4] = 0.55f + (float) Math.random() * 0.85f;
                    s2[5] = 0f;
                    s2[6] = 0.42f + (float) Math.random() * 0.55f + cspd * 0.004f;
                    s2[7] = offD > 0.2f ? 0.40f + (float) Math.random() * 0.14f
                            : 0.46f + (float) Math.random() * 0.12f;
                    s2[8] = 1.5f + (float) Math.random() * 1.3f;
                }
            }
        }
        // تحديث جزيئات الدخان
        int w = 0;
        for (int i = 0; i < smokeN; i++) {
            float[] s = smoke[i];
            s[5] += dt;
            if (s[5] >= s[8]) continue;
            s[0] += s[3] * dt; s[1] += s[4] * dt; s[2] += s[3] * 0.2f * dt;
            s[4] *= 0.99f;
            if (w != i) { float[] d = smoke[w]; System.arraycopy(s, 0, d, 0, 9); }
            w++;
        }
        smokeN = w;
    }

    /* ---------------- ترتيب/إحصاء ---------------- */
    /**
     * ترتيب اللاعب بين السيارات الحاضرة فعلاً في السباق.
     * كان يعتمد على (lap*length + lapDist) فقط؛ أضفنا: المنتهون يتقدمون دائماً،
     * والسيارات المنتهية تُرتَّب بزمن إنهائها — كي لا يظهر ترتيب خاطئ بعد خط النهاية.
     */
    int position() {
        if (player == null) return 1;
        float pp = player.lap * track.length + player.lapDist;
        int pos = 1;
        int active = 0;
        for (Core.Car c : cars) {
            if (!c.finished) active++;
            if (c == player) continue;
            if (player.finished) {
                // ترتيب المنتهين: زمن أقل = مركز أفضل
                if (c.finished && c.finishTime < player.finishTime) pos++;
            } else if (c.finished) {
                pos++;                                  // أي سيارة أنهت تسبق اللاعب غير المنهي
            } else {
                float cp = c.lap * track.length + c.lapDist;
                if (cp > pp) pos++;
            }
        }
        activeCount = active;
        return pos;
    }

    /** عدد السيارات التي ما زالت تتسابق (للعرض الصادق بدل عدّاد ثابت). */
    int activeCount = 0;

    float delta() {
        if (bestSplits == null || splitIdx < 0 || splitIdx >= bestSplits.length) return Float.NaN;
        float ref = bestSplits[splitIdx];
        if (ref == 0) return Float.NaN;
        return (raceTime - lapStart) - ref;
    }

    /** نتائج نهائية مرتبة */
    List<Core.Car> standings() {
        List<Core.Car> l = new ArrayList<>(cars);
        l.sort((a, b) -> {
            if (a.finished && b.finished) return Float.compare(a.finishTime, b.finishTime);
            if (a.finished) return -1;
            if (b.finished) return 1;
            return Float.compare(b.lap * track.length + b.lapDist, a.lap * track.length + a.lapDist);
        });
        return l;
    }
}
