# ShadowSculpt v1.1 Emulator Soak Report (Self-Test Evidence)

- **Result**: **PASS**
- **Device**: `emulator-5554` (PICO Emulator 6.3.0; emulator self-test, not physical headset)
- **Duration**: `1830s` (Target `1830s`)
- **Initial PID / Final PID**: `23413` / `23413` (PID mismatches: `0`)
- **Filtered Logcat Fatal/Exception Count**: `0` (`soak_logcat.txt`)
- **Verified Probe Readbacks**: `221` total across `57` cycles (distinct revisions: `80`, non-single-body: `0`, manifold defects: `0`)
- **Verified State-Transition Readbacks**: `drag_solve_locked=7`, `morph90_started=7`, `morph90_settled_90deg=7`, `material=13`, `carving=6`, `auto_align_manifold=6`, `undo_canRedoTrue=6`, `redo_canRedoFalse=6`, `magic_tour_starts=6`, `audio_cues=113`
- **Export / Import Round-Trips**: Watertight Single-Shell STL=`6`, JSON ok=`6`, Import ok=`6`
- **Decoupled Runtime Latency Telemetry (Emulator ART)**:
  - `Rebuild` (Visual Hull + Conformal STL + AO Display Mesh, `59` samples): min `10.6 ms` / avg `21.83 ms` / max `96.51 ms`
  - `ShadowUpload tier=FAST_96` (interactive staggered 1-wall update, `2251` samples): render avg `3.97 ms`, total P50 `43.19 ms` / P95 `147.76 ms` / max `708.24 ms`
  - `ShadowUpload tier=HQ_256` (settled multi-wall AA + depth penumbra, `115` samples): render avg `19.8 ms`, total P50 `232.85 ms` / P95 `750.07 ms` / max `1162.88 ms`
- **PSS Memory (KB)**: min `236281` / avg `249151` / max `256746` (`soak_metrics.csv`)
- **Visual Captures**: `soak_start.png`, `soak_mid.png`, `soak_end.png`
