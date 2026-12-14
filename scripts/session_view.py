#!/usr/bin/env python3
"""
session_view.py — ubah sesi rekaman CustomAdas (Fase 5) menjadi video MP4 beranotasi.

Sesi direkam di app (Pengaturan -> ADAS -> MULAI REKAM SESI):
    /sdcard/CustomAdas/sessions/<yyyyMMdd_HHmmss>/000001.jpg ... + results.jsonl

Pemakaian:
    # tarik sesi dari head unit lalu render
    python scripts/session_view.py --pull 192.168.1.10:44867 --session 20261206_101500
    # render folder lokal
    python scripts/session_view.py sessions/20261206_101500 -o out.mp4
    # ringkasan saja (tanpa video)
    python scripts/session_view.py sessions/20261206_101500 --summary

Anotasi: kotak objek (warna per sumber: YOLO kuning, FCW biru, fusi hijau) + jarak/kecepatan
relatif, status LDW/FCW, kecepatan ego, dan inset bird's-eye (lajur + objek, 0..50 m).
Butuh: opencv-python (atau opencv-python-headless), numpy.
"""
import argparse
import json
import subprocess
import sys
from pathlib import Path

import cv2
import numpy as np

REMOTE_ROOT = "/sdcard/CustomAdas/sessions"
SOURCE_COLORS = {0: (0, 220, 255), 1: (255, 160, 0), 2: (80, 230, 80)}   # BGR
SOURCE_NAMES = {0: "YOLO", 1: "FCW", 2: "FUSI"}
LDW_TXT = {0: "", 1: "LDW KIRI", 2: "LDW KANAN", 3: "LDW KIRI+KANAN"}
FCW_TXT = {0: "", 1: "FCW WASPADA", 2: "FCW KRITIS"}


def load(session: Path):
    rows = []
    log = session / "results.jsonl"
    if not log.is_file():
        sys.exit(f"results.jsonl tidak ada di {session}")
    for n, line in enumerate(log.read_text(encoding="utf-8").splitlines(), 1):
        line = line.strip()
        if not line:
            continue
        try:
            r = json.loads(line)
        except json.JSONDecodeError:
            print(f"  lewati baris {n} (JSON rusak — sesi terpotong?)")
            continue
        name = str(r.get("f", ""))
        if "/" in name or "\\" in name or ".." in name:
            continue
        rows.append(r)
    return rows


def summary(rows):
    if not rows:
        print("Sesi kosong")
        return
    t0, t1 = rows[0]["t"], rows[-1]["t"]
    dur = max(1e-3, (t1 - t0) / 1000)
    speeds = [r.get("v", 0) for r in rows]
    n_obj = [len(r.get("obj", [])) for r in rows]
    fcw = sum(1 for r in rows if r.get("fcw", 0) > 0)
    fcw2 = sum(1 for r in rows if r.get("fcw", 0) == 2)
    ldw = sum(1 for r in rows if r.get("ldw", 0) > 0)
    lanes = sum(1 for r in rows if len(r.get("ll", [])) >= 4 and len(r.get("rl", [])) >= 4)
    classes = {}
    for r in rows:
        for o in r.get("obj", []):
            classes[o.get("n", "?")] = classes.get(o.get("n", "?"), 0) + 1
    print(f"Frame         : {len(rows)}  ({len(rows) / dur:.1f} fps, {dur:.0f} s)")
    print(f"Kecepatan     : rata {np.mean(speeds):.0f} km/h, maks {max(speeds):.0f}")
    print(f"Lajur terlihat: {100 * lanes / len(rows):.0f}% frame")
    print(f"Objek/frame   : rata {np.mean(n_obj):.1f}, maks {max(n_obj)}")
    print(f"FCW           : {fcw} frame ({fcw2} kritis)   LDW: {ldw} frame")
    why = {}
    for r in rows:
        if r.get("fcw", 0) == 2 and r.get("fr"):
            why[r["fr"]] = why.get(r["fr"], 0) + 1
    if why:   # v1.21: alasan FCW kritis (dist/ttc/vendor)
        print("Alasan FCW    : " + ", ".join(f"{k} {v}" for k, v in sorted(why.items(), key=lambda x: -x[1])))
    if classes:
        print("Kelas         : " + ", ".join(f"{k} {v}" for k, v in sorted(classes.items(), key=lambda x: -x[1])))


def draw_birdeye(r, size=(220, 300), max_y=50.0, half_w=8.0):
    w, h = size
    img = np.full((h, w, 3), 20, np.uint8)

    def px(x, y):
        return int(w / 2 + x / half_w * (w / 2)), int(h - 10 - y / max_y * (h - 20))

    for d in (10, 20, 30, 40):
        y = px(0, d)[1]
        cv2.line(img, (0, y), (w, y), (50, 50, 50), 1)
        cv2.putText(img, f"{d}", (2, y - 2), cv2.FONT_HERSHEY_SIMPLEX, 0.35, (110, 110, 110), 1)
    for key, col in (("ll", (255, 255, 255)), ("rl", (255, 255, 255))):
        pts = r.get(key, [])
        poly = [px(pts[i], pts[i + 1]) for i in range(0, len(pts) - 1, 2)]
        if len(poly) >= 2:
            cv2.polylines(img, [np.array(poly, np.int32)], False, col, 2)
    for o in r.get("obj", []):
        x, y = o.get("x", 0), o.get("y", 0)
        if 0 < y < max_y:
            cx, cy = px(x, y)
            col = SOURCE_COLORS.get(o.get("s", 0), (200, 200, 200))
            cv2.rectangle(img, (cx - 7, cy - 10), (cx + 7, cy + 10), col, -1)
    ex, ey = px(0, 0)
    cv2.rectangle(img, (ex - 8, ey - 14), (ex + 8, ey), (80, 140, 255), -1)
    return img


