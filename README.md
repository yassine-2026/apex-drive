# APEX DRIVE 🏁 — native Android racing game

A complete racing game for Android written **from scratch**: Java + **OpenGL ES 3.0**, no game engine, no WebView, no Gradle — built with a manual `aapt2 → javac → d8 → zipalign → apksigner` pipeline.

**Download:** grab `APEX-DRIVE.apk` from the [Releases](../../releases) page (or from the repo root) and install it on Android 7.0+ (API 24) with OpenGL ES 3.0.

![game scene](docs/game-scene.png)

---

## What's inside

| | |
|---|---|
| **Physics** | 4-wheel model at a fixed **600 Hz**: longitudinal/lateral slip, friction circle, load transfer, limited-slip diff, tyre relaxation length, implicit (backward-Euler) wheel solve, per-wheel ABS / TCS / ESP |
| **Cars** | 3 real **glTF 2.0** models, ~110k triangles each, 59–60 PBR materials, 17–19 textures, full interiors, separate wheel nodes |
| **Track** | procedural 4.55 km circuit, 2274 samples every 2 m, 56 m minimum radius, 16.5 m elevation change, barriers, grandstands, start gantry, checkered line |
| **AI** | 5 opponents: curvature-based speed planning, overtaking, recovery — 114–119 s laps, 0 s off-asphalt |
| **Modes** | Race (6 cars), Time Trial, Drift (with score multiplier) |
| **HUD** | full Arabic UI: speed, gear, RPM bar, minimap, lap/position, split deltas, ABS/TCS/ESP badges |
| **Audio** | procedural engine note (AudioTrack), tyre squeal, wind, impacts — no audio files |
| **Controls** | drag steering wheel (analog), throttle / brake / handbrake, multi-touch |

| HATCH R (Golf-8R class) | COUPE RS | SUPER GT |
|---|---|---|
| ![](docs/car-front34.png) | ![](docs/model-rear-engine-sports-coupe.png) | ![](docs/model-mid-engine-supercar.png) |

---

## Rendering

* Custom **glTF 2.0 / GLB loader** written by hand in Java (`Gltf.java`): own JSON parser, accessors (float/uint16/uint32 with byteStride), node hierarchy with quaternion rotation, PBR materials, embedded JPEG/PNG textures.
* **PBR shader**: metallic-roughness + Fresnel + procedural sky reflection on paint, roughness-driven specular, correct glass (BLEND) pass ordering.
* Wheels are driven by the model's own nodes → they **steer and spin** with the simulation.
* Golden-hour sky with sun disc + glow, distance fog, low-poly terrain ribbons that follow the track, distant mountains, skid marks, tyre smoke, shadows.
* LOD: full model within 95 m, cheap procedural mesh beyond.

The screenshots above are **the real game geometry and shaders** exported from the APK source (`test/MeshDump.java`, `test/ModelDump.java`) and rendered on a real GLES 3.0 driver — not artwork from the web.

---

## Verified numbers (same code as the APK, run on the JVM)

```
0-100 km/h ................ 6.07 s        0-200 km/h ....... 22.2 s     Vmax 204 km/h
100-0 braking ............. 31.8 m (1.28 g, ABS on)
peak lateral grip ......... 1.10 g / 1.10 g / 1.15 g
barrier test .............. max offset 10.05 m (barrier at 11.0) — no clipping
AI lap times .............. 114–119 s, 0.0 s off-asphalt
game-loop test ............ 24/24 checks pass (menu → countdown → race → results →
                            pause/resume → menu → drift → time trial → cameras)
glTF loader ............... 112,208 / 109,811 / 108,814 triangles, 17/17 and 19/19
                            textures decoded, load time 60–70 ms per model
APK ....................... 6.6 MB, signed with v2+v3, contains the 3 models (11.5 MB)
```

**Honest limitations:** this was never run on a physical phone or emulator here (the build environment has no `/dev/kvm`); the physics, game loop, glTF loader and shaders were verified headless and the geometry was rendered on a real GPU driver, but the Canvas HUD has not been seen on a device yet. The car models are original designs by vinish.dev (CC BY 4.0), not licensed replicas of Volkswagen/Porsche.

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
java -cp build/classes com.apex.drive.PhysicsTest   # physics
java -cp build/classes com.apex.drive.LogicTest     # whole game loop
java -cp build/classes com.apex.drive.GltfTest      # glTF loader + software render
```

---

## Repository layout

```
app/src/com/apex/drive/
    Core.java         physics, track, AI  (pure Java, no Android)
    Game.java         game state: laps, results, camera, smoke, skid marks
    Renderer.java     OpenGL ES 3.0: world, cars, PBR shader, LOD
    Gltf.java         glTF 2.0 / GLB loader (hand-written)
    HudView.java      Arabic Canvas HUD + multi-touch controls
    AudioEngine.java  procedural engine audio (AudioTrack)
    MainActivity.java GLSurfaceView + HUD + lifecycle
app/assets/cars/*.glb three car models (CC BY 4.0, see THIRD-PARTY.md)
app/res/, app/AndroidManifest.xml
build.sh              manual build chain
test/                 JVM tests + mesh/model dumpers
docs/                 verification renders
```

## License

Code: **MIT** (see `LICENSE`). 3D models: **CC BY 4.0** by [vinish.dev](https://vinish.dev/free-3d-models/realistic-cars) — see `THIRD-PARTY.md`. The credit also appears in the app menu, as the license requires.

---

## بالعربية

لعبة سباق أندرويد أصلية مكتوبة بالكامل من الصفر: Java + OpenGL ES 3.0، بدون محرك ألعاب وبدون WebView وبدون Gradle.
فيزياء رباعي عجلات بمعدل 600 هرتز، ثلاثة مجسمات سيارات glTF واقعية (~110 آلاف مثلث لكل واحدة مع مقصورة كاملة وزجاج ومواد PBR)، حلبة إجرائية 4.55 كم، خمسة منافسين ذكاء اصطناعي، وثلاثة أنماط لعب، وواجهة عربية كاملة، وصوت محرك مُصنَّع رقمياً.

**التثبيت:** نزّل `APEX-DRIVE.apk` من صفحة Releases وثبّته على أندرويد 7 فأحدث (مع دعم OpenGL ES 3.0)، واسمح بالتثبيت من مصادر غير معروفة عند الطلب.

الترخيص: الكود MIT، والمجسمات CC BY 4.0 من vinish.dev (الإشارة مطلوبة وموجودة داخل اللعبة).
