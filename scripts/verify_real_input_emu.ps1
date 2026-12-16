param(
    [string]$Device = "emulator-5554",
    [string]$OutDir = "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\_evidence\real_input"
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$pkg = "com.bykite.shadowsculpt"
$activity = "$pkg/.LaunchActivity"
$logPath = Join-Path $OutDir "real_input_logcat.txt"
$reportPath = Join-Path $OutDir "REAL_INPUT_REPORT.md"

function Capture-Shot([string]$Name) {
    $dest = Join-Path $OutDir $Name
    pico-cli capture screenshot -d $Device --spatial --size 2560x1440 --replace -o $dest | Out-Null
    if (-not (Test-Path $dest) -or ((Get-Item $dest).Length -lt 30000)) {
        throw "Screenshot failed: $dest"
    }
    Write-Host ("Captured {0} ({1:N0} B)" -f $Name, (Get-Item $dest).Length)
}

function Click-UiText([string]$Label) {
    $res = pico-cli interact act --package $pkg -d $Device --text $Label --action click --refresh never --format json 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0 -or $res -notmatch '"tool_status"\s*:\s*"SUCCESS"') {
        throw "Real UI click failed for '$Label': $res"
    }
    Write-Host "Real UI click OK: $Label"
}

function Click-UiContains([string]$MatchText) {
    $raw = pico-cli interact query --package $pkg -d $Device --compact --format json | Out-String
    $json = $raw | ConvertFrom-Json
    $ctrl = $json.data.controls | Where-Object { $_.name -like "*$MatchText*" } | Select-Object -First 1
    if (-not $ctrl) {
        throw "Could not find live control matching '*$MatchText*' in interact.query"
    }
    $actId = ($ctrl.actions | Where-Object { $_.key -eq "click" } | Select-Object -First 1).id
    if (-not $actId) { $actId = 16 }
    $res = pico-cli interact perform --package $pkg -d $Device --node $ctrl.node --action-id $actId --format json 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0 -or $res -notmatch '"tool_status"\s*:\s*"SUCCESS"') {
        throw "Real UI perform failed for '$MatchText' (node=$($ctrl.node)): $res"
    }
    Write-Host "Real UI perform OK: $($ctrl.name) (node=$($ctrl.node))"
}

function Inject-Drag([string]$Source, [string]$JsonPoints, [string]$Tag) {
    $tmp = Join-Path $OutDir "drag_$Tag.json"
    Set-Content -Path $tmp -Value $JsonPoints -Encoding Ascii
    $argsList = @("emulator", "input", "drag", $tmp, "--source", $Source, "--hold-before-ms", "100", "--hold-after-ms", "100", "--format", "json")
    if ($Source -eq "controller") { $argsList += @("--hand", "right") }
    $res = & pico-cli @argsList 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) {
        throw "Real drag ($Source/$Tag) failed: $res"
    }
    Write-Host "Real $Source drag OK ($Tag)"
}

Write-Host "=== ShadowSculpt v2.0 Zero-Debug-Probe Real Spatial Input Verification ==="
# Start with the bird/fish exhibit selected, at the default camera pose.
adb -s $Device shell am force-stop $pkg
Start-Sleep -Seconds 1

# Start clean app (NO DEBUG_PROBE broadcasts anywhere in this script!)
adb -s $Device shell am start -n $activity | Out-Null
Start-Sleep -Seconds 10
Capture-Shot "00_clean_launch.png"

# 1. Real Controller Tap directly on the 3D Hero Sculpture -> 90-deg Magic Morph
Write-Host "[1/6] Real controller tap on 3D hero sculpture (0.50, 0.50)..."
pico-cli emulator input tap --source controller --hand right --x 0.50 --y 0.50 --hold-ms 90 --format json | Out-Null
Start-Sleep -Milliseconds 3000
Capture-Shot "01_after_real_tap_morph90.png"

# 2. Real UI Click '打乱寻影' + Real Controller Drag + Real Eye-Hand Drag on 3D Stage
Write-Host "[2/6] Real UI click '打乱寻影' + controller & eye_hand spatial drags..."
Click-UiContains "toolbar_more"
Click-UiContains "toolbar_scramble"
Start-Sleep -Milliseconds 1200
Capture-Shot "02_after_real_click_scramble.png"

