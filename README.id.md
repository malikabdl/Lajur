<a id="top"></a>

<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/lajur-logo-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/lajur-logo-light.svg">
  <img src="docs/assets/lajur-favicon.svg" alt="Logo Lajur" width="88" height="88">
</picture>

<h1>Lajur</h1>

<p>
  <strong>ADAS 3D tenang di head unit Android 32-bit.</strong><br>
  Deteksi YOLOv8n, jalan 3D OpenStreetMap Indonesia, lalu lintas langsung TomTom, dashcam loop MP4 5 GB, dan baca plat nomor offline.
</p>

<p>
  <a href="README.md">English</a> · <strong>Bahasa Indonesia</strong> · <a href="https://malikabdl.github.io/Lajur/">Landing Page</a> · <a href="docs/brand-guidelines.md">Brand</a>
</p>

<p>
  <a href="#-fitur">Fitur</a> ·
  <a href="#-demo">Demo</a> ·
  <a href="#-mulai-cepat">Mulai cepat</a> ·
  <a href="#%EF%B8%8F-arsitektur">Arsitektur</a> ·
  <a href="#%EF%B8%8F-rencana">Rencana</a> ·
  <a href="#-tanya-jawab">Tanya jawab</a>
</p>

![Versi](https://img.shields.io/badge/versi-1.21.0-9aa8ff?style=flat-square&labelColor=141824)
![Android](https://img.shields.io/badge/Android-12-3ddc84?style=flat-square&logo=android&logoColor=white&labelColor=141824)
![ABI](https://img.shields.io/badge/ABI-armeabi--v7a-ebbf86?style=flat-square&labelColor=141824)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?style=flat-square&logo=kotlin&logoColor=white&labelColor=141824)
![OpenGL ES](https://img.shields.io/badge/OpenGL%20ES-3.0-5586a4?style=flat-square&logo=opengl&logoColor=white&labelColor=141824)
![TFLite](https://img.shields.io/badge/YOLOv8n-INT8%20GPU-ff6f00?style=flat-square&logo=tensorflow&logoColor=white&labelColor=141824)
![Test](https://img.shields.io/badge/unit%20test-417%20lulus-3ddc84?style=flat-square&labelColor=141824)
![License](https://img.shields.io/badge/lisensi-AGPL--3.0-2563eb?style=flat-square&labelColor=141824)

</div>

<br>

<div align="center">
  <img src="docs/readme/demo.gif" alt="Demo Lajur: navigasi, peringatan tabrakan dan lajur, batas kecepatan, hujan, badai, kabut, mode kartu" width="800">
  <br><sub>Render pratinjau PC pada resolusi head unit 2000×1200 — bukan rekaman perangkat.</sub>
</div>

## 🧭 Mulai dari sini

| Anda punya | Ke mana |
|---|---|
| **Agent AI coding** (Claude Code, Codex, Gemini CLI, Cursor…) dan head unit Android | [Pasang dengan agent AI](#-pasang-dengan-agent-ai): tempel [`PROMPT.id.md`](PROMPT.id.md). Agent memeriksa head unit dan dashcam Anda, memilih tingkat, lalu memasang Lajur — selalu bertanya sebelum mengubah apa pun. |
| **Topway TS10s + dashcam F-Vision**, tanpa agent | [Cara manual](#cara-manual), lalu [Kamera & ADAS langsung](#kamera--adas-langsung-dashcam-kompatibel-f-vision). |
| **Head unit atau dashcam lain** | Lihat [Perangkat yang didukung](#perangkat-yang-didukung), jalankan `python -I scripts/probe.py`, lalu kirim [laporan perangkat](https://github.com/malikabdl/Lajur/issues/new?template=device_report.yml). |
| **Sekadar ingin lihat** | [Demo](#-demo) di bawah. |

## 📑 Daftar isi

- [Mulai dari sini](#-mulai-dari-sini)
- [Kenapa Lajur?](#-kenapa-lajur)
- [Fitur](#-fitur)
- [Demo](#-demo)
- [Perangkat keras](#-perangkat-keras)
- [Mulai cepat](#-mulai-cepat)
- [Arsitektur](#%EF%B8%8F-arsitektur)
- [Alat bantu](#-alat-bantu)
- [Privasi](#-privasi)
- [Rencana](#%EF%B8%8F-rencana)
- [Tanya jawab](#-tanya-jawab)
- [Terima kasih](#-terima-kasih)
- [Lisensi](#-lisensi)

## 💡 Kenapa Lajur?

Head unit Android aftermarket ada di mana-mana di Indonesia, dan banyak yang dijual bersama dashcam USB berlisensi
**ADAS** — tapi app bawaannya hanya menggambar beberapa garis di atas gambar kamera. Lajur memakai kamera yang sama
untuk membangun **gambaran jalan 3D** utuh: siapa di depan, seberapa cepat Anda mendekat, di mana lajur Anda, ke mana
tujuan Anda, dan bagaimana cuacanya — semuanya diproses di perangkat, disetel untuk chip 32-bit yang sederhana.

## ✨ Fitur

| | | |
|:---:|---|---|
| 🚗 | **Tampilan jalan 3D** | Mesh ego Mazda 2 halus (`v1.19.1`: normal `≤ 38°` + clearcoat glossy, kaca reflektif & velg metalik `< 0,2 ms`) + seluruh 8 kelas objek jalan raya dengan bayangan kontak, LOD jarak, dan **kendaraan lawan arah menghadap depan dengan lampu menyala**. |
| 🛣️ | **Variabel penuh OSM jalan Indonesia** | Jalan **multi-lajur 1–12 lajur** (`lanes:forward`/`backward`, `width`, `lane_markings`), **flyover/underpass** (*Jersey barrier*, PJU ritmis & *drop shadow*), **`surface`** (beton tol, aspal, paving, tanah), **Busway/TransJakarta** (`highway=busway` & `bus:lanes`), panah **`turn:lanes`**, **jalur sepeda hijau**, **trotoar Indonesia** (kanstin belang hitam-putih & *guiding block* kuning), **karpet merah ZoSS**, **gantry ETLE 3D**, **papan biru Rest Area**, **rambu Hazard**, **portal `maxheight`**, **jembatan sungai rangka baja**, **terowongan LED + lampu instan 0 ms**, rel KAI, gerbang tol, & papan exit tol. |
| 🧭 | **Pelacakan lajur berbantuan kamera** | Melacak posisi lajur ego (`lajur 1 / 2 / 3 / …`) memadukan garis lajur ADAS (LDW) + fallback GPS, penguncian bundaran, serta menghindari jalur busway sebagai lajur bawaan. |
| 🎯 | **Deteksi di perangkat** | YOLOv8n INT8 di GPU Mali-G52, tracking Kalman, jarak & kecepatan relatif dari satu kamera. |
| 📐 | **Kalibrasi yang terlihat** | Gambar dashcam langsung di Pengaturan dengan horizon dan garis 5–30 m dari nilai yang sedang diatur. Ukur satu objek pakai meteran, Lajur menghitung FOV dan horizon sendiri. |
| ⚠️ | **HMI nol tabrakan & peringatan** | FCW dan LDW dengan suara, tepi layar merah/oranye, dan banner `"REM!"` yang meredupkan `NavCard` otomatis agar tidak pernah bertabrakan. Semua tombol sentuh `≥ 52 dp`, ikon putar balik LHT Indonesia, dan `ExitTag` berjarak anti-tumpang-tindih. |
| 🗺️ | **Navigasi & Live Traffic (BYOK)** | Cari alamat, rute, kartu belokan dengan `"lalu …"`, suara petunjuk, **kartu ETA/jam tiba & panah ego berhalo putih**; opsi **TomTom API key** (gratis 2.500 rute/hari tanpa CC) mewarnai garis rute 2D & 3D sesuai macet (**biru / kuning / merah / merah tua**) dengan penyegaran ETA tiap 5 menit & **fallback otomatis OSRM**; bisa mengikuti Google Maps / Waze. |
| 🚦 | **Asisten pintar** | Batas kecepatan OSM, `"mobil depan sudah jalan"`, lampu lalu lintas (`"lampu sudah hijau"`, merah lama), kamera kecepatan, gerbang tol, perlintasan kereta, rest area, **turunan/tanjakan curam (`≥ 8%`)**, **jalan rusak (`smoothness`)**, **bundaran**, **zona sekolah (jam aktif Sen–Sab 06.00–16.00)**, **area rawan (`hazard`: tikungan tajam / banjir / longsor)**, dan **batas tinggi kolong `maxheight`** (`Mati / 2,2 / 2,8 / 3,5 m`). |
| 🌧️ | **Cuaca & lampu langsung** | Hujan, gerimis, kabut, mendung, badai petir (kilat hanya di langit atas `≤ 12%`, shader aman FP16 Mali-G52), dan salju; lampu menyala otomatis saat malam/terowongan dengan **penguatan `+15%` di jalan tanpa PJU (`lit=no`)**. |
| 🌓 | **Siang / malam** | Tema dan cat bodi ego beradaptasi halus mengikuti posisi matahari (cat malam lembut tanpa silau). |
| 🪟 | **Kartu & widget** | Tampil di kartu peta homescreen head unit (`719×465 dp`), plus widget 4×2. |
| 🌡️ | **Sadar suhu** | FPS, laju deteksi, dan lapisan 3D dekoratif (trotoar, jalur sepeda, panah `turn:lanes`) turun otomatis saat head unit panas (`lowPoly`). |
| 🎞️ | **Dashcam MP4 5 GB, Galeri & Baca Plat** | Perekam **dashcam loop MP4 1 menit** H.264 720p (bawaan 5 GB ≈ 4,5 jam, bisa diatur 1–10 GB, auto-jeda `> 65 °C`), **Auto Night Boost** untuk malam gelap, auto-MP4 kejadian, **Galeri & Pemutar Video MP4** langsung di Lajur, serta tombol **Baca Plat Nomor Indonesia offline** (ML Kit bundled + koreksi TNKB). |

<p align="right"><a href="#top">kembali ke atas ↑</a></p>

## 🎬 Demo

<table>
<tr>
<td width="50%"><img src="docs/preview/v119_carto_tomtom_combined.png" alt="CARTO Voyager & Dark Matter dengan TomTom Live Traffic"><br><sub><b>CARTO @2x + TomTom Live Traffic (v1.19)</b> — peta Voyager siang & Dark Matter malam digabung warna kemacetan & delay ETA real-time</sub></td>
<td width="50%"><img src="docs/preview/v119_ego_smooth_vs_old.png" alt="Perbandingan model 3D Mazda 2 halus"><br><sub><b>Model 3D Mazda 2 Halus (v1.19.1)</b> — smooth crease normals (≤ 38°) + clearcoat glossy & kaca reflektif tanpa beban 4× MSAA</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/preview/v117_katalog_8_kelas.png" alt="Katalog lengkap 8 kelas objek 3D v1.17.0"><br><sub><b>Katalog 8 kelas objek 3D + ego Mazda 2</b> — pejalan kaki, mobil, truk boks, bus, motor cyan, sepeda mint, APILL PM 49/2014 & rambu STOP</sub></td>
<td width="50%"><img src="docs/preview/v117_ui_hud_nav_siang.png" alt="HUD navigasi aktif v1.17.0"><br><sub><b>HUD Navigasi aktif</b> — ikon putar balik LHT, tombol ≥ 52 dp, <code>ExitTag</code> berjarak, <code>LeadTag</code>, & <code>QuickDestCard</code> di bawah</sub></td>
</tr>
<tr>
<td><img src="docs/preview/v117_arteri_jakarta_siang.png" alt="Arteri Jakarta siang"><br><sub><b>Arteri kota Indonesia (siang)</b> — jalur Busway terakota, panah <code>turn:lanes</code>, jalur sepeda hijau & trotoar beton</sub></td>
<td><img src="docs/preview/v117_arteri_jakarta_malam.png" alt="Arteri Jakarta malam"><br><sub><b>Arteri kota Indonesia (malam)</b> — penguatan lampu +15% di ruas tanpa PJU (<code>lit=no</code>) & cat ego malam lembut</sub></td>
</tr>
<tr>
<td><img src="docs/preview/v113_oncoming_sheet.png" alt="Kendaraan lawan arah tampak depan"><br><sub><b>Kendaraan berlawanan arah</b> — jalan 2 arah (2 lajur & 4+ lajur LHT) tampil menghadap depan dengan lampu utama menyala</sub></td>
<td><img src="docs/preview/v113_multilane_sheet.png" alt="Multi-lajur OSM"><br><sub><b>Multi-lajur 1–12 lajur OSM & pelacakan lajur</b> — posisi lajur 1 / 2 / 3 berbantuan kamera ADAS + fallback GPS</sub></td>
</tr>
<tr>
<td><img src="docs/preview/v112_nav_fcw_malam.png" alt="Peringatan tabrakan kritis malam"><br><sub><b>Peringatan tabrakan kritis (malam)</b> — <code>NavCard</code> meredup otomatis agar pil <code>REM!</code> tidak pernah bertabrakan</sub></td>
<td><img src="docs/preview/v117_flyover_beton.png" alt="Flyover tol beton"><br><sub><b>Flyover tol beton (<code>layer=1</code>)</b> — pemisahan 3 tingkat kedalaman agar jalan bawah tidak menembus</sub></td>
</tr>
<tr>
<td><img src="docs/preview/v117_polisi_tidur_3d.png" alt="Polisi tidur 3D"><br><sub><b>Polisi tidur 3D</b> — 3 strip kuning-amber melintang di aspal dari OSM <code>traffic_calming</code></sub></td>
<td><img src="docs/preview/v110_kalibrasi.png" alt="Pratinjau kalibrasi"><br><sub><b>Kalibrasi kamera yang terlihat</b> — garis horizon & 5–30 m langsung; cocokkan FOV & pitch dari ukuran meteran</sub></td>
</tr>
</table>

<details>
<summary><b>Gambar lainnya</b> (Pengaturan v1.17, terowongan, jembatan, rel KAI, gerbang tol, cuaca, mode kartu, OBD)</summary>
<br>

| | |
|---|---|
| <img src="docs/preview/preview_zona_sekolah_zoss.png" alt="Zona Selamat Sekolah ZoSS"> | <img src="docs/preview/v118_semua_gap_sheet.png" alt="ETLE, Rest Area, Hazard, maxheight"> |
| **Zona Sekolah ZoSS (`v1.18`)** — karpet merah, rambu kuning & badge aktif | **ETLE, Rest Area, Hazard & `maxheight` (`v1.18`)** — 4 objek 3D baru |
| <img src="docs/preview/v118_jembatan_perbandingan.png" alt="Jembatan beton vs sungai rangka baja"> | <img src="docs/preview/v118_terowongan_perbandingan.png" alt="Terowongan portal & lampu LED"> |
| **Jembatan (`v1.18`)** — beton vs rangka baja sungai (`cellv6`) | **Terowongan (`v1.18`)** — mulut portal, lampu LED & lampu mobil instan 0 ms |
| <img src="docs/preview/v118_flyover_trotoar.png" alt="Flyover PJU & trotoar kanstin Indonesia"> | <img src="docs/preview/v118_fase4_sheet.png" alt="HMI ETA & preset Asisten"> |
| **Flyover PJU & Trotoar Indonesia (`v1.18`)** — Jersey barrier & kanstin belang | **Upgrade HMI (`v1.18`)** — kartu ETA peta, panah ego berhalo & preset Asisten |
| <img src="docs/preview/v117_ui_pengaturan_asisten.png" alt="Pengaturan Asisten v1.17.0"> | <img src="docs/preview/v112_terowongan_dalam.png" alt="Terowongan 3D"> |
| Pengaturan — Asisten v1.17.0 (turunan curam, jalan rusak, sekolah, hazard, `maxheight`) | Terowongan 3D — dinding 2,6 m + balok portal atas berkala |
| <img src="docs/preview/v112_kereta_siang.png" alt="Perlintasan kereta 3D"> | <img src="docs/preview/v112_jembatan_siang.png" alt="Jembatan 3D"> |
| Perlintasan rel kereta api KAI 3D — rel baja, bantalan & palang merah-putih | Jembatan 3D dengan pembatas tepi |
| <img src="docs/preview/v112_exit_tol_siang.png" alt="Papan Exit Tol 3D"> | <img src="docs/preview/v110_tol_siang.png" alt="Gerbang tol siang"> |
| Papan Exit Tol 3D + pil HUD `ExitTag` | Gerbang tol 3D di depan (siang) |
| <img src="docs/preview/v110_tol_malam.png" alt="Gerbang tol malam"> | <img src="docs/preview/v17_cuaca_semua.png" alt="Semua cuaca"> |
| Gerbang tol malam hari | Semua efek cuaca langsung |
| <img src="docs/preview/v13_card_night.png" alt="Mode kartu"> | <img src="docs/preview/v19_settings_obd_night.png" alt="Pengaturan OBD"> |
| Mode kartu homescreen | Data mesin OBD-II di Pengaturan |
| <img src="docs/preview/v19_speed_camera_rain.png" alt="Kamera kecepatan"> | <img src="docs/preview/v11_widget.png" alt="Widget"> |
| Kamera kecepatan di depan, saat hujan | Widget homescreen 4×2 |

Galeri lengkap: [`docs/preview/galeri_ui.html`](docs/preview/galeri_ui.html) (buka di browser).

</details>

## 🔧 Perangkat keras

| Komponen | Yang dipakai |
|---|---|
| Head unit | Topway TS10s · Unisoc UIS7862 · Android 12 · 2000×1200 · **hanya 32-bit** |
| Kamera | Dashcam USB F-Vision, 1280×720, dengan lisensi ADAS sendiri |
| Opsional | Adaptor OBD-II ELM327 Bluetooth untuk kecepatan yang lebih tepat |

### Perangkat yang didukung

Lajur butuh Android 8.0+ yang bisa menjalankan app ARM 32-bit (`armeabi-v7a`). Fitur yang jalan tergantung kameranya:

| Tingkat | Yang dibutuhkan | Yang didapat |
|---|---|---|
| **0 · coba** | Head unit atau HP apa pun yang kompatibel | DEMO, replay sesi, tampilan 3D, navigasi, cuaca |
| **1 · kamera** | Kamera USB umum atau kamera HP | *Belum ada — masuk [rencana](#%EF%B8%8F-rencana)* |
| **2 · penuh** | Dashcam USB F-Vision, file vendornya, dan lisensi ADAS dashcam itu sendiri | Kamera langsung, peringatan lajur & tabrakan, YOLO, semua fitur |

Head unit yang sudah dicoba (dari [`devices/`](devices/)):

<!-- devices:start -->
| Head unit | Android · SoC | Dashcam | Tingkat | Status | Diuji |
|---|---|---|---|---|---|
| [Topway TS10s](devices/topway-ts10s/) | 12 · Unisoc UIS7862 | F-Vision USB (1902:3241) | 2 · penuh | ✅ jalan | 1.2.1 · 2026-12-06 |
<!-- devices:end -->

Sudah mencoba di perangkat lain? Kirim [laporan perangkat](https://github.com/malikabdl/Lajur/issues/new?template=device_report.yml) — nanti jadi baris baru di sini.

## 🚀 Mulai cepat

### 🤖 Pasang dengan agent AI

Clone repo ini, buka agent coding Anda (yang bisa menjalankan perintah shell) di folder itu, di komputer yang
terhubung ke head unit lewat ADB, lalu tempel prompt dari [`PROMPT.id.md`](PROMPT.id.md) dengan nama head unit dan
dashcam Anda. Agent akan:

1. tersambung lewat ADB dan menjalankan pemeriksaan baca-saja [`scripts/probe.py`](scripts/probe.py);
2. mencadangkan daftar paket dan pengaturan, serta mencatat cara membatalkan setiap perubahan;
3. memilih tingkat yang didukung perangkat Anda; untuk dashcam F-Vision, file vendor ditarik dari head unit
   **milik Anda sendiri** (`setup_vendor.py --from-device`);
4. build, pasang, dan memeriksa Lajur lewat screenshot dan log, lalu menutup ADB lagi.

Agent bertanya sebelum mengubah apa pun di head unit. Lisensi ADAS Anda disalin dari app dashcam bawaan head unit oleh skrip
yang tidak pernah menampilkannya — tidak kepada Anda, tidak juga kepada agent.

> [!WARNING]
> Lakukan semua ini saat mobil **parkir**.

### Cara manual

```powershell
# 1. Toolchain: JDK 17, Android SDK, NDK
powershell -ExecutionPolicy Bypass -File scripts\setup_toolchain.ps1

# 2. Model YOLO (file .tflite tidak disimpan di Git)
python scripts\export_yolo.py --sizes 416

# 3. Uji + build — tanpa file vendor di bawah, app jalan dalam mode DEMO / replay
.\gradlew.bat testDebugUnitTest assembleDebug

# 4. Pasang lewat ADB wireless
powershell -File scripts\install.ps1 -Device 192.168.1.10:44867
```

### Kamera & ADAS langsung (dashcam kompatibel F-Vision)

Pustaka native dan model F-Vision / adasplus **tidak disertakan** — milik pemegang haknya. Lajur mengambilnya, beserta
lisensi ADAS dashcam Anda, dari app dashcam yang sudah ada di head unit **Anda**. Di perangkat acuan app itu F-Vision;
head unit lain membawa app sendiri, jadi cari dulu nama paketnya: buka app itu di head unit lalu jalankan
`python -I scripts/probe.py` (lihat `foreground_app`).

```powershell
python -I scripts\setup_vendor.py --from-device --package <app dashcam> --dry-run   # apakah file-nya bisa dipakai?
python -I scripts\setup_vendor.py --from-device --package <app dashcam>             # pasang
python -I scripts\license_from_device.py --package <app dashcam> --launch           # lisensi -> license.properties, tanpa ditampilkan
```

`setup_vendor.py` juga bisa membaca APK, zip, atau folder yang sudah Anda punya (`--source <path>`). Setiap file
dicocokkan SHA-256-nya dengan versi yang sudah diuji; tanpa file ini app menampilkan "Pustaka F-Vision tidak terpasang"
dan berjalan dalam mode DEMO / replay. `license_from_device.py` bisa bekerja karena SDK ADAS menulis lisensinya ke log
setelah ADAS diaktifkan di app dashcam; bila app Anda tidak begitu, isi `license.properties` sendiri dari
`license.properties.example`. Lisensi itu milik dashcam Anda: jangan dibagikan.

> [!NOTE]
> App dashcam selain F-Vision hanya bisa dipakai bila membawa pustaka yang sama (kelima file "cocok") dan dashcam-nya
> memakai ID USB `1902:3241` atau `1902:3333`. Selain itu perlu perubahan kode — kirim laporan perangkat.

> [!TIP]
> Tutup paksa app dashcam bawaan dulu — dua app yang membaca dashcam bersamaan membuat kamera macet.

<details>
<summary><b>Log yang diharapkan saat pertama jalan</b></summary>

```
AdasEngine  : verifyResult = 1
AdasPipeline: ADAS init=true state=READY
AdasPipeline: YOLO init=true backend=GPU
BirdEyeRenderer: Renderer siap: Mali-G52 ...
CustomAdas  : STATS render=20.0 pipe=15.0 ...
```

Langkah uji lengkap di perangkat: [`docs/STATUS.md`](docs/STATUS.md).
</details>

<p align="right"><a href="#top">kembali ke atas ↑</a></p>

## 🏗️ Arsitektur

```mermaid
flowchart LR
    CAM[Dashcam F-Vision<br/>USB · I420 1280×720] --> RB[(Ring buffer<br/>3 slot · tanpa alokasi)]
    RB --> ADAS[libAdasLib<br/>lajur + FCW]
    RB --> YOLO[YOLOv8n INT8<br/>GPU delegate]
    ADAS --> FUS[PerceptionFusion<br/>homografi + Kalman]
    YOLO --> FUS
    GPS[GPS / OBD-II] --> FUS
    FUS --> WS{{WorldState<br/>immutable}}
    WS --> R3D[BirdEyeRenderer<br/>OpenGL ES 3.0]
    WS --> HUD[HUD Compose]
    WS --> AST[AssistCenter<br/>suara · batas · kejadian]
    NET[OSM · OSRM · Open-Meteo] --> R3D
    NET --> HUD
```

<details>
<summary><b>Peta paket</b></summary>

| Paket | Tugas |
|---|---|
| `camera/` | Sumber frame (dashcam ENDPOINT/NOR, replay sesi), ring buffer |
| `adas/` | Pembungkus JNI libAdasLib, penyiapan lisensi lokal |
| `yolo/` | Mesin TFLite, preprocess NEON, penjadwal adaptif |
| `fusion/` | Proyeksi ke tanah, tracking Kalman, horizon otomatis |
| `render/` | Renderer 3D, shader GLSL, bentuk objek, palet |
| `ui/` | HUD, panel peta, kartu belokan, Pengaturan |
| `nav/` | Cari alamat, rute, pencocokan posisi, suara |
| `assist/` | Batas kecepatan, mobil depan jalan, istirahat, perjalanan, lampu |
| `weather/` | Open-Meteo → efek layar |
| `map/` | Jalan + batas kecepatan dari Overpass (dengan cache) |

</details>

**Aturan desain:** hanya 32-bit · tanpa alokasi di jalur frame dan gambar · `WorldState` immutable antara persepsi
dan render. Kontrak dan catatan teknis per versi ada di [`AGENTS.md`](AGENTS.md).

## 🧰 Alat bantu

| Skrip | Fungsi |
|---|---|
| `install` · `logcat_jni` · `benchmark` · `thermal_monitor` (`.ps1` / `.sh`) | Pasang, pantau log, ukur FPS/CPU, catat suhu |
| `export_yolo.py` · `compare_models.py` | Ekspor YOLOv8 → TFLite INT8, A/B model (P/R/F1, latensi) |
| `autolabel.py` · `dataset_report.py` · `finetune_yolo.py` · `colab_finetune.ipynb` | Dataset jalan Indonesia → fine-tune |
| `session_view.py` | Rekaman sesi → MP4 beranotasi |
| `verify_jni_contract.py` | Cek tanda tangan JNI terhadap pustaka native |
| `probe.py` · `setup_vendor.py` · `license_from_device.py` | Pemeriksaan perangkat baca-saja dan tingkat dukungan · pasang file vendor dari perangkat atau APK Anda · salin lisensi ADAS dari app bawaan tanpa menampilkannya |
| `gen_device_table.py` | Bangun ulang tabel perangkat dari `devices/*/device.json` |
| `offline_map/OfflineMapBuilder.java` | Extract OSM (`.osm.pbf` + `.poly`, mis. Jawa dari Geofabrik) → peta jalan offline `.ljmap`; salin ke `/sdcard/CustomAdas/maps/`, jalan di wilayah itu tidak pernah diminta ke internet. Jawa dan kelompok pulau Indonesia lainnya juga bisa diunduh di app (Pengaturan → Peta & navigasi → Peta jalan offline) |
| `offline_map/publish_maps.py` | `.ljmap` → `catalog.json` (ukuran, SHA-256, tanggal data) + unggah ke rilis `maps` tempat app mengunduh; `.github/workflows/offline-maps.yml` membangun ulang tiap wilayah di `offline_map/regions.json` (semua kelompok pulau Indonesia) dari Geofabrik tiap 3 bulan; negara lain lewat issue *Offline map request* |

## 🔒 Privasi

Gambar kamera tidak pernah keluar dari head unit. Permintaan keluar hanya:

| Layanan | Yang dikirim | Kapan | Cara mematikan |
|---|---|---|---|
| Tile peta OSM, atau CARTO bila Anda mengisi key sendiri · Overpass (jalan; overpass-api.de, bila gagal cadangan overpass.openstreetmap.fr / overpass.private.coffee / overpass.kumi.systems) | Area peta di sekitar mobil | Saat mengambil peta | Pengaturan → Peta OSM |
| Nominatim / OSRM | Teks pencarian, posisi awal, tujuan | Saat mencari / membuat rute | Tidak memakai navigasi |
| Open-Meteo | Koordinat dibulatkan ±11 km | Paling sering tiap 10 menit | Pengaturan → Cuaca internet |
| GitHub Releases (peta jalan offline) | Alamat IP dan wilayah yang dipilih, tanpa posisi | Hanya saat mengetuk Tampilkan wilayah / Unduh | Jangan mengunduh |

Jalan di dalam peta offline (`/sdcard/CustomAdas/maps/*.ljmap`) dibaca dari file dan tidak pernah diminta ke Overpass. Tanpa akun, User-Agent generik. Perjalanan, kejadian, dan rekaman hanya disimpan di perangkat.

<p align="right"><a href="#top">kembali ke atas ↑</a></p>

## 🗺️ Rencana

- [x] Tampilan 3D bird's-eye, fusi YOLO + Kalman, FCW / LDW
- [x] Navigasi OSM, mengikuti Google Maps / Waze
- [x] Asisten pintar: batas kecepatan, mobil depan jalan, istirahat, kejadian, perjalanan
- [x] UI modern, kartu homescreen & widget
- [x] Model 3D sudut tumpul, efek cuaca, lampu otomatis
- [x] Lampu lalu lintas ("lampu sudah hijau"), kamera kecepatan OSM, data mesin OBD (suhu, RPM, aki, kode kerusakan)
- [x] Setup dipandu agent ([`PROMPT.id.md`](PROMPT.id.md)), pemeriksaan perangkat, dan daftar perangkat
- [x] Gerbang tol dari OSM, kalibrasi kamera dengan pratinjau dashcam langsung
- [x] Pembenahan audit eksternal HMI/3D/Mali-G52 (`v1.12`): FCW/NavCard nol tabrakan, tombol sentuh `≥ 52 dp`, shader cuaca aman FP16, pemisahan Z-layer, bayangan kontak, APILL PM 49/2014 & ikon putar balik LHT
- [x] Jalan multi-lajur OSM (1–12 lajur, `lanes:forward`/`backward`, `width`), pelacakan lajur berbantuan kamera, & kendaraan lawan arah tampak depan dengan lampu utama (`v1.13`)
- [x] Dukungan penuh variabel OSM jalan Indonesia 4 fase (`v1.14–v1.17`): `layer` flyover/underpass, `surface` beton/aspal/paving/tanah, polisi tidur 3D, jalur Busway/BRT, panah `turn:lanes`, jalur sepeda & trotoar, `lit` penguatan lampu malam, kunci bundaran, peringatan jalan rusak & turunan curam, serta `cellv5` zona sekolah jam aktif, area rawan & `maxheight`
- [x] Objek 3D jalan & HMI (`v1.18`): karpet ZoSS, gantry ETLE 3D, papan biru Rest Area, rambu Hazard, portal `maxheight`, jembatan sungai/rangka baja (`cellv6`), terowongan LED + lampu instan 0 ms, flyover PJU, trotoar kanstin belang & *guiding block*, kartu ETA peta & preset Asisten
- [x] Opsi **rute anti-macet real-time TomTom (BYOK)** dengan warna kemacetan di peta 2D & jalan 3D, penyegaran ETA tiap 5 menit, & *fallback* otomatis OSRM (`v1.19`)
- [ ] Uji jalan v1.2.2 – v1.19.0 di TS10s
- [ ] YOLO di-fine-tune untuk jalan Indonesia (motor padat, angkot)
- [x] Kamera Android apa pun (Camera2) bila tidak ada dashcam F-Vision: deteksi objek saja
- [ ] Versi umum: deteksi lajur sendiri, 64-bit
- [x] Pilihan tampilan bahasa Inggris (bawaan; bahasa Indonesia di Pengaturan → Tampilan)

## ❓ Tanya jawab

<details>
<summary><b>Apakah bisa dipakai dengan dashcam / head unit saya?</b></summary>

Belum, kecuali dashcam F-Vision di head unit Android 32-bit. Versi umum ada di rencana. Semua fitur tetap bisa dicoba
lewat mode DEMO.
</details>

<details>
<summary><b>Perlu akun untuk peta atau cuaca?</b></summary>

Tidak. OpenStreetMap, OSRM, Nominatim, dan Open-Meteo dipakai tanpa akun atau kunci API (pemakaian non-komersial).
</details>

<details>
<summary><b>Seberapa cepat di TS10s?</b></summary>

Diukur saat parkir (v1.2.1): kamera 15 fps, ADAS 10 fps, YOLO 7–8 fps (65–122 ms di GPU), render 3D 18–20 fps,
55–59 °C.
</details>

<details>
<summary><b>Jarak ke mobil depan salah. Harus bagaimana?</b></summary>

Kalibrasi kamera sekali saat parkir: Pengaturan → Kalibrasi kamera. Isi tinggi kamera, lalu di langkah 3 taruh mobil
atau motor di jalan depan pada dua jarak yang diukur pakai meteran (misalnya 5 m dan 15 m) dan tekan Hitung. Gambar
dashcam menampilkan horizon dan garis 5–30 m selama mengatur. Tanpa kalibrasi, satu TS10s membaca motor 8 m sebagai 21 m.
</details>

<details>
<summary><b>Apakah ini sistem keselamatan?</b></summary>

Bukan — lihat peringatan di bawah.
</details>

## 🙏 Terima kasih

[Ultralytics YOLOv8](https://github.com/ultralytics/ultralytics) (AGPL-3.0) ·
[TensorFlow Lite](https://www.tensorflow.org/lite) ·
[OpenCV](https://opencv.org/) ·
[osmdroid](https://github.com/osmdroid/osmdroid) ·
peta © [kontributor OpenStreetMap](https://www.openstreetmap.org/copyright) ·
rute [OSRM / FOSSGIS](https://routing.openstreetmap.de/) ·
pencarian [Nominatim](https://nominatim.org/) ·
cuaca dari [Open-Meteo.com](https://open-meteo.com/) (CC BY 4.0)

Struktur README terinspirasi dari [awesome-readme](https://github.com/matiassingers/awesome-readme).

## 📄 Lisensi

Hak cipta (C) 2026 malikabdl. Lajur berlisensi [GNU AGPL-3.0](LICENSE). Komponen dan data pihak ketiga tercantum di
[`THIRD_PARTY.md`](THIRD_PARTY.md). Pustaka native F-Vision / adasplus **bukan** bagian dari proyek ini.

> [!WARNING]
> Lajur adalah proyek pribadi dan **bukan sistem keselamatan bersertifikat**. Tetap fokus ke jalan —
> peringatan bisa terlambat, keliru, atau tidak muncul.

---

