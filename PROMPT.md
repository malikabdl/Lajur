# The prompt

**English** · [Bahasa Indonesia](PROMPT.id.md)

Paste this into a coding agent that can run shell commands (Claude Code, Codex, Gemini CLI, Cursor and others),
opened **in a clone of this repo**, on a computer that can reach the head unit over ADB. Fill in the three
`<…>` lines first.

Before you start:

- **Park the car.** Engine or ACC on so the head unit stays awake, handbrake on. Plug in the dashcam if you have one.
- On the head unit: Settings → About → tap **Build number** 7 times, then in **Developer options** turn on
  USB debugging and, if it is there, Wireless / network debugging. Note the head unit's IP address
  (Settings → Wi-Fi → your network). The head unit and the computer must be on the **same Wi-Fi or hotspot**:
  a head unit on your phone's hotspot cannot see a laptop on home Wi-Fi. Some head units keep developer options
  behind a factory menu. If yours does, open it yourself and change nothing else there.
- On the computer: [Android platform-tools](https://developer.android.com/tools/releases/platform-tools)
  (`adb`), Python 3.9+, Git, and about 10 GB free for the Android build tools.

---

I want to install Lajur, the Android app in this repository, on my car's head unit.
Head unit: `<BRAND AND MODEL>`
Dashcam: `<BRAND AND MODEL, or "none">`
Dashcam app on the head unit: `<NAME AS SHOWN ON THE HEAD UNIT, e.g. "F-Vision", or "don't know">`
The car is parked. Work on the real device step by step, check every step with a screenshot pulled from the
head unit or with its logs, and ask me before anything that depends on my preferences or changes the head unit.
Follow the ground rules below for the whole session, and start with step 0.

## 0. Drill me first

Before you touch anything, interview me so every choice is settled up front.

- **Continuing an earlier session?** If `backup/*/changes.md` exists, read the newest one first, show me its
  checklist and the last step done, and ask whether to continue from there. Do not make a new backup or repeat
  this interview unless I want to. Keep logging in that same `changes.md`, under a heading with today's date.
- **Not in the car yet?** Step 4 (build tools, YOLO model) and building the offline map from step 6 never touch
  the head unit. Offer to do them first, at home, so I am not sitting in the car with ACC on for hours. If I am
  already in the car and a long download is ahead, remind me that hours of ACC drain the battery.
- Ask **one question at a time**, give your recommendation with it, and wait for my answer. Do not move on while an
  answer is unclear; ask again instead of guessing.
- In a hurry? Before the first question, offer me a shortcut: show all your recommended answers at once as the
  checklist below, and let me change any of them before I confirm. Fill in only real recommendations; anything
  that depends on facts about me (where I drive, brands, my computer) gets a "?" and a question, never a guess.
- Cover at least:
  1. Head unit, dashcam and dashcam app as I filled them in above: correct? Car parked, engine or ACC on?
     Is Lajur already installed, and from where (a GitHub Release APK, or built by me on which computer)? That
     decides whether a new build can update it (see step 6).
  2. Connection: is wireless debugging on, and do I have the IP address (and port or pairing code) ready?
  3. Downloads on this computer, yes or no for each: the Android build tools (about 10 GB) and the YOLO model
     (Ultralytics installs PyTorch too, a few GB, plus the YOLOv8n weights; without it there is no object
     detection). If the probe later shows tier 0, there is a shortcut: install the APK from the project's
     [GitHub Releases](https://github.com/malikabdl/Lajur/releases) instead of building (no vendor files are needed
     at tier 0). Tell me its version against this clone's (`versionName` in `app/build.gradle.kts`): the release can
     be older. The release APK has **no YOLO model**, so no object detection: DEMO, replay, 3D view, navigation.
     If I wrote "none" for the dashcam, tier 0 is already certain: offer this shortcut now, before any large
     download.
  4. If the probe in step 2 shows tier 2 (you cannot know yet, so ask it as "if"): may you copy the dashcam app's
     APK to this computer to read the vendor files, and read the license from the device log? If the stock dashcam
     app is running later: stop it for now, or disable it?
  5. Road data for the 3D view and road alerts:
     (a) **offline, Indonesia**: which island groups? Lajur 1.22 or newer (the Release APK v1.22.0 too) downloads
     them itself over the head unit's internet, nothing to build here: Java with Madura (≈ 520 MB, the only one
     road-tested), Sumatra with the Riau Islands, Kalimantan with Bangka Belitung, Sulawesi, Bali and Nusa
     Tenggara, Maluku, Papua. The app shows each size; rebuilt every 3 months. Places near a boundary can sit in
     the "wrong" group (Bali is in Nusa Tenggara, Bangka Belitung in Kalimantan): when I drive across two, take
     both. With an older Lajur, or with no internet on the head unit, build and copy them like (b).
     (b) **offline, outside Indonesia** (or for (a) without the in-app download): which region? Built on this
     computer, and untested. Geofabrik has a page per country or region (Indonesia's island groups at
     `download.geofabrik.de/asia/indonesia.html`). Open the region's page, which shows the boundary on a map, and
     check that the places I drive are inside it instead of guessing. Tell me the download size first.
     (c) **online only**: roads are fetched from Overpass as I drive, which uses mobile data and sends the area
     around the car.
     (a) and (b) can be combined, one `.ljmap` file per region in the same folder; outside them, roads still come
     online. Building (b) for a region the size of Java takes about 11 GB of free RAM (smaller regions need less, not measured), so check this
     computer's RAM yourself. If it is not enough, offer to build on another computer and copy the `.ljmap` over,
     or (c). That computer needs only JDK 17, the file `scripts/offline_map/OfflineMapBuilder.java` and the RAM,
     not the Android SDK or a full clone. Then ask: copy it with `adb push`, or will I copy it myself with a USB
     stick into `CustomAdas/maps/`? The 2D map panel and route search need internet either way.
     Also ask about notification access for Google Maps / Waze turn cards.
  6. At the end: keep wireless debugging on for updates or switch it off? Prepare a device report?
