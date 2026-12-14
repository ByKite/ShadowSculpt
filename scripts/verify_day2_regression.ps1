param(
    [string]$Device = "emulator-5554",
    [string]$OutDir = "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\_evidence\day2"
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$pkg = "com.bykite.shadowsculpt"
$activity = "$pkg/.LaunchActivity"
$apk = "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\app\build\outputs\apk\debug\app-debug.apk"
$probe = "$pkg.DEBUG_PROBE"

function Send-Probe([string[]]$ExtraArgs) {
    $cmd = @("-s", $Device, "shell", "am", "broadcast", "-a", $probe, "-p", $pkg) + $ExtraArgs
    & adb @cmd | Out-Null
}

function Capture-Shot([string]$FileName) {
    $dest = Join-Path $OutDir $FileName
    Write-Host "Capturing $FileName ..."
    pico-cli capture screenshot -d $Device --spatial --size 1920x1080 --replace -o $dest
    if (-not (Test-Path $dest) -or ((Get-Item $dest).Length -lt 10000)) {
        throw "Screenshot failed or empty: $dest"
    }
    Write-Host "  Saved $dest ($((Get-Item $dest).Length) bytes)"
}

Write-Host "=== 1. Checking emulator $Device & installing APK ==="
adb -s $Device get-state
adb -s $Device install -r -g $apk

Write-Host "=== 2. Cold boot & clean state ==="
adb -s $Device shell am force-stop $pkg
Start-Sleep -Milliseconds 800
adb -s $Device logcat -c
adb -s $Device shell am start -n $activity
Start-Sleep -Seconds 5
Send-Probe @("--es", "cmd", "reset_progress")
Start-Sleep -Seconds 2

Write-Host "=== 3. Puzzle Challenge Mode: Compass Guidance & Unlock Celebration ==="
Send-Probe @("--es", "cmd", "challenge_mode", "--ez", "enabled", "true")
Send-Probe @("--es", "cmd", "level", "--ei", "idx", "3", "--ez", "scrambled", "true")
Start-Sleep -Seconds 2
Capture-Shot "07_puzzle_challenge_compass.png"

Send-Probe @("--es", "cmd", "align")
Start-Sleep -Seconds 2
Capture-Shot "08_puzzle_unlock_celebration.png"

Write-Host "=== 4. Full 12-Level Scrambled -> Aligned Regression ==="
for ($i = 0; $i -lt 12; $i++) {
    Send-Probe @("--es", "cmd", "level", "--ei", "idx", "$i", "--ez", "scrambled", "true")
    Start-Sleep -Milliseconds 350
    Send-Probe @("--es", "cmd", "align")
    Start-Sleep -Milliseconds 350
}

Write-Host "=== 5. Workshop Undo/Redo, Auto-Align, Material Persistence & Bidirectional JSON Import ==="
Send-Probe @("--es", "cmd", "material", "--es", "value", "GILDED_BRONZE")
Send-Probe @("--es", "cmd", "mode", "--es", "value", "WORKSHOP")
Send-Probe @("--es", "cmd", "stamp", "--es", "face", "A", "--es", "id", "sun")
Send-Probe @("--es", "cmd", "stamp", "--es", "face", "B", "--es", "id", "crescent")
Send-Probe @("--es", "cmd", "paint", "--es", "face", "A", "--ei", "col", "12", "--ei", "row", "0")
Send-Probe @("--es", "cmd", "auto_align")
Send-Probe @("--es", "cmd", "undo")
Send-Probe @("--es", "cmd", "redo")
Send-Probe @("--es", "cmd", "export_stl")
Send-Probe @("--es", "cmd", "export_json")
Send-Probe @("--es", "cmd", "import_json")
Start-Sleep -Seconds 2
Capture-Shot "09_workshop_undo_import.png"

Write-Host "=== 6. Cold-Restart Persistence Recovery Test (force-stop -> relaunch -> verify) ==="
Send-Probe @("--es", "cmd", "heartbeat")
Start-Sleep -Milliseconds 600
adb -s $Device shell am force-stop $pkg
Start-Sleep -Seconds 2
adb -s $Device shell am start -n $activity
Start-Sleep -Seconds 5
Send-Probe @("--es", "cmd", "heartbeat")
Start-Sleep -Seconds 1
Capture-Shot "10_cold_restart_recovered.png"

Write-Host "=== 7. Resetting clean hero state for next demo launch ==="
Send-Probe @("--es", "cmd", "reset_progress")
Start-Sleep -Seconds 1

Write-Host "=== 8. Collecting Filtered Logcat ==="
$logPath = Join-Path $OutDir "day2_regression_logcat.txt"
adb -s $Device logcat -d -s "ShadowSculpt:E" "AndroidRuntime:E" | Tee-Object -FilePath $logPath
$fatalCount = (Select-String -Path $logPath -Pattern "FATAL EXCEPTION|AndroidRuntime|Exception:" -SimpleMatch:$false | Measure-Object).Count
Write-Host "Fatal/Exception matches in logcat: $fatalCount"
if ($fatalCount -gt 0) {
    throw "Regression logcat contains exceptions! Check $logPath"
}
