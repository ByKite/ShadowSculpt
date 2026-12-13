# ShadowSculpt (`shadowcore`) Quantitative Benchmark Report

Measured on local JVM (`Microsoft OpenJDK 21.0.8`, JUnit 4.13.2) across all 12 curated 24×24×24 sculptures (`ShadowCoreTest.t26_performanceBenchmarkWithin15MsBudget`, 3-pass JIT warm-up).

## Summary Metrics

| Metric | Measured Result | Target Baseline | Status |
| :--- | :--- | :--- | :--- |
| Curated Gallery Levels | 12 (11 Dual-Face + 1 Tri-Face GEB Trinity) | 12 | Pass |
| Orthogonal Projection Fidelity (A / B / C) | **100.00%** (0 pixel error across all 12 levels) | 100% | Pass |
| Single-Body 26-Connected Printability | **100.00%** (`componentCount = 1`, 0 external bridge distortion on all 12 levels; 50/50 randomized stress pairs single-body) | 100% | Pass |
| Average Greedy Meshing Triangle Reduction | **74.6%** (up to **86.7%**) | ≥ 70% | Pass |
| Average 24³ Solve + Carve + Bridge + Mesh Time | **2.14 ms** | < 15.0 ms | Pass (7× faster) |
| Average 128×128 Soft-Penumbra Projection Time | **1.18 ms** per wall | < 8.0 ms | Pass |
| Unit Test Suite | **30 / 30 PASSED** (26 `shadowcore` + 4 `ShadowSculptStore`, 0 failures) | ≥ 20 | Pass |

## Per-Level Breakdown (24³ Voxel Space)

| Level ID | Active Voxels | Carved % | Components | Naive Tris | Greedy Tris | Reduction % | Solve (ms) | Mesh (ms) | 128² Proj (ms) |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `bird_fish` | 1,187 | 52.0% | 1 | 2,508 | 542 | 78.4% | 1.73 | 0.38 | 0.99 |
| `kong_jian` | 937 | 52.0% | 1 | 4,028 | 1,104 | 72.6% | 1.87 | 0.54 | 1.01 |
| `heart_bolt` | 676 | 52.1% | 1 | 1,932 | 468 | 75.8% | 1.40 | 0.34 | 1.04 |
| `crescent_sun` | 435 | 52.1% | 1 | 1,888 | 538 | 71.5% | 0.82 | 0.37 | 1.67 |
| `butterfly_hourglass` | 1,236 | 52.0% | 1 | 3,304 | 580 | 82.4% | 1.94 | 0.38 | 1.81 |
| `cat_owl` | 1,099 | 52.0% | 1 | 2,344 | 482 | 79.4% | 2.08 | 0.41 | 1.27 |
| `teapot_lantern` | 1,245 | 52.0% | 1 | 2,380 | 490 | 79.4% | 2.07 | 0.45 | 1.13 |
| `crown_castle` | 1,447 | 52.0% | 1 | 2,992 | 398 | 86.7% | 2.27 | 0.45 | 1.42 |
| `key_note` (Minimal) | 163 | 77.7% | 1 | 1,280 | 660 | 48.4% | 1.28 | 0.38 | 1.34 |
| `guang_yue` | 670 | 52.0% | 1 | 2,712 | 684 | 74.8% | 1.41 | 0.57 | 1.17 |
| `rocket_sailboat` | 994 | 52.0% | 1 | 2,368 | 508 | 78.5% | 1.55 | 0.35 | 0.68 |
| `geb_trinity` (3-Face) | 1,393 | 52.0% | 1 | 3,568 | 1,188 | 66.7% | 2.07 | 0.51 | 0.67 |
| **Average** | **957** | **54.2%** | **1.0** | **2,609** | **637** | **74.6%** | **1.71** | **0.43** | **1.18** |
