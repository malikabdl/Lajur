#!/usr/bin/env python3
"""
Ekspor repo dev (privat) → klon repo publik, sebagai SATU commit baru (riwayat dev tidak pernah ikut).

    python -I scripts/publish_public.py --dry-run                 # daftar file + hasil pindai
    python -I scripts/publish_public.py --target D:/Project/YOLOkw/Lajur-public
    python -I scripts/publish_public.py --target ... --push       # commit + git push

Langkah: file yang dilacak git di HEAD (working tree harus bersih) → buang daftar tolak (file vendor F-Vision,
dataset, catatan privat, gambar dari perangkat asli) → buang blok <!-- private-only --> di Markdown → pindai
rahasia (nilai license.properties, token, kunci privat, email non-noreply, IP publik, file besar) → salin ke
target (file yang tidak ada lagi di sumber dihapus) → commit dengan identitas noreply.
"""
import argparse
import fnmatch
import ipaddress
import os
import re
import shutil
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

DENY = [
    "app/src/main/jniLibs/armeabi-v7a/libAdasLib.so",
    "app/src/main/jniLibs/armeabi-v7a/libcrypto.so",
    "app/src/main/jniLibs/armeabi-v7a/libuvccamera-lib.so",
    "app/src/main/assets/adas/*.dat",
    # mesh mobil ego pribadi (aset pihak ketiga; juga di .gitignore)
    "app/src/main/assets/models/ego_local.bin",
    "datasets/*",
    "docs/private/*",
    "docs/legacy_generated/*",
    # tangkapan layar perangkat asli (peta memperlihatkan lokasi)
    "docs/preview/v122_pip_*.png",
    "license.properties",
    "local.properties",
    "*.jks",
    "*.keystore",
    "keystore.properties",
    "*.pyc",
    "*/__pycache__/*",
]
MAX_BYTES = 20 * 1024 * 1024
TEXT_EXT = {".kt", ".kts", ".java", ".md", ".txt", ".xml", ".py", ".ps1", ".sh", ".gradle", ".properties", ".glsl",
            ".cpp", ".h", ".c", ".cmake", ".json", ".yml", ".yaml", ".html", ".svg", ".ipynb", ".pro", ".csv",
            ".gitignore", ".example", ".toml", ".cfg", ".bat"}
