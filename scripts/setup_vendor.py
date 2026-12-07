#!/usr/bin/env python3
"""
Pasang file vendor F-Vision/adasplus yang TIDAK disertakan di repo publik.

Lajur memakai pustaka native dashcam F-Vision (kamera USB + deteksi lajur/FCW berlisensi per perangkat).
File-file itu milik pemegang haknya, jadi Anda harus mengambilnya sendiri dari salinan F-Vision milik Anda:
APK, zip plugin ADAS, atau folder hasil ekstrak. Skrip ini mencari file menurut NAMA di setiap sumber
(termasuk zip/APK di dalam zip), mencocokkan SHA-256 dengan versi yang sudah diuji, lalu menyalinnya.

    python -I scripts/setup_vendor.py --from-device                 # pull from the head unit over adb
    python -I scripts/setup_vendor.py --from-device -s 192.168.1.10:5555
    python -I scripts/setup_vendor.py --source path/to/fvision.apk --source path/to/adas_folder
    python -I scripts/setup_vendor.py --source ... --dry-run
    python -I scripts/setup_vendor.py --source ... --allow-mismatch   # versi lain (belum diuji!)

--from-device: menarik APK app dashcam yang terpasang (`pm path`, termasuk split APK) dan file vendor yang
tergeletak di penyimpanan bersama (/sdcard, /storage) lewat adb ke folder sementara baru, lalu memindainya
seperti --source. Hanya MEMBACA dari perangkat; folder sementara dihapus setelahnya.

Sumber diperlakukan sebagai data tak tepercaya: tidak ada yang dieksekusi, isi zip dibaca per nama
(tanpa ekstraksi jalur bebas), ukuran dibatasi.
"""
import argparse
import hashlib
import io
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JNI = os.path.join(ROOT, "app", "src", "main", "jniLibs", "armeabi-v7a")
ADAS = os.path.join(ROOT, "app", "src", "main", "assets", "adas")

# nama file → (folder tujuan, SHA-256 versi yang diuji di Topway TS10s, petunjuk letak)
FILES = {
    "libuvccamera-lib.so": (JNI, "859c55941dc0eb7c6a01c72ee94b00f55eed43ce5b2ab4d152bc62957f3a4c77",
                            "APK F-Vision: lib/armeabi-v7a/"),
    "libcrypto.so": (JNI, "a501071b0fc9faa267df21fc3dbcf5d61401f96eda6cbf681902b706d6474f05",
                     "versi bawaan modul ADAS F-Vision (libcrypto lain gagal dimuat)"),
    "libAdasLib.so": (JNI, "8873f539cb32a810b0eddf14ab9b6b81e4294091bb7f8e0f7199f145d75605c2",
                      "modul ADAS F-Vision (armeabi-v7a)"),
    "2102136405363718.dat": (ADAS, "bbe50923084a8060d52a57c8d2e082818e1662d8f48520b60c44c379ca8f6905",
                             "model ADAS F-Vision"),
    "210213640546278.dat": (ADAS, "ce857c32603aa45122d2e79428a7a10964ec072604855e2d9659f575d7c9a80e",
                            "model ADAS F-Vision"),
}
MAX_FILE = 64 * 1024 * 1024
MAX_DEPTH = 3
ARCHIVE_EXT = (".apk", ".zip", ".jar", ".aar")
# app dashcam yang diketahui membawa pustaka/model ini (urutan = prioritas). Head unit lain bisa memakai app
# berbeda: berikan paketnya dengan --package (dicek dulu dengan --dry-run).
DEVICE_PACKAGES = ("com.fvision.camera", "com.dofun.recorder")
SHARED_ROOTS = ("/sdcard", "/storage")


def sha256(b: bytes) -> str:
    return hashlib.sha256(b).hexdigest()


def prefer(path: str) -> int:
    """Skor jalur: armeabi-v7a dulu (lib 32-bit yang dipakai), arm64 paling akhir."""
    p = path.replace("\\", "/").lower()
    if "armeabi-v7a" in p:
        return 0
    if "arm64" in p or "x86" in p:
        return 2
    return 1


def scan_zip(data: bytes, label: str, depth: int, found: dict):
    try:
        z = zipfile.ZipFile(io.BytesIO(data))
    except zipfile.BadZipFile:
        print(f"  ! {label}: bukan zip/APK yang valid (terpotong?)")
        return
    for info in z.infolist():
        if info.is_dir() or info.file_size > MAX_FILE:
            continue
        base = info.filename.replace("\\", "/").rsplit("/", 1)[-1]
        where = f"{label}!{info.filename}"
        if base in FILES:
            found.setdefault(base, []).append((prefer(info.filename), where, z.read(info)))
        elif depth < MAX_DEPTH and base.lower().endswith(ARCHIVE_EXT):
            scan_zip(z.read(info), where, depth + 1, found)


def scan_source(src: str, found: dict):
    if os.path.isdir(src):
        for dirpath, _dirs, files in os.walk(src):
            for f in files:
                p = os.path.join(dirpath, f)
                if os.path.islink(p) or os.path.getsize(p) > MAX_FILE:
                    continue
                if f in FILES:
                    with open(p, "rb") as fh:
                        found.setdefault(f, []).append((prefer(p), p, fh.read()))
                elif f.lower().endswith(ARCHIVE_EXT):
                    with open(p, "rb") as fh:
                        scan_zip(fh.read(), p, 1, found)
    elif os.path.isfile(src):
        if os.path.getsize(src) > 4 * MAX_FILE:
            print(f"  ! {src}: terlalu besar, dilewati")
            return
        with open(src, "rb") as fh:
            data = fh.read()
        if os.path.basename(src) in FILES:
            found.setdefault(os.path.basename(src), []).append((prefer(src), src, data))
        else:
            scan_zip(data, src, 1, found)
    else:
        print(f"  ! {src}: tidak ditemukan")


