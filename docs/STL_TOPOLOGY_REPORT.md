# Independent Binary STL Topology Verification Report

Parsed directly from raw `.stl` binary files pulled from `emulator-5554` (`/storage/emulated/0/Android/data/com.bykite.shadowsculpt/files/exports/stl/`) using an independent Python half-edge verifier (`scripts/verify_exported_stls.py`).

- **Overall Verdict**: **PASS (100% Watertight 2-Manifold)** (14/14 files passed)
- **Scope Note**: Geometry & half-edge watertight topology verified independently on exported Binary STL files; physical 3D printer slicing/printing not yet performed.

| STL File | Bytes | Verts / Edges / Tris | Shells | Open Edges | Non-Manifold Edges | Degen / Inverted | Euler `V-E+F` (Genus `g`) | Build-Plate `minZ` | Bounding Box (mm) | Volume (cm³) | Verdict |
| :--- | ---: | :---: | ---: | ---: | ---: | :---: | :---: | ---: | :---: | ---: | :---: |
| `shadowsculpt_bird_fish_20261214_152728.stl` | 57,984 | 577 / 1737 / 1158 | 1 | 0 | 0 | 0 / 0 | `-2` (g=2) | 0.000 mm | 76.7 x 73.3 x 60.0 | 34.56 | **PASS** |
| `shadowsculpt_butterfly_hourglass_20261214_152737.stl` | 46,584 | 465 / 1395 / 930 | 1 | 0 | 0 | 0 / 0 | `0` (g=1) | 0.000 mm | 66.7 x 60.0 x 60.0 | 40.67 | **PASS** |
| `shadowsculpt_cat_owl_20261214_152740.stl` | 58,584 | 575 / 1755 / 1170 | 1 | 0 | 0 | 0 / 0 | `-10` (g=6) | 0.000 mm | 60.0 x 73.3 x 60.0 | 40.07 | **PASS** |
| `shadowsculpt_crescent_sun_20261214_152735.stl` | 37,684 | 378 / 1128 / 752 | 1 | 0 | 0 | 0 / 0 | `2` (g=0) | 0.000 mm | 46.7 x 73.3 x 60.0 | 19.85 | **PASS** |
| `shadowsculpt_crown_castle_20261214_152744.stl` | 34,284 | 340 / 1026 / 684 | 1 | 0 | 0 | 0 / 0 | `-2` (g=2) | 0.000 mm | 66.7 x 53.3 x 60.0 | 42.89 | **PASS** |
| `shadowsculpt_geb_monogram_20261214_152756.stl` | 37,884 | 364 / 1134 / 756 | 1 | 0 | 0 | 0 / 0 | `-14` (g=8) | 0.000 mm | 50.0 x 46.7 x 60.0 | 19.19 | **PASS** |
| `shadowsculpt_geb_trinity_20261214_152753.stl` | 30,084 | 292 / 900 / 600 | 1 | 0 | 0 | 0 / 0 | `-8` (g=5) | 0.000 mm | 60.0 x 60.0 x 60.0 | 45.19 | **PASS** |
| `shadowsculpt_guang_yue_20261214_152749.stl` | 53,984 | 527 / 1617 / 1078 | 1 | 0 | 0 | 0 / 0 | `-12` (g=7) | 0.000 mm | 66.7 x 53.3 x 60.0 | 29.48 | **PASS** |
| `shadowsculpt_heart_bolt_20261214_152733.stl` | 33,384 | 333 / 999 / 666 | 1 | 0 | 0 | 0 / 0 | `0` (g=1) | 0.000 mm | 66.7 x 50.0 x 60.0 | 29.78 | **PASS** |
| `shadowsculpt_key_note_20261214_152746.stl` | 50,184 | 491 / 1503 / 1002 | 1 | 0 | 0 | 0 / 0 | `-10` (g=6) | 0.000 mm | 40.0 x 56.7 x 60.0 | 9.81 | **PASS** |
| `shadowsculpt_kong_jian_20261214_152731.stl` | 72,384 | 703 / 2169 / 1446 | 1 | 0 | 0 | 0 / 0 | `-20` (g=11) | 0.000 mm | 66.7 x 63.3 x 60.0 | 34.52 | **PASS** |
| `shadowsculpt_rocket_sailboat_20261214_152751.stl` | 41,484 | 412 / 1242 / 828 | 1 | 0 | 0 | 0 / 0 | `-2` (g=2) | 0.000 mm | 60.0 x 66.7 x 60.0 | 34.59 | **PASS** |
| `shadowsculpt_teapot_lantern_20261214_152742.stl` | 46,684 | 462 / 1398 / 932 | 1 | 0 | 0 | 0 / 0 | `-4` (g=3) | 0.000 mm | 70.0 x 53.3 x 60.0 | 40.15 | **PASS** |
| `shadowsculpt_workshop_custom_20261214_152759.stl` | 60,184 | 597 / 1803 / 1202 | 1 | 0 | 0 | 0 / 0 | `-4` (g=3) | 0.000 mm | 73.3 x 63.3 x 60.0 | 20.70 | **PASS** |