Inject-Drag "controller" '[{"x":0.56,"y":0.46,"atMs":0},{"x":0.51,"y":0.49,"atMs":180},{"x":0.45,"y":0.53,"atMs":420}]' "ctrl_solve"
Start-Sleep -Milliseconds 1200

pico-cli emulator input mode eye_hand --format json | Out-Null
Start-Sleep -Milliseconds 400
Inject-Drag "eye_hand" '[{"x":0.53,"y":0.48,"atMs":0},{"x":0.49,"y":0.50,"atMs":220},{"x":0.46,"y":0.52,"atMs":440}]' "eyehand_rotate"
Start-Sleep -Milliseconds 1200
Capture-Shot "03_after_real_controller_and_eyehand_drag.png"

# 3. Real UI Click '对准 0°' -> verifies lock + SHADOW_LOCK_CHORD audio cue
Write-Host "[3/6] Real UI click '对准 0°' -> verifying lock chord..."
Click-UiContains "toolbar_align_0"
Start-Sleep -Milliseconds 1200

# 4. Real UI Click '15秒导览' -> watch Beats 1..2 -> interrupt with real controller drag
Write-Host "[4/6] Real UI click '15秒导览' -> verifying Beat progression & drag interrupt..."
Click-UiContains "toolbar_tour_15s"
Start-Sleep -Milliseconds 3600
Capture-Shot "04_tour_running_beat2.png"

Inject-Drag "controller" '[{"x":0.48,"y":0.50,"atMs":0},{"x":0.56,"y":0.49,"atMs":320}]' "ctrl_interrupt_tour"
Start-Sleep -Milliseconds 900

# 5. Real UI Workshop flow: Switch to Workshop -> Mirror X -> real drag paint on Canvas A -> Topology Drawer -> STL Export
Write-Host "[5/6] Real UI Workshop flow (Mirror X + Canvas A drag + Drawer toggle + STL export)..."
Click-UiContains "toolbar_mode_workshop"
Start-Sleep -Milliseconds 2400
Click-UiContains "workshop_mirror_x"
Start-Sleep -Milliseconds 500

# Drag across Left Planar Canvas A (normalized viewport at default pose)
Inject-Drag "controller" '[{"x":0.136,"y":0.47,"atMs":0},{"x":0.16,"y":0.50,"atMs":180},{"x":0.185,"y":0.52,"atMs":360}]' "canvas_a_mirror_stroke"
Start-Sleep -Milliseconds 1000

Click-UiContains "topology_drawer_toggle"
Start-Sleep -Milliseconds 700
Click-UiContains "export_stl_btn"
Start-Sleep -Milliseconds 1200
Capture-Shot "05_workshop_mirror_drawer_stl_real_ui.png"

# 6. Real UI Sound Mute toggle -> restore eye_hand mode
Write-Host "[6/6] Real UI sound mute toggle + restore eye_hand..."
Click-UiContains "toolbar_sound"
Start-Sleep -Milliseconds 400
Click-UiContains "toolbar_sound"
Start-Sleep -Milliseconds 400
pico-cli emulator input mode eye_hand --format json | Out-Null

# Collect and verify filtered logcat
adb -s $Device logcat -d --pid=$(adb -s $Device shell pidof $pkg) -v threadtime -s "ShadowSculpt:E" "AndroidRuntime:E" | Set-Content -Path $logPath -Encoding UTF8
$lines = Get-Content -LiteralPath $logPath

