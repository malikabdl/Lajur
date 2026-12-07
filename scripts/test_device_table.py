"""Tests for scripts/gen_device_table.py: python -I scripts/test_device_table.py"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_device_table as g  # noqa: E402

GOOD = {"name": "Brand X10", "soc": "SoC 1", "android": "11", "abi": "armeabi-v7a", "display": "1280x720 @ 160 dpi",
        "dashcam": "none", "tier": 0, "status": "demo-only", "lajur_version": "1.7.0", "tested": "2026-12-07",
        "notes": "DEMO runs."}


class DeviceTableTests(unittest.TestCase):
    def test_repo_devices_are_valid(self):
        devices, problems = g.load_devices()
        self.assertEqual(problems, [])
        self.assertIn("topway-ts10s", [slug for slug, _ in devices])

    def test_validate_catches_mistakes(self):
        self.assertEqual(g.validate("x", GOOD), [])
        self.assertTrue(g.validate("x", dict(GOOD, tier=3)))
        self.assertTrue(g.validate("x", dict(GOOD, status="ok")))
        self.assertTrue(g.validate("x", dict(GOOD, tested="7 Dec")))
        self.assertTrue(g.validate("x", dict(GOOD, notes="a | b")))
        self.assertTrue(g.validate("x", dict(GOOD, notes="IMEI 3554…")))
        self.assertTrue(g.validate("x", dict(GOOD, extra="y")))
        bad = dict(GOOD)
        del bad["soc"]
        self.assertTrue(g.validate("x", bad))

    def test_table_and_splice(self):
        rows = g.table([("brand-x10", GOOD)], "en", "devices/")
        self.assertIn("| [Brand X10](devices/brand-x10/) | 11 · SoC 1 | none | 0 · try it | ⚪ DEMO only |", rows)
        self.assertIn("2 · penuh", g.table([("a", dict(GOOD, tier=2))], "id", ""))
        doc = f"top\n{g.START}\nold\n{g.END}\nbottom\n"
        once = g.splice(doc, rows)
        self.assertEqual(g.splice(once, rows), once)
        self.assertTrue(once.startswith("top\n") and once.endswith(f"{g.END}\nbottom\n"))
        with self.assertRaises(ValueError):
            g.splice("no markers", rows)

    def test_readme_tables_are_current(self):
        devices, _ = g.load_devices()
        for rel, lang, prefix in g.TARGETS:
            with open(os.path.join(g.ROOT, rel), encoding="utf-8") as fh:
                text = fh.read()
            self.assertEqual(g.splice(text, g.table(devices, lang, prefix)), text,
                             f"{rel} is stale: run python -I scripts/gen_device_table.py")


if __name__ == "__main__":
    unittest.main()
