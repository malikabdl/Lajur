#!/usr/bin/env python3
"""
verify_jni_contract.py — Verifikasi kontrak JNI CustomAdasApp vs library vendor.

Kenapa: library F-Vision (.so) mengikat method/field Java berdasarkan NAMA +
DESCRIPTOR persis. Satu karakter beda = UnsatisfiedLinkError / NoSuchFieldError
/ crash di JNI_OnLoad. Script ini mengecek hal itu TANPA perlu device.

Yang dicek:
  1. Kompilasi shim Java (com.huiying / com.serenegiant / com.adasplus) dengan
     javac + stub Android minimal, lalu ambil descriptor ASLI via `javap -s -p`.
  2. Bandingkan dengan tabel EXPECTED (diekstrak dari smali F-Vision + adas.dex).
  3. Cross-check ke .so di app/src/main/jniLibs/armeabi-v7a:
       - setiap simbol Java_com_huiying_cameramjpeg_UvcCamera_<m> ada method native <m>
       - setiap nama RegisterNatives libAdasLib ada di AdasJniInterface
       - field yang dibaca native (string di .so) ada di class data
  4. ABI: semua .so harus ELF32 ARM (armeabi-v7a).

Pemakaian:
  python scripts/verify_jni_contract.py [--javac PATH_KE_javac.exe]
Exit code 0 = semua lolos.
"""
from __future__ import annotations

import argparse
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app" / "src" / "main" / "java"
JNILIBS = ROOT / "app" / "src" / "main" / "jniLibs" / "armeabi-v7a"
STUBS = Path(__file__).resolve().parent / "jni_stubs"

SHIM_FILES = [
    "com/serenegiant/usb/IFrameCallback.java",
    "com/serenegiant/usb/IEventCallback.java",
    "com/huiying/cameramjpeg/ProgressCallback.java",
    "com/huiying/cameramjpeg/UvcCamera.java",
    "com/adasplus/adas/AdasJniInterface.java",
    "com/adasplus/adas/AdasInterface.java",
    "com/adasplus/data/RectInt.java",
    "com/adasplus/data/LaneInfo.java",
    "com/adasplus/data/LdwInfo.java",
    "com/adasplus/data/CarInfo.java",
    "com/adasplus/data/FcwInfo.java",
    "com/adasplus/data/AdasConfig.java",
    "com/adasplus/data/DataHead.java",
    "com/adasplus/data/GpsInfo.java",
]

# ---------------------------------------------------------------------------
# EXPECTED — sumber: smali F-Vision (UvcCamera.smali, com/adasplus/data/*.smali)
# dan adas.dex (AdasJniInterface, AdasInterface). Jangan diubah tanpa bukti RE.
# ---------------------------------------------------------------------------
EXPECTED_NATIVES = {
    "com.huiying.cameramjpeg.UvcCamera": {
        "initUvcCamera": "(Ljava/lang/String;)Ljava/lang/String;",
        "initUvcCmd": "(Ljava/lang/String;)Ljava/lang/String;",
        "initUvcFile": "(Ljava/lang/String;)I",
        "nativeAdasFrameCallback": "(Lcom/serenegiant/usb/IFrameCallback;)V",
        "nativeDownloadFile": "(Ljava/lang/String;Ljava/lang/String;Lcom/huiying/cameramjpeg/ProgressCallback;)Z",
        "nativeEventCallback": "(Lcom/serenegiant/usb/IEventCallback;)V",
        "nativeFrameCallback": "(Lcom/serenegiant/usb/IFrameCallback;)V",
        "nativeGetFile": "(I[BI)I",
        "nativeGetFileCount": "(I[B)I",
        "nativeInitEndPointCamera": "(I)J",
        "nativeSendCmd": "(IIIIII[B)I",
        "nativeSetFrameCallback": "(ILcom/serenegiant/usb/IFrameCallback;)V",
        "nativeSetMainRuning": "(Z)V",
        "nativeStartAdas": "([B)V",
        "nativeStateFrameCallback": "(Lcom/serenegiant/usb/IFrameCallback;)V",
        "nativeTakesnoshot": "(Ljava/lang/String;)Z",
        "releaseUvcCamera": "(I)I",
        "setPx3": "(Z)I",
        "startPreview": "(I)I",
        "stopPreview": "(I)I",
        "GetLibDispStatus": "()Z",
        "GetStatus": "()I",
        "GetUploadAdasDataStatus": "()Z",
        "SetLibDispStatus": "(Z)V",
        "SetUploadAdasDataStatus": "(Z)V",
        "changeESLayout": "(II)V",
        "drawESFrame": "()I",
        "getLanePara": "(I[B)I",
        "getLanePos": "([B)I",
        "initGles": "(II)V",
        "nativeClose": "(JI)V",
        "nativeReset": "(J)I",
        "setDisplaySurface": "(Landroid/view/Surface;)V",
        "setLanePara": "(IIIFIIIII)I",
        "setLanePos": "(II)I",
    },
    "com.adasplus.adas.AdasJniInterface": {
        "a": "(Ljava/lang/String;)I",
        "aa": "()Lcom/adasplus/data/FcwInfo;",
        "b": "([BF)I",
        "bb": "(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;)I",
        "c": "([BF)I",
        "cc": "(Lcom/adasplus/data/AdasConfig;)I",
        "d": "([BF)I",
        "dd": "(Lcom/adasplus/data/DataHead;)I",
        "e": "()I",
        "ee": "()I",
        "encrypt": "([B)[B",
        "f": "()Lcom/adasplus/data/AdasConfig;",
        "ff": "(Lcom/adasplus/data/GpsInfo;IIFI)I",
        "g": "()Lcom/adasplus/data/LdwInfo;",
        "p": "([BIIIF)I",
    },
}

