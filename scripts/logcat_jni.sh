#!/usr/bin/env bash
# Pantau logcat JNI / ADAS / YOLO / renderer CustomAdasApp (juga crash native), simpan ke scripts/logs.
# Pakai: ./scripts/logcat_jni.sh [IP:PORT] [--no-clear]
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
DEVICE="${1:-192.168.1.10:44867}"
mkdir -p "$DIR/logs"
OUT="$DIR/logs/logcat_$(date +%Y%m%d_%H%M%S).txt"
adb connect "$DEVICE" >/dev/null
[ "${2:-}" = "--no-clear" ] || adb -s "$DEVICE" logcat -c
echo "Log disimpan ke $OUT (Ctrl+C untuk berhenti)"
echo "Baris kunci: 'adasInit -> 1', 'verifyResult = 1', 'Renderer siap', 'YOLO init=true'"
adb -s "$DEVICE" logcat -v threadtime \
  CustomAdas:V AdasPipeline:V AdasEngine:V AdasLicense:V \
  FVisionCamera:V FVisionLocator:V UvcCamera:V CameraPreview:V \
  YoloEngine:V BirdEyeRenderer:V ShaderUtil:V ThermalMonitor:V SpeedProvider:V \
  tflite:V AndroidRuntime:E DEBUG:V libc:E linker:V art:W '*:S' | tee "$OUT"
