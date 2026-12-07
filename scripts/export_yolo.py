#!/usr/bin/env python3
"""
Ekspor YOLOv8n -> TFLite untuk CustomAdasApp (Agent 3) dan salin ke app/src/main/assets/.

Hasil (nama file yang dicari YoloEngine, urut prioritas):
    yolov8n_int8_416.tflite     <- utama (INT8 post-training quantization, 416x416)
    yolov8n_int8_640.tflite     <- cadangan akurasi lebih tinggi
    yolov8n_float16_416.tflite  <- opsional (--fp16), untuk GPU delegate bila INT8 lambat di Mali-G52

Model tetap 80 kelas COCO; YoloEngine memetakan ke 8 kelas jalan raya
(person, car, truck, bus, motorcycle, bicycle, traffic_light, stop_sign) dan
membuang sisanya. Fine-tune 8 kelas khusus = Fase 2.

Prasyarat (teruji 2026-12-06 di Windows, Python 3.13, CPU):
    py -3.13 -m venv .venv-yolo
    .venv-yolo\\Scripts\\activate          (Linux: source .venv-yolo/bin/activate)
    pip install torch torchvision --index-url https://download.pytorch.org/whl/cpu
    pip install "ultralytics<8.4.83" "tensorflow>=2.19" "tf_keras~=2.22.0" sng4onnx onnx_graphsurgeon ai-edge-litert
  Catatan: ultralytics >= 8.4.83 mengalihkan format tflite ke LiteRT yang hanya jalan di
  Linux/macOS, maka di Windows dipin < 8.4.83 (jalur onnx2tf). Jalankan dari folder kerja
  terpisah (mis. yolo-export/) karena bobot & dataset diunduh ke folder aktif.
  Hasil: INT8 penuh di dalam, input/output float32 (ditangani otomatis oleh YoloEngine).

Pakai:
    python scripts/export_yolo.py --data coco128.yaml   # int8 416 + 640, kalibrasi 128 gambar
    python scripts/export_yolo.py --sizes 416 --fp16
    python scripts/export_yolo.py --data path/ke/dataset_jalan.yaml   # kalibrasi INT8 dgn foto jalan sendiri
    python scripts/export_yolo.py --rect --sizes 416 640 --data <road8.yaml>   # v0.8: 256x416 & 384x640

Input persegi panjang (--rect): frame 16:9 di-letterbox ke 416x416 membuang ~44% input sebagai padding.
256x416 / 384x640 memuat konten yang sama dengan komputasi ~38% lebih kecil.
"""
from __future__ import annotations

import argparse
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"


def find_output(export_dir: Path, patterns: list[str]) -> Path | None:
    for pat in patterns:
        hits = sorted(export_dir.glob(pat), key=lambda p: p.stat().st_mtime, reverse=True)
        if hits:
            return hits[0]
    return None


def rect_height(width: int, aspect: float = 16 / 9) -> int:
    """Tinggi input untuk lebar `width` pada frame 16:9, dibulatkan ke atas kelipatan 32 (stride YOLO)."""
    return -(-round(width / aspect) // 32) * 32


def export(model_path: str, size, int8: bool, data: str | None) -> Path:
    from ultralytics import YOLO  # import di sini supaya --help jalan tanpa ultralytics

    model = YOLO(model_path)
    kwargs = dict(format="tflite", imgsz=size, nms=False)
    if int8:
        kwargs["int8"] = True
        if data:
            kwargs["data"] = data
    else:
        kwargs["half"] = True
    out = Path(model.export(**kwargs))
    # ultralytics mengembalikan path file .tflite atau folder *_saved_model
    export_dir = out if out.is_dir() else out.parent
    if out.is_file() and out.suffix == ".tflite":
        name = out.name.lower()
        if (int8 and ("int8" in name or "integer" in name)) or (not int8 and "float16" in name):
            return out
    patterns = (["*_int8.tflite", "*full_integer_quant.tflite", "*integer_quant.tflite"]
                if int8 else ["*_float16.tflite"])
    found = find_output(export_dir, patterns)
    if not found:
        raise FileNotFoundError(f"Tidak menemukan hasil TFLite di {export_dir}")
    return found


def inspect(path: Path) -> None:
    try:
        import tensorflow as tf
    except ImportError:
        print("  (tensorflow tidak ada, lewati inspeksi)")
        return
    interp = tf.lite.Interpreter(model_path=str(path))
    interp.allocate_tensors()
    for d in interp.get_input_details():
        print(f"  input : {d['shape']} {d['dtype'].__name__} quant={d['quantization']}")
    for d in interp.get_output_details():
        print(f"  output: {d['shape']} {d['dtype'].__name__} quant={d['quantization']}")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--model", default="yolov8n.pt", help="bobot sumber (default yolov8n.pt)")
    ap.add_argument("--sizes", type=int, nargs="+", default=[416, 640])
    ap.add_argument("--fp16", action="store_true", help="juga ekspor float16 416")
    ap.add_argument("--data", default=None, help="dataset yaml untuk kalibrasi INT8 (default coco8)")
    ap.add_argument("--rect", action="store_true",
                    help="input persegi panjang: --sizes = lebar, tinggi = kelipatan 32 untuk 16:9 (416 -> 256x416)")
    args = ap.parse_args()

    try:
        import ultralytics  # noqa: F401
    except ImportError:
        print("ultralytics belum terpasang. Lihat prasyarat di bagian atas file ini.", file=sys.stderr)
        return 1

    ASSETS.mkdir(parents=True, exist_ok=True)
    jobs = [(s, True) for s in args.sizes]
    if args.fp16:
        jobs.append((416, False))

    for size, int8 in jobs:
        tag = "int8" if int8 else "float16"
        if args.rect:
            h = rect_height(size)
            imgsz, label = [h, size], f"{h}x{size}"
        else:
            imgsz, label = size, str(size)
        print(f"\n=== Ekspor {tag} {label} ===")
        src = export(args.model, imgsz, int8, args.data)
        dst = ASSETS / f"yolov8n_{tag}_{label}.tflite"
        shutil.copy2(src, dst)
        print(f"  {src} -> {dst} ({dst.stat().st_size / 1e6:.1f} MB)")
        inspect(dst)

    print("\nSelesai. YoloEngine otomatis memilih file pertama yang ada:"
          " int8_416 -> int8_640 -> float16_416 -> float32_416.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
