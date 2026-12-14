# ShadowSculpt Emulator Soak Report (Self-Test Evidence)

- **Result**: **PASS**
- **Device**: `emulator-5554` (PICO Emulator 6.3.0; emulator self-test, not physical headset)
- **Duration**: `1830s` (Target `1830s`)
- **Initial PID / Final PID**: `13300` / `13300` (PID mismatches: `0`)
- **Filtered Logcat Fatal/Exception Count**: `0` (`soak_logcat.txt`)
- **Verified Probe Readbacks**: `221` total across `59` cycles (distinct revisions: `90`, non-single-body: `0`, manifold defects: `0`)
- **Verified State-Transition Readbacks**: `drag_solve_locked=8`, `morph90_started=8`, `morph90_settled_90deg=8`, `material=15`, `carving=7`, `auto_align_manifold=7`, `undo_canRedoTrue=7`, `redo_canRedoFalse=7`
- **Export / Import Round-Trips**: Watertight 2-Manifold STL=`7`, JSON ok=`7`, Import ok=`7`
- **Runtime Latency Telemetry (Emulator ART)**:
  - `Rebuild` (`73` samples): min `1.15 ms` / avg `6.81 ms` / max `25.56 ms`
  - `ShadowUpload` (render + GPU texture upload, `733` samples): min `40.7 ms` / avg `77.15 ms` / max `258.85 ms`
- **PSS Memory (KB)**: min `239413` / avg `252594` / max `259264` (`soak_metrics.csv`)
- **Visual Captures**: `soak_start.png`, `soak_mid.png`, `soak_end.png`