PRIVATE_BLOCK = re.compile(r"[ \t]*<!-- private-only -->.*?<!-- /private-only -->[ \t]*\n?", re.S)
SECRET_PATTERNS = [
    ("token GitHub", re.compile(r"\b(?:ghp|gho|ghu|ghs|ghr|github_pat)_[A-Za-z0-9_]{20,}")),
    ("kunci AWS", re.compile(r"\bAKIA[0-9A-Z]{16}\b")),
    ("kunci privat", re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----")),
    ("kunci Google API", re.compile(r"\bAIza[0-9A-Za-z_\-]{35}\b")),
]
EMAIL = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
EMAIL_OK = re.compile(r"(?:@users\.noreply\.github\.com|noreply@|@example\.(?:com|org)|@anthropic\.com)$", re.I)
IPV4 = re.compile(r"\b(?:\d{1,3}\.){3}\d{1,3}\b")


def denied(path: str) -> bool:
    return any(fnmatch.fnmatchcase(path, pat) for pat in DENY)


def is_text(path: str) -> bool:
    base = os.path.basename(path)
    return os.path.splitext(base)[1].lower() in TEXT_EXT or base in {"gradlew", "LICENSE", ".gitignore"}


def strip_private(text: str) -> str:
    return PRIVATE_BLOCK.sub("", text)


def license_values(root: str) -> list:
    p = os.path.join(root, "license.properties")
    vals = []
    if os.path.exists(p):
        for line in open(p, encoding="utf-8", errors="replace"):
            line = line.strip()
            if "=" in line and not line.startswith("#"):
                v = line.split("=", 1)[1].strip()
                if len(v) >= 4:
                    vals.append(v)
    return vals


def scan_text(path: str, text: str, secrets: list) -> list:
    """Kembalikan daftar masalah (tanpa menampilkan nilai rahasianya)."""
    issues = []
    for v in secrets:
        if v in text:
            issues.append(f"{path}: memuat nilai dari license.properties")
    for name, rx in SECRET_PATTERNS:
        if rx.search(text):
            issues.append(f"{path}: pola {name}")
    for m in EMAIL.finditer(text):
        e = m.group(0)
        if not EMAIL_OK.search(e) and not e.lower().endswith((".png", ".jpg", ".svg")):
            issues.append(f"{path}: email {e.split('@')[0][:2]}…@{e.split('@')[1]}")
    for m in IPV4.finditer(text):
        try:
            ip = ipaddress.ip_address(m.group(0))
        except ValueError:
            continue
        if ip.is_global:
            issues.append(f"{path}: IP publik {ip}")
    return issues


def git(*args, cwd=ROOT) -> str:
    return subprocess.run(["git", *args], cwd=cwd, check=True, capture_output=True, text=True).stdout


def collect(root: str):
    files = [f for f in git("ls-files", "-z", cwd=root).split("\0") if f]
    keep = [f for f in files if not denied(f) and os.path.isfile(os.path.join(root, f))]
    return keep, sorted(set(files) - set(keep))


def build_export(root: str):
    """→ (dict path → bytes, daftar dibuang, daftar masalah)."""
    keep, dropped = collect(root)
    secrets = license_values(root)
    out, issues = {}, []
    for f in keep:
        p = os.path.join(root, f)
        size = os.path.getsize(p)
        if size > MAX_BYTES:
            issues.append(f"{f}: {size // 1024 // 1024} MB > batas 20 MB")
            continue
        data = open(p, "rb").read()
        if is_text(f):
            text = data.decode("utf-8", errors="replace")
            if f.endswith(".md"):
                text = strip_private(text)
                data = text.encode("utf-8")
            issues += scan_text(f, text, secrets)
        else:
            for v in secrets:
                if v.encode() in data:
                    issues.append(f"{f}: memuat nilai dari license.properties")
        out[f] = data
    return out, dropped, issues


def write_target(target: str, files: dict):
    existing = [f for f in git("ls-files", "-z", cwd=target).split("\0") if f] if os.path.isdir(os.path.join(target, ".git")) else []
    for f in existing:
        if f not in files:
            os.remove(os.path.join(target, f))
    for f, data in files.items():
        dst = os.path.join(target, f)
        os.makedirs(os.path.dirname(dst) or target, exist_ok=True)
        with open(dst, "wb") as fh:
            fh.write(data)


def main() -> int:
    ap = argparse.ArgumentParser(description="Ekspor Lajur-dev → repo publik")
    ap.add_argument("--target", help="folder klon repo publik (harus repo git)")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--push", action="store_true")
    ap.add_argument("--allow-dirty", action="store_true", help="(hanya uji) izinkan working tree kotor")
    a = ap.parse_args()

    if not a.allow_dirty and git("status", "--porcelain").strip():
        print("Working tree repo dev belum bersih — commit dulu."); return 2
    files, dropped, issues = build_export(ROOT)
    total = sum(len(b) for b in files.values())
    print(f"{len(files)} file ({total / 1e6:.1f} MB) diekspor, {len(dropped)} dibuang:")
    for d in dropped:
        print(f"  - {d}")
    if issues:
        print(f"\n{len(issues)} MASALAH — ekspor dibatalkan:")
        for i in issues:
            print(f"  ! {i}")
        return 1
    print("Pindaian bersih.")
    if a.dry_run:
        return 0
    if not a.target or not os.path.isdir(os.path.join(a.target, ".git")):
        print("--target harus folder repo git publik."); return 2
    write_target(a.target, files)
    sha = git("rev-parse", "--short", "HEAD").strip()
    git("add", "-A", cwd=a.target)
    if not git("status", "--porcelain", cwd=a.target).strip():
        print("Tidak ada perubahan untuk dipublikasikan."); return 0
    git("-c", "user.name=malikabdl", "-c", "user.email=15508868+malikabdl@users.noreply.github.com",
        "commit", "-q", "-m", f"Sync dari Lajur-dev {sha}", cwd=a.target)
    print(f"Commit dibuat di {a.target}.")
    if a.push:
        git("push", "-q", "-u", "origin", "HEAD", cwd=a.target)
        print("Push selesai.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
