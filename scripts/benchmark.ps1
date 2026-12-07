<#
.SYNOPSIS  Benchmark CustomAdasApp di TS10s: FPS (render/pipeline/ADAS/YOLO/kamera), latensi, memori (PSS), CPU%, suhu.
.DESCRIPTION
  Sumber data:
    - baris "STATS ..." yang dicetak app tiap 5 s (tag CustomAdas)
    - dumpsys meminfo <pkg>  -> TOTAL PSS (KB)
    - top -b -n 1            -> CPU% proses
  Output: scripts\logs\bench_*.csv + ringkasan rata-rata/min/maks.
.EXAMPLE   powershell -File scripts\benchmark.ps1 -Device 192.168.1.10:44867 -DurationSec 1800
#>
param(
    [string]$Device = "192.168.1.10:44867",
    [int]$DurationSec = 300,
    [int]$IntervalSec = 5
)
$Pkg = "com.customadas.teslakw"
$LogDir = Join-Path $PSScriptRoot "logs"
New-Item -ItemType Directory -Force $LogDir | Out-Null
$csv = Join-Path $LogDir ("bench_{0:yyyyMMdd_HHmmss}.csv" -f (Get-Date))
adb connect $Device | Out-Null

$procId = (adb -s $Device shell pidof $Pkg).Trim()
if (-not $procId) { throw "$Pkg belum berjalan. Jalankan app dulu (scripts\install.ps1)." }
Write-Host "PID $procId — durasi $DurationSec s, CSV: $csv"

adb -s $Device logcat -c
"time,render,pipe,adas,yolo,cam,yoloMs,preMs,adasMs,tempC,level,objects,pssKB,cpuPct" | Set-Content $csv -Encoding utf8
$rows = @()
$end = (Get-Date).AddSeconds($DurationSec)
while ((Get-Date) -lt $end) {
    Start-Sleep -Seconds $IntervalSec
    $stats = adb -s $Device logcat -d -s CustomAdas:I | Select-String "STATS" | Select-Object -Last 1
    adb -s $Device logcat -c
    $m = @{}
    if ($stats) {
        foreach ($kv in ([regex]::Matches($stats.Line, '(\w+)=([^\s]+)'))) { $m[$kv.Groups[1].Value] = $kv.Groups[2].Value }
    }
    $mem = adb -s $Device shell dumpsys meminfo $Pkg | Select-String "TOTAL PSS:|TOTAL:" | Select-Object -First 1
    $pss = if ($mem -and $mem.Line -match '(\d+)') { $Matches[1] } else { "" }
    $top = adb -s $Device shell top -b -n 1 -p $procId | Select-String $procId | Select-Object -First 1
    $cpu = ""
    if ($top) {
        $cols = $top.Line.Trim() -split '\s+'
        # format toybox top: PID USER PR NI VIRT RES SHR S %CPU %MEM TIME+ ARGS
        if ($cols.Count -ge 9) { $cpu = $cols[8] }
    }
    $ts = Get-Date -Format "HH:mm:ss"
    $line = "$ts,$($m['render']),$($m['pipe']),$($m['adas']),$($m['yolo']),$($m['cam']),$($m['yoloMs']),$($m['preMs']),$($m['adasMs']),$($m['temp']),$($m['level']),$($m['obj']),$pss,$cpu"
    $line | Add-Content $csv
    Write-Host $line
    $rows += [pscustomobject]@{ render = $m['render']; yoloMs = $m['yoloMs']; preMs = $m['preMs']; pss = $pss; cpu = $cpu; temp = $m['temp'] }
}

function Show-Stat($name, $values) {
    $nums = @($values | Where-Object { $_ -and $_ -ne "NaN" } | ForEach-Object { [double]$_ })
    if ($nums.Count -eq 0) { Write-Host ("{0,-10} (tidak ada data)" -f $name); return }
    $s = $nums | Measure-Object -Average -Minimum -Maximum
    Write-Host ("{0,-10} rata2 {1,8:N1}  min {2,8:N1}  maks {3,8:N1}" -f $name, $s.Average, $s.Minimum, $s.Maximum)
}
Write-Host "`n=== Ringkasan ===" -ForegroundColor Green
Show-Stat "Render FPS" ($rows | ForEach-Object render)
Show-Stat "YOLO ms" ($rows | ForEach-Object yoloMs)
Show-Stat "Prepro ms" ($rows | ForEach-Object preMs)
Show-Stat "PSS KB" ($rows | ForEach-Object pss)
Show-Stat "CPU %" ($rows | ForEach-Object cpu)
Show-Stat "Suhu C" ($rows | ForEach-Object temp)
Write-Host "Target AGENTS.md: render 30 FPS stabil, YOLO < 30 ms, suhu < 55 C."
