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
    float[] splits = new float[260];
    float[] bestSplits = null;
    int splitIdx = -1;
    int finishedCount = 0;
    String[] names = {"أنت", "Rex", "Kira", "Volt", "Nova", "Zed"};

    // كاميرا
    final float[] cam = new float[3], camTarget = new float[3];
    float fov = 62f, camFov = 62f;

    // دخان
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
        if (dt > 0.06f) dt = 0.06f;

        if (phase == PH_COUNT) {
            countdown -= dt;
            if (countdown <= 0) { phase = PH_RACE; }
        }
        if (phase == PH_RACE) {
            raceTime += dt;
            accum += dt;
            int guard = 0;
            while (accum >= FIXED && guard++ < 80) {
                stepPhysics(FIXED);
                accum -= FIXED;
            }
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
        if (player == null) return;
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
            // ===== داخل الكابينة: موضع عين السائق الحقيقي لكل سيارة
            float ex = player.spec.eye[0], ey = player.spec.eye[1], ez = player.spec.eye[2];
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
            // ===== غطاء المحرك
            float sh2 = (float) Math.sin(player.h), ch2 = (float) Math.cos(player.h);
            dx = player.x + sh2 * 0.55f;
            dy = player.y + 1.16f;
            dz = player.z + ch2 * 0.55f;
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
            // ===== مطاردة خارجية قابلة للدوران بالكامل
            float back = 7.2f + Math.min(1f, spd / 60f) * 2.1f;
            float el = 0.185f + Math.min(1f, spd / 90f) * 0.04f - lookPitchSm;
            el = Core.clamp(el, -0.35f, 1.15f);
            float r = back / Math.max(0.35f, (float) Math.cos(el));
            dx = player.x - fxS * r * (float) Math.cos(el);
            dz = player.z - fzS * r * (float) Math.cos(el);
            dy = player.y + 0.55f + r * (float) Math.sin(el);
            tx = player.x + fxS * 6f;
            ty = player.y + 1.15f;
            tz = player.z + fzS * 6f;
            fov = 63f + Math.min(1f, spd / 70f) * 10f;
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
    int position() {
        if (player == null) return 1;
        float pp = player.lap * track.length + player.lapDist;
        int pos = 1;
        for (Core.Car c : cars) {
            if (c == player) continue;
            float cp = c.lap * track.length + c.lapDist;
            if (cp > pp) pos++;
        }
        return pos;
    }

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
