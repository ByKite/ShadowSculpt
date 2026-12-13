param(
    [string]$Device = "emulator-5554",
    [string]$OutDir = "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\_evidence\day1"
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$pkg = "com.bykite.shadowsculpt"
$activity = "$pkg/.LaunchActivity"
$apk = "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\app\build\outputs\apk\debug\app-debug.apk"
$action = "$pkg.DEBUG_PROBE"

function Send-Probe([string[]]$ExtraArgs) {
    $cmd = @("-s", $Device, "shell", "am", "broadcast", "-a", $action, "-p", $pkg) + $ExtraArgs
    & adb @cmd | Out-Null
}

function Capture-Shot([string]$FileName) {
    $dest = Join-Path $OutDir $FileName
    Write-Host "Capturing $FileName ..."
    pico-cli capture screenshot -d $Device --spatial --size 1920x1080 --replace -o $dest
    if (-not (Test-Path $dest)) {
        throw "Screenshot missing: $dest"
    }
    $len = (Get-Item $dest).Length
    Write-Host "  Saved $dest ($len bytes)"
}

Write-Host "=== 1. Checking emulator $Device ==="
adb -s $Device get-state

Write-Host "=== 2. Installing $apk ==="
adb -s $Device install -r -g $apk

Write-Host "=== 3. Clearing logcat & launching $activity ==="
adb -s $Device shell am force-stop $pkg
Start-Sleep -Milliseconds 500
adb -s $Device logcat -c
adb -s $Device shell am start -n $activity
Start-Sleep -Seconds 5

Write-Host "=== 4. Shot 1: Hero 0 deg Dual-Wall Alignment (Bird <-> Fish) ==="
Send-Probe @("--es", "cmd", "status")
Start-Sleep -Seconds 1
Capture-Shot "01_hero_bird_fish_0deg.png"

Write-Host "=== 5. Shot 2: 45 deg Mid-Rotation Morphing Shadow ==="
Send-Probe @("--es", "cmd", "angles", "--ef", "yaw", "45.0", "--ef", "pitch", "0.0", "--ef", "roll", "0.0")
Start-Sleep -Seconds 2
Capture-Shot "02_morph_45deg.png"

Write-Host "=== 6. Shot 3: 90 deg Magic Swap (Wall A Bird -> Fish) ==="
Send-Probe @("--es", "cmd", "angles", "--ef", "yaw", "90.0", "--ef", "pitch", "0.0", "--ef", "roll", "0.0")
Start-Sleep -Seconds 2
Capture-Shot "03_swap_90deg_fish.png"

Write-Host "=== 7. Shot 4: Calligraphy Kong <-> Jian in Gilded Bronze ==="
Send-Probe @("--es", "cmd", "level", "--ei", "idx", "1")
Send-Probe @("--es", "cmd", "material", "--es", "value", "GILDED_BRONZE")
Start-Sleep -Seconds 2
Capture-Shot "04_kong_jian_bronze.png"

Write-Host "=== 8. Shot 5: 3-Axis GEB Trinity (Circle / Square / Triangle) ==="
Send-Probe @("--es", "cmd", "level", "--ei", "idx", "11")
Send-Probe @("--es", "cmd", "material", "--es", "value", "CELADON_JADE")
Start-Sleep -Seconds 2
Capture-Shot "05_geb_trinity_3axis.png"

Write-Host "=== 9. Shot 6: Workshop Dual Drawing Mode + Real STL & JSON Export ==="
Send-Probe @("--es", "cmd", "level", "--ei", "idx", "2")
Send-Probe @("--es", "cmd", "material", "--es", "value", "PLASTER")
Send-Probe @("--es", "cmd", "mode", "--es", "value", "WORKSHOP")
Send-Probe @("--es", "cmd", "export_stl")
Send-Probe @("--es", "cmd", "export_json")
Start-Sleep -Seconds 2
Capture-Shot "06_workshop_and_export.png"

Write-Host "=== 10. Collecting Filtered Logcat & Export Verification ==="
$logPath = Join-Path $OutDir "day1_logcat.txt"
adb -s $Device logcat -d -s ShadowSculpt:E AndroidRuntime:E | Out-File -FilePath $logPath -Encoding utf8
Get-Content $logPath | Select-Object -Last 60

Write-Host "=== Exported files on device ==="
adb -s $Device shell "ls -la /sdcard/Android/data/$pkg/files/exports/stl /sdcard/Android/data/$pkg/files/exports/blueprints"
