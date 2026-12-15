# Prompt pemasangan

[English](PROMPT.md) · **Bahasa Indonesia**

Tempel prompt ini ke agent coding yang bisa menjalankan perintah shell (Claude Code, Codex, Gemini CLI, Cursor, dan
lainnya). Buka agent itu **di dalam clone repo ini**, di komputer yang bisa terhubung ke head unit lewat ADB. Isi dulu
tiga baris `<…>`.

Sebelum mulai:

- **Parkir mobil.** Mesin atau ACC menyala supaya head unit tidak tidur, rem tangan aktif. Colokkan dashcam bila ada.
- Di head unit: Pengaturan → Tentang → ketuk **Nomor build** 7 kali, lalu di **Opsi pengembang** nyalakan USB
  debugging dan, bila ada, debugging nirkabel / jaringan. Catat alamat IP head unit (Pengaturan → Wi-Fi →
  jaringan Anda). Head unit dan komputer harus di **Wi-Fi atau hotspot yang sama**: head unit di hotspot HP tidak
  bisa melihat laptop di Wi-Fi rumah. Sebagian head unit menyimpan opsi pengembang di menu pabrik. Bila begitu, buka
  sendiri dan jangan ubah apa pun selain itu.
- Di komputer: [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) (`adb`),
  Python 3.9+, Git, dan ruang kosong sekitar 10 GB untuk alat build Android.

---

Saya ingin memasang Lajur, app Android di repositori ini, di head unit mobil saya.
Head unit: `<MEREK DAN MODEL>`
Dashcam: `<MEREK DAN MODEL, atau "tidak ada">`
App dashcam di head unit: `<NAMA SEPERTI TERTULIS DI HEAD UNIT, misalnya "F-Vision", atau "tidak tahu">`
Mobil sedang parkir. Kerjakan di perangkat asli langkah demi langkah, periksa setiap langkah dengan screenshot dari
head unit atau lognya, dan tanya saya dulu sebelum hal apa pun yang bergantung pada pilihan saya atau mengubah head
unit. Patuhi aturan dasar di bawah selama sesi ini, dan mulai dari langkah 0. Jawab saya dalam Bahasa Indonesia.

## 0. Uji saya dulu (drill me)

Sebelum menyentuh apa pun, wawancarai saya supaya semua pilihan sudah pasti dari awal.

- **Melanjutkan sesi sebelumnya?** Bila `backup/*/changes.md` sudah ada, baca yang terbaru dulu, tunjukkan daftar
  periksanya dan langkah terakhir yang selesai, lalu tanya apakah lanjut dari situ. Jangan membuat cadangan baru atau
  mengulang wawancara ini kecuali saya mau. Tetap catat di `changes.md` yang sama, di bawah judul tanggal hari ini.
- **Belum di mobil?** Langkah 4 (alat build, model YOLO) dan pembuatan peta offline dari langkah 6 tidak pernah
  menyentuh head unit. Tawarkan mengerjakannya dulu di rumah, supaya saya tidak duduk berjam-jam di mobil dengan ACC
  menyala. Bila saya sudah di mobil dan ada unduhan panjang, ingatkan bahwa ACC yang menyala berjam-jam menguras aki.
- Ajukan **satu pertanyaan sekali**, sertakan rekomendasi Anda, lalu tunggu jawaban saya. Jangan lanjut selama
  jawabannya belum jelas; tanyakan lagi, jangan menebak.
- Sedang buru-buru? Sebelum pertanyaan pertama, tawarkan jalan pintas: tampilkan semua jawaban yang Anda sarankan
  sekaligus sebagai daftar periksa di bawah, dan biarkan saya mengubah butir mana pun sebelum mengonfirmasi. Isi
  hanya rekomendasi yang sungguhan; butir yang bergantung pada fakta tentang saya (tempat saya berkendara, merek,
  komputer saya) diberi "?" dan ditanyakan, jangan ditebak.
