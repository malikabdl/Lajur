#!/usr/bin/env python3
"""
Auto-label dataset rekaman dashcam (Fase 3) -> dataset YOLO 8 kelas jalan siap fine-tune.

Alur:
  1. (opsional) --pull DEVICE : adb pull /sdcard/CustomAdas/dataset dari head unit
  2. buang frame hampir identik (macet/berhenti) dengan perbandingan thumbnail
  3. label otomatis dengan model BESAR (default yolov8x.pt, ~130 MB, diunduh sekali)
     -> pseudo-label 8 kelas (urutan AGENTS.md §3.3)
  4. tulis <out>/images|labels/{train,val} + road8.yaml + classes.txt

WAJIB ditinjau manusia sebelum training (pseudo-label bisa salah, terutama motor
berboncengan, angkot, & malam hari): buka <out> di CVAT / Label Studio / LabelImg
(format YOLO, classes.txt disertakan), perbaiki, lalu:
    python ../scripts/finetune_yolo.py train --data <out>/road8.yaml

Contoh (dari folder kerja yolo-export/):
    python ../scripts/autolabel.py --pull 192.168.1.10:44867 --out datasets/dashcam_id
    python ../scripts/autolabel.py --src D:/rekaman --out datasets/dashcam_id --model yolov8l.pt
"""
from __future__ import annotations

import argparse
import random
import shutil
import subprocess
import sys
from pathlib import Path

ROAD = ["person", "car", "truck", "bus", "motorcycle", "bicycle", "traffic_light", "stop_sign"]
COCO_TO_ROAD = {0: 0, 2: 1, 7: 2, 5: 3, 3: 4, 1: 5, 9: 6, 11: 7}
IMG_EXT = {".jpg", ".jpeg", ".png"}
DEVICE_DIR = "/sdcard/CustomAdas/dataset"


def pull(device: str, dst: Path) -> None:
    dst.mkdir(parents=True, exist_ok=True)
    subprocess.run(["adb", "connect", device], check=False)
    subprocess.run(["adb", "-s", device, "pull", DEVICE_DIR, str(dst)], check=True)


def dedupe(images: list[Path], thresh: float) -> list[Path]:
    """Buang frame yang beda rata-rata piksel thumbnail-nya < thresh (0..255) dari frame sebelumnya."""
    import numpy as np
    from PIL import Image
    kept, prev = [], None
    for p in images:
        try:
            t = np.asarray(Image.open(p).convert("L").resize((64, 36)), dtype=np.float32)
        except Exception:  # noqa: BLE001 - file rusak dilewati
            continue
        if prev is None or float(np.abs(t - prev).mean()) >= thresh:
            kept.append(p)
            prev = t
    return kept


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--src", default="raw_dashcam", help="folder foto (rekursif); tujuan --pull")
    ap.add_argument("--pull", metavar="DEVICE", help="adb device, mis. 192.168.1.10:44867")
    ap.add_argument("--out", default="datasets/dashcam_id")
    ap.add_argument("--model", default="yolov8x.pt", help="model pelabel (makin besar makin akurat)")
    ap.add_argument("--conf", type=float, default=0.35)
    ap.add_argument("--imgsz", type=int, default=1280)
    ap.add_argument("--val", type=float, default=0.15, help="porsi validasi")
    ap.add_argument("--dedupe", type=float, default=6.0, help="ambang beda thumbnail; 0 = nonaktif")
    ap.add_argument("--device", default=None, help="0 = GPU, cpu = CPU")
    a = ap.parse_args()

    src = Path(a.src)
    if a.pull:
        pull(a.pull, src)
    images = sorted(p for p in src.rglob("*") if p.suffix.lower() in IMG_EXT)
    if not images:
        print(f"Tidak ada foto di {src}", file=sys.stderr)
        return 1
    n0 = len(images)
    if a.dedupe > 0:
        images = dedupe(images, a.dedupe)
    print(f"{n0} foto, {len(images)} setelah buang duplikat")

    from ultralytics import YOLO
    model = YOLO(a.model)
    out = Path(a.out)
    random.seed(0)
    counts = [0] * len(ROAD)
    n_img = 0
    for src_img in images:
        # satu per satu: res.path untuk sumber berupa list tidak menyimpan path asli
        res = model.predict(source=str(src_img), conf=a.conf, imgsz=a.imgsz, device=a.device,
                            verbose=False, classes=list(COCO_TO_ROAD))[0]
        split = "val" if random.random() < a.val else "train"
        stem = f"{n_img:06d}_{src_img.parent.name}_{src_img.stem}"
        img_dst = out / "images" / split / (stem + src_img.suffix.lower())
        lbl_dst = out / "labels" / split / (stem + ".txt")
        img_dst.parent.mkdir(parents=True, exist_ok=True)
        lbl_dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src_img, img_dst)
        lines = []
        for c, xywhn in zip(res.boxes.cls.tolist(), res.boxes.xywhn.tolist()):
            rid = COCO_TO_ROAD.get(int(c))
            if rid is None:
                continue
            counts[rid] += 1
            lines.append(f"{rid} " + " ".join(f"{v:.6f}" for v in xywhn))
        lbl_dst.write_text("\n".join(lines) + ("\n" if lines else ""))  # kosong = contoh negatif
        n_img += 1
        if n_img % 100 == 0:
            print(f"  {n_img}/{len(images)}")

    (out / "classes.txt").write_text("\n".join(ROAD) + "\n")
    import yaml
    (out / "road8.yaml").write_text(yaml.safe_dump({
        "path": str(out.resolve()), "train": "images/train",
        "val": "images/val" if (out / "images" / "val").exists() else "images/train",
        "names": {i: n for i, n in enumerate(ROAD)},
    }, sort_keys=False))
    print(f"Selesai: {n_img} gambar -> {out}")
    print("Box per kelas: " + ", ".join(f"{ROAD[i]}={c}" for i, c in enumerate(counts)))
    print("TINJAU label dulu (CVAT/Label Studio) sebelum finetune_yolo.py train.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
