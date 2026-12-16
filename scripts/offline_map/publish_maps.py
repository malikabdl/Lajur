"""Publish offline road maps (.ljmap) for in-app download (v1.22).

Builds catalog.json from the .ljmap headers and uploads both to the GitHub Release with the fixed
tag ``maps`` of the public repo. The app reads only
https://github.com/<repo>/releases/download/maps/catalog.json and then <file>.ljmap from the same release
(``map/MapCatalog.kt``; keep the schema in step).

Usage (stdlib only, plus the ``gh`` CLI logged in with write access):
    python -I scripts/offline_map/publish_maps.py --dry-run java:Java:"Pulau Jawa":D:/data/jawa.ljmap
    python -I scripts/offline_map/publish_maps.py java:Java:"Pulau Jawa":D:/data/jawa.ljmap

Each region is ``id:English name:Indonesian name:path`` (a Windows drive letter in the path is fine).
Regions already in the release catalog but not given on the command line are kept.
Data (c) OpenStreetMap contributors, ODbL 1.0.
"""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import struct
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request

REPO = "malikabdl/Lajur"
TAG = "maps"
MAGIC = b"LJMAP1\n\0"
FILE_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,40}\.ljmap$")
MAX_BYTES = 2_100_000_000
NOTES = (
    "Offline road maps for Lajur (Settings > Map & navigation > Offline road map).\n\n"
    "Each `.ljmap` holds OpenStreetMap road data cut into 0.01 degree cells, built with "
    "`scripts/offline_map/OfflineMapBuilder.java` from a Geofabrik extract. `catalog.json` lists size, "
    "SHA-256 and data date; the app checks the SHA-256 before using a file.\n\n"
    "Map data (c) OpenStreetMap contributors, available under the Open Database License (ODbL) 1.0: "
    "https://www.openstreetmap.org/copyright\n"
)


def read_header(path: str) -> int:
    with open(path, "rb") as f:
        head = f.read(16)
    if len(head) < 16 or head[:8] != MAGIC:
        raise SystemExit(f"{path}: not an .ljmap file")
    return struct.unpack(">q", head[8:16])[0]


