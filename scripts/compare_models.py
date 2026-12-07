#!/usr/bin/env python3
"""
compare_models.py — uji A/B model YOLO TFLite di PC pada sesi rekaman / dataset (Fase 6).

Pre/post-processing meniru YoloEngine di app: letterbox (abu-abu 114) ke ukuran input model,
RGB/255 (atau kuantisasi input bila model INT8 I/O), output [1,4+nc,N] (COCO-80 dipetakan ke
8 kelas jalan; model fine-tune 8 kelas langsung), conf 0.25, NMS per kelas IoU 0.45.

Mode pembanding:
  * --labels DIR : ground truth format YOLO (kelas road8, cx cy w h ternormalisasi) — mis. dataset
                   hasil autolabel yang SUDAH ditinjau. Laporan presisi/recall/F1 per kelas @IoU 0.5.
  * tanpa --labels: model pertama = referensi; model lain dibandingkan kesesuaiannya.

Contoh:
  python scripts/compare_models.py sessions/20261206_101500 \
      app/src/main/assets/yolov8n_int8_416.tflite app/src/main/assets/yolo11n_int8_416.tflite
  python scripts/compare_models.py dataset/images/val --labels dataset/labels/val \
      app/src/main/assets/yolov8n_int8_416.tflite runs/road8/best_int8.tflite --csv hasil.csv

Catatan: latensi di sini = CPU PC (hanya perbandingan relatif); latensi asli lihat HUD/benchmark.ps1.
Butuh: numpy, opencv-python, ai-edge-litert (atau tensorflow).
"""
import argparse
import csv
import sys
import time
from pathlib import Path

import cv2
import numpy as np

ROAD = ["person", "car", "truck", "bus", "motorcycle", "bicycle", "traffic_light", "stop_sign"]
COCO_OF_ROAD = [0, 2, 7, 5, 3, 1, 9, 11]          # sama dengan YoloEngine.COCO_OF_ROAD
CONF, NMS_IOU, MATCH_IOU, PAD = 0.25, 0.45, 0.5, 114
IMG_EXT = {".jpg", ".jpeg", ".png"}


def make_interpreter(path):
    try:
        from ai_edge_litert.interpreter import Interpreter
    except ImportError:
        from tensorflow.lite import Interpreter  # type: ignore
    it = Interpreter(model_path=str(path), num_threads=4)
    it.allocate_tensors()
    return it


