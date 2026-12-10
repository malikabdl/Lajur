# Status Proyek Lajur

_Diperbarui: 2026-12-06_

## Ringkasan

Kode Fase 1 **lengkap secara struktur**: pembungkus native F-Vision (kamera + ADAS), YOLOv8 TFLite,
fusion sensor, renderer 3D bird's-eye (OpenGL ES 3.0), HUD Compose, wizard kalibrasi, mode demo,
throttling termal, skrip ADB, dan unit test.

> ✅ **Fase 6 ter-build (v0.6.0, 2026-12-06).** 52/52 unit test lulus. APK debug ~30 MB, hanya
> `lib/armeabi-v7a`. **Belum diuji di TS10s.** Detail fitur: AGENTS.md §10.5–§10.9.
>
> Catatan Windows: bila Gradle gagal dengan `Unable to establish loopback connection`, set
> `TEMP`/`TMP` ke path pendek (mis. `C:\tmp\gradle-tmp`) sebelum `gradlew.bat`.

## Apa yang sudah diverifikasi

| Item | Cara verifikasi | Hasil |
|---|---|---|
| Kontrak JNI `UvcCamera` (35 native) & `AdasJniInterface` (15 native) | `python -I scripts/verify_jni_contract.py` — javac + `javap -s` dibandingkan dengan tabel dari smali/dex F-Vision | **SEMUA COCOK** |
| Kelas data `com.adasplus.data.*` (field & tipe) | idem | cocok |
| `.so` = ELF32 ARM, tidak ada folder arm64 | idem | OK |
| Semua native yang dipanggil wrapper memang diekspor `.so` | idem | OK |
| Matematika proyeksi tanah (IPM) pulang-pergi piksel↔meter | simulasi Python identik dengan Kotlin | error < 0.1% |
| Estimasi jarak mobil 10–30 m (data sintetis) | simulasi Python | error < 0.2% |
| Kamera chase renderer (ego, 10 m, 40 m, horizon terlihat) | proyeksi numerik | OK |
| Skrip PowerShell | parser PowerShell | 0 error |
| Skrip bash | `bash -n` | OK |
| Jalur LUT preprocess = rumus lama (FLOAT32/INT8/UINT8) | unit test `YoloPreprocessorTest` | identik |
| NEON benar-benar terkompilasi | `llvm-objdump` (`vmla.i32`, `vqmovun.s32`, `vst3.8`) | OK |
| NEON == Kotlin bit-exact | self-test otomatis di perangkat (log `YoloPreprocessor: self-test native: beda=0`) | **perlu cek di TS10s** |
| Algoritma kalibrasi papan catur | Python OpenCV, 12 gambar sintetis (fx 540, k1 −0.22, k2 0.05) | fx 539,7 · k1 −0,219 · k2 0,049 · RMS 0,16 px |
| Koreksi distorsi pulang-pergi | unit test `DistortionTest` | OK |
| Logika bunyi peringatan | unit test `AlertPolicyTest` | OK |
| Principal point & pitch | unit test `DistortionTest` (cx/cy di luar tengah + distorsi) | OK |
| I420 → NV21 perekam | unit test `DatasetRecorderTest` | OK |
| YOLO11n format output | `[1,84,3549]` sama dgn v8n, deteksi bus.jpg setara | OK (desktop 60 ms vs v8n ~20 ms) |
| Kalman tracking (mendekat / diam / rem mendadak, 30 seed) | unit test `KalmanCvBankTest` | RMS di bawah batas; >100x lebih halus dari selisih-hingga |
| Parser ELM327 (spasi, tanpa spasi, echo, header CAN, NO DATA) | unit test `Elm327Test` | OK |
| Izin APK | `aapt dump permissions` | tanpa READ_PHONE_STATE; + BLUETOOTH(_ADMIN) |
| `autolabel.py` | 3 foto (1 duplikat) → 2 gambar berlabel kelas jalan + yaml | OK |

## Struktur kode

