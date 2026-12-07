#!/usr/bin/env python3
"""Laporan dataset dashcam Indonesia (v1.2) — apakah data sudah cukup untuk fine-tune YOLO 8 kelas jalan?

Membaca:
  - folder mentah dari HP/head unit (`/sdcard/CustomAdas/dataset/<tgl>/*.jpg` + `meta.csv`), frame "sulit" dari
    mode rekam pintar berakhiran `_h.jpg`;
  - dan/atau dataset berlabel hasil `autolabel.py` (`images/`, `labels/` format YOLO + `classes.txt`).

Contoh:
  python scripts/dataset_report.py --raw raw_dashcam
  python scripts/dataset_report.py --labeled datasets/dashcam_id

Hanya pustaka standar Python. Ambang "cukup" mengikuti saran umum Ultralytics (>= 1500 gambar & >= 10 000 instance
per kelas untuk hasil terbaik); untuk fine-tune dari COCO, sepertiganya sudah memberi perbaikan nyata.
"""
from __future__ import annotations

import argparse
import csv
import sys
from collections import Counter
from pathlib import Path

ROAD8 = ["person", "car", "truck", "bus", "motorcycle", "bicycle", "traffic_light", "stop_sign"]
MIN_IMAGES = 1500
MIN_INSTANCES = 10_000
FINETUNE_FRACTION = 1 / 3


def raw_report(root: Path) -> None:
    imgs = sorted(root.rglob("*.jpg"))
    hard = [p for p in imgs if p.stem.endswith("_h")]
    days = Counter(p.parent.name for p in imgs)
    speeds: list[float] = []
    fcw = 0
    for meta in root.rglob("meta.csv"):
        with meta.open(newline="", encoding="utf-8") as f:
            for row in csv.DictReader(f):
                try:
                    speeds.append(float(row.get("speed_kmh", "nan")))
                    fcw += int(row.get("fcw", "0") or 0) > 0
                except ValueError:
                    pass
    print(f"== Mentah: {root}")
    print(f"  gambar          : {len(imgs)}  (frame sulit _h: {len(hard)} = {pct(len(hard), len(imgs))})")
    print(f"  hari rekaman    : {len(days)}  " + ", ".join(f"{d}:{n}" for d, n in sorted(days.items())[-7:]))
    if speeds:
        s = sorted(x for x in speeds if x == x)
        if s:
            bins = Counter("<30" if v < 30 else "30-60" if v < 60 else "60-90" if v < 90 else ">=90" for v in s)
            print("  kecepatan (km/h): " + ", ".join(f"{k}:{bins[k]}" for k in ("<30", "30-60", "60-90", ">=90")))
    print(f"  dengan FCW      : {fcw}")
    need = max(0, MIN_IMAGES - len(imgs))
    print(f"  -> {'cukup untuk dilabel' if need == 0 else f'kurang ~{need} gambar (target {MIN_IMAGES})'}; "
          "lanjut: scripts/autolabel.py --src <folder>")


def labeled_report(root: Path) -> None:
    names = ROAD8
    cls_file = root / "classes.txt"
    if cls_file.exists():
        names = [l.strip() for l in cls_file.read_text(encoding="utf-8").splitlines() if l.strip()]
    inst: Counter[int] = Counter()
    imgs_with: Counter[int] = Counter()
    n_lbl = 0
    empty = 0
    for lbl in root.rglob("labels/**/*.txt"):
        n_lbl += 1
        seen = set()
        lines = [l.split() for l in lbl.read_text(encoding="utf-8").splitlines() if l.strip()]
        if not lines:
            empty += 1
        for parts in lines:
            try:
                c = int(parts[0])
            except (ValueError, IndexError):
                continue
            inst[c] += 1
            seen.add(c)
        for c in seen:
            imgs_with[c] += 1
    print(f"== Berlabel: {root}")
    print(f"  file label      : {n_lbl}  (kosong: {empty})")
    goal_img = int(MIN_IMAGES * FINETUNE_FRACTION)
    goal_inst = int(MIN_INSTANCES * FINETUNE_FRACTION)
    print(f"  {'kelas':<14}{'instance':>10}{'gambar':>9}   status (fine-tune: >={goal_img} gbr, >={goal_inst} inst)")
    ready = 0
    for i, n in enumerate(names):
        ok = imgs_with[i] >= goal_img and inst[i] >= goal_inst
        ready += ok
        print(f"  {n:<14}{inst[i]:>10}{imgs_with[i]:>9}   {'cukup' if ok else 'kurang'}")
    key = [names.index(k) for k in ("car", "motorcycle") if k in names]
    key_ok = all(imgs_with[i] >= goal_img and inst[i] >= goal_inst for i in key)
    print(f"  -> {ready}/{len(names)} kelas cukup; mobil & motor {'CUKUP — siap colab_finetune.ipynb' if key_ok else 'belum cukup'}")
    print("  Ingat: label otomatis WAJIB ditinjau manusia (CVAT/Label Studio) sebelum training.")


def pct(a: int, b: int) -> str:
    return f"{100 * a / b:.0f}%" if b else "-"


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--raw", type=Path, help="folder foto mentah (rekursif)")
    ap.add_argument("--labeled", type=Path, help="folder dataset berlabel (images/ + labels/)")
    a = ap.parse_args()
    if not a.raw and not a.labeled:
        ap.error("beri --raw dan/atau --labeled")
    for p in (a.raw, a.labeled):
        if p and not p.is_dir():
            print(f"Folder tidak ada: {p}", file=sys.stderr)
            return 1
    if a.raw:
        raw_report(a.raw)
    if a.labeled:
        labeled_report(a.labeled)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