$probeCount = (@($lines | Select-String "PROBE_STATE")).Count
$tapEvents = (@($lines | Select-String "INPUT_EVENT src=(spatial_tap|pointer_tap)")).Count
$dragEvents = (@($lines | Select-String "INPUT_EVENT src=(spatial_drag|pointer_drag)")).Count
$dragSolve = $lines | Select-String 'INPUT_EVENT src=(pointer_drag|spatial_drag) phase=end' | Select-Object -First 1
$calibrated = $null -ne $dragSolve -and $dragSolve.Line -match "locked=true"
$morphCount = (@($lines | Select-String "Action magicMorph90")).Count
$tourStarts = (@($lines | Select-String "TourStarted")).Count
$tourBeats = (@($lines | Select-String "TourBeat step=")).Count
$tourStops = (@($lines | Select-String "TourStopped")).Count
$lockChords = (@($lines | Select-String "AUDIO_CUE cue=SHADOW_LOCK_CHORD")).Count
$morphAudio = (@($lines | Select-String "AUDIO_CUE cue=MORPH_SWOOSH")).Count
$paintRebuilds = (@($lines | Select-String "paint\(A,")).Count
$stlExports = (@($lines | Select-String "ExportSTL valid=true manifold=true shells=1 openEdges=0 nonManifoldEdges=0")).Count
$muteToggles = (@($lines | Select-String "Action soundMuted=")).Count
$fatals = (@($lines | Select-String "FATAL EXCEPTION|AndroidRuntime|Exception:")).Count

$passed = (
    $probeCount -eq 0 -and
    $tapEvents -ge 1 -and
    $dragEvents -ge 2 -and
    $calibrated -and
    $morphCount -ge 1 -and
    $tourStarts -ge 1 -and
    $tourBeats -ge 2 -and
    $tourStops -ge 1 -and
    $lockChords -ge 1 -and
    $morphAudio -ge 1 -and
    $paintRebuilds -ge 1 -and
    $stlExports -ge 1 -and
    $muteToggles -ge 2 -and
    $fatals -eq 0
)
$status = if ($passed) { "PASS" } else { "FAIL" }

$bt = '`'
@(
    "# ShadowSculpt v2.0 Zero-Debug-Probe Real Spatial Input Report"
    ""
    "- **Result**: **$status**"
    "- **Device**: ${bt}$Device${bt} (PICO Emulator 6.3.0; real ${bt}pico-cli interact${bt} + ${bt}pico-cli emulator input${bt} controller & eye_hand)"
    "- **Debug Probe Mutations Used**: ${bt}$probeCount${bt} (strictly 0)"
    "- **Spatial Tap Events (`INPUT_EVENT src=spatial_tap`)**: ${bt}$tapEvents${bt} (90° Magic Morph triggered: ${bt}$morphCount${bt})"
    "- **Spatial Drag Events (`INPUT_EVENT src=spatial_drag|pointer_drag`)**: ${bt}$dragEvents${bt} (controller + eye_hand)"
    "- **First drag returned to target** $calibrated"
    "- **15s Magic Tour Lifecycle**: starts=${bt}$tourStarts${bt}, beats=${bt}$tourBeats${bt}, drag-interrupted stops=${bt}$tourStops${bt}"
    "- **Live Spatial AudioTrack Cues (`AUDIO_CUE`)**: lock_chord=${bt}$lockChords${bt}, morph_swoosh=${bt}$morphAudio${bt}, mute_toggles=${bt}$muteToggles${bt}"
    "- **Workshop Real Canvas Ink Changes (`paint(A,...)`)**: ${bt}$paintRebuilds${bt}"
    "- **Watertight Single-Shell Binary STL Export via Real UI Button**: ${bt}$stlExports${bt}"
    "- **Fatal / Exception / ANR Count**: ${bt}$fatals${bt}"
    "- **Captures**: ${bt}00_clean_launch.png${bt}, ${bt}01_after_real_tap_morph90.png${bt}, ${bt}02_after_real_click_scramble.png${bt}, ${bt}03_after_real_controller_and_eyehand_drag.png${bt}, ${bt}04_tour_running_beat2.png${bt}, ${bt}05_workshop_mirror_drawer_stl_real_ui.png${bt}"
) | Set-Content -Path $reportPath -Encoding UTF8

Write-Host "=== Real Input Report ($status): probes=$probeCount tap=$tapEvents drag=$dragEvents tour=$tourStarts/$tourBeats/$tourStops lockAudio=$lockChords paint=$paintRebuilds stl=$stlExports fatals=$fatals ==="
if (-not $passed) {
    Write-Host "--- LOGCAT DUMP ---"
    Get-Content $logPath | Select-Object -Last 60
    throw "Real spatial input certification failed!"
}
