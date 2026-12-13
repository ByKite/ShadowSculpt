# ShadowSculpt Open Blueprint Format (`.shadow.json`)

Schema version: `shadowsculpt.v1`

`.shadow.json` is an open, human-readable JSON specification for exchanging 2-axis and 3-axis orthogonal Visual Hull shadow sculptures. The codec (`ShadowBlueprintCodec`) has zero external dependencies and can be embedded in any JVM/Kotlin/Android/Web tool.

## Coordinate Convention

- 3D voxel space is `[0, gridSize)^3` (default `gridSize = 24`):
  - `X`: left → right
  - `Y`: bottom → top
  - `Z`: back → front
- `faceA` (XY plane, projected along Z): string array of `gridSize` top-down rows (`row[0]` = `y = gridSize - 1`, `col[0]` = `x = 0`). `#` marks an occupied shadow cell; `.` marks empty.
- `faceB` (ZY plane, projected along X): string array of `gridSize` top-down rows (`row[0]` = `y = gridSize - 1`, `col[0]` = `z = 0`).
- `faceC` (optional XZ plane, projected along Y): string array of `gridSize` top-down rows (`row[0]` = `z = gridSize - 1`, `col[0]` = `x = 0`).

## Example

```json
{
  "schemaVersion": "shadowsculpt.v1",
  "id": "bird_fish",
  "title": "飞鸟 ↔ 跃鱼",
  "subtitle": "双面展台首作 · 转过 90° 展翅化跃鱼",
  "gridSize": 24,
  "carvingMode": "SCULPTED",
  "scrambleYawDeg": 42.00,
  "scramblePitchDeg": 20.00,
  "scrambleRollDeg": -14.00,
  "faceA": ["........................", "..."],
  "faceB": ["........................", "..."]
}
```

## Realizability Condition

For a 2-face blueprint `(faceA, faceB)`, an exact zero-error Visual Hull exists if and only if every horizontal layer `y` satisfies `hasRow(faceA, y) == hasRow(faceB, y)`. `RowCompatibility.autoAlignEnvelopes` automatically repairs incompatible drawings.
