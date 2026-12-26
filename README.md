# APEX DRIVE 🏁 — native Android racing game

A complete racing game for Android written **from scratch**: Java + **OpenGL ES 3.0**, no game engine, no WebView, no Gradle — built with a manual `aapt2 → javac → d8 → zipalign → apksigner` pipeline.

**Download:** grab `APEX-DRIVE.apk` from the [Releases](../../releases) page and install it on Android 7.0+ (API 24) with OpenGL ES 3.0.

![map](docs/map-chase.png)

---

## 3.4.0 — إصلاح الأخطاء الثمانية الحرجة

- **الزمن صار حقيقياً**: كان `if (dt > 0.06f) dt = 0.06f` يقدّم 0.06 ث فقط لكل إطار ⇒ على جهاز 3–4 إطارات/ثانية يسير السباق بـ22% من الزمن الحقيقي (12.9 ث مقابل 56.8 ث). الآن `update(rawDt)` يوزّع الزمن الحقيقي على خطوات متساوية مجموعهـا = dt. **مقيس: 10.00 ث لعبة / 10.00 ث حقيقية = 100% عند 3 FPS.**
- **التعريض**: مفتاح ACE من 1.05 إلى 0.18 (كان 5× مضاعفاً)، بلوم من 0.62/0.85 إلى 0.22/1.65، سماء/شمس/أفق غير محروقة.
- **لا تمويه دائم**: DOF كان يعمل دائماً بقوة 0.55 — الآن فقط في الكاميرا السينمائية وأثناء الحركة؛ تصفير TAA عند السكون؛ إضاءة المصابيح لم تعد تنزف حمراء على الأسفلت.
- **السيارة مصمتة**: `glDisable(GL_CULL_FACE)` العالمي (سبب مظهر أشعة إكس) أصبح `glEnable` + إقصاء لكل مادة على حدة؛ تحقّق اتجاه اللفّ على 330,833 مثلثاً = 100% CCW سليم. ظل تماس لكل سيارة.
- **كاميرا بلا قصّ**: غطاء المحرك من (0.55 م، 1.16 م) إلى (1.05 م، 1.27 م) — كان داخل شبكة الغطاء. عيون الكابينة أُعيد قياسها هندسياً (خلوص 0.140–0.197 م > قرب المستوى 0.12 م) بأداة جديدة `tools/camera_check.py`.
- **لا ضرر وهمي**: عتبة الحاجز 1.2 → 2.6 م/ث، والهبوط يحتاج >6 م/ث و>0.35 ث طيران. **مقيس: 60 ث قيادة نظيفة ⇒ 0.00% ضرر و0 انبعاج.**
- **الخصوم**: ترتيب حقيقي (المنتهون بزمنهم) + ألوان فرق ومؤشرات حافة على الخريطة المصغّرة. **مقيس: 6 سيارات، 5 خصوم متحركون، الترتيب 6←1 عند التقدّم.**
- **HUD**: لوحات داكنة شبه شفافة (تباين 6.6:1 في أسوأ خلفية)، شارات ABS/TCS/ESP خارج دائرة المقود، تسميات عربية «الموضع/اللفة». **صفر تراكب على 5 مقاسات شاشة.**
- **جبال بلا سلالم**: حلقة الأفق كانت 128 قطعة بقمم ثابتة الارتفاع ومحسوبة من رقم القطعة — الآن 384 قطعة بارتفاع مستمر (ميل أقصى 0.53) وحزامين بتدرّج وثلج.
- الاختبارات: **66 فحصاً · 0 فشل** (`docs/test-report-3.4.md`) · التفاصيل (`docs/release-3.4.md`).
- APK: `APEX-DRIVE.apk` — 19,005,133 بايت · sha256 `4b740bf6fef1c2f4e6936a3996ca6b0b80a07d3298243c21ab514accfd08737f`.

## 3.3.0 — تماس عجلات مُثبت + برامج رسومية تُترجَم

- **العجلات تلمس الأرض فعلياً**: ثابت سطح واحد، تعليق لكل عجلة من الحمل الحقيقي، ميلان الهيكل لا يرفع الإطارات، وحركة رأسية/هبوط حقيقي. مقيس: فرق التماس 0.0000 م على المستوي والمنحدر، طفو أقصى 1.0 مم خلال لفّة.
- **7 برامج GLES3 لم تكن تُترجَم** (بينها `FS_COPY` للعرض النهائي و`FS_LUM` للتعريض و`VS_VEG` للنباتات) — أُصلحت، والنتيجة 25/25 برنامج سليم على تعريف صارم.
- **الخط المنقّط على الأفق**: تداخل تضاريس بفرق يصل 40.3 م + انتهاء التضاريس عند 2400 م أمام مستوى قطع 4200 م + سرب طيور على خط واحد — كلها أُصلحت ومُتحقَّق منها رقمياً.
- الاختبارات: **51 فحصاً · 0 فشل** — `docs/test-report-3.3.md` · التفاصيل `docs/release-3.3.md`.
- APK: `APEX-DRIVE.apk` — 19,001,037 بايت · sha256 `b7c46c7a02ab685b064c1252038ad6c577a430dc3991499e7ef93bba338c0b19`.

## 3.2.0 — تلف حقيقي من التصادم + إصلاحات جوهرية