```
app/src/main/java/
  com/huiying/cameramjpeg/UvcCamera.java      shim JNI libuvccamera-lib (nama WAJIB sama)
  com/serenegiant/usb/IFrameCallback.java ...  interface callback yang diharapkan native
  com/adasplus/adas/AdasJniInterface.java      shim JNI libAdasLib (native obfuscated a..p)
  com/adasplus/data/*.java                     objek data yang dibaca/ditulis native
  com/customadas/
    CustomAdasApplication.kt   singleton (kalibrasi, GPS, termal, pipeline)
    MainActivity.kt            lapisan: BirdEyeView -> PiP kamera -> HUD -> Settings
    adas/      AdasEngine (init lisensi + proses 85 ms), LicenseProvisioner, AdasData (kontrak)
    camera/    FVisionCamera, FVisionDeviceLocator (VSFILE/HWC), FrameRingBuffer, CameraPreviewView
    yolo/      YoloEngine (GPU -> XNNPACK), YoloPreprocessor (I420 -> RGB letterbox), Detection
    fusion/    PerceptionFusion (IoU match YOLO+FCW, tracker, TTC), WorldState (kontrak)
    render/    BirdEyeRenderer (instanced, frustum culling, low-poly), BirdEyeView (FPS cap), ShaderUtil
    pipeline/  AdasPipeline (thread AdasWorker), DemoScenario
    ui/        HUDOverlay, SettingsScreen (wizard 4 langkah + ADAS), HudState
    util/      Calibration(Manager), GroundProjector, DistanceEstimator, ThermalMonitor, SpeedProvider, FpsCounter
app/src/test/java/com/customadas/...           unit test JVM (proyeksi, jarak, ring buffer, termal)
scripts/                                        toolchain, install, logcat, thermal, benchmark, export YOLO, verifikasi JNI
```

## Langkah build (sekali)

1. Pastikan `license.properties` di root berisi lisensi kamera Anda (format: lihat `license.properties.example`).
   File ini **gitignored** — jangan di-commit / dibagikan.
