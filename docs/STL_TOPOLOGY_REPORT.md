# Independent Binary STL Topology Verification Report

Parsed directly from raw `.stl` binary files pulled from `emulator-5554` (`/storage/emulated/0/Android/data/com.bykite.shadowsculpt/files/exports/stl/`) using an independent Python half-edge verifier (`scripts/verify_exported_stls.py`).

- **Overall Verdict**: **PASS (100% Watertight 2-Manifold)** (5/5 files passed)
- **Scope Note**: Geometry & half-edge watertight topology verified independently on exported Binary STL files; physical 3D printer slicing/printing not yet performed.

| STL File | Bytes | Verts / Edges / Tris | Shells | Open Edges | Non-Manifold Edges | Degen / Inverted | Euler `V-E+F` (Genus `g`) | Build-Plate `minZ` | Bounding Box (mm) | Volume (cm³) | Verdict |
| :--- | ---: | :---: | ---: | ---: | ---: | :---: | :---: | ---: | :---: | ---: | :---: |
| `shadowsculpt_bird_fish_20261214_100840.stl` | 46,184 | 461 / 1383 / 922 | 1 | 0 | 0 | 0 / 0 | `0` (g=1) | 0.000 mm | 70.0 x 70.0 x 60.0 | 43.96 | **PASS** |
| `shadowsculpt_geb_trinity_20261214_100856.stl` | 49,384 | 495 / 1479 / 986 | 1 | 0 | 0 | 0 / 0 | `2` (g=0) | 0.000 mm | 60.0 x 60.0 x 60.0 | 51.59 | **PASS** |
| `shadowsculpt_kong_jian_20261214_100850.stl` | 84,284 | 832 / 2526 / 1684 | 1 | 0 | 0 | 0 / 0 | `-10` (g=6) | 0.000 mm | 66.7 x 63.3 x 60.0 | 34.70 | **PASS** |
| `shadowsculpt_workshop_custom_20261214_100901.stl` | 33,084 | 332 / 990 / 660 | 1 | 0 | 0 | 0 / 0 | `2` (g=0) | 0.000 mm | 66.7 x 50.0 x 60.0 | 25.04 | **PASS** |
| `shadowsculpt_workshop_custom_20261214_100920.stl` | 60,784 | 601 / 1821 / 1214 | 1 | 0 | 0 | 0 / 0 | `-6` (g=4) | 0.000 mm | 66.7 x 60.0 x 60.0 | 20.67 | **PASS** |
