"""Uji aturan ekspor publik: python -I scripts/test_publish_public.py"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import publish_public as pp  # noqa: E402


class PublishRules(unittest.TestCase):
    def test_vendor_and_private_files_denied(self):
        for p in ("app/src/main/jniLibs/armeabi-v7a/libAdasLib.so", "app/src/main/assets/adas/210213640546278.dat",
                  "datasets/coco8/images/train/a.jpg", "docs/private/vendor_notes.md", "docs/preview/v122_pip_peta.png",
                  "license.properties", "release.jks"):
            self.assertTrue(pp.denied(p), p)
        for p in ("app/src/main/jniLibs/armeabi-v7a/libcustomadas-native.so", "license.properties.example",
                  "docs/preview/v17_ikon.png", "README.md", "app/src/main/assets/shaders/vertex.glsl"):
            self.assertFalse(pp.denied(p), p)

    def test_private_block_removed(self):
        s = "a\n<!-- private-only -->\nrahasia\n<!-- /private-only -->\nb\n"
        self.assertEqual(pp.strip_private(s), "a\nb\n")
        self.assertEqual(pp.strip_private("tanpa blok\n"), "tanpa blok\n")

    def test_scan_finds_secrets(self):
        lic = ["ABCDEF1234567890"]
        self.assertTrue(pp.scan_text("x", "imei = ABCDEF1234567890", lic))
        self.assertTrue(pp.scan_text("x", "token ghp_" + "a" * 36, []))
        self.assertTrue(pp.scan_text("x", "-----BEGIN " + "PRIVATE KEY-----", []))
        self.assertTrue(pp.scan_text("x", "kontak orang" + "@" + "gmail.com", []))
        self.assertTrue(pp.scan_text("x", "server " + ".".join(["8"] * 4), []))

    def test_scan_allows_normal_text(self):
        ok = ("adb -s 192.168.1.10:44867 install", "15508868+malikabdl@users.noreply.github.com",
              "Co-Authored-By: Claude <noreply@anthropic.com>", "versi 1.7.0-ui", "127.0.0.1")
        for s in ok:
            self.assertEqual(pp.scan_text("x", s, []), [], s)


if __name__ == "__main__":
    unittest.main()
