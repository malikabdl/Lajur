"""Tests for scripts/probe.py against a fake adb: python -I scripts/test_probe.py"""
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import probe  # noqa: E402

TS10S_PROPS = {
    "ro.product.manufacturer": "alps", "ro.product.brand": "alps", "ro.product.model": "TS10",
    "ro.product.device": "ums512_1h10", "ro.board.platform": "ums512", "ro.hardware": "ums512_1h10",
    "ro.build.version.release": "12", "ro.build.version.sdk": "31",
    "ro.product.cpu.abilist": "armeabi-v7a,armeabi",
}
FVISION_USB = ("DEV|1d6b|0002|Linux|EHCI Host Controller\n"
               "DEV|1902|3241|Huiying|USB Camera\n"
               "IF|1-1:1.0|0e\nIF|1-1:1.1|0e\nIF|1-1:1.2|01\n")


class FakeAdb:
    def __init__(self, props, usb="", packages=(), running=(), lajur=None, wm_size="Physical size: 2000x1200",
                 wm_density="Physical density: 240", foreground="com.dofun.variety"):
        self.props, self.usb, self.packages = props, usb, list(packages)
        self.running, self.lajur = set(running), lajur
        self.wm_size, self.wm_density = wm_size, wm_density
        self.foreground = foreground
        self.calls = []

    def shell(self, script):
        self.calls.append(script)
        if "getprop" in script:
            return "".join(f"{k}={self.props.get(k, '')}\n" for k in probe.PROPS)
        if script.startswith("for d in /sys/bus/usb"):
            return self.usb
        if script == "pm list packages":
            return "".join(f"package:{p}\n" for p in self.packages)
        if script.startswith("pidof "):
            pkg = script.split()[1]
            return "1234\n" if pkg in self.running else ""
        if script.startswith("dumpsys package"):
            return f"    versionName={self.lajur}\n" if self.lajur else ""
        if script.startswith("dumpsys activity activities"):
            return (f"    topResumedActivity=ActivityRecord{{1a2b u0 {self.foreground}/.MainActivity t12}}\n"
                    f"    mResumedActivity: ActivityRecord{{1a2b u0 {self.foreground}/.MainActivity t12}}\n")
        if script.startswith("cmd package resolve-activity"):
            return "com.dofun.variety/.MainActivity\n"
        if script == "wm size":
            return self.wm_size + "\n"
        if script == "wm density":
            return self.wm_density + "\n"
        raise AssertionError("unexpected adb shell: " + script)


HOST_FULL = {"vendor_files": {"libAdasLib.so": True}, "vendor_complete": True, "license_properties": True,
             "yolo_models": ["yolov8n_int8_416.tflite"]}
HOST_EMPTY = {"vendor_files": {"libAdasLib.so": False}, "vendor_complete": False, "license_properties": False,
              "yolo_models": []}


