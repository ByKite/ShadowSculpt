# ShadowSculpt · 幻影雕琢

【PICO Space Program 参赛作品】

**ShadowSculpt（幻影雕琢）** 是一款专为 PICO OS 6 共享空间打造的 3D 视错觉光影解谜与实时体素造物工坊。

一尊悬浮在美术馆光影舞台中央的三维雕塑，在两束或三束正交聚光灯下同时投出截然不同的剪影——旋转 90°，左墙暖金光幕上的展翅「飞鸟」会在眼前实时幻化为「跃鱼」，或是让汉字「空」转瞬化作「间」。你不仅可以挑战 12 关递增寻影解谜，还能在左右双空间画板上亲手绘制任意二维轮廓，由纯 Kotlin 计算几何核 `shadowcore` 在毫秒级实时雕琢出专属 3D 视错觉雕塑，并一键导出可直接切片的 3D 打印 `.stl` 与开源 `.shadow.json` 蓝图。

## 核心亮点

- **共享空间三窗画廊协同（PICO Spatial SDK 6.3.4）**：
  - **中央 `Form.Volumetric` 美术馆光影舞台**：90° 建筑双光幕（暖金 A 幕 + 青瓷 B 幕）与月银地幕 C，配 4 套可实时切换的馆藏 PBR 材质（哑光白石膏 / 拉丝鎏金铜 / 宋韵青瓷玉 / 抛光黑曜石）、可拖转雕塑与底部空间 `Toolbar`。
  - **左侧 `Form.Planar` 寻影与 A 面画板窗**：实时重合度仪表、三轴微调与 12 关展馆目录；切至工坊后化身为 24×24 暖金像素画板与 19 套快捷模板库。
  - **右侧 `Form.Planar` 策展与体检导出窗**：聚光灯控制、雕刻策略切换、B/C 面画板与行冲突一键对齐包络，以及实时几何体检和 `.stl` / `.shadow.json` 导出台。
- **零外部依赖纯 Kotlin 计算几何核 `shadowcore`**：
  - **24³ 实时视觉壳求解（Visual Hull）**：支持双面（XY/ZY）与三面（XY/ZY/XZ）正交剪影求交。
  - **行兼容性诊断与自动包络对齐**：精确识别双面高度层不匹配行，支持一键对齐包络至 100% 可实现。
  - **拓扑保持型冗余体素雕刻**：通过局部 3×3×3 26-邻域简单点（Simple Point）检测，在不破坏单连通性与正交投影的前提下雕除 52%–77% 冗余体素，提供「实心视觉壳 / 美术馆雕琢 / 极简视错觉」三档风格。
  - **两阶段 26-邻域最小生成树（MST）单连通桥接**：优先在视觉壳内零误差修复，对分离孤岛自动通过 Prim MST 桥接为可 3D 打印单连通实体。
  - **六向 Greedy Meshing 网格压缩**：平均三角面压缩率 **74.6%**（最高 **86.7%**），24³ 求解+建网平均耗时 **2.14 ms**。
  - **确定性离屏软半影投影器**：不依赖硬件动态 ShadowMap，按旋转四元数实时渲染 128×128 柔边半影光幕（单幕平均 **1.18 ms**），确保模拟器和头显视觉完全一致。
  - **标准 Binary/ASCII STL 与开源 `.shadow.json` 编解码**：自动转换至切片软件 Z-Up 零底面坐标，零依赖可复用于任意 JVM/Kotlin 项目。

## 量化基准（`shadowcore` JVM 实测）

详见 [BENCHMARK.md](BENCHMARK.md)（30 项 JVM 单元测试全部通过）：

- **12 关预设投影保真率**：`100.00%`（A / B / C 三轴零像素误差）
- **单连通可打印率**：`100.00%`（12 关预设 + 50 组随机压力测试全部单连通）
- **Greedy Meshing 平均降面率**：`74.6%`（峰值 `86.7%`）
- **24³ 求解 + 建网平均耗时**：`2.14 ms`（128×128 单幕投影 `1.18 ms`）

## 目录结构

```text
app/src/main/java/com/bykite/shadowsculpt/
├── shadowcore/                 # 纯 Kotlin 零依赖计算几何核（可直接独立复用）
│   ├── SilhouetteGrid.kt       # 24x24 二值剪影网格与 ASCII 编解码
│   ├── VoxelVolume.kt          # 24³ 体素容器、正交投影与 26-邻域连通标记
│   ├── RowCompatibility.kt     # 行兼容性诊断与自动包络对齐
│   ├── VisualHullSolver.kt     # 视觉壳求解、简单点冗余雕刻与 MST 桥接
│   ├── GreedyMesher.kt         # 六向 Greedy Meshing（严格外法线 CCW）
│   ├── SoftShadowProjector.kt  # 确定性离屏软半影光幕投影与实时重合度评估
│   ├── StlExporter.kt          # 3D 打印 Binary / ASCII STL 导出与校验
│   ├── ShadowBlueprintCodec.kt # 开源 .shadow.json 蓝图编解码器
│   └── PresetCatalog.kt        # 12 关原创展品与 19 套工坊模板
├── state/ShadowSculptStore.kt  # 三窗共享响应式状态与文件导出
├── stage/ShadowGalleryStage.kt # Volumetric 美术馆光影舞台与双缓冲纹理通道
├── ui/                         # 左右双 Planar 窗与交互式 24x24 画板组件
└── Main.kt                     # 3 窗共享空间容器注册与排布
```

## 本地构建与复现

需要 JDK 21 与 Android SDK 35（`minSdk 35`、`targetSdk 35`、`arm64-v8a`）：

```bash
# 运行全部 shadowcore & Store JVM 单测与 24³ 性能基准
./gradlew testDebugUnitTest --no-daemon

# 构建 Debug APK
./gradlew assembleDebug --no-daemon
```

## 开源协议

本项目基于 [Apache-2.0](LICENSE) 协议开源。`.shadow.json` 蓝图规范详见 [docs/SHADOW_BLUEPRINT_SPEC.md](docs/SHADOW_BLUEPRINT_SPEC.md)。