class Model:
    def __init__(self, path: Path):
        self.path = path
        self.name = path.stem
        self.it = make_interpreter(path)
        self.inp = self.it.get_input_details()[0]
        self.out = self.it.get_output_details()[0]
        self.h = int(self.inp["shape"][1])      # v0.8: input bisa persegi panjang [1, H, W, 3]
        self.w = int(self.inp["shape"][2])
        self.label = f"{self.w}px" if self.w == self.h else f"{self.h}x{self.w}"
        shp = self.out["shape"]
        self.channels_first = shp[1] < shp[2]
        nc = (shp[1] if self.channels_first else shp[2]) - 4
        self.src_of_road = [COCO_OF_ROAD[r] if nc == 80 else (r if r < nc else -1) for r in range(8)]
        self.ms = []

    def preprocess(self, bgr):
        h, w = bgr.shape[:2]
        mw, mh = self.w, self.h
        scale = min(mw / w, mh / h)
        nw, nh = round(w * scale), round(h * scale)
        ox, oy = (mw - nw) // 2, (mh - nh) // 2
        canvas = np.full((mh, mw, 3), PAD, np.uint8)
        canvas[oy:oy + nh, ox:ox + nw] = cv2.resize(bgr, (nw, nh), interpolation=cv2.INTER_LINEAR)[:, :, ::-1]
        x = canvas.astype(np.float32) / 255.0
        dt = self.inp["dtype"]
        if dt != np.float32:
            sc, zp = self.inp["quantization"]
            x = np.clip(np.round(x / sc + zp), np.iinfo(dt).min, np.iinfo(dt).max).astype(dt)
        return x[None], (scale, ox, oy, w, h)

    def detect(self, bgr):
        x, (scale, ox, oy, w, h) = self.preprocess(bgr)
        t0 = time.perf_counter()
        self.it.set_tensor(self.inp["index"], x)
        self.it.invoke()
        y = self.it.get_tensor(self.out["index"])[0]
        self.ms.append((time.perf_counter() - t0) * 1000)
        if self.out["dtype"] != np.float32:
            sc, zp = self.out["quantization"]
            y = (y.astype(np.float32) - zp) * sc
        if not self.channels_first:
            y = y.T
        boxes = y[:4]
        if boxes[2].max() <= 2.0:          # ternormalisasi PER SUMBU (x/W, y/H) -> piksel input
            boxes = boxes * np.array([self.w, self.h, self.w, self.h], np.float32)[:, None]
        cols = [c for c in self.src_of_road if c >= 0]
        scores = y[4 + np.array(cols)]                     # [k, N]
        best = scores.argmax(0)
        conf = scores.max(0)
        keep = conf > CONF
        if not keep.any():
            return []
        road_ids = np.array([r for r, c in enumerate(self.src_of_road) if c >= 0])[best[keep]]
        cx, cy, bw, bh = boxes[:, keep]
        # letterbox -> piksel frame -> ternormalisasi
        x1 = ((cx - bw / 2) - ox) / scale / w
        y1 = ((cy - bh / 2) - oy) / scale / h
        x2 = ((cx + bw / 2) - ox) / scale / w
        y2 = ((cy + bh / 2) - oy) / scale / h
        dets = np.stack([x1, y1, x2, y2, conf[keep], road_ids], 1)
        return nms(dets)


def iou_one(b, others):
    x1 = np.maximum(b[0], others[:, 0]); y1 = np.maximum(b[1], others[:, 1])
    x2 = np.minimum(b[2], others[:, 2]); y2 = np.minimum(b[3], others[:, 3])
    inter = np.clip(x2 - x1, 0, None) * np.clip(y2 - y1, 0, None)
    a = (b[2] - b[0]) * (b[3] - b[1])
    ao = (others[:, 2] - others[:, 0]) * (others[:, 3] - others[:, 1])
    return inter / np.maximum(a + ao - inter, 1e-9)


def nms(dets, max_det=50):
    dets = dets[np.argsort(-dets[:, 4])]
    out = []
    alive = np.ones(len(dets), bool)
    for i in range(len(dets)):
        if not alive[i]:
            continue
        out.append(dets[i])
        if len(out) >= max_det:
            break
        same = (dets[:, 5] == dets[i, 5]) & alive
        same[: i + 1] = False
        idx = np.where(same)[0]
        if len(idx):
            alive[idx[iou_one(dets[i], dets[idx]) > NMS_IOU]] = False
    return out


def match(pred, gt):
    """Pencocokan greedy per kelas @IoU 0.5 -> (tp, fp, fn) per kelas."""
    tp = np.zeros(8, int); fp = np.zeros(8, int); fn = np.zeros(8, int)
    for c in range(8):
        p = sorted([d for d in pred if int(d[5]) == c], key=lambda d: -d[4])
        g = [d for d in gt if int(d[5]) == c]
        used = [False] * len(g)
        for d in p:
            best, bi = 0.0, -1
            if g:
                ious = iou_one(np.asarray(d[:4]), np.asarray([x[:4] for x in g]))
                for j, v in enumerate(ious):
                    if not used[j] and v > best:
                        best, bi = v, j
            if bi >= 0 and best >= MATCH_IOU:
                used[bi] = True; tp[c] += 1
            else:
                fp[c] += 1
        fn[c] += used.count(False)
    return tp, fp, fn


def load_labels(path: Path):
    gt = []
    if path.is_file():
        for line in path.read_text().splitlines():
            p = line.split()
            if len(p) >= 5:
                c, cx, cy, w, h = int(p[0]), *map(float, p[1:5])
                if 0 <= c < 8:
                    gt.append([cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, 1.0, c])
    return gt


