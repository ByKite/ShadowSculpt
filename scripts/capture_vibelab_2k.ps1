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

function Capture-2K([string]$FileName) {
    $dest = Join-Path $ScreenshotDir $FileName
    pico-cli capture screenshot -d $Device --spatial --size 2560x1440 --replace -o $dest | Out-Null
    if (-not (Test-Path $dest) -or ((Get-Item $dest).Length -lt 30000)) {
        throw "2K screenshot failed: $dest"
    }
    Write-Host ("Captured 2K: {0} ({1:N0} B)" -f $FileName, (Get-Item $dest).Length)
}

Write-Host "=== Preparing clean emulator space (caller holds emu-lock) ==="
adb -s $Device get-state | Out-Null
# Close idle lingering windows from sibling apps so the museum backdrop stays distraction-free
foreach ($other in @("com.bykite.mortisespace", "com.bykite.islecraft", "com.bykite.fieldlens")) {
    & adb -s $Device shell am force-stop $other 2>$null | Out-Null
}
adb -s $Device shell am force-stop $pkg
Start-Sleep -Seconds 2
adb -s $Device logcat -c
adb -s $Device shell am start -n $activity | Out-Null
Start-Sleep -Seconds 6

# Reset to clean Hero Exhibit (Bird <-> Fish, 0 deg, Alabaster Plaster) and clear stale exported STLs
adb -s $Device shell rm -rf "/storage/emulated/0/Android/data/$pkg/files/exports/stl" 2>$null | Out-Null
Send-Probe @("--es", "cmd", "reset_progress")
Start-Sleep -Seconds 2

# 1. Hero 0-deg Bird <-> Fish (3-window gallery + 2-Manifold Inspector) + export Bird<->Fish STL
Send-Probe @("--es", "cmd", "export_stl")
Start-Sleep -Milliseconds 600
Capture-2K "01_hero_bird_fish_0deg_2k.png"

# 2. 90-deg Magic Swap (Bird -> Fish on Wall A, Fish -> Bird on Wall B)
Send-Probe @("--es", "cmd", "morph90")
Start-Sleep -Milliseconds 1800
Send-Probe @("--es", "cmd", "heartbeat")
Capture-2K "02_magic_morph_90deg_swap_2k.png"

# 3. Calligraphy Kong <-> Jian in Gilded Bronze + export Kong<->Jian STL
Send-Probe @("--es", "cmd", "level", "--ei", "idx", "1", "--ez", "scrambled", "false")
Send-Probe @("--es", "cmd", "material", "--es", "value", "GILDED_BRONZE")
Start-Sleep -Milliseconds 1000
Send-Probe @("--es", "cmd", "export_stl")
Start-Sleep -Milliseconds 600
Send-Probe @("--es", "cmd", "heartbeat")
Capture-2K "03_calligraphy_kong_jian_bronze_2k.png"

# 4. Tri-Axis GEB Trinity (Circle / Square / Triangle + Lunar Floor C) in Celadon Jade + export GEB STL
Send-Probe @("--es", "cmd", "level", "--ei", "idx", "11", "--ez", "scrambled", "false")
Send-Probe @("--es", "cmd", "material", "--es", "value", "CELADON_JADE")
Send-Probe @("--es", "cmd", "lights", "--ez", "a", "true", "--ez", "b", "true", "--ez", "c", "true")
Start-Sleep -Milliseconds 1000
Send-Probe @("--es", "cmd", "export_stl")
Start-Sleep -Milliseconds 600
Send-Probe @("--es", "cmd", "heartbeat")
Capture-2K "04_geb_trinity_3axis_jade_2k.png"

# 5. Workshop Dual-Canvas (Heart <-> Bolt, Gilded Bronze) + Watertight Manifold Binary STL Export
Send-Probe @("--es", "cmd", "mode", "--es", "value", "WORKSHOP")
Send-Probe @("--es", "cmd", "tri_axis", "--ez", "enabled", "false")
Send-Probe @("--es", "cmd", "material", "--es", "value", "GILDED_BRONZE")
Send-Probe @("--es", "cmd", "stamp", "--es", "face", "A", "--es", "id", "heart")
Send-Probe @("--es", "cmd", "stamp", "--es", "face", "B", "--es", "id", "bolt")
Send-Probe @("--es", "cmd", "align")
Start-Sleep -Milliseconds 800
Send-Probe @("--es", "cmd", "export_stl")
Send-Probe @("--es", "cmd", "export_json")
Start-Sleep -Milliseconds 1200
Capture-2K "05_workshop_dual_canvas_manifold_stl_2k.png"

Write-Host "=== Running 12-level incremental drag_solve + manifold STL regression ==="
Send-Probe @("--es", "cmd", "reset_progress")
Start-Sleep -Milliseconds 800
for ($lvl = 0; $lvl -lt 12; $lvl++) {
    Send-Probe @("--es", "cmd", "mode", "--es", "value", "PUZZLE")
    Send-Probe @("--es", "cmd", "level", "--ei", "idx", "$lvl", "--ez", "scrambled", "true")
    Start-Sleep -Milliseconds 300
    Send-Probe @("--es", "cmd", "drag_solve", "--ei", "steps", "12")
    Start-Sleep -Milliseconds 300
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
Start-Sleep -Milliseconds 1000

Write-Host "=== Verifying cold-restart persistence (force-stop -> relaunch) ==="
adb -s $Device shell am force-stop $pkg
Start-Sleep -Seconds 2
adb -s $Device shell am start -n $activity | Out-Null
Start-Sleep -Seconds 6
Send-Probe @("--es", "cmd", "heartbeat")
Start-Sleep -Milliseconds 500

# Pull exported Binary STL files from emulator and run independent Python half-edge topology verification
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
$stlManifold = (@($lines | Select-String 'ExportSTL valid=true manifold=true openEdges=0 nonManifoldEdges=0')).Count
$restored = (@($lines | Select-String 'RestoredStore mode=WORKSHOP .*unlocked=12 .*customWorkshop=true')).Count
$uploadCount = (@($lines | Select-String 'ShadowUpload ')).Count
$fatals = (@($lines | Select-String 'FATAL EXCEPTION|\bANR\b|Exception:')).Count

Write-Host "=== Final 2K & Drag-Solve Summary: dragLocked=$dragLocked/12 stlManifold=$stlManifold restored=$restored uploads=$uploadCount fatals=$fatals ==="
if ($dragLocked -lt 12 -or $stlManifold -lt 4 -or $restored -lt 1 -or $uploadCount -lt 5 -or $fatals -gt 0) {
    throw "Final regression gate failed: dragLocked=$dragLocked stlManifold=$stlManifold restored=$restored uploads=$uploadCount fatals=$fatals"
}
