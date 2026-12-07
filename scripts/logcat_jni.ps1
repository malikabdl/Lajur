<#
.SYNOPSIS  Pantau logcat JNI / ADAS / YOLO / renderer CustomAdasApp (juga crash native), simpan ke scripts\logs.
.EXAMPLE   powershell -File scripts\logcat_jni.ps1 -Device 192.168.1.10:44867
#>
param(
    [string]$Device = "192.168.1.10:44867",
    [switch]$NoClear
)
$Root = Split-Path -Parent $PSScriptRoot
$LogDir = Join-Path $PSScriptRoot "logs"
New-Item -ItemType Directory -Force $LogDir | Out-Null
$out = Join-Path $LogDir ("logcat_{0:yyyyMMdd_HHmmss}.txt" -f (Get-Date))

$tags = @(
    "CustomAdas:V", "AdasPipeline:V", "AdasEngine:V", "AdasLicense:V",
    "FVisionCamera:V", "FVisionLocator:V", "UvcCamera:V", "CameraPreview:V",
    "YoloEngine:V", "BirdEyeRenderer:V", "ShaderUtil:V", "ThermalMonitor:V", "SpeedProvider:V",
    "tflite:V", "AndroidRuntime:E", "DEBUG:V", "libc:E", "linker:V", "art:W", "*:S"
)
adb connect $Device | Out-Null
if (-not $NoClear) { adb -s $Device logcat -c }
Write-Host "Log disimpan ke $out (Ctrl+C untuk berhenti)"
Write-Host "Baris kunci yang diharapkan: 'adasInit -> 1', 'verifyResult = 1', 'Renderer siap', 'YOLO init=true'" -ForegroundColor Yellow
adb -s $Device logcat -v threadtime @tags | Tee-Object -FilePath $out