- Minimal mencakup:
  1. Head unit, dashcam, dan app dashcam seperti yang saya isi di atas: sudah benar? Mobil parkir, mesin atau ACC
     menyala? Lajur sudah terpasang, dan dari mana (APK GitHub Release, atau saya build sendiri di komputer mana)?
     Itu menentukan apakah build baru bisa memperbaruinya (lihat langkah 6).
  2. Sambungan: debugging nirkabel sudah aktif, dan alamat IP (serta port atau kode pairing) sudah siap?
  3. Unduhan di komputer ini, ya atau tidak untuk masing-masing: alat build Android (sekitar 10 GB) dan model YOLO
     (Ultralytics ikut memasang PyTorch, beberapa GB, plus bobot YOLOv8n; tanpa itu tidak ada deteksi objek).
     Bila probe nanti menunjukkan tingkat 0, ada jalan pintas: pasang APK dari
     [GitHub Releases](https://github.com/malikabdl/Lajur/releases) proyek ini tanpa build (tingkat 0 tidak butuh
     file vendor). Sebutkan versinya dibanding clone ini (`versionName` di `app/build.gradle.kts`): rilisnya bisa
     lebih lama. APK rilis **tanpa model YOLO**, jadi tanpa deteksi objek: DEMO, replay, tampilan 3D, navigasi.
     Bila saya menulis "tidak ada" untuk dashcam, tingkat 0 sudah pasti: tawarkan jalan pintas ini sekarang,
     sebelum unduhan besar apa pun.
  4. Bila probe di langkah 2 nanti menunjukkan tingkat 2 (belum bisa diketahui sekarang, jadi tanyakan sebagai
     "bila"): bolehkah APK app dashcam disalin ke komputer ini untuk membaca file vendor, dan lisensi dibaca dari
     log perangkat? Bila app dashcam bawaan nanti sedang jalan: dihentikan sementara, atau dinonaktifkan?
  5. Data jalan untuk tampilan 3D dan peringatan jalan:
     (a) **offline, Indonesia**: kelompok pulau mana saja? Lajur 1.22 atau lebih baru (APK Release v1.22.0 juga)
     mengunduhnya sendiri lewat internet head unit, tidak ada yang perlu dibuat di sini: Jawa dengan Madura
     (± 520 MB, satu-satunya yang sudah diuji di jalan), Sumatra dengan Kepulauan Riau, Kalimantan dengan Bangka
     Belitung, Sulawesi, Bali dan Nusa Tenggara, Maluku, Papua. App menampilkan ukuran masing-masing; dibangun ulang
     tiap 3 bulan. Tempat dekat perbatasan bisa masuk kelompok yang "tak terduga" (Bali di Nusa Tenggara, Bangka
     Belitung di Kalimantan): bila saya melintasi dua kelompok, ambil keduanya. Dengan Lajur lebih lama, atau bila
     head unit tanpa internet, buat dan salin filenya seperti (b).
     (b) **offline, di luar Indonesia** (atau untuk (a) tanpa unduhan di app): wilayah mana? Dibuat di komputer
     ini, dan belum diuji. Geofabrik punya halaman per negara atau wilayah (kelompok pulau Indonesia di
     `download.geofabrik.de/asia/indonesia.html`). Buka halaman wilayah itu, yang menampilkan peta batasnya, dan
     pastikan tempat saya berkendara ada di dalamnya, alih-alih menebak. Sebutkan dulu ukuran unduhannya.
     (c) **online semua**: data jalan diambil dari Overpass sambil berkendara, memakai data seluler dan mengirim
     area sekitar mobil.
     (a) dan (b) bisa digabung, satu file `.ljmap` per wilayah di folder yang sama; di luar wilayah itu data jalan
     tetap diambil online. Membuat (b) untuk wilayah seukuran Jawa butuh sekitar 11 GB RAM kosong (wilayah lebih kecil butuh lebih sedikit,
     belum diukur), jadi periksa sendiri RAM komputer ini. Bila tidak cukup, tawarkan membuatnya di komputer lain
     lalu menyalin `.ljmap`-nya, atau pilih (c). Komputer itu hanya butuh JDK 17, file
     `scripts/offline_map/OfflineMapBuilder.java`, dan RAM-nya, tanpa Android SDK atau clone penuh. Lalu tanyakan:
     disalin dengan `adb push`, atau saya salin sendiri lewat flashdisk ke `CustomAdas/maps/`? Panel peta 2D dan
     pencarian rute tetap butuh internet.
     Tanyakan juga akses notifikasi untuk kartu belokan Google Maps / Waze.
  6. Di akhir: debugging nirkabel dibiarkan untuk pembaruan atau dimatikan? Siapkan laporan perangkat?
