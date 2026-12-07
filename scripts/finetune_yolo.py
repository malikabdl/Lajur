#!/usr/bin/env python3
"""
Fine-tune YOLOv8n ke 8 kelas jalan (AGENTS.md §3.3) lalu ekspor INT8 untuk CustomAdasApp — Fase 2.

Urutan kelas WAJIB (dipakai YoloEngine bila nc=8, tanpa pemetaan):
    0 person, 1 car, 2 truck, 3 bus, 4 motorcycle, 5 bicycle, 6 traffic_light, 7 stop_sign

Langkah (jalankan dari folder kerja terpisah, mis. yolo-export/, venv sama dengan export_yolo.py):

  1) prepare — ubah dataset format YOLO apa pun (COCO, ekspor Roboflow, label dashcam sendiri)
     ke 8 kelas. Kelas dipetakan lewat NAMA (sinonim didukung: motorbike, traffic light, ...);
     kelas lain dibuang.
        python ../scripts/finetune_yolo.py prepare --src coco128.yaml --out datasets/road8
        python ../scripts/finetune_yolo.py prepare --src D:/data/jalan_id/data.yaml --out datasets/road8

  2) train — fine-tune dari bobot COCO (transfer learning). GPU sangat disarankan; CPU hanya uji asap.
        python ../scripts/finetune_yolo.py train --data datasets/road8/road8.yaml --epochs 100 --imgsz 416

  3) export — INT8 (kalibrasi dgn dataset sendiri) -> app/src/main/assets/yolov8n_int8_416.tflite
        python ../scripts/finetune_yolo.py export --weights runs/detect/road8/weights/best.pt \\
            --data datasets/road8/road8.yaml --install
     Tanpa --install hasil hanya disimpan di folder kerja (model COCO di assets tidak tersentuh).

Tips dataset Indonesia: rekam frame dashcam siang/malam/hujan, jalan tol & kota, banyak motor;
label dengan CVAT / Label Studio / Roboflow (format YOLO). >= 1500 gambar berlabel untuk hasil layak.
"""
from __future__ import annotations

import argparse
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"

ROAD = ["person", "car", "truck", "bus", "motorcycle", "bicycle", "traffic_light", "stop_sign"]
SYNONYMS = {
    "person": "person", "pedestrian": "person", "people": "person", "pejalan kaki": "person", "orang": "person",
    "car": "car", "mobil": "car", "angkot": "car", "van": "car", "suv": "car",
    "truck": "truck", "truk": "truck", "lorry": "truck", "pickup": "truck",
    "bus": "bus",
    "motorcycle": "motorcycle", "motorbike": "motorcycle", "motor": "motorcycle", "sepeda motor": "motorcycle",
    "bicycle": "bicycle", "bike": "bicycle", "sepeda": "bicycle", "cyclist": "bicycle",
    "traffic light": "traffic_light", "traffic_light": "traffic_light", "lampu lalu lintas": "traffic_light",
    "stop sign": "stop_sign", "stop_sign": "stop_sign",
}
IMG_EXT = {".jpg", ".jpeg", ".png", ".bmp", ".webp"}


def norm(name: str) -> str:
    return " ".join(str(name).lower().replace("-", " ").replace("_", " ").split())


def build_mapping(names) -> dict[int, int]:
    """id kelas sumber -> id kelas jalan."""
    items = names.items() if isinstance(names, dict) else enumerate(names)
    mapping = {}
    for sid, n in items:
        key = norm(n)
        road = SYNONYMS.get(key) or SYNONYMS.get(key.replace(" ", "_"))
        if road:
            mapping[int(sid)] = ROAD.index(road)
    return mapping


def label_path_for(img: Path) -> Path:
    parts = list(img.parts)
    for i in range(len(parts) - 1, -1, -1):
        if parts[i] == "images":
            parts[i] = "labels"
            return Path(*parts).with_suffix(".txt")
    return img.with_suffix(".txt")


def list_images(base: Path, entry) -> list[Path]:
    entries = entry if isinstance(entry, list) else [entry]
    out = []
    for e in entries:
        p = Path(e)
        p = p if p.is_absolute() else base / p
        if p.is_dir():
            out += [f for f in sorted(p.rglob("*")) if f.suffix.lower() in IMG_EXT]
        elif p.suffix == ".txt" and p.exists():
            out += [Path(l.strip()) if Path(l.strip()).is_absolute() else base / l.strip()
                    for l in p.read_text().splitlines() if l.strip()]
    return out


