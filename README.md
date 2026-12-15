<a id="top"></a>

<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/lajur-logo-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/lajur-logo-light.svg">
  <img src="docs/assets/lajur-favicon.svg" alt="Lajur logo" width="88" height="88">
</picture>

<h1>Lajur</h1>

<p>
  <strong>Calm 3D ADAS on a 32-bit Android head unit.</strong><br>
  YOLOv8n object detection, Indonesian 3D OpenStreetMap roads, live TomTom traffic, 5 GB MP4 loop dashcam, and offline license plate OCR.
</p>

<p>
  <strong>English</strong> · <a href="README.id.md">Bahasa Indonesia</a> · <a href="https://malikabdl.github.io/Lajur/">Landing Page</a> · <a href="docs/brand-guidelines.md">Brand</a>
</p>

<p>
  <a href="#-features">Features</a> ·
  <a href="#-demo">Demo</a> ·
  <a href="#-quick-start">Quick start</a> ·
  <a href="#%EF%B8%8F-architecture">Architecture</a> ·
  <a href="#%EF%B8%8F-roadmap">Roadmap</a> ·
  <a href="#-faq">FAQ</a>
</p>

![Version](https://img.shields.io/badge/version-1.21.0-9aa8ff?style=flat-square&labelColor=141824)
![Android](https://img.shields.io/badge/Android-12-3ddc84?style=flat-square&logo=android&logoColor=white&labelColor=141824)
![ABI](https://img.shields.io/badge/ABI-armeabi--v7a-ebbf86?style=flat-square&labelColor=141824)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?style=flat-square&logo=kotlin&logoColor=white&labelColor=141824)
![OpenGL ES](https://img.shields.io/badge/OpenGL%20ES-3.0-5586a4?style=flat-square&logo=opengl&logoColor=white&labelColor=141824)
![TFLite](https://img.shields.io/badge/YOLOv8n-INT8%20GPU-ff6f00?style=flat-square&logo=tensorflow&logoColor=white&labelColor=141824)
![Tests](https://img.shields.io/badge/unit%20tests-417%20passing-3ddc84?style=flat-square&labelColor=141824)
![License](https://img.shields.io/badge/license-AGPL--3.0-2563eb?style=flat-square&labelColor=141824)

</div>

<br>

<div align="center">
  <img src="docs/readme/demo.gif" alt="Lajur demo: navigation, collision and lane warnings, speed limit, rain, storm, fog, card mode" width="800">
  <br><sub>PC preview renders at the head unit's 2000×1200 resolution — not device recordings.</sub>
</div>

## 🧭 Start here

| You have | Go to |
|---|---|
| **An AI coding agent** (Claude Code, Codex, Gemini CLI, Cursor…) and an Android head unit | [Set up with an AI agent](#-set-up-with-an-ai-agent): paste [`PROMPT.md`](PROMPT.md). The agent checks your head unit and dashcam, picks a tier and installs Lajur, asking before every change. |
| **A Topway TS10s + F-Vision dashcam**, no agent | [By hand](#by-hand), then [Live camera & ADAS](#live-camera--adas-f-vision-compatible-dashcams). |
| **Another head unit or dashcam** | Check [Supported devices](#supported-devices), run `python -I scripts/probe.py`, and send a [device report](https://github.com/malikabdl/Lajur/issues/new?template=device_report.yml). |
| **Just curious** | The [demo](#-demo) below. |

## 📑 Contents

- [Start here](#-start-here)
- [Why Lajur?](#-why-lajur)
- [Features](#-features)
- [Demo](#-demo)
- [Hardware](#-hardware)
- [Quick start](#-quick-start)
- [Architecture](#%EF%B8%8F-architecture)
- [Tooling](#-tooling)
- [Privacy](#-privacy)
- [Roadmap](#%EF%B8%8F-roadmap)
- [FAQ](#-faq)
- [Credits](#-credits)
- [License](#-license)

## 💡 Why Lajur?

Aftermarket Android head units are everywhere in Indonesia, and many ship with a USB dashcam that comes with an
**ADAS license** — yet the stock app only draws a few lines over the camera feed. Lajur (*Indonesian for "lane"*)
takes that same camera and builds a full **3D picture of the road**: who is ahead, how fast you're closing in,
where your lane is, where you're going, and what the weather is doing — all on-device, tuned for a modest 32-bit chip.

## ✨ Features

| | | |
|:---:|---|---|
| 🚗 | **3D road view** | Smooth Mazda 2 ego mesh (`v1.19.1`: `≤ 38°` crease normals + per-pixel clearcoat, reflective glass & metallic rims at `< 0.2 ms`) + all 8 road object classes with contact shadows, distance LOD, and **front-facing oncoming vehicles with headlights on**. |
| 🛣️ | **Full OSM Indonesia roads** | **1–12 multi-lane** roads (`lanes:forward`/`backward`, `width`, `lane_markings`), **flyover/underpass `layer` separation** (*Jersey barriers*, rhythmic PJU streetlights & drop shadow), **`surface` shading** (concrete tolls, asphalt, paving, unpaved), **Busway/BRT** (`highway=busway` & `bus:lanes`), **`turn:lanes`** arrows, **green cycleways**, **Indonesian sidewalks** (black-white painted kerbs & yellow guiding blocks), **ZoSS red school zone carpets**, **3D ETLE cameras**, **blue toll Rest Area signs**, **yellow hazard signs**, **`maxheight` portals**, **river/arch bridges**, **LED-lit tunnels** (instant 0 ms headlights), railway crossings, toll gates, & exit signs. |
| 🧭 | **Camera-assisted lane tracking** | Tracks which lane you're in (`1 / 2 / 3 / …`) by combining ADAS lane crossings (LDW) with GPS fallback, roundabout lock, and skipping busway lanes as default. |
| 🎯 | **On-device detection** | YOLOv8n INT8 on the Mali-G52 GPU, Kalman tracking, distance and relative speed from one camera. |
| 📐 | **Visual calibration** | Live dashcam picture in Settings with horizon and 5–30 m lines from the values you edit. Measure an object with a tape and Lajur fits the FOV and horizon for you. |
| ⚠️ | **Zero-overlap HMI & warnings** | FCW and LDW with spoken alerts, red/orange screen edges, and a `"REM!"` banner that auto-dims `NavCard` so critical alerts never collide. Car-grade `≥ 52 dp` touch targets, LHT U-turn arrow, and distance-aware `ExitTag`. |
| 🗺️ | **Navigation & Live Traffic (BYOK)** | Address search, routing, turn cards with `"then …"`, voice guidance, **bottom ETA/arrival card & white-halo ego arrow**; optional **TomTom live traffic API key** (free 2,500 req/day, no CC) colors 2D & 3D routes by congestion (**blue / amber / red / dark-red**) with 5-min ETA refresh & automatic **OSRM fallback**; can mirror Google Maps / Waze. |
| 🚦 | **Smart co-driver** | OSM speed limits, `"the car ahead has moved off"`, traffic lights (`"it's green"`, long red), speed cameras, toll gates, railway crossings, rest areas, **steep inclines (`≥ 8%`)**, **rough roads (`smoothness`)**, **roundabouts**, **school zones (active Mon–Sat 06:00–16:00)**, **hazard zones** (sharp curve / flood / landslide), and **`maxheight` clearance alerts** (`Off / 2.2 / 2.8 / 3.5 m`). |
| 🌧️ | **Live weather & lights** | Rain, drizzle, fog, overcast, thunderstorms (sky-only non-glare lightning `≤ 12%`, Mali-G52 FP16-safe shader), and snow; headlights auto-enable at night/tunnels with a **`+15%` boost on unlit (`lit=no`) roads**. |
| 🌓 | **Day / night** | Theme and ego body paint adapt smoothly to the real sun position (soft non-glare night paint). |
| 🪟 | **Card & widget** | Lives in the head unit's home-screen map card (`719×465 dp`), plus a 4×2 widget. |
| 🌡️ | **Thermal-aware** | Frame rate, detection rate, and decorative 3D layers (sidewalks, cycleways, `turn:lanes`) scale down automatically as the unit heats up (`lowPoly`). |
| 🎞️ | **5 GB MP4 Dashcam, Gallery & Plate OCR** | Hardware H.264 720p **1-minute loop MP4 recorder** (default 5 GB / ~4.5 h, configurable 1–10 GB, auto-pauses `> 65 °C`), **Auto Night Boost** shadow-lift LUT for dark roads, auto-MP4 incident clips, **in-app MP4 Video Gallery & Player**, and **1-tap offline Indonesian license plate reader** (Google ML Kit bundled + TNKB auto-corrector). |

<p align="right"><a href="#top">back to top ↑</a></p>

## 🎬 Demo

<table>
<tr>
<td width="50%"><img src="docs/preview/v119_carto_tomtom_combined.png" alt="CARTO Voyager & Dark Matter with TomTom Live Traffic"><br><sub><b>CARTO @2x + TomTom Live Traffic (v1.19)</b> — Day Voyager & Night Dark Matter tiles overlaid with real-time congestion segments & delay ETA</sub></td>
<td width="50%"><img src="docs/preview/v119_ego_smooth_vs_old.png" alt="Smooth Mazda 2 3D ego mesh comparison"><br><sub><b>Smooth 3D Mazda 2 (v1.19.1)</b> — crease-angle normal smoothing (≤ 38°) + per-pixel clearcoat & reflective glass without 4× MSAA overhead</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/preview/v117_katalog_8_kelas.png" alt="All 8 3D road object classes v1.17.0"><br><sub><b>All 8 3D road classes + ego Mazda 2</b> — pedestrian, car, box truck, bus, cyan motorbike, mint bicycle, PM 49/2014 APILL & rounded STOP sign</sub></td>
<td width="50%"><img src="docs/preview/v117_ui_hud_nav_siang.png" alt="Active navigation HUD v1.17.0"><br><sub><b>Active navigation HUD</b> — LHT U-turn arrow, ≥ 52 dp buttons, distance <code>ExitTag</code>, <code>LeadTag</code>, & bottom <code>QuickDestCard</code></sub></td>
</tr>
<tr>
<td><img src="docs/preview/v117_arteri_jakarta_siang.png" alt="Indonesian urban arterial day"><br><sub><b>Indonesian urban arterial (day)</b> — Busway terracotta lane, <code>turn:lanes</code> arrows, green cycleway & concrete sidewalk</sub></td>
<td><img src="docs/preview/v117_arteri_jakarta_malam.png" alt="Indonesian urban arterial night"><br><sub><b>Indonesian urban arterial (night)</b> — unlit (<code>lit=no</code>) +15% headlight boost & soft non-glare ego paint</sub></td>
</tr>
<tr>
<td><img src="docs/preview/v113_oncoming_sheet.png" alt="Oncoming front-facing vehicles"><br><sub><b>Two-way oncoming vehicles</b> — 2-lane & 4+ lane LHT roads render oncoming traffic front-facing with headlights on</sub></td>
<td><img src="docs/preview/v113_multilane_sheet.png" alt="Multi-lane OSM tracking"><br><sub><b>1–12 multi-lane OSM & lane tracking</b> — camera-assisted lane position (lane 1 / 2 / 3) with GPS fallback</sub></td>
</tr>
<tr>
<td><img src="docs/preview/v112_nav_fcw_malam.png" alt="Critical FCW night zero overlap"><br><sub><b>Critical collision warning (night)</b> — <code>NavCard</code> auto-dims so <code>REM!</code> never overlaps navigation</sub></td>
<td><img src="docs/preview/v117_flyover_beton.png" alt="Concrete flyover layer separation"><br><sub><b>Concrete flyover (<code>layer=1</code>)</b> — 3-bucket layer rendering keeps lower roads from bleeding through</sub></td>
</tr>
<tr>
<td><img src="docs/preview/v117_polisi_tidur_3d.png" alt="3D speed bumps"><br><sub><b>3D speed bumps</b> — yellow-striped asphalt bumps rendered from OSM <code>traffic_calming</code></sub></td>
<td><img src="docs/preview/v110_kalibrasi.png" alt="Calibration preview"><br><sub><b>Visual camera calibration</b> — live horizon & 5–30 m lines; fits FOV & pitch from tape measurements</sub></td>
</tr>
</table>

<details>
<summary><b>More screenshots</b> (v1.17 Settings, tunnel, bridge, railway, toll gate, weather, card mode, OBD)</summary>
<br>

| | |
|---|---|
| <img src="docs/preview/preview_zona_sekolah_zoss.png" alt="ZoSS school zone"> | <img src="docs/preview/v118_semua_gap_sheet.png" alt="ETLE, Rest Area, Hazard, maxheight"> |
| **ZoSS School Zone (`v1.18`)** — red carpet, yellow sign & active badge | **ETLE, Rest Area, Hazard & `maxheight` (`v1.18`)** — 4 new 3D landmarks |
| <img src="docs/preview/v118_jembatan_perbandingan.png" alt="Concrete vs river arch bridge"> | <img src="docs/preview/v118_terowongan_perbandingan.png" alt="Tunnel portal and LED interior"> |
| **Bridges (`v1.18`)** — concrete vs river steel-arch (`cellv6`) | **Tunnels (`v1.18`)** — portal facade, LEDs & instant 0 ms headlights |
| <img src="docs/preview/v118_flyover_trotoar.png" alt="Flyover PJU and Indonesian sidewalk"> | <img src="docs/preview/v118_fase4_sheet.png" alt="HMI ETA card and Assistant presets"> |
| **Flyover PJU & Indonesian Sidewalk (`v1.18`)** — Jersey barrier & painted kerb | **HMI Upgrade (`v1.18`)** — Map ETA card, halo ego arrow & Assistant presets |
| <img src="docs/preview/v117_ui_pengaturan_asisten.png" alt="Assistant settings v1.17.0"> | <img src="docs/preview/v112_terowongan_dalam.png" alt="3D tunnel with portals"> |
| Settings — Assistant v1.17.0 (incline, rough road, school, hazard, `maxheight`) | 3D tunnel — 2.6 m walls + periodic overhead portal beams |
| <img src="docs/preview/v112_kereta_siang.png" alt="3D railway crossing"> | <img src="docs/preview/v112_jembatan_siang.png" alt="3D bridge"> |
| 3D railway crossing — steel rails, sleepers & red-white gates | 3D bridge with side guardrails |
| <img src="docs/preview/v112_exit_tol_siang.png" alt="Toll exit sign"> | <img src="docs/preview/v110_tol_siang.png" alt="Toll gate day"> |
| 3D toll exit sign + HUD `ExitTag` | 3D toll gate ahead (day) |
| <img src="docs/preview/v110_tol_malam.png" alt="Toll gate night"> | <img src="docs/preview/v17_cuaca_semua.png" alt="All weather"> |
| 3D toll gate at night | All live weather effects |
| <img src="docs/preview/v13_card_night.png" alt="Card mode"> | <img src="docs/preview/v19_settings_obd_night.png" alt="OBD settings"> |
| Home-screen card mode | OBD-II engine data in Settings |
| <img src="docs/preview/v19_speed_camera_rain.png" alt="Speed camera"> | <img src="docs/preview/v11_widget.png" alt="Widget"> |
| Speed camera ahead, in the rain | Home-screen 4×2 widget |

Full gallery: [`docs/preview/galeri_ui.html`](docs/preview/galeri_ui.html) (open in a browser).

</details>

## 🔧 Hardware

| Part | Used here |
|---|---|
| Head unit | Topway TS10s · Unisoc UIS7862 · Android 12 · 2000×1200 · **32-bit only** |
| Camera | F-Vision USB dashcam, 1280×720, with its own ADAS license |
| Optional | ELM327 Bluetooth OBD-II adapter for precise speed |

### Supported devices

Lajur needs Android 8.0+ that can run 32-bit ARM apps (`armeabi-v7a`). What works depends on the camera:

| Tier | You need | You get |
|---|---|---|
| **0 · try it** | Any compatible head unit or phone | DEMO, session replay, 3D view, navigation, weather |
| **1 · camera** | A generic USB or phone camera | *Not yet — on the [roadmap](#%EF%B8%8F-roadmap)* |
| **2 · full** | F-Vision USB dashcam, its vendor files and its own ADAS license | Live camera, lane & collision warnings, YOLO, everything |

Head units people have run Lajur on (from [`devices/`](devices/)):

<!-- devices:start -->
| Head unit | Android · SoC | Dashcam | Tier | Status | Tested |
|---|---|---|---|---|---|
| [Topway TS10s](devices/topway-ts10s/) | 12 · Unisoc UIS7862 | F-Vision USB (1902:3241) | 2 · full | ✅ works | 1.2.1 · 2026-12-06 |
<!-- devices:end -->

Tried it on something else? Send a [device report](https://github.com/malikabdl/Lajur/issues/new?template=device_report.yml) — it adds a row here.

## 🚀 Quick start

### 🤖 Set up with an AI agent

Clone this repo, open your coding agent (one that can run shell commands) in it on a computer that reaches the head
unit over ADB, and paste the prompt from [`PROMPT.md`](PROMPT.md) with your head unit and dashcam filled in. The agent:

1. connects over ADB and runs the read-only check [`scripts/probe.py`](scripts/probe.py);
2. backs up the package list and settings, and writes a restore list for anything it changes;
3. picks the tier your hardware supports, and for an F-Vision dashcam pulls the vendor files from **your own**
   head unit (`setup_vendor.py --from-device`);
4. builds, installs and verifies Lajur with screenshots and logs, then closes ADB again.

It asks before anything that changes the head unit. Your ADAS license is copied from the head unit's own dashcam app
by a script that never shows it — not to you, not to the agent.

> [!WARNING]
> Do all of this with the car **parked**.

### By hand

```powershell
# 1. Toolchain: JDK 17, Android SDK, NDK
powershell -ExecutionPolicy Bypass -File scripts\setup_toolchain.ps1

# 2. YOLO model (.tflite files are not stored in Git)
python scripts\export_yolo.py --sizes 416

# 3. Test + build — runs in DEMO / replay mode without the vendor files below
.\gradlew.bat testDebugUnitTest assembleDebug

# 4. Install over wireless ADB
powershell -File scripts\install.ps1 -Device 192.168.1.10:44867
```

### Live camera & ADAS (F-Vision-compatible dashcams)

The F-Vision / adasplus native libraries and models are **not included** — they belong to their owners. Lajur takes
them, and your dashcam's ADAS license, from the dashcam app already on **your** head unit. That app is F-Vision on the
reference device; other head units ship their own app, so first find its package: open it on the head unit and run
`python -I scripts/probe.py` (it shows `foreground_app`).

```powershell
python -I scripts\setup_vendor.py --from-device --package <dashcam app> --dry-run   # does it carry usable files?
python -I scripts\setup_vendor.py --from-device --package <dashcam app>             # install them
python -I scripts\license_from_device.py --package <dashcam app> --launch           # license -> license.properties, shows nothing
```

`setup_vendor.py` can also read an APK, zip or folder you already have (`--source <path>`). It checks every file's
SHA-256 against the tested versions; without them the app shows "Pustaka F-Vision tidak terpasang" and runs in DEMO /
replay mode. `license_from_device.py` works because the ADAS SDK logs the license once ADAS is activated in the dashcam
app; if yours does not, fill `license.properties` in from `license.properties.example` yourself. The license belongs to
your dashcam: never share it.

> [!NOTE]
> A dashcam app other than F-Vision works only if it carries the same libraries (all five files "cocok") and the dashcam
> uses USB ID `1902:3241` or `1902:3333`. Anything else needs a code change — please send a device report.

> [!TIP]
> Force-stop the dashcam app first — two apps reading the dashcam at once stall the camera.

<details>
<summary><b>Expected log on first start</b></summary>

```
AdasEngine  : verifyResult = 1
AdasPipeline: ADAS init=true state=READY
AdasPipeline: YOLO init=true backend=GPU
BirdEyeRenderer: Renderer siap: Mali-G52 ...
CustomAdas  : STATS render=20.0 pipe=15.0 ...
```

Full device test steps: [`docs/STATUS.md`](docs/STATUS.md).
</details>

<p align="right"><a href="#top">back to top ↑</a></p>

## 🏗️ Architecture

```mermaid
flowchart LR
    CAM[F-Vision dashcam<br/>USB · I420 1280×720] --> RB[(Ring buffer<br/>3 slots · zero-alloc)]
    RB --> ADAS[libAdasLib<br/>lanes + FCW]
    RB --> YOLO[YOLOv8n INT8<br/>GPU delegate]
    ADAS --> FUS[PerceptionFusion<br/>homography + Kalman]
    YOLO --> FUS
    GPS[GPS / OBD-II] --> FUS
    FUS --> WS{{WorldState<br/>immutable}}
    WS --> R3D[BirdEyeRenderer<br/>OpenGL ES 3.0]
    WS --> HUD[Compose HUD]
    WS --> AST[AssistCenter<br/>voice · limits · incidents]
    NET[OSM · OSRM · Open-Meteo] --> R3D
    NET --> HUD
```

<details>
<summary><b>Package map</b></summary>

| Package | Responsibility |
|---|---|
| `camera/` | Frame sources (dashcam ENDPOINT/NOR, session replay), ring buffer |
| `adas/` | JNI wrapper for libAdasLib, local license provisioning |
| `yolo/` | TFLite engine, NEON preprocessing, adaptive scheduler |
| `fusion/` | Ground projection, Kalman tracking, automatic horizon |
| `render/` | 3D renderer, GLSL shaders, object shapes, palettes |
| `ui/` | HUD, map panel, turn cards, Settings |
| `nav/` | Geocoding, routing, map matching, voice |
| `assist/` | Speed limits, lead-car departure, rest, trips, headlights |
| `weather/` | Open-Meteo → screen effects |
| `map/` | Roads + speed limits from Overpass (cached) |

</details>

**Design rules:** 32-bit only · zero allocation in the frame and draw paths · immutable `WorldState` between
perception and rendering. Contracts and per-version engineering notes live in [`AGENTS.md`](AGENTS.md) (Indonesian).

## 🧰 Tooling

| Script | What it does |
|---|---|
| `install` · `logcat_jni` · `benchmark` · `thermal_monitor` (`.ps1` / `.sh`) | Install, watch logs, measure FPS/CPU, log temperature |
| `export_yolo.py` · `compare_models.py` | Export YOLOv8 → TFLite INT8, A/B models (P/R/F1, latency) |
| `autolabel.py` · `dataset_report.py` · `finetune_yolo.py` · `colab_finetune.ipynb` | Indonesian road dataset → fine-tuning |
| `session_view.py` | Recorded session → annotated MP4 |
| `verify_jni_contract.py` | Check JNI signatures against the native libraries |
| `probe.py` · `setup_vendor.py` · `license_from_device.py` | Read-only device check and support tier · install vendor files from your device or APK · copy the ADAS license from the stock app without showing it |
| `gen_device_table.py` | Rebuild the supported-devices tables from `devices/*/device.json` |
| `offline_map/OfflineMapBuilder.java` | OSM extract (`.osm.pbf` + `.poly`, e.g. Geofabrik Java) → offline road map `.ljmap`; copy it to `/sdcard/CustomAdas/maps/` and roads inside that area are never requested online. Java and the other Indonesian island groups can also be downloaded in the app (Settings → Map & navigation → Offline road map) |
| `offline_map/publish_maps.py` | `.ljmap` → `catalog.json` (size, SHA-256, data date) + upload to the `maps` release the app downloads from; `.github/workflows/offline-maps.yml` rebuilds every region in `offline_map/regions.json` (all Indonesian island groups) from Geofabrik every 3 months; other countries on request via an *Offline map request* issue |

## 🔒 Privacy

Camera frames never leave the head unit. The only outbound requests:

| Service | Sends | When | Off switch |
|---|---|---|---|
| OSM map tiles, or CARTO tiles if you enter your own key · Overpass (roads; overpass-api.de, falling back to overpass.openstreetmap.fr / overpass.private.coffee / overpass.kumi.systems if it fails) | Map area around the car | Fetching maps | Settings → OSM map |
| Nominatim / OSRM | Search text, start, destination | Searching / routing | Don't navigate |
| Open-Meteo | Coordinates rounded to ±11 km | ≤ every 10 min | Settings → Internet weather |
| GitHub Releases (offline road map) | Your IP address and the region you pick, no position | Only when you tap Show regions / Download | Don't download |

Roads inside an offline map (`/sdcard/CustomAdas/maps/*.ljmap`) are read from the file and never requested from Overpass. No accounts, generic User-Agent. Trips, incidents, and recordings are stored on the device only.

<p align="right"><a href="#top">back to top ↑</a></p>

## 🗺️ Roadmap

- [x] 3D bird's-eye view, YOLO + Kalman fusion, FCW / LDW
- [x] Navigation with OSM, Google Maps / Waze mirroring
- [x] Smart co-driver: speed limits, lead-car departure, rest, incidents, trips
- [x] Modern UI, home-screen card & widget
- [x] Rounded 3D models, weather effects, automatic headlights
- [x] Traffic lights ("the light is green"), OSM speed cameras, OBD engine data (temperature, RPM, battery, fault codes)
- [x] Agent-guided setup ([`PROMPT.md`](PROMPT.md)), device probe and device list
- [x] Toll gates from OSM, camera calibration with a live dashcam preview
- [x] External HMI/3D/Mali-G52 audit hardening (`v1.12`): zero-overlap FCW/NavCard, `≥ 52 dp` touch targets, FP16-safe weather shader, Z-layer separation, contact shadows, PM 49/2014 traffic lights & LHT U-turn icon
- [x] Multi-lane OSM roads (1–12 lanes, `lanes:forward`/`backward`, `width`), camera-assisted lane tracking, & front-facing oncoming vehicles with headlights (`v1.13`)
- [x] Full Indonesian OSM road variables across 4 phases (`v1.14–v1.17`): flyover/underpass `layer`, concrete/asphalt/paving/unpaved `surface`, 3D speed bumps, Busway/BRT lanes, `turn:lanes` arrows, cycleways & sidewalks, `lit` night boost, roundabout lock, rough road & steep incline alerts, plus `cellv5` active school zones, hazards & `maxheight`
- [x] 3D road landmarks & HMI polish (`v1.18`): ZoSS school carpet, 3D ETLE cameras, blue Rest Area signs, yellow Hazard signs, `maxheight` portals, river/arch bridges (`cellv6`), LED tunnels with instant 0 ms headlights, flyover PJU, Indonesian painted kerbs & guiding blocks, Map ETA card & Assistant presets
- [x] Optional **TomTom live traffic routing (BYOK)** with traffic-colored 2D & 3D routes, 5-min ETA refresh, & automatic OSRM fallback (`v1.19`)
- [ ] Road test of v1.2.2 – v1.19.0 on the TS10s
- [ ] YOLO fine-tuned on Indonesian roads (motorbike-dense traffic, angkot)
- [x] Any Android camera (Camera2) when there is no F-Vision dashcam: object detection only
- [ ] Generic build: own lane detection, 64-bit
- [x] English UI option (default; Indonesian in Settings → Display)

## ❓ FAQ

<details>
<summary><b>Does it work with my dashcam / head unit?</b></summary>

Not yet, unless it's an F-Vision dashcam on a 32-bit Android head unit. A generic build is on the roadmap. You can
still explore everything in DEMO mode.
</details>

<details>
<summary><b>Do I need an account for maps or weather?</b></summary>

No. OpenStreetMap, OSRM, Nominatim, and Open-Meteo are used without accounts or API keys (non-commercial use).
</details>

<details>
<summary><b>How fast is it on the TS10s?</b></summary>

Measured while parked (v1.2.1): camera 15 fps, ADAS 10 fps, YOLO 7–8 fps (65–122 ms on GPU), 3D render 18–20 fps,
55–59 °C.
</details>

<details>
<summary><b>The distance to the car ahead is wrong. What do I do?</b></summary>

Calibrate the camera once, parked: Settings → Camera calibration. Set the camera height, then in step 3 put a car or
motorbike on the road in front at two distances you measured with a tape (for example 5 m and 15 m) and press
Compute. The dashcam picture shows the horizon and 5–30 m lines as you go. Uncalibrated, one TS10s read a motorbike at
8 m as 21 m.
</details>

<details>
<summary><b>Is this a safety system?</b></summary>

No — see the warning below.
</details>

## 🙏 Credits

[Ultralytics YOLOv8](https://github.com/ultralytics/ultralytics) (AGPL-3.0) ·
[TensorFlow Lite](https://www.tensorflow.org/lite) ·
[OpenCV](https://opencv.org/) ·
[osmdroid](https://github.com/osmdroid/osmdroid) ·
map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) ·
routing [OSRM / FOSSGIS](https://routing.openstreetmap.de/) ·
search [Nominatim](https://nominatim.org/) ·
weather by [Open-Meteo.com](https://open-meteo.com/) (CC BY 4.0)

README structure inspired by [awesome-readme](https://github.com/matiassingers/awesome-readme).

## 📄 License

Copyright (C) 2026 malikabdl. Lajur is licensed under the [GNU AGPL-3.0](LICENSE). Third-party components and data are listed in
[`THIRD_PARTY.md`](THIRD_PARTY.md). The F-Vision / adasplus native libraries are **not** part of this project.

> [!WARNING]
> Lajur is a personal project and **not a certified safety system**. Keep your eyes on the road —
> warnings can be late, wrong, or missing.

---