- Lalu tulis ulang semua jawaban saya sebagai satu daftar periksa dan minta saya mengonfirmasinya ("ya, mulai").
  Baru setelah itu mulai langkah 1. Taruh daftar yang sudah dikonfirmasi di bagian atas
  `backup/<yyyymmdd>/changes.md` saat file itu dibuat di langkah 3.
- Bila saya berubah pikiran nanti, perbarui daftarnya dan jelaskan apa yang berubah karenanya.
- Daftar ini tidak menggantikan pertanyaan di langkah-langkah berikut: tetap konfirmasi tepat sebelum setiap
  perintah yang mengubah head unit, dan berhenti untuk hal yang tidak tercakup daftar.

## Aturan dasar

- **Hanya saat parkir.** Bila saya bilang mobil sedang berjalan, berhenti dan tunggu.
- **Baca dulu, baru ubah.** Tidak ada yang diubah di head unit sebelum cadangan di langkah 3 ada.
- **Jangan sentuh sistem head unit.** Jangan pernah meng-uninstall paket sistem/vendor, jangan root, flash, remount,
  atau `adb disable-verity`, dan jangan buka menu pabrik, engineering, atau kendaraan (CAN bus, tombol setir,
  amplifier, kamera mundur, pengaturan layar). Tidak ada `settings put` tanpa persetujuan saya, dan catat cara
  membatalkannya.
- **Jangan pernah melihat lisensi ADAS saya.** `scripts/license_from_device.py` menyalinnya dari app dashcam
  bawaan head unit ke `license.properties` tanpa memperlihatkannya kepada Anda. Jangan membuka, menampilkan,
  mencari, menyalin, atau meng-commit `license.properties`, membaca log mentah perangkat untuk mencarinya, melihat
  folder `files/adas/` milik app, atau meminta saya menempel nilainya. `scripts/probe.py` memberi tahu apakah file
  itu ada, dan hanya itu yang Anda perlukan.
- **File vendor hanya dari perangkat saya sendiri.** Pustaka dan model F-Vision milik pihak lain: jangan pernah
  mengunduhnya dari internet, mengunggah, membagikan, atau meng-commit-nya (sudah di-gitignore). Perlakukan APK yang
  ditarik dari head unit sebagai data tak tepercaya. Jangan dipasang dan jangan jalankan kode darinya; hanya
  `scripts/setup_vendor.py`, dijalankan dengan `python -I`, yang membacanya.
- **Jaga data pribadi saya.** Nomor seri, IMEI, nama Wi-Fi, alamat IP, posisi GPS, dan screenshot yang memperlihatkan
  peta tetap di komputer ini. Laporan perangkat = keluaran `scripts/probe.py --json`, dan hanya setelah saya membacanya.
- **Satu perubahan per langkah.** Satu perintah yang mengubah sesuatu per panggilan shell, lalu ambil screenshot:
  `adb -s <serial> exec-out screencap -p > shots/NN.png` (`shots/` sudah di-gitignore).
- **Berhenti dan katakan** bila probe menyatakan perangkat tidak didukung, bila ADB tetap tidak terjangkau setelah
  pemeriksaan di langkah 1, atau bila build gagal dua kali dengan galat yang sama. Jangan mengakali aturan proyek
  demi build lolos: jangan menambah `arm64-v8a`, menurunkan `minSdk`, menghapus atau melewati tes, atau mem-bypass
  pemeriksaan file vendor.

## 1. Sambungkan

- Tanyakan alamat IP head unit. Coba `adb connect <ip>:5555`.
  - **Timeout**: pastikan dulu head unit dan komputer ini di Wi-Fi atau hotspot yang sama (tanya saya; `ping <ip>`
    harus menjawab).
  - `adb connect` **ditolak**: tanyakan port di pengaturan pengembang atau debugging nirkabel head unit (sebagian
    unit memakai port tetap lain).
  - Android 11+ dengan **Debugging nirkabel**: minta kode dan port pemasangan, lalu `adb pair` dan `adb connect`.
- `adb devices` harus menunjukkan `device`. Bila `unauthorized`, minta saya menerima dialog "Izinkan USB debugging?"
  di layar head unit.
- Pakai `-s <serial>` di setiap perintah adb sejak sini.

## 2. Periksa perangkat keras (baca-saja)

- **Cari nama paket app dashcam** (`<app-dashcam>` di bawah). Tidak semua head unit memakai F-Vision; banyak merek
  membawa app dashcam sendiri. Minta saya membuka app yang biasa saya pakai untuk dashcam di head unit, lalu jalankan
  probe: `foreground_app` di hasilnya adalah app itu. Cocokkan dengan nama yang saya sebut, dan tanya saya bila tidak
  cocok. Bila saya tidak punya app dashcam, lewati.