- **تلف حقيقي مشتق من الاصطدام**: انبعاجات هندسية دائمة (تشويه رؤوس في `vs_car.glsl`)، صحة محرك/بدن/عجلات، مصابيح مكسورة، زجاج متشقق، ميل توجيه، وأثر مباشر على التماسك والعزم.
- **زمن لفّة لكل سيارة**: `bestLapT/lastLapT` كانتا معلنتين ولا تُكتبان — أُصلح.
- **إصلاح ذكاء اصطناعي حرج**: الخصوم كانوا يتوقفون للأبد خلف سيارة ساكنة؛ الآن يتجاوزون (5/5 مُقاس).
- **حماية الكاميرا** من اختراق التضاريس.
- الاختبارات: **38 فحصاً، 0 فشل** — `docs/test-report.md` · التفاصيل: `docs/release-3.2.md`.
- APK: `APEX-DRIVE.apk` — 18,996,941 بايت · sha256 `60c39fbe83ab3ca9f6159542fc5b30d90be54ceb08cda866565cfba6d3acf5ce`.

## 3.1.1 — أمان العتاد

فحص فعلي لمخزن الظلال (يُطفأ تلقائياً إن لم يدعمه المحرّك)، حارس `sunShadow` عند تعطيل الظلال، وتحميل خرائط التفاصيل بحد 1024² (توفير ~65MB ذاكرة GPU). التفاصيل: [`docs/release-3.1.1.md`](docs/release-3.1.1.md)

---

## الجديد في 3.1 — تفاصيل سطح بملايين المثلثات + فحص كامل للمشروع

* **بديل المسح الليزري:** `tools/hiscan.py` يقرأ كل مجسم GLB، يقسّمه **×16** (112k → 1.80M مثلث للسيارة، **5.29M إجمالاً**)، ينعّم حقل النواظم، ويستخرج **التفاصيل = الناظم − الناظم المنعّم** + التجاويف، ثم يخبزها في نواظم 2048² وتجاويف 1024² لكل سيارة. الشيدر يضيفها إلى الناظم ويُظلم التجاويف.
* **ملايين المثلثات في الإطار:** 2.61M مثلث مشهد + 6.85M في مرور الظلال = **~9.46M مثلث/إطار** (مقيس بـ`tools/tri_report.py`).
* **فحص المشروع:** `PROJECT_AUDIT.md` · `TECHNICAL_ARCHITECTURE.md` · `EXISTING_FEATURES.md` · `BUG_REPORT.md` · `IMPLEMENTATION_ROADMAP.md` · `docs/bench-3.1.md`.

---

## إصلاح 3.0.1 — التوقف عند الدخول

`FS_EMPTY` كان بلا `precision` (تُقبله محرّكات التحقق وترفضه محرّكات الهواتف) فكان يُسقط التطبيق في أول إطار. الإصلاح الكامل: ترجمة شيدرات غير قاتلة + شاشة خطأ داخل اللعبة + `crash.txt` + مقياس تصيير تلقائي يوفّر ذاكرة GPU + بدائل آمنة لكل مرحلة. التفاصيل: [`docs/release-3.0.1.md`](docs/release-3.0.1.md)

---

## الجديد في 3.0 — محرك بمعايير AAA

إعادة بناء كاملة لخط الرسم. الترتيب الفعلي لكل إطار:

**ظلال CSM×3 (1024²×3) → مشهد HDR + G-Buffer (+MSAA 4×) → SSAO → SSR → TAA → أشعة شمس حجمية → تكيّف تعريض تلقائي → بلوم → ACES + LUT 16³ + DOF + انحراف لوني + ضباب حركة + فينييت + حبيبات → FXAA → الشاشة**

| المجال | ما أُنجز |
|---|---|
| **الظلال** | ثلاث طبقات متتابعة حول الكاميرا (0–26 / 26–78 / 78–240 م) في مصفوفة نسيج `1024²×3`، PCF ٣×٣ وإزاحة حسب الميل، تُرسم للتضاريس والسيارات كل إطار |
| **الإضاءة البيئية** | **IBL مسبق الترشيح** يُبنى من السماء الحقيقية إلى خريطة مكعبة 128² (24 عيّنة مخروطية)، يُستخدم في الانتشار والانعكاس على التضاريس والسيارات والماء |
| **ما بعد المعالجة** | SSAO نصف دقة + SSR + **TAA** (إعادة إسقاط + ارتجاف Halton) + أشعة شمس حجمية + **تعريض تلقائي** (سطوع 64² → 1×1 زمني) + بلوم + **LUT ثلاثي الأبعاد 16³** + **عمق ميداني من العمق الحقيقي** + انحراف لوني + ضباب حركة + فينييت + حبيبات + FXAA عند غياب MSAA |
| **الوقت والطقس** | شمس على قوس ساعي حقيقي → **نهار/غروب/ليل** مع نجوم وضوء ليلي بارد، ودورة طقس (صحو / **مطر بجزيئات** / **عاصفة رملية**) كل 45 ثانية تُغيّر الضباب والريح |
| **العالم** | نبات صحراوي حقيقي (1200 قطعة، أطلس 512×1024، يتحرك بالريح) + **طيور** مجسّمة تطير فوق البحر |
| **التحقق** | **37 شيدر / 24 برنامج** ترجمت ورُبطت في سياق ES 3.0 حقيقي (`ALL OK`) — وأُصلحت أخطاء `precision` للأنسجة ثلاثية الأبعاد والمصفوفية، وتعارضات أنواع يونيفورم بين الشيدرات |

![preview](docs/preview_3d.png)

