#!/usr/bin/env bash
# Benchmark CustomAdasApp di TS10s: FPS, latensi, PSS, CPU%, suhu -> scripts/logs/bench_*.csv
# Pakai: ./scripts/benchmark.sh [IP:PORT] [DURASI_S=300] [INTERVAL_S=5]
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
DEVICE="${1:-192.168.1.10:44867}"
DURATION="${2:-300}"
INTERVAL="${3:-5}"
PKG="com.customadas.teslakw"
mkdir -p "$DIR/logs"
CSV="$DIR/logs/bench_$(date +%Y%m%d_%H%M%S).csv"
adb connect "$DEVICE" >/dev/null
PID="$(adb -s "$DEVICE" shell pidof "$PKG" | tr -d '\r')"
[ -n "$PID" ] || { echo "$PKG belum berjalan"; exit 1; }
echo "PID $PID — durasi $DURATION s, CSV: $CSV"
adb -s "$DEVICE" logcat -c
echo "time,render,pipe,adas,yolo,cam,yoloMs,preMs,adasMs,tempC,level,objects,pssKB,cpuPct" > "$CSV"
get() { echo "$1" | grep -o "$2=[^ ]*" | head -n1 | cut -d= -f2; }
END=$(( $(date +%s) + DURATION ))
while [ "$(date +%s)" -lt "$END" ]; do
  sleep "$INTERVAL"
  S="$(adb -s "$DEVICE" logcat -d -s CustomAdas:I | tr -d '\r' | grep STATS | tail -n1)"
  adb -s "$DEVICE" logcat -c
  PSS="$(adb -s "$DEVICE" shell dumpsys meminfo "$PKG" | tr -d '\r' | grep -E 'TOTAL PSS:|TOTAL:' | head -n1 | grep -oE '[0-9]+' | head -n1)"
  CPU="$(adb -s "$DEVICE" shell top -b -n 1 -p "$PID" | tr -d '\r' | awk -v p="$PID" '$1==p{print $9; exit}')"
  ROW="$(date +%H:%M:%S),$(get "$S" render),$(get "$S" pipe),$(get "$S" adas),$(get "$S" yolo),$(get "$S" cam),$(get "$S" yoloMs),$(get "$S" preMs),$(get "$S" adasMs),$(get "$S" temp),$(get "$S" level),$(get "$S" obj),$PSS,$CPU"
  echo "$ROW" | tee -a "$CSV"
done
echo; echo "=== Ringkasan ==="
awk -F, 'NR>1{ for (c=2;c<=14;c++) if ($c!="" && $c!="NaN" && c!=11) { s[c]+=$c; n[c]++; if (!(c in mx) || $c>mx[c]) mx[c]=$c; if (!(c in mn) || $c<mn[c]) mn[c]=$c } }
  END{ split("time,render,pipe,adas,yolo,cam,yoloMs,preMs,adasMs,tempC,level,objects,pssKB,cpuPct",h,",");
       for (c=2;c<=14;c++) if (n[c]) printf "%-8s rata2 %8.1f  min %8.1f  maks %8.1f\n", h[c], s[c]/n[c], mn[c], mx[c] }' "$CSV"
echo "Target AGENTS.md: render 30 FPS stabil, YOLO < 30 ms, suhu < 55 C."