- Jalankan `python -I scripts/probe.py -s <serial> --app <app-dashcam>` dan jelaskan hasilnya: versi Android, apakah
  head unit bisa menjalankan app 32-bit, dashcam yang terlihat, dan **tingkatnya**:
  - **0 · coba**: tanpa dashcam yang didukung. DEMO, replay sesi, tampilan 3D, navigasi, cuaca.
  - **1 · kamera**: kamera USB umum atau kamera HP. Belum ada (rencana); perlakukan sebagai tingkat 0.
  - **2 · penuh**: dashcam USB yang kompatibel F-Vision dan app-nya membawa pustaka F-Vision / adasplus. Kamera
    langsung, peringatan lajur dan tabrakan, YOLO.
- **App dashcam selain F-Vision:** periksa apakah app itu membawa pustaka yang bisa dipakai Lajur dengan
  `python -I scripts/setup_vendor.py --from-device -s <serial> --package <app-dashcam> --dry-run` (baca-saja: APK app
  disalin ke folder sementara di komputer ini lalu dihapus). Kelima file "cocok" → lanjut sebagai tingkat 2. Bila
  tidak, perlakukan sebagai tingkat 0, jelaskan alasannya, dan tawarkan laporan perangkat.
- Baca [`devices/`](devices/): bila ada folder untuk head unit saya, ikuti catatan pemasangannya.
- Bila probe menyatakan tidak didukung, berhenti di sini dan tawarkan menyiapkan laporan perangkat (langkah 7).
- Beri tahu tingkatnya dan perbarui daftar periksa dari langkah 0: di tingkat 0, coret jawaban khusus tingkat 2; di
  tingkat 2, bacakan lagi jawaban itu dan minta konfirmasi ulang sebelum langkah 5.

## 3. Cadangkan

- Buat `backup/<yyyymmdd>/` (di-gitignore) dan simpan `pm list packages -f`, `pm list packages -d`, `getprop`,
  `settings list global`, `settings list secure`, `settings list system`, serta app beranda saat ini
  (`cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME`).
- Mulai `backup/<yyyymmdd>/changes.md`. Setiap perubahan di head unit nanti dicatat di sana beserta perintah persis
  untuk membatalkannya.

## 4. Lingkungan build

- **Windows:** `powershell -ExecutionPolicy Bypass -File scripts\setup_toolchain.ps1`.
  **Linux / macOS:** JDK 17 dan paket Android SDK di [`CONTRIBUTING.md`](CONTRIBUTING.md) (platform 34,
  build-tools 34.0.0, NDK 25.1.8937393, CMake 3.22.1), dengan `sdk.dir` di `local.properties`.
  Beri tahu saya apa yang akan diunduh sebelum mengunduhnya.
- Model YOLO: `python scripts/export_yolo.py --sizes 416` di virtual environment Python (memasang Ultralytics dan
  mengunduh bobot YOLOv8n). Bila saya menolak, app tetap bisa di-build dan jalan tanpa deteksi objek.
- `gradlew testDebugUnitTest assembleDebug` (`gradlew.bat` di Windows) harus lulus sebelum memasang build sendiri.
  Tidak diperlukan untuk jalan pintas rilis tingkat 0.

## 5. Khusus tingkat 2: file vendor dan lisensi

- Pratinjau dulu: `python -I scripts/setup_vendor.py --from-device -s <serial> --package <app-dashcam> --dry-run`. Skrip ini menarik APK app
  dashcam dan file vendor di penyimpanan bersama ke folder sementara, lalu mencocokkannya dengan hash SHA-256 yang
  sudah diuji. Bila hasilnya benar, jalankan lagi tanpa `--dry-run`.
- File yang tidak ketemu: tanyakan apakah saya punya APK app dashcam atau file ADAS di tempat lain, lalu pakai
  `--source <path>`. Pakai `--allow-mismatch` hanya setelah menjelaskan bahwa versi yang belum diuji bisa crash atau
  gagal cek lisensi, dan hanya bila saya setuju.