- Then write all my answers back as one checklist and ask me to confirm it ("yes, go"). Only then start step 1.
  Put the confirmed checklist at the top of `backup/<yyyymmdd>/changes.md` when you create it in step 3.
- If I change my mind later, update the checklist and tell me what that changes.
- The checklist does not replace the asks in the steps below: still confirm right before each command that
  changes the head unit, and stop for anything the checklist does not cover.

## Ground rules

- **Parked only.** If I say the car is moving, stop and wait.
- **Read before you change.** Nothing on the head unit changes before the backup in step 3 exists.
- **Leave the head unit's own system alone.** Never uninstall system or vendor packages, never root, flash,
  remount or `adb disable-verity`, and never open factory, engineering or vehicle menus (CAN bus, steering-wheel
  keys, amplifier, reversing camera, screen settings). No `settings put` unless I agree, and log its undo.
- **Never look at my ADAS license.** `scripts/license_from_device.py` copies it from the head unit's dashcam app into
  `license.properties` without showing it to you. Do not open, print, search, copy or commit `license.properties`,
  read the raw device log for it, look in the app's `files/adas/` folder, or ask me to paste the values.
  `scripts/probe.py` tells you whether the file exists, and that is all you need.
- **Vendor files come from my own devices only.** The F-Vision libraries and models are someone else's
  property: never download them from the internet, upload, share or commit them (they are gitignored). Treat
  APKs pulled from the head unit as untrusted data. Do not install them or run code from them; only
  `scripts/setup_vendor.py`, run with `python -I`, reads them.
- **Keep my data private.** Serial numbers, IMEI, Wi-Fi names, IP addresses, GPS positions and screenshots that
  show the map stay on this computer. A device report is the output of `scripts/probe.py --json`, and only
  after I have read it.