def images_of(src: Path, limit: int, stride: int):
    files = sorted(p for p in src.iterdir() if p.suffix.lower() in IMG_EXT)
    files = files[::max(1, stride)]
    return files[:limit] if limit > 0 else files


def prf(tp, fp, fn):
    p = tp / max(1, tp + fp); r = tp / max(1, tp + fn)
    return p, r, (2 * p * r / max(1e-9, p + r))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("images", help="folder sesi / folder gambar")
    ap.add_argument("models", nargs="+", help="file .tflite (yang pertama = referensi bila tanpa --labels)")
    ap.add_argument("--labels", help="folder label YOLO (ground truth, kelas road8)")
    ap.add_argument("--limit", type=int, default=0, help="maks jumlah gambar")
    ap.add_argument("--stride", type=int, default=1, help="ambil tiap N gambar (sesi 10 fps: --stride 10)")
    ap.add_argument("--csv", help="simpan ringkasan per model/kelas ke CSV")
    a = ap.parse_args()

    src = Path(a.images)
    files = images_of(src, a.limit, a.stride)
    if not files:
        sys.exit(f"Tidak ada gambar di {src}")
    models = [Model(Path(m)) for m in a.models]
    lab_dir = Path(a.labels) if a.labels else None
    ref_name = "label" if lab_dir else models[0].name
    print(f"{len(files)} gambar · referensi: {ref_name}")

    stats = {m.name: dict(tp=np.zeros(8, int), fp=np.zeros(8, int), fn=np.zeros(8, int), n=np.zeros(8, int)) for m in models}
    for k, f in enumerate(files):
        img = cv2.imread(str(f))
        if img is None:
            continue
        preds = [m.detect(img) for m in models]
        ref = load_labels(lab_dir / (f.stem + ".txt")) if lab_dir else preds[0]
        for m, p in zip(models, preds):
            s = stats[m.name]
            for d in p:
                s["n"][int(d[5])] += 1
            if lab_dir or m is not models[0]:
                tp, fp, fn = match(p, ref)
                s["tp"] += tp; s["fp"] += fp; s["fn"] += fn
        if k % 20 == 0:
            print(f"  {k}/{len(files)}", end="\r")

    rows = []
    print()
    for m in models:
        s = stats[m.name]
        ms = np.array(m.ms[1:] or m.ms)
        line = f"{m.name:28s} {m.label:>8s}  {np.median(ms):6.1f} ms (PC)  det/gbr {s['n'].sum() / len(files):5.2f}"
        is_ref = not lab_dir and m is models[0]
        if not is_ref:
            p, r, f1 = prf(s["tp"].sum(), s["fp"].sum(), s["fn"].sum())
            line += f"  P {p:.3f}  R {r:.3f}  F1 {f1:.3f}"
        else:
            line += "  (referensi)"
        print(line)
        for c in range(8):
            if s["n"][c] == 0 and s["tp"][c] + s["fn"][c] == 0:
                continue
            p, r, f1 = prf(s["tp"][c], s["fp"][c], s["fn"][c])
            extra = "" if is_ref else f"  P {p:.2f} R {r:.2f} F1 {f1:.2f}"
            print(f"    {ROAD[c]:14s} n={s['n'][c]:5d}{extra}")
            rows.append([m.name, ROAD[c], int(s["n"][c]), int(s["tp"][c]), int(s["fp"][c]), int(s["fn"][c]),
                         "" if is_ref else f"{p:.4f}", "" if is_ref else f"{r:.4f}", "" if is_ref else f"{f1:.4f}",
                         f"{np.median(ms):.2f}"])
    if a.csv:
        with open(a.csv, "w", newline="") as fh:
            w = csv.writer(fh)
            w.writerow(["model", "class", "detections", "tp", "fp", "fn", "precision", "recall", "f1", "median_ms_pc"])
            w.writerows(rows)
        print(f"CSV: {a.csv}")


if __name__ == "__main__":
    main()