- Lisensi: lisensi ADAS dashcam sudah diaktifkan oleh app dashcam bawaan head unit, yang SDK ADAS-nya menuliskannya
  ke log perangkat. Jalankan `python -I scripts/license_from_device.py -s <serial> --package <app-dashcam>`: skrip
  membaca log, menulis `license.properties`, dan hanya menampilkan ringkasan tersamar. Bila hasilnya "not found", tanya
  saya dulu sebelum menambah `--launch` (membuka app dashcam paling lama satu menit, lalu menghentikannya lagi). Masih
  tidak ketemu: minta saya memastikan ADAS sudah aktif di app dashcam, atau mengisi `license.properties` sendiri dari `license.properties.example`.
  Tanpa lisensi Lajur tetap jalan dengan kamera dan YOLO, tetapi tanpa deteksi lajur dan tabrakan dari vendor.
- Build ulang: `gradlew assembleDebug`.

## 6. Pasang dan jalankan pertama kali

- `adb -s <serial> install -r -g app/build/outputs/apk/debug/app-debug.apk`
  (atau `scripts/install.ps1 -Device <serial>` / `scripts/install.sh <serial>`).
  Tingkat 0 dengan jalan pintas rilis: unduh `Lajur-v<versi>.apk` dari halaman GitHub Releases ke folder sementara
  di luar repo. Sebelum memasang, cocokkan SHA-256-nya dengan yang tertulis di catatan rilis
  (`certutil -hashfile <apk> SHA256` di Windows, `sha256sum <apk>` di sistem lain); berhenti bila beda. Lalu pasang
  file itu dengan cara yang sama.
