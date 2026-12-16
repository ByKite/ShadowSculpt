# ShadowSculpt 开放蓝图格式规范（`.shadow.json`）

当前协议版本：`shadowsculpt.v1`

`.shadow.json` 是一种纯文本 JSON 交换格式，用来保存和分享双面或三面正交视觉壳（Visual Hull）雕塑。配套的 `ShadowBlueprintCodec` 不依赖第三方 JSON 库，可以直接嵌进任何 JVM、Kotlin、Android 或桌面脚本中使用。

## 坐标约定

3D 体素网格落在 `[0, gridSize)^3` 范围内（默认 `gridSize = 24`）：

- `X`：自左向右
- `Y`：自下向上
- `Z`：自后向前

三张剪影面均为 `gridSize` 行、每行 `gridSize` 字符的 ASCII 矩阵，`#` 表示遮挡阴影像素，`.` 表示透光空白：

- `faceA`（XY 平面，沿 Z 轴投影）：`row[0]` 对应最高层 `y = gridSize - 1`，`col[0]` 对应 `x = 0`。
- `faceB`（ZY 平面，沿 X 轴投影）：`row[0]` 对应最高层 `y = gridSize - 1`，`col[0]` 对应 `z = 0`。
- `faceC`（可选，XZ 平面，沿 Y 轴投影）：`row[0]` 对应 `z = gridSize - 1`，`col[0]` 对应 `x = 0`。

内置典藏库包含 13 组预设蓝图（11 组双面展品与 2 组三面展品，含经典圆·方·三角与三字字母 `G · E · B` 奇观），均采用本格式表达并支持在应用内直接导出与重新载入。

## V2 造型字段

`pose` 是可选字符串，`RISE` 对应舒展，`TURN` 对应回旋，`ARCH` 对应抱月。缺省值和未知值都按 `RISE` 读取。旧蓝图无需转换。与 V2 一起导出的非默认构图示例为 `"pose": "ARCH"`。

双面蓝图在「流线」和「美术馆雕琢」下复现所选造型。蓝图保留画稿及求解参数，灯距、打印尺寸与材质由当前设备设置。需要固定打印几何时，另存 STL。

## 字段示例

```json
{
  "schemaVersion": "shadowsculpt.v1",
  "id": "geb_monogram",
  "title": "三字奇观：G · E · B",
  "subtitle": "致敬侯世达 · 三轴实投 G / E / B 三字母（零外部桥接）",
  "gridSize": 24,
  "carvingMode": "SCULPTED",
  "scrambleYawDeg": 45.00,
  "scramblePitchDeg": 24.00,
  "scrambleRollDeg": 0.00,
  "faceA": ["........................", "..."],
  "faceB": ["........................", "..."],
  "faceC": ["........................", "..."]
}
```

- `carvingMode` 取值：`FULL_HULL`（实心视觉壳）、`SCULPTED`（美术馆雕琢）、`MINIMAL_ILLUSION`（极简视错觉）。
- 解谜预设默认将 `scrambleRollDeg` 设为 `0.00`，让用户仅凭偏航（Yaw）和俯仰（Pitch）两个自由度就能对齐复原。

## 可实现性条件与闭水流形约束

1. **双面可实现性**：对于 `(faceA, faceB)`，存在零误差正交视觉壳的充要条件是每一水平层 `y` 均满足 `hasRow(faceA, y) == hasRow(faceB, y)`。
2. **三面可实现性**：引入 `faceC` 后，A/B/C 三面上任意一个阴影像素都必须在三维交集 `{ (x, y, z) | A(x,y) ∧ B(z,y) ∧ C(x,z) }` 中至少对应一个有效体素；若存在缺口，可调用 `RowCompatibility.autoAlignEnvelopes` 执行最小闭合补齐。
3. **拓扑、悬挑控制与导出**：`VisualHullSolver` 在满足严格 6-邻域单连通与 `2×2×2` 防捏合流形约束的前提下，优先削减底部高悬挑体素以改善无支撑可打印形态，再经无 T-junction 极小 `m - 2` 共形 Greedy Meshing 生成与 Binary STL 完全一致的闭水 2-流形网格，并自带 27 邻域顶点 AO 数据供展厅着色。
