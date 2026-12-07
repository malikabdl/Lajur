#!/usr/bin/env python3
"""
Build the "Supported devices" table from devices/*/device.json into README.md, README.id.md and
devices/README.md (between <!-- devices:start --> and <!-- devices:end -->).

    python -I scripts/gen_device_table.py           # rewrite the tables
    python -I scripts/gen_device_table.py --check   # exit 1 if a table is stale or a device.json is invalid (CI)
"""
import argparse
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEVICES = os.path.join(ROOT, "devices")
START, END = "<!-- devices:start -->", "<!-- devices:end -->"
REQUIRED = ("name", "soc", "android", "abi", "display", "dashcam", "tier", "status", "lajur_version", "tested", "notes")
STATUSES = ("works", "partial", "demo-only", "broken")
SLUG = re.compile(r"^[a-z0-9]+(?:-[a-z0-9]+)*$")
DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
# Words that would mean someone pasted an identifier into a public file.
FORBIDDEN = re.compile(r"(imei|serial|secretkey|devicecode|uuid|ssid|password)", re.I)

LABELS = {
    "en": {"head": "| Head unit | Android · SoC | Dashcam | Tier | Status | Tested |",
           "tier": {0: "0 · try it", 1: "1 · camera", 2: "2 · full"},
           "status": {"works": "✅ works", "partial": "🟡 partial", "demo-only": "⚪ DEMO only", "broken": "❌ broken"}},
    "id": {"head": "| Head unit | Android · SoC | Dashcam | Tingkat | Status | Diuji |",
           "tier": {0: "0 · coba", 1: "1 · kamera", 2: "2 · penuh"},
           "status": {"works": "✅ jalan", "partial": "🟡 sebagian", "demo-only": "⚪ DEMO saja", "broken": "❌ rusak"}},
}
TARGETS = (("README.md", "en", "devices/"), ("README.id.md", "id", "devices/"), ("devices/README.md", "en", ""))


def load_devices(root: str = DEVICES):
    """→ (list of (slug, dict) sorted by name, list of problems)."""
    devices, problems = [], []
    if not os.path.isdir(root):
        return devices, ["devices/ folder missing"]
    for slug in sorted(os.listdir(root)):
        path = os.path.join(root, slug, "device.json")
        if not os.path.isfile(path):
            continue
        where = f"devices/{slug}/device.json"
        if not SLUG.match(slug):
            problems.append(f"{where}: folder name must be lowercase-with-dashes")
        try:
            with open(path, encoding="utf-8") as fh:
                d = json.load(fh)
        except (OSError, ValueError) as e:
            problems.append(f"{where}: {e}")
            continue
        problems += validate(where, d)
        devices.append((slug, d))
    devices.sort(key=lambda sd: str(sd[1].get("name", "")).lower())
    return devices, problems


def validate(where: str, d: dict) -> list:
    p = [f"{where}: missing '{k}'" for k in REQUIRED if k not in d]
    p += [f"{where}: unknown field '{k}'" for k in d if k not in REQUIRED]
    if d.get("tier") not in (0, 1, 2):
        p.append(f"{where}: tier must be 0, 1 or 2")
    if d.get("status") not in STATUSES:
        p.append(f"{where}: status must be one of {', '.join(STATUSES)}")
    if "tested" in d and not DATE.match(str(d["tested"])):
        p.append(f"{where}: tested must be YYYY-MM-DD")
    for k, v in d.items():
        if not isinstance(v, (str, int)) or isinstance(v, bool):
            p.append(f"{where}: '{k}' must be text or a number")
        elif isinstance(v, str) and ("|" in v or "\n" in v):
            p.append(f"{where}: '{k}' must not contain '|' or line breaks")
        elif isinstance(v, str) and FORBIDDEN.search(v):
            p.append(f"{where}: '{k}' looks like it contains an identifier or credential")
    return p


def table(devices, lang: str, prefix: str) -> str:
    L = LABELS[lang]
    rows = [L["head"], "|---|---|---|---|---|---|"]
    for slug, d in devices:
        rows.append(f"| [{d['name']}]({prefix}{slug}/) | {d['android']} · {d['soc']} | {d['dashcam']} | "
                    f"{L['tier'].get(d['tier'], d['tier'])} | {L['status'].get(d['status'], d['status'])} | "
                    f"{d['lajur_version']} · {d['tested']} |")
    return "\n".join(rows)


def splice(text: str, body: str) -> str:
    i, j = text.find(START), text.find(END)
    if i < 0 or j < i:
        raise ValueError("markers missing")
    return text[:i + len(START)] + "\n" + body + "\n" + text[j:]


def main() -> int:
    ap = argparse.ArgumentParser(description="Generate the supported-devices tables")
    ap.add_argument("--check", action="store_true", help="only verify; exit 1 when stale or invalid")
    a = ap.parse_args()

    devices, problems = load_devices()
    stale = []
    for rel, lang, prefix in TARGETS:
        path = os.path.join(ROOT, rel)
        with open(path, encoding="utf-8") as fh:
            old = fh.read()
        try:
            new = splice(old, table(devices, lang, prefix))
        except ValueError:
            problems.append(f"{rel}: {START} / {END} markers missing")
            continue
        if new != old:
            stale.append(rel)
            if not a.check:
                with open(path, "w", encoding="utf-8", newline="\n") as fh:
                    fh.write(new)
    for p in problems:
        print(f"! {p}")
    if a.check and stale:
        print("Stale device tables in: " + ", ".join(stale) + " — run python -I scripts/gen_device_table.py")
    if problems or (a.check and stale):
        return 1
    print(f"{len(devices)} device(s); " + (f"updated {', '.join(stale)}" if stale and not a.check else "tables up to date"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