# Method non-native yang dipanggil balik dari native
EXPECTED_CALLBACKS = {
    "com.huiying.cameramjpeg.UvcCamera": {"onFrameData": ("([B)V", True)},
    "com.serenegiant.usb.IFrameCallback": {"onFrame": ("([B)V", False)},
    "com.serenegiant.usb.IEventCallback": {"onEvent": ("(I)V", False)},
    "com.huiying.cameramjpeg.ProgressCallback": {"onProgress": ("(I)V", False)},
}

# Field: nama -> (descriptor, is_static)
EXPECTED_FIELDS = {
    "com.adasplus.adas.AdasInterface": {
        "sDeviceCode": ("Ljava/lang/String;", True),
        "sUuid": ("Ljava/lang/String;", True),
        "sZdFilePath": ("Ljava/lang/String;", True),
    },
    "com.adasplus.data.RectInt": {k: ("I", False) for k in ("x", "y", "w", "h")},
    "com.adasplus.data.LaneInfo": {
        "isCredible": ("I", False),
        "points": ("[Landroid/graphics/Point;", False),
    },
    "com.adasplus.data.LdwInfo": {
        "left": ("Lcom/adasplus/data/LaneInfo;", False),
        "right": ("Lcom/adasplus/data/LaneInfo;", False),
        "state": ("I", False),
    },
    "com.adasplus.data.CarInfo": {
        "carRect": ("Lcom/adasplus/data/RectInt;", False),
        "dis": ("F", False),
        "s": ("F", False),
        "state": ("I", False),
        "t": ("F", False),
    },
    "com.adasplus.data.FcwInfo": {
        "car": ("[Lcom/adasplus/data/CarInfo;", False),
        "carNum": ("I", False),
        "state": ("I", False),
    },
    "com.adasplus.data.AdasConfig": {
        **{k: ("I", False) for k in (
            "dfwMinVelocity", "dfwSensitivity", "fcwMinVelocity", "fcwSensitivity",
            "isCalibCredible", "isDfwEnable", "isFcwEnable", "isLdwEnable", "isPedEnable",
            "isStopgoEnable", "ldwMinVelocity", "ldwSensitivity", "pedMinVelocity",
            "pedSensitivity")},
        **{k: ("F", False) for k in ("vehicleHeight", "vehicleWidth", "x", "y")},
    },
    "com.adasplus.data.DataHead": {
        "boottime": ("J", False),
        **{k: ("Ljava/lang/String;", False) for k in (
            "carid", "imei", "insureid", "prodid", "userid", "usernum", "version")},
    },
    "com.adasplus.data.GpsInfo": {
        "flag": ("I", False), "heading": ("F", False), "lat": ("F", False),
        "lon": ("F", False), "speed": ("F", False), "time": ("J", False),
    },
}

# Class data yang di-instansiasi native via <init>()V
NEEDS_NOARG_CTOR = [
    "com.adasplus.data.RectInt", "com.adasplus.data.LaneInfo", "com.adasplus.data.LdwInfo",
    "com.adasplus.data.CarInfo", "com.adasplus.data.FcwInfo", "com.adasplus.data.AdasConfig",
]