def annotate(frame, r):
    h, w = frame.shape[:2]
    for o in r.get("obj", []):
        b = o.get("b", [0, 0, 0, 0])
        x1, y1, x2, y2 = int(b[0] * w), int(b[1] * h), int(b[2] * w), int(b[3] * h)
        col = SOURCE_COLORS.get(o.get("s", 0), (200, 200, 200))
        cv2.rectangle(frame, (x1, y1), (x2, y2), col, 2)
        label = f"{o.get('n', '?')} {o.get('d', 0):.0f}m"
        rv = o.get("rv", 0)
        if abs(rv) >= 1:
            label += f" {rv:+.0f}km/h"
        cv2.putText(frame, label, (x1, max(14, y1 - 5)), cv2.FONT_HERSHEY_SIMPLEX, 0.5, col, 2)
    # panel status
    cv2.rectangle(frame, (0, 0), (w, 38), (0, 0, 0), -1)
    txt = f"{r.get('v', 0):.0f} km/h   obj {len(r.get('obj', []))}   {r.get('f', '')}"
    cv2.putText(frame, txt, (10, 26), cv2.FONT_HERSHEY_SIMPLEX, 0.75, (255, 255, 255), 2)
    alerts = " ".join(t for t in (FCW_TXT.get(r.get("fcw", 0), ""), LDW_TXT.get(r.get("ldw", 0), "")) if t)
    if alerts and r.get("fr"):
        alerts += f" [{r['fr']}]"
    if alerts:
        col = (0, 0, 255) if r.get("fcw", 0) == 2 else (0, 190, 255)
        cv2.putText(frame, alerts, (w - 420, 26), cv2.FONT_HERSHEY_SIMPLEX, 0.75, col, 2)
    inset = draw_birdeye(r)
    ih, iw = inset.shape[:2]
    frame[h - ih - 10:h - 10, w - iw - 10:w - 10] = inset
    return frame


def render(session: Path, rows, out: Path, scale: float):
    if not rows:
        sys.exit("Sesi kosong")
    dur = max(1e-3, (rows[-1]["t"] - rows[0]["t"]) / 1000)
    fps = max(1.0, min(30.0, (len(rows) - 1) / dur)) if len(rows) > 1 else 10.0
    writer = None
    ok = 0
    for i, r in enumerate(rows):
        frame = cv2.imread(str(session / r["f"]))
        if frame is None:
            continue
        frame = annotate(frame, r)
        if scale != 1.0:
            frame = cv2.resize(frame, None, fx=scale, fy=scale, interpolation=cv2.INTER_AREA)
        if writer is None:
            fh, fw = frame.shape[:2]
            writer = cv2.VideoWriter(str(out), cv2.VideoWriter_fourcc(*"mp4v"), fps, (fw, fh))
            if not writer.isOpened():
                sys.exit(f"Tidak bisa membuat {out}")
        writer.write(frame)
        ok += 1
        if i % 100 == 0:
            print(f"  {i}/{len(rows)}", end="\r")
    if writer:
        writer.release()
    print(f"Video: {out} ({ok} frame, {fps:.1f} fps)")


def pull(device: str, name: str, dest: Path) -> Path:
    if "/" in name or "\\" in name or ".." in name:
        sys.exit("Nama sesi tidak valid")
    dest.mkdir(parents=True, exist_ok=True)
    cmd = ["adb", "-s", device, "pull", f"{REMOTE_ROOT}/{name}", str(dest)]
    print(" ".join(cmd))
    subprocess.run(cmd, check=True)
    return dest / name


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("session", nargs="?", help="folder sesi lokal")
    ap.add_argument("-o", "--out", help="file MP4 keluaran (default <sesi>.mp4)")
    ap.add_argument("--pull", metavar="DEVICE", help="adb serial/IP:port untuk menarik sesi")
    ap.add_argument("--session", dest="remote", help="nama folder sesi di perangkat (dengan --pull)")
    ap.add_argument("--dest", default="sessions", help="folder tujuan --pull (default ./sessions)")
    ap.add_argument("--scale", type=float, default=1.0, help="skala video (mis. 0.5)")
    ap.add_argument("--summary", action="store_true", help="hanya ringkasan statistik")
    a = ap.parse_args()

    if a.pull:
        if not a.remote:
            sys.exit("--pull butuh --session <nama>")
        session = pull(a.pull, a.remote, Path(a.dest))
    elif a.session:
        session = Path(a.session)
    else:
        ap.error("beri folder sesi atau --pull")
    rows = load(session)
    summary(rows)
    if not a.summary:
        render(session, rows, Path(a.out) if a.out else session.with_suffix(".mp4"), a.scale)


if __name__ == "__main__":
    main()
