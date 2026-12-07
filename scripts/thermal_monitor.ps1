<#
.SYNOPSIS  Pantau suhu CPU/GPU TS10s (semua /sys/class/thermal) selama N detik, log CSV, alert > 55°C.
.EXAMPLE   powershell -File scripts\thermal_monitor.ps1 -Device 192.168.1.10:44867 -DurationSec 1800 -IntervalSec 5
#>
param(
    [string]$Device = "192.168.1.10:44867",
    [int]$DurationSec = 1800,
    [int]$IntervalSec = 5,
    [double]$AlertC = 55
)
$LogDir = Join-Path $PSScriptRoot "logs"
New-Item -ItemType Directory -Force $LogDir | Out-Null
$csv = Join-Path $LogDir ("thermal_{0:yyyyMMdd_HHmmss}.csv" -f (Get-Date))
adb connect $Device | Out-Null

# Satu panggilan shell per sampel: "type temp" per zona
# (tanpa tanda kutip ganda: PowerShell 5.1 merusak kutip di argumen exe native)
$probe = 'for z in /sys/class/thermal/thermal_zone*; do echo $(cat $z/type) $(cat $z/temp); done 2>/dev/null'
$first = adb -s $Device shell $probe
$zones = @($first | Where-Object { $_.Trim() } | ForEach-Object { ($_ -split '\s+')[0] })
"time,max_c," + ($zones -join ",") | Set-Content $csv -Encoding utf8
Write-Host "Zona: $($zones -join ', ')"
Write-Host "Log: $csv  (alert > $AlertC °C)"

$end = (Get-Date).AddSeconds($DurationSec)
$peak = 0.0
$alerts = 0
while ((Get-Date) -lt $end) {
    $lines = adb -s $Device shell $probe
    $vals = @()
    foreach ($l in $lines) {
        $p = $l.Trim() -split '\s+'
        if ($p.Count -lt 2) { continue }
        $v = 0.0
        if ([double]::TryParse($p[1], [ref]$v)) {
            if ($v -gt 1000) { $v = $v / 1000.0 }
            $vals += [math]::Round($v, 1)
        } else { $vals += "" }
    }
    $nums = @($vals | Where-Object { $_ -is [double] -and $_ -gt 0 -and $_ -lt 150 })
    $max = if ($nums.Count) { ($nums | Measure-Object -Maximum).Maximum } else { 0 }
    if ($max -gt $peak) { $peak = $max }
    $ts = Get-Date -Format "HH:mm:ss"
    "$ts,$max," + ($vals -join ",") | Add-Content $csv
    if ($max -gt $AlertC) {
        $alerts++
        Write-Host "[$ts] ALERT suhu $max °C > $AlertC °C" -ForegroundColor Red
        [console]::Beep(1200, 300)
    } else {
        Write-Host "[$ts] max $max °C"
    }
    Start-Sleep -Seconds $IntervalSec
}
Write-Host "Selesai. Puncak $peak °C, $alerts sampel di atas $AlertC °C. CSV: $csv" -ForegroundColor Green