2. Siapkan toolchain (mengunduh SDK & Gradle, meminta persetujuan lisensi SDK):
   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts\setup_toolchain.ps1
   ```
3. (Opsional tapi disarankan) model YOLO:
   ```powershell
   python scripts\export_yolo.py --sizes 416
   ```
   Tanpa model, app tetap jalan (ADAS vendor + renderer), HUD menampilkan `YOLO NONE`.
4. Test + build:
   ```powershell
   .\gradlew.bat testDebugUnitTest assembleDebug
   ```

## Uji di Topway TS10s

1. Aktifkan ADB wireless di head unit, lalu:
   ```powershell
   powershell -File scripts\install.ps1 -Device 192.168.1.10:44867
   ```
2. Di jendela lain, pantau log:
   ```powershell
   powershell -File scripts\logcat_jni.ps1 -Device 192.168.1.10:44867
   ```
3. Baris log yang **diharapkan**:
   ```
   AdasEngine : adasInit -> 1
   AdasEngine : verifyResult = 1
   AdasPipeline: ADAS init=true state=READY
   AdasPipeline: YOLO init=true backend=GPU (atau CPU_XNNPACK)
   FVisionCamera: Streaming dari /storage/.../VSFILE
   BirdEyeRenderer: Renderer siap: Mali-G52 ...
   CustomAdas : STATS render=30.0 pipe=... (tiap 5 s)
   ```
4. Urutan uji yang disarankan:
   1. **DEMO: ON** (tanpa kamera) → pastikan renderer 3D, lajur, mobil, peringatan FCW/LDW di HUD bergerak.
   2. **DEMO: OFF**, colok dashcam → status `KAMERA xx fps`, tombol **KAMERA** untuk PiP preview.
   3. Status lisensi harus **LISENSI OK (verify=1)**.
   4. **PENGATURAN** → wizard: HFOV → tinggi & horizon (pakai preview) → jarak (parkir di belakang mobil 10 m, HITUNG) → lebar lajur (AMBIL saat jalan lurus) → SIMPAN.
   5. Benchmark & termal 30 menit:
      ```powershell
      powershell -File scripts\benchmark.ps1 -Device 192.168.1.10:44867 -DurationSec 1800
      ```
      ```powershell
      powershell -File scripts\thermal_monitor.ps1 -Device 192.168.1.10:44867 -DurationSec 1800
      ```

## Troubleshooting

| Gejala (HUD / log) | Kemungkinan penyebab | Tindakan |
|---|---|---|
| `libAdasLib GAGAL LOAD` / `UnsatisfiedLinkError` | `.so` tidak ter-ekstrak atau ABI salah | cek `extractNativeLibs`, jalankan ulang `verify_jni_contract.py` |
| `LISENSI BELUM DISET` | `license.properties` kosong saat build | isi lalu build ulang |
| `adasInit -> 0` | file `.dat` model tidak tersalin | cek `filesDir/adas/` via `adb shell run-as com.customadas.teslakw ls files/adas` |
| `LISENSI DITOLAK (verify=…)` | deviceCode/secretKey/uuid tidak cocok | samakan dengan nilai di F-Vision asli |
| `KAMERA tidak ditemukan` | izin penyimpanan belum diberi / dashcam belum ter-mount | beri izin, cek `adb shell cat /proc/mounts` |
| render < 30 FPS & suhu tinggi | throttling termal aktif | normal; lihat level di HUD |

## Risiko & batasan yang diketahui

- Kode Kotlin ditulis tanpa kompilator → build pertama mungkin butuh perbaikan kecil.
- Perilaku `libuvccamera-lib` saat `drawESFrame()` dipanggil sebelum frame pertama belum diuji (PiP hanya dibuat bila status STREAMING).
- Kalibrasi intrinsik masih HFOV manual (checkerboard OpenCV = Fase 2).
- Model YOLO = COCO umum; akurasi motor/angkot Indonesia akan naik bila di-fine-tune (Fase 2).
- Jarak terkalibrasi di wizard memakai jarak hasil fusion (vendor FCW 60% + YOLO 40%).

## Uji tambahan Fase 2 di TS10s

1. Log `YoloPreprocessor: ... backend=NEON` dan `self-test native: beda=0` — bila `KOTLIN`, kirim log-nya.
2. HUD baris YOLO menampilkan `GPU/NEON` atau `CPU_XNNPACK/NEON`; bandingkan `preMs` di STATS.
3. Notifikasi "Lajur aktif" muncul. Aktifkan **Tetap jalan di latar belakang** (tab ADAS) → buka navigasi → peringatan tetap berbunyi.
4. Kalibrasi papan catur: cetak papan 9×6 sudut dalam (10×7 kotak), kotak 25 mm, tempel di papan rata. Wizard langkah 1 → AMBIL ≥ 8 posisi → HITUNG → RMS < 1 px → SIMPAN.

## Uji tambahan Fase 3 di TS10s

1. Pengaturan → ADAS → model **YOLO11n 416** → SIMPAN → bandingkan `YOLO … ms` di HUD / `yoloMs` STATS dengan **v8n 416**.
2. Aktifkan **Rekam dataset** → HUD menampilkan `● REC n frame` saat berkendara > kecepatan min.
   Cek: `adb shell ls /sdcard/CustomAdas/dataset/`.
3. Setelah kalibrasi papan catur, nilai cx/cy tampil di pesan HITUNG; pastikan proyeksi lajur di 3D tetap lurus.

## Uji tambahan Fase 4 di TS10s

1. Pair adaptor ELM327 di Bluetooth head unit → Pengaturan → ADAS → **Kecepatan dari OBD-II** → SIMPAN.
   HUD di bawah angka kecepatan: `OBD` (hijau). Log `ObdSpeed: OBD terhubung: …`. Bila mesin mati: `OBD NO_DATA`.
2. Mode DEMO: angka jarak/kecepatan relatif di FCW banner lebih stabil (tidak melompat) dibanding v0.3.
3. Jalan nyata: TTC peringatan tidak muncul acak saat mobil depan stabil; muncul cepat saat mobil depan mengerem.

## Uji tambahan Fase 5 di TS10s

1. Horizon otomatis: berkendara lurus ≥ 40 km/h beberapa menit → Pengaturan langkah 2: "Horizon otomatis"
   menampilkan X/Y (≥ 60 sampel). Bandingkan dengan slider manual; tekan **PAKAI HORIZON OTOMATIS** → SIMPAN.
   Jarak FCW/YOLO ke mobil di depan harus tetap konsisten (cek dengan langkah 3).
2. Rekam sesi: Pengaturan → ADAS → **MULAI REKAM SESI** → HUD `● SESI n frame` (~10/detik) → STOP.
   Folder `/sdcard/CustomAdas/sessions/<tgl_jam>/` berisi JPEG + `results.jsonl`.
3. Replay: tombol `▶ <sesi>` → HUD `REPLAY <sesi> i/n`, kecepatan `REPLAY`, 3D/HUD bergerak sesuai rekaman,
   peringatan berbunyi seperti saat direkam. **STOP REPLAY** → kamera tersambung lagi dalam ±3 s.
4. PC: `python scripts/session_view.py --pull <IP:port> --session <tgl_jam>` → `sessions/<tgl_jam>.mp4`.

## Uji tambahan Fase 6 di TS10s

1. HUD baris YOLO kini `… · 1/N`. Model v8n-416 di GPU diharapkan N=1–2; paksa model 640 → N naik otomatis,
   `Pipe` fps tidak boleh turun jauh. Saat suhu WARM/HOT N minimal 2/4.
2. Pengaturan langkah 2 → **Terapkan otomatis** ON → berkendara lurus > 10 menit. Bila horizon kalibrasi meleset,
   log `AdasService: Horizon otomatis: (…) -> (…)` muncul dan nilai slider berubah ≤ 0,03 per langkah.
3. A/B model di PC: `python scripts/compare_models.py <folder sesi> --stride 10 <model A> <model B>`
   (atau `--labels` pada dataset yang sudah ditinjau).

## Hasil debug pertama di TS10s (2026-12-06)

| Komponen | Hasil |
|---|---|
| Load libAdasLib | OK setelah `libcrypto.so` diganti versi F-Vision |
| Lisensi ADAS | `verifyResult = 1` (lokal) |
| `adasInit` | 1 setelah urutan diubah: setUserInfo → verifySecretKey → adasInit |
| YOLO | GPU delegate aktif, preprocess NEON bit-exact |
| Kamera | protokol ENDPOINT (USB 1902:3241) **jalan**: ~14,6 fps setelah (1) dashcam dicabut-colok (sebelumnya `videoFrameSize = 0`, juga di F-Vision) dan (2) `SetUploadAdasDataStatus(true)` dipanggil sebelum init |
| ADAS | ~6–7 fps, 2 ms/frame |
| YOLO v8n-416 GPU | **125–140 ms** (target 30 ms) → penjadwal 1/4, ~2–4 fps; deteksi orang → objek 3D terlihat |
| Render 3D / HUD | 27 fps, suhu 55–58 °C (WARM) |

Optimasi v0.7.0 (lihat AGENTS.md §10.10): YOLO asinkron + cache kernel GPU + perbaikan penjadwal → YOLO ~7,2 fps
(batas termal WARM), ADAS ~9,8 fps, kamera 14,6 fps stabil; init GPU 0,3 s (run pertama setelah install ~20 s, kamera
menunggu), kamera mulai ~2 s setelah app dibuka.

**PENTING:** F-Vision tidak boleh berjalan bersamaan (berebut USB → app abort di library vendor). Bila app crash
berulang saat kamera dibuka: `adb shell am force-stop com.fvision.camera` atau nonaktifkan F-Vision.
Benchmark backend di perangkat: `adb shell am start -n com.customadas.teslakw/com.customadas.YoloBenchActivity` (build debug).

Berikutnya: uji jalan raya (lajur ADAS, FCW, jarak) dan pantau suhu 30 menit.

## Optimasi v0.8.0 "seimbang" + v0.8.1 bentuk objek 3D (2026-12-06) — BELUM diuji di perangkat

v0.8.1: objek di tampilan 3D tidak lagi kotak polos (orang, motor, sepeda, lampu lalu lintas, rambu stop, roda/lampu
belakang kendaraan) dan mobil sendiri = Mazda 2 DE putih (pratinjau: `docs/preview/`) — cek di mode DEMO atau saat jalan.

Detail: AGENTS.md §10.11. Ringkas: worker menunggu frame baru (wait/notify, bukan polling 4 ms; YOLO tidak menyalin
frame 1,38 MB bila tidak ada frame baru), render 3D & pratinjau kamera dibatasi 20 fps (Choreographer), termal
hysteresis 2 °C, animasi kedip HUD hanya saat peringatan aktif, model YOLO persegi panjang (256×416, 384×640).

A/B di PC (`compare_models.py`, road8 dipotong tengah ke 16:9 = 49 gambar / 259 kotak):

| Model | F1 | Latensi PC |
|---|---|---|
| v8n 416 (default) | 0,571 | 31 ms |
| v8n 256×416 | 0,555 | 25 ms |
| v8n 640 | 0,623 | 52 ms |
| v8n 384×640 | 0,623 | 38 ms |

Kalibrasi INT8 (coco128 vs road8) tidak mengubah hasil. 416 tetap default (256×416 turun 0,016 > batas 0,01);
384×640 menggantikan 640 sebagai cadangan kedua.

Uji perangkat berikutnya (saat mobil menyala):
1. `adb shell am force-stop com.fvision.camera`, lalu install APK v0.8.0.
2. `adb shell am start -n com.customadas.teslakw/com.customadas.YoloBenchActivity --es models "yolov8n_int8_416.tflite,yolov8n_int8_256x416.tflite,yolov8n_int8_384x640.tflite"` — catat median GPU sustained.
3. App utama 5 menit (parkir): baris STATS (yolo fps/ms, ADAS fps, render, suhu/level) vs v0.7.0
   (YOLO ~7,2 fps, ADAS ~9,8, suhu 55–61 °C).
4. Bila 384×640 di GPU ≤ ~90 ms: pertimbangkan sebagai default (F1 +0,05 vs 416).
5. Run pertama setelah install: init GPU ~20 s (kompilasi kernel) — normal; kamera menunggu.

## UI 3D v0.9.0 (2026-12-06) — BELUM diuji di perangkat

Tema siang/malam otomatis, jalan peta OSM di 3D + panel peta kiri, kamera Tampak belakang/atas, HUD berkendara baru
(detail: AGENTS.md §10.12). 86 unit test lulus; APK tetap hanya `armeabi-v7a`. Pratinjau PC: `docs/preview/v09_*.png`.

Catatan privasi: fitur peta mengirim area sekitar posisi (sel ~1 km) ke server OpenStreetMap/Overpass dan mengunduh
tile peta. Tanpa internet → pakai cache; bila tidak ada → tampilan jalan sintetis seperti v0.8. Matikan di Pengaturan.

Uji di TS10s (mobil menyala):
1. `adb shell am force-stop com.fvision.camera` → install APK.
2. Setelah GPS fix: panel peta muncul, jalan simpang 3D sejajar jalan nyata (offset GPS ± 5 m wajar), berputar sesuai arah.
3. Ganti Tampak belakang / Tampak atas; ego tidak tertutup bar bawah; sembunyikan/tampilkan peta (3D bergeser ke tengah).
4. Tema: Pengaturan → TERANG/GELAP, lalu OTOMATIS (berganti saat matahari terbenam).
5. Baris STATS 5 menit vs v0.8.1: render tetap 20 fps, YOLO turun ≤ 10%, suhu tidak naik berarti.
6. Tanpa internet (hotspot mati): tidak crash, jalan sintetis/cache.

## Navigasi v1.0.0 (2026-12-06) — BELUM diuji di perangkat

Navigasi gabungan: rute OSM (garis biru 3D + kartu belokan + suara Indonesia) + petunjuk Google Maps/Waze dari
notifikasi (info macet). Detail: AGENTS.md §10.13. 110 unit test lulus; APK tetap hanya `armeabi-v7a`.
Pratinjau: `docs/preview/v10_nav_*.png`.

Privasi: teks pencarian, posisi, dan tujuan dikirim ke server OpenStreetMap (Nominatim, OSRM). Isi notifikasi
Google Maps/Waze hanya dibaca di perangkat.

Uji di TS10s (mobil menyala):
1. `adb shell am force-stop com.fvision.camera` → install APK.
2. Akses notifikasi: Pengaturan → "BUKA AKSES NOTIFIKASI", atau
   `adb shell cmd notification allow_listener com.customadas.teslakw/com.customadas.nav.NavNotificationListener`.
3. Parkir: Navigasi → cari tujuan → "Mulai (OSM)": garis biru di 3D & peta selaras jalan, kartu + suara tepat waktu.
4. Sengaja salah belok: "Keluar rute" → rute ulang dalam ±5–25 s.
5. "Mulai + Google Maps": kartu menampilkan panah/jarak Google Maps (label "Google Maps"), suara app diam;
   cek apakah app kembali ke depan sendiri setelah 5 s (bila tidak, kembali manual).
6. FCW kritis (DEMO) saat suara navigasi bicara → suara terpotong.
7. Suara bahasa Indonesia: bila Pengaturan → TTS tidak punya id-ID, pasang paket suara Google TTS Indonesia.
8. STATS 5 menit saat navigasi vs v0.9: render 20 fps tetap, YOLO turun ≤ 5%.

## Mode kartu homescreen v1.1.0 (2026-12-06) — BELUM diuji di perangkat
Ringkas: app terdaftar sebagai app peta (`APP_MAPS`) + `geo:`; tata letak ringkas otomatis di jendela kecil/display lain;
ADAS tetap jalan saat app di kartu tertutup app lain; widget 4×2 cadangan. Detail: AGENTS.md §10.14.

Daftar uji di TS10s (mobil menyala, F-Vision di-force-stop):
1. Kartu peta launcher → "Lajur" muncul di daftar app → dipilih → tampil ringkas (kecepatan kecil, tanpa panel peta/bar bawah).
2. Buka app lain layar penuh → DEMO FCW tetap berbunyi (service jalan).
3. Tombol ⛶ / ketuk kartu → layar penuh; kembali ke home → kartu tetap jalan.
4. Widget 4×2: kecepatan & belokan terbarui ±1 s; ketuk membuka app; force-stop service → "ADAS mati".
5. Tautan `geo:` dari app lain (mis. `adb shell am start -a android.intent.action.VIEW -d "geo:-6.1754,106.8272"`) → navigasi mulai.
6. STATS: render di kartu ≤ 20 fps; suhu tidak lebih tinggi dari layar penuh.
7. Bila launcher tidak menyematkan app: uji freeform `adb shell am start --windowingMode 5 -n com.customadas.teslakw/com.customadas.MainActivity`.

## Asisten pintar v1.2.0 (2026-12-06) — BELUM diuji di perangkat
Detail: AGENTS.md §10.15. Daftar uji di TS10s:
1. Jalan ber-tag `maxspeed` (cek di openstreetmap.org) → rambu muncul ±2 s; lewat batas +5 km/h ≥ 3 s → nada + suara.
2. DEMO → FCW kritis: nada + "Awas, rem!"; folder baru di `/sdcard/CustomAdas/events/` (±80 frame) bisa diputar di Replay (`kejadian/…`).
3. Menu ⋯ → SIMPAN KEJADIAN → banner "Kejadian disimpan" + REC.
4. Berhenti di belakang mobil, mobil maju → "Mobil depan sudah jalan" sekali; bandingkan `stopgo=` di STATS.
5. Navigasi + peringatan bersamaan: peringatan memotong suara navigasi.
6. Pengaturan → 6. Asisten: perjalanan tercatat setelah diam 10 menit.
7. STATS: beban pra-buffer kejadian (4 fps JPEG) — suhu/fps tidak memburuk dibanding v1.1; bila berat, matikan rekam kejadian.
8. Dataset pintar: `scripts/dataset_report.py --raw <folder hasil adb pull>`.

Catatan: data `maxspeed` OSM Indonesia belum lengkap → rambu sering tidak muncul (bukan bug).

## Uji perangkat v1.2.1 (2026-12-06, parkir) — LULUS sebagian
| Uji | Hasil |
|---|---|
| Kartu launcher (freeform 719×465 dp) | tata letak KARTU, ⛶, kecepatan & kartu belokan mini (setelah perbaikan multi-window) |
| Service tetap jalan saat masuk kartu | OK setelah perbaikan (dulu pipeline mati: start "ditunda" tanpa coba lagi) |
| Tautan `geo:-6.1754,106.8272` | rute OSRM 25,8 km, 21 langkah, kartu belokan + garis di panel peta |
| DEMO → FCW → rekam kejadian | dipicu; tanpa kamera 0 frame → folder dibuang (perbaikan) |
| Kamera + ADAS + YOLO | cam 15 · ADAS 10 · YOLO 7–8 fps (65–122 ms) · render 18 · 55–59 °C WARM |
| Peta OSM | sel pusat dulu → 844 ruas / 9 384 segitiga, jalan terdekat 11 m, `map=3`, tetapi jalan **tidak tampak** di 3D — TERBUKA (AGENTS §10.16) |
| Pindah kartu ↔ layar penuh 11× | tanpa crash setelah perbaikan `return@Column` (dulu crash Compose `Stack.pop`) |
| Belum | suara TTS, rambu batas, "mobil depan sudah jalan", istirahat, widget, ringkasan perjalanan — butuh berkendara |

## v1.5.0 (2026-12-06) — BELUM diuji di perangkat
| Uji | Harapan |
|---|---|
| Cari "Monas", "Stasiun Bogor" | hasil muncul di bawah kolom; keyboard tertutup otomatis |
| Cari alamat lengkap gaya Google (No., RT/RW, Kec., Kota, kode pos) | hasil muncul dengan catatan "Hasil untuk "Jalan …, …"" |
| Cari teks ngawur / tempat tak ada di OSM | "Tidak ditemukan di peta OSM…" + tombol "Cari … di Google Maps" membuka Google Maps |
| Tanpa internet / jam head unit salah | pesan "Gagal mencari: tidak ada internet / DNS" atau "SSL gagal — cek jam & tanggal" |
| Parkir mesin hidup (GPS goyang) | kolom ketik tetap aktif, keyboard tidak tertutup sendiri |
| DEMO FCW saat navigasi | banner "REM!/JAGA JARAK" utuh di atas kartu belokan |
| Ketuk kartu belokan | daftar 5 belokan + Akhiri + tiba; tutup sendiri 15 s; Akhiri di dock hilang selama terbuka |
| Kompas & zoom peta (berhenti) | Arah ↔ Utara tersimpan setelah restart; zoom ± kembali otomatis 20 s; saat jalan zoom hilang |
| Jam | kanan atas, berganti tepat tiap menit; turun ke bawah PiP saat Kamera dinyalakan |
| Buka Pengaturan lalu jalan > 8 km/h | Pengaturan terlipat, HUD & peringatan terlihat, pil "dijeda"; berhenti → kembali dengan perubahan yang belum disimpan masih ada |
| Stepper Asisten / Rekaman | − / + mengubah nilai; tombol mati di batas |

## v1.4.0 pola Figma (2026-12-06) — BELUM diuji di perangkat
| Uji | Harapan |
|---|---|
| Teks HUD | ukuran seragam (46/36/28/24/18/16/14), tidak ada teks terpotong di 1333×800 dp & kartu launcher |
| Navigasi jauh (> 100 m) | kartu belokan putih/gelap netral; < 100 m berubah biru; baris "lalu ↱ … · N m" bila langkah berikutnya ≤ 3 km |
| Kartu belokan vs kecepatan | kartu tidak menutupi angka kecepatan (peta 22–45%) |
| Tanpa navigasi, peta tampil | kartu "Mau ke mana?" + Rumah/Kantor dengan jarak "≈ x km"; ketuk Rumah → rute langsung; belum diatur → lembar navigasi |
| Dock saat navigasi | pil "Akhiri" → "Yakin?" → rute berhenti; tanpa ketuk kedua kembali "Akhiri" setelah 3 s |
| Pengaturan siang & malam | sidebar 8 grup, cari "obd"/"horizon" memfilter; sakelar & segmen bisa disentuh; Simpan menerapkan; "Uji peringatan (DEMO)" menutup & memulai DEMO |
| Keyboard cari | muncul & tidak menutupi isi secara permanen (adjustResize/pan ROM) |

## v1.3.1 UX (2026-12-06) — BELUM diuji di perangkat
| Uji | Harapan |
|---|---|
| Buka app | layar pembuka sampai kamera tampil (atau ketuk); tidak macet > 30 s |
| DEMO FCW kritis | tepi merah berdenyut, "REM!", ekor jarak & sorot merah; suara tetap |
| DEMO LDW | sisi lajur merah berkedip + tepi kiri/kanan |
| Gestur | ketuk ganda ganti tampak; tahan → "kejadian disimpan"; usap atas → lembar navigasi |
| Menu saat > 5 km/h (OBD/GPS) | hanya Simpan kejadian + teks kunci; peta tidak bisa digeser |
| Peta saat berhenti | geser → "Kembali ke posisi"; seret pegangan → lebar berubah & tersimpan setelah restart |
| Pergantian siang/malam (Pengaturan tema) | 3D & HUD berubah halus ±2 s, tanpa kedip |
| Bunyi klik tombol | terdengar pelan; tidak bila suara sistem dimatikan |
| STATS | render fps setara v1.3.0 |

## v1.3.0 UI modern (2026-12-06) — BELUM diuji di perangkat

| Cek di TS10s | Harapan |
|---|---|
| Layar 3D siang & malam | langit bergradasi, tanpa garis/kotak hitam (shader `screen_*` & alpha per-verteks terkompilasi di Mali) |
| Ego | bayangan lembut di bawah mobil, karpet biru memudar ke depan |
| DEMO (menu ⋯) | mobil depan bercincin biru + tag "NN m / ±km/h" mengikuti mobil; FCW → cincin oranye/merah, tag diganti banner |
| HUD | angka kecepatan tanpa kartu; titik status hanya muncul bila ada masalah; dock ikon bisa disentuh (belakang/atas, Navigasi, Kamera, ⋯) |
| Navigasi | kartu biru "100 m / Jl. … / Di bundaran, ambil keluar ke-2"; dock: tiba · sisa · menit |
| Kartu launcher | kecepatan kiri atas, belokan mini tengah, ⛶ kanan atas |
| STATS | render fps tidak turun > 2 dibanding v1.2.2 (2 pass layar penuh tambahan) |

## v1.2.2 (2026-12-06) — BELUM diuji di perangkat
1. Kamera (tombol Kamera) di layar penuh: PiP di kanan atas, tidak menutupi mobil ego / kartu kecepatan, dengan & tanpa panel peta.
2. Mulai navigasi → `adb shell am force-stop com.customadas.teslakw` → buka lagi: kartu "Melanjutkan navigasi…" lalu rute muncul lagi.
3. Stop navigasi / tiba → force-stop → buka: navigasi TIDAK berlanjut.

## Fase 7 (berikutnya — butuh data/perangkat)

1. Uji lapangan 30 menit di TS10s: `benchmark.ps1` + termal; catat N penjadwal, fps, suhu maksimum.
2. Dataset Indonesia ≥ 1500 foto → tinjau label → `colab_finetune.ipynb` → `compare_models.py --labels` vs v8n COCO
   → pasang model 8 kelas bila F1 lebih tinggi.
3. Kalibrasi jarak otomatis dari lebar lajur standar (3,5 m) saat lurus, mirip horizon otomatis.

## Uji v1.6.0 (model 3D bersudut tumpul) di TS10s
- [ ] Tampak belakang & atas: mobil sendiri, mobil depan, truk, bus, motor, orang tampil membulat (tidak ada lubang / muka hilang = lilitan segitiga benar)
- [ ] Jalan, lajur, rute, karpet & bayangan tidak berubah (atribut 5–7 bernilai 0 di geometri non-objek)
- [ ] STATS: render fps tetap ±18–20 dan suhu tidak naik dibanding v1.5 (DEMO 5 menit)
- [ ] Termal HOT: objek kembali jadi kotak sederhana (lowPoly)
- [ ] v1.6.1 LOD: objek berubah tumpul ↔ kotak sekitar 23–27 m tanpa berkedip; tidak ada objek hilang di batas itu

## Lampu mobil + cuaca v1.7.0 (2026-12-07) — BELUM diuji di perangkat
- [ ] Malam: lampu belakang & sorot lampu depan ego tampil; siang: mati (mode Otomatis)
- [ ] Terowongan / parkiran bawah tanah siang: lampu menyala ±2 s setelah gelap, mati ±5 s setelah keluar
- [ ] Logcat: unduhan Open-Meteo berhasil (tiap 10 menit), label cuaca di bawah jam sesuai langit
- [ ] Pengaturan → Efek cuaca: Hujan / Kabut / Badai / Mendung tampil seperti `docs/preview/v17_*.png`
- [ ] STATS render fps & suhu saat hujan/badai (1 pass layar penuh tambahan) vs cerah
- [ ] Sakelar Cuaca internet mati → tidak ada permintaan ke open-meteo.com

## Panel peta CARTO + Lapisan OSM v1.11 / v1.11.1 (300 unit test lulus, 2026-12-10) — BELUM diuji di perangkat
- [ ] Panel peta tanpa CARTO key: tetap Mapnik (malam dibalik); setelah isi CARTO key sendiri di Pengaturan → Peta & navigasi → Voyager (siang) / Dark Matter (malam) tajam, panel bersih tanpa label bawaan (`mapLabels` OFF), tanpa kotak loading abu-abu
- [ ] Pergerakan peta halus (`MapGlide`), mobil di 67% dari atas saat heading-up, tidak ada lompatan kasar
- [ ] Zebra crossing, rel kereta + palang merah-putih (lampu merah menyala malam/terowongan), tiang lampu OSM di tepi kiri (tidak ganda dengan YOLO), papan exit tol + pil hijau `EXIT …` tidak menimpa angka kecepatan
- [ ] Masuk jembatan → dinding beton rendah di tepi jalan sendiri (jembatan melintang lain tidak memotong jalan); masuk terowongan → dinding tinggi + tema memudar ke malam + lampu mobil menyala
- [ ] Peringatan suara/banner: perlintasan kereta (ON), rest area tol (ON); persimpangan berlampu / polisi tidur / exit tol (OFF bawaan) tidak membanjiri saat berkendara kota; diam saat FCW aktif
- [ ] Objek 3D v1.11.1: roda truk/bus terpisah kiri-kanan + kaca depan truk, lampu belakang motor menyala malam, pelat `stopSign` & kanopi `tollGate` lurus bebas kedip (Z-fighting)
- [ ] Audit HMI/3D/Mali-G52 v1.12 / v1.12.1 (301 unit test): hujan/salju tampil utuh di Mali-G52 (`highp` hash), kilat badai hanya di langit, tanpa Z-fighting antara zebra/karpet/bayangan/marka, `NavCard` redup saat `REM!` (tidak tabrakan), `ExitTag` menghindari `NavCard` & kecepatan, terowongan 2,6 m + portal & rel baja + bantalan terbaca jelas, bayangan kontak kendaraan lain & cat ego malam tidak silau, tiang APILL lengan & rambu STOP/berdiri selalu di luar tepi jalan (`kerbHalfWidth` / `roadsideX`), `QuickDestCard` di bawah peta + `voyager_nolabels`, lebar lajur Langkah 4 terekam otomatis saat melaju lalu bisa diambil saat berhenti
- [ ] Marka multi-lajur & pelacakan lajur v1.13–v1.13.2 (309 unit test): mendukung penuh tag OSM `lanes` 1–12 (termasuk 10/12 lajur 1 & 2 arah), `lanes:forward`/`lanes:backward` asimetris, `width` fisik, & `lane_markings=no`; garis putus-putus & garis ganda 2 arah tampil rapi tanpa dobel garis fallback; mobil duduk di lajur 1..N tanpa keluar pita aspal, berpindah mulus mengikuti Kamera ADAS (`laneCenterX` wrap + `ldwState`) atau cadangan GPS, tiang APILL/rambu STOP tepat di bahu aktual, dan kendaraan lawan tampil tampak depan (kaca depan & lampu depan putih-kuning menyala malam)
- [ ] Variabel OSM jalan Indonesia lengkap v1.14–v1.17 (312 unit test): flyover/underpass `layer` bebas saling potong, warna `surface` beton/aspal/paving/tanah, polisi tidur 3D belang kuning, jalur Busway/TransJakarta & panah `turn:lanes` + jalur sepeda & trotoar (mati otomatis saat `lowPoly`), `lit` PJU malam, `roundabout` lock, peringatan jalan rusak / turunan curam / zona sekolah jam aktif / hazard / `maxheight` (`cellv5` fallback `cellv4`)
- [ ] STATS: render fps & suhu setara v1.10; sakelar "Objek jalan dari peta" OFF mematikan visual OSM 3D
