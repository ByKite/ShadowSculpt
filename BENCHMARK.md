# ShadowSculpt (`shadowcore`) Quantitative Benchmark Report

Measured on local JVM (`Microsoft OpenJDK 21.0.8`, JUnit 4.13.2) across all 12 curated 24×24×24 sculptures (`ShadowCoreTest.t26_performanceBenchmarkWithin15MsBudget`, 3-pass JIT warm-up) under **strict 6-neighbor (face-adjacent) solid connectivity**.

## Summary Metrics

| Metric | Measured Result | Target Baseline | Status |
| :--- | :--- | :--- | :--- |
| Curated Gallery Levels | 12 (11 Dual-Face + 1 Tri-Face GEB Trinity) | 12 | Pass |
| Discrete Orthogonal Projection Fidelity (A / B / C at aligned pose) | **100.00%** (0 pixel error across all 12 levels) | 100% | Pass |
| Strict 6-Neighbor Face-Adjacent Single-Solid Rate | **100.00%** (`comp6 = 1`, zero vertex/edge-only floating specks on all 12 levels; 50/50 randomized stress pairs single-body) | 100% | Pass |
| Average Greedy Meshing Triangle Reduction | **76.4%** (up to **86.7%**) | ≥ 70% | Pass |
| Average 24³ Solve + 6-Connected Carve + Bridge + Mesh Time (JVM) | **0.86 ms** (emulator runtime rebuild: **2.1–26.1 ms** depending on cold/warm ART) | < 15.0 ms JVM | Pass |
| Average 128×128 Soft-Penumbra Projection Time (JVM) | **0.69 ms** per wall | < 8.0 ms | Pass |
| Unit Test Suite | **42 / 42 PASSED** (26 `shadowcore` + 16 `ShadowSculptStore`, 0 failures) | ≥ 20 | Pass |

## Per-Level Breakdown (24³ Voxel Space, Strict 6-Connectivity)

| Level ID | Active Voxels | Carved % | 6-Conn Comps | Naive Tris | Greedy Tris | Reduction % | Solve (ms) | Mesh (ms) | 128² Proj (ms) |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `bird_fish` | 1,187 | 52.0% | 1 | 2,556 | 566 | 77.9% | 0.68 | 0.23 | 0.64 |
| `kong_jian` | 937 | 52.0% | 1 | 4,116 | 1,036 | 74.8% | 0.70 | 0.33 | 0.88 |
| `heart_bolt` | 676 | 52.1% | 1 | 1,932 | 458 | 76.3% | 0.57 | 0.20 | 0.70 |
| `crescent_sun` | 435 | 52.1% | 1 | 1,908 | 526 | 72.4% | 0.35 | 0.22 | 0.67 |
| `butterfly_hourglass` | 1,253 | 52.0% | 1 | 3,292 | 578 | 82.4% | 0.71 | 0.22 | 1.11 |
| `cat_owl` | 1,099 | 52.0% | 1 | 2,368 | 496 | 79.1% | 0.68 | 0.21 | 0.66 |
| `teapot_lantern` | 1,245 | 52.0% | 1 | 2,380 | 490 | 79.4% | 0.72 | 0.22 | 0.62 |
| `crown_castle` | 1,447 | 52.0% | 1 | 2,992 | 398 | 86.7% | 0.87 | 0.20 | 0.70 |
| `key_note` (Minimal) | 197 | 73.0% | 1 | 1,360 | 524 | 61.5% | 0.36 | 0.20 | 0.60 |
| `guang_yue` | 670 | 52.0% | 1 | 2,888 | 814 | 71.8% | 0.50 | 0.27 | 0.63 |
| `rocket_sailboat` | 994 | 52.0% | 1 | 2,368 | 508 | 78.5% | 0.55 | 0.22 | 0.63 |
| `geb_trinity` (3-Face) | 1,393 | 52.0% | 1 | 3,968 | 970 | 75.6% | 0.83 | 0.29 | 0.47 |
| **Average** | **961** | **53.8%** | **1.0** | **2,677** | **614** | **76.4%** | **0.63** | **0.23** | **0.69** |
