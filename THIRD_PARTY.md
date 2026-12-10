# Third-party components

Lajur itself is licensed under the GNU AGPL-3.0 (see [LICENSE](LICENSE)).
It builds on the components and services below, each under its own license.
Versions are the ones pinned in `app/build.gradle.kts` and `build.gradle.kts`.

## Libraries bundled in the APK

| Component | Version | License |
|---|---|---|
| [TensorFlow Lite](https://github.com/tensorflow/tensorflow) (`tensorflow-lite`, `tensorflow-lite-gpu`, `tensorflow-lite-gpu-api`) | 2.14.0 | Apache-2.0 |
| [OpenCV](https://opencv.org/) (`org.opencv:opencv`) | 4.9.0 | Apache-2.0 |
| [osmdroid](https://github.com/osmdroid/osmdroid) (`osmdroid-android`) | 6.1.18 | Apache-2.0 |
| Jetpack Compose (BOM) | 2024.02.00 | Apache-2.0 |
| AndroidX `core-ktx` / `activity-compose` / `lifecycle-runtime-ktx` | 1.12.0 / 1.8.2 / 2.7.0 | Apache-2.0 |
| Kotlin standard library | 1.9.22 | Apache-2.0 |

Test-only dependencies (not shipped): JUnit 4.13.2 (EPL-1.0), org.json 20231013 (Public Domain / JSON License, see its project).

## Models

| Component | License |
|---|---|
| [Ultralytics YOLOv8](https://github.com/ultralytics/ultralytics) / YOLO11 and the TFLite models exported from them (`app/src/main/assets/*.tflite`, produced by `scripts/export_yolo.py`) | AGPL-3.0 |

The exported model files are derivative works of the Ultralytics weights and are
distributed under AGPL-3.0, the same license as this project.

## Online data and services

These are contacted at runtime only when the matching feature is enabled in
Settings. Use is subject to each provider's terms and usage policy.

| Service | Used for | License / policy | Attribution |
|---|---|---|---|
| [OpenStreetMap](https://www.openstreetmap.org/) data (map panel tiles via osmdroid, roads via Overpass API) | map panel, 3D roads, speed limits | [ODbL 1.0](https://opendatacommons.org/licenses/odbl/) | "© OpenStreetMap contributors" |
| OSRM at FOSSGIS (`routing.openstreetmap.de`) | routing | [FOSSGIS usage policy](https://routing.openstreetmap.de/about.html); data ODbL | "© OpenStreetMap contributors" |
| [Nominatim](https://nominatim.openstreetmap.org/) | address search | [OSMF Nominatim usage policy](https://operations.osmfoundation.org/policies/nominatim/); data ODbL | "© OpenStreetMap contributors" |
| OpenStreetMap tile servers | map panel tiles without a CARTO key | [OSMF tile usage policy](https://operations.osmfoundation.org/policies/tiles/) | "© OpenStreetMap contributors" |
| [CARTO basemaps](https://carto.com/basemaps/apikey/) (Voyager, Dark Matter) | map panel tiles with the user's own key (since v1.11) | user's own key, free for non-commercial use under the CARTO Basemaps Terms; data ODbL | "© OpenStreetMap contributors © CARTO" |
| [Open-Meteo](https://open-meteo.com/) | on-screen weather effects | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) | "Weather data by Open-Meteo.com" |

If you fork Lajur and ship it to many users, run or pay for your own routing,
geocoding and tile servers instead of the free community endpoints.

## NOT included: F-Vision / adasplus vendor files

The following proprietary files are **not part of this repository and are not
covered by the AGPL-3.0 license**. They belong to their respective rights
holders (the F-Vision dashcam app vendor and the adasplus ADAS SDK vendor):

- `libAdasLib.so`
- `libuvccamera-lib.so`
- `libcrypto.so` (the specific build shipped with F-Vision)
- `2102136405363718.dat`
- `210213640546278.dat`

Lajur only contains Java/Kotlin shims whose class and method names match what
these libraries expect. To use the live camera and the vendor ADAS (lane / FCW)
engine you must extract the files yourself from **your own copy** of the
F-Vision APK with `scripts/setup_vendor.py`. Without them the app still builds
and runs (DEMO mode, replay, YOLO, maps, navigation), but the dashcam and the
vendor ADAS engine are unavailable.

Never commit these files, and never commit `license.properties` (your device's
ADAS license credentials).