def adb_cmd(serial):
    exe = shutil.which("adb")
    if not exe:
        raise RuntimeError("adb tidak ada di PATH (pasang Android platform-tools)")
    return [exe] + (["-s", serial] if serial else [])


def adb_run(base, *args, timeout=120) -> str:
    r = subprocess.run(base + list(args), capture_output=True, text=True, timeout=timeout,
                       encoding="utf-8", errors="replace")
    if r.returncode != 0:
        raise RuntimeError((r.stderr or r.stdout).strip() or f"adb exit {r.returncode}")
    return r.stdout


def pull_from_device(serial, packages, dest: str) -> list:
    """Tarik APK paket dashcam + file vendor di penyimpanan bersama ke dest. → daftar sumber lokal."""
    base = adb_cmd(serial)
    sources = []
    for pkg in packages:
        try:
            paths = [l.split(":", 1)[1].strip() for l in adb_run(base, "shell", f"pm path {pkg}").splitlines()
                     if l.startswith("package:")]
        except RuntimeError:
            paths = []
        if not paths:
            print(f"  - {pkg}: tidak terpasang")
            continue
        d = os.path.join(dest, pkg)
        os.makedirs(d, exist_ok=True)
        for i, remote in enumerate(paths):
            local = os.path.join(d, f"{i:02d}_" + os.path.basename(remote).replace(os.sep, "_"))
            adb_run(base, "pull", remote, local, timeout=600)
            print(f"  + {pkg}: {os.path.basename(remote)}")
        sources.append(d)
    names = " -o ".join(f"-name '{n}'" for n in FILES)
    found = adb_run(base, "shell", f"find {' '.join(SHARED_ROOTS)} -maxdepth 6 -type f \\( {names} \\) 2>/dev/null; true")
    shared = os.path.join(dest, "shared")
    for i, remote in enumerate(sorted({l.strip() for l in found.splitlines() if l.strip()})):
        if os.path.basename(remote) not in FILES:
            continue
        d = os.path.join(shared, f"{i:02d}")
        os.makedirs(d, exist_ok=True)
        adb_run(base, "pull", remote, os.path.join(d, os.path.basename(remote)), timeout=600)
        print(f"  + penyimpanan: {remote}")
        sources.append(d)
    return sources


def main() -> int:
    ap = argparse.ArgumentParser(description="Pasang file vendor F-Vision untuk Lajur")
    ap.add_argument("--source", action="append", default=[],
                    help="APK / zip / folder berisi file F-Vision (boleh diulang)")
    ap.add_argument("--from-device", action="store_true",
                    help="tarik APK app dashcam + file vendor di /sdcard dari perangkat lewat adb")
    ap.add_argument("-s", "--serial", help="serial adb / host:port (dengan --from-device)")
    ap.add_argument("--package", action="append",
                    help="paket app dashcam bawaan head unit, boleh diulang (bila tidak diberi: "
                         f"{', '.join(DEVICE_PACKAGES)})")
    ap.add_argument("--dry-run", action="store_true", help="hanya tampilkan yang akan disalin")
    ap.add_argument("--allow-mismatch", action="store_true",
                    help="tetap salin bila SHA-256 beda dari versi yang diuji (risiko crash/lisensi gagal)")
    a = ap.parse_args()

    if not a.source and not a.from_device:
        ap.error("beri --source dan/atau --from-device")
    found: dict = {}
    tmp = None
    try:
        sources = list(a.source)
        if a.from_device:
            tmp = tempfile.mkdtemp(prefix="lajur_vendor_")
            print("Menarik dari perangkat ...")
            try:
                sources += pull_from_device(a.serial, a.package or DEVICE_PACKAGES, tmp)
            except (RuntimeError, subprocess.TimeoutExpired) as e:
                print(f"  ! adb: {e}")
        for s in sources:
            print(f"Memindai {s}")
            scan_source(s, found)
        return install(found, a)
    finally:
        if tmp:
            shutil.rmtree(tmp, ignore_errors=True)


def install(found: dict, a) -> int:
    ok = True
    for name, (dest, want, hint) in FILES.items():
        cands = sorted(found.get(name, []), key=lambda c: c[0])
        match = next((c for c in cands if sha256(c[2]) == want), None)
        pick = match or (cands[0] if cands and a.allow_mismatch else None)
        if pick is None:
            ok = False
            why = "hash berbeda dari versi yang diuji" if cands else "tidak ditemukan"
            print(f"  x {name}: {why} ({hint})")
            continue
        tag = "cocok" if pick is match else "HASH BEDA (--allow-mismatch)"
        print(f"  + {name} [{tag}] dari {pick[1]}")
        if not a.dry_run:
            os.makedirs(dest, exist_ok=True)
            tmp = os.path.join(dest, name + ".tmp")
            with open(tmp, "wb") as fh:
                fh.write(pick[2])
            shutil.move(tmp, os.path.join(dest, name))

    if ok:
        print("Selesai. Lisensi: python -I scripts/license_from_device.py (lihat license.properties.example), lalu build ulang.")
        return 0
    print("Sebagian file belum ada. Tanpa file ini app tetap jalan dalam mode DEMO / replay.")
    return 1


if __name__ == "__main__":
    sys.exit(main())
