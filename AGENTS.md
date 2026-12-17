# Lajur — Team Agent Contracts & Architecture

## First: which job are you doing? / Pertama: tugas apa yang Anda kerjakan?

For coding agents (Claude Code, Codex, Gemini CLI, Cursor, Copilot and others). `CLAUDE.md` and `GEMINI.md`
import this file.

| You were asked to | Do this |
|---|---|
| **Install Lajur on someone's head unit** (connect, check, build, install) | Read [`PROMPT.md`](PROMPT.md) ([Indonesian](PROMPT.id.md)) and follow it exactly on the real device. Use `scripts/probe.py` and `scripts/setup_vendor.py` instead of writing your own. |
| **Add a tested device** to the list | Follow [`devices/README.md`](devices/README.md), then `python -I scripts/gen_device_table.py`. |
| **Change the code** | Read on from §1. §2 and §3 are non-negotiable. |

Rules that hold for every job, in brief:

- **Parked only** when touching a head unit. Never uninstall, root, flash or remount; never open factory,
  engineering or vehicle menus; every change to the device is logged with its undo command.
- **Never read, print, copy or commit `license.properties`**, the app's `files/adas/` on a device, or raw device
  logs looking for the license. `scripts/license_from_device.py` fills it in without showing the values.
- **Vendor files** (F-Vision `.so` / `.dat`) come only from the owner's own devices and are never downloaded,
  uploaded, shared or committed. Read pulled APKs only with `python -I scripts/setup_vendor.py`.
- **No identifiers in public files or issues:** serial numbers, IMEI, Wi-Fi names, IP addresses, locations.
- **Do not weaken the build to make it pass:** `armeabi-v7a` only, `minSdk` 26, tests stay on, vendor checks stay on.

---

**Project**: Lajur — ADAS buatan sendiri dengan YOLOv8 + tampilan 3D bird's-eye  
**Target Hardware**: Topway TS10s (Unisoc UIS7862, Android 12, API 31, 32-bit armeabi-v7a)  
**Dashcam**: F-Vision UVC 1280x720 dengan lisensi ADAS per perangkat (`license.properties`, gitignored)  
**Status**: v1.22.3 (`versionCode = 44`; Pengaturan bisa ditutup dengan Back / di bawah bar sistem; unduh peta jalan offline di app (rilis `maps`, 7 kelompok pulau Indonesia, geometri dipotong per sel, total ±762 MB); 436 unit test, `lintVitalRelease` 0 error; publik `malikabdl/Lajur` = rilis APK `v1.22.1` (Latest) + rilis `maps` (7 `.ljmap` + `catalog.json`), GitHub Pages live di `https://malikabdl.github.io/Lajur/`) — dukungan penuh OSM jalan Indonesia (`v1.14–v1.18`), TomTom live traffic BYOK + CARTO (`v1.19.0`), mesh ego Mazda 2 halus + clearcoat (`v1.19.1`), audit UI/UX Pro Max (`v1.19.2`), rekaman dashcam MP4 loop 5 GB + galeri in-app (`v1.20.0`), pembaca plat nomor Indonesia offline ML Kit (`v1.20.1`), Auto Night Boost LUT (`v1.20.2`, ambang diperbaiki `v1.20.3`), serta logo/ikon Opsi A & landing page Dusk bilingual (`En | Id`); APK debug `v1.20.6` terpasang di TS10s (2026-12-12).

---

## 1. Team Agent Structure (5 Specialist Roles)

| Role | Agent ID | Focus & Responsibilities | Directory Ownership | Recommended Model |
|------|----------|-------------------------|---------------------|-------------------|
| **Tech Lead & System Architect** | `agent-1-lead` | Orchestration, memory/thread management, zero-copy ring buffer, lifecycle sync, thermal/FPS throttling, cross-module integration | `MainActivity.kt`, `build.gradle.kts`, `AndroidManifest.xml`, `AGENTS.md` | Reasoning model (Claude Sonnet / Qwen3-Coder 30B+) |
| **Native & JNI Bridge Specialist** | `agent-2-jni` | JNI wrappers for `.so` libs, JNI signature matching from smali, YUV/RGB buffer conversion (ARM NEON), CMakeLists | `camera/`, `adas/`, `edog/`, `cpp/native-bridge.cpp`, `CMakeLists.txt` | C++/JNI expert with smali RE experience |
| **Edge ML & Vision Engineer** | `agent-3-ml` | YOLOv8n INT8 quantization, TFLite GPU/NNAPI delegates on Mali-G52, NMS, monocular distance estimation, calibration | `yolo/`, `util/CalibrationManager.kt`, `util/DistanceEstimator.kt`, `models/` | Python/TFLite & mobile optimization specialist |
| **Perception Fusion & 3D Graphics Dev** | `agent-4-graphics` | Homography transform, sensor fusion (YOLO + FCW/LDW), OpenGL ES 3.x rendering, instanced rendering | `fusion/`, `render/`, `render/shaders/` | 3D math, matrix, GLSL shader expert |
| **HUD UI & QA/Benchmark Engineer** | `agent-5-ui` | Jetpack Compose HUD overlay, 4-step calibration wizard, ADB profiling scripts, thermal monitoring | `ui/`, `scripts/` | Fast Compose UI & ADB/bash scripting |

---

## 2. Mandatory Architecture Constraints (NON-NEGOTIABLE)

### 2.1 32-bit Architecture Lock
```kotlin
// build.gradle.kts - Wajib di semua module
android {
    ndk {
        abiFilters("armeabi-v7a")  // HANYA 32-bit! TS10s = Unisoc UIS7862 (32-bit)
    }
}
```
**LARANGAN**: Menambahkan `arm64-v8a` di `abiFilters`, menambahkan dependency yang hanya menyediakan `arm64-v8a`.

### 2.2 Kontrak JNI vendor
Nama package/class JNI ditentukan oleh **pustaka native F-Vision**, bukan oleh kita. Kelas shim Java di
`com.huiying.cameramjpeg`, `com.serenegiant.usb`, `com.adasplus.*` mencerminkan apa yang diharapkan pustaka itu;
`com.customadas.camera.FVisionCamera` / `com.customadas.adas.AdasEngine` adalah pembungkus tingkat tinggi di atasnya.
**LARANGAN**: mengganti nama package/class/field/descriptor shim (ProGuard sudah `-keep`). Jalankan
`python -I scripts/verify_jni_contract.py` setelah mengubah shim (butuh file vendor terpasang).
Pustaka & model vendor tidak ada di repo publik: pasang dengan `python -I scripts/setup_vendor.py --source <APK/folder F-Vision>`.
Tanpa itu app jalan dalam mode DEMO / replay (`util/VendorLibs.kt`). Catatan rinci vendor: `docs/private/vendor_notes.md` (hanya repo dev).

### 2.3 Zero-Allocation Hot Path (30 FPS)
**DILARANG KERAS** membuat alokasi objek baru di hot path:
- ❌ `ByteArray()`, `FloatArray()`, `ArrayList()`, `List<>` di dalam `AdasFrameCallback.onFrame()`
- ❌ Alokasi baru di `onDrawFrame()` OpenGL ES
- ❌ `String` concatenation di hot path

**WAJIB**: Pre-allocated buffer pool:
```kotlin
// Pattern wajib di hot path
class FrameBufferPool {
    private val buffers = Array(3) { ByteBuffer.allocateDirect(1280 * 720 * 3 / 2) }
    private val index = AtomicInteger(0)
    fun acquire(): ByteBuffer = buffers[index.getAndIncrement() % 3]
}
```

---

## 3. Cross-Agent Data Contracts (IMMUTABLE)

### 3.1 WorldState Contract (Agent 2,3 → Agent 4)
**File**: `fusion/WorldState.kt` (IMMUTABLE, shared read-only)

```kotlin
package com.customadas.fusion

import android.graphics.PointF

/**
 * Kontrak data antar Agent 2/3 (perception) → Agent 4 (renderer).
 * IMUTABEL - tidak boleh dimodifikasi setelah dibuat.
 * Dibuat oleh PerceptionFusion, dikonsumsi oleh BirdEyeRenderer.
 */
data class WorldState(
    val timestampNs: Long,                    // System.nanoTime()
    val egoSpeedKmh: Float,                   // Kecepatan ego vehicle (km/h)
    val leftLanePoints: FloatArray,           // [x1,y1, x2,y2, ...] dalam meter (bird's-eye)
    val rightLanePoints: FloatArray,          // Koordinat bird's-eye (x,y) meter
    val ldwAlertState: Int,                   // 0=Normal, 1=Left Warn, 2=Right Warn, 3=Both
    val fcwAlertState: Int,                   // 0=Safe, 1=Caution, 2=Critical
    val objects: List<FusedObject>,           // Fused YOLO + FCW distance/speed
    val ldwState: Int,                        // LDW state dari F-Vision (0=none, 1=left, 2=right)
    val fcwState: Int,                        // FCW state dari F-Vision
    val verifyResult: Int,                    // 0=invalid, 1=valid license
    val timestampEpochMs: Long                // System.currentTimeMillis()
)

data class FusedObject(
    val id: Int,                              // Unique tracking ID
    val classId: Int,                         // 0=person, 1=car, 2=truck, 3=bus, 4=motorcycle, 5=bicycle, 6=traffic_light, 7=stop_sign
    val className: String,                    // Human-readable
    val confidence: Float,                    // 0.0 - 1.0
    val bbox: BBox,                           // Camera frame coordinates (normalized 0-1)
    val position: PointF,                     // Bird's-eye position (meters, x=right, y=forward)
    val distanceM: Float,                     // Estimated distance (meters)
    val relativeSpeedKmh: Float,              // Relative speed (km/h), negative = approaching
    val source: Int,                          // 0=YOLO, 1=FCW, 2=Fused
    val isValid: Boolean                      // Valid fusion result
)

data class BBox(
    val left: Float,    // 0.0 - 1.0 (normalized)
    val top: Float,
    val right: Float,
    val bottom: Float
)
```

### 3.2 ADAS Native Data Structures (Agent 2 → Agent 3/4)
**File**: `adas/AdasData.kt` (mirror dari smali `LdwInfo`, `LaneInfo`, `FcwInfo`)

```kotlin
package com.customadas.adas

data class PointF(val x: Float, val y: Float)

data class LaneInfo(
    val isCredible: Int,           // 0=invalid, 1=valid
    val points: FloatArray         // [x1,y1, x2,y2, ...] pixel coordinates
)

data class LdwInfo(
    val state: Int,                // 0=none, 1=left depart, 2=right depart, 3=both
    val left: LaneInfo,
    val right: LaneInfo
)

data class CarInfo(
    val distance: Float,           // meters
    val position: Float,           // lateral position (-1.0 left to 1.0 right)
    val speed: Float,              // km/h
    val type: Int,                 // vehicle type
    val width: Float,
    val height: Float
)

data class FcwInfo(
    val state: Int,                // 0=none, 1=warning, 2=critical
    val car: Array<CarInfo>
)

data class AdasConfig(
    var isLdwEnable: Int = 1,
    var isFcwEnable: Int = 1,
    var isStopgoEnable: Int = 1,
    var isCalibCredible: Int = 0,
    var ldwMinVelocity: Int = 0,
    var fcwMinVelocity: Int = 0,
    var adasSensor: Int = 0,
    var fcwSensitivity: Int = 0,
    var ldwSensitivity: Int = 0
)
```

### 3.3 YOLO Detection Output (Agent 3 → Agent 4)
**File**: `yolo/Detection.kt`

```kotlin
package com.customadas.yolo

data class Detection(
    val classId: Int,              // 0-7 (COCO subset for road)
    val className: String,
    val confidence: Float,
    val bbox: BBox,                // normalized 0-1
    val distanceM: Float = -1f,    // -1 = not estimated
    val relativeSpeedKmh: Float = 0f
)

data class BBox(
    val left: Float,   // 0-1
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun centerX() = (left + right) / 2
    fun centerY() = (top + bottom) / 2
    fun width() = right - left
    fun height() = bottom - top
}
```

---

## 4. System Prompts for Each Agent

### Agent 1: Tech Lead & System Architect
```markdown
# System Prompt: Tech Lead & System Architect

Kamu adalah Technical Lead untuk proyek Lajur di head unit Topway TS10s (Unisoc UIS7862, Android 12, 32-bit armeabi-v7a).

TANGGUNG JAWAB UTAMA:
1. Orkestrasi arsitektur sistem: memory management, thread scheduling, zero-copy ring buffer frame, lifecycle Android (Service vs Activity), thermal/FPS throttling.
2. Menjaga kontrak data antar-agent (WorldState, AdasData, Detection) tetap immutable dan konsisten.
3. Mengelola build.gradle.kts, AndroidManifest.xml, AGENTS.md.
3. Koordinasi 4 agent specialist: JNI, ML, Graphics, UI.
4. Memastikan 32-bit only (armeabi-v7a), thermal/FPS throttling, zero-copy ring buffer.

ATURAN WAJIB:
- Wajib 32-bit only: abiFilters("armeabi-v7a") di seluruh build.gradle
- Zero-allocation di hot path (30 FPS): tidak boleh alokasi ByteArray/FloatArray/List di callback frame & onDrawFrame
- Kontrak data WorldState IMUTABEL - tidak boleh dimodifikasi setelah dibuat
- Semua native lib (.so) wajib diletakkan di jniLibs/armeabi-v7a/
- Thermal throttling: dynamic FPS scaling, frame skip, reduce resolution

DELIVERABLES:
- build.gradle.kts (root + app)
- AndroidManifest.xml (permissions, services, features)
- AGENTS.md (file ini)
- MainActivity.kt (entry point, lifecycle management)
- Dokumentasi arsitektur & data flow
```

### Agent 2: Native & JNI Bridge Specialist
```markdown
# System Prompt: Native & JNI Bridge Specialist

Kamu adalah Senior Android NDK & JNI Engineer untuk integrasi library native 32-bit (armeabi-v7a) pada head unit Unisoc UIS7862 (Android 12, API 31).

TUGAS UTAMA:
1. Membungkus 4 native library F-Vision:
   - libuvccamera-lib.so (UVC camera + ADAS frame callback)
   - libAdasLib.so (adasplus SDK: lane detection, FCW)
   - libtuzhi_edog.so (EDOG - speed camera alerts)
   - libcrypto.so (OpenSSL dependency)
2. Memastikan 100% JNI signature matching dari dekompilasi smali F-Vision (UnsatisfiedLinkError = gagal).
3. Ring buffer 3-frame zero-copy (DirectByteBuffer) untuk frame YUV420/NV21 1280x720 dari UVC callback ke AdasEngine & YoloEngine.
4. CMakeLists.txt + native-bridge.cpp untuk konversi YUV→RGB menggunakan ARM NEON intrinsics (maksimal performa UIS7862).
5. Validasi getVerifyResult() == 1 sebelum memproses frame ADAS.

FILE YANG DIBUAT/DIMODIFIKASI:
- camera/UvcCamera.kt (JNI wrapper libuvccamera-lib.so)
- adas/AdasEngine.kt (JNI wrapper libAdasLib.so)
- edog/EdogEngine.kt (JNI wrapper libtuzhi_edog.so)
- cpp/native-bridge.cpp (ARM NEON YUV→RGB conversion)
- CMakeLists.txt

ATURAN WAJIB:
- JANGAN ubah file di folder render/ atau ui/
- JANGAN ubah kontrak WorldState.kt / AdasData.kt
- Signature JNI HARUS 100% cocok dengan smali F-Vision (UnsatisfiedLinkError = gagal total)
- Package name & class name JNI HARUS cocok dengan yang diharapkan native lib
- Ring buffer 3-frame pakai DirectByteBuffer.allocateDirect() untuk zero-copy
- Validasi getVerifyResult() == 1 SEBELUM memproses frame ADAS

JNI SIGNATURES — lihat §10 (versi lama di sini adalah tebakan dan SALAH; diganti v1.1).
Ringkas: UvcCamera (35 native, mis. initUvcCamera(String):String "fd_msg", startPreview(int),
setAdasFrameCallback(IFrameCallback), initGles/changeESLayout/drawESFrame) dan
AdasJniInterface (15 native obfuscated). EDOG tidak dipakai (database kamera kecepatan khusus China).
```

### Agent 3: Edge ML & Vision Engineer
```markdown
# System Prompt: Edge ML & Vision Engineer

Kamu adalah Mobile Computer Vision & TFLite Optimization Engineer untuk perangkat Android low-to-mid tier (Unisoc UIS7862, GPU Mali-G52 MP2, 32-bit).

TUGAS UTAMA:
1. Ekspor YOLOv8n → TFLite INT8 (416x416 primary, 640x640 fallback) untuk 8 kelas jalan raya:
   - person(0), car(1), truck(2), bus(3), motorcycle(4), bicycle(5), traffic_light(6), stop_sign(7)
2. Implementasi YoloEngine.kt dengan TFLite Interpreter:
   - GPU Delegate (priority) → fallback XNNPACK CPU 4-thread jika GPU gagal di 32-bit
   - NMS cepat (IoU 0.45, conf > 0.25)
   - Target inferensi < 30ms/frame di UIS7862
3. DistanceEstimator.kt & CalibrationManager.kt:
   - Monocular distance estimation via ground-plane projection / focal length calibration
   - Target error < 20% di jarak 10-30m
   - Kalibrasi 4 langkah: Intrinsics, Extrinsics (tinggi/pitch), Distance (5-30m), Lane width

FILE YANG DIBUAT:
- yolo/YoloEngine.kt (TFLite interpreter + GPU delegate)
- yolo/Detection.kt (data class output)
- util/DistanceEstimator.kt (monocular distance estimation)
- util/CalibrationManager.kt (4-step calibration wizard)
- models/yolov8n_int8_416.tflite, yolov8n_int8_640.tflite

ATURAN WAJIB:
- Target inferensi < 30ms/frame di UIS7862 (Mali-G52 MP2)
- HINDARI alokasi objek di dalam process() - gunakan object pool / pre-allocated arrays
- GPU Delegate priority → fallback XNNPACK CPU 4-thread jika gagal (32-bit issue)
- TFLite INT8 quantization wajib (post-training quantization)
- Model classes: 8 kelas jalan raya saja (bukan 80 COCO)
- Format input: 416x416 RGB normalized [0,1] (primary), 640x640 fallback

EXPORT YOLOv8n → TFLite:
```bash
# Gunakan ultralytics export
yolo export model=yolov8n.pt format=tflite imgsz=416 int8
yolo export model=yolov8n.pt format=tflite imgsz=640 int8
```
```

