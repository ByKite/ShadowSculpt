# ShadowSculpt (`shadowcore`) Quantitative Benchmark Report

Measured on local JVM (`Microsoft OpenJDK 21.0.8`, JUnit 4.13.2) across all 12 curated 24×24×24 sculptures (`ShadowCoreTest.t26_performanceBenchmarkWithin15MsBudget`, 3-pass JIT warm-up) under **strict 6-neighbor face-adjacent connectivity, 2×2×2 2-manifold pinch elimination, and T-junction-free conformal Greedy Meshing**.

## Summary Metrics

| Metric | Measured Result | Target Baseline | Status |
| :--- | :--- | :--- | :--- |
| Curated Gallery Levels | 12 (11 Dual-Face + 1 Tri-Face GEB Trinity) | 12 | Pass |
| Discrete Orthogonal Projection Fidelity (A / B / C at aligned pose) | **100.00%** (0 pixel error across all 12 levels × 3 carving modes) | 100% | Pass |
| Strict 6-Neighbor Single-Solid + 2-Manifold Topology Rate | **100.00%** (`comp6 = 1`, `0` non-manifold edges, `0` non-manifold vertices across all 12×3 curated + all non-empty combinations of the `19×19×3 = 1,083` workshop stamp matrix + 50/50 auto-aligned randomized pairs) | 100% | Pass |
| Binary STL Half-Edge Watertight Validation | **100.00%** on all 12×3 curated levels, strided (`>=50`) workshop stamp combinations, and 50 randomized pairs (`0` open boundary edges, `0` non-manifold edges, `0` degenerate tris, positive enclosed volume) | 100% | Pass |
| Average Conformal Greedy Meshing Triangle Reduction (T-Junction-Free) | **66.5%** (up to **81.6%** on `crown_castle`; trades ~3.5% triangle count vs initial 70% unconstrained target to eliminate all T-junctions) | ≥ 65% conformal (70% unconstrained baseline) | Pass |
| Average 24³ Solve + 2-Manifold Carve + Conformal Mesh Time (JVM) | **1.39–1.49 ms** (JVM JIT warm-up); PICO Emulator ART 30-min soak `Rebuild` (73 samples): **1.15–25.56 ms**, avg **6.81 ms** | < 15.0 ms JVM | Pass |
| Average 128×128 Soft-Penumbra Projection & Forced Upload Path | **0.63 ms** per wall (JVM); Emulator 30-min soak forced `ShadowUpload` path (733 samples): avg **77.15 ms** / P50 **69.90 ms** / P95 **119.50 ms** / max **258.85 ms** (CPU render avg **5.71 ms**, QEMU texture upload avg **71.43 ms**; not physical headset motion-to-photon latency) | < 8.0 ms JVM | Pass |
| Independent Python STL Half-Edge Audit (`docs/STL_TOPOLOGY_REPORT.md`) | **5 / 5 PASS** on raw `.stl` binaries pulled from `emulator-5554` (`shells=1`, `0` open edges, `0` non-manifold edges, `0` degenerate/inverted tris, `minZ=0.000 mm`) | 100% Watertight | Pass |
| 30-Minute Emulator Continuous Soak (`soak_evidence/SOAK_SUMMARY.md`) | **PASS** (`1830s`, unbroken streaming logcat `12:49:25–13:20:12`, same PID `13300`, `0` fatals, `221` probes / `0` manifold defects, `7/7` STL+JSON round-trips, PSS `239.4–259.3 MB`, avg `252.6 MB`) | ≥ 1800s, 0 fatal | Pass |
| Unit Test Suite | **46 / 46 PASSED** (29 `shadowcore` + 17 `ShadowSculptStore`, 0 failures) | ≥ 20 | Pass |

## Per-Level Breakdown (24³ Voxel Space, Strict 2-Manifold Conformal Mesh)

| Level ID | Active Voxels | Carved % | 6-Conn Comps | Non-Manifold Edges/Verts | Naive Tris | Conformal Greedy Tris | Reduction % | Solve (ms) | Mesh (ms) | 128² Proj (ms) |
| :--- | ---: | ---: | ---: | :---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `bird_fish` | 1,187 | 52.0% | 1 | 0 / 0 | 2,744 | 922 | 66.4% | 1.18 | 0.47 | 0.62 |
| `kong_jian` | 937 | 52.0% | 1 | 0 / 0 | 4,236 | 1,684 | 60.2% | 1.19 | 0.70 | 0.74 |
| `heart_bolt` | 676 | 52.1% | 1 | 0 / 0 | 1,928 | 660 | 65.8% | 0.71 | 0.39 | 0.69 |
| `crescent_sun` | 435 | 52.1% | 1 | 0 / 0 | 1,924 | 806 | 58.1% | 0.67 | 0.45 | 0.62 |
| `butterfly_hourglass` | 1,253 | 52.0% | 1 | 0 / 0 | 3,292 | 860 | 73.9% | 1.21 | 0.47 | 0.53 |
| `cat_owl` | 1,099 | 52.0% | 1 | 0 / 0 | 2,480 | 734 | 70.4% | 1.02 | 0.40 | 0.52 |
| `teapot_lantern` | 1,238 | 52.0% | 1 | 0 / 0 | 2,536 | 760 | 70.0% | 1.06 | 0.42 | 0.52 |
| `crown_castle` | 1,447 | 52.0% | 1 | 0 / 0 | 3,160 | 582 | 81.6% | 1.27 | 0.37 | 0.52 |
| `key_note` (Minimal) | 233 | 68.1% | 1 | 0 / 0 | 1,300 | 668 | 48.6% | 0.70 | 0.38 | 0.66 |
| `guang_yue` | 670 | 52.0% | 1 | 0 / 0 | 3,028 | 1,248 | 58.8% | 0.83 | 0.67 | 0.83 |
| `rocket_sailboat` | 994 | 52.0% | 1 | 0 / 0 | 2,676 | 798 | 70.2% | 1.04 | 0.47 | 0.73 |
| `geb_trinity` (3-Face) | 1,393 | 52.0% | 1 | 0 / 0 | 3,868 | 986 | 74.5% | 1.38 | 0.47 | 0.51 |
| **Average** | **964** | **53.4%** | **1.0** | **0 / 0** | **2,764** | **892** | **66.5%** | **1.02** | **0.47** | **0.63** |

> **Scope note**: All metrics above are measured on local JVM (and ART rebuild telemetry on PICO Emulator 6.3.0). Physical PICO headset frame times and physical 3D-printer slicing/printing have not been executed yet.
