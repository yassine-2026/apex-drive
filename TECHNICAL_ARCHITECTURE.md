# TECHNICAL_ARCHITECTURE — APEX DRIVE 3.1

## 1) لماذا GLES 3.0 وليس Vulkan/محرك جاهز
المشروع مبني يدوياً بلا محرك. إضافة Vulkan تعني إعادة كتابة كل خط الرسم واستبعاد كل جهاز لا يدعمه، وهذا يخالف قاعدة «لا تُزل وظائف تعمل». لذلك كل التقنيات المطلوبة نُفِّذت على **GLES 3.0** أو استُبدلت ببديل يُنتج أثراً مشابهاً — وهذا موثَّق في `IMPLEMENTATION_ROADMAP.md`.

## 2) حدود العتاد المأخوذة بالحسبان
| القيد | القيمة العملية | الأثر على التصميم |
|---|---|---|
| `GL_MAX_TEXTURE_IMAGE_UNITS` | 16 (الحد الأدنى في ES 3.0) | وحدات 0..13 فقط |
| تصيير عائم | غير مضمون (`EXT_color_buffer_float`) | كل مخزن HDR له بديل RGBA8 + فحص اكتمال |
| MSAA على RGBA16F | غير مضمون | يُختبر فعلياً ويُلغى تلقائياً |
| ذاكرة GPU | مجهولة | سقف 1.8M بكسل للمخازن + مقياس تصيير |
| 3D texture / 2D array | مضمون في ES 3.0 | LUT 16³ + ظلال `sampler2DArray` |

## 3) تدفّق الإطار
```
game.update()                        [Core/Game: فيزياء 1/120s ثابت]
Renderer.draw()
 ├─ updateAtmosphere()                شمس/ساعة/طقس → SUN, SUNC, SKYC, HAZE, fogDens
 ├─ renderShadowMaps()               3 طبقات × (تضاريس + سيارات) → depth array
 ├─ drawScene()                       sky → terrain(+road) → water → veg → skids
 │                                    → cars(opaque/blend) → rain → birds
 ├─ [resolveMSAA]                    blit لونين + عمق
 └─ postProcess()                    SSAO → SSR → combine → TAA → god → adapt
                                     → bright/blur → FS_FINAL → FXAA → شاشة
```

## 4) المخازن (كلها تُعاد بناؤها عند تغيّر الحجم)
| المخزن | الصيغة | المقاس | الغرض |
|---|---|---|---|
| hdrFbo | RGBA16F + RGBA8(gbuf) + D24 | w×h | مشهد HDR + نواظم المواد |
| msaaFbo | 2 renderbuffers + عمق | w×h | MSAA4 اختياري |
| ssaoFbo/2 | RGBA8 | ½ | SSAO + تمويه |
| ssrFbo | RGBA16F/8 | ½ | انعكاسات |
| combineFbo | RGBA16F/8 | w×h | دمج AO+SSR |
| taaFbo/taaHistFbo | RGBA16F/8 | w×h | تراكم TAA |
| godFbo | RGBA16F/8 | ¼ | أشعة |
| lumFbo | RGBA8 | 64² | سطوع |
| expFbo | RGBA16F | 1×1 | تعريض متكيّف (ping-pong) |
| bloomFboA/B | RGBA16F/8 | ¼ | بلوم |
| finalFbo | RGBA8 | w×h | قبل FXAA |
| shadowFbo | D24 array | 1024²×3 | ظلال |
| lutTex | RGB8 3D | 16³ | تدريج لوني |
| cubeTex | RGBA8 cube+mips | 128² | IBL |

## 5) G-Buffer
`location 1` يحمل: `xyz = N*0.5+0.5`، و`w = (matID + (1-gloss))/5`. يستهلكه SSAO/SSR/TAA/DOF.

## 6) الوحدات النسيجية المحجوزة
`8 = ظلال (2D array)` · `9 = IBL (cube)` · `10 = سماء` · `11 = عمق` · `12 = G-buffer` · `13 = LUT (3D)`

## 7) تفاصيل السطح «بملايين المثلثات» (بديل المسح الليزري)
`tools/hiscan.py`:
1. قراءة GLB (مواضع/نواظم/UV/فهارس) لكل قطعة.
2. `subdiv_exact`: تقسيم midpoint متكرّر **×16** (112k → 1,795,328 مثلث للسيارة).
3. تنعيم حقلي للنواظم (Laplacian على النواظم، 10 تكرارات).
4. التفاصيل = `N − N_smooth` (كائن-فضاء) + تجويف = `dot(N, N_smooth)`.
5. خَبز في UV بدقة 2048² (نواظم) و1024² (تجاويف) مع ملء فراغات وتنعيم خفيف.
6. الشيدر `FS_CAR` يضيف `uNrmM * (tex*2-1) * 7` إلى الناظم، ويُظلم الانتشار في التجاويف.

**النتيجة المقيسة:** 330,833 → **5,293,328 مثلث** مصدر (×16 لكل سيارة) مخبوزة في 6 ملفات بحجم 5.4 MB — بتكلفة بكسلات فقط على الجهاز.

## 8) أنماط الفشل والبدائل
| الفشل | البديل التلقائي |
|---|---|
| شيدر لا يُترجم | تسجيل + برنامج = 0 + تعطيل المرحلة |
| مخزن غير مكتمل | إعادة بناء بصيغة RGBA8، ثم رسم مباشر |
| MSAA مرفوض | تصيير عادي + FXAA |
| استثناء غير متوقع | شاشة خطأ + `crash.txt` (لا إغلاق) |
