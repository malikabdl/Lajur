# Devices

One folder per head unit (and dashcam) someone has run Lajur on. Each folder has a `device.json` — its row
in the table below and in the main README — and a `README.md` with setup notes.

<!-- devices:start -->
| Head unit | Android · SoC | Dashcam | Tier | Status | Tested |
|---|---|---|---|---|---|
| [Topway TS10s](topway-ts10s/) | 12 · Unisoc UIS7862 | F-Vision USB (1902:3241) | 2 · full | ✅ works | 1.2.1 · 2026-12-06 |
<!-- devices:end -->

## Adding your device

1. Run the read-only check and keep its output: `python -I scripts/probe.py --json`.
2. Copy `topway-ts10s/` to `devices/<brand>-<model>/` (lowercase, dashes) and edit both files. Leave out
   serial numbers, IMEI, license values, Wi-Fi names, IP addresses and location.
3. Regenerate the tables: `python -I scripts/gen_device_table.py`, then open a pull request.

No time for a pull request? Open a **Device report** issue with the probe output instead.

### `device.json` fields

| Field | Meaning |
|---|---|
| `name` | Head unit brand and model, as sold |
| `soc`, `android`, `abi`, `display` | From the probe (`abi` = the 32-bit ABI the app runs as) |
| `dashcam` | Dashcam brand and USB `vid:pid`, or `none` |
| `tier` | 0 try it (DEMO / replay) · 1 generic camera (roadmap) · 2 full (F-Vision) |
| `status` | `works` · `partial` · `demo-only` · `broken` |
| `lajur_version`, `tested` | Version you tested and the date (YYYY-MM-DD) |
| `notes` | One short line; details go in the folder's README |