class ProbeTests(unittest.TestCase):
    def test_ts10s_with_fvision_is_tier_2(self):
        adb = FakeAdb(TS10S_PROPS, FVISION_USB, ["com.fvision.camera", "com.android.settings"],
                      running=["com.fvision.camera"])
        dev = probe.device_report(adb)
        self.assertEqual(dev["display"], "2000x1200")
        self.assertEqual(dev["usb_devices"], [{"vid": "1902", "pid": "3241", "manufacturer": "Huiying",
                                               "product": "USB Camera"}])   # root hub dropped
        self.assertEqual(dev["usb_video_interfaces"], 2)
        self.assertEqual(dev["dashcam_apps_running"], ["com.fvision.camera"])
        self.assertEqual(dev["home_app"], "com.dofun.variety")
        v = probe.decide(dev, HOST_EMPTY)
        self.assertEqual(v["tier"], 2)
        joined = " ".join(v["next_steps"])
        self.assertIn("--from-device", joined)
        self.assertIn("license_from_device.py", joined)
        self.assertIn("export_yolo", joined)
        self.assertTrue(any("ask the owner" in n for n in v["notes"]))

    def test_tier_2_ready_host_needs_only_build(self):
        dev = probe.device_report(FakeAdb(TS10S_PROPS, FVISION_USB, ["com.fvision.camera", probe.APP_ID],
                                        lajur="1.7.0-ui"))
        v = probe.decide(dev, HOST_FULL)
        self.assertEqual(v["tier"], 2)
        self.assertEqual(len(v["next_steps"]), 1)
        self.assertTrue(any("1.7.0-ui" in n for n in v["notes"]))

    def test_owner_named_other_app_is_a_candidate(self):
        usb = "DEV|0c45|6366|Sonix|USB 2.0 Camera\nIF|1-1:1.0|0e\n"
        dev = probe.device_report(FakeAdb(TS10S_PROPS, usb, ["com.vendor.carview"], foreground="com.vendor.carview"),
                                  app="com.vendor.carview")
        self.assertEqual(dev["foreground_app"], "com.vendor.carview")
        self.assertIn({"package": "com.vendor.carview", "known_as": "named by owner"}, dev["dashcam_apps"])
        v = probe.decide(dev, HOST_EMPTY)
        self.assertEqual(v["tier"], 0)
        self.assertTrue(any("--package com.vendor.carview --dry-run" in s for s in v["next_steps"]))
        self.assertTrue(any("not F-Vision" in n for n in v["notes"]))

    def test_named_app_not_installed_is_reported(self):
        dev = probe.device_report(FakeAdb(TS10S_PROPS, "", ["com.fvision.camera"]), app="com.typo.app")
        v = probe.decide(dev, HOST_EMPTY)
        self.assertTrue(any("not installed" in n for n in v["notes"]))
        self.assertEqual(v["tier"], 2)          # F-Vision is still there

    def test_tier_2_steps_pass_the_package(self):
        dev = probe.device_report(FakeAdb(TS10S_PROPS, FVISION_USB, ["com.fvision.camera"]), app="com.fvision.camera")
        joined = " ".join(probe.decide(dev, HOST_EMPTY)["next_steps"])
        self.assertIn("setup_vendor.py --from-device --package com.fvision.camera", joined)
        self.assertIn("license_from_device.py --package com.fvision.camera", joined)

    def test_unknown_which_app_asks_owner(self):
        dev = probe.device_report(FakeAdb(TS10S_PROPS, "", ["com.example.dvr", "com.other.recorder"]))
        v = probe.decide(dev, HOST_FULL)
        self.assertTrue(any("Ask the owner which one" in n for n in v["notes"]))

    def test_parse_foreground(self):
        self.assertEqual(probe.parse_foreground("  mResumedActivity: ActivityRecord{9 u0 com.a.b/.X t3}"), "com.a.b")
        self.assertEqual(probe.parse_foreground("nothing"), "")

    def test_other_uvc_camera_is_tier_0_with_roadmap_note(self):
        usb = "DEV|0c45|6366|Sonix|USB 2.0 Camera\nIF|1-1:1.0|0e\n"
        dev = probe.device_report(FakeAdb(TS10S_PROPS, usb, ["com.example.dvr"]))
        v = probe.decide(dev, HOST_FULL)
        self.assertEqual(v["tier"], 0)
        self.assertTrue(any("roadmap" in n for n in v["notes"]))
        self.assertEqual(dev["dashcam_apps"], [{"package": "com.example.dvr", "known_as": ""}])

    def test_fvision_app_without_camera_still_tier_2(self):
        dev = probe.device_report(FakeAdb(TS10S_PROPS, "", ["com.fvision.camera"]))
        v = probe.decide(dev, HOST_FULL)
        self.assertEqual(v["tier"], 2)
        self.assertTrue(any("no F-Vision dashcam on USB" in n for n in v["notes"]))

    def test_64bit_only_device_is_not_supported(self):
        props = dict(TS10S_PROPS, **{"ro.product.cpu.abilist": "arm64-v8a"})
        v = probe.decide(probe.device_report(FakeAdb(props)), HOST_FULL)
        self.assertIsNone(v["tier"])
        self.assertFalse(v["compatible"])

    def test_old_android_is_not_supported(self):
        props = dict(TS10S_PROPS, **{"ro.build.version.sdk": "25", "ro.build.version.release": "7.1"})
        v = probe.decide(probe.device_report(FakeAdb(props)), HOST_FULL)
        self.assertFalse(v["compatible"])
        self.assertTrue(any("minSdk" in n for n in v["notes"]))

    def test_override_display_size_wins(self):
        self.assertEqual(probe.parse_wm("Physical size: 2000x1200\nOverride size: 1920x1080"), "1920x1080")
        self.assertEqual(probe.parse_wm("Physical density: 240"), "240")

    def test_lajur_itself_is_not_a_dashcam_app(self):
        dev = probe.device_report(FakeAdb(TS10S_PROPS, "", [probe.APP_ID, "com.tw.radio"]))
        self.assertEqual(dev["dashcam_apps"], [])

    def test_report_has_no_identifying_fields(self):
        dev = probe.device_report(FakeAdb(TS10S_PROPS, FVISION_USB, ["com.fvision.camera"]))
        text = json.dumps({"device": dev, "verdict": probe.decide(dev, HOST_FULL)}).lower()
        for word in ("serial", "imei", "ssid", "latitude", "android_id", "mac"):
            self.assertNotIn(word, text)
        self.assertFalse(any("serial" in c for c in FakeAdb(TS10S_PROPS).calls))

    def test_host_only_and_text_render(self):
        v = probe.decide(None, HOST_EMPTY)
        self.assertIsNone(v["tier"])
        txt = probe.render_text({"device": None, "host": HOST_EMPTY, "verdict": v})
        self.assertIn("license.properties absent", txt)

    def test_host_report_reads_repo(self):
        h = probe.host_report()
        self.assertEqual(set(h["vendor_files"]), {"libuvccamera-lib.so", "libcrypto.so", "libAdasLib.so",
                                                  "2102136405363718.dat", "210213640546278.dat"})


if __name__ == "__main__":
    unittest.main()
