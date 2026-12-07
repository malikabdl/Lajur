"""Tests for scripts/license_from_device.py with a fake adb: python -I scripts/test_license_from_device.py
All values below are made up."""
import contextlib
import io
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import license_from_device as lic  # noqa: E402

DEV, KEY, UUID = "TESTDEV0001", "AbCdEf123456,1700000000", "TESTUUID42"
LOG = (f"I/ActivityManager( 512): imei=999999999999999 phone stuff\n"
       f"D/AdasOSS ( 2210): upload imei={DEV}&uuid={UUID}&ver=3\n"
       f"D/AdasUtils( 2210): get local secretKey is : {KEY}\n"
       f"I/AdasUtils( 2210): verifyResult = 1\n")


class FakeAdb:
    def __init__(self, logs, installed=True):
        self.logs, self.installed_ = list(logs), installed
        self.actions = []

    def log(self):
        return self.logs.pop(0) if len(self.logs) > 1 else self.logs[0]

    def installed(self, pkg):
        return self.installed_

    def launch(self, pkg):
        self.actions.append(("launch", pkg))

    def stop(self, pkg):
        self.actions.append(("stop", pkg))


class LicenseTests(unittest.TestCase):
    def test_parse_takes_adas_lines_only(self):
        vals = lic.parse_log(LOG)
        self.assertEqual(vals, {"deviceCode": DEV, "secretKey": KEY, "uuid": UUID})   # phone IMEI line ignored
        self.assertTrue(lic.complete(vals))

    def test_secret_key_needs_comma(self):
        vals = lic.parse_log(LOG.replace(KEY, "AbCdEf123456"))
        self.assertFalse(lic.complete(vals))

    def test_existing_log_needs_no_launch(self):
        adb = FakeAdb([LOG])
        vals, launched = lic.collect(adb, launch=True, timeout=10, sleep=lambda s: None)
        self.assertTrue(lic.complete(vals))
        self.assertFalse(launched)
        self.assertEqual(adb.actions, [])

    def test_without_launch_nothing_changes_on_device(self):
        adb = FakeAdb(["D/AdasOSS: nothing yet\n", LOG])
        vals, launched = lic.collect(adb, launch=False, timeout=10, sleep=lambda s: None)
        self.assertFalse(lic.complete(vals))
        self.assertEqual(adb.actions, [])

    def test_launch_polls_then_stops_fvision(self):
        adb = FakeAdb(["", "D/AdasOSS: starting\n", LOG])
        vals, launched = lic.collect(adb, launch=True, timeout=30, sleep=lambda s: None)
        self.assertTrue(lic.complete(vals) and launched)
        self.assertEqual(adb.actions, [("launch", lic.FVISION_PKG), ("stop", lic.FVISION_PKG)])

    def test_launch_timeout_still_stops_fvision(self):
        adb = FakeAdb([""])
        vals, launched = lic.collect(adb, launch=True, timeout=9, poll=3, sleep=lambda s: None)
        self.assertFalse(lic.complete(vals))
        self.assertEqual(adb.actions[-1], ("stop", lic.FVISION_PKG))

    def test_launch_uses_named_package(self):
        adb = FakeAdb(["", LOG])
        vals, launched = lic.collect(adb, launch=True, timeout=9, sleep=lambda s: None, package="com.vendor.carview")
        self.assertTrue(launched)
        self.assertEqual(adb.actions, [("launch", "com.vendor.carview"), ("stop", "com.vendor.carview")])

    def test_not_installed_no_launch(self):
        adb = FakeAdb([""], installed=False)
        vals, launched = lic.collect(adb, launch=True, timeout=9, sleep=lambda s: None)
        self.assertFalse(launched)
        self.assertEqual(adb.actions, [])

    def test_mask_never_reveals_value(self):
        for v in (DEV, KEY, UUID):
            m = lic.mask(v)
            self.assertNotIn(v, m)
            self.assertNotIn(v[2:-2], m)

    def test_render_and_existing_complete(self):
        text = lic.render(lic.parse_log(LOG))
        self.assertIn(f"adas.secretKey={KEY}\n", text)
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "license.properties")
            lic.write_atomic(p, text)
            self.assertTrue(lic.existing_complete(p))
            lic.write_atomic(p, "adas.deviceCode=\nadas.secretKey=\nadas.uuid=\n")
            self.assertFalse(lic.existing_complete(p))

    def test_main_output_never_contains_values(self):
        with tempfile.TemporaryDirectory() as d:
            target = os.path.join(d, "license.properties")
            old_target, old_adb, old_argv = lic.TARGET, lic.Adb, sys.argv
            lic.TARGET, lic.Adb, sys.argv = target, lambda serial=None: FakeAdb([LOG]), ["x"]
            try:
                buf = io.StringIO()
                with contextlib.redirect_stdout(buf):
                    rc = lic.main()
                out = buf.getvalue()
                self.assertEqual(rc, 0)
                for v in (DEV, KEY, UUID, "AbCdEf123456"):
                    self.assertNotIn(v, out)
                with open(target, encoding="utf-8") as fh:
                    self.assertIn(f"adas.uuid={UUID}", fh.read())
                with contextlib.redirect_stdout(io.StringIO()):
                    self.assertEqual(lic.main(), 3)        # refuses to overwrite without --force
            finally:
                lic.TARGET, lic.Adb, sys.argv = old_target, old_adb, old_argv


if __name__ == "__main__":
    unittest.main()