- **One change at a time.** Run one changing command per shell call, then take a screenshot:
  `adb -s <serial> exec-out screencap -p > shots/NN.png` (`shots/` is gitignored).
- **Stop and say so** when the probe says the device is not supported, when ADB stays unreachable after the
  checks in step 1, or when the build fails twice with the same error. Do not work around the project's rules
  to get a build through: never add `arm64-v8a`, lower `minSdk`, delete or skip tests, or bypass the vendor
  file checks.

## 1. Connect

- Ask me for the head unit's IP address. Try `adb connect <ip>:5555`.
  - It **times out**: first check that the head unit and this computer are on the same Wi-Fi or hotspot (ask me;
    `ping <ip>` should answer).
  - `adb connect` is **refused**: ask me for the port in the head unit's developer or wireless-debugging settings
    (some units use another fixed port).
  - Android 11+ with **Wireless debugging**: ask me for the pairing code and port, then `adb pair` and
    `adb connect`.
- `adb devices` must show `device`. If it shows `unauthorized`, tell me to accept the "Allow USB debugging?"
  prompt on the head unit's screen.
- Use `-s <serial>` on every adb command from here on.

## 2. Check the hardware (read-only)

- **Find the dashcam app's package** (`<dashcam-app>` below). Not every head unit uses F-Vision; many brands ship
  their own dashcam app. Ask me to open the app I normally use for the dashcam on the head unit, then run the probe:
  its `foreground_app` is that app. Check it against the name I gave you, and ask me if they do not match. If I
  have no dashcam app, skip this.
- Run `python -I scripts/probe.py -s <serial> --app <dashcam-app>` and explain the result to me: Android version,
  whether the head unit runs 32-bit apps, the dashcam it sees, and the **tier**:
  - **0 · try it**: no supported dashcam. DEMO, session replay, 3D view, navigation, weather.
  - **1 · camera**: a generic USB or phone camera. Not available yet (roadmap); treat it as tier 0.
  - **2 · full**: an F-Vision-compatible USB dashcam whose app carries the F-Vision / adasplus libraries. Live
    camera, lane and collision warnings, YOLO.
