#!/usr/bin/env python3
"""
Putar ulang aturan FCW v1.21 atas rekaman kejadian/sesi Lajur (results.jsonl) — alat regresi setelah uji jalan.

Membandingkan jumlah "naik ke kritis" antara aturan lama (v1.20: koridor setengah lajur 1,75 m, jarak kritis 4 m,
tanpa penahanan) dan aturan baru (fusion/FcwRule.kt + fusion/DetectionFilter.kt). Hanya pustaka standar.

PERHATIAN: cermin dari Kotlin — ubah bersamaan dengan FcwRule.kt / DetectionFilter.kt.
Catatan: rekaman v1.21 sudah tersaring (kap/pengendara dibuang sebelum ditulis), jadi berguna terutama untuk
rekaman lama dan untuk mencari pemicu yang masih tersisa (`--list`).

Pakai:
  python -I scripts/fcw_replay.py <folder berisi events/ atau sessions/> [--list] [--vehicle-width 1.6]
"""
import argparse
import json
import os
import sys

# --- cermin FcwRule.kt ---
FCW_MIN_SPEED_KMH = 15.0
TTC_WARN_S = 2.7
TTC_CRITICAL_S = 1.5
CRITICAL_DIST_M = 2.5
IMMEDIATE_DIST_M = 1.5
IMMEDIATE_CONF = 0.5
MIN_CONF = 0.4
CORRIDOR_MARGIN_M = 0.3
MAX_EXCESS_CLOSING_KMH = 15.0
HOLD_S = 0.25
# --- cermin DetectionFilter.kt ---
HOOD_MIN_BOTTOM, HOOD_MIN_WIDTH, HOOD_MAX_CENTER_OFF = 0.90, 0.5, 0.2
RIDER_EXPAND = 0.10


def is_hood(b):
    return b[3] > HOOD_MIN_BOTTOM and b[2] - b[0] > HOOD_MIN_WIDTH and abs((b[0] + b[2]) / 2 - 0.5) < HOOD_MAX_CENTER_OFF


def is_rider(p, v):
    ex = (v[2] - v[0]) * RIDER_EXPAND
    cx = (p[0] + p[2]) / 2
    h = v[3] - v[1]
    return v[0] - ex <= cx <= v[2] + ex and v[1] <= p[3] <= v[3] + h * RIDER_EXPAND and p[1] <= v[3]


def is_vehicle(c):
    return c in (1, 2, 3, 4)


def raw_new(frame, half):
    """Level mentah aturan baru (sebelum penahanan) + apakah 'langsung'."""
    v = frame.get("v", 0)
    if v < FCW_MIN_SPEED_KMH:
        return 0, False, None
    objs = frame.get("obj", [])
    wheels = [o["b"] for o in objs if o["c"] in (4, 5)]
    lv, imm, cause = 0, False, None
    for o in objs:
        b = o["b"]
        if is_hood(b):
            continue
        if o["c"] == 0 and any(is_rider(b, w) for w in wheels):
            continue
        if abs(o["x"]) > half or o["p"] < MIN_CONF:
            continue
        if not is_vehicle(o["c"]) and o["c"] != 0:
            continue
        d, closing = o["d"], -o["rv"]
        l = 0
        if d < CRITICAL_DIST_M:
            l = 2
            if d < IMMEDIATE_DIST_M and o["p"] >= IMMEDIATE_CONF:
                imm = True
        elif 1.8 < closing <= v + MAX_EXCESS_CLOSING_KMH:
            ttc = d / (closing / 3.6)
            l = 2 if ttc < TTC_CRITICAL_S else 1 if ttc < TTC_WARN_S else 0
        if l > lv:
            lv, cause = l, o
    return lv, imm, cause


def raw_old(frame):
    v = frame.get("v", 0)
    if v < 15:
        return 0
    lv = 0
    for o in frame.get("obj", []):
        if abs(o["x"]) > 1.75 or not (is_vehicle(o["c"]) or o["c"] == 0):
            continue
        closing = -o["rv"] / 3.6
        if o["d"] < 4:
            return 2
        if closing > 0.5:
            t = o["d"] / closing
            lv = 2 if t < 1.5 else max(lv, 1 if t < 2.7 else 0)
    return lv


def load(root):
    frames = {}
    for sub in ("events", "sessions", "."):
        base = os.path.join(root, sub)
        if not os.path.isdir(base):
            continue
        for d in sorted(os.listdir(base)):
            p = os.path.join(base, d, "results.jsonl")
            if not os.path.isfile(p):
                continue
            with open(p, encoding="utf-8") as fh:
                for i, line in enumerate(fh):
                    if line.strip():
                        f = json.loads(line)
                        frames.setdefault(f["t"], (d, i, f))
    return [frames[k] for k in sorted(frames)]


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("root")
    ap.add_argument("--list", action="store_true", help="cetak tiap pemicu aturan baru")
    ap.add_argument("--vehicle-width", type=float, default=1.6)
    a = ap.parse_args()
    rows = load(a.root)
    if not rows:
        sys.exit("tidak ada results.jsonl di " + a.root)
    half = min(max(a.vehicle_width, 1.2), 2.6) / 2 + CORRIDOR_MARGIN_M
    old_rises = new_rises = old_crit = new_crit = 0
    po = pn = 0
    since = None
    for d, i, f in rows:
        lo = raw_old(f)
        if lo == 2:
            old_crit += 1
            if po < 2:
                old_rises += 1
        po = lo
        lv, imm, cause = raw_new(f, half)
        t = f["t"] / 1000.0
        if lv == 2:
            since = t if since is None else since
            ln = 2 if imm or t - since >= HOLD_S else 1
        else:
            since = None
            ln = lv
        if ln == 2:
            new_crit += 1
            if pn < 2:
                new_rises += 1
                if a.list and cause is not None:
                    print(f"{d} #{i} v={f.get('v', 0):.1f} {cause['n']} p={cause['p']:.2f} d={cause['d']:.1f} "
                          f"rv={cause['rv']:.1f} x={cause['x']:.2f}")
        pn = ln
    n = len(rows)
    print(f"frame unik      : {n}")
    print(f"aturan lama v1.20: naik kritis {old_rises:4d}, frame kritis {old_crit} ({100 * old_crit / n:.1f}%)")
    print(f"aturan baru v1.21: naik kritis {new_rises:4d}, frame kritis {new_crit} ({100 * new_crit / n:.1f}%)")


if __name__ == "__main__":
    main()
