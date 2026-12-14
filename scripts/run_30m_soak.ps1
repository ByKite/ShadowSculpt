param(
    [string]$Device = "emulator-5554",
    [int]$DurationSeconds = 1830,
    [int]$IntervalSeconds = 30,
    [string]$OutDir = "D:\myStudy\AndroidProjects\pico-space-2026\ShadowSculpt\soak_evidence"
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$pkg = "com.bykite.shadowsculpt"
$activity = "$pkg/.LaunchActivity"
$probe = "$pkg.DEBUG_PROBE"
$csvPath = Join-Path $OutDir "soak_metrics.csv"
$logPath = Join-Path $OutDir "soak_logcat.txt"
$summaryPath = Join-Path $OutDir "SOAK_SUMMARY.md"

function Send-Probe([string[]]$ExtraArgs) {
    $cmd = @("-s", $Device, "shell", "am", "broadcast", "-a", $probe, "-p", $pkg) + $ExtraArgs
    & adb @cmd | Out-Null
}

function Get-AppPid {
    $raw = (& adb -s $Device shell pidof $pkg 2>$null | Out-String).Trim()
    if (-not $raw) { return "" }
    return ($raw -split '\s+')[0]
}

function Get-TotalPssKb {
    $lines = & adb -s $Device shell dumpsys meminfo $pkg 2>$null
    $totalLine = $lines | Select-String -Pattern "TOTAL PSS:|TOTAL\s+\d+" | Select-Object -First 1
    if ($totalLine -and ($totalLine.Line -match '(\d{4,})')) {
        return [int]$Matches[1]
    }
    return -1
}

function Capture-Shot([string]$FileName) {
    $dest = Join-Path $OutDir $FileName
    pico-cli capture screenshot -d $Device --spatial --size 1920x1080 --replace -o $dest | Out-Null
    if (-not (Test-Path $dest) -or ((Get-Item $dest).Length -lt 10000)) {
        throw "Soak screenshot failed: $dest"
    }
}

Write-Host "=== Starting ShadowSculpt Soak Test ($DurationSeconds s on $Device) ==="
adb -s $Device get-state | Out-Null
adb -s $Device shell am force-stop $pkg
Start-Sleep -Seconds 1
adb -s $Device logcat -c
# Stream filtered logcat continuously from t=0s to t=DurationSeconds so Android's ring buffer never truncates early cycles
if (Test-Path $logPath) { Remove-Item -Force $logPath }
$logErrPath = Join-Path $OutDir "soak_logcat.err"
$logProc = Start-Process -FilePath "adb" -ArgumentList @("-s", $Device, "logcat", "-v", "threadtime", "-s", "ShadowSculpt:E", "AndroidRuntime:E") -RedirectStandardOutput $logPath -RedirectStandardError $logErrPath -NoNewWindow -PassThru
Start-Sleep -Milliseconds 500
try {
adb -s $Device shell am start -n $activity | Out-Null
Start-Sleep -Seconds 8
Send-Probe @("--es", "cmd", "reset_progress")
Start-Sleep -Seconds 2

$startPid = Get-AppPid
if (-not $startPid) { throw "Failed to resolve initial PID for $pkg" }
Write-Host "Initial PID: $startPid"

Capture-Shot "soak_start.png"
"elapsed_sec,timestamp,pid,total_pss_kb,action,pid_match" | Set-Content -Path $csvPath -Encoding UTF8

$startTime = Get-Date
$midCaptured = $false
$cycle = 0
$pidMismatches = 0
$pssReadings = New-Object System.Collections.Generic.List[int]

$materials = @("PLASTER", "GILDED_BRONZE", "CELADON_JADE", "OBSIDIAN")
$carvings = @("SCULPTED", "MINIMAL_ILLUSION", "FULL_HULL")
$stamps = @("bird", "fish", "kong", "jian", "heart", "bolt", "sun", "crescent", "rocket", "sailboat")

while ($true) {
    $elapsed = [int]((Get-Date) - $startTime).TotalSeconds
    if ($elapsed -ge $DurationSeconds) { break }

    $actionName = ""
    switch ($cycle % 8) {
        0 {
            $lvl = ($cycle / 8) % 12
            $actionName = "level_${lvl}_drag_solve"
            Send-Probe @("--es", "cmd", "mode", "--es", "value", "PUZZLE")
            Send-Probe @("--es", "cmd", "level", "--ei", "idx", "$lvl", "--ez", "scrambled", "true")
            Start-Sleep -Milliseconds 600
            Send-Probe @("--es", "cmd", "drag_solve", "--ei", "steps", "12")
        }
        1 {
            $actionName = "morph90"
            Send-Probe @("--es", "cmd", "morph90")
            Start-Sleep -Milliseconds 1500
        }
        2 {
            $mat = $materials[$cycle % $materials.Count]
            $actionName = "material_$mat"
            Send-Probe @("--es", "cmd", "material", "--es", "value", $mat)
            Send-Probe @("--es", "cmd", "angles", "--ef", "yaw", "45", "--ef", "pitch", "15", "--ef", "roll", "0")
        }
        3 {
            $carve = $carvings[$cycle % $carvings.Count]
            $actionName = "carving_$carve"
            Send-Probe @("--es", "cmd", "carving", "--es", "value", $carve)
            Send-Probe @("--es", "cmd", "align")
        }
        4 {
            $actionName = "turntable_toggle"
            Send-Probe @("--es", "cmd", "turntable")
        }
        5 {
            $sA = $stamps[$cycle % $stamps.Count]
            $sB = $stamps[($cycle + 3) % $stamps.Count]
            $actionName = "workshop_${sA}_${sB}"
            Send-Probe @("--es", "cmd", "mode", "--es", "value", "WORKSHOP")
            Send-Probe @("--es", "cmd", "stamp", "--es", "face", "A", "--es", "id", $sA)
            Send-Probe @("--es", "cmd", "stamp", "--es", "face", "B", "--es", "id", $sB)
            Send-Probe @("--es", "cmd", "paint", "--es", "face", "A", "--ei", "col", "12", "--ei", "row", "0")
            Send-Probe @("--es", "cmd", "auto_align")
            Send-Probe @("--es", "cmd", "undo")
            Send-Probe @("--es", "cmd", "redo")
        }
        6 {
            $actionName = "tri_axis_geb"
            Send-Probe @("--es", "cmd", "mode", "--es", "value", "PUZZLE")
            Send-Probe @("--es", "cmd", "level", "--ei", "idx", "11", "--ez", "scrambled", "false")
            Send-Probe @("--es", "cmd", "material", "--es", "value", "CELADON_JADE")
        }
        7 {
            $actionName = "export_roundtrip"
            Send-Probe @("--es", "cmd", "export_stl")
            Send-Probe @("--es", "cmd", "export_json")
            Send-Probe @("--es", "cmd", "import_json")
        }
    }

    Send-Probe @("--es", "cmd", "heartbeat")
    $curPid = Get-AppPid
    $pssKb = Get-TotalPssKb
    if ($pssKb -gt 0) { $pssReadings.Add($pssKb) }
    $pidMatch = ($curPid -eq $startPid)
    if (-not $pidMatch) { $pidMismatches++ }

    $ts = (Get-Date).ToString("yyyy-MM-ddTHH:mm:ss")
    "$elapsed,$ts,$curPid,$pssKb,$actionName,$pidMatch" | Add-Content -Path $csvPath -Encoding UTF8
    Write-Host ("[{0,4}s / {1}s] pid={2} (match={3}) pss={4} KB action={5}" -f $elapsed, $DurationSeconds, $curPid, $pidMatch, $pssKb, $actionName)

    if (-not $midCaptured -and $elapsed -ge ($DurationSeconds / 2)) {
        Capture-Shot "soak_mid.png"
        $midCaptured = $true
    }

    $cycle++
    $remaining = $DurationSeconds - [int]((Get-Date) - $startTime).TotalSeconds
    if ($remaining -le 0) { break }
    Start-Sleep -Seconds ([Math]::Min($IntervalSeconds, $remaining))
}

$totalElapsed = [int]((Get-Date) - $startTime).TotalSeconds
$endPid = Get-AppPid
Capture-Shot "soak_end.png"
Send-Probe @("--es", "cmd", "reset_progress")
Start-Sleep -Seconds 2
} finally {
    if ($logProc -and -not $logProc.HasExited) {
        try { Stop-Process -Id $logProc.Id -Force -ErrorAction SilentlyContinue } catch {}
    }
    Start-Sleep -Milliseconds 500
    if (Test-Path $logErrPath) { Remove-Item -Force $logErrPath -ErrorAction SilentlyContinue }
}

if (-not (Test-Path $logPath) -or ((Get-Item $logPath).Length -lt 100)) {
    throw "Streaming logcat capture failed or empty: $logPath"
}
$fatalMatches = (Select-String -Path $logPath -Pattern "FATAL EXCEPTION|AndroidRuntime|Exception:" -SimpleMatch:$false | Measure-Object).Count
$probeLines = Select-String -Path $logPath -Pattern "PROBE_STATE" -SimpleMatch
$probeCount = ($probeLines | Measure-Object).Count
$stlOkCount = (Select-String -Path $logPath -Pattern "ExportSTL valid=true manifold=true openEdges=0 nonManifoldEdges=0" -SimpleMatch | Measure-Object).Count
$jsonOkCount = (Select-String -Path $logPath -Pattern "ExportJSON ok=true" -SimpleMatch | Measure-Object).Count
$importOkCount = (Select-String -Path $logPath -Pattern "ImportJSON ok=true" -SimpleMatch | Measure-Object).Count
$dragSolveLocked = ($probeLines | Where-Object { $_.Line -match '\bcmd=drag_solve\b.*\blocked=true\b' } | Measure-Object).Count
$morph90Verified = ($probeLines | Where-Object { $_.Line -match '\bcmd=morph90\b.*\bmorph=(90|-90|0|180)\b' } | Measure-Object).Count
$morph90Settled = ($probeLines | Where-Object { $_.Line -match '\bcmd=heartbeat\b.*\byaw=90\.0\b' } | Measure-Object).Count
$undoVerified = ($probeLines | Where-Object { $_.Line -match '\bcmd=undo\b.*\bcanRedo=true\b' } | Measure-Object).Count
$redoVerified = ($probeLines | Where-Object { $_.Line -match '\bcmd=redo\b.*\bcanRedo=false\b' } | Measure-Object).Count
$alignReadbacks = ($probeLines | Where-Object { $_.Line -match '\bcmd=auto_align\b.*\bmanifold=true\b' } | Measure-Object).Count
$matReadbacks = ($probeLines | Where-Object { $_.Line -match '\bcmd=material\b' } | Measure-Object).Count
$carveReadbacks = ($probeLines | Where-Object { $_.Line -match '\bcmd=carving\b' } | Measure-Object).Count
$compFailures = ($probeLines | Where-Object { $_.Line -match 'comp=([02-9]|\d{2,})\b' } | Measure-Object).Count
$manifoldFailures = ($probeLines | Where-Object { $_.Line -match 'manifold=false\b|nmE=[1-9]|nmV=[1-9]' } | Measure-Object).Count
$distinctRevs = ($probeLines | ForEach-Object { if ($_.Line -match 'rev=(\d+)') { $Matches[1] } } | Select-Object -Unique | Measure-Object).Count

$uploadLines = Select-String -Path $logPath -Pattern "ShadowUpload " -SimpleMatch
$uploadTotals = @($uploadLines | ForEach-Object { if ($_.Line -match 'totalMs=([\d.]+)') { [double]$Matches[1] } })
$uploadCount = $uploadTotals.Count
$minUploadMs = if ($uploadCount -gt 0) { [math]::Round(($uploadTotals | Measure-Object -Minimum).Minimum, 2) } else { -1 }
$avgUploadMs = if ($uploadCount -gt 0) { [math]::Round(($uploadTotals | Measure-Object -Average).Average, 2) } else { -1 }
$maxUploadMs = if ($uploadCount -gt 0) { [math]::Round(($uploadTotals | Measure-Object -Maximum).Maximum, 2) } else { -1 }

$rebuildLines = Select-String -Path $logPath -Pattern "Rebuild reason=" -SimpleMatch
$rebuildTotals = @($rebuildLines | ForEach-Object { if ($_.Line -match 'ms=([\d.]+)') { [double]$Matches[1] } })
$rebuildCount = $rebuildTotals.Count
$minRebuildMs = if ($rebuildCount -gt 0) { [math]::Round(($rebuildTotals | Measure-Object -Minimum).Minimum, 2) } else { -1 }
$avgRebuildMs = if ($rebuildCount -gt 0) { [math]::Round(($rebuildTotals | Measure-Object -Average).Average, 2) } else { -1 }
$maxRebuildMs = if ($rebuildCount -gt 0) { [math]::Round(($rebuildTotals | Measure-Object -Maximum).Maximum, 2) } else { -1 }

$minPss = if ($pssReadings.Count -gt 0) { ($pssReadings | Measure-Object -Minimum).Minimum } else { -1 }
$maxPss = if ($pssReadings.Count -gt 0) { ($pssReadings | Measure-Object -Maximum).Maximum } else { -1 }
$avgPss = if ($pssReadings.Count -gt 0) { [int](($pssReadings | Measure-Object -Average).Average) } else { -1 }

$minFullCycle = if ($cycle -ge 8) { 1 } else { 0 }
$allPassed = (
    $totalElapsed -ge $DurationSeconds -and
    $pidMismatches -eq 0 -and
    $endPid -eq $startPid -and
    $fatalMatches -eq 0 -and
    $probeCount -ge $cycle -and
    $compFailures -eq 0 -and
    $manifoldFailures -eq 0 -and
    $distinctRevs -ge 2 -and
    $dragSolveLocked -ge $minFullCycle -and
    $morph90Verified -ge $minFullCycle -and
    $morph90Settled -ge $minFullCycle -and
    $undoVerified -ge $minFullCycle -and
    $redoVerified -ge $minFullCycle -and
    $alignReadbacks -ge $minFullCycle -and
    $matReadbacks -ge $minFullCycle -and
    $carveReadbacks -ge $minFullCycle -and
    $stlOkCount -ge $minFullCycle -and
    $jsonOkCount -ge $minFullCycle -and
    $importOkCount -ge $minFullCycle -and
    $uploadCount -ge $minFullCycle
)
$status = if ($allPassed) { "PASS" } else { "FAIL" }

$bt = '`'
$summaryLines = @(
    "# ShadowSculpt Emulator Soak Report (Self-Test Evidence)"
    ""
    "- **Result**: **$status**"
    "- **Device**: ${bt}$Device${bt} (PICO Emulator 6.3.0; emulator self-test, not physical headset)"
    "- **Duration**: ${bt}${totalElapsed}s${bt} (Target ${bt}${DurationSeconds}s${bt})"
    "- **Initial PID / Final PID**: ${bt}$startPid${bt} / ${bt}$endPid${bt} (PID mismatches: ${bt}$pidMismatches${bt})"
    "- **Filtered Logcat Fatal/Exception Count**: ${bt}$fatalMatches${bt} (${bt}soak_logcat.txt${bt})"
    "- **Verified Probe Readbacks**: ${bt}$probeCount${bt} total across ${bt}$cycle${bt} cycles (distinct revisions: ${bt}$distinctRevs${bt}, non-single-body: ${bt}$compFailures${bt}, manifold defects: ${bt}$manifoldFailures${bt})"
    "- **Verified State-Transition Readbacks**: ${bt}drag_solve_locked=$dragSolveLocked${bt}, ${bt}morph90_started=$morph90Verified${bt}, ${bt}morph90_settled_90deg=$morph90Settled${bt}, ${bt}material=$matReadbacks${bt}, ${bt}carving=$carveReadbacks${bt}, ${bt}auto_align_manifold=$alignReadbacks${bt}, ${bt}undo_canRedoTrue=$undoVerified${bt}, ${bt}redo_canRedoFalse=$redoVerified${bt}"
    "- **Export / Import Round-Trips**: Watertight 2-Manifold STL=${bt}$stlOkCount${bt}, JSON ok=${bt}$jsonOkCount${bt}, Import ok=${bt}$importOkCount${bt}"
    "- **Runtime Latency Telemetry (Emulator ART)**:"
    "  - ${bt}Rebuild${bt} (${bt}$rebuildCount${bt} samples): min ${bt}${minRebuildMs} ms${bt} / avg ${bt}${avgRebuildMs} ms${bt} / max ${bt}${maxRebuildMs} ms${bt}"
    "  - ${bt}ShadowUpload${bt} (render + GPU texture upload, ${bt}$uploadCount${bt} samples): min ${bt}${minUploadMs} ms${bt} / avg ${bt}${avgUploadMs} ms${bt} / max ${bt}${maxUploadMs} ms${bt}"
    "- **PSS Memory (KB)**: min ${bt}$minPss${bt} / avg ${bt}$avgPss${bt} / max ${bt}$maxPss${bt} (${bt}soak_metrics.csv${bt})"
    "- **Visual Captures**: ${bt}soak_start.png${bt}, ${bt}soak_mid.png${bt}, ${bt}soak_end.png${bt}"
)
$summaryLines | Set-Content -Path $summaryPath -Encoding UTF8

Write-Host "=== Soak finished ($status): elapsed=${totalElapsed}s pid=$startPid->$endPid probes=$probeCount revs=$distinctRevs dragLocked=$dragSolveLocked undo=$undoVerified redo=$redoVerified stlManifold=$stlOkCount import=$importOkCount uploads=$uploadCount fatal=$fatalMatches pss=${minPss}..${maxPss} KB ==="
if ($status -ne "PASS") {
    throw "Soak failed: status=$status elapsed=$totalElapsed fatal=$fatalMatches pidMismatches=$pidMismatches probes=$probeCount compFailures=$compFailures manifoldFailures=$manifoldFailures dragLocked=$dragSolveLocked morph90=$morph90Verified undo=$undoVerified redo=$redoVerified stl=$stlOkCount import=$importOkCount uploads=$uploadCount"
}
