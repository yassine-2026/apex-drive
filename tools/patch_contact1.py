"""3.3 — تماس العجلات الحقيقي: مرجع سطح واحد + تعليق بصري مربوط بالفيزياء + حركة رأسية.

المشكلة المقيسة قبل الإصلاح:
  سطح الطريق يُرسم عند PY + 0.06 م (Renderer.buildRoadMesh: segY = y + 0.06)
  بينما هيكل السيارة يوضع عند PY + 0.02 (Renderer.bodyMatrix) وعجلات المجسم
  تلامس 0.0 في مساحة الجسم ⇒ كل إطار يغوص 4 سم في الإسفلت، وعند الميلان
  (roll 0.09) أو الميل الطولي (pitch 0.07) ترتفع العجلة الخارجية ~7-9 سم فوق
  الطريق لأن العجلات مثبتة بالهيكل بلا أي حركة تعليق.
"""
P = '/home/user/apex_mobile/app/src/com/apex/drive/Core.java'
s = open(P, encoding='utf-8').read()

# ---------- 1) ثابت مرجعي واحد لسطح الطريق ----------
old = """        final float half = 8.0f, curb = 1.4f, wall = 11.0f;"""
new = """        final float half = 8.0f, curb = 1.4f, wall = 11.0f;
        /** ارتفاع سطح الإسفلت المرئي فوق منحنى الحلبة PY — مرجع واحد للرسم والفيزياء. */
        static final float ROAD_LIFT = 0.06f;
        /** ارتفاع سطح الطريق الفعلي عند موضع طولي (م). كل تماس العجلات يُقاس منه. */
        float surfaceY(float sPos) { return PY[idx(sPos)] + ROAD_LIFT; }"""
assert s.count(old) == 1
s = s.replace(old, new)

old = """        float yAt(float s) { return PY[idx(s)]; }"""
new = """        float yAt(float s) { return PY[idx(s)] + ROAD_LIFT; }"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 2) رؤوس العجلات كما في المجسم (مقيسة من GLB) ----------
old = """        /** موضع عين السائق داخل السيارة (إحداثيات محلية: +x يسار، +z أمام، y من الأرض). */
        float[] eye = {0.36f, 1.16f, -0.28f};"""
new = """        /** موضع عين السائق داخل السيارة (إحداثيات محلية: +x يسار، +z أمام، y من الأرض). */
        float[] eye = {0.36f, 1.16f, -0.28f};
        /**
         * مواضع عقد العجلات داخل المجسم (مقيسة من ملفات GLB نفسها — انظر tools/wheel_check.py).
         * ترتيب: 0=FL 1=FR 2=RL 3=RR. y = نصف قطر الإطار ⇒ الأسفل عند 0 بالضبط.
         */
        float[][] wheelNode = {
                {0.775f, 0.325f, 1.32f}, {-0.775f, 0.325f, 1.32f},
                {0.775f, 0.325f, -1.28f}, {-0.775f, 0.325f, -1.28f}};"""
assert s.count(old) == 1
s = s.replace(old, new)

# ---------- 3) حالة التعليق + الحركة الرأسية في Car ----------
old = """        float lapClock;      // زمن اللفّة الحالية (يُصفَّر عند العبور)"""
new = """        float lapClock;      // زمن اللفّة الحالية (يُصفَّر عند العبور)
        // ===== 3.3: تعليق مرئي + حركة رأسية حقيقية =====
        final float[] wheelComp = new float[4];   // انضغاط التعليق (م) لكل عجلة، موجب = انضغاط
        float vy;                                  // سرعة رأسية (م/ث)
        float airTime;                             // زمن الطيران (ث)
        float landImpact;                          // شدة آخر هبوط 0..1
        float rideHeight = 1f;"""
assert s.count(old) == 1
s = s.replace(old, new)

old = """            absOn = tcsOn = espOn = false;
            dentN = 0; engineHealth = 1f; bodyHealth = 1f; glassCrack = 0f;"""
new = """            absOn = tcsOn = espOn = false;
            java.util.Arrays.fill(wheelComp, 0f);
            vy = 0f; airTime = 0f; landImpact = 0f; rideHeight = 1f;
            dentN = 0; engineHealth = 1f; bodyHealth = 1f; glassCrack = 0f;"""
assert s.count(old) == 1
s = s.replace(old, new)

open(P, 'w', encoding='utf-8').write(s)
print('core: road lift + wheel nodes + suspension state')