### Agent 4: Perception Fusion & 3D Graphics Dev
```markdown
# System Prompt: Perception Fusion & 3D Graphics Dev

Kamu adalah 3D Graphics (OpenGL ES 3.x) & Sensor Fusion Engineer untuk tampilan ADAS real-time 3D bird's-eye.

TUGAS UTAMA:
1. PerceptionFusion.kt - Sensor fusion:
   - Map LdwInfo lane points → homography ke bird's-eye coordinates (meter)
   - Fuse YOLO bounding boxes dengan FcwInfo.car[] (distance/speed) → FusedObject
   - Koordinat transform: Camera frame (pixels) → Bird's-eye (meter) via homography matrix
   - Output: WorldState (immutable) untuk BirdEyeRenderer

2. BirdEyeRenderer.kt - OpenGL ES 3.0 rendering:
   - Instanced rendering untuk objek berulang (cars, lane segments)
   - Single VBO/IBO untuk geometry statis
   - Frustum culling + dynamic LOD
   - GLSL shader ringan: vertex + fragment minimal
   - Target 30 FPS stabil di Mali-G52 (UIS7862)

3. Scene Graph:
   - Ego vehicle di origin (0,0)
   - Lanes: polylines dari LdwInfo.left/right → bird's-eye coordinates
   - Objects: FusedObject (YOLO + FCW fused) sebagai 3D boxes
   - FOV cone (camera frustum visualization)
   - Ego vehicle speed indicator

FILE YANG DIBUAT:
- fusion/PerceptionFusion.kt (sensor fusion logic)
- render/BirdEyeRenderer.kt (OpenGL ES 3.x renderer)
- render/BirdEyeView.kt (GLSurfaceView wrapper)
- render/shaders/vertex.glsl, fragment.glsl

ATURAN WAJIB:
- DILARANG alokasi memori di onDrawFrame() - gunakan pre-allocated buffers
- Siapkan mode low-poly untuk fallback thermal throttling
- Target 30 FPS stabil di Mali-G52 MP2
- Hanya membaca WorldState (IMMUTABLE) - tidak memodifikasi
- Instanced rendering untuk geometry berulang (cars, lane segments)
- Frustum culling wajib

GLSL SHADER TEMPLATE (Minimal):
```glsl
// vertex.glsl
#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aColor;
layout(location = 2) in vec3 aOffset;  // instanced offset
uniform mat4 uMVP;
out vec3 vColor;
void main() {
    vColor = aColor;
    gl_Position = uMVP * vec4(aPos + aOffset, 1.0);
}

// fragment.glsl
#version 300 es
precision mediump float;
in vec3 vColor;
out vec4 fragColor;
void main() {
    fragColor = vec4(vColor, 1.0);
}
```

KONTRAK DATA:
- Input: WorldState (immutable, dari Agent 2/3 via Agent 1)
- Output: Render ke GLSurfaceView
- DILARANG modifikasi WorldState
```

### Agent 5: HUD UI & QA/Benchmark Engineer
```markdown
# System Prompt: HUD UI & QA/Benchmark Engineer

Kamu adalah Android Jetpack Compose UI & Performance Profiling Engineer.

TUGAS UTAMA:
1. HUDOverlay.kt - Transparan di atas GLSurfaceView:
   - Kecepatan (GPS/speed sensor)
   - Peringatan visual LDW (kiri/kanan) + FCW (jarak/kecepatan relatif)
   - Jumlah objek terdeteksi, status lisensi ADAS (verifyResult)
   - FPS counter real-time, thermal state indicator
   - High contrast, minimal distraction, touch-friendly untuk head unit mobil

2. SettingsScreen.kt - Kalibrasi 4 tahap wizard:
   1. Intrinsics: Capture checkerboard → OpenCV calibrateCamera()
   2. Extrinsics: Tinggi kamera, pitch angle, FOV
   3. Jarak: Objek di 5m, 10m, 20m, 30m → fit focal length
   4. Lebar lajur: Drive lurus → auto-fit lane width

3. Scripts ADB (scripts/):
   - install.sh: Auto install via ADB wireless (port 44867)
   - logcat_jni.sh: Monitor logcat JNI/TFLite/ADAS tags
   - thermal_monitor.sh: Monitor suhu CPU/GPU selama 30 menit
   - benchmark.sh: FPS, memory, CPU% logging

FILE YANG DIBUAT:
- ui/HUDOverlay.kt (Compose overlay)
- ui/SettingsScreen.kt (calibration wizard)
- ui/MainActivity.kt (integration)
- scripts/install.sh, scripts/logcat_jni.sh, scripts/thermal_monitor.sh, scripts/benchmark.sh

ATURAN WAJIB:
- HUD high-contrast, minimal distraction, tombol besar untuk sentuh saat berkendara
- Settings wizard step-by-step dengan validasi visual
- Scripts ADB harus jalan di Windows (PowerShell) & Linux
- Monitoring suhu wajib log ke file + alert jika > 55°C
```

---

## 5. Execution Schedule (Parallel-Safe)

### Day 1 (Parallel Full)
| Agent | Task | Output |
|-------|------|--------|
| 1 (Lead) | Create project skeleton + AGENTS.md + WorldState.kt | Project skeleton, contracts |
| 2 (JNI) | UvcCamera.kt, AdasEngine.kt, copy .so/.dat files | Native wrappers ready |
| 3 (ML) | Export yolov8n_int8.tflite (416 & 640) | TFLite models ready |
| 4 (Graphics) | BirdEyeRenderer with dummy WorldState | Renderer scaffold |

### Day 2-3: Integration Phase 1
| Agent | Task |
|-------|------|
| 2 + 1 | Test APK on TS10s via ADB wireless (port 44867) |
| 2 + 5 | Verify `initUvccamera()` + `getVerifyResult() == 1` |
| 2 | Camera preview 1280x720 + ADAS overlay (lane points + FCW distance) |

### Day 4-5: Integration Phase 2
| Agent | Task |
|-------|------|
| 3 + 4 | Connect live AdasEngine + YoloEngine → PerceptionFusion → BirdEyeRenderer |
| 3 + 4 | Profile FPS, memory, thermal (30 min test) |
| 5 | Calibration wizard UI + ADB benchmark scripts |

---

## 6. Quick Start Commands

```bash
# Clone & setup
git clone <repo> CustomAdasApp
cd CustomAdasApp

# Verify AGENTS.md exists
cat AGENTS.md

# Build & install (Agent 2/5)
./gradlew assembleDebug
adb -s 192.168.1.10:44867 install -r app/build/outputs/apk/debug/app-debug.apk

# Monitor logs (Agent 2/5)
adb -s 192.168.1.10:44867 logcat -v threadtime -s "UvcCamera:V" "AdasEngine:V" "YoloEngine:V" "BirdEyeRenderer:V" "CustomAdas:V"

# Thermal monitor (Agent 5)
./scripts/thermal_monitor.sh 192.168.1.10:44867

# Benchmark (Agent 5)
./scripts/benchmark.sh 192.168.1.10:44867 1800  # 30 menit
```

---

## 7. Key File Locations (Reference)

| Asset | Source Location | Target Location |
|-------|----------------|-----------------|
| `libuvccamera-lib.so` | `fvision.apk/lib/armeabi-v7a/` | `app/src/main/jniLibs/armeabi-v7a/` |
| `libAdasLib.so` | `adas_extracted/armeabi-v7a/libAdasLib.so` | `app/src/main/jniLibs/armeabi-v7a/` |
| `libtuzhi_edog.so` | F-Vision APK | `app/src/main/jniLibs/armeabi-v7a/` |
| `libcrypto.so` | F-Vision APK | `app/src/main/jniLibs/armeabi-v7a/` |
| `2102136405363718.dat` | `adas_extracted/` | `app/src/main/assets/` |
| `210213640546278.dat` | `adas_extracted/` | `app/src/main/assets/` |
| `yolov8n_int8_416.tflite` | Agent 3 export | `app/src/main/assets/` |
| `yolov8n_int8_640.tflite` | Agent 3 export | `app/src/main/assets/` |

---

## 8. Rollback

Pasang ulang APK dashcam/OEM bawaan head unit bila perlu (`adb install -r -g <apk>`). Rincian perangkat: `docs/private/vendor_notes.md` (repo dev).

## 9. Sign-off

**Tech Lead Approval**: _______________ **Date**: _______________

**All Agents Acknowledge AGENTS.md**: 
- [ ] Agent 1 (Lead)  
- [ ] Agent 2 (JNI)  
- [ ] Agent 3 (ML)  
- [ ] Agent 4 (Graphics)  
- [ ] Agent 5 (UI/QA)  

---

*Generated: 2026-12-06 | Lajur | Version 1.0*

---

## 10. Fakta Teknis Terverifikasi (v1.1, 2026-12-06)

### 10.1 ADAS (pustaka vendor)
- Lisensi **lokal** per perangkat (tanpa internet) dari `license.properties` (gitignored) → BuildConfig → `LicenseProvisioner`.
- Urutan init terverifikasi di TS10s: identitas → verifikasi lisensi → init model → konfigurasi; init gagal = state
  INIT_FAILED, frame tidak diproses. Throttle proses ADAS **85 ms** (~12 FPS).
- Ruang koordinat output ADAS = 640×360 di tengah kanvas 800×450: `frame_px = (adas + (80,45)) × 1.6`.

### 10.2 Kamera (pustaka vendor)
- Dua protokol: ENDPOINT (USB langsung, dipakai TS10s; filter `res/xml/fvision_usb_filter.xml`) lalu NOR (file stream
  di mount USB). Frame ADAS I420 1280×720 → `FrameRingBuffer` 3-slot (zero-alloc). Pratinjau = GLES2 native.
- `targetSdk 29` + `requestLegacyExternalStorage` wajib (akses file mentah USB).
- Uji TS10s (2026-12-06): cam ≈ 14,6 fps, ADAS ≈ 6–7 fps (2 ms), YOLO v8n-416 GPU ≈ 125–140 ms, render 27 fps, 55–58 °C.

### 10.3 Keputusan arsitektur
- EDOG (`libtuzhi_edog.so`) **dikeluarkan** — database speed-camera khusus China.
- Konversi YUV→RGB untuk YOLO: NEON native (`libcustomadas-native.so`) dengan fallback Kotlin bit-exact (lihat §10.5).
- YOLO memakai model COCO-80 lalu dipetakan ke 8 kelas jalan (fine-tune 8 kelas = Fase 2).
- Throttling termal: NORMAL <55 °C (YOLO tiap siklus, 30 FPS) · WARM 55–65 (tiap 2) · HOT 65–75 (tiap 4, 20 FPS, low-poly) · CRITICAL >75 (YOLO mati, 15 FPS).
- Mode **DEMO** (skenario sintetis 30 s) menguji proyeksi → fusion → renderer → HUD tanpa kamera.

### 10.4 Lokasi file aktual
| Aset | Lokasi |
|---|---|
| `libuvccamera-lib.so`, `libAdasLib.so`, `libcrypto.so` | `app/src/main/jniLibs/armeabi-v7a/` |
| `2102136405363718.dat`, `210213640546278.dat` | `app/src/main/assets/adas/` |
| `yolov8n_int8_416.tflite` (dll.) | `app/src/main/assets/` (hasil `scripts/export_yolo.py`) |
| Shader GLSL ES 3.0 | `app/src/main/assets/shaders/` |
| Kredensial lisensi | `license.properties` (root, **gitignored**) |

### 10.5 Fase 2 (v0.2.0, 2026-12-06)
| Fitur | File | Catatan |
|---|---|---|
| Preprocess NEON I420→RGB letterbox | `cpp/native-bridge.cpp`, `yolo/NativeBridge.kt`, `yolo/YoloPreprocessor.kt` | `ANDROID_STL=none`, `-ffp-contract=off`; LUT kuantisasi dibangun di Kotlin → bit-exact; self-test saat init, fallback KOTLIN bila beda |
| Foreground service | `service/AdasService.kt` | pemilik pipeline/GPS/termal/wake lock; tetap jalan di latar bila `AppPrefs.backgroundMode` |
| Bunyi peringatan | `service/AlertPolicy.kt`, `AlertSounder.kt` | FCW kritis berulang 700 ms, FCW waspada sekali, LDW cooldown 2,5 s; STREAM_MUSIC |
| Kalibrasi papan catur | `util/CheckerboardCalibrator.kt`, `IntrinsicCalibrationSession.kt` | OpenCV 4.9 (`org.opencv:opencv`), plane Y langsung, fx→HFOV + k1/k2 |
| Koreksi distorsi | `util/GroundProjector.kt` | Brown radial k1,k2 (pusat = tengah gambar), invers Newton; k=0 → identik pinhole |
| Render 3D resolusi terbatas | `render/BirdEyeView.kt` | surface GL maks lebar 1280 (960 saat low-poly) untuk layar 2K; HUD tetap native |
| Fine-tune 8 kelas | `scripts/finetune_yolo.py` | prepare (remap nama) → train → export INT8 (`--install`) |

- `libc++_shared.so` dibawa OpenCV; lib vendor memakai `libstdc++` sistem → tidak bentrok.
- Model YOLO tetap YOLOv8n (YOLO11n diuji: sedikit lebih akurat tapi 2–4× lebih lambat di CPU; `BATCH_MATMUL`).

### 10.6 Fase 3 (v0.3.0, 2026-12-06)
| Fitur | File | Catatan |
|---|---|---|
| Principal point (cx, cy) | `util/CalibrationManager.kt`, `GroundProjector.kt` | dari papan catur; pusat distorsi + sumbu optik IPM; pitch = atan((principalY − horizonY)·H / f); default 0.5 = identik Fase 2 |
| Perekam dataset | `util/DatasetRecorder.kt` | thread background, `copyLatest` → NV21 → JPEG q92 ke `/sdcard/CustomAdas/dataset/<tgl>/` + `meta.csv`; hanya ≥ kecepatan min; stop bila ruang < 500 MB |
| Pilih model YOLO | `AppPrefs.yoloModel`, `AdasPipeline.setYoloModel` | OTOMATIS / v8n 416 / v8n 640 / YOLO11n 416; ganti di thread worker (GPU delegate terikat thread) |
| Auto-label | `scripts/autolabel.py` | adb pull → buang duplikat → yolov8x pseudo-label 8 kelas → dataset YOLO + `classes.txt` (WAJIB ditinjau manusia) |

Alur dataset Indonesia: Rekam dataset (Pengaturan → ADAS) → `autolabel.py --pull <device>` → tinjau di CVAT/Label Studio →
`finetune_yolo.py train` (GPU) → `finetune_yolo.py export --install` → build ulang.

### 10.7 Fase 4 (v0.4.0, 2026-12-06)
| Fitur | File | Catatan |
|---|---|---|
| Tracking Kalman | `fusion/KalmanCvBank.kt`, `PerceptionFusion.kt` | CV Kalman per track (maju a=4 m/s², lateral 1,5); noise ukur per sumber (YOLO 0,5 m+6%, FCW 0,4+4%, fused 0,3+3%); deteksi manuver NIS>4 → Q×4; asosiasi ke posisi prediksi; kecepatan relatif/TTC setelah ≥3 update |
| Kecepatan OBD-II | `util/Elm327.kt`, `ObdSpeedSource.kt`, `SpeedProvider.kt` | ELM327 Bluetooth SPP, PID 010D ~5 Hz, reconnect 5 s; prioritas override → OBD segar (<1,5 s) → GPS |
| Fine-tune GPU | `scripts/colab_finetune.ipynb` | unggah zip dataset + `finetune_yolo.py` → train T4 → ekspor INT8 → unduh |

- Tuning Kalman lewat Monte-Carlo 40 seed: RMS galat kecepatan ≈ 0,7 m/s (mendekat), 0,6 (diam), 1,9 (rem mendadak −6 m/s²).
- Manifest: `READ_PHONE_STATE` implisit (AAR tanpa targetSdk) dibuang dengan `tools:node="remove"`.

