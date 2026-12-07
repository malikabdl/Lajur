#!/usr/bin/env bash
# Pantau suhu CPU/GPU TS10s selama N detik, log CSV, alert > 55°C.
# Pakai: ./scripts/thermal_monitor.sh [IP:PORT] [DURASI_S=1800] [INTERVAL_S=5] [ALERT_C=55]
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
DEVICE="${1:-192.168.1.10:44867}"
DURATION="${2:-1800}"
INTERVAL="${3:-5}"
ALERT="${4:-55}"
mkdir -p "$DIR/logs"
CSV="$DIR/logs/thermal_$(date +%Y%m%d_%H%M%S).csv"
adb connect "$DEVICE" >/dev/null
PROBE='for z in /sys/class/thermal/thermal_zone*; do echo "$(cat $z/type 2>/dev/null) $(cat $z/temp 2>/dev/null)"; done'
ZONES="$(adb -s "$DEVICE" shell "$PROBE" | tr -d '\r' | awk 'NF{print $1}' | paste -sd, -)"
echo "time,max_c,$ZONES" > "$CSV"
echo "Zona: $ZONES"; echo "Log: $CSV (alert > $ALERT C)"
END=$(( $(date +%s) + DURATION )); PEAK=0; ALERTS=0
while [ "$(date +%s)" -lt "$END" ]; do
  ROW="$(adb -s "$DEVICE" shell "$PROBE" | tr -d '\r' | awk 'NF>=2{v=$2; if (v>1000) v=v/1000; printf "%.1f,", v}')"
  MAX="$(echo "$ROW" | tr ',' '\n' | awk 'NF && $1>0 && $1<150 {if ($1>m) m=$1} END{printf "%.1f", m+0}')"
  TS="$(date +%H:%M:%S)"
  echo "$TS,$MAX,${ROW%,}" >> "$CSV"
  if awk "BEGIN{exit !($MAX > $PEAK)}"; then PEAK=$MAX; fi
  if awk "BEGIN{exit !($MAX > $ALERT)}"; then
    ALERTS=$((ALERTS+1)); printf '\a[%s] ALERT suhu %s C > %s C\n' "$TS" "$MAX" "$ALERT"
  else
    echo "[$TS] max $MAX C"
  fi
  sleep "$INTERVAL"
done
echo "Selesai. Puncak $PEAK C, $ALERTS sampel di atas $ALERT C. CSV: $CSV"