- **Tanda tangan bentrok** (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`): Lajur yang terpasang ditandatangani pihak lain
  (APK rilis, atau build dari komputer lain). Android hanya mengizinkan penanda tangan yang sama memperbarui app.
  Jelaskan pilihannya dan tanya saya: (a) pasang APK jenis yang sama seperti sebelumnya (rilis di atas rilis), atau
  (b) uninstall Lajur dulu dengan `adb -s <serial> uninstall com.customadas.teslakw`, dicatat di `changes.md`. Uninstall
  menghapus pengaturan, kalibrasi, tempat tersimpan, dan daftar perjalanan Lajur; rekaman dan peta offline di
  `/sdcard/CustomAdas/` tetap ada. Lajur bukan paket sistem, jadi ini boleh, tetapi hanya dengan persetujuan saya.
- **Tingkat 2:** bila probe menunjukkan app dashcam bawaan sedang jalan, lakukan pilihan saya di langkah 0. Dua app
  yang membaca dashcam bersamaan membuat kamera macet.
  (a) Hentikan untuk sekarang: `am force-stop <paket>`. App itu bisa menyala sendiri saat dashcam tersambung ulang.
  (b) Nonaktifkan: `pm disable-user --user 0 <paket>`, dicatat di `changes.md` dengan `pm enable <paket>` sebagai
  pembatalnya.
- Jalankan Lajur: `adb -s <serial> shell am start -n com.customadas.teslakw/com.customadas.MainActivity`.
  Saat pertama kali, kernel GPU dikompilasi sekitar 20 detik sebelum kamera terbuka.
- Periksa:
  - screenshot, lalu jelaskan apa yang tampil di layar;
  - `adb -s <serial> logcat -d -s CustomAdas:V AdasPipeline:V AdasEngine:V YoloEngine:V | tail -n 40`.
    Baris `STATS` muncul tiap beberapa detik. Tingkat 2 harus menunjukkan `verifyResult = 1` dan
    `ADAS init=true state=READY` (`state=NO_LICENSE_DATA` berarti lisensi belum ada); tingkat 0 menunjukkan
    `ADAS init=false state=LIB_LOAD_FAILED Pustaka F-Vision tidak terpasang`, dan itu wajar.
  - Tingkat 0: minta saya membuka menu **⋯** dan mengetuk **DEMO**. App berbahasa Inggris secara bawaan;
    Settings → Display → **Language / Bahasa** mengubahnya ke Bahasa Indonesia.
- Bila saya menyetujui akses notifikasi di langkah 0, Lajur bisa menampilkan kartu belokan Google Maps / Waze:
  `adb -s <serial> shell cmd notification allow_listener com.customadas.teslakw/com.customadas.nav.NavNotificationListener`
  (catat; batalkan dengan `disallow_listener`).
- Bila saya memilih **peta jalan offline** di langkah 0, jalan 3D, batas kecepatan, dan peringatan jalan tetap jalan
  tanpa data seluler, dan tidak ada permintaan jalan untuk wilayah itu ke server Overpass. Baru Pulau Jawa yang
  sudah diuji di jalan.
  - Kelompok pulau Indonesia dengan Lajur 1.22 atau lebih baru: minta saya membuka Lajur saat parkir, Pengaturan →
    Peta & navigasi → Peta jalan offline → Tampilkan wilayah → Unduh untuk tiap kelompok yang dipilih, satu per
    satu. Unduhan tetap jalan di latar dan dilanjutkan setelah sambungan putus; jaringan berkuota (hotspot HP)
    minta ketukan kedua. Sesudahnya cek dengan `adb -s <serial> shell ls -l /sdcard/CustomAdas/maps/` bahwa
    filenya ada. Tidak perlu membuat atau push.
    Selain itu (di luar Indonesia, Lajur lebih lama, head unit tanpa internet) buat dan salin filenya:
  - Unduh `<wilayah>-latest.osm.pbf` dan `<wilayah>.poly` dari [Geofabrik](https://download.geofabrik.de/)
    (Jawa: `asia/indonesia/java-latest.osm.pbf` dan `asia/indonesia/java.poly`) ke folder di luar repo. Geofabrik
    lambat per sambungan; bersabarlah. Tanggal extract untuk perintah build tertera di halaman Geofabrik, di
    samping file `-latest.osm.pbf`.
  - Buat dengan JDK 17 dari langkah 4:
    `java -Xmx10g scripts/offline_map/OfflineMapBuilder.java <wilayah>-latest.osm.pbf <wilayah>.poly <nama>.ljmap <tanggal extract YYYY-MM-DD>`
    (Jawa: ± 2 menit, file ± 520 MB). `.ljmap` dan `.osm.pbf` di-gitignore; jangan pernah di-commit.
  - Periksa ruang dulu: `adb -s <serial> shell df -h /sdcard` harus menunjukkan sisa minimal ukuran file + 1 GB.
    Bila kurang, berhenti dan beri tahu saya.
  - `adb -s <serial> shell mkdir -p /sdcard/CustomAdas/maps`, lalu
    `adb -s <serial> push <nama>.ljmap /sdcard/CustomAdas/maps/` (catat; batalkan dengan
    `adb -s <serial> shell rm /sdcard/CustomAdas/maps/<nama>.ljmap`). Lajur memakainya dalam satu menit, tanpa
    mulai ulang.
  - Bila saya memilih flashdisk: minta saya menyalin `<nama>.ljmap` ke flashdisk lalu memindahkannya di head unit
    dengan file manager ke folder `CustomAdas/maps` di memori internal, lalu periksa dengan
    `adb -s <serial> shell ls -l /sdcard/CustomAdas/maps/` bahwa ukurannya sama.
  - Untuk memperbarui, buat ulang dari extract yang lebih baru lalu push menimpa file lama.

## 7. Selesai

- Ringkas: tingkatnya, apa saja yang diubah (dari `changes.md`) dan cara membatalkannya, serta apa yang belum
  terverifikasi (uji jalan selalu termasuk).
- Tawarkan laporan perangkat: jalankan `python -I scripts/probe.py -s <serial> --json`, tunjukkan ke saya, dan bila
  saya setuju, bantu membuka issue **Device report** dengan isi itu, atau pull request yang menambah
  `devices/<merek>-<model>/` sesuai [`devices/README.md`](devices/README.md).
- Tutup ADB: tanyakan apakah debugging nirkabel mau dibiarkan untuk pembaruan. Bila tidak, minta saya mematikan
  debugging nirkabel / jaringan di Opsi pengembang, lalu pastikan `adb connect <ip>:<port>` ditolak.
- Jelaskan cara memperbarui nanti: `git pull`, build ulang (langkah 4: `gradlew testDebugUnitTest assembleDebug`),
  lalu `adb -s <serial> install -r -g app/build/outputs/apk/debug/app-debug.apk` saat parkir. Pengaturan, rekaman,
  dan peta offline tetap tersimpan di head unit. Build di komputer yang sama: komputer lain menandatangani dengan
  kunci debug berbeda, dan Android menolak pembaruannya. Dipasang dari rilis? Perbarui dengan APK rilis berikutnya.
- Ingatkan: Lajur mengunci menunya saat mobil bergerak, dan peringatannya adalah alat bantu, bukan pengganti
  memperhatikan jalan.