failures: list[str] = []


def fail(msg: str) -> None:
    failures.append(msg)
    print(f"  [FAIL] {msg}")


def ok(msg: str) -> None:
    print(f"  [ OK ] {msg}")


# ---------------------------------------------------------------------------
# ELF helpers (tanpa dependency eksternal)
# ---------------------------------------------------------------------------
def elf_info(path: Path):
    d = path.read_bytes()
    if d[:4] != b"\x7fELF":
        raise ValueError("bukan ELF")
    ei_class = d[4]
    e_machine = struct.unpack_from("<H", d, 0x12)[0]
    exports = []
    if ei_class == 1:
        shoff = struct.unpack_from("<I", d, 0x20)[0]
        shentsize, shnum = struct.unpack_from("<HH", d, 0x2E)
        sh = [struct.unpack_from("<IIIIIIIIII", d, shoff + i * shentsize) for i in range(shnum)]
        for s in sh:
            if s[1] == 11:  # SHT_DYNSYM
                strtab = sh[s[6]]
                for i in range(s[5] // 16):
                    nm, val, sz, info, oth, shn = struct.unpack_from("<IIIBBH", d, s[4] + i * 16)
                    if shn == 0 or nm == 0:
                        continue
                    end = d.index(b"\0", strtab[4] + nm)
                    exports.append(d[strtab[4] + nm:end].decode("latin1"))
    strings = set(m.decode() for m in re.findall(rb"[\x20-\x7e]{1,200}", d))
    nul_strings = set(m.decode("latin1") for m in re.findall(rb"(?<=\x00)[\x21-\x7e]{1,80}(?=\x00)", d))
    return ei_class, e_machine, exports, strings | nul_strings


# ---------------------------------------------------------------------------
# javac / javap
# ---------------------------------------------------------------------------
def find_javac(user: str | None) -> Path | None:
    cands = []
    if user:
        cands.append(Path(user))
    if os.environ.get("JAVA_HOME"):
        cands.append(Path(os.environ["JAVA_HOME"]) / "bin" / "javac.exe")
        cands.append(Path(os.environ["JAVA_HOME"]) / "bin" / "javac")
    w = shutil.which("javac")
    if w:
        cands.append(Path(w))
    cands.append(Path(r"C:\Program Files\sap\hdbstudio\plugins\com.sap.ide.sapjvm.jre.win32.x86_64_110.17.0\jre\bin\javac.exe"))
    for c in cands:
        if c.exists():
            return c
    return None


def parse_javap(text: str):
    """Return {class: {"methods": {name: [(desc, flags)]}, "fields": {name: (desc, flags)}}}"""
    result: dict[str, dict] = {}
    cur = None
    pending = None
    for raw in text.splitlines():
        line = raw.rstrip()
        m = re.match(r"^(?:public |final |abstract |private |protected )*(?:class|interface) ([\w.$]+)", line.strip()) \
            if not raw.startswith("  ") else None
        if m and "{" in line:
            cur = m.group(1)
            result[cur] = {"methods": {}, "fields": {}}
            continue
        if cur is None:
            continue
        s = line.strip()
        if s.startswith("descriptor:") and pending:
            desc = s.split(":", 1)[1].strip()
            kind, name, flags = pending
            if kind == "m":
                result[cur]["methods"].setdefault(name, []).append((desc, flags))
            else:
                result[cur]["fields"][name] = (desc, flags)
            pending = None
            continue
        if s.endswith(";") and s != "}":
            decl = s[:-1]
            if "(" in decl:
                head = decl[: decl.index("(")]
                name = head.split()[-1]
                if name == cur or name.endswith("." + cur.split(".")[-1]):
                    name = "<init>"
                pending = ("m", name, set(head.split()[:-1]))
            else:
                parts = decl.split("=")[0].split()
                pending = ("f", parts[-1], set(parts[:-2]))
    return result


def check_compiled(javac: Path) -> bool:
    javap = javac.with_name("javap.exe" if javac.suffix == ".exe" else "javap")
    if not javap.exists():
        print(f"  javap tidak ditemukan di sebelah {javac}")
        return False
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp) / "classes"
        out.mkdir()
        stubs = [str(p) for p in STUBS.rglob("*.java")]
        files = [str(SRC / f) for f in SHIM_FILES]
        cmd = [str(javac), "-nowarn", "-encoding", "UTF-8", "--release", "11", "-d", str(out)] + stubs + files
        r = subprocess.run(cmd, capture_output=True, text=True)
        if r.returncode != 0:
            fail("javac gagal mengompilasi shim:\n" + r.stdout + r.stderr)
            return True
        ok(f"javac: {len(files)} file shim terkompilasi")
        classes = sorted(set(list(EXPECTED_NATIVES) + list(EXPECTED_FIELDS) + list(EXPECTED_CALLBACKS)))
        r = subprocess.run([str(javap), "-s", "-p", "-cp", str(out)] + classes, capture_output=True, text=True)
        if r.returncode != 0:
            fail("javap gagal: " + r.stderr)
            return True
        info = parse_javap(r.stdout)

    for cls, methods in EXPECTED_NATIVES.items():
        got = info.get(cls)
        if not got:
            fail(f"{cls}: class tidak ditemukan")
            continue
        for name, desc in methods.items():
            cands = got["methods"].get(name, [])
            match = [c for c in cands if c[0] == desc]
            if not match:
                fail(f"{cls}.{name}{desc}: tidak ada (ditemukan: {[c[0] for c in cands]})")
            elif "native" not in match[0][1]:
                fail(f"{cls}.{name}{desc}: ada tapi BUKAN native")
        extra = [n for n, lst in got["methods"].items()
                 for d, fl in lst if "native" in fl and n not in methods]
        if extra:
            print(f"  [info] native tambahan di {cls}: {extra}")
        ok(f"{cls}: {len(methods)} native method cocok") if not any(cls in f for f in failures) else None

    for cls, methods in EXPECTED_CALLBACKS.items():
        got = info.get(cls, {"methods": {}})
        for name, (desc, static) in methods.items():
            cands = got["methods"].get(name, [])
            m = [c for c in cands if c[0] == desc]
            if not m:
                fail(f"callback {cls}.{name}{desc} tidak ada")
            elif static and "static" not in m[0][1]:
                fail(f"callback {cls}.{name} harus static")
            else:
                ok(f"callback {cls}.{name}{desc}")

    for cls, fields in EXPECTED_FIELDS.items():
        got = info.get(cls)
        if not got:
            fail(f"{cls}: class tidak ditemukan")
            continue
        bad = 0
        for name, (desc, static) in fields.items():
            f = got["fields"].get(name)
            if not f:
                fail(f"{cls}.{name} ({desc}) tidak ada"); bad += 1
            elif f[0] != desc:
                fail(f"{cls}.{name}: descriptor {f[0]} != {desc}"); bad += 1
            elif static != ("static" in f[1]):
                fail(f"{cls}.{name}: static={'static' in f[1]} seharusnya {static}"); bad += 1
        if not bad:
            ok(f"{cls}: {len(fields)} field cocok")
    for cls in NEEDS_NOARG_CTOR:
        ctors = info.get(cls, {"methods": {}})["methods"].get("<init>", [])
        if not any(d == "()V" and "public" in fl for d, fl in ctors):
            fail(f"{cls}: butuh konstruktor public ()V")
    ok("konstruktor no-arg data class tersedia") if not any("konstruktor" in f for f in failures) else None
    return True


