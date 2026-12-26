# APEX DRIVE 🏁 — native Android racing game

A complete racing game for Android written **from scratch**: Java + **OpenGL ES 3.0**, no game engine, no WebView, no Gradle — built with a manual `aapt2 → javac → d8 → zipalign → apksigner` pipeline.

**Download:** grab `APEX-DRIVE.apk` from the [Releases](../../releases) page and install it on Android 7.0+ (API 24) with OpenGL ES 3.0.

![map](docs/map-chase.png)

---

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
| **Physics** | 4-wheel model at a fixed **600 Hz**: longitudinal/lateral slip, friction circle, load transfer, limited-slip diff, tyre relaxation length, implicit (backward-Euler) wheel solve, per-wheel ABS / TCS / ESP |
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
3. **Cut & fill** — the heightfield is graded along the corridor (flat within 9.4 m, blended back to the real terrain over an adaptive 26–420 m), then lowered 0.25 m under the asphalt to avoid z-fighting.
4. **Shading** — sun shadow ray-march + sky occlusion are baked into `heightmap.bin` (`AHM2` format: `uint16` heights in cm + `uint8` light).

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
APK ....................... 11 MB, signed with v2+v3, assets: 12 MB cars + 3.8 MB world + 1.3 MB audio
```

**Honest limitations**

* The game has never been executed on a physical phone here (the build sandbox has no `/dev/kvm`), so frame rate on a real device is unmeasured. The terrain is 1.95 M static triangles in a single pass with distance culling; on a modern phone GPU that is comfortable, on a very cheap one it may mean 30 fps instead of 60. `android:largeHeap` is enabled because the GLB cars are loaded through a hand-written parser.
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

**الجديد في 2.0:**

* **خريطة حقيقية**: الحلبة الآن على أرض حقيقية — وادي فاسا في الدولوميت، إيطاليا (46.54788 شمالاً، 11.66800 شرقاً). التضاريس مبنية من **بيانات ارتفاع حقيقية (DEM)** لا من تلال إجرائية، ومجموع المثلثات في النسخة المصدَّرة **1,949,096 مثلث** قريباً من مليونين.
* **طريق حقيقي الميل**: منحدر الطريق مأخوذ من التضاريس (أقصى ميل 9.3%، متوسط 4.8%)، والفيزياء تقرأ نفس الملف فيقود اللاعب على نفس السطح الذي يراه (فرق أقصى 0.19 م).
* **نسخ حقيقية**: أسفلت وأعشاب وصخور وسماء HDRI من Poly Haven برخصة CC0، مع خرائط normal وإسقاط ثلاثي على المنحدرات.
* **أصوات حقيقية 100%**: أصوات محركات مسجّلة فعلياً لثلاث سيارات (Cupra León، Porsche 718 Cayman GT4، Lamborghini Huracán Performante) بأسلوب طبقتين (حمل منخفض/مرتفع) تتغير مع الدوران والخانق، وصرير إطارات مسجّل للدريفت، وصوت اصطدام مسجّل.
* **ظلال محسوبة مسبقاً** من موقع الشمس الحقيقي المقيس من السماء HDRI.

**التثبيت:** نزّل `APEX-DRIVE.apk` من صفحة Releases وثبّته على أندرويد 7 فأحدث (مع دعم OpenGL ES 3.0)، واسمح بالتثبيت من مصادر غير معروفة عند الطلب.

الترخيص: الكود MIT، المجسمات CC BY 4.0 من vinish.dev، الأصوات CC BY 3.0/CC0، النسخ والسماء CC0 من Poly Haven، والتضاريس من بيانات ارتفاع مفتوحة — التفاصيل في `THIRD-PARTY.md` والإشارات موجودة داخل اللعبة.