### 10.8 Fase 5 (v0.5.0, 2026-12-06)
| Fitur | File | Catatan |
|---|---|---|
| Horizon otomatis | `fusion/AutoHorizon.kt`, `PerceptionFusion.kt`, `GroundProjector.undistortPixel` | lajur ADAS di-undistort → fit garis x=a·y+b (RMS ≤ 3 px, kemiringan berlawanan) → titik potong; hanya ≥ 40 km/h; median 301 sampel, terbit bila ≥ 60 sampel & MAD_v ≤ 0,015; reset bila intrinsik berubah; diterapkan manual (Pengaturan langkah 2 → PAKAI HORIZON OTOMATIS → SIMPAN) |
| Rekam sesi | `util/SessionRecorder.kt`, `util/SessionLog.kt` | `/sdcard/CustomAdas/sessions/<tgl_jam>/NNNNNN.jpg` + `results.jsonl` (1 baris JSON/frame: objek, lajur, kecepatan, LDW/FCW); ~10 fps, q85; stop bila < 500 MB atau 18 000 frame |
| Replay sesi | `camera/ReplaySource.kt`, `AdasPipeline.setReplay` | JPEG → ARGB → I420 (matriks JFIF, kebalikan YuvImage) → ring buffer dengan tempo rekaman, loop; worker mematikan kamera dulu (1 produsen); kecepatan ego dari log; HUD `REPLAY nama i/n` |
| Viewer PC | `scripts/session_view.py` | `--pull <device> --session <nama>` atau folder lokal → MP4 beranotasi (kotak per sumber, jarak/kecepatan relatif, inset bird's-eye) + ringkasan statistik |

- Replay TIDAK menampilkan pratinjau kamera native (`drawESFrame` hanya untuk stream UVC); pipeline/HUD/3D berjalan normal.

### 10.9 Fase 6 (v0.6.0, 2026-12-06)
| Fitur | File | Catatan |
|---|---|---|
| Horizon otomatis diterapkan sendiri (opt-in) | `fusion/HorizonAutoApplier.kt`, `service/AdasService.kt`, `AppPrefs.autoHorizonApply` | dicek tiap tick termal (~2 s); terapkan bila estimasi menyimpang > 1,5% terus-menerus ≥ 5 menit; langkah maks 0,03; dijepit ke rentang slider; nonaktif saat DEMO/replay |
| Penjadwal YOLO adaptif | `pipeline/YoloScheduler.kt`, `AdasPipeline` | N = max(ceil(EMA(pre+infer) / (periode frame·0,6)), N_termal), maks 8, hysteresis turun 20%; termal CRITICAL = mati; HUD `YOLO … · 1/N` |
| A/B model di PC | `scripts/compare_models.py` | pre/post-proses identik YoloEngine; GT dari label YOLO (`--labels`) atau model pertama sebagai referensi; P/R/F1 per kelas @IoU 0,5, latensi PC, `--csv` |

- Hasil uji `compare_models.py` (71 gambar val road8, label pseudo yolov8x): F1 v8n-416 0,617 · v8n-640 0,675 · 11n-416 0,609 → v8n-416 tetap default; 640 hanya bila latensi di TS10s memadai.

### 10.10 Optimasi di perangkat (v0.7.0, 2026-12-06)
Benchmark `YoloBenchActivity` (build **debug** saja, `app/src/debug/`; `adb shell am start -n com.customadas.teslakw/com.customadas.YoloBenchActivity --es models "a.tflite,b.tflite"`), app utama ditutup, median 20 run:

| Model | GPU sustained | GPU fast-single | XNNPACK terbaik | NNAPI |
|---|---|---|---|---|
| yolov8n_int8_416 | **64,5 ms** | 68,9 | 220 (6 thread) | 325 (CPU referensi) |
| yolov8n_int8_640 | 128,2 | 139,1 | 520 | 772 |
| yolo11n_int8_416 | 62,9 | 68,6 | 231 | 305 |

- GPU satu-satunya backend layak (XNNPACK 32-bit tanpa dotprod lambat). v8n ≈ 11n di GPU → v8n-416 tetap default.
- `YoloEngine`: GPU `SUSTAINED_SPEED` + `setSerializationParams(codeCacheDir, cacheToken(model, bytes))` →
  init GPU **20 s → 0,3 s** setelah run pertama. Kompilasi kernel GPU juga memblokir `startPreview` native kamera
  (kunci driver), jadi cache ini sekaligus membuat kamera mulai ~2 s setelah app dibuka.
- `AdasPipeline`: YOLO di thread **YoloWorker** sendiri (asinkron, `ring.copyLatest`, hasil via `latestDets`,
  basi > 1 s diabaikan). Laju YOLO dibatasi latensinya sendiri; jarak minimum hanya N_termal × periode frame.
  `YoloScheduler(duty = 1.0)` tetap menghitung "1/N" untuk HUD. Bug hysteresis v0.6 diperbaiki (dulu macet di N tinggi
  setelah inferensi pertama lambat; kini turun satu tingkat per update bila EMA ≤ 0,8·(N−1)·budget).
- Kamera baru dibuka setelah init YOLO selesai (maks 45 s): kompilasi kernel GPU + `startPreview` bersamaan →
  baca USB gagal → libuvccamera-lib memanggil `DetachCurrentThread` di thread Java → **abort**.
- **F-Vision (`com.fvision.camera`) TIDAK boleh jalan bersamaan**: ia bisa menyala sendiri saat dashcam
  ter-enumerasi ulang dan berebut USB → baca gagal → abort yang sama (crash loop). Matikan/force-stop F-Vision.
- Setelah proses dimatikan paksa saat streaming, `startPreview` native bisa menunggu ~10 s (normal ~0,6 s).
- Hasil (parkir, WARM, tanpa F-Vision): kamera 14,6 fps stabil · YOLO 3 → **~7,2 fps** (batas termal WARM 1/2) ·
  ADAS 6,5 → **~9,8 fps** · pipe = fps kamera; latensi YOLO dalam app 65–130 ms (GPU berbagi dengan render 3D 27 fps).
- Ayunan fps kamera 14,6 ↔ ~10 sebelumnya disebabkan F-Vision yang ikut membaca dashcam.

### 10.11 Optimasi "seimbang" (v0.8.0, 2026-12-06) — belum diuji di perangkat
| Perubahan | File | Catatan |
|---|---|---|
| Worker menunggu frame baru | `camera/FrameRingBuffer.kt` (`latestSequence`, `awaitNewer`, `write` → notifyAll), `pipeline/AdasPipeline.kt` | ganti polling 4 ms; YoloWorker cek nomor urut SEBELUM `copyLatest` (tidak menyalin 1,38 MB sia-sia) |
| Decode output | `yolo/YoloEngine.kt` | `FloatBuffer` view sekali di init |
| Batas laju render | `render/FrameRateLimiter.kt`, `BirdEyeView.kt`, `camera/CameraPreviewView.kt` | Choreographer, WHEN_DIRTY; 3D & pratinjau native 20 fps (data ~15 Hz); smoothing renderer berbasis dt |
| Termal | `util/ThermalMonitor.kt` | hysteresis 2 °C (turun bila < ambang−2); render fps NORMAL/WARM 20 · HOT 15 · CRITICAL 10 |
| HUD | `ui/HUDOverlay.kt`, `MainActivity.buildHud` | animasi kedip hanya saat LDW/FCW aktif; statistik dibulatkan → recomposition hanya bila berubah |
| Input YOLO persegi panjang | `YoloPreprocessor`, `cpp/native-bridge.cpp` (dstW/dstH), `yolo/YoloGeometry.kt`, `scripts/export_yolo.py --rect`, `compare_models.py` | 256×416 / 384×640 untuk frame 16:9 (padding 44% → ~3%); output Ultralytics dinormalisasi per sumbu |

- A/B PC pada road8 dipotong 16:9 (49 gbr): F1 416 0,571 · 256×416 0,555 · 640 0,623 · 384×640 0,623; latensi PC
  31 / 25 / 52 / 38 ms. **Default tetap v8n-416**; urutan `MODEL_CANDIDATES`: 416 → 384×640 → 640 → float → 11n → 256×416.
  Kalibrasi INT8 coco128 vs road8: hasil identik.
- Semua `.tflite` di assets WAJIB ada di `MODEL_CANDIDATES` (bila tidak, pilihan di Pengaturan diam-diam jatuh ke
  default) — dijaga `ModelCandidatesTest`.
- Verifikasi perangkat (daftar di `docs/STATUS.md`): YoloBench 3 model + STATS 5 menit vs v0.7.0.
- **v0.8.1 bentuk objek 3D** (`render/ObjectShapes.kt`): tiap kelas disusun dari beberapa instance kotak yang sama
  (1 draw call, tanpa alokasi): mobil = badan+kabin+4 roda+lampu belakang · truk = kabin+muatan+3 gandar · bus =
  badan+pita jendela+2 gandar · orang = kaki+badan+lengan+kepala · motor/sepeda = 2 roda+rangka+pengendara ·
  lampu lalu lintas = tiang+rumah+3 lampu · rambu stop = tiang+pelat segi delapan+strip putih. lowPoly (HOT/CRITICAL)
  = 1 kotak per objek. `MAX_INSTANCES` 128 → 512. Dijaga `ObjectShapesTest`.
  Mobil ego = **Mazda 2 DE 2010 hatchback putih** (`ObjectShapes.egoMazda2`, sesuai foto mobil pengguna; P×L×T
  3,885×1,695×1,475 m): garis jendela tinggi, pilar B & spion hitam, pilar C putih, spoiler + lampu rem ketiga, lampu
  belakang mendatar melingkar ke samping, bemper + diffuser hitam, velg silver; 25 bagian, tanpa alokasi. Pratinjau
  render PC (z-buffer, kamera sama): `docs/preview/*.png`. Puncak kotak yang sejajar = z-fighting (atap sempat tak terlihat).

### 10.12 UI berkendara 3D (v0.9.0, 2026-12-06) — belum diuji di perangkat
| Fitur | File | Catatan |
|---|---|---|
| Tema siang/malam | `render/RenderPalette.kt`, `util/SunCalc.kt`, `AppPrefs.themeMode` | OTOMATIS (terbit/terbenam dari GPS; tanpa GPS 06–18) / TERANG / GELAP; renderer `palette` volatile, HUD `HudPalette` |
| Kamera 3D | `BirdEyeRenderer.CAM_REAR` (0,−13,9 → 0,16,0) / `CAM_TOP` (0,−4,32 → 0,12,0), `AppPrefs.viewMode` | transisi ~0,5 s; **lens shift** (frustum oblik): X = lebar panel peta (0,30), Y = `LENS_SHIFT_Y` 0,24 → ego di atas bar bawah & di tengah area kanan peta; dijaga `CameraPresetTest` |
| Jalan OSM di 3D | `map/OverpassClient.kt`, `map/RoadGeometry.kt`, `map/MapRoads.kt` | Overpass `highway=*` per sel 0,01°, cache `filesDir/maps` 30 hari, prefetch 3×3, unduh maks 1/20 s (ditunda saat HOT); pita jalan + tepi + tutup simpang, radius 600 m, maks 150 000 verteks; VBO statis, per frame hanya matriks model (−heading, −posisi, ekstrapolasi GPS); jalan sintetis hanya bila tanpa peta |
| Panel peta | `ui/MapPanel.kt` (osmdroid 6.1.18, Java murni) | 30% kiri, heading-up, zoom 17, tile malam di-invert, sembunyi saat HOT/CRITICAL |
| HUD | `ui/HUDOverlay.kt` | kecepatan besar tengah atas + titik status; bar bawah: jarak depan, kecepatan relatif, objek, YOLO fps, Tampak belakang/atas, Kamera, ⋯ (menu DEMO/YOLO/ADAS/PETA/Pengaturan + status teknis) |

- Izin `INTERNET` + `ACCESS_NETWORK_STATE` hanya untuk peta. **Privasi**: koordinat (bbox sel) terkirim ke Overpass/tile OSM; User-Agent generik; matikan lewat Pengaturan → Peta OSM.
- `SpeedProvider` kini juga menyimpan lat/lon/bearing (bearing hanya ≥ 5 km/h).
- Pratinjau PC: `docs/preview/v09_{day,night}_{belakang,atas}.png` (jalan OSM nyata sekitar Bundaran HI, z-buffer, kamera & palet sama dengan app; HUD = tiruan PIL).

### 10.13 Navigasi gabungan (v1.0.0, 2026-12-06) — belum diuji di perangkat
| Bagian | File | Catatan |
|---|---|---|
| Cari tujuan | `nav/GeocodeClient.kt`, `nav/PlaceStore.kt`, `ui/NavSheet.kt` | Nominatim (`countrycodes=id`, viewbox ±0,5°, maks 1/s, hanya saat tombol CARI); favorit Rumah/Kantor + 10 terakhir di `filesDir/nav/places.json`; mengetik hanya < 5 km/h |
| Rute | `nav/RouteClient.kt`, `nav/Route.kt` | OSRM FOSSGIS `routing.openstreetmap.de/routed-car` (polyline6, steps, `bearings` arah mobil); langkah lurus/`new name` dibuang; instruksi Indonesia |
| Pencocokan | `nav/RouteTracker.kt` | proyeksi ke segmen dalam jendela −3..+80 segmen, penalti arah berlawanan (25 m) + selisih jarak-sepanjang-rute (0,02) → jalan bolak-balik aman; keluar rute > 40 m ≥ 5 s pada ≥ 10 km/h → rute ulang maks 1/20 s (tidak saat HOT); tiba < 30 m |
| Garis 3D | `nav/RouteGeometry.kt`, `BirdEyeRenderer.drawRoute` | pita 2,4 m z 0,008 + tutup sambungan (30 verteks/segmen) + panah putih per langkah (15 verteks); VAO/VBO ke-4/6, upload hanya saat rute baru; gambar sisa rute ±800 m; pose ego kini relatif origin pose sendiri (`updatePose` + `egoModel`) dipakai jalan peta & rute; garis digeser halus ke bawah ego (offset proyeksi ≤ 12 m: derau GPS / sumbu jalan OSM vs lajur) |
| Google Maps / Waze | `nav/NavNotificationListener.kt`, `nav/ExternalNav.kt` | `NotificationListenerService` (paket gmaps/waze, ongoing/navigation); jarak regex m/km (koma/titik), instruksi = field berkata belokan, jalan dari "ke/menuju/onto", ikon `largeIcon` 128 px diwarnai ulang; hanya di memori. Izin: Akses notifikasi atau `adb shell cmd notification allow_listener com.customadas.teslakw/com.customadas.nav.NavNotificationListener` |
| Gabung | `nav/NavMerge.kt`, `nav/NavigationManager.kt` | kartu = eksternal bila segar (< 6 s) selain itu OSM; ETA/sisa & garis = OSM; nama jalan beda > 30 s → garis diredupkan ("rute berbeda"); thread "Nav" 5 Hz + "NavNet" untuk unduhan |
| Suara | `nav/NavVoice.kt`, `VoicePlanner` | TTS id-ID, 500 m (≥ 60 km/h) / 200 / 50 / sekarang, sekali per langkah; diam bila Google Maps/Waze memandu; audio focus MAY_DUCK; FCW kritis memotong suara (`AlertSounder.onCritical`) |
| HUD | `ui/NavCard.kt`, `HUDOverlay`, `MapPanel` | kartu belokan kiri atas (aksen < 100 m); bar bawah: tiba + sisa (YOLO fps pindah ke menu ⋯ saat navigasi), tombol Navigasi; panel peta: polyline rute + penanda tujuan, zoom 17,5/16,5/16 menurut kecepatan |
| "Mulai + Google Maps/Waze" | `MainActivity.startNavigation` | `google.navigation:q=lat,lon&mode=d` / `waze://?ll=…&navigate=yes`; app dicoba kembali ke depan setelah 5 s (bisa diblokir aturan Android — kembali manual) |

- Prefs: `navVoice`, `navExternal`, `navApp` (Pengaturan → bawah Peta OSM, + status akses notifikasi). Manifest: listener service + `<queries>` gmaps/waze. versionCode 11.
- **Privasi**: teks pencarian, posisi awal, dan tujuan terkirim ke Nominatim/OSRM (OSM, User-Agent generik). Isi notifikasi Google Maps/Waze tidak disimpan/dikirim.
- Catatan: server OSRM FOSSGIS melaporkan `driving_side: right` untuk Indonesia (profil default) — rute tetap benar, bias putar balik bisa sedikit beda.
- Pratinjau PC: `docs/preview/v10_nav_{day,night}_{belakang,atas}.png` (rute OSRM nyata Jl. Teluk Betung → Bundaran HI → Monas), `v10_nav_sheet.png` (tiruan lembar navigasi; hasil cari ilustrasi).

### 10.14 Mode kartu homescreen + widget (v1.1.0, 2026-12-06) — belum diuji di perangkat
| Bagian | File | Catatan |
|---|---|---|
| Terdaftar sebagai app peta | `AndroidManifest.xml` | `MAIN` + `APP_MAPS` (dipilih di kartu peta launcher) · `VIEW geo:` (WhatsApp/kontak/browser); `screenOrientation` dihapus, `resizeableActivity=true`, `singleTask` tetap (1 instance kamera/pipeline/GL) |
| Tautan geo | `nav/GeoUri.kt`, `MainActivity.handleNavIntent` | `geo:lat,lon` / `geo:0,0?q=lat,lon(Label)` → langsung `nav.navigateTo`; `?q=teks` → lembar navigasi terbuka & langsung mencari (`NavSheet.initialQuery`); diabaikan saat recreate |
| Tata letak ringkas | `ui/LayoutMode.kt`, `HUDOverlay(compact)`, `NavCard(mini)` | kompak = lebar < 700 dp ∨ tinggi < 380 dp ∨ display bukan default; tanpa panel peta/bar bawah/PiP kamera/immersive; kecepatan kecil + kartu belokan mini kiri atas, ⛶ kanan atas (`setLaunchDisplayId(DEFAULT_DISPLAY)`), banner FCW tengah, pita LDW 40 dp |
| Kamera 3D kartu | `BirdEyeRenderer.lensShiftY` | `LENS_SHIFT_Y` 0,24 (penuh) / `LENS_SHIFT_Y_COMPACT` 0,10 (kartu), transisi halus; dijaga `CameraPresetTest.compactCard_*` (16:9, 3:2, 4:3) |
| Tetap jalan di latar | `MainActivity.onStart/onStop`, `AppPrefs.compactSeen` | render 3D onStart..onStop (bukan onResume/onPause — kartu multi-window bisa ter-pause tapi terlihat); service tidak dihentikan bila `backgroundMode` atau app pernah tampil kompak di proses ini; kompak pertama kali → `backgroundMode` dinyalakan sekali (catatan di Pengaturan) |
| Widget 4×2 | `widget/AdasWidgetProvider.kt`, `WidgetUpdater.kt`, `WidgetModel.kt`, `WidgetRenderer.kt`, `ui/ManeuverBitmap.kt`, `res/layout/widget_adas.xml`, `res/xml/widget_adas_info.xml` | kecepatan, jarak depan, panah+jarak+instruksi navigasi, pita status (hijau/kuning/merah), tema siang/malam; `AdasService` → tick 1 s main thread, kirim hanya bila `WidgetModel` (nilai tampil, dibulatkan) berubah & ada widget terpasang; service mati → "ADAS mati — ketuk untuk mulai"; ketuk = buka app |

- versionCode 12, `1.1.0-card`. Cara launcher TS10s menyematkan app: lihat §10.16 (task **freeform**, terverifikasi).
- Uji darurat tanpa launcher: `adb shell am start --windowingMode 5 -n com.customadas.teslakw/com.customadas.MainActivity` (freeform).
- Pratinjau PC: `docs/preview/v11_card_{day,night}_{800x450,640x480}.png`, `v11_card_*_atas.png`, `v11_widget.png` (tiruan).

### 10.15 Asisten pintar (v1.2.0, 2026-12-06) — belum diuji di perangkat
Koordinator `assist/AssistCenter.kt` (main thread 10 Hz, dimulai `AdasService`; menggantikan loop `AlertSounder`, yang kini hanya pemutar nada). Semua keputusan di kelas murni `assist/` (diuji JVM). Status HUD/widget: `AssistState` (immutable, dibulatkan).

| Fitur | File | Catatan |
|---|---|---|
| Batas kecepatan OSM | `assist/SpeedLimit.kt`, `map/LimitBuilder.kt`, `OverpassClient.limitsOf`, `MapRoads.limits` | tag `maxspeed[:forward/:backward]` + `oneway` (motorway/bundaran oneway tersirat) dari cache Overpass yang sudah ada — tanpa unduhan baru; ruas terdekat ≤ 20 m & selisih arah < 35° (arah terlarang oneway diabaikan → jalur paralel tidak tertukar); tampil setelah stabil 2 s, hilang setelah 5 s; ruas tanpa tag = tidak ada rambu (tidak menebak); lewat batas + toleransi (5 km/h) ≥ 3 s → nada + "Batas kecepatan 60", ulang ≥ 60 s; AssistCenter juga memanggil `mapRoads.update` (unduh hanya bila peta diizinkan) agar jalan di latar |
| Mobil depan sudah jalan | `assist/LeadDeparture.kt` | berhenti (< 3 km/h) ≥ 3 s dengan objek koridor ≤ 15 m → siaga; jarak naik ≥ 3 m dari minimum (atau hilang setelah > 8 m) selama 1,5 s, ego masih diam, FCW 0 → sekali; lepas > 5 km/h. `AdasEngine.stopGo` (= `adasGetStopGo()`, arti belum diketahui) dicatat di STATS `stopgo=` untuk dibandingkan |
| Suara peringatan | `util/Voice.kt` (dulu `nav/NavVoice.kt`), `assist/AlertPhrases.kt` | satu TTS bersama (dibuat AdasService): `speakUrgent` (FLUSH, memotong navigasi; navigasi diam 3 s sesudahnya) / `speak`; FCW kritis = nada berulang + sekali "Awas, rem!"; waspada & LDW = suara (nada bila TTS belum siap); `alertVoice` mati → perilaku v1.0 |
| Rekam kejadian | `assist/EventTrigger.kt`, `util/EventRecorder.kt` | pemicu: FCW masuk kritis, rem ≥ 3,5 m/s² (jendela 1–1,5 s, mulai ≥ 20 km/h, kecepatan OBD/GPS segar), tombol menu "SIMPAN KEJADIAN"; pra-buffer 10 s × 4 fps JPEG q70 di memori (40 slot, ±6 MB dialokasikan sekali) + 10 s sesudah (diperpanjang pemicu baru, maks 30 s); format sesi → Replay (daftar `kejadian/…`) & `session_view.py`; jeda saat HOT/CRITICAL & replay; simpan `eventKeep` (100) terbaru |
| Istirahat | `assist/FatigueMonitor.kt` | 2 jam menyetir (> 10 km/h; reset setelah berhenti 15 menit) lalu tiap 30 menit; ≥ 4 LDW dalam 10 menit pada ≥ 60 km/h (cooldown 20 menit); ditunda saat FCW |
| Perjalanan | `assist/TripTracker.kt`, `TripStore.kt` | mulai > 10 km/h, selesai diam ≥ 10 menit / service berhenti, < 300 m dibuang; jarak, waktu bergerak, rata-rata/maks, FCW, LDW, detik lewat batas, kejadian, istirahat → `filesDir/trips.jsonl` (200 terakhir) |
| Dataset pintar | `DatasetRecorder.smart/isHard`, `scripts/dataset_report.py` | selain interval, simpan frame sulit (≥ 3 motor / deteksi YOLO 0,25–0,5 / FCW waspada) maks 1 per 2 s, akhiran `_h.jpg`; laporan kecukupan data mentah & berlabel (stdlib) |
| UI | `HUDOverlay` (`LimitSign`, `InfoBanner`, REC), `SettingsScreen` tab 6 "Asisten", widget `w_limit` | angka kecepatan merah saat lewat batas; banner hijau/kuning/biru; menu ⋯: simpan kejadian + perjalanan berjalan |

- Prefs baru: `alertVoice`, `speedLimit`, `speedTolerance`, `leadDeparture`, `restReminder`, `eventRec`, `eventKeep`, `datasetSmart`. versionCode 13, `1.2.0-assist`.
- **Privasi**: tidak ada permintaan jaringan baru; perjalanan & kejadian hanya di perangkat.
- Fine-tune YOLO Indonesia butuh rekaman jalan: Rekam dataset (pintar) → `dataset_report.py --raw` → `autolabel.py` → tinjau → `dataset_report.py --labeled` → `colab_finetune.ipynb`.
- Pratinjau PC: `docs/preview/v12_{day_normal,night_over,day_lead,card_day_over,card_night_lead,assist_tab}.png` (tab Asisten = tiruan; di app satu kolom bergulir).

### 10.16 Uji perangkat v1.2.1 (2026-12-06, parkir)
- Layar TS10s = **2000×1200 @240 dpi (1333×800 dp)**, bukan 1920×720. Launcher `com.dofun.variety` membaca
  `/data/tw/custom_pip_app_name` (app peta pilihan) dan menampilkannya di kartu sebagai task **freeform**
  ±1078×697 px (719×465 dp, di atas ambang lebar) → `LayoutMode.isCompact(..., multiWindow)`: multi-window = kompak.
  Kartu hanya muncul bila proses app hidup (setelah install: buka app → HOME).
- Pindah ke kartu membuat ulang activity → `shownCompact` kini per proses (companion) + `onStop` menahan service bila
  `isInMultiWindowMode`. Sebelumnya service berhenti lalu mulai lagi saat YoloWorker masih kompilasi kernel GPU (20 s
  pertama setelah install) → `AdasPipeline.start` "ditunda" tanpa coba lagi → pipeline mati. Kini start tertunda
  menunggu worker lama di thread `PipelineStart` (maks 60 s) lalu mulai bila masih diinginkan.
- `MapRoads`: sel pusat diunduh dulu (`CELL_ORDER`) — dulu tetangga SW lebih dulu & Overpass 502 → jalan kosong.
- `EventRecorder`: kejadian tanpa frame (DEMO / kamera mati) dibuang; pra-buffer jeda saat DEMO.
- Terukur: kamera 15 fps · ADAS 10 fps (2–4 ms) · YOLO 7–8 fps (65–122 ms, WARM) · render 18 fps · 55–59 °C;
  `stopgo=0` saat parkir; tautan `geo:` → rute OSRM 25,8 km + kartu belokan mini; FCW DEMO → kejadian dipicu.
- Belum: suara TTS/rambu batas/mobil depan jalan/istirahat butuh uji jalan.
- **Terbuka — jalan OSM tidak tampak di 3D**: STATS `map=3` (mesh terunggah & digambar), jalan terdekat 11 m
  (`MapRoads` log `terdekat N m`), tetapi tidak ada piksel jalan di Tampak belakang maupun atas. Pengaturan VAO/VBO,
  pose (tanpa NaN), matriks model & urutan gambar sudah diperiksa. Langkah berikut: cetak clip-space verteks terdekat
  di `drawMap`. (Saat `mapEnabled` mati `map=1` → jalan sintetis, itu normal.) STATS `map=`: 0 tanpa pose · 1 tanpa
  sumber · 4 mesh belum ada · 2 mesh kosong · 3 tergambar.
- Kabut jalan peta & rute kini memakai kedalaman ego-forward (`uFogAxis`, baris y matriks model); dulu sumbu utara mesh.

### 10.17 v1.2.2 (2026-12-06) — belum diuji di perangkat (mobil mati)
| Perbaikan | File | Catatan |
|---|---|---|
| PiP kamera tidak menutupi ego | `ui/PipLayout.kt`, `MainActivity` | dulu 480×270 dp kiri bawah → di 1333×800 dp + panel peta menutupi ego; kini **kanan atas**, lebar = ruang kanan blok kecepatan (±210 dp dari tengah area 3D), 200–480 dp, 16:9 (dengan peta 241×135 dp, tanpa peta 441×248 dp). Dijaga `CameraPresetTest.cameraPip_clearOfEgoSpeedAndMap` (proyeksi ego vs PiP, 1333×800 & 1280×480) |
| Rasio 5:3 diuji | `CameraPresetTest` | `FULL_ASPECTS` + 2000/1200; kartu + 5:3 |
| Rute bertahan saat proses mati | `nav/ActiveNav.kt`, `NavigationManager` | tujuan → `filesDir/nav/active.json` (tulis atomik) saat mulai; dihapus saat stop/tiba/GPS habis/gagal rute biasa; `start()` memulihkan bila < 6 jam → rute dihitung ulang dari posisi kini; gagal unduh saat pemulihan → coba lagi tiap 20 s (tak dibuang), tunggu GPS 10 menit (biasa 2). Hanya OSM yang dilanjutkan (Google Maps/Waze melanjutkan sendiri). Dijaga `ActiveNavTest` |

- versionCode 15, `1.2.2-assist`; 140 unit test. Pratinjau: `docs/preview/v122_pip_{peta,tanpa_peta}.png` (screenshot TS10s asli + kotak PiP lama/baru dari rumus `PipLayout`).
- Crash Compose (`Stack.pop` index −1 saat recompose) saat pindah kartu ↔ layar penuh: `return@Column` di `NavCard`
  (`mini` berubah) & `NavSheet` → diganti blok if/else. **LARANGAN**: return awal (`return@Column/Row/Box…`) di lambda
  composable inline (compiler Compose 1.5.10). Diuji 11× pindah tata letak tanpa crash.
- Dialog crash app vendor head unit (bukan app ini) bisa muncul berulang; cek crash app ini lewat `adb logcat -b crash`.

### 10.18 UI modern v1.3.0 (2026-12-06) — belum diuji di perangkat
Desain disetujui dari pratinjau PC `docs/preview/v13_*` (2000×1200: layar penuh siang/malam, tampak atas, kartu, banding v1.2).

| Bagian | File | Catatan |
|---|---|---|
| Langit & tanah gradien, vinyet | `assets/shaders/screen_{vertex,fragment}.glsl`, `BirdEyeRenderer.drawSky/drawVignette`, `RenderPalette.skyTop/ground/vignette` | segitiga layar penuh `gl_VertexID` (VAO kosong ke-5), tanpa VBO; cakrawala = proyeksi titik 5 km di depan; warna cakrawala = kabut (`bg`); vinyet berpusat di area 3D (`curShiftX`), mati saat lowPoly |
| Alpha per-verteks | `vertex.glsl` | `aShade < 0` → alpha × −aShade (rgb tanpa shading). **−0,0 dibaca shade 0 = hitam opak** → pakai `ALPHA_ZERO` 0,001 |
| Karpet memudar + tepi lembut | `buildDynamic` (`carpetFade`, `carpetBand`) | habis di 36 m (dulu 45 m tegas), tepi 0,3 m; pita lajur ADAS memudar sampai 50 m |
| Bayangan ego, sorot mobil depan | `softEllipse`, `drawLeadGlow` | kipas + cincin 32 segmen; glow digambar SESUDAH objek (bagian di bawah bodi tertutup depth); warna rute / oranye / merah sesuai FCW; `MAX_DYN_VERTS` 3072 |
| Tag mobil depan | `BirdEyeRenderer.leadFx/leadFy`, `HudState.leadFx/Fy`, `HUDOverlay.LeadTag` | pemilihan = `HudState.leadOf` (koridor ±1,6 m, terdekat); titik atap diproyeksikan → pecahan layar, dibulatkan 1/400; HUD menganimasikan 120 ms; disembunyikan saat banner FCW |
| HUD layar penuh | `ui/HUDOverlay.kt`, `ui/HudIcons.kt` | kecepatan melayang (sans-serif-condensed tebal, angka tabular `tnum`, glow) + scrim gradien atas; titik status hanya bila bermasalah (`ProblemChips`: DEMO/REPLAY, ADAS, Kamera, GPS, suhu ≥ WARM, REC); dock bawah = tiba/sisa/menit + ikon bulat (belakang/atas, Navigasi, Kamera, [Peta], ⋯) — jarak & km/h rel pindah ke tag |
| Kartu belokan | `ui/NavCard.kt`, `ui/NavText.kt` | kartu biru solid + bayangan; judul = nama jalan ringkas ("Jl. …"), sub-judul = instruksi tanpa "ke/menuju/melalui <jalan>" (+ status / sumber eksternal). Dijaga `NavTextTest` |
| Mode kartu | `CompactHud` | kecepatan melayang + rambu kiri atas, kartu belokan mini tengah atas (≥ 560 dp, selain itu di samping kecepatan), tombol ⛶ kaca, satu titik masalah, tag kecil |

- Semua shader lulus `glslc` (NDK shader-tools; diuji sebagai `310 es` karena SPIR-V) — belum dikompilasi driver Mali.
- Biaya tambahan render: 2 pass layar penuh (langit selalu, vinyet bukan lowPoly) + ±600 verteks dinamis.
- versionCode 16, `1.3.0-ui`.

### 10.19 UX v1.3.1 (2026-12-06) — belum diuji di perangkat
| Bagian | File | Catatan |
|---|---|---|
| Tema siang↔malam halus | `RenderPalette.copyOf/blendToward`, `BirdEyeRenderer.pal` (`THEME_RATE` 1,5/s), `HUDOverlay.animatedHudPalette` (2 s) | palet kerja dicampur per frame tanpa alokasi; konstanta DAY/NIGHT tidak diubah. Dijaga `RenderPaletteTest` |
| Peringatan lebih jelas | `BirdEyeRenderer`, `HUDOverlay.AlertEdges/FcwBanner` | sisi lajur LDW lebar 0,45 m berkedip 1,6 Hz; ekor jarak putus-putus ego → bemper belakang mobil depan (warna rute/oranye/merah); glow berdenyut 3 Hz saat FCW kritis; objek > 25 m memudar ke latar; tepi layar merah/oranye (56 dp, kartu 28 dp); banner "REM!" / "JAGA JARAK" |
| Gestur area 3D | `HUDOverlay.GestureLayer` | ketuk = tutup menu · ketuk ganda = tampak belakang/atas · tahan = simpan kejadian · usap ke atas ≥ 90 dp = navigasi |
| Kunci saat berkendara | `DRIVE_LOCK_KMH` 5, `MenuSheet`, `MapPanel` | > 5 km/h: menu hanya "Simpan kejadian" (+ DEMO bila aktif) + teks "Menu lengkap tersedia saat mobil berhenti"; peta tidak bisa digeser; pegangan lebar peta hanya saat berhenti |
| Panel peta | `MapPanel`, `AppPrefs.mapWidthFrac` (0,22–0,45, default 0,30), `MainActivity` (`lensShiftX = mapFrac`) | geser peta → lepas ikuti + pil "Kembali ke posisi"; ikuti lagi setelah 20 s atau > 10 km/h; lebar disimpan |
| Umpan balik sentuh | `Modifier.pressable`, `rememberClickSound` | skala 0,9 + `FX_KEY_CLICK` 0,6; label dock tampil 4 s setelah dibuka |
| Kartu belokan | `NavCard` | membesar 1,05 & warna "dekat" < 100 m, panah berdenyut, ganti langkah = geser + pudar (`AnimatedContent`) |
| Layar pembuka | `HUDOverlay.Splash` | sampai kamera STREAMING / DEMO / replay, maks 30 s, ketuk = lewati |

- **Nama tampilan app = "Lajur"** (launcher, widget, notifikasi, layar pembuka, akses notifikasi "Lajur navigasi"). ID paket `com.customadas.teslakw`, folder `/sdcard/CustomAdas/…`, tag log & User-Agent TIDAK diganti (data tersimpan, skrip & perintah adb bergantung padanya).
- Teks menu tanpa glyph simbol (✓ ▸ tidak ada di semua font ROM): status pil = warna, "Diagnostik ›".
- versionCode 17, `1.3.1-ui`; 146 unit test. Pratinjau: `docs/preview/v131_{fcw_kritis_malam,ldw_kiri_siang_label,menu_berhenti_siang,menu_berkendara_malam,pembuka_malam}.png`.

### 10.20 Pola kit Figma v1.4.0 (2026-12-06) — belum diuji di perangkat
Rujukan: kit komunitas Figma bertema dasbor mobil listrik (hanya pola tata letak; tanpa logo/foto/nama merek, gambar Figma tidak disimpan di proyek). Disetujui dari pratinjau `docs/preview/v14_*`.

| Pola | File | Catatan |
|---|---|---|
| F1 skala huruf tetap | `ui/HudType.kt` | 46/36/28/24/18/16/14/12 sp; semua `fontSize` HUD/NavCard/MapPanel/NavSheet/Pengaturan memakai `HudType.*`; angka kecepatan 84 sp tetap. Dijaga `HudTypeTest` |
| F2 kartu belokan netral | `ui/NavCard.kt` | latar `pal.card` + teks gelap/terang; biru (`navCardNear`) + teks putih hanya < 100 m; lebar ≤ `NavCardLayout.maxWidthDp` (tidak menutupi angka kecepatan). Dijaga `NavCardLayoutTest` |
| F3 "lalu ↱ jalan · 400 m" | `nav/NavMerge.thenStep`, `NavState.then`, `NavCard.ThenRow` | langkah sesudah langkah berikut (lewati DEPART), hanya bila ≤ 3 km; hanya rute OSM (Google Maps/Waze = null); tidak di kartu mini. Dijaga `ThenStepTest` |
| F4 tujuan cepat | `nav/QuickDest.kt`, `MapPanel.QuickDestCard`, `MainActivity` | kartu "Mau ke mana? / Rumah \| Kantor" di panel peta saat tidak navigasi & peta mengikuti; jarak = garis lurus lokal (**tanpa permintaan jaringan**); favorit belum diatur → buka lembar navigasi. Dijaga `QuickDestTest` |
| F5 Akhiri navigasi | `HUDOverlay.EndNavPill`, `HudActions.onStopNav` | pil merah di dock saat navigasi; ketuk 1 = "Yakin?" (3 s), ketuk 2 = `nav.stopNavigation()` |
| F6 Pengaturan | `ui/SettingsScreen.kt`, `ui/SettingsCatalog.kt` | sidebar 8 grup (Peringatan, Asisten, Tampilan, Peta & navigasi, Kecepatan (OBD), Rekaman & data, Kalibrasi kamera, Sistem) + pencarian kata kunci (tanpa beda huruf/tanda baca); baris sakelar + keterangan, pilihan bersegmen (sensitivitas Rendah/Sedang/Tinggi, kecepatan minimum Selalu/30/50/60/80 — nilai lama dibulatkan ke pilihan terdekat), "Uji peringatan (DEMO)"; tema ikut HUD; kalibrasi 4 langkah = segmen di grup Kalibrasi; draft → Simpan (logika sama). Dijaga `SettingsCatalogTest` |

- Ikon baru `HudIcon.HOME/WORK/CLOSE`. `HudButton` lama tidak dipakai lagi oleh Pengaturan (dibiarkan).
- versionCode 18, `1.4.0-ui`; 161 unit test.

### 10.21 v1.5.0 (2026-12-06) — belum diuji di perangkat
**Laporan pengguna**: cari alamat di lembar navigasi "tidak muncul apa-apa" (TS10s, sore 2026-12-06). Penyebab yang ditemukan di kode/uji PC:
1. Alamat lengkap gaya Google ("Jl. … No. 10, RT.1/RW.2, …, Kec. …, Kota …, … 12730") → Nominatim **0 hasil**; "Jalan Kemang Raya, Jakarta" → 6 hasil (diuji langsung ke Nominatim).
2. `setDecorFitsSystemWindows(false)` tanpa `imePadding`/`adjustResize` → keyboard menutupi daftar hasil; keyboard tidak ditutup setelah CARI.
3. Kunci ketik `speed ≥ 5` tanpa hysteresis → derau GPS saat parkir membuat kolom ketik aktif/nonaktif (keyboard tertutup sendiri); saat terkunci `search()` diam tanpa pesan.

| Perbaikan / pola | File | Catatan |
|---|---|---|
| Variasi alamat | `nav/GeocodeQuery.kt`, `GeocodeClient.searchSmart` | asli → bagian bersih (tanpa No./RT/RW/kode pos/awalan Kec./Kota/Kab./DKI, Jl.→Jalan, Gg.→Gang) → jalan + bagian terakhir → jalan saja; maks 4 permintaan (1/s); berhenti di HTTP 4xx. Dijaga `GeocodeQueryTest` |
| Pesan galat | `RouteClient.httpGetDetailed/errorText` | "HTTP 403", "tidak ada internet / DNS", "SSL gagal — cek jam & tanggal head unit", dst. (tanpa URL/isi) |
| Lembar navigasi | `ui/NavSheet.kt`, manifest `adjustResize` | keyboard ditutup saat cari, `imePadding`, hysteresis kunci ketik 8/5 km/h (`NavSheetRules`, dijaga `NavSheetRulesTest`), pesan bila kosong/terkunci, "Hasil untuk "…"" bila variasi dipakai; tidak ketemu → tombol "Cari "…" di Google Maps/Waze" (`MainActivity.externalSearch`, `google.navigation:q=teks` / `waze://?q=teks`; teks hanya dikirim ke app itu bila tombol diketuk) |
| Banner FCW di atas kartu | `HUDOverlay` | kartu belokan kini digambar sebelum blok tengah (v1.4: kartu lebih lebar menutupi sebagian "REM!" / "JAGA JARAK") |
| G1 daftar belokan | `NavMerge.upcoming`, `NavState.upcoming`, `NavCard.StepList` | ketuk kartu → maks 5 belokan (jarak dari mobil, judul, sub-judul; ARRIVE = nama tujuan), Akhiri + tiba/sisa/menit; tutup sendiri 15 s; Akhiri di dock disembunyikan selama terbuka; hanya rute OSM. Dijaga `UpcomingStepsTest` |
| G2 kompas + zoom peta | `MapPanel` (`MapZoom`), `AppPrefs.mapNorthUp` | kompas selalu tampil (ketuk = Arah ↔ Utara, hanya saat berhenti; panah ego diputar saat utara-di-atas); zoom ± hanya saat berhenti, −3..+2 dari zoom otomatis, kembali setelah 20 s atau > 10 km/h. Dijaga `MapZoomTest` |
| G3 jam | `HUDOverlay.HudClock`, `ui/ClockText.kt` | "HH.mm" kanan atas area 3D (status bar disembunyikan di layar penuh); di bawah PiP kamera bila tampil |
| G4 Pengaturan dijeda | `MainActivity` | kecepatan nyata (`pipeline.egoSpeedKmh`, bukan DEMO) ≥ 8 km/h → Pengaturan diperkecil ke 0 (tetap tersusun → draft tidak hilang), keyboard ditutup, pil "Pengaturan dijeda saat berkendara"; < 5 km/h → tampil lagi |
| G5 stepper | `SettingsScreen.Stepper`, `StepperSpec` | toleransi batas (0–15, langkah 1), simpan kejadian (20–300, langkah 10; nilai lama dibulatkan). Dijaga `StepperSpecTest` |

- `ClockText` terpisah dari `HUDOverlay.kt` karena inisialisasi statis HUDOverlayKt memuat `Typeface` Android (gagal di unit test JVM).
- versionCode 19, `1.5.0-ui`; 176 unit test. Pratinjau: `docs/preview/v15_*` (galeri `docs/preview/galeri_ui.html`).

### 10.22 Model 3D bersudut tumpul v1.6.0 (2026-12-07) — belum diuji di perangkat
Permintaan pengguna: model 3D "jangan terlalu kotak". Disetujui dari pratinjau `docs/preview/v16_{ego_siang,depan_malam,campuran_siang}.png`.

| Bagian | File | Catatan |
|---|---|---|
| Mesh sudut tumpul | `render/RoundedBoxMesh.kt` | cube-sphere: tiap muka grid 6×6 (`SEG` 2 → 4 segmen per lengkung 90°), 216 verteks + 24 verteks kubus lowPoly, 300 + 12 segitiga; per verteks pos(σ·0,5, z∈{0,1}) + normal satuan + shade (muka datar = shade kubus lama); lilitan CCW dicek saat dibangun (GL_CULL_FACE). `place()` = cermin CPU vertex shader. Dijaga `RoundedBoxMeshTest` (ukuran sama dengan kotak, sudut benar-benar bulat, semua segitiga menghadap keluar, tepi muka bertemu, runcing hanya puncak) |
| Shader | `assets/shaders/vertex.glsl` | atribut baru 5 `aNormal` (per verteks), 6 `aRound` (radius per sumbu), 7 `aTaper` (susutX, susutY, geserY puncak); `R = min(aRound, aScale/2)·uRound`; `world = inner + aNormal·R + offset`. Atribut 5–7 tidak di-enable di VAO lain → nilai default 0 → geometri jalan/lajur/rute tetap `aPos·aScale + aOffset` |
| Instance | `render/ObjectShapes.kt` | `INST_FLOATS` 10 → **16** (+ rx, ry, rz, susutX, susutY, geserY); `rbox(...)` radius per bagian, `box(...)` = otomatis min(0,06 m, 25 % sisi terpendek); `tire()` = silinder (radius d/2 di bidang y-z, pinggir 0,04); kepala & helm = bola; tiang lampu = silinder; lampu lalu lintas = cakram. Ego: kaca meruncing (samping 12 %, kaca depan ±45° lewat `GLASS_SY/GLASS_DY`, belakang hampir tegak), atap & pilar B/C mengikuti puncak kaca |
| Renderer | `render/BirdEyeRenderer.kt` | stride mesh 28 B, `uRound`; normal = 300 segitiga per bagian, **lowPoly (HOT/CRITICAL) = kubus 12 segitiga** (`uRound` 0, rentang IBO terakhir) |

- Biaya GPU: ±25 bagian ego + ±8 per objek → ±130 instance × 216 verteks ≈ 28 rb verteks/frame (dulu ±3 rb); diperkirakan kecil untuk Mali-G52 pada 20 fps, tetapi **cek STATS render fps & suhu** di TS10s. Bila berat: turunkan `SEG` ke 1 (96 verteks per bagian).
- Shader lulus `glslc --target-env=opengl` (belum dikompilasi driver Mali). versionCode 20, `1.6.0-ui`; 186 unit test.
- **v1.6.1 LOD jarak** (`render/ObjectLod.kt`, `BirdEyeRenderer.drawObjects/drawBoxes/setupBoxVao`): objek > 27 m dari ego (kembali dekat < 23 m, hysteresis per track `smFar`) digambar sebagai kubus 24 verteks lewat VAO 5 + VBO instance 6 (mesh/IBO sama, `uRound` 0); ego & objek dekat tetap sudut tumpul; lowPoly = semua lewat jalur kubus. 2 draw call instanced. Adegan pratinjau: 15 120 → 8 592 verteks (`docs/preview/v161_lod_siang.png`, nyaris tak beda). Dijaga `ObjectLodTest`. versionCode 21, `1.6.1-ui`; 189 unit test.

### 10.23 Lampu mobil + cuaca v1.7.0 (2026-12-07) — belum diuji di perangkat
Permintaan pengguna: "bila lampu mobil nyala maka tampilannya lampu jg menyala" + "kalo cuacanya hujan dilayar jg ikut hujan … terapkan untuk seluruh jenis cuaca". Pratinjau `docs/preview/v17_*.png` (gabungan `v17_cuaca_semua.png`).

| Bagian | File | Catatan |
|---|---|---|
| Lampu otomatis | `assist/Headlights.kt`, `AdasPipeline.frameLuma`, `MainActivity` (10 Hz) | head unit tidak bisa membaca saklar lampu mobil → OTOMATIS = malam (SunCalc) ATAU kamera gelap (rata-rata Y grid 40×24, 1×/s; gelap < 55 selama 2 s, terang > 85 selama 5 s → terowongan/parkiran); NaN (DEMO/kamera mati) = hanya malam; Pengaturan: Otomatis / Nyala / Mati. Dijaga `HeadlightsTest` |
| Lampu di 3D | `ObjectShapes` (`lit`, `LIT_R/G/B`, `HEAD_LIT` > 1 = memancar), `BirdEyeRenderer.headBeam` | lampu belakang semua mobil + ego menyala; ego 2 lampu depan (27 bagian) + sorot jalan 28 m (12 langkah × 3 pita, alpha malam 0,38 / siang 0,12) + 2 cahaya merah di belakang; transisi halus `lightAmt`. Dijaga `ObjectShapesLitTest` |
| Data cuaca | `weather/Weather.kt`, `WeatherMonitor.kt` | Open-Meteo `current=precipitation,rain,showers,weather_code,visibility`; kode WMO → `WeatherFx` (sky, rain, snow, fog, cloud, storm) + label HUD; presipitasi > 0,1 mm tanpa kode hujan → hujan; jarak pandang < 6/3/1 km → kabut 0,25/0,5/0,8; basi > 45 menit = cerah; jadwal tiap 10 menit, pindah sel 0,1° ≥ 60 s, gagal → 2 menit; thread "Weather". Dijaga `WeatherTest` |
| Efek layar | `screen_fragment.glsl` mode 2, `BirdEyeRenderer.drawWeather/drawSky/updateLightning` | selubung kabut + garis hujan miring 2 lapis + butiran salju + kilat (2 kilatan, jeda acak 4–14 s); mendung/kabut → langit atas kelabu; hujan → tanah lebih gelap; kabut jarak dipendekkan (`fogK` ≥ 0,25); 1 pass layar penuh hanya bila ada efek; mati saat lowPoly (HOT/CRITICAL) |
| UI | `HudState.weatherLabel`, `HUDOverlay.HudClock`, `SettingsScreen` (Tampilan) | label cuaca kecil di bawah jam; Pengaturan: "Lampu mobil di layar", "Efek cuaca" (Otomatis/Cerah/Mendung/Kabut/Hujan/Badai), sakelar "Cuaca internet (Open-Meteo)" |

- **Privasi**: permintaan jaringan baru (disetujui pengguna) — Open-Meteo menerima koordinat yang **dibulatkan ke 0,1° (±11 km)**, maks tiap 10 menit, User-Agent generik, tanpa kunci API; matikan lewat sakelar (efek tetap bisa dipilih manual).
- **Ikon app baru** (konsep A dari 4 usulan, dipilih pengguna): jalan perspektif + garis lajur biru bercahaya (lapisan alpha, vector tanpa blur) + mobil dari belakang dengan lampu rem merah; latar gradien `#101E3E → #05080F` (`drawable/ic_launcher_background.xml`, `aapt:attr`). Pratinjau `docs/preview/v17_ikon.png`.
- Prefs baru: `headlightMode`, `weatherMode`, `weatherEnabled`. versionCode 22, `1.7.0-ui`; 205 unit test. Shader lulus `glslc` (belum dikompilasi driver Mali).

### 10.24 Dua bahasa v1.8.0 (2026-12-07) — belum diuji di perangkat
Permintaan pengguna: bahasa Inggris di app, bisa diganti lewat Pengaturan, **default English**.

| Bagian | File | Catatan |
|---|---|---|
| Sistem bahasa | `util/I18n.kt` | `AppLang` EN/ID; `I18n.lang` = snapshot state Compose → composable yang memanggil `tr()` tersusun ulang sendiri saat bahasa diganti (tanpa recreate activity / surface GL); `fmt()` = `String.format` dengan locale bahasa (1.5 / 1,5); `clockPattern` HH:mm / HH.mm |
| Pengaturan | `AppSettings` (`language`, kunci `"language"`, default `LANG_EN`), `SettingsScreen` (Tampilan, paling atas: "Language / Bahasa"), `SettingsCatalog` (judul & kata kunci dua bahasa) | diterapkan di `AppSettings` init + `update` (setelah Simpan) |
| Suara | `util/Voice.kt` | `setLanguage` mengikuti `I18n.lang` sebelum tiap ucapan (`languageOk` = paket suara tersedia); `AlertPhrases` EN/ID |
| Navigasi | `RouteClient.instructionEn/instructionId`, `NavMerge`, `NavigationManager`, `GeocodeClient` (`accept-language` en,id / id) | instruksi dibuat saat rute diunduh → ganti bahasa berlaku di rute berikutnya; `NavText`/`ExternalNav` tetap membaca kata sambung & belokan Google Maps/Waze dalam KEDUA bahasa |
| Lainnya | HUD, menu, layar pembuka, NavSheet, NavCard, MapPanel, cuaca, widget, notifikasi service, status kamera/ADAS/YOLO/perekam | nama jalan, folder `/sdcard/CustomAdas/…`, tag log, kunci JSON tidak diterjemahkan |

- **Aturan**: setiap teks yang dilihat pengemudi ditulis dua bahasa di tempat dipakai: `tr("English", "Indonesia")`. `val` tingkat atas/objek yang memakai `tr()` WAJIB `get()` (bukan `const`/nilai sekali hitung). Tes JVM yang mengharapkan teks Indonesia memasang `I18n.lang = AppLang.ID` di `@Before` dan mengembalikan EN di `@After`; `I18nTest` menjaga sisi English.
- versionCode 23, `1.8.0-ui`; 212 unit test.

### 10.25 Rilis bertanda tangan v1.8.1 (2026-12-07)
- `app/build.gradle.kts`: `signingConfigs.release` dibaca dari file properti di LUAR repo (env `LAJUR_KEYSTORE_PROPERTIES`,
  atau `keystore.properties` di root yang di-gitignore; isi `storeFile/storePassword/keyAlias/keyPassword`). Tanpa file itu
  build rilis memakai kunci debug → repo publik & CI tetap build. Keystore pemilik: `%USERPROFILE%\.lajur\` (RSA 4096,
  alias `lajur`, sertifikat `CN=Lajur`, SHA-256 `1eb0a851…f71e`). **Hilang = rilis berikutnya tidak bisa jadi update** → cadangkan.
- Lint: hanya `ExpiredTargetSdkVersion` yang dimatikan (targetSdk 29 wajib, APK sideload); `lintVitalRelease` lain tetap jalan.
- APK rilis publik WAJIB dibangun dari klon `Lajur-public` (tanpa vendor/lisensi), lalu dicek: `unzip -l` tanpa
  `libAdasLib/libuvccamera-lib/libcrypto`/`.dat`, `apksigner verify --print-certs` = `CN=Lajur`. `publish_public.py` menolak `keystore.properties`.
- versionCode 24, `1.8.1`.

### 10.26 Asisten v1.9.0 (2026-12-07) — belum diuji di perangkat
Permintaan pengguna: fitur 1–4 dari usulan (lampu lalu lintas, data OBD, kamera kecepatan, kamera generik).

| Bagian | File | Catatan |
|---|---|---|
| Warna lampu lalu lintas | `assist/TrafficLight.kt` (`TrafficLightColor`), `AdasPipeline.yoloLoop` (`lightColor/lightHeight/lightNs`) | di YoloWorker sesudah inferensi, tanpa alokasi: lampu kelas 6 (conf ≥ 0,35, tinggi ≥ 1,2 %, cx 0,15–0,85, cy ≤ 0,65, terbesar) → piksel terang (Y ≥ 130) di grid kroma kotak: kuning Cr ≥ 150 ∧ Cb < 105 ∧ Cr < 190 · merah Cr ≥ 150 ∧ Cb < 150 · hijau Cr ≤ 116 ∧ Cb ≥ 110; ≥ 3 piksel & dominan ≥ 60 %. Ambang dari LED umum, **belum dikalibrasi dengan rekaman nyata** |
| Pengumuman lampu | `TrafficLightMonitor`, `AssistCenter` 3b | stabil 500 ms (hilang 1,5 s); "Lampu sudah hijau" = berhenti < 3 km/h ≥ 2 s, MERAH stabil selama berhenti, lalu HIJAU stabil → sekali per berhenti (reset > 8 km/h; tidak dalam 5 s sesudah "mobil depan jalan"); "Lampu merah di depan" (opsi, mati bawaan) ≥ 30 km/h, kotak ≥ 3 %, sekali sampai lampu hilang 5 s / < 10 km/h. Data basi > 1 s / replay = tidak ada lampu |
| Data mesin OBD | `util/Elm327.kt` (`parsePidBytes/parseCoolantC/parseRpm/parseVoltage/isCanProtocol/parseDtcs/decodeDtc`), `ObdSpeedSource` | `ATDPN` sesudah init (CAN?); di sela 010D: rpm tiap 5 putaran (1 s), 0105 tiap 10, `ATRV` tiap 25, mode 03 saat sambung + tiap 5 menit (multi-frame CAN digabung). Nilai di Pengaturan → Kecepatan (OBD) → Status |
| Peringatan mesin | `assist/EngineMonitor.kt`, `AssistCenter` 3d | pendingin ≥ 105 °C 10 s (ulang tiap 5 menit) · mesin hidup (≥ 400 rpm) & < 12,4 V 60 s → pengisian lemah · mesin mati & < 11,8 V 10 s → aki lemah · kode DTC baru → "Periksa mesin: P0133" sekali per kode; data mesin basi > 30 s diabaikan |
| Kamera kecepatan | `OverpassClient` (kueri + `node[highway=speed_camera]`, `parseCameras/parseCell`, cache `cellv2_*`), `MapRoads.cameras`, `assist/SpeedCamera.kt`, `AssistCenter` 3c | cache lama `cell_*` dipakai sampai sel diunduh ulang (1 sel/20 s) lalu dihapus; di depan = ≤ 600 m, sepanjang arah > 0, samping ≤ 30 m, sudut < 25° (> 60 m); umumkan ≤ 400 m pada ≥ 20 km/h, sekali per kamera (10 menit); kalimat + batas `maxspeed` kamera bila ada. Tanpa permintaan jaringan baru (kueri Overpass yang sama) |
| Kamera Android | `camera/FrameSource.kt`, `camera/Camera2Source.kt`, `AdasPipeline.cameraSource/camera`, `AppPrefs.cameraSource` | `FVisionCamera` & `Camera2Source` sama-sama `FrameSource`; OTOMATIS = F-Vision bila `VendorLibs.cameraAvailable` selain itu Camera2 (EXTERNAL → BACK → apa pun); YUV_420_888 → I420 1280×720 (salin baris bila ukuran pas, selain itu nearest-neighbour; buffer & peta indeks dialokasikan sekali), maks 15 fps. Ganti sumber di worker (stop lama dulu). Tanpa PiP (pratinjau native hanya F-Vision). ADAS vendor tetap butuh pustaka F-Vision; YOLO/3D/asisten jalan. Izin `CAMERA` (runtime) + `uses-feature` tidak wajib |
| UI | `SettingsScreen` (Asisten: lampu hijau, lampu merah eksperimental, kamera kecepatan; Kecepatan (OBD): peringatan mesin; Sistem: sumber kamera), `SettingsCatalog` (kata kunci), `AssistState.BANNER_LIGHT/CAMERA/ENGINE`, `AlertPhrases` EN/ID | banner hijau (lampu) / kuning (kamera, mesin, lampu merah) |

- Banner info asisten saat navigasi (layar penuh) = `AlertCard` tepat di bawah kartu belokan (`CardStack` di `HUDOverlay`: anak kedua diukur persis selebar kartu belokan, jarak 10 dp; sudut 20 dp, ikon bulat ber-tint di kolom ikon 56 dp, teks 18 sp maks 2 baris `LineBreak.Heading`); tanpa navigasi tetap pil di tengah bawah kecepatan; banner FCW tetap di tengah. Pratinjau `docs/preview/v19_*.png`.
- Audit UI/UX (a11y): `Modifier.pressable(label, state, onClick)` memberi `Role.Button` + nama/status TalkBack (tombol ikon dock, ⛶, kompas, zoom, sakelar); sakelar menu YOLO/ADAS/Peta = `ToggleTile` 200 dp dengan teks Nyala/Mati (bukan hanya warna); label ikon dock, REC, km/h kartu, kecepatan relatif tag, label kompas & tujuan cepat 12 → 14 sp; segmen aktif = aksen + teks putih; Pengaturan OBD: chip status + kotak data `ObdStat` (kuning bila di luar batas `EngineMonitor`); kartu homescreen: kecepatan 16/10 dp dari sudut, ⛶ 12 dp.
- Prefs baru: `greenLight` (nyala), `redLightWarning` (mati), `speedCameras` (nyala), `engineAlerts` (nyala), `cameraSource` (`auto`).
- versionCode 25, `1.9.0`; 229 unit test (`TrafficLightTest`, `EngineAndCameraTest`, `Elm327EngineTest`, `OverpassCameraParseTest`).
- **Mesh mobil ego (v1.9.1)**: `render/EgoMesh.kt` (format LJM1: verteks pos+normal, indeks uint16, rentang per
  material paint/glass/black/head/tail/tire/rim/grey; warna diberi renderer, lampu menyala > 1) → `BirdEyeRenderer`
  VAO 6, satu draw call per material, tanpa culling. Urutan: `assets/models/ego_local.bin` (**pribadi, gitignored +
  DENY `publish_public.py`** — aset pihak ketiga, JANGAN di-commit/dibagikan) → `ego_mazda2.bin` (dimodelkan sendiri
  di Blender, tanpa logo, ±3 rb segitiga, ikut repo) → kotak `ObjectShapes.egoMazda2`; lowPoly (HOT/CRITICAL) = kotak.
  Dijaga `EgoMeshTest` (uji `ego_local` dilewati bila file tidak ada).
- **Lampu lalu lintas v1.9.2**: jarak = `f · 0,35 m / sisi pendek bbox` (`DistanceEstimator`, tanpa proyeksi tanah —
  lampu menggantung; lebar rumah mendatar ±1,1 m dulu memberi jarak ±3× terlalu jauh). Di 3D dua tipe
  (`ObjectShapes.trafficLight`): bbox lebih lebar daripada tinggi (aspek piksel ≥ 1,3, kembali ≤ 0,77, per track) =
  **lengan** (tiang di tepi kiri x ≤ −4,5, lengan 2,5–8 m, rumah mendatar di 5,5 m, merah di ujung dekat tengah jalan),
  selain itu **tiang berdiri** 3,5 m (merah di atas). Warna terbaca (`pipeline.lightColor`, segar < 1 s, bukan replay →
  `renderer.trafficLightColor`) menyala di lampu TERDEKAT, dua lainnya redup. Lampu/rambu (kelas 6/7) tidak lagi
  dihitung "mobil depan" (`HudState.leadOf`, sorot renderer). Tepi peringatan FCW: sudut = gradasi melingkar
  (`edgeFrame`, tanpa pita bertumpuk). Pantulan lampu belakang: pusat y −1,75 (di bawah bemper), memanjang 0,95 m,
  lebih redup. Pratinjau (Demio, lokal saja): `app/build/preview_demio/v192_*.png`.
- **Lampu merah lama v1.9.3** (`TrafficLightMonitor` `Alert.LONG_RED`, pref `longRedReminder`, nyala bawaan):
  berhenti (< 3 km/h) dan MERAH stabil terlihat terus ≥ 60 s → sekali per berhenti `AlertSounder.soft()` (generator
  kedua, volume 35, tanpa suara TTS) + banner hijau "siap-siap jalan" 4 s; hilang ≤ 5 s (tertutup kendaraan) tetap
  lampu yang sama, hilang lebih lama / sempat kuning-hijau = hitung dari nol; lepas > 8 km/h. Dijaga `TrafficLightTest`.
- **Gerbang tol v1.10** (pref `tollGates`, nyala bawaan, Pengaturan → Asisten): kueri Overpass yang sama + node
  `barrier=toll_booth` (`OverpassClient.parseTolls`, cache **`cellv3_*`**, `cellv2_`/`cell_` dipakai sampai diunduh
  ulang) → `MapRoads.tolls` (`assist/TollGate.kt` `TollPoints`: ENU + nama + arah ruas terdekat ≤ 40 m). Suara + banner
  kuning "Gerbang tol 500 meter lagi[, nama]" sekali (≥ 20 km/h, ≤ 500 m di depan lewat `SpeedCameraMatcher`; node loket
  dalam 150 m = satu gerbang, `TollGateAlerter`). 3D: gerbang terdekat 600 m di depan … 20 m di belakang
  (`ObjectShapes.tollGate`, 38 bagian: 6 lajur × 3,6 m, kanopi putih 5,6 m + list biru, pulau loket + tiang, palang
  merah, lampu lajur hijau menyala saat malam), tegak lurus ruas (`tollCross`; ruas menyilang > 40° tidak digambar);
  bagian tetap sejajar sumbu ego → kanopi bertingkat sedikit bila jalan menyerong; > 60 m / lowPoly = kubus (lowPoly
  satu kotak). Jumlah lajur nyata tidak dibaca dari OSM. Dijaga `TollGateTest`. Pratinjau (Demio, lokal):
  `app/build/preview_demio/v110_tol_*.png`.
- **Kalibrasi jarak dari jarak ukur v1.10** (`util/GroundFit.kt`, Pengaturan → Kalibrasi kamera → 3 Jarak): kalibrasi
  bawaan (HFOV 100°, horizon 0,500) di TS10s memberi motor 8 m = 21 m (bawah kotak hanya 22 px di bawah tengah).
  Dulu langkah ini hanya skala 0,5–2 (tak bisa membetulkan horizon). Kini objek acuan = deteksi YOLO kelas 0–5 di
  tengah (pusat 0,3–0,7, bawah terendah; `GroundFit.targetIndex`, tanpa jarak terestimasi) → "Tambah titik" = median
  bawah kotak 1,5 s + jarak meteran (2–40 m) → 1 titik: horizon (HFOV tetap) · ≥ 2 titik berbeda ≥ 1,5× & ≥ 12 px:
  HFOV (pindai 40–140°) + horizon; skala jarak direset ke 1. Butuh tinggi kamera benar; objek di aspal yang sama
  (bukan teras/trotoar). Rentang slider HFOV kini 40–140°, horizon 0,20–0,80 (`HorizonAutoApplier.MIN_Y/MAX_Y`, dipakai juga oleh Pengaturan; dashcam yang menunduk ±8° punya horizon ±0,29). versionCode 26, `1.10.0`; 262 unit test. Dijaga `GroundFitTest`.
  **Pratinjau kalibrasi** (`ui/CalibPreview.kt`, `util/CalibOverlay.kt`, langkah 1–3): gambar dashcam ±5 fps
  (`ring.copyLatest` → I420 → ARGB 640×360, buffer & 2 bitmap sekali alokasi, hanya saat grup Kalibrasi terbuka)
  + garis dari kalibrasi DRAFT: horizon kuning (langkah 2: tarik vertikal di gambar), garis jarak 5/10/15/20/30 m &
  tepi lajur hijau, objek acuan biru + jaraknya menurut draft → slider langsung terlihat sebelum Simpan. Pratinjau
  native vendor (`CameraPreviewView`) tidak bisa di dalam Pengaturan. Dijaga `CalibOverlayTest`. Diuji di TS10s
  (parkir): gambar & garis tampil, tarik horizon jalan, tanpa crash.
- **Mobil depan jalan v1.10.1** (`assist/LeadDeparture.kt`): uji TS10s (parkir) memicu banner karena orang/motor lewat —
  dulu objek TERDEKAT apa pun. Kini kendaraan saja (kelas 1–4, `LeadDeparture.pick`), satu ID track yang sama, diam
  (rentang jarak ≤ 1,5 m) ≥ 3 s untuk siaga; sesudah siaga hanya `targetId` yang diikuti; hilang dekat ≥ 2 s = batal
  tanpa suara. Dijaga `AssistLogicTest.leadDeparture_*`.
- **Tile panel peta CARTO v1.11** (`ui/MapTiles.kt`, `MapPanel`, `AppPrefs.cartoKey`, Pengaturan → Peta & navigasi):
  dengan key CARTO milik pengguna → siang Voyager, malam Dark Matter (bukan Mapnik yang dibalik); gambar `@2x`
  dideklarasikan tile 256 → `isTilesScaledToDpi` tajam dengan label seukuran dpi; URL
  `https://basemaps.cartocdn.com/{style}/{z}/{x}/{y}@2x.png?key=…`. Tanpa key = Mapnik + `INVERT_COLORS` (perilaku lama).
  **CARTO mewajibkan key sejak 2026** (tanpa key tile bertanda "API KEY REQUIRED"; saran Gemini usang). Key gratis
  non-komersial (5 jt permintaan/bulan), diminta SENDIRI oleh pengguna (menerima ketentuan CARTO), **tidak boleh
  dibagikan** → hanya di prefs perangkat; JANGAN taruh di repo, BuildConfig, atau APK rilis; agent tidak mengetikkannya.
  Privasi: dengan key, area tile terkirim ke CARTO; dimatikan bersama sakelar Peta OSM. Label tetap ikut berputar saat
  heading-up (raster; osmdroid tanpa kemiringan). Dijaga `MapTilesTest`.
  **Panel bersih** (pref `mapLabels`, mati bawaan, sakelar "Nama jalan di peta" muncul bila key diisi): `light_nolabels` /
  `dark_nolabels` — hanya jalan + rute, tanpa teks berputar. Kotak tile yang belum termuat diberi warna latar gaya
  (bukan kotak-kotak abu-abu; Mapnik malam tetap terang karena ikut dibalik filter). Cache tile 200 MB (trim 160).
  `ui/MapGlide.kt`: posisi & arah diinterpolasi 900 ms (sudut terpendek; lompatan > 300 m langsung), zoom 1,5
  tingkat/s, mobil di 67 % dari atas panel saat heading-up (pusat = titik 17 % tinggi panel di depan), loop ±20 fps
  hanya saat bergerak, setCenter hanya bila nilai berubah. Garis rute ujung/sambungan bulat. Dijaga `MapGlideTest`.
- **Lapisan OSM v1.11** (pref `osmMarkings` nyala bawaan di Pengaturan → Tampilan; 5 peringatan di Pengaturan →
  Asisten: `railAlerts` ON, `restAreaAlerts` ON, `signalAhead` OFF, `bumpAlerts` OFF, `exitAlerts` OFF):
  - Data (`map/RoadFeature.kt`, `map/OverpassClient.kt`, `map/MapRoads.kt`): kueri Overpass sel yang sama ditambah node
    `traffic_signals`, `crossing` (`unmarked`/`no` dibuang), `motorway_junction`, `railway=level_crossing`,
    `traffic_calming`, dan `nwr` `rest_area`/`services` (ringkas ke `out center`); tag ruas `lanes` (parser toleran
    `"2;3"`/`"3 "`), `bridge`, `tunnel` → cache **`cellv4_*`** (`cellv3_`/`cellv2_`/`cell_` tetap terbaca sampai
    diunduh ulang) → `MapRoads.features` & `tunnels`. Tidak ada endpoint atau data lokasi baru.
  - Mesh jalan (`map/RoadGeometry.kt`, `nav/RouteGeometry.kt`): lebar jalan memakai `lanes` (1..8 × 3,2 m + 1 m bahu
    jalan utama), lapisan statis di VBO yang sama: tepi | permukaan (`0,004`) | zebra putih (`Z_MARK = 0,015`, cegah
    z-fighting Mali) | rel KAI (`1,067 m`) | dinding jembatan (`0,9 m` + tutup atas) & terowongan (`5 m`, tanpa atap)
    berwarna `RenderPalette.wall` (per ruas via `WallWays.contains`, supaya jembatan/underpass melintang tidak
    memotong jalan ego). Rute navigasi diangkat di atas `Z_MARK`.
  - Peringatan (`assist/FeatureAlerts.kt`, `assist/AssistCenter.kt`, `assist/AlertPhrases.kt`): pengumum generik
    `PointAlerter` memakai `SpeedCameraMatcher.ahead` (kereta ≤ 400 m, lampu ≤ 200 m gabung 60 m, rest area ≤ 1 km
    jalan utama, polisi tidur ≤ 80 m, exit tol ≤ 1 km), diam saat FCW aktif.
  - Visual 3D & HUD (`render/BirdEyeRenderer.kt`, `render/ObjectShapes.kt`, `ui/HUDOverlay.kt`, `MainActivity.kt`):
    maks 2 tiang lampu OSM 8–150 m di tepi kiri jalan (`width/2 + 0,8 m`, dilewati jika YOLO kelas 6 ≤ 15 m, lampu
    redup), `railCrossing` (2 tiang + 2 lampu + palang merah-putih tegak, ≤ 150 m), `exitSign` (tiang kiri + papan
    hijau, ≤ 600 m jalan utama) + pil HUD `ExitTag` (`ExitTagLayout` menghindari blok angka kecepatan & panel peta);
    saat ego di dalam `tunnels`, palet 3D memudar ke malam (`RenderPalette.blendToward`) & lampu mobil menyala
    (`Headlights`). Dijaga `RoadFeatureTest`, `FeatureAlertsTest`, `ExitTagLayoutTest`.
- **Audit & perbaikan model/objek 3D v1.11.1** (`render/ObjectShapes.kt`, `render/BirdEyeRenderer.kt`,
  `app/build.gradle.kts`):
  - Perbaikan bug & Z-fighting: lampu palang `railCrossing` kini memakai `lit` (menyala malam/terowongan), `stopSign`
    memakai tebal pelat beda 4 mm (tanpa Z-fighting), lampu belakang `car` masuk rapat ke kurva fender belakang,
    kanopi `tollGate` lurus (`|uy| < 0,05`) digabung 1 kotak (hemat 10 instance / 3.000 segitiga & bebas sambungan
    koplanar; menyerong diberi beda z 4 mm).
  - Geometri & realisme: `truck` (11 bagian, `MAX_PARTS = 11`) & `bus` (9 bagian) memakai roda kiri/kanan terpisah +
    kaca depan kabin truk; `motorcycle` mendapat lampu belakang menyala saat `lit`; tinggi `car`/`bicycle` tepat ≤
    `DIM_H`, lengan `person` menempel bahu; `HEAD_LIT = 2,2f` selaras `EgoMesh.MAT_HEAD`.
  - Renderer & proteksi rilis: `railCrossing` & `exitSign` memakai cek `tollCross` + fade jarak ke `pal.bg`;
    `OSM_INST_RESERVE = 72` menjaga slot OSM saat lalu lintas padat; `drawEgoMesh` mempertahankan `GL_CULL_FACE` untuk
    mesh bawaan `ego_mazda2.bin` (0 winding mismatch; culling hanya dimatikan untuk mesh pihak ketiga lokal).
    `-Plajur.publicRelease=true` / `LAJUR_PUBLIC_RELEASE=1` mengecualikan `ego_local.bin` dari APK rilis publik.
    Catatan `REAL_WIDTH_M` (`DistanceEstimator`) vs `DIM_W` (`BirdEyeRenderer`): sengaja sedikit lebih lebar di 3D
    demi keterbacaan visual. Dijaga `ObjectShapesTest`, `TollGateTest`.
- **Perbaikan audit eksternal HMI, 3D & Mali-G52 v1.12** (301 unit test):
  - **P0 (kritis)**: `screen_fragment.glsl` ganti `hash()` ke `highp` tanpa `sin`/konstanta > 65504 (cegah kolaps FP16
    Mali-G52 pada hujan/salju); `NavCardLayout` (`MAX_W=320`, `MIN_W=240`, `SPEED_HALF=110`), hapus scale `1,05×`, dan
    redupkan `NavCard` (`alpha=0,15`) saat `fcwState==2`; `ExitTag` dipindah sesudah `CardStack` + hindari zona
    `NavCard` + tampilkan jarak (`exitDistM`); `SettingsScreen` `Save` hanya set `isCalibrated=true` bila kalibrasi
    berubah, `Close` 2-ketuk `"Buang?"` saat `dirty`, dan lebar lajur Langkah 4 direkam otomatis saat lurus ≥ 30 km/h
    di `MainActivity` agar bisa diambil saat berhenti.
  - **P1 (keselamatan, Z-stack & hot path)**: tumpukan Z tegas bebas Z-fighting (`RoadGeometry` 0 / 0,012 / 0,022 /
    0,032 → `BirdEyeRenderer` 0,038..0,072 → `RouteGeometry` 0,076 / 0,082); `ObjectShapes.railCrossing` pakai
    `RAIL_SIDES` (zero-alloc) + orientasi `(ux, uy)`; `ShaderUtil.checkError` hanya `BuildConfig.DEBUG`; kilat badai
    langit-saja (`FLASH_ALPHA=0,12` × `smoothstep` cakrawala); seluruh tombol sentuh dinaikkan ke `≥ 52 dp` (kartu
    `⛶`, `EndNavPill` + kontras malam WCAG AA, `MapPanel` `✕` & handle 40 dp, `Segmented`/`PillButton2`/`Stepper`/
    `MenuSheet`); `CompactHud` `InfoBanner` di bawah; shadow pada `"km/h"`, overspeed amber/merah (> +10), `LeadTag`
    lebih tegas; `RenderPalette.egoPaint` (malam redup) & `railSteel`; bayangan kontak quad di bawah kendaraan dekat;
    dinding terowongan `2,6 m` + tutup atas + balok portal tiap 25 m; rel kereta +10 m dengan ballast & bantalan.
  - **P2–P3 (GPU Mali-G52 & visual)**: gabung pass cuaca+vinyet di `screen_fragment.glsl` (hemat 2,4 jt fragmen/frame),
    fog tetap aktif di `lowPoly`, `TOLL_NEAR_M=32`, `EXIT_VIEW_M=250`, `FAR_FADE_MAX=0,25`; 1-kipas lampu depan +
    3-cincin `softEllipse` bebas Mach-band; `stopSign` 1 cakram tumpul (tanpa `+`), beda warna motor/sepeda &
    truk/bus, horizontal APILL PM 49/2014 (merah kiri – kuning – hijau kanan), lampu OSM `active=0`; `MapTiles`
    `rastertiles/voyager_nolabels`, `QuickDestCard` di bawah peta + panah `northUp` pakai `glide.bearing`, ikon LHT
    `Maneuver.UTURN` ke kanan; urutan `.pressable()` sebelum `.background()` & spasi `CartoKeyField`; banner OBD
    ramah lirikan (`AlertPhrases.checkEngine`). Dijaga `NavCardLayoutTest`, `ExitTagLayoutTest`, `ObjectShapesTest`,
    `RoadFeatureTest`, `RenderPaletteTest`, `MapTilesTest`, `EngineAndCameraTest`.
- **Marka multi-lajur OSM & pelacakan lajur berbantuan Kamera ADAS v1.13** (`map/RoadGeometry.kt`,
  `map/RoadLaneMatcher.kt`, `map/MapRoads.kt`, `render/BirdEyeRenderer.kt`, `render/ObjectShapes.kt`,
  `MainActivity.kt`; 306 unit test):
  - `RoadGeometry`: `effectiveLanes`, `bodyWidthOf`, lapisan `laneMarkStart..markStart` (`Z_LANE_MARK = 0,018f`,
    radius `250 m`, digambar 1 draw call bersama zebra): garis putus-putus 3 m/5 m (`shade 0,86`) antar lajur searah
    & garis ganda solid putih (`shade 0,94`) pemisah arus 2 arah, dengan pangkas `3,5 m` di ujung simpang.
  - `RoadLaneMatcher` (zero-alloc): mencocokkan posisi/arah ego ke segmen OSM (`RoadSnapSegments`, sticky bonus
    `3 m` anti-lompat ruas paralel), membatasi sisi kiri pada jalan 2 arah (Indonesia LHT), melacak lajur aktif
    `1..N` dari fusi Kamera ADAS (offset mikro `-laneCenterX` + lompatan *wrap-around* saat melintasi garis +
    penguat `ldwState`, tahan terhadap senggol garis tanpa pindah) dengan cadangan GPS ber-hysteresis `±2,2 m`.
  - `BirdEyeRenderer`: menerapkan `(mapShiftE, mapShiftN)` konsisten ke `drawMap`, `tollGate`, dan `drawFeatures`
    (lampu OSM, palang kereta, exit); menyembunyikan garis putus-putus sintetis fallback saat ruas OSM sudah memiliki
    marka lajur; dan memakai jarak bahu kiri/kanan asimetris (`leftKerbM`/`rightKerbM`) untuk tiang APILL & rambu
    STOP (`ObjectShapes.roadsideX`). Dijaga `RoadLaneMatcherTest`, `RoadGeometryTest`, `ObjectShapesTest`.
  - **Kendaraan berlawanan arah tampak depan v1.13.1** (308 unit test): `RoadLaneMatcher.centerDividerX` &
    `isOncoming` (sisi kanan garis tengah 2 arah LHT dengan hysteresis + tolak kendaraan menyalip searah dari Kalman
    + cadangan kecepatan absolut tanpa peta); `ObjectShapes` (`oncoming = true`) membalik `car` (kaca depan + gril +
    lampu depan), `truck` (kabin & kaca depan menghadap kamera, bak di belakang), `bus` (kaca panoramik + lampu depan),
    dan `motorcycle` (lampu depan putih-kuning menyala saat malam); `BirdEyeRenderer.smOncoming` zero-alloc per track.
  - **Dukungan penuh variabel OSM v1.13.2** (309 unit test): `MAX_LANES = 12` (1–12 lajur 1 arah & 2 arah, termasuk
    10/12 lajur; `MAX_SHIFT_M = 22 m`), parsing `lanes:forward`/`lanes:backward` (pembagi 2 arah & batas LHT akurat
    di jalan asimetris seperti 2+1 atau 3+2), `width` fisik (`2,5..42 m`, dipakai `RoadGeometry` & `FeaturePoints`),
    serta `lane_markings=no` (menghindari marka palsu pada jalan tanpa marka; 0 perubahan format cache `cellv4`).
- **Dukungan penuh variabel OSM jalan Indonesia 4 Fase v1.14–v1.17** (312 unit test):
  - **v1.14 (Fase 1)**: `layer` flyover/underpass (3 bucket elevasi di `RoadGeometry` & `BirdEyeRenderer` — tingkat
    non-ego dirender redup di bawah sebelum tingkat ego, bebas saling potong; sticky penalti `1,5 m` di
    `RoadLaneMatcher`), `surface` (beton tol `1,14`, aspal `1,0`, paving `0,88`, tanah `0,76`), polisi tidur 3D
    (`FeatureKind.BUMP` 3 strip kuning `Z_BUMP = 0,030f`, `MAX_VERTS = 180_000`).
  - **v1.15 (Fase 2)**: jalur Busway/TransJakarta (`busLaneMask` merah-bata lembut `Z_BUS_LANE = 0,015f`, dilewati
    sebagai pilihan default mobil pribadi di `RoadLaneMatcher`), panah `turn:lanes` di aspal (0 draw call baru),
    jalur sepeda (`cycleway` hijau `Z_CYCLE = 0,015f`) & trotoar (`sidewalk` beton terang `Z_SIDEWALK = 0,040f`) —
    radius `200 m`, otomatis dilewati saat thermal `lowPoly`.
  - **v1.16 (Fase 3)**: `lit` PJU (`lit == -1` memperkuat sorot lampu malam `+15%`), `junction=roundabout` (menahan
    pindah lajur palsu saat berputar + peringatan opsional), `smoothness` jalan rusak, `incline` turunan/tanjakan
    curam (≥ 8%, arah otomatis dibalik bila b→a), & `toll=yes` + `RoadContextAlerter` (cooldown 5 mnt, diam saat FCW).
  - **v1.17 (Fase 4, cache `cellv5` mundur ke `cellv4`)**: zona sekolah (`FeatureKind.SCHOOL`, aktif jam sekolah
    Sen–Sab 06:00–16:00), titik rawan (`FeatureKind.HAZARD`: tikungan tajam/banjir/longsor), & batas tinggi kolong
    `maxheight` (profil tinggi kendaraan `Off / 2,2 / 2,8 / 3,5 m` di Pengaturan → Asisten).
- **Visual 3D & HMI Indonesia v1.18.0** (`307055a`): 5 landmark 3D baru & badge zona HUD (`ZoneBadgePill`), jembatan sungai/lengkung, LED terowongan + lampu depan otomatis nyala saat masuk terowongan, tiang PJU flyover, trotoar khas Indonesia, & peningkatan HMI.
- **TomTom Live Traffic & Visual Polish v1.19.0–v1.19.2**:
  - **v1.19.0** (`48a4548`): routing & lalu lintas real-time opsional via TomTom API (BYOK di Pengaturan → Peta, refresh 5 menit, garis rute 2D/3D berwarna sesuai kemacetan, fallback otomatis ke OSRM gratis); kompatibel penuh dengan basemap CARTO.
  - **v1.19.1** (`d0bc0e6`, `versionCode = 31`): mesh 3D ego Mazda 2 halus (`EgoMesh.smoothNormals` sudut lipatan `≤ 38°` saat startup) + shader per-piksel clearcoat/kaca reflektif/pelek metalik (`vertex.glsl`, `fragment.glsl`, `BirdEyeRenderer.kt`; `< 0,2 ms`, tanpa 4× MSAA).
  - **v1.19.2** (`9297d9e`, `versionCode = 32`): audit UI/UX Pro Max (`MapPanel.kt`, `MainActivity.kt`, `NavCard.kt`, `HUDOverlay.kt`): `remainingM`/`etaEpochMs` live pada kartu ETA `MapPanel`, kontras malam WCAG AA untuk pil delay, kompas naik di atas kartu bawah + `smoothBearing`, tombol Back `52 dp`, `EndNavPill(day)` di `StepList`, dedup ETA Dock saat peta tampil, dan `ZoneBadgePill` vektor Canvas `54 dp`.
- **Dashcam MP4, Pembaca Plat Offline, & Auto Night Boost v1.20.0–v1.20.6** (354 unit test, `armeabi-v7a` only):
  - **v1.20.0** (`a37585a`, `versionCode = 33`): encoder H.264 hardware (`Mp4ClipEncoder.kt`), perekam loop dashcam MP4 1 menit (`DashcamRecorder.kt`, `/sdcard/CustomAdas/dashcam/`, kuota bawaan 5 GB dapat diatur 1–10 GB, jeda otomatis `> 65 °C`), auto-MP4 di `EventRecorder.kt`, dan galeri + pemutar MP4 split-screen in-app (`VideoGalleryScreen.kt`) + `DashcamRetentionTest.kt`.
  - **v1.20.1** (`48fff37`, `versionCode = 34`): pembaca plat nomor Indonesia (TNKB) 100% offline dengan Google ML Kit bundled (`com.google.mlkit:text-recognition:16.0.1`, terverifikasi `armeabi-v7a` saja) + `PlateParser.kt` (koreksi otomatis pola TNKB) + `PlateReader.kt` + tombol `Baca Plat` `52 dp` di `VideoGalleryScreen.kt` + `PlateParserTest.kt`.
  - **v1.20.2** (`5a7c5ea`, `versionCode = 35`): Software Auto Night Boost (`NightBoostLut.kt`, LUT 256-byte shadow-lift + highlight roll-off pada kanal Y, `~1 ms/frame`) terhubung ke `DashcamRecorder`, `EventRecorder`, `AppSettings`, `SettingsScreen`, `AssistCenter`, `CustomAdasApplication` + `NightBoostLutTest.kt`.
  - **v1.20.3** (`versionCode = 36`, 333 unit test): perbaikan hasil review — namespace `aapt` ikon `ic_launcher_background.xml` = `http://schemas.android.com/aapt` (URI salah membuat `lintVitalRelease` gagal `ResAuto` dan gradien ikon hilang); `NightBoostLut.DARK_LUMA_THRESHOLD` = `92` pada skala **0..255** `frameLuma`/`Headlights.meanLuma` (dulu `0.36` → Night Boost tak pernah aktif saat kamera hidup); `DashcamRecorder` menutup segmen & mencoba lagi setelah 2 s bila encoder/muxer/IO galat (dulu thread perekam berhenti); subjudul klip loop dua bahasa. Belum diuji di perangkat: apakah encoder H.264 hardware TS10s menawarkan `YUV420SemiPlanar/Planar` (bila hanya `Flexible`, jatuh ke encoder software).
  - **v1.20.4** (`versionCode = 37`, 343 unit test): (1) **Pemeriksaan perangkat** sekali ketuk di Pengaturan → Sistem (`util/DeviceCheck.kt` murni + `util/DeviceCheckRunner.kt`): sampel fps kamera/ADAS/YOLO/render 10 × 1 s dari HUD, suhu, GPS, PID OBD yang didukung (`Elm327.parseSupportedPids`, `0100`/`0120` sekali per sambungan → `ObdSpeedSource.supportedPids`), jumlah kamera Camera2 (eksternal), ruang simpan, lisensi (valid/tidak saja), daftar encoder H.264 + uji encode 30 frame 1280×720; butir OK/CEK/GAGAL/INFO (titik warna + teks) dan laporan `/sdcard/CustomAdas/diagnostics/diag_<waktu>.txt` (10 terbaru; tanpa serial, MAC, nilai lisensi, koordinat). (2) **Encoder `YUV420Flexible`**: `Mp4ClipEncoder.chooseEncoder` memilih hardware dulu (NV12 → I420 → Flexible) baru software; Flexible diisi lewat `getInputImage()` + `copyPlane` (ikut `rowStride`/`pixelStride`, tanpa alokasi). Dijaga `DeviceCheckTest`. **Diuji di TS10s (parkir, 2026-12-12)**: semua OK — `c2.unisoc.avc.encoder` hardware menawarkan NV12 (9 ms/frame; Flexible tidak diperlukan di TS10s), kamera 15 fps, ADAS 10, YOLO 12,3, render 17, 54 °C, lisensi valid; `Build.VERSION.RELEASE` head unit melapor "14" walau API 31.
  - **v1.20.5** (`versionCode = 38`, 347 unit test): (1) **Kuota tahan jam salah**: klip loop bernama `NNNNNNNN-yyyyMMdd_HHmmss.mp4` (nomor urut 8 digit = terbesar di `dashcam/` + `dashcam/locked/` + 1); `DashcamRetention.toDelete` mengurutkan menurut nomor (nama lama tanpa nomor = paling tua), bukan tanggal — head unit sering menyala dengan jam belum sinkron (OSD dashcam F-Vision pun salah tanggal). (2) **Klip kejadian dilindungi**: `AssistCenter` memanggil `DashcamRecorder.protectEvent()` pada setiap pemicu kejadian (juga bila rekam kejadian mati); segmen loop yang beririsan −10 s … +30 s dipindah ke `dashcam/locked/` (tidak dipindai kuota; kunci otomatis maks `AUTO_LOCK_MAX_BYTES` 2 GB). Galeri: tombol **Kunci klip / Buka kunci** (loop: pindah folder; kejadian: penanda `.locked` yang dilewati `EventRetention`) + lencana "Terkunci". (3) Perbaikan menu ⋯: 4 ubin × 200 dp melebihi lembar 680 dp sejak v1.20.0 sehingga **Pengaturan terdorong keluar layar** — kini maks 3 ubin per baris (Simpan kejadian · Pengaturan · Galeri, lalu DEMO). Diuji di TS10s: kunci otomatis 2 segmen setelah Simpan kejadian, buka/kunci ulang dari galeri. Dijaga `DashcamRetentionTest`, `AssistLogicTest.eventRetention`.
  - **v1.20.6** (`versionCode = 39`, 354 unit test): **urutan galeri tahan jam salah** — satu penghitung `ClipSeq` (`util/DashcamRecorder.kt`) untuk loop dashcam & kejadian, mulai dari nomor terbesar di `dashcam/`, `dashcam/locked/` dan `seq.txt` folder kejadian; kejadian menulis `seq.txt` saat mulai direkam (nama folder tetap `yyyyMMdd_HHmmss_alasan` → Replay, `session_view.py`, retensi tidak berubah) sehingga tampil tepat di atas klip loop yang memuatnya; `DashcamRetention.GALLERY_ORDER`: bernomor terbaru di atas, item lama tanpa nomor di bawah menurut waktu file. Diuji di TS10s: urutan loop benar; kejadian baru belum teruji di perangkat (dashcam berhenti mengirim frame / tidak terdeteksi USB setelah pemasangan, kemungkinan daya dashcam mati). Dijaga `DashcamRetentionTest`.
    **Penjaga kamera macet** (`camera/CameraWatchdog.kt`, worker `AdasPipeline`): terlihat di TS10s sesudah dashcam dicabut-pasang — vendor `startPreview → 0` (STREAMING) tetapi frame kosong terus (`videoFrameSize = 0, state = 8238`) tanpa event putus → kamera 0 fps sampai app dimulai ulang (mulai ulang manual memulihkan 15 fps). Kini STREAMING tanpa frame 8 s → `camera.stop()` lalu jalur reconnect biasa (jeda 8 → 16 → 32 → 60 s, kembali 8 s begitu ada frame); tidak berjalan saat replay/DEMO. Dijaga `CameraWatchdogTest`. **Belum diuji di perangkat.** Catatan: perangkat USB dashcam F-Vision di TS10s bernama `GENERAL - AUDIO` (1902:3241, kelas 8), bukan kamera UVC.
- **Perbaikan hasil uji jalan v1.21.0** (`versionCode = 40`, 395 unit test) — data uji jalan 12 Des 2026 (±72 menit kota, analisis lokal di luar repo): 69 FCW palsu (±1/menit, 7,7 % frame "REM!"), dashcam bolong ±16 % (317 dari 401 klip < 50 s), dashcam 9,7 fps. **Belum diuji di perangkat.**
  - **FCW** (`fusion/FcwRule.kt` murni, menggantikan `PerceptionFusion.ttcAlert`): koridor = `vehicleWidthM/2 + 0,3 m` (dulu `laneWidthM/2` ±1,75 m → motor/orang di samping mobil ikut); conf ≥ 0,4; kecepatan mendekat > ego + 15 km/h = derau Kalman → diabaikan untuk TTC; jarak kritis 4 → **2,5 m**; kritis harus bertahan **≥ 0,25 s** (selama menunggu = waspada), < 1,5 m dengan conf ≥ 0,5 langsung; FCW vendor tetap `max`. Alasan & objek pemicu (`reason`/`objectId`/…) dibaca perekam & log.
  - **Penyaring deteksi** (`fusion/DetectionFilter.kt`, di `buildObservations` sebelum tracking → juga hilang dari 3D/HUD): kap/dasbor sendiri = kotak bawah > 0,90, lebar > 0,5, pusat |cx − 0,5| < 0,2 (252 frame "car" palsu); garis kap kalibrasi `Calibration.hoodY` (prefs `hood_y`, bawaan 1,0 = mati; Pengaturan → Kalibrasi langkah 2, garis oranye di pratinjau): kotak seluruhnya di bawah garis dibuang, bawah kotak dijepit ke garis untuk estimasi jarak; `person` yang pusat-bawahnya di kotak motor/sepeda (+10 %) = pengendara → dibuang.
  - Replay `scripts/fcw_replay.py <folder data>` (stdlib, cermin aturan Kotlin — ubah bersamaan): data 12 Des **269 → 4** naik kritis; keempat sisa = mobil/motor yang memang mendekat di depan.
  - **Suhu** (`util/ThermalFilter.kt`): level dari **median 5 sampel** (±10 s) maksimum zona, bukan nilai sesaat (sesaat melompat 55 → 63 → 54 °C dalam 5 s); `ThermalMonitor.rawC` = sesaat; `sustainedHot` = CRITICAL atau HOT ≥ 30 s → satu-satunya pemicu jeda `DashcamRecorder` & `EventRecorder` (dulu `level.lowPoly` sesaat). Ambang §10.3 tidak berubah.
  - **Dashcam** (`util/DashcamRecorder.kt`): jeda < 5 s tidak menutup segmen; segmen < 15 frame dibuang (`DashcamRetention.keepSegment`; klip 1 frame `00000251` dulu terlihat "rusak"); menunggu frame baru lewat `ring.awaitNewer` + jarak minimum `PERIOD_MS − 8 ms` (dulu tidur 66 ms penuh → beat dengan kamera 15 fps → ±9,7 fps). `Mp4ClipEncoder.Session.frames`.
  - **Log diagnostik** (`util/FileLog.kt`, Pengaturan → Sistem "Log diagnostik", pref `diag_log` nyala bawaan): `/sdcard/CustomAdas/logs/lajur_yyyyMMdd.log` (7 file / 50 MB, maks 20 MB per file; satu thread, antrean 512, penuh = buang): start app, STATS tiap 5 s + `raw=`/`hot30=`, transisi level suhu, tutup/buang/jeda segmen dashcam + alasan, galat encoder, FCW naik kritis + alasan/kelas/jarak/rv/x, kejadian, watchdog kamera. Tanpa lisensi/serial. Koordinat hanya baris `POS` (lat,lon 6 desimal, arah, kecepatan, sumber, jarak lampu OSM) tiap 5 s bila sakelar "Simpan lokasi di log" dinyalakan (pref `diag_log_loc`, **bawaan mati**; pemilik mengizinkan untuk perangkatnya, 2026-12-12) — file lokal saja, JANGAN disalin ke repo/issue/file publik. Alasan: buffer logcat TS10s hanya ±1 menit.
  - `results.jsonl` (+ akhir baris): `fv` (FCW vendor), `fr` (`dist`/`ttc`/`vendor`), `fo` (id objek); `session_view.py` merangkum alasan. `TripStore` menyalin `trips.jsonl` ke `/sdcard/CustomAdas/trips.jsonl` (ROM memblokir `run-as`).
  - **Kendaraan di samping / lawan arah** (`DistanceEstimator.sideLateral`): kotak yang seluruhnya di satu sisi memuat sisi bodi yang memanjang ke arah tengah gambar → pusat kotak tertarik ke tengah (data 12 Des: mobil lawan arah 5,6 m → 1,7 m dari ego saat mendekat, menempel di 3D). Kini lateral = tepi LUAR kotak (muka depan, kedalaman z) ∓ setengah lebar; tepi luar terpotong bingkai → tepi DALAM pada kedalaman z + panjang kelas ± setengah lebar. Renderer: kendaraan lawan arah tidak digambar masuk lajur ego (`ObjectShapes.oncomingX`: garis tengah peta, tanpa peta setengah lajur, + setengah lebar + 0,2 m; FCW tetap memakai posisi asli). Sisa galat = kalibrasi: di data 12 Des jarak jauh ±1,7× terlalu besar dan distorsi lensa belum dikalibrasi (k1/k2 = 0). Kalibrasi tersimpan di TS10s (dibaca 13 Des, kemungkinan sama saat uji jalan): horizon 0,408 vs titik hilang garis jalan 0,336 (horizon terlalu rendah ±0,07), HFOV 82,3° vs perkiraan ±65°, tinggi 1,02 m vs perkiraan ±1,25 m → ketiganya ikut menyebabkan (lihat butir nilai rujukan di bawah).
  - **Kelas per track stabil** (`fusion/ClassVote.kt`, dipakai `PerceptionFusion.track`): dulu kelas track = deteksi terakhir → 680 track mobil sempat jadi truk/bus (conf median 0,40), bentuk 3D melompat. Kini suara berbobot keyakinan, peluruhan 0,85 per deteksi, ganti hanya bila unggul 1,5× + 0,3; suara truk/bus × 0,6, suara FCW vendor (selalu "mobil") × 0,3. Replay 12 Des: pergantian kelas pada track mobil 1292 → 233, track dominan truk/bus tetap truk/bus 45/46. Dijaga `ClassVoteTest`.
  - **Audit pelacakan 12 Des** (6 155 frame, 9 669 track, 72 % track hidup ≤ 2 frame log): (a) **kendaraan dobel** — NMS YOLO per kelas meloloskan mobil+truk/truk+bus pada kotak yang sama (969 frame IoU > 0,6, sampai 0,98) → dua model 3D bertumpuk; kini `DetectionFilter.isDuplicateVehicle` (kelas 1–3, IoU > 0,6, keyakinan lebih rendah dibuang) di `buildObservations`. Orang+motor dobel (491) sudah tertangkap penyaring pengendara. (b) **ID berganti** untuk objek sama 1 424×: 920 karena jarak melompat melebihi gerbang padahal kotaknya sama → asosiasi cadangan IoU kotak > 0,45 dengan track yang terlihat ≤ 0,5 s (`trBox`); sisanya timeout 296, famili kelas beda 176. (c) **jarak melompat** 2× antar frame (15 → 27 m, 68 → 13 m; 577 objek > 80 m) karena bawah kotak di dekat horizon: dulu ≥ 60 m tanah saja lalu di atas horizon ukuran saja → kini bobot tanah 0,7 sampai 15 m turun mulus ke 0 di 45 m (`DistanceEstimator`, kontinu melintasi horizon). Penyebab dasarnya kalibrasi: horizon (bawah kotak dekat horizon) dan HFOV (di atas 15 m jarak makin bergantung pada ukuran kotak).
  - **Audit jalan/lajur 12 Des**: garis lajur ADAS vendor hanya di 12 % frame, hampir selalu SATU sisi (kanan 586, kiri 154, dua 9), tiap garis 2 titik (±2,9–12 m); LDW 0 selama 72 menit. Garis di 3D melebar ke luar (kiri dx/dy −0,11, kanan +0,06; dibagi lateral sama ±0,05/m → galat pitch/horizon). Horizon kalibrasi juga dikirim ke vendor sebagai titik hilang (`AdasEngine.applyConfig`) → kemungkinan ikut menurunkan deteksi lajur. Horizon otomatis tak pernah jalan (`MIN_POINTS` 3 vs 2 titik vendor; dua garis ≥ 40 km/h tak pernah ada). Kini: `MIN_POINTS` 2; `AutoHorizon.addSingle` (≥ 25 km/h, baris garis pada kolom horizonX, rata-rata median kiri & kanan agar yaw saling hapus, tiap sisi ≥ 20 sampel, MAD ≤ 0,02; tetap diterapkan manual/opt-in seperti v0.5/v0.6); renderer mencerminkan sisi yang hilang selebar lajur (dulu ±setengah lajur tetap → karpet miring/terlalu sempit); laporan pemeriksaan perangkat & log `CALIB` mencatat horizon/HFOV/tinggi/k1/horizon otomatis (data 12 Des tidak menyimpannya). Dijaga `AutoHorizonTest.singleLanes_*`.
  - **Audit lampu lalu lintas 12 Des**: hanya 128 frame berisi "lampu" (conf median 0,33); dari 64 track yang diperiksa visual ±9 lampu asli, sisanya tiang/kabel/pohon/rambu bundar/papan/langit; 49 dari 55 palsu hanya 1 frame log. Kini lampu (6) & rambu STOP (7) baru diteruskan ke 3D/HUD setelah track berumur ≥ 0,4 s (`PerceptionFusion.MIN_STATIC_AGE_NS`; hitungan hit tidak dipakai karena deteksi YOLO dipakai ulang tiap frame pipeline); fitur warna lampu memakai deteksi langsung dan stabilitas 500 ms sendiri. Saat berhenti (386 frame) lampu hanya terlihat di 3 frame — lampu biasanya di luar bingkai atas/samping di garis henti → "Lampu sudah hijau" jarang bisa bekerja dengan dashcam ini. Flyover/jembatan tak bisa dinilai dari data (log sengaja tanpa lokasi) → STATS log kini menambah `ruas=lajur/total layer= tol= lampu=` (tanpa koordinat). Kap/dasbor di gambar TS10s mulai ±0,78 → setel "Garis kap" di kalibrasi langkah 2.
  - **Lampu OSM sebagai saksi kamera** (`assist/OsmSignal.kt`, AssistCenter 2 Hz → `AdasPipeline.osmSignalM`): lampu `traffic_signals` dari cache Overpass yang sama (tanpa permintaan baru) — melaju: di depan ≤ 200 m (samping ≤ 40 m); diam/tanpa arah: radius 80 m. Tanpa data peta (NaN) tidak menahan apa pun. Data peta ada tapi tanpa lampu OSM ≤ 200 m → lampu kamera baru digambar setelah 2 s (bukan 0,4 s); pengumuman hijau / merah / merah lama hanya bila lampu OSM ≤ 100 m (rambu kuning/merah tidak lagi dibaca sebagai lampu). Lampu yang belum dipetakan OSM tidak diumumkan. Dijaga `OsmSignalTest`.
  - **HOT tidak lagi membuat objek 3D satu kotak** (laporan pengguna: HU kadang > 65 °C → objek "kotak-kotak"): `BirdEyeRenderer.reducedFx` (HOT & CRITICAL) mematikan beban FRAGMEN — pass layar penuh cuaca/vinyet, sorot lampu, glow mobil depan, bayangan, sungai/busway/trotoar/LED, clearcoat — dan resolusi 960 tetap; bentuk objek tetap utuh (bagian-bagian lewat mesh kubus, ego mesh tetap). `lowPoly` (satu kotak per objek, ego kotak) kini hanya CRITICAL (> 75 °C). `BirdEyeView.setThermal(reducedFx, lowPoly)`. Ditambah median suhu (`ThermalFilter`) lonjakan sesaat tidak lagi memicu HOT. Belum diukur di perangkat (cek STATS render fps & suhu saat HOT).
  - Dijaga `FcwRuleTest`, `DetectionFilterTest`, `ThermalFilterTest`, `FileLogRetentionTest`, `SessionLogTest`, `DistanceEstimatorTest.sideCar_*`.
  - **Dashcam macet membuka Lajur terus** (TS10s 14 Des, sesudah APK dipasang saat dashcam streaming): firmware dashcam
    macet, `claimInterface(force)` menggantung ±18 s lalu gagal, menutup sambungan membuat dashcam terdaftar ulang di USB,
    dan filter `USB_DEVICE_ATTACHED` di `MainActivity` membawa Lajur ke depan tiap ±22 s. Kini filter ada di
    `UsbAttachActivity` (tanpa tampilan, task sendiri): Lajur sudah jalan (`AdasService.running`) → tidak membuka apa
    pun, belum jalan → buka `MainActivity` seperti dulu; izin USB "selalu" per paket tetap berlaku. Gagal membuka
    berturut-turut → jeda `camera/CameraRetry` 3 → 6 → 12 → 24 → 30 s (dulu tetap 3 s), log `CAMERA buka gagal #n`.
    Dashcam yang macet hanya pulih setelah dayanya diputus (mesin mati-nyala / cabut-pasang). Diuji di TS10s: Lajur
    tidak lagi terbuka sendiri. Dijaga `CameraRetryTest`.
  - **Peta OSM kosong di tol** (uji jalan 13 Des: `map=2` ±36 menit): dulu 1 sel / 20 s dalam urutan tetap dan cache
    format lama ikut antre. Kini `map/CellFetchPlan.kt` + `FetchPacer`: pusat → 8 tetangga menurut arah laju → 2–3 sel
    di depan (≥ 30 km/h) → sel rute navigasi aktif (maks 60) → baru menyegarkan cache lama/basi; sel yang belum ada sama
    sekali (pusat/tetangga/2 di depan) = mendesak, jeda 5 s (biasa 20 s), gagal → ×2 (maks 60 / 120 s). Unduhan di
    thread `MapFetch` terpisah (mesh tetap dibangun ulang dari cache saat server lambat). Log file `MAP`: hasil unduh
    (jenis sel, server, KB, ms, galat) & perubahan mesh — tanpa koordinat/kunci sel. **Server cadangan** (disetujui pemilik
    14 Des): `OverpassClient.ENDPOINTS` overpass-api.de → overpass.openstreetmap.fr → overpass.private.coffee →
    overpass.kumi.systems, dicoba berurutan bila gagal (400 tidak diulang), yang terakhir berhasil dipakai dulu; isi
    permintaan sama (bbox sel). Uji 14 Des: de 502 (penuh), coffee/kumi menolak UA lama `CustomAdasApp/0.9` (403) dan
    mengirim halaman HTML galat dengan HTTP 200 → UA Overpass kini `Lajur/1.21 (open-source ADAS app)` (tetap generik) dan
    `OverpassClient.badResponse` menolak respon bukan JSON / tanpa `elements` / `remark` runtime error (JSON sebagian
    karena kehabisan waktu dulu tersimpan 30 hari sebagai sel lengkap). Dijaga `OverpassResponseTest`.
    Log `ASSIST`: setiap pengumuman asisten (jenis + jarak, tanpa nama tempat).
  - **Peta jalan offline** (permintaan pemilik: seluruh Pulau Jawa): `scripts/offline_map/OfflineMapBuilder.java` (JDK 17,
    tanpa pustaka; pembaca PBF/protobuf sendiri, hanya blob zlib) mengubah extract OSM + `.poly` (Geofabrik
    `asia/indonesia/java`) jadi `.ljmap`: sel 0,01° berisi JSON berbentuk respon Overpass app (kueri & tag yang dibaca
    `parseCell`), gzip per sel, bitmap cakupan (pusat sel di dalam poligon) + indeks urut. Format ditulis di kepala file
    Java & dibaca `map/OfflineMapFile.kt` (ubah bersamaan). App: `OfflineMaps` memindai `/sdcard/CustomAdas/maps/*.ljmap`
    (ulang tiap 60 s bila folder berubah); `OverpassClient.load` memakai sel offline kecuali cache Overpass lebih baru dari
    tanggal data; `hasAny/isFresh` = true di wilayah offline → `CellFetchPlan` tidak pernah mengunduh sel itu (tanpa
    jaringan & tanpa lokasi terkirim). Sel tercakup tanpa entri = tidak ada jalan (laut). Relasi (rest area/sekolah
    multipolygon) tidak ikut. Uji Monako: isi sel = Overpass 100 % untuk elemen di dalam extract (yang beda hanya di luar
    poligon). Jalankan: `java -Xmx10g scripts/offline_map/OfflineMapBuilder.java java-YYMMDD.osm.pbf java.poly jawa.ljmap
    YYYY-MM-DD`, lalu `adb push jawa.ljmap /sdcard/CustomAdas/maps/`. Data OSM & `.ljmap` tidak masuk repo (`.gitignore`).
    Dijaga `OfflineMapFileTest`. Dijaga `CellFetchPlanTest`.
  - **Geometri dipotong per sel v1.22.1**: Overpass `out geom` (dan builder lama) menulis ruas UTUH di setiap sel yang
    dilewatinya → jalan panjang tersimpan berulang (88–97 % isi sel = geometri; Papua 87 % titik di luar sel). Kini
    `OfflineMapBuilder.clipRange` hanya menyimpan titik yang segmennya menyentuh sel + `CLIP_MARGIN_DEG` 0,0005° (± 55 m;
    satu titik di luar ikut → potongan tetangga tumpang tindih & menyambung). Ruas terpotong membawa field elemen
    `lj_off` (m dari awal ruas asli), `lj_cut` (1 awal | 2 akhir buatan), `lj_len` → `RoadWay.cutMask/alongOffM/totalLenM`:
    fase putus-putus marka & struktur berkala jembatan/terowongan dihitung dari awal ruas asli (`RoadGeometry.phaseOf/nextAt`),
    ujung buatan tidak dipangkas 3,5 m, tanpa panah `turn:lanes`, tanpa mulut terowongan; belang kanstin mulai dari nol
    per segmen. Data Overpass online tanpa field ini = perilaku lama; APK v1.22.0 tetap membaca file baru (hanya marka
    bisa bergeser di batas sel). Maluku 43,8 → 13,3 MB, isi dicek sel per sel terhadap file lama (ID, tag, titik dalam
    sel, `lj_off` ± 0,2 m). Dijaga `OfflineCutTest`.
  - **Unduh peta offline di app v1.22** (disetujui pemilik 15 Des: hosting GitHub Releases repo publik, tag tetap
    `maps`, Jawa dulu): `map/MapCatalog.kt` (skema `catalog.json` versi 1: id, name_en/name_id, file, bytes, sha256,
    snapshot `YYYY-MM-DD` UTC; URL unduhan SELALU `releases/download/maps/` + nama file yang lolos `FILE_RE`, katalog
    tidak bisa mengarahkan ke server lain; pembaruan hanya bila tanggal katalog > tanggal header file terpasang) ·
    `map/MapDownloader.kt` (satu unduhan, thread `MapDownload`, `<file>.part` + HTTP Range, server mengabaikan Range
    → tulis ulang; putus → coba lagi 2..60 s maks 6×; ruang = sisa + 1 GB (`StatFs`); selesai → SHA-256 +
    `OfflineMapFile.open` → fsync → rename; gagal cek → `.part` dibuang; `OfflineMaps.invalidate()` = pindai ulang
    tanpa tunggu 60 s) · Pengaturan → Peta & navigasi → **Peta jalan offline** (daftar dimuat hanya saat diketuk,
    jaringan berkuota/hotspot → ketuk kedua, hapus → ketuk kedua, atribusi ODbL). Rilis dibuat/diperbarui dengan
    `python -I scripts/offline_map/publish_maps.py id:English:Indonesia:path.ljmap` (file dulu, `catalog.json`
    terakhir; wilayah lain di katalog dipertahankan). Privasi: GitHub melihat IP + wilayah, tanpa posisi.
    Dijaga `MapCatalogTest`, `MapDownloadLogicTest`. **Belum diuji di perangkat.**
    **Perbaikan tinjauan v1.22.2**: (1) `publish_maps.py` hanya menganggap katalog kosong bila HTTP 404 — galat lain
    menghentikan publish (dulu: run `only=<id>` bisa menulis katalog berisi wilayah itu saja dan melewati pengaman
    ukuran/tanggal); wilayah yang diganti dikeluarkan dulu dari katalog sementara selama file barunya diunggah, unggah
    gagal → katalog = wilayah yang benar-benar ada. (2) `<file>.part.sha` = SHA-256 katalog saat `.part` mulai ditulis;
    beda / tidak ada (`.part` app lama) → mulai dari 0 (dulu sisa versi lama ditempeli byte versi baru → SHA gagal di
    akhir, kuota terbuang). (3) `OfflineMapFile` memegang handle sejak `open` (file diganti di path sama tetap dibaca
    versi lamanya) dan tidak membuka ulang sesudah `close` → `ClosedException` → `OverpassClient.load` mencari sekali
    lagi; `OfflineMaps` memasang daftar baru sebelum menutup yang lama. (4) Server menutup tanpa byte = percobaan gagal
    (jeda + batas 6×; dulu loop cepat tanpa akhir). Dijaga `MapDownloadLogicTest`, `OfflineMapFileTest`.
    **Semua kelompok pulau Indonesia** (15 Des): Jawa+Madura, Sumatra+Kep. Riau, Kalimantan+Bangka Belitung,
    Sulawesi, Bali+Nusa Tenggara, Maluku, Papua (batas = poligon Geofabrik). Matriks 7 job build (maks 3 paralel)
    → artefak → SATU job publish (katalog ditulis sekali; wilayah gagal dilewati, run tetap merah).
    **Daftar wilayah = `scripts/offline_map/regions.json`** (`geofabrik` path, `id`, `file`, `name_en`, `name_id`;
    divalidasi `publish_maps.py --plan`). Negara lain lewat issue "Offline map request" (label `map-request`):
    pemilik menyetujui dengan menambah satu baris, lalu Actions → Offline road maps → Run workflow, `only` = id.
    Cek dulu: `.osm.pbf` ≲ 3 GB (file < 2 GB, RAM build 16 GB), negara besar dipecah sub-wilayah Geofabrik.
    **Otomatis tiap 3 bulan** (permintaan pemilik 15 Des): `.github/workflows/offline-maps.yml` di repo publik
    (1 Jan/Apr/Jul/Okt 03:17 UTC + tombol manual `force`): unduh `java-latest.osm.pbf` + `java.poly` Geofabrik,
    tanggal data dari `java/updates/state.txt` (berubah selama unduh → gagal, coba lagi), build `-Xmx10g`, lalu
    `publish_maps.py --only-if-newer --min-size-ratio 0.85` (file < 85 % peta terbit = ditolak). Hanya jalan di
    `malikabdl/Lajur` (`github.token`, `contents: write`); terbit tanpa ditinjau manusia.
  - **Galeri tidak memutar video yang dipilih**: `onDispose(clip.id)` menghentikan VideoView yang sama setelah klip baru
    dimuat. Kini satu VideoView per klip (`key(path)`, `onRelease` = stopPlayback) + pesan galat pemutar di layar.
  - **Nilai rujukan kalibrasi TS10s + dashcam** (diukur dari gambar data 12 Des, bukan dari keluaran app → berlaku untuk v1.21.0; diterapkan manual di Pengaturan → Kalibrasi, bukan bawaan kode): horizon Y **0,336** & titik hilang X **0,486** (titik potong garis jalan, 305 frame ≥ 20 km/h; yakin) · garis kap **0,70** (tepi kap; 0,70–0,78 = kap memantulkan aspal, di bawahnya dasbor) · lebar kendaraan **1,70 m** (Mazda 2 DE 1,695 m; dipakai koridor `FcwRule` & vendor) · tinggi kamera **±1,25 m** (lebar kotak 626 mobil, asumsi 1,75 m; ukur dengan meteran) · HFOV **±65°** (55–70°, skala jarak app + geometri kap + jarak FCW vendor; aliran optik gagal karena pantulan kaca → pastikan lewat langkah 3, dua titik meteran) · k1 ±−0,22 pada f ≈ 1 000 px (kelurusan tepi; hanya lewat papan catur) · lebar lajur 3,5 (kota 3,25) & offset lateral 0 tidak terukur. Diterapkan di TS10s 13 Des (parkir) menggantikan tinggi 1,02 / HFOV 82,3 / horizon 0,500, 0,408 / kap 1,00 / lebar 1,60; build debug punya `CalibSetReceiver` untuk mengisi nilai tepat: `adb shell am broadcast -n com.customadas.teslakw/com.customadas.CalibSetReceiver --ef horizonY 0.336 …` (izin DUMP = hanya shell; tanpa extra = cetak kalibrasi; logcat `CalibSet`). Hitung balik "horizon app ±0,333" dari jarak terlog 12 Des keliru — jangan dipakai. ADAS vendor tidak menyimpan kalibrasi sendiri yang kredibel: bila `isCalibCredible == 0` app mengirim titik hilang/tinggi/lebar dari kalibrasi app → `AdasEngine.applyConfig` membaca balik konfigurasi vendor dan mencatat baris log `ADASCFG` (credible sebelum/sesudah, vp, tinggi, lebar).
- **Pengaturan tidak bisa ditutup v1.22.3** (laporan pengguna di TS10s, 17 Des): bar sistem atas TS10s (±100 px,
  Back/Home, muncul sesaat saat tepi atas tersentuh) menutupi tombol Tutup/Simpan (y 36–113 px) dan tombol Back sistem
  tidak berbuat apa-apa di Pengaturan. Kini `SettingsScreen` digeser `WindowInsets.systemBarsIgnoringVisibility` (atas,
  juga saat bar tersembunyi) dan `BackHandler` = sama dengan Tutup (ada perubahan → "Buang?" 3 s, ketuk/Back kedua =
  tutup tanpa simpan). Diuji di emulator Android 12 2000×1200 @240 dpi; **belum diuji di TS10s**.
- **Brand, README, & Landing Page GitHub Pages** (`fae1bd7`..`f6edeb5`):
  - Identitas & logo **Opsi A — Perspektif Lajur** (`docs/assets/lajur-logo-dark.svg`, `lajur-logo-light.svg`, `lajur-favicon.svg`, `docs/brand-guidelines.md`) + pembaruan Android Adaptive Icon (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`).
  - `README.md` & `README.id.md` diperbarui dengan gaya `awesome-readme`, logo adaptif light/dark, fitur `v1.20.2`, dan tangkapan layar terbaru.
  - Landing page tema **Dusk** di `docs/` (`index.html`, `styles.css`, `tokens.css`, `base.css`) live di `https://malikabdl.github.io/Lajur/` dengan toggle bilingual `En | Id` (`En` bawaan), copy sudah melalui `/humanizer` (`sloplint: 0 FAIL, 0 WARN`), dan navbar gradasi seamless + frosted glass saat scroll (`v=1202c`).
- Uji perangkat nanti (v1.20.5 sudah terpasang, pemeriksaan perangkat lulus): uji dashcam MP4 loop 5 GB + pemutar Galeri, `Baca Plat` ML Kit pada rekaman nyata, Auto Night Boost malam, TomTom live traffic di jalan, warna lampu dengan `session_view.py` pada rekaman persimpangan (siang/malam), OBD dengan ELM327 nyata (PID didukung?), serta Camera2 di head unit tanpa F-Vision / kamera USB yang dikenali sistem.
