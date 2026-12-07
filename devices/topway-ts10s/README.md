# Topway TS10s + F-Vision dashcam

The reference device Lajur is developed on. Tier 2 (full): live camera, F-Vision lane and collision
detection, YOLO, 3D view, navigation.

| | |
|---|---|
| SoC | Unisoc UIS7862, Mali-G52 MP2 GPU |
| Android | 12 (API 31), apps run as 32-bit `armeabi-v7a` |
| Display | 2000×1200 @ 240 dpi (1333×800 dp) |
| Dashcam | F-Vision USB, 1280×720, USB `1902:3241` (also `1902:3333`), ADAS license per dashcam |
| Home screen | `com.dofun.variety` — shows the chosen map app in a freeform card |

## Measured (Lajur 1.2.1, parked, 2026-12-06)

Camera 15 fps · ADAS 10 fps (2–4 ms) · YOLO v8n-416 on GPU 7–8 fps (65–122 ms) · 3D render 18 fps ·
55–59 °C.

## Setup notes

- **ADB over Wi-Fi** listens on a non-standard port on this unit (44867 on the reference device). Check the
  head unit's developer settings; do not open factory or engineering menus to find it.
- **Stop the stock F-Vision app** (`com.fvision.camera`) before Lajur opens the camera. Two apps reading the
  dashcam at once stall the USB stream and crash the native camera library. F-Vision can restart by itself
  when the dashcam re-enumerates, so the owner may choose to disable it (`pm disable-user --user 0`,
  reversible with `pm enable`) — only with their consent.
- **First start after install** compiles the GPU kernels for YOLO (about 20 s); the camera opens after that.
  Later starts take about 2 s.
- **Card mode:** to show Lajur in the home screen's map card, open Lajur once, press HOME, then choose it as
  the map app in the launcher. The card only appears while Lajur's process is alive.
- Crash dialogs from other vendor apps (for example the radio) can appear; they are not Lajur. Check Lajur's
  own crashes with `adb logcat -b crash`.

## Not yet verified

Road tests of voice prompts, speed-limit signs, lead-car departure and rest reminders; everything from
Lajur 1.2.2 onwards.