def check_regex_fallback() -> None:
    """Jika javac tidak ada: cek nama native via regex sumber (lebih lemah)."""
    print("  [warn] javac tidak ditemukan — fallback cek nama via regex (descriptor tidak dicek)")
    for cls, methods in EXPECTED_NATIVES.items():
        p = SRC / (cls.replace(".", "/") + ".java")
        txt = p.read_text(encoding="utf-8")
        names = set(re.findall(r"native\s+[\w\[\]<>.]+\s+(\w+)\s*\(", txt))
        missing = set(methods) - names
        if missing:
            fail(f"{cls}: native hilang {sorted(missing)}")
        else:
            ok(f"{cls}: semua nama native ada (regex)")


def check_so() -> None:
    expected_libs = ["libuvccamera-lib.so", "libAdasLib.so", "libcrypto.so"]
    for lib in expected_libs:
        p = JNILIBS / lib
        if not p.exists():
            fail(f"jniLibs/armeabi-v7a/{lib} tidak ada")
            continue
        ei_class, mach, exports, strings = elf_info(p)
        if ei_class != 1 or mach != 40:
            fail(f"{lib}: bukan ELF32 ARM (class={ei_class}, machine={mach}) — melanggar lock armeabi-v7a")
        else:
            ok(f"{lib}: ELF32 ARM (armeabi-v7a)")
        if lib == "libuvccamera-lib.so":
            pref = "Java_com_huiying_cameramjpeg_UvcCamera_"
            names = {e[len(pref):] for e in exports if e.startswith(pref)}
            declared = set(EXPECTED_NATIVES["com.huiying.cameramjpeg.UvcCamera"])
            undeclared = names - declared
            if undeclared:
                # F-Vision sendiri tidak mendeklarasikannya -> tidak dipakai, aman.
                print(f"  [info] {lib}: ekspor tak dipakai F-Vision (diabaikan): {sorted(undeclared)}")
            not_exported = declared - names
            if not_exported:
                print(f"  [info] {lib}: dideklarasikan tapi TIDAK diekspor (jangan dipanggil): "
                      f"{sorted(not_exported)}")
            # Native yang benar-benar dipanggil wrapper Java kita WAJIB diekspor
            body = (SRC / "com/huiying/cameramjpeg/UvcCamera.java").read_text(encoding="utf-8")
            called = {n for n in declared if re.search(r"(?<![\w.])" + n + r"\(", body.split("// Deklarasi native")[0])}
            bad = sorted(called - names)
            if bad:
                fail(f"{lib}: wrapper memanggil native yang tidak diekspor: {bad}")
            else:
                ok(f"{lib}: {len(called)} native yang dipanggil wrapper semuanya diekspor .so")
            for s in ("com/huiying/cameramjpeg/UvcCamera", "onFrameData"):
                if s not in strings:
                    fail(f"{lib}: string '{s}' tidak ditemukan (versi .so berbeda?)")
        if lib == "libAdasLib.so":
            if "JNI_OnLoad" not in exports:
                fail(f"{lib}: JNI_OnLoad tidak diekspor")
            for s in ("com/adasplus/adas/AdasJniInterface", "com/adasplus/adas/AdasInterface",
                      "sDeviceCode", "sZdFilePath"):
                if s not in strings:
                    fail(f"{lib}: string '{s}' tidak ada")
            mangled = set(re.findall(r"Java_com_adasplus_adas_AdasJniInterface_([a-z]+)", " ".join(strings)))
            missing = mangled - set(EXPECTED_NATIVES["com.adasplus.adas.AdasJniInterface"])
            if missing:
                fail(f"{lib}: fungsi native {sorted(missing)} tidak dideklarasikan di AdasJniInterface")
            else:
                ok(f"{lib}: {len(mangled)} fungsi RegisterNatives semuanya dideklarasikan")
            for sig in set(EXPECTED_NATIVES["com.adasplus.adas.AdasJniInterface"].values()):
                if len(sig) > 4 and sig not in strings:
                    fail(f"{lib}: descriptor {sig} tidak ada di tabel string .so")
            ok(f"{lib}: descriptor RegisterNatives ditemukan di tabel string")
            native_fields = ["isCredible", "points", "carNum", "dis", "carRect", "imei", "prodid",
                             "boottime", "isCalibCredible", "vehicleHeight", "ldwSensitivity"]
            for nf in native_fields:
                if nf not in strings:
                    fail(f"{lib}: field '{nf}' tidak direferensikan .so (cek versi)")
    others = sorted(p.name for p in JNILIBS.glob("*.so") if p.name not in expected_libs)
    if others:
        print(f"  [info] .so lain di jniLibs: {others}")
    arm64 = JNILIBS.parent / "arm64-v8a"
    if arm64.exists():
        fail("folder jniLibs/arm64-v8a ada — melanggar lock 32-bit")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--javac", help="path ke javac (JDK 11+)")
    args = ap.parse_args()

    print("== 1. Descriptor shim Java (javac + javap)")
    javac = find_javac(args.javac)
    if javac:
        print(f"  javac: {javac}")
        check_compiled(javac)
    else:
        check_regex_fallback()

    print("== 2. Library native (jniLibs/armeabi-v7a)")
    check_so()

    print()
    if failures:
        print(f"HASIL: GAGAL ({len(failures)} masalah)")
        return 1
    print("HASIL: SEMUA KONTRAK JNI COCOK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