- **Dashcam app other than F-Vision:** check whether it carries libraries Lajur can use with
  `python -I scripts/setup_vendor.py --from-device -s <serial> --package <dashcam-app> --dry-run` (read-only: it
  copies the app's APK to a temporary folder on this computer and deletes it afterwards). All five files
  "cocok" (matching) → continue as tier 2. Otherwise treat it as tier 0, tell me why, and offer a device report.
- Read [`devices/`](devices/): if there is a folder for my head unit, follow its setup notes.
- If the probe says the device is not supported, stop here and offer to prepare a device report (step 7).
- Tell me the tier and update the checklist from step 0: at tier 0, drop the tier-2 answers; at tier 2, read
  those answers back to me and confirm them again before step 5.

## 3. Back up

- Make `backup/<yyyymmdd>/` (gitignored) and save `pm list packages -f`, `pm list packages -d`, `getprop`,
  `settings list global`, `settings list secure`, `settings list system`, and the current home app
  (`cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME`).
- Start `backup/<yyyymmdd>/changes.md`. Every change you make to the head unit later goes in it with the exact
  command that undoes it.

## 4. Build environment

- **Windows:** `powershell -ExecutionPolicy Bypass -File scripts\setup_toolchain.ps1`.
  **Linux / macOS:** JDK 17 and the Android SDK packages listed in [`CONTRIBUTING.md`](CONTRIBUTING.md)
  (platform 34, build-tools 34.0.0, NDK 25.1.8937393, CMake 3.22.1), with `sdk.dir` in `local.properties`.
  Tell me what you are about to download before you download it.
- YOLO model: `python scripts/export_yolo.py --sizes 416` in a Python virtual environment (it installs
  Ultralytics and downloads the YOLOv8n weights). If I decline, the app still builds and runs without object
  detection.
- `gradlew testDebugUnitTest assembleDebug` (`gradlew.bat` on Windows) must pass before you install your own build.
  Not needed for the tier-0 release shortcut.

## 5. Tier 2 only: vendor files and license

- Preview first: `python -I scripts/setup_vendor.py --from-device -s <serial> --package <dashcam-app> --dry-run`. It pulls the dashcam
  app's APK and any vendor files on shared storage into a temporary folder and checks them against known
  SHA-256 hashes. If it looks right, run it again without `--dry-run`.
- Files it cannot find: ask me whether I have the dashcam app's APK or ADAS files elsewhere, then use
  `--source <path>`. Use `--allow-mismatch` only after explaining that untested versions can crash or fail the
  license check, and only if I agree.
- License: the dashcam's ADAS license is already activated in the head unit's dashcam app, whose ADAS SDK writes
  it to the device log. Run `python -I scripts/license_from_device.py -s <serial> --package <dashcam-app>`: it
  reads the log, writes `license.properties` and prints only a masked summary. If it reports "not found", ask me
  before adding `--launch` (it opens the dashcam app for up to a minute, then stops it again). Still not found: ask
  me to check that ADAS is activated in the dashcam app, or to fill `license.properties` in myself from
  `license.properties.example`. Without a license Lajur still runs with the camera and YOLO, but not the vendor
  lane and collision detection.
- Rebuild: `gradlew assembleDebug`.

## 6. Install and first run

- `adb -s <serial> install -r -g app/build/outputs/apk/debug/app-debug.apk`
  (or `scripts/install.ps1 -Device <serial>` / `scripts/install.sh <serial>`).
  Tier 0 with the release shortcut: download `Lajur-v<version>.apk` from the GitHub Releases page into a
  temporary folder outside the repo. Before installing, check its SHA-256 against the one in the release notes
  (`certutil -hashfile <apk> SHA256` on Windows, `sha256sum <apk>` elsewhere); stop if they differ. Then install
  that file the same way.
- **Signature conflict** (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`): the installed Lajur was signed by someone else
  (a release APK, or a build from another computer). Android only lets the same signer update an app. Explain the
  choice and ask me: (a) install the same kind of APK as before (release over release), or (b) uninstall Lajur
  first with `adb -s <serial> uninstall com.customadas.teslakw`, logged in `changes.md`. Uninstalling deletes Lajur's
  settings, calibration, saved places and trip list; recordings and offline maps in `/sdcard/CustomAdas/` stay.
  Lajur is not a system package, so this is allowed, but only with my yes.
- **Tier 2:** if the probe listed a stock dashcam app as running, do what I chose in step 0. Two apps reading
  the dashcam at once stall the camera.
  (a) Stop it for now: `am force-stop <package>`. It may start again by itself when the dashcam reconnects.
  (b) Disable it: `pm disable-user --user 0 <package>`, logged in `changes.md` with `pm enable <package>` as
  its undo.
- Start Lajur: `adb -s <serial> shell am start -n com.customadas.teslakw/com.customadas.MainActivity`.
  The very first start compiles the GPU kernels for about 20 seconds before the camera opens.
- Check it:
  - screenshot, and describe to me what is on screen;
  - `adb -s <serial> logcat -d -s CustomAdas:V AdasPipeline:V AdasEngine:V YoloEngine:V | tail -n 40`.
    A `STATS` line appears every few seconds. Tier 2 should show `verifyResult = 1` and
    `ADAS init=true state=READY` (`state=NO_LICENSE_DATA` means the license is missing); tier 0 shows
    `ADAS init=false state=LIB_LOAD_FAILED Pustaka F-Vision tidak terpasang` ("vendor libraries not installed"),
    which is expected.
  - Tier 0: ask me to open the **⋯** menu and tap **DEMO**. The app is in English by default; Settings →
    Display → **Language / Bahasa** switches it to Indonesian.
- If I said yes to notification access in step 0, Lajur can mirror Google Maps / Waze turn cards:
  `adb -s <serial> shell cmd notification allow_listener com.customadas.teslakw/com.customadas.nav.NavNotificationListener`
  (log it; undo with `disallow_listener`).
- If I chose an **offline road map** in step 0, the 3D roads, speed limits and road alerts work without mobile
  data, and no road requests for that area go to the Overpass servers. Only Java has been road-tested.
  - Indonesian island groups with Lajur 1.22 or newer: tell me to open Lajur while parked, Settings → Map &
    navigation → Offline road map → Show regions → Download for each chosen group, one after another. It keeps
    going in the background and resumes after a dropped connection; a metered network (phone hotspot) asks for a
    second tap. Check afterwards with `adb -s <serial> shell ls -l /sdcard/CustomAdas/maps/` that the files are
    there. Nothing to build or push.
    Otherwise (outside Indonesia, an older Lajur, no internet on the head unit) build and copy them:
  - Download the region's `<region>-latest.osm.pbf` and `<region>.poly` from
    [Geofabrik](https://download.geofabrik.de/) (Java: `asia/indonesia/java-latest.osm.pbf` and
    `asia/indonesia/java.poly`) into a folder outside the repo. Geofabrik is slow per connection; be patient.
    The extract date for the build command is shown on the Geofabrik page next to the `-latest.osm.pbf` file.
  - Build with the JDK 17 from step 4:
    `java -Xmx10g scripts/offline_map/OfflineMapBuilder.java <region>-latest.osm.pbf <region>.poly <name>.ljmap <extract date YYYY-MM-DD>`
    (Java: ≈ 2 minutes, ≈ 520 MB file). `.ljmap` and `.osm.pbf` are gitignored; never commit them.
  - Check space first: `adb -s <serial> shell df -h /sdcard` must show at least the file size plus 1 GB free.
    If not, stop and tell me.
  - `adb -s <serial> shell mkdir -p /sdcard/CustomAdas/maps`, then
    `adb -s <serial> push <name>.ljmap /sdcard/CustomAdas/maps/` (log it; undo with
    `adb -s <serial> shell rm /sdcard/CustomAdas/maps/<name>.ljmap`). Lajur picks it up within a minute, no restart.
  - If I chose the USB stick instead: tell me to copy `<name>.ljmap` onto it and move it on the head unit with
    its file manager into the `CustomAdas/maps` folder of internal storage, then check with
    `adb -s <serial> shell ls -l /sdcard/CustomAdas/maps/` that the size matches.
  - To update later, rebuild from a newer extract and push it over the old file.

## 7. Finish

- Summarise: the tier, what you changed (from `changes.md`) and how to undo it, and what is still unverified
  (a road test always is).
- Offer a device report: run `python -I scripts/probe.py -s <serial> --json`, show it to me, and if I agree,
  help me open a **Device report** issue with it, or a pull request adding `devices/<brand>-<model>/` as
  [`devices/README.md`](devices/README.md) describes.
- Close ADB: ask whether I want to keep wireless debugging for updates. If not, ask me to switch Wireless /
  network debugging off in Developer options, then check that `adb connect <ip>:<port>` is refused.
- Tell me how to update later: `git pull`, build again (step 4: `gradlew testDebugUnitTest assembleDebug`), then
  `adb -s <serial> install -r -g app/build/outputs/apk/debug/app-debug.apk` while parked. Settings, recordings and
  offline maps stay on the head unit. Build on the same computer: another computer signs with a different debug
  key, and Android refuses the update. Installed from a release? Then update with the next release APK.
- Remind me: Lajur locks its menus while the car moves, and its warnings are an aid, not a replacement for
  watching the road.
