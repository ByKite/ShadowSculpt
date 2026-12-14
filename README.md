# ShadowSculpt · 幻影雕琢

【PICO Space Program 参赛作品】

**ShadowSculpt（幻影雕琢）** 是一款专为 PICO OS 6 共享空间设计的 3D 视错觉光影解谜与实时体素造物工坊。

一尊悬浮在美术馆光影舞台中央的三维雕塑，在两束或三束正交聚光灯下同时投出截然不同的剪影——旋转 90°，左墙暖金光幕上的展翅「飞鸟」会在眼前实时幻化为「跃鱼」，或是让汉字「空」转瞬化作「间」。你可以挑战 12 关递增寻影解谜，也能在左右双空间画板上绘制任意二维轮廓，由纯 Kotlin 计算几何核 `shadowcore` 在毫秒级实时雕琢出专属 3D 视错觉雕塑，并一键导出符合 Binary STL 几何规范的 `.stl` 模型与开源 `.shadow.json` 蓝图。

## 核心特性

- **共享空间三窗画廊协同（PICO Spatial SDK 6.3.4）**：
  - **中央 `Form.Volumetric` 美术馆光影舞台**：90° 建筑双光幕（暖金 A 幕 + 青瓷 B 幕）与月银地幕 C，配 4 套可实时切换的馆藏 PBR 材质（哑光白石膏 / 拉丝鎏金铜 / 宋韵青瓷玉 / 抛光黑曜石）、2-DOF 空间拖转雕塑与高对比度底部 `Toolbar`。
  - **左侧 `Form.Planar` 寻影与 A 面画板窗**：实时重合度仪表、寻影罗盘方向引导、磁吸锁定与通关横幅、偏航/俯仰精确滑块、「观赏 0° / 寻影挑战」双模式及 12 关展馆目录；切至工坊后化身为 24×24 暖金像素画板、撤销/重做栈与 19 套模板库。
  - **右侧 `Form.Planar` 策展与体检导出窗**：聚光灯控制、雕刻策略切换、B/C 面画板、双/三面投影冲突诊断与最小闭合包络对齐，以及实时几何体检和 `.stl` / `.shadow.json` 双向读写导出台。
  - **独立草稿与冷重启持久化**：工坊草稿独立于解谜关卡保存，应用退出重进后自动恢复已解锁展品、材质、雕刻模式与自定义工坊雕塑。
- **零外部依赖纯 Kotlin 计算几何核 `shadowcore`**：
  - **24³ 实时视觉壳求解（Visual Hull）**：支持双面（XY/ZY）与三面（XY/ZY/XZ）正交剪影求交。
  - **行与三面可实现性诊断 + 最小闭合对齐**：精确统计 A/B/C 各面像素缺口，双面与三面均可一键修复为可实现的正交视觉壳。
  - **严格 6-邻域面连通冗余雕刻与 MST 桥接**：通过局部 3×3×3 6-邻域简单点（Simple Point）判据在保持面相邻单连通与对齐态正交投影的前提下雕除 52%–73% 冗余体素；对分离块优先在视觉壳内零误差桥接，必要时采用 6-邻域曼哈顿最小生成树面桥接，杜绝仅靠点接触或棱接触的脆弱浮块。
  - **六向 Greedy Meshing 网格压缩**：严格外法线 CCW 绕序，平均三角面压缩率 **76.4%**（峰值 **86.7%**）。
  - **确定性离屏软半影光幕投影器**：不依赖硬件动态 ShadowMap，按旋转四元数实时栅格化体素包围投影并做可分离软半影滤波（128×128 单幕 JVM 平均 **0.69 ms**），在模拟器上即可稳定呈现实时柔边变影效果（注：当前图形与稳定性证据均采集自 PICO Emulator 6.3.0，尚未在实体头显完成真机测试）。
  - **标准 Binary/ASCII STL 与开源 `.shadow.json` 编解码**：自动转换至 Z-Up 零底面坐标、拒收 0 三角形空网格并校验字节长度与有限浮点；`.shadow.json` 支持双向导出与载入（注：导出 STL 已通过几何与格式校验，未进行物理 3D 打印机实测切片打印）。

## 量化基准（`shadowcore` JVM 实测）

详见 [BENCHMARK.md](BENCHMARK.md)（**42 项 JVM 单元测试全部通过**）：

- **12 关对齐态离散正交投影保真率**：`100.00%`（A / B / C 三轴零像素误差）
- **严格 6-邻域面连通单实体率**：`100.00%`（12 关预设 + 50 组随机压力测试全部 `comp6 = 1`）
- **Greedy Meshing 平均降面率**：`76.4%`（峰值 `86.7%`）
- **24³ 求解 + 建网 JVM 平均耗时**：`0.86 ms`（128×128 单幕软半影投影 `0.69 ms`；模拟器端冷/热 ART 重建实测 `2.1–26.1 ms`）

## 目录结构

```text
app/src/main/java/com/bykite/shadowsculpt/
├── shadowcore/                    # 纯 Kotlin 零依赖计算几何核（可直接独立复用）
│   ├── SilhouetteGrid.kt          # 24x24 二值剪影网格与 ASCII 编解码
│   ├── VoxelVolume.kt             # 24³ 体素容器、正交投影与 6/26-邻域连通标记
│   ├── RowCompatibility.kt        # 双/三面可实现性诊断与最小闭合包络对齐
│   ├── VisualHullSolver.kt        # 视觉壳求解、6-邻域简单点雕刻与面桥接 MST
│   ├── GreedyMesher.kt            # 六向 Greedy Meshing（严格外法线 CCW）
│   ├── SoftShadowProjector.kt     # 确定性离屏软半影光幕投影与实时重合度评估
│   ├── StlExporter.kt             # Binary / ASCII STL 导出与非空几何校验
│   ├── ShadowBlueprintCodec.kt    # 开源 .shadow.json 蓝图编解码器
│   └── PresetCatalog.kt           # 12 关原创展品与 19 套工坊模板
├── state/
│   ├── ShadowSculptStore.kt       # 三窗共享响应式状态、撤销重做、独立工坊草稿与文件读写
│   └── ShadowSculptPersistence.kt # SharedPreferences 冷重启持久化与内存存储抽象
├── stage/ShadowGalleryStage.kt    # Volumetric 美术馆光影舞台与双缓冲纹理通道
├── ui/                            # 左右双 Planar 窗与交互式 24x24 画板组件
└── Main.kt                        # 3 窗共享空间容器注册与排布
```

## 本地构建与复现

需要 JDK 21 与 Android SDK 35（`minSdk 35`、`targetSdk 35`、`arm64-v8a`）：

```bash
# 运行全部 42 项 shadowcore & Store JVM 单测与 24³ 性能基准
./gradlew testDebugUnitTest --no-daemon

# 构建 Debug APK / Release APK
./gradlew assembleDebug --no-daemon
./gradlew assembleRelease --no-daemon
```

## 开源协议

本项目基于 [Apache-2.0](LICENSE) 协议开源。`.shadow.json` 蓝图规范详见 [docs/SHADOW_BLUEPRINT_SPEC.md](docs/SHADOW_BLUEPRINT_SPEC.md)。