> **بصراحة:** الأداء على هاتف حقيقي غير مقيس (لا يوجد `/dev/kvm` في هذه البيئة)، وهذا ليس Forza — لكن ترتيب المراحل نفسه المستخدم في المحركات الكبيرة هو ما أُنجز هنا.

تفاصيل الإصدار: [`docs/release-3.0.md`](docs/release-3.0.md)

---

## What's new in 2.3 — AAA golden-hour coastal desert (Forza-style)

A complete rewrite of the rendering path: **materials, lighting, sky, water, shadows, post-processing and HUD**. Nothing in the frame is a placeholder texture, and every shader was compiled and linked in a real GL driver before shipping.

### Pipeline
| Area | What changed |
|---|---|
| **Render path** | the scene now renders into an **HDR framebuffer** (`RGBA16F` + depth24, `RGBA8` fallback) and goes through a post chain: bright-pass (`threshold 0.85`) → separable 2-pass blur at ¼ res → composite with **ACES filmic tonemap**, exposure 1.05, bloom 0.62, saturation 1.10, warm grade, vignette, film grain, **radial speed blur**, **sun-screen lens flare ghosts**, gamma |
| **Lighting** | low golden-hour sun (`az 96°, el 10°`), amber sun colour `(3.10, 2.05, 1.10)`, cool sky fill `(0.150, 0.185, 0.260)`, warm haze `(0.88, 0.62, 0.40)` at density `0.00042`, per-pixel **rim light** on the cars, and a long-shadow bake for the terrain (horizon ray-march from the real sun vector, `τ = 310` falloff) |
| **Sky** | the CC0 HDRI was **re-projected in `tools/world_src/fix_sky.py`** so its sun sits exactly on the engine's sun vector (`u = 0.4832, v = 0.4445`), warmed for golden hour, given an analytic ocean band below the horizon (so water reflections are correct) and a **wrap-blended seam** at `u = 0/1`; the shader adds a real sun disc (`pow(s,2200)·26`, HDR → bloom), halo and horizon haze |
| **Terrain** | `FS_TERR` rewritten: **triplanar** rock projection with per-axis blending, cotangent-frame normal mapping, sand ↔ dry ground ↔ rock mix by slope + altitude, **wet sand** darkening and a beach band at the waterline, distance-faded normal strength |
| **Water** | new `VS_WATER/FS_WATER`: 3 analytic wave trains + noise normals, Fresnel, sky reflection through the equirect HDRI, **golden sun glitter** (`pow(...,820)·7`), depth-tinted shallow/deep colour, shoreline **foam** driven by a 512² `R8` shore heightmap |
| **Cars** | `FS_CAR` rewritten as **GGX + Fresnel** with an environment term sampled from the sky, an extra **clearcoat** layer for paint and glass, per-material overrides by GLB material name (paint / carbon / glass / lamp), player car gets metallic orange paint, LED lamps are emissive, and a **four-layer long soft shadow** replaces the old double ellipse |
| **Road** | weathered 2048² asphalt (albedo/normal/rough) with micro-grain, cracks, tyre marks, weathered yellow centre line and white edge lines; **weathered rusty steel W-beam guardrails** with wood/metal posts (per-segment rust and dirt variation) |
| **Vegetation** | desert set: **saguaro cactus, agave, dry bush, grass** baked into one 512×1024 sprite atlas (mip-mapped, alpha-tested), placed by desert-density noise off the asphalt and off cliffs |
| **Effects** | dust plumes from the rear tyres proportional to speed and drift (warm sand tint), grey tyre smoke, camera shake at speed, **FOV expansion with speed** (64° → 79°), low chase camera 1.1 m off the ground just behind the rear bumper |
| **HUD** | rebuilt to a clean/minimal layout: translucent **circular minimap** bottom-left above the wheel (road curve, coloured car icons), minimal speedometer bottom-right with **large crisp white digits**, gear box, **curved RPM arc that turns red at the redline**, white `POSITION` / `LAP` counters top-right, contextual **floating drift-score popup** top-centre, and the three round buttons moved to the top-left so nothing overlaps |
| **Track** | rebuilt for the coastal world: `r(θ) = 540 + 128·sin3θ + 58·sin(5θ+1.15) + 30·cos(2θ−0.4) + 16·sin(9θ+2.1)`, **z mirrored** so the ocean is always on the right and the red cliffs on the left (verified numerically against the baked heightmap: 100/131 samples have water on the right, 0 on the left) |

### Verification (what was actually run)
* every one of the **20 shaders** compiled and all **11 programs** linked in a real GL ES 3.0 context (Chromium + SwiftShader); `ALL OK`
* `PhysicsTest`, `LogicTest`, `ProfileTest`, `DriverTest`, `ReverseTest` → **PASS**; track profile 2015 nodes, 4.03 km, road height 3.9–14.4 m, max grade 1.9 %
* offscreen WebGL2 render of the real shaders + real textures (`tools/preview_web/`, image below) used to check exposure, bloom, water, cliffs and the sky seam

![preview](docs/preview_3d.png)

> **Not measured on a phone.** The sandbox has no `/dev/kvm`, so frame rate on a real device is still unmeasured — do not treat any number here as a phone benchmark.

## What's new in 2.2 — the second phone-test round

Reported after testing 2.1 on the phone, plus defects found while fixing them.

