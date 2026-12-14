param(
    [string]$Device = "emulator-5554",
    [string]$ScreenshotDir = "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\store_assets\screenshots",
    [string]$EvidenceDir = "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\_evidence\final"
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $ScreenshotDir | Out-Null
New-Item -ItemType Directory -Force -Path $EvidenceDir | Out-Null

$pkg = "com.bykite.shadowsculpt"
$activity = "$pkg/.LaunchActivity"
$probe = "$pkg.DEBUG_PROBE"

function Send-Probe([string[]]$ExtraArgs) {
    $cmd = @("-s", $Device, "shell", "am", "broadcast", "-a", $probe, "-p", $pkg) + $ExtraArgs
    & adb @cmd | Out-Null
}

function Capture-2K([string]$DestPath) {
    pico-cli capture screenshot -d $Device --spatial --size 2560x1440 --replace -o $DestPath | Out-Null
    if (-not (Test-Path $DestPath) -or ((Get-Item $DestPath).Length -lt 30000)) {
        throw "2K screenshot failed: $DestPath"
    }
    Write-Host ("Captured 2K: {0} ({1:N0} B)" -f (Split-Path -Leaf $DestPath), (Get-Item $DestPath).Length)
}

Write-Host "=== Preparing clean v1.1 emulator space (caller holds emu-lock) ==="
adb -s $Device get-state | Out-Null
foreach ($other in @("com.bykite.mortisespace", "com.bykite.islecraft", "com.bykite.fieldlens")) {
    & adb -s $Device shell am force-stop $other 2>$null | Out-Null
}
adb -s $Device shell am force-stop $pkg
Start-Sleep -Seconds 2
adb -s $Device logcat -c
adb -s $Device shell am start -n $activity | Out-Null
Start-Sleep -Seconds 9

# Reset to clean Hero Exhibit (Bird <-> Fish, 0 deg, Alabaster Plaster) and clear stale exported STLs
adb -s $Device shell rm -rf "/storage/emulated/0/Android/data/$pkg/files/exports/stl" 2>$null | Out-Null
Send-Probe @("--es", "cmd", "reset_progress")
Start-Sleep -Seconds 2

# 1. Hero 0-deg Bird <-> Fish (sealed museum corner + volumetric beams + AO plaster + compact inspector)
Send-Probe @("--es", "cmd", "export_stl")
Start-Sleep -Milliseconds 800
Capture-2K (Join-Path $ScreenshotDir "01_hero_bird_fish_0deg_2k.png")

# 2. 90-deg Magic Swap HQ_256 (Bird -> Fish on Wall A, Fish -> Bird on Wall B)
Send-Probe @("--es", "cmd", "morph90")
Start-Sleep -Milliseconds 3200
Send-Probe @("--es", "cmd", "heartbeat")
Capture-2K (Join-Path $ScreenshotDir "02_magic_morph_90deg_swap_2k.png")

# Bonus evidence: Scrambled puzzle with adaptive-contrast 3D Target Ghost Contour
Send-Probe @("--es", "cmd", "level", "--ei", "idx", "0", "--ez", "scrambled", "true")
Start-Sleep -Milliseconds 1400
Capture-2K (Join-Path $EvidenceDir "06_scrambled_target_ghost_2k.png")

# 3. Calligraphy Kong <-> Jian in Brushed Gilded Bronze
Send-Probe @("--es", "cmd", "level", "--ei", "idx", "1", "--ez", "scrambled", "false")
Send-Probe @("--es", "cmd", "material", "--es", "value", "GILDED_BRONZE")
Start-Sleep -Milliseconds 1400
Send-Probe @("--es", "cmd", "heartbeat")
Capture-2K (Join-Path $ScreenshotDir "03_calligraphy_kong_jian_bronze_2k.png")

# 4. Tri-Axis G · E · B Monogram (Level #13, idx 12) in Song Celadon Jade + overhead cantilever lamp & lunar beam
Send-Probe @("--es", "cmd", "level", "--ei", "idx", "12", "--ez", "scrambled", "false")
Send-Probe @("--es", "cmd", "material", "--es", "value", "CELADON_JADE")
Send-Probe @("--es", "cmd", "lights", "--ez", "a", "true", "--ez", "b", "true", "--ez", "c", "true")
Start-Sleep -Milliseconds 1400
Send-Probe @("--es", "cmd", "heartbeat")
Capture-2K (Join-Path $ScreenshotDir "04_geb_trinity_3axis_jade_2k.png")

# 5. Workshop Dual-Canvas (Heart <-> Bolt, Gilded Bronze) + Watertight Manifold Binary STL & JSON Export
Send-Probe @("--es", "cmd", "mode", "--es", "value", "WORKSHOP")
Send-Probe @("--es", "cmd", "tri_axis", "--ez", "enabled", "false")
Send-Probe @("--es", "cmd", "material", "--es", "value", "GILDED_BRONZE")
Send-Probe @("--es", "cmd", "stamp", "--es", "face", "A", "--es", "id", "heart")
Send-Probe @("--es", "cmd", "stamp", "--es", "face", "B", "--es", "id", "bolt")
Send-Probe @("--es", "cmd", "align")
Start-Sleep -Milliseconds 1200
Send-Probe @("--es", "cmd", "export_stl")
Send-Probe @("--es", "cmd", "export_json")
Start-Sleep -Milliseconds 1200
Capture-2K (Join-Path $ScreenshotDir "05_workshop_dual_canvas_manifold_stl_2k.png")

Write-Host "=== Running 13/13 full curated level drag_solve + 13/13 Binary STL export audit ==="
adb -s $Device shell rm -rf "/storage/emulated/0/Android/data/$pkg/files/exports/stl" 2>$null | Out-Null
Send-Probe @("--es", "cmd", "reset_progress")
Start-Sleep -Milliseconds 900
for ($lvl = 0; $lvl -lt 13; $lvl++) {
    Send-Probe @("--es", "cmd", "mode", "--es", "value", "PUZZLE")
    Send-Probe @("--es", "cmd", "level", "--ei", "idx", "$lvl", "--ez", "scrambled", "true")
    Start-Sleep -Milliseconds 350
    Send-Probe @("--es", "cmd", "drag_solve", "--ei", "steps", "12")
    Start-Sleep -Milliseconds 350
    Send-Probe @("--es", "cmd", "export_stl")
    Start-Sleep -Milliseconds 1100
}
Send-Probe @("--es", "cmd", "mode", "--es", "value", "WORKSHOP")
Send-Probe @("--es", "cmd", "stamp", "--es", "face", "A", "--es", "id", "sun")
Send-Probe @("--es", "cmd", "stamp", "--es", "face", "B", "--es", "id", "crescent")
Send-Probe @("--es", "cmd", "tri_axis", "--ez", "enabled", "true")
Send-Probe @("--es", "cmd", "auto_align")
Send-Probe @("--es", "cmd", "undo")
Send-Probe @("--es", "cmd", "redo")
Send-Probe @("--es", "cmd", "export_stl")
Send-Probe @("--es", "cmd", "export_json")
Send-Probe @("--es", "cmd", "import_json")
Start-Sleep -Milliseconds 1200

Write-Host "=== Verifying cold-restart persistence (force-stop -> relaunch) ==="
adb -s $Device shell am force-stop $pkg
Start-Sleep -Seconds 2
adb -s $Device shell am start -n $activity | Out-Null
Start-Sleep -Seconds 9
Send-Probe @("--es", "cmd", "heartbeat")
Start-Sleep -Milliseconds 500

# Pull all 14 exported Binary STL files (13 curated exhibits + 1 Workshop custom) and run independent Python half-edge check
$stlPullDir = Join-Path $EvidenceDir "exported_stls"
if (Test-Path $stlPullDir) { Remove-Item -Recurse -Force $stlPullDir }
New-Item -ItemType Directory -Force -Path $stlPullDir | Out-Null
adb -s $Device pull "/storage/emulated/0/Android/data/$pkg/files/exports/stl/." $stlPullDir | Out-Null
$stlReport = "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\docs\STL_TOPOLOGY_REPORT.md"
python "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\scripts\verify_exported_stls.py" $stlPullDir $stlReport
if ($LASTEXITCODE -ne 0) { throw "Independent Python STL topology check failed!" }

$logPath = Join-Path $EvidenceDir "final_regression_logcat.txt"
adb -s $Device logcat -d -s "ShadowSculpt:E" "AndroidRuntime:E" | Set-Content -Path $logPath -Encoding UTF8

# Reset to clean initial state
Send-Probe @("--es", "cmd", "reset_progress")

$lines = Get-Content -LiteralPath $logPath
$dragLocked = (@($lines | Select-String 'cmd=drag_solve .*locked=true .*manifold=true')).Count
$stlManifold = (@($lines | Select-String 'ExportSTL valid=true manifold=true shells=1 openEdges=0 nonManifoldEdges=0')).Count
$restored = (@($lines | Select-String 'RestoredStore mode=WORKSHOP .*unlocked=13 .*customWorkshop=true')).Count
$uploadCount = (@($lines | Select-String 'ShadowUpload ')).Count
$fatals = (@($lines | Select-String 'FATAL EXCEPTION|\bANR\b|Exception:')).Count

Write-Host "=== Final v1.1 2K & 13/13 STL Summary: dragLocked=$dragLocked/13 stlManifold=$stlManifold restored=$restored uploads=$uploadCount fatals=$fatals ==="
if ($dragLocked -lt 13 -or $stlManifold -lt 14 -or $restored -lt 1 -or $uploadCount -lt 5 -or $fatals -gt 0) {
    throw "Final regression gate failed: dragLocked=$dragLocked stlManifold=$stlManifold restored=$restored uploads=$uploadCount fatals=$fatals"
}