def cmd_prepare(a) -> int:
    import yaml
    from ultralytics.data.utils import check_det_dataset

    info = check_det_dataset(a.src)  # mengunduh dataset resmi (mis. coco128) bila perlu
    base = Path(info.get("path", "."))
    mapping = build_mapping(info["names"])
    if not mapping:
        print("Tidak ada kelas sumber yang cocok dengan 8 kelas jalan.", file=sys.stderr)
        return 1
    print("Pemetaan kelas:", {info["names"][k]: ROAD[v] for k, v in mapping.items()})
    out = Path(a.out).resolve()
    if out.exists() and a.force:
        shutil.rmtree(out)
    stats = {}
    for split in ("train", "val"):
        if split not in info:
            continue
        imgs = list_images(base, info[split])
        n_img = n_box = 0
        counts = [0] * len(ROAD)
        for img in imgs:
            lbl = label_path_for(img)
            lines = []
            if lbl.exists():
                for line in lbl.read_text().splitlines():
                    f = line.split()
                    if len(f) >= 5 and int(float(f[0])) in mapping:
                        rid = mapping[int(float(f[0]))]
                        lines.append(" ".join([str(rid)] + f[1:5]))
                        counts[rid] += 1
            if not lines and not a.keep_empty:
                continue
            dst_img = out / "images" / split / f"{n_img:06d}{img.suffix.lower()}"
            dst_lbl = out / "labels" / split / f"{n_img:06d}.txt"
            dst_img.parent.mkdir(parents=True, exist_ok=True)
            dst_lbl.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(img, dst_img)
            dst_lbl.write_text("\n".join(lines) + ("\n" if lines else ""))
            n_img += 1
            n_box += len(lines)
        stats[split] = (n_img, n_box, counts)
        print(f"{split}: {n_img} gambar, {n_box} box  " + ", ".join(f"{ROAD[i]}={c}" for i, c in enumerate(counts)))
    if "val" not in stats:
        print("PERINGATAN: dataset tanpa split val — val memakai train.")
    yaml_path = out / "road8.yaml"
    yaml_path.write_text(yaml.safe_dump({
        "path": str(out),
        "train": "images/train",
        "val": "images/val" if "val" in stats else "images/train",
        "names": {i: n for i, n in enumerate(ROAD)},
    }, sort_keys=False))
    print("Dataset siap:", yaml_path)
    return 0


def cmd_train(a) -> int:
    from ultralytics import YOLO
    model = YOLO(a.model)
    model.train(data=a.data, imgsz=a.imgsz, epochs=a.epochs, batch=a.batch, device=a.device,
                name=a.name, exist_ok=True, patience=max(10, a.epochs // 5),
                # augmentasi cocok dashcam: tanpa flip vertikal, sedikit perspektif
                flipud=0.0, fliplr=0.5, degrees=0.0, perspective=0.0003, mosaic=1.0)
    best = Path(model.trainer.best)
    print("Bobot terbaik:", best)
    return 0


def cmd_export(a) -> int:
    from ultralytics import YOLO
    model = YOLO(a.weights)
    nc = len(model.names)
    if nc != len(ROAD) or [model.names[i] for i in range(nc)] != ROAD:
        print(f"PERINGATAN: kelas model {model.names} != urutan ROAD {ROAD}", file=sys.stderr)
    out = Path(model.export(format="tflite", imgsz=a.imgsz, int8=True, data=a.data, nms=False))
    exp_dir = out if out.is_dir() else out.parent
    cand = [p for p in exp_dir.glob("*_int8.tflite")] or [p for p in exp_dir.glob("*integer_quant.tflite")]
    if not cand:
        print("Hasil TFLite INT8 tidak ditemukan di", exp_dir, file=sys.stderr)
        return 1
    tfl = cand[0]
    print("TFLite:", tfl, f"({tfl.stat().st_size / 1e6:.1f} MB)")
    try:
        import tensorflow as tf
        it = tf.lite.Interpreter(model_path=str(tfl))
        it.allocate_tensors()
        o = it.get_output_details()[0]["shape"]
        print("output shape:", o, "(harus [1, 12, N] untuk 8 kelas)")
    except Exception as e:  # noqa: BLE001
        print("lewati inspeksi:", e)
    if a.install:
        dst = ASSETS / f"yolov8n_int8_{a.imgsz}.tflite"
        if dst.exists():
            bak = Path.cwd() / (dst.name + ".bak")   # BUKAN di assets (akan ikut ke APK)
            shutil.copy2(dst, bak)
            print("Model lama dicadangkan ke", bak)
        shutil.copy2(tfl, dst)
        print("Terpasang:", dst, "-> build ulang APK")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("prepare")
    p.add_argument("--src", required=True, help="dataset yaml sumber (format YOLO)")
    p.add_argument("--out", default="datasets/road8")
    p.add_argument("--keep-empty", action="store_true", help="simpan gambar tanpa objek jalan (negatif)")
    p.add_argument("--force", action="store_true", help="hapus folder --out lebih dulu")
    t = sub.add_parser("train")
    t.add_argument("--data", required=True)
    t.add_argument("--model", default="yolov8n.pt")
    t.add_argument("--imgsz", type=int, default=416)
    t.add_argument("--epochs", type=int, default=100)
    t.add_argument("--batch", type=int, default=16)
    t.add_argument("--device", default=None, help="0 = GPU pertama, cpu = CPU")
    t.add_argument("--name", default="road8")
    e = sub.add_parser("export")
    e.add_argument("--weights", required=True)
    e.add_argument("--data", required=True, help="dataset yaml untuk kalibrasi INT8")
    e.add_argument("--imgsz", type=int, default=416)
    e.add_argument("--install", action="store_true", help="salin ke app/src/main/assets")
    a = ap.parse_args()
    return {"prepare": cmd_prepare, "train": cmd_train, "export": cmd_export}[a.cmd](a)


if __name__ == "__main__":
    sys.exit(main())
