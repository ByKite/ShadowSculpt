# ShadowSculpt 开放蓝图格式规范（`.shadow.json`）

当前协议版本：`shadowsculpt.v1`

`.shadow.json` 是一种纯文本 JSON 交换格式，用来保存和分享双面或三面正交视觉壳（Visual Hull）雕塑。对应的编解码器 `ShadowBlueprintCodec` 不依赖第三方 JSON 库，可以直接嵌进任何 JVM、Kotlin、Android 或桌面脚本里。

## 坐标约定

3D 体素网格落在 `[0, gridSize)^3` 范围内（默认 `gridSize = 24`）：

- `X`：自左向右
- `Y`：自下向上
- `Z`：自后向前

三张剪影面均为 `gridSize` 行、每行 `gridSize` 字符的 ASCII 矩阵，`#` 表示有阴影像素，`.` 表示空白：

- `faceA`（XY 平面，沿 Z 轴投影）：`row[0]` 对应最高层 `y = gridSize - 1`，`col[0]` 对应 `x = 0`。
- `faceB`（ZY 平面，沿 X 轴投影）：`row[0]` 对应最高层 `y = gridSize - 1`，`col[0]` 对应 `z = 0`。
- `faceC`（可选，XZ 平面，沿 Y 轴投影）：`row[0]` 对应 `z = gridSize - 1`，`col[0]` 对应 `x = 0`。

## 字段示例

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
  "scrambleRollDeg": 0.00,
  "faceA": ["........................", "..."],
  "faceB": ["........................", "..."]
}
```

- `carvingMode` 取值：`FULL_HULL`（实心视觉壳）、`SCULPTED`（美术馆雕琢）、`MINIMAL_ILLUSION`（极简视错觉）。
- 解谜预设默认将 `scrambleRollDeg` 设为 `0.00`，保证只靠偏航（Yaw）和俯仰（Pitch）两个自由度即可还原对齐。

## 可实现性条件与闭水流形约束

1. **双面可实现性**：对于 `(faceA, faceB)`，存在零误差正交视觉壳的充要条件是每一水平层 `y` 都满足 `hasRow(faceA, y) == hasRow(faceB, y)`。
2. **三面可实现性**：引入 `faceC` 后，A/B/C 三面上任意一个亮像素都必须在交集 `{ (x, y, z) | A(x,y) ∧ B(z,y) ∧ C(x,z) }` 里找到至少一个体素见证；出现缺口时可调用 `RowCompatibility.autoAlignEnvelopes` 做最小闭合补齐。
3. **拓扑与导出**：`VisualHullSolver` 会按严格 6-邻域面连通与 `2×2×2` 防捏合约束重雕体素，再经无 T-junction 共形 Greedy Meshing 生成与 Binary STL 一致的闭水 2-流形网格。
