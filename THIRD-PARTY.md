# Third-party assets

## 3D car models (CC BY 4.0)

The three car models in `app/assets/cars/` are made by **vinish.dev** and licensed
under Creative Commons Attribution 4.0 International (CC BY 4.0).

| File | Source title | Triangles |
|---|---|---|
| `hot-hatchback.glb` | "Hot Hatchback" | 112,208 |
| `rear-engine-sports-coupe.glb` | "Rear-Engine Sports Coupe" | 109,811 |
| `mid-engine-supercar.glb` | "Mid-Engine Supercar" | 108,814 |

Source: https://vinish.dev/free-3d-models/realistic-cars
License: https://creativecommons.org/licenses/by/4.0/

Attribution (as required by the license):

> "Hot Hatchback", "Rear-Engine Sports Coupe", "Mid-Engine Supercar"
> by vinish.dev (https://vinish.dev/free-3d-models/), CC BY 4.0

The same credit is shown inside the app's main menu.

## Engine sound recordings (CC BY 3.0)

The engine audio in `app/assets/audio/` is processed (trimmed to seamless loops,
loudness-flattened, high-passed) from real recordings published on Wikimedia
Commons. No synthesis is used for the engine, tyre or crash sounds.

| File | Source recording | Author | License |
|---|---|---|---|
| `hatch_lo.pcm`, `hatch_hi.pcm` | "Cupra León - engine and exhaust sound" | Calvin MotorSport (YouTube) | CC BY 3.0 |
| `coupe_lo.pcm`, `coupe_hi.pcm` | "Porsche 718 Cayman GT4 - engine and exhaust sound" | Automotion Media (YouTube) | CC BY 3.0 |
| `super_lo.pcm`, `super_hi.pcm` | "Lamborghini Huracan Performante - engine and exhaust sound" | FiExhaust (YouTube) | CC BY 3.0 |

Source: https://commons.wikimedia.org/wiki/Category:Sounds_of_automobiles
License: https://creativecommons.org/licenses/by/3.0/

## Tyre / crash sound (CC BY 3.0 · CC0)

| File | Source | Author | License |
|---|---|---|---|
| `drift.pcm` | "Car Tire Squeal Skid Loop" (tires_squal_loop.wav) | audible-edge (Tom Haigh), submitted by qubodup | CC BY 3.0 |
| `crash.pcm` | "Crash / Collision" (qubodup-crash.ogg) | qubodup | CC0 |

Source: https://opengameart.org/content/car-tire-squeal-skid-loop ·
https://opengameart.org/content/crash-collision

## Terrain, textures and sky

| Asset | Source | License |
|---|---|---|
| Elevation data (`heightmap.bin`, `heightmap_far.bin`) | Mapzen Terrarium tiles via AWS Open Data (`elevation-tiles-prod`), derived from SRTM/ASTER/NED | Open / public domain data |
| `ground_albedo.jpg`, `ground_normal.jpg` | Poly Haven — **aerial_grass_rock** | CC0 |
| `rock_albedo.jpg`, `rock_normal.jpg` | Poly Haven — **rocky_terrain_02** | CC0 |
| `road_albedo.jpg`, `road_normal.jpg` | Poly Haven — **asphalt_04** (lane markings baked on top) | CC0 |
| `sky.jpg` | Poly Haven HDRI — **alps_field** (tonemapped 2048×1024) | CC0 |

Location of the real terrain: **46.54788 N, 11.66800 E** — Val di Fassa, Dolomites, Italy.
Source pages: https://polyhaven.com/a/aerial_grass_rock · https://polyhaven.com/a/asphalt_04 ·
https://polyhaven.com/a/rocky_terrain_02 · https://polyhaven.com/a/alps_field ·
https://registry.opendata.aws/terrain-tiles/

The in-game credit line lists vinish.dev, Wikimedia Commons and Poly Haven.

---

## 2.1 additions — vegetation

| Asset | Source | Licence | Use |
|---|---|---|---|
| `pine_tree_01` — twig diffuse + alpha (1K) | [Poly Haven](https://polyhaven.com/a/pine_tree_01) | **CC0** | the photographed pine shoot is extracted (diffuse × alpha → RGBA) into `world/tex/tree_pine.png` and used as an alpha-tested vegetation sprite for the ~3 000 trees; `bark_diff` is shipped as `tree_bark.jpg` |

The in-car driver (`Driver.java`) is **generated geometry written for this project** — no third-party mesh, texture or animation data is used for it.

Nothing else was added in 2.1: the 2K road/ground/rock maps are re-exports of the same CC0 Poly Haven assets already listed above, at a higher resolution.