def sha256(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def parse_region(arg: str) -> dict:
    parts = arg.split(":", 3)
    if len(parts) != 4:
        raise SystemExit(f"bad region '{arg}': want id:English:Indonesian:path")
    rid, name_en, name_id, path = parts
    name = os.path.basename(path)
    if not FILE_RE.match(name):
        raise SystemExit(f"{name}: file name must match {FILE_RE.pattern}")
    size = os.path.getsize(path)
    if not 0 < size <= MAX_BYTES:
        raise SystemExit(f"{name}: size {size} outside 1..{MAX_BYTES} (GitHub asset limit 2 GB)")
    snap_ms = read_header(path)
    snapshot = dt.datetime.fromtimestamp(snap_ms / 1000, tz=dt.timezone.utc).strftime("%Y-%m-%d")
    print(f"{name}: {size / 1e6:.1f} MB, data {snapshot}, hashing...", flush=True)
    return {"id": rid, "name_en": name_en, "name_id": name_id, "file": name, "bytes": size,
            "sha256": sha256(path), "snapshot": snapshot, "_path": path}


GEOFABRIK_RE = re.compile(r"^[a-z0-9-]+(?:/[a-z0-9-]+){0,3}$")
ID_RE = re.compile(r"^[a-z0-9][a-z0-9-]{0,40}$")


def plan(path: str, only: str = "") -> list[dict]:
    """Validate regions.json (the list the workflow builds) and return the GitHub Actions matrix entries."""
    with open(path, encoding="utf-8") as f:
        regions = json.load(f)
    if not isinstance(regions, list) or not regions:
        raise SystemExit(f"{path}: want a non-empty JSON list")
    out, ids, files = [], set(), set()
    for i, r in enumerate(regions):
        where = f"{path} entry {i + 1}"
        if not isinstance(r, dict) or set(r) != {"geofabrik", "id", "file", "name_en", "name_id"}:
            raise SystemExit(f"{where}: want exactly geofabrik, id, file, name_en, name_id")
        if not GEOFABRIK_RE.match(r["geofabrik"]):
            raise SystemExit(f"{where}: geofabrik path like 'asia/malaysia-singapore-brunei'")
        if not ID_RE.match(r["id"]) or not FILE_RE.match(r["file"]):
            raise SystemExit(f"{where}: bad id or file name (file must match {FILE_RE.pattern})")
        for k in ("name_en", "name_id"):
            if not (0 < len(r[k]) <= 60) or ":" in r[k] or r[k].strip() != r[k]:
                raise SystemExit(f"{where}: {k} must be 1..60 characters without ':'")
        if r["id"] in ids or r["file"] in files:
            raise SystemExit(f"{where}: duplicate id or file")
        ids.add(r["id"])
        files.add(r["file"])
        if not only or r["id"] == only:
            out.append(r)
    if only and not out:
        raise SystemExit(f"no region with id '{only}' in {path}")
    return out


def gh(*args: str, check: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(["gh", *args], check=check, text=True, capture_output=True)


def current_catalog() -> list[dict]:
    """Regions in the published catalog; [] only when there is no catalog yet (HTTP 404).

    Any other failure stops the publish: treating it as "empty" would write a catalog without the regions not given
    on the command line (they would vanish from the app) and skip the --only-if-newer / --min-size-ratio guards.
    """
    url = f"https://github.com/{REPO}/releases/download/{TAG}/catalog.json"
    last = None
    for attempt in range(3):
        try:
            with urllib.request.urlopen(url, timeout=30) as r:
                data = json.loads(r.read().decode("utf-8"))
            if not isinstance(data, dict) or data.get("version") != 1 or not isinstance(data.get("regions"), list):
                raise SystemExit("published catalog.json has an unknown format; not publishing")
            return list(data["regions"])
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return []
            last = e
        except (urllib.error.URLError, TimeoutError, OSError, ValueError) as e:
            last = e
        time.sleep(5 * (attempt + 1))
    raise SystemExit(f"could not read the published catalog.json ({last}); not publishing")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("regions", nargs="*", help="id:English name:Indonesian name:path/to/file.ljmap")
    ap.add_argument("--plan", metavar="REGIONS_JSON",
                    help="validate regions.json and print the build matrix as JSON (used by the workflow), then exit")
    ap.add_argument("--only", default="", help="with --plan: only the region with this id")
    ap.add_argument("--dry-run", action="store_true", help="print catalog.json, upload nothing")
    ap.add_argument("--only-if-newer", action="store_true",
                    help="skip a region whose data date is not newer than the one in the release catalog")
    ap.add_argument("--min-size-ratio", type=float, default=0.0,
                    help="refuse a region smaller than this fraction of the published file (e.g. 0.85: a broken "
                         "or truncated extract must not replace a good map)")
    a = ap.parse_args()
    if a.plan:
        print(json.dumps(plan(a.plan, a.only.strip()), ensure_ascii=False, separators=(",", ":")))
        return
    if not a.regions:
        ap.error("give at least one region, or --plan")

    old = current_catalog()
    by_file = {r.get("file"): r for r in old}
    new = []
    refused = []
    for r in (parse_region(x) for x in a.regions):
        prev = by_file.get(r["file"])
        if prev and a.only_if_newer and str(prev.get("snapshot", "")) >= r["snapshot"]:
            print(f"{r['file']}: published data {prev.get('snapshot')} is not older than {r['snapshot']}, skipped")
            continue
        if prev and a.min_size_ratio > 0 and r["bytes"] < a.min_size_ratio * int(prev.get("bytes", 0)):
            # one bad region must not hold back the others; the run still fails at the end
            print(f"::error::{r['file']}: {r['bytes']} bytes is below {a.min_size_ratio} x published "
                  f"{prev.get('bytes')} bytes; not published")
            refused.append(r["file"])
            continue
        new.append(r)
    if not new:
        print("nothing to publish")
        if refused:
            raise SystemExit(1)
        return
    files = {r["file"] for r in new}
    kept = [r for r in old if r.get("file") not in files]
    text = catalog_text(kept + new)
    print(text)
    if a.dry_run:
        return

    if gh("release", "view", TAG, "-R", REPO, check=False).returncode != 0:
        gh("release", "create", TAG, "-R", REPO, "--title", "Offline road maps", "--notes", NOTES, "--latest=false")
        print(f"created release {TAG}")
    with tempfile.TemporaryDirectory() as tmp:
        cat_path = os.path.join(tmp, "catalog.json")

        def upload_catalog(body: str) -> None:
            with open(cat_path, "w", encoding="utf-8", newline="\n") as f:
                f.write(body)
            gh("release", "upload", TAG, cat_path, "-R", REPO, "--clobber")

        # A file being replaced keeps its name: while it uploads, the old catalog would announce the old size and
        # SHA-256 for the new bytes (a download in that window fails its check). First publish a catalog without
        # the regions being replaced, so the app does not offer them until their new file is up.
        replaced = sorted(f for f in files if f in by_file)
        if replaced:
            upload_catalog(catalog_text(kept))
            print(f"interim catalog without {', '.join(replaced)}")
        # maps first, catalog last: the app never sees a catalog entry whose file is not there yet
        uploaded = []
        try:
            for r in new:
                print(f"uploading {r['file']} ...", flush=True)
                gh("release", "upload", TAG, r["_path"], "-R", REPO, "--clobber")
                uploaded.append(r)
        except subprocess.CalledProcessError as e:
            # list what is really there: the kept regions and the maps that did upload (a failed upload may have
            # removed the old asset already, so its old entry must not come back)
            upload_catalog(catalog_text(kept + uploaded))
            raise SystemExit(f"upload failed ({(e.stderr or '').strip()[:300]}); catalog lists "
                             f"{len(kept) + len(uploaded)} regions")
        upload_catalog(text)
    print("done:", ", ".join(sorted(files)))
    if refused:
        raise SystemExit(f"not published: {', '.join(refused)}")


def catalog_text(regions: list[dict]) -> str:
    catalog = {"version": 1, "regions": [{k: v for k, v in r.items() if not k.startswith("_")} for r in regions]}
    return json.dumps(catalog, indent=2, ensure_ascii=False) + "\n"


if __name__ == "__main__":
    sys.exit(main())
