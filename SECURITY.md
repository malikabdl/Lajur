# Security policy

## Reporting a vulnerability

Please report security issues **privately** through GitHub's
[private vulnerability reporting](https://docs.github.com/en/code-security/security-advisories/guidance-on-reporting-and-writing-information-about-vulnerabilities/privately-reporting-a-security-vulnerability):
open the repository's **Security** tab and choose **Report a vulnerability**.

Do not open a public issue, discussion or pull request for a vulnerability.

Useful details:

- app version (Android Settings → Apps → Lajur, or `versionName` in `app/build.gradle.kts`);
- head unit / Android version;
- what an attacker can do, and the steps to reproduce it.

This is a hobby project maintained in spare time. Expect an acknowledgement
within about a week; fixes are released as soon as practical.

## Never share credentials

- **Never** attach or paste `license.properties`, the contents of
  `filesDir/adas/` (`imei`, `SecretKey`, `Uuid`), your device code, API keys,
  or any other credential in an issue, report, log or screenshot.
- Before sharing `adb logcat` output, remove device identifiers, license
  values and precise GPS coordinates.
- If you have already published a credential by mistake, delete it and treat
  it as compromised.

## Scope

In scope: the Lajur source code in this repository and the APKs built from it.

Out of scope: the proprietary F-Vision / adasplus libraries (see
[THIRD_PARTY.md](THIRD_PARTY.md)), the head unit firmware, and third-party
online services (OpenStreetMap, OSRM, Nominatim, Open-Meteo). Report those to
their owners.

Lajur is a driver-assistance **aid**, not a safety system. A wrong warning or
a missed warning is a bug, but the driver stays responsible for the vehicle.
