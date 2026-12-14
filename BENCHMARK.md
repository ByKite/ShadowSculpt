# ShadowSculpt (`shadowcore`) Quantitative Benchmark Report — v1.1.0

Measured on local JVM (`OpenJDK 17.0.20.1`, JUnit 4.13.2) across all 13 curated 24×24×24 sculptures (`ShadowCoreTest.t26_performanceBenchmarkWithin15MsBudget` & `t59_interactiveFrameJvmBudget`, 3-pass JIT warm-up) under **strict 6-neighbor face-adjacent connectivity, 2×2×2 2-manifold pinch elimination, overhang-aware printability carving, 27-neighbor vertex AO baking, and T-junction-free conformal Greedy Meshing**.

## Summary Metrics (v1.1.0)

| Metric | Measured Result | Target Baseline | Status |
| :--- | :--- | :--- | :--- |
| Curated Gallery Exhibits | **13** (11 Dual-Face + 2 Tri-Face: #12 `geb_trinity` & #13 literal `G · E · B` `geb_monogram` with `0` external bridges) | ≥ 12 | Pass |
| Discrete Orthogonal Projection Fidelity (A / B / C at aligned pose) | **100.00%** (0 pixel error across all `13 × 3 = 39` curated exhibit × carving mode combinations) | 100% | Pass |
| Strict 6-Neighbor Single-Solid + 2-Manifold Topology Rate | **100.00%** (`comp6 = 1`, `0` non-manifold edges, `0` non-manifold vertices across all `13 × 3 = 39` curated + all `19 × 19 × 3 = 1,083` workshop stamp combinations + `50 / 50` auto-aligned randomized pairs) | 100% | Pass |
| Binary STL Half-Edge Watertight Validation (JVM) | **100.00%** on all `13 × 3 = 39` curated levels, **100% (`1,083 / 1,083`)** of workshop stamp combinations, and `50 / 50` randomized pairs (`0` open boundary edges, `0` non-manifold edges, `0` degenerate tris, positive enclosed volume) | 100% | Pass |
| Average Conformal Greedy Meshing Triangle Reduction (T-Junction-Free) | **68.5%** (peak **81.5%** on `geb_trinity`; up from v1.0's 66.5% while preserving zero T-junctions) | ≥ 65% conformal | Pass |
| Printability Overhang Reduction (`MINIMAL_ILLUSION`) | **1,848 → 340 (`-81.6%`)** unsupported overhang voxels across curated levels at 100% projection fidelity | ≥ 50% reduction | Pass |
| Average 24³ Solve + 2-Manifold Carve + Conformal Mesh + AO (JVM / Emulator ART) | **2.35 ms** JVM (`1.74 ms` solve + `0.61 ms` mesh + 27-neighbor vertex AO); Emulator ART 30-min soak `Rebuild` (`59` samples): min **10.6 ms** / avg **21.83 ms** / max **96.51 ms** | < 15.0 ms JVM | Pass |
| Adaptive Dual-Tier Projection (`FAST_96` / `HQ_256`) | JVM `FAST_96`: **0.378 ms/frame** (`128²` reference avg **0.39 ms/wall**). Emulator ART 30-min soak: `FAST_96` (`2,251` samples) render avg **3.97 ms**, total P50 **43.19 ms** / P95 **147.76 ms** / max **708.24 ms**; settled `HQ_256` (`115` samples) render avg **19.8 ms**, total P50 **232.85 ms** / P95 **750.07 ms** (not physical headset motion-to-photon latency) | < 8.0 ms JVM | Pass |
| Independent Python STL Half-Edge Audit (`docs/STL_TOPOLOGY_REPORT.md`) | **14 / 14 PASS** on raw `.stl` binaries pulled from `emulator-5554` (all 13/13 curated exhibits + 1 Workshop custom; `shells=1`, `0` open edges, `0` non-manifold edges, `0` degenerate/inverted tris, `minZ=0.000 mm`) | 100% Watertight | Pass |
| Zero-Debug-Probe Real Spatial Input Verification (`docs/REAL_INPUT_REPORT.md`) | **PASS** (`0` debug probes; `2` real spatial taps triggering 90° morph, `4` real controller + eye-hand drags, `15s` tour drag-interruption, `5` live `AudioTrack` lock cues + `2` mute toggles, `1` real UI STL export, `0` fatals) | 0 probes, 0 fatal | Pass |
| 30-Minute Emulator Continuous Soak (`soak_evidence/SOAK_SUMMARY.md`) | **PASS** (`1830s`, `2,886` streaming logcat lines, same PID `23413→23413`, `0` fatals, `221` probes / `80` revisions / `0` manifold defects, `dragLocked=7` / `morph90=7` / `tour=6` / `audio_cues=113` / `STL+JSON=6/6`, PSS `230.7–250.7 MB`, avg `243.3 MB`) | ≥ 1800s, 0 fatal | Pass |
| Unit Test Suite | **67 / 67 PASSED** (`42` `ShadowCoreTest` + `24` `ShadowSculptStoreTest` + `1` `GalleryAcousticSynthTest`, `0` failures) | ≥ 46 | Pass |

## Per-Exhibit Breakdown (24³ Voxel Space, Strict 2-Manifold Conformal Mesh + Vertex AO)

| Exhibit ID | Active Voxels | Carved % | 6-Conn Comps | Non-Manifold Edges/Verts | Naive Tris | Conformal Greedy Tris | Reduction % | Solve (ms) | Mesh (ms) | 128² Proj (ms) |
| :--- | ---: | ---: | ---: | :---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `bird_fish` | 933 | 54.1% | 1 | 0 / 0 | 3,160 | 1,158 | 63.4% | 1.75 | 0.66 | 0.34 |
| `kong_jian` | 932 | 53.0% | 1 | 0 / 0 | 4,508 | 1,446 | 67.9% | 1.87 | 0.68 | 0.45 |
| `heart_bolt` | 804 | 43.0% | 1 | 0 / 0 | 2,248 | 666 | 70.4% | 1.58 | 0.67 | 0.42 |
| `crescent_sun` | 536 | 43.0% | 1 | 0 / 0 | 2,268 | 752 | 66.8% | 1.22 | 0.53 | 0.41 |
| `butterfly_hourglass` | 1,098 | 58.0% | 1 | 0 / 0 | 3,540 | 930 | 73.7% | 1.91 | 0.54 | 0.35 |
| `cat_owl` | 1,082 | 58.0% | 1 | 0 / 0 | 4,024 | 1,170 | 70.9% | 1.85 | 0.59 | 0.49 |
| `teapot_lantern` | 1,084 | 58.0% | 1 | 0 / 0 | 3,100 | 932 | 69.9% | 2.37 | 0.66 | 0.35 |
| `crown_castle` | 1,158 | 58.0% | 1 | 0 / 0 | 3,340 | 684 | 79.5% | 1.83 | 0.55 | 0.36 |
| `key_note` (Minimal) | 265 | 63.7% | 1 | 0 / 0 | 1,564 | 1,002 | 35.9% | 1.82 | 0.57 | 0.31 |
| `guang_yue` | 796 | 43.0% | 1 | 0 / 0 | 3,168 | 1,078 | 66.0% | 1.33 | 0.56 | 0.45 |
| `rocket_sailboat` | 934 | 54.9% | 1 | 0 / 0 | 3,260 | 828 | 74.6% | 2.11 | 0.61 | 0.41 |
| `geb_trinity` (3-Face) | 1,220 | 58.0% | 1 | 0 / 0 | 3,248 | 600 | 81.5% | 1.79 | 0.47 | 0.32 |
| `geb_monogram` (3-Face `G·E·B`) | 518 | 43.0% | 1 | 0 / 0 | 2,544 | 756 | 70.3% | 1.14 | 0.82 | 0.42 |
| **Average (13 Exhibits)** | **874** | **53.2%** | **1.0** | **0 / 0** | **3,075** | **923** | **68.5%** | **1.74** | **0.61** | **0.39** |

> **Scope note**: All metrics above are measured on local JVM (`OpenJDK 17.0.20.1`) and PICO Emulator 6.3.0 (`emulator-5554`). Physical PICO headset frame times, optical wearing ergonomics, and physical 3D-printer slicing/printing have not been executed yet.