| Reported | Cause found | Fix in 2.2 |
|---|---|---|
| **Black patches on the asphalt** | the tyre marks were drawn as flat quads in near-black (`alpha ≈ 1.0`), so every skid read as an opaque black rectangle lying on the road | skid marks rewritten: dedicated `VS_SKID/FS_SKID` shader, soft edge fade across the ribbon (`smoothstep`), alpha clamped to **0.05–0.55**, fog-blended dark-grey colour, `discard` below 0.01, depth-masked and alpha-blended — they now read as rubber, never as black |
| **The car is far too glossy** (highlights blow out to white) | the highlight term was not energy-normalised (`(shin+8)/22` ≈ ×4) and the sky reflection reached full white at grazing angles | highlight isolated with `spec/(1+spec)`, reflection capped at 0.72, rim light 0.55 → 0.09, sun glint 2.4 → 1.15, plus a **soft shoulder above 0.78** so no channel can clip to pure white; a `clear` term darkens glass/glossy paint |
| **The driver looks like a mannequin** | the seat was fitted `0.80 m` behind the wheel while the arm is only `0.58 m` long, so both arms were stretched straight forward; the pedals sat `1.02 m` **behind** the wheel (the car's forward axis is +z), so the legs pointed backwards | seat and pedals re-derived from the real `Steering_Wheel`/wheel nodes: seat `0.58 m` behind the wheel, pedals `0.16 m` ahead, shoulder→rim ≈ `0.50 m` → elbows now bend; joints (deltoid, elbow, knee, ankle, jaw, ears) added, **seat belt with buckle** across the chest, hair covering the back of the head, brow line, tapered chest — driver is now ~6.3 k triangles that reads as a person, not a dummy |
| **The car cannot reverse** | there was no reverse gear at all in the physics | real **R** gear: `gearRatio()` returns `−3.40 × finalDrive`, engaged by holding the brake while stopped (`speed < 1.2 m/s`, `brake > 0.30`, no throttle), released by throttle or above `1.6 m/s`; reverse torque ×0.72, speed limited to `−9 m/s (−32 km/h)`, ABS/engine-brake logic corrected, HUD gear shows an amber **R**. `Input.allowRev` keeps reverse out of menus and out of AI cars. |
| **Barriers looked like a plastic fence** | red/white blocks | 3-layer steel **W-beam guardrail** with posts every 2 samples |
| **AI cars parked at the wall** (found here) | the AI "stuck" timer shared the `offT` field with the off-track timer, so it was zeroed every frame and the recovery never ran — 4 of 6 AI cars stopped for the whole race | separate `stuckT` counter; near a wall the AI now **backs out in reverse** with opposite steering, otherwise it is re-placed on the racing line after 5 s — **all 6 cars now finish 3 laps** (345.3 s … 365.3 s, 20 s spread) |
| Road texture | the old asphalt bake was mid-grey and pattern-heavy | re-baked: `(img − 58) × 0.86 + 34`, white markings `198,198,190`, dashed centre line + edge lines re-drawn |

## What's new in 2.1 — the phone-test fixes

Everything below was reported after testing 2.0 on a real device, and every item was traced to its cause in the code.

| Reported | Cause found | Fix in 2.1 |
|---|---|---|
| **Steering was inverted** (drag left → car turns right) | the touch handler mapped screen +x to positive steer angle, and in this physics convention positive steer = turn **left**; the drawn wheel also rotated the wrong way | sign corrected in `HudView` (`steer = down - dx`), wheel now rotates counter-clockwise for a left turn |
| **Car jumps / stutters, no 60 fps** | physics ran 600 steps/s × 6 cars with a 12 000 Hz tyre sub-step integrator ≈ 72 000 sub-steps/s — a large share of one CPU core on a phone; terrain also drew every chunk in range | physics loop cut to **300 Hz** with the player at 9 000 Hz and the AI at 4 200 Hz sub-steps (**measured 0.291 → 0.175 ms per step, −40 %**), real **frustum culling** for terrain chunks (6-plane AABB test), Canvas HUD capped at 45 Hz |
| **Black car body, unreal shadows** | the "shadow" under each car was a flat unlit quad with `alpha = 1.0` (opaque dark rectangle), and dark paint got almost no specular/environment light so it read as black plastic | new soft-shadow shader (radial mask, sun-offset double ellipse, depth-tested, alpha blended) + tyre smoke uses the same soft mask; car lighting reworked with real Fresnel layering and a 3× stronger sky environment term |
| **Bad touch controls** | fill-style circles, small targets, dead zone logic; a second finger could steal the steering pointer | rebuilt: 3-spoke steering wheel that visibly turns, tall friction-ribbed pedals, dedicated handbrake, per-pointer roles by pointer id, ≥46 dp targets, press states |
| **Broken main menu** | the layout put the mode row, car cards, laps and assists on one horizontal line; on a 16:9 phone the laps/assist buttons were **off-screen** and the start button overlapped the car card | menu fully re-laid out: computed top-down stack, left column = car cards + big start button, right column = mode / laps / assists, everything clamped to the screen, departures from `dp` replaced with measured sizes |
| **"curtain wall" next to the road** | corridor grading only touched nodes within 29 m of the centre line, but blended over up to 420 m — outside 29 m the real terrain was kept, so a vertical step up to tens of metres appeared right beside the asphalt | corridor re-baked with an exact distance transform (`scipy.ndimage.distance_transform_edt`) over the whole grid: the road height field is propagated everywhere and the cut & fill now blends over 26–260 m with a continuous side slope — **no wall anywhere** |
| **Grass not "2K"** | textures were downscaled to 1024 | road/ground/rock albedo **and** normal maps regenerated at **2048²** (roughness 1024²), ground albedo now sampled at three different scales + macro variation to kill the visible tiling |
| **No trees, empty valley** | there was no vegetation at all | **Poly Haven `pine_tree_01`** (CC0) — the real photographed pine twig (albedo + alpha) is used as a vegetation sprite, scattered by forest-density noise over the real DEM (near field 16 m grid to ±860 m, far field 44 m grid to ±1750 m), kept off the asphalt and off cliffs, drawn with alpha-test in one static VBO |
| **No driver in the car** | the game had empty seats | new `Driver.java`: a fully articulated, procedurally generated human (torso, shoulders, neck, head with hair, arms, hands, thighs, shins, shoes — capsules and spheres, ~2 900 triangles, zero external assets). Its skeleton is driven by the **live physics**: both hands grip the rim of the car's **real modelled steering wheel** and rotate with it (6:1 visual ratio, same axis as the wheel geometry), the right hand leaves the wheel for the gear lever on every gear change, feet press the throttle/brake pedals with the real `throttle`/`brake` values, the torso leans with lateral/longitudinal g and the head turns with steering. In cockpit view the head and torso of the player are skipped so you see the cabin, the wheel and your own hands and legs. |
| **No cockpit / no free look** | camera had only chase / hood / cinematic | 4 cameras (**chase, cockpit, hood, cinematic**); the cockpit camera sits at each car's real driver-eye position (derived from the `Steering_Wheel` node in the GLB), so the modelled interior, dashboard and wheel are what you see; **free look** by dragging the middle of the screen in every view (yaw ±137°, pitch −31°…+49°), smoothed and auto-recentred on release |

## What's new in 2.0 — real map + real sound

| | |
|---|---|
| **Real terrain** | The circuit now sits on a **real place on Earth**: the Val di Fassa valley in the Dolomites, Italy (**46.54788 N, 11.66800 E**). The mesh is built from **real elevation data** (Mapzen Terrarium / AWS Open Data terrain tiles, SRTM-ASTER derived). |
| **~2 000 000 triangles** | `1,949,096` triangles of terrain + road in the shipped build (near field `901×901` nodes @ 2.1 m, far field `401×401` nodes @ 12 m out to 4.8 km, real horizon of the real valley). |
| **Real textures** | Poly Haven **CC0** scans: `aerial_grass_rock` (alpine meadow), `rocky_terrain_02` (slopes), `asphalt_04` (road, with lane markings baked from the real surface), all with normal maps, triplanar projection on cliffs. |
| **Real sky** | Poly Haven **alps_field** HDRI, tonemapped to an equirect 2048×1024 sky; the sun direction used for lighting and shadows is **measured from the HDRI itself** (elevation 42.1°, azimuth 36.1°). |
| **Baked light** | Terrain self-shadowing (ray-marched against the real heightfield) plus sky-occlusion, baked per node into the heightmap asset — no runtime cost. |
| **Real engine sound** | Three indistinguishable-from-real engine loops, one per car, cut from **real recordings** of a Cupra León (2.0 TSI), a Porsche 718 Cayman GT4 (flat-6) and a Lamborghini Huracán Performante (V10). Two layers per car (light load / full load) cross-faded by throttle, resampled by RPM, filtered live. |
| **Real drift sound** | Recorded tyre-squeal loop, pitched and gain-driven by real slip angle. |
| **Real crash sound** | Recorded collision impact, triggered by the physics contact impulse. |

> All audio is **recorded**, not synthesised. Attribution and licences: [`THIRD-PARTY.md`](THIRD-PARTY.md).

| Driver view | Road surface | Valley from above |
|---|---|---|
| ![](docs/car-roadview.png) | ![](docs/game-scene.png) | ![](docs/map-aerial.png) |

---

## What's inside

| | |
|---|---|
| **Physics** | 4-wheel model at a fixed **300 Hz** (9 000 Hz tyre sub-steps): longitudinal/lateral slip, friction circle, load transfer, limited-slip diff, tyre relaxation length, implicit (backward-Euler) wheel solve, per-wheel ABS / TCS / ESP |
| **Driver** | procedural articulated driver, ~2 900 triangles, animated from live physics (wheel, gear lever, pedals, body lean) |
| **Cars** | 3 real **glTF 2.0** models, ~110k triangles each, 59–60 PBR materials, 17–19 textures, full interiors, separate wheel nodes |
| **Track** | 4.55 km circuit, 2274 samples every 2 m, **real road profile** from the DEM (max grade 9.3 %, mean 4.8 %), cut-and-fill corridor, kerbs, barriers, start gantry |
| **AI** | 5 opponents: curvature-based speed planning, overtaking, recovery — 114–119 s laps, 0 s off-asphalt |
| **Modes** | Race (6 cars), Time Trial, Drift (with score multiplier) |
| **HUD** | full Arabic UI: speed, gear, RPM bar, minimap, lap/position, split deltas, ABS/TCS/ESP badges |
| **Audio** | real recordings, 44.1 kHz in-game mixer (`AudioMix.java`), RPM-driven resampling, load cross-fade, soft limiter |
| **Controls** | drag steering wheel (analog), throttle / brake / handbrake, multi-touch |

| HATCH R (Golf-8R class) | COUPE RS | SUPER GT |
|---|---|---|
| ![](docs/car-front34.png) | ![](docs/model-rear-engine-sports-coupe.png) | ![](docs/model-mid-engine-supercar.png) |

---

## How the real map is made (repeatable pipeline)

```
tools/world_src/dem.py ............. fetch + decode real DEM tiles (Terrarium PNG → metres)
tools/world_src/find_flat.py ....... scan the Dolomites for a valley floor that can host a 1.2 km loop
tools/world_src/build_world.py ..... bake heightmap + road profile + shadows, download CC0 textures/HDRI
tools/build_preview.py ............. render the real shaders + real data in WebGL2 (desktop check)
```

1. **Elevation** — real tiles at zoom 15 (≈3.3 m/px) for the 1.9 km near field and zoom 13 for the 4.8 km horizon.
2. **Road alignment** — the game's centre line is sampled against the DEM, smoothed with a 220 m Gaussian kernel and slope-limited to 9 %; the result is `world/track_profile.bin`, which **drives the physics** (`Core.Track.applyProfile`), so the car and the road mesh agree to 0.19 m.
3. **Cut & fill** — a distance transform gives every grid node its distance to the centre line *and* the road height at that nearest sample; the heightfield is then graded (flat within 9.4 m, shoulder ditch, blended back to the real terrain over an adaptive 26–260 m), and lowered 0.25 m under the asphalt to avoid z-fighting. The previous bucketed version stopped at 29 m and left a vertical step ("curtain wall") next to the road — the exact-distance version removed it.
4. **Vegetation** — `tools/world_src/build_veg.py` extracts the real photographed pine shoot from Poly Haven `pine_tree_01` (diffuse + alpha channel → RGBA sprite); the game scatters it over the real heightfield at load time.
5. **Shading** — sun shadow ray-march + sky occlusion are baked into `heightmap.bin` (`AHM2` format: `uint16` heights in cm + `uint8` light).

Rendering: chunked terrain (`Terrain.java`, 56×56-cell chunks, 16-bit indices, frustum + distance culling), triplanar rock with slope+altitude blending, cotangent-frame normal mapping, ACES-ish tonemap.

---

## Verified numbers (same code as the APK, run on the JVM)

```
0-100 km/h ................ 6.07 s        0-200 km/h ....... 22.2 s     Vmax 204 km/h
100-0 braking ............. 31.8 m (1.28 g, ABS on)
peak lateral grip ......... 1.10 g / 1.10 g / 1.15 g
AI lap times .............. 114–119 s, 0.0 s off-asphalt
game-loop test ............ 24/24 checks pass (menu → countdown → race → results →
                            pause/resume → menu → drift → time trial → cameras)
road profile test ......... 2274 points · 1823.8→1897.7 m · max grade 9.3 %
                            applied to the loop: max grade 9.3 %, max deviation 0.19 m
audio mixer test .......... 3 cars × (engine + crash + drift): no NaN/Inf, peak ≤ 0.67,
                            spectral centroid rises monotonically with RPM
                            (hatch 219→924 Hz, coupe 546→2536 Hz, super 296→1203 Hz)
glTF loader ............... 112,208 / 109,811 / 108,814 triangles, 17/17 and 19/19
                            textures decoded, load time 60–70 ms per model
terrain ................... 1,949,096 triangles rendered (near 1.62 M + far 0.32 M + road)
step cost ................. 0.175 ms per 6-car step (was 0.291 ms in 2.0, −40 %)
New 2.1: vegetation ....... ~3 000 pine sprites in one VBO, 18 k triangles, zero per-frame cost
Driver .................... 2 872 triangles, 0 non-finite values (DriverTest)
APK ....................... 13 MB, signed with v2+v3, assets: 12 MB cars + 5 MB world + 1.3 MB audio
```

**Honest limitations**

* The game has never been executed on a physical phone here (the build sandbox has no `/dev/kvm`), so frame rate on a real device is unmeasured. 2.1 cut the CPU cost of the simulation by 40 % and culls terrain chunks against the real view frustum, so the 60 fps target should now be reachable on a mid-range phone, but it is still not measured here.
* The driver is a **procedurally generated** articulated figure with correct anatomy proportions and real animation, not a scanned/rigged human mesh: Sketchfab downloads need an authenticated account, so no photoreal skinned character could be pulled in here. 2.2 re-derived the seated pose from the real wheel/pedal nodes (bent elbows, seat belt, joints, better head), so it reads as a person at the wheel rather than a dummy, but it is still built from capsules and spheres — it is not a face-scanned or skinned human. `android:largeHeap` is enabled because the GLB cars are loaded through a hand-written parser.
* Engine sound is *real recordings resampled*, not a per-cylinder simulation: pitch follows RPM continuously and the load layer cross-fades with throttle, but it is not acoustically identical to each car model.
* Terrain triangles: the source DEM is ≈3.3 m/px; the near mesh uses 2.1 m nodes, so part of the extra density is interpolation smoothness, while the visual detail comes from the CC0 normal maps.
* Road corridor grading is synthetic (real roads use switchbacks and viaducts); the *ground* is real, the *alignment* is a game design.
* The preview screenshots were rendered by a software WebGL driver (SwiftShader) without anisotropic filtering, which is why the asphalt shows banding there; the APK requests 8× anisotropy.
* The car models are original designs by vinish.dev (CC BY 4.0), not licensed replicas of Volkswagen/Porsche/Lamborghini.

---

## Build from source

```bash
# needs: JDK 11+, Android build-tools 34, android.jar (API 34)
./build.sh
```
`build.sh` runs `aapt2 compile` → `aapt2 link` (with `-A app/assets`) → `javac` → `d8 --min-api 24` → `zipalign -p 4` → `apksigner sign`.
A debug keystore is generated automatically if `keystore.jks` is missing.

### Tests (no Android device needed)

```bash
javac -d build/classes app/src/com/apex/drive/*.java test/*.java
java -cp build/classes:/path/to/android.jar com.apex.drive.PhysicsTest   # physics
java -cp build/classes com.apex.drive.LogicTest                          # whole game loop
java -cp build/classes com.apex.drive.GltfTest                           # glTF loader
java -cp build/classes com.apex.drive.AudioTest                          # audio mixer (writes WAVs)
java -cp build/classes com.apex.drive.ProfileTest                        # real road profile
```

### Rebuilding the world assets

```bash
python3 tools/world_src/build_world.py     # DEM → heightmap + profile + textures + HDRI
python3 tools/build_audio.py               # recordings → looped PCM
bash build.sh
```

---

## Repository layout

```
app/src/com/apex/drive/
    Core.java         physics, track (real profile), AI  (pure Java, no Android)
    Game.java         game state: laps, results, camera, smoke, skid marks
    Renderer.java     OpenGL ES 3.0: terrain, road, PBR cars, HDRI sky, baked light
    Terrain.java      chunked heightfield mesh + height queries
    AudioMix.java     real-sample mixer (pure Java, testable on the JVM)
    AudioEngine.java  AudioTrack thread + asset loading
    Gltf.java         glTF 2.0 / GLB loader (hand-written)
    HudView.java      Arabic Canvas HUD + multi-touch controls
    MainActivity.java GLSurfaceView + HUD + lifecycle
app/assets/cars/*.glb       three car models (CC BY 4.0)
app/assets/audio/*.pcm      real engine / tyre / crash recordings (CC BY 3.0 / CC0)
app/assets/world/           heightmaps, road profile, CC0 textures, HDRI sky
tools/                      asset pipelines (DEM, textures, audio, publishing)
test/                       JVM tests + mesh/model/shader dumpers
docs/                       verification renders
```

## License

Code: **MIT** (see `LICENSE`). 3D models: **CC BY 4.0** by [vinish.dev](https://vinish.dev/free-3d-models/realistic-cars). Audio: **CC BY 3.0 / CC0**. Textures & sky: **CC0** Poly Haven. Terrain: open elevation data. Details in [`THIRD-PARTY.md`](THIRD-PARTY.md). The credits also appear in the app menu, as the licences require.

---

## بالعربية

لعبة سباق أندرويد أصلية مكتوبة بالكامل من الصفر: Java + OpenGL ES 3.0، بدون محرك ألعاب وبدون WebView وبدون Gradle.
فيزياء رباعي عجلات بمعدل 600 هرتز، ثلاثة مجسمات سيارات glTF واقعية (~110 آلاف مثلث لكل واحدة)، خمسة منافسين ذكاء اصطناعي، وثلاثة أنماط لعب، وواجهة عربية كاملة.

**الجديد في 2.2 (الجولة الثانية من اختبار الهاتف):**

* **لا سواد على الأسفلت أبداً**: آثار الإطارات كانت مستطيلات شبه سوداء معتمة (alpha ≈ 1) — أُعيد بناؤها بشيدر خاص: تلاشي ناعم عند الحافتين، شفافية 0.05–0.55 فقط، لون رمادي داكن ممزوج بالضباب، وتُهمَل تماماً تحت 0.01. الآن تُقرأ كأثر مطاط وليست بقعاً سوداء.
* **لمعان السيارة صار طبيعياً**: كان سطوع اللمعة غير مُعايَر (يصل ×4) فتحترق النقاط إلى الأبيض — عُزلت اللمعة بـ `spec/(1+spec)`، وسُقف الانعكاس عند 0.72، وأُضيف «كتف ناعم» فوق 0.78 يمنع أي قناة لونية من الوصول إلى الأبيض الصافي، مع تعتيم الزجاج والطلاء اللامع.
* **السائق صار يبدو إنساناً**: المقعد كان على بعد 0.80 م من المقود وطول الذراع 0.58 م فقط، فكانت الذراعان ممدودتين كالتمثال، والدواسات كانت خلف المقود (المحور الأمامي للسيارة +z) فكانت الساقان للخلف. أُعيد اشتقاق المقعد والدواسات من مواضع عجلات السيارة والمقود الحقيقي (المقعد 0.58 م خلف المقود، الدواسات 0.16 م أمامه) فانثنى الكوعان طبيعياً، وأُضيفت مفاصل (كتف، مرفق، رُكبة، كاحل، فك، أذنان) و**حزام أمان بإبزيم** على الصدر وشعر يغطي القفا — ~6300 مثلث تُقرأ كشخص لا كمجسّم.
* **الرجوع للخلف صار ممكناً**: ترس **R** حقيقي — اضغط الفرامل والسيارة واقفة (أقل من 1.2 م/ث) فترجع للخلف، ويخرج من الترس فوراً عند الضغط على الوقود، بحدّ سرعة 32 كم/س، ومؤشر الترس يظهر **R** باللون الكهرماني.
* **حواجز حقيقية**: بدل المكعبات الحمراء والبيضاء — حاجز فولاذي مموّج بثلاث طبقات مع أعمدة.
* **سيارات الخصوم لا تتوقف**: كان عدّاد «العلوق» يستخدم نفس حقل عدّاد الخروج فيُصفَّر كل إطار، فبقيت 4 سيارات من 6 واقفة عند الحائط طوال السباق. الآن لها عدّاد مستقل، والسيارة التي تعلق عند الحائط **ترجع للخلف** بتوجيه معاكس ثم تنطلق — **أكملت السيارات الست 3 لفات** (من 345.3 إلى 365.3 ثانية، بفارق 20 ثانية).

**الجديد في 2.1 (إصلاحات اختبار الهاتف):**

* **التوجيه صار صحيحاً**: كان السحب لليسار يلفّ السيارة لليمين — صُحّحت الإشارة في معالج اللمس وفي رسم العجلة (الآن العجلة تدور عكس عقارب الساعة عند اللفّ لليسار).
* **سلاسة**: الفيزياء من 600 إلى 300 هرتز مع خطوات فرعية 9000 هرتز للاعب و4200 للخصوم (انخفض زمن الخطوة 40%)، واستبعاد حقيقي لقطع التضاريس خارج مخروط الرؤية، وتحديث الواجهة 45 مرة/ثانية بدل 60.
* **الظل والمظهر**: كان تحت كل سيارة مستطيل أسود معتم (ظل غير شفاف) — استُبدل بشيدر ظل ناعم حقيقي (قناع إشعاعي + إزاحة بحسب الشمس)، وأُعيدت إضاءة طلاء السيارات (لمعان وانعكاس سماء أقوى) فلم تعد تظهر سوداء.
* **أزرار تحكم جديدة**: عجلة قيادة ثلاثية الأذرع تدور فعلاً، دواسات كبيرة بارزة، فرامل يد مستقلة، أهداف لمس ≥46dp، ومؤشر لكل إصبع.
* **قائمة رئيسية جديدة كلياً**: تخطيط عمودي محسوب — لا تراكب ولا زر خارج الشاشة.
* **«الستارة» بجانب الطريق**: كان تسوية الممر تتوقف عند 29 م بينما الدمج يمتد مئات الأمتار فتظهر حافة عمودية — أُعيد خبز التضاريس بتحويل مسافة دقيق فأصبح الانحدار متدرجاً بلا أي جدار.
* **نسخ 2K حقيقية**: الأسفلت والعشب والصخر (ألبيدو + normal) بدقة 2048²، والعشب يُقرأ بثلاثة مقاييس لتفكيك التكرار.
* **أشجار حقيقية**: صور صنوبر مصوّرة من Poly Haven (CC0) موزّعة على التضاريس الحقيقية (~3000 شجرة) بعيداً عن الأسفلت والمنحدرات الصخرية.
* **سائق حقيقي متحرّك**: مجسّم بشري كامل مبني رياضياً (جذع، أكتاف، رقبة، رأس، أذرع، أيدي، أفخاذ، سيقان، حذاء — ~2900 مثلث بلا أي ملف خارجي) تحرّكه الفيزياء الحيّة: اليدان تمسكان بحافة **المقود الحقيقي في مجسم السيارة** وتدوران معه، واليد اليمنى تنتقل إلى ناقل الحركة عند كل تبديل، والقدمان تضغطان دواسة الوقود والفرامل بحسب قيم اللاعب، والجذع يميل مع التسارع والرأس يلتفت مع التوجيه. وفي كاميرا الكابينة يُخفى رأس اللاعب وجذعه فترى المقصورة والمقود ويديك ورجليك.
* **كاميرا الكابينة**: أربع كاميرات (خارجية، كابينة، غطاء المحرك، سينمائية)، وموضع عين السائق مأخوذ من موضع عجلة القيادة في مجسم كل سيارة، مع **نظر حرّ** بالسحب في وسط الشاشة في كل الكاميرات.

**الجديد في 2.0:**

* **خريطة حقيقية**: الحلبة الآن على أرض حقيقية — وادي فاسا في الدولوميت، إيطاليا (46.54788 شمالاً، 11.66800 شرقاً). التضاريس مبنية من **بيانات ارتفاع حقيقية (DEM)** لا من تلال إجرائية، ومجموع المثلثات في النسخة المصدَّرة **1,949,096 مثلث** قريباً من مليونين.
* **طريق حقيقي الميل**: منحدر الطريق مأخوذ من التضاريس (أقصى ميل 9.3%، متوسط 4.8%)، والفيزياء تقرأ نفس الملف فيقود اللاعب على نفس السطح الذي يراه (فرق أقصى 0.19 م).
* **نسخ حقيقية**: أسفلت وأعشاب وصخور وسماء HDRI من Poly Haven برخصة CC0، مع خرائط normal وإسقاط ثلاثي على المنحدرات.
* **أصوات حقيقية 100%**: أصوات محركات مسجّلة فعلياً لثلاث سيارات (Cupra León، Porsche 718 Cayman GT4، Lamborghini Huracán Performante) بأسلوب طبقتين (حمل منخفض/مرتفع) تتغير مع الدوران والخانق، وصرير إطارات مسجّل للدريفت، وصوت اصطدام مسجّل.
* **ظلال محسوبة مسبقاً** من موقع الشمس الحقيقي المقيس من السماء HDRI.

**التثبيت:** نزّل `APEX-DRIVE.apk` من صفحة Releases وثبّته على أندرويد 7 فأحدث (مع دعم OpenGL ES 3.0)، واسمح بالتثبيت من مصادر غير معروفة عند الطلب.

الترخيص: الكود MIT، المجسمات CC BY 4.0 من vinish.dev، الأصوات CC BY 3.0/CC0، النسخ والسماء CC0 من Poly Haven، والتضاريس من بيانات ارتفاع مفتوحة — التفاصيل في `THIRD-PARTY.md` والإشارات موجودة داخل اللعبة.
