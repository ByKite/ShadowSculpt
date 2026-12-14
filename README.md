# ShadowSculpt · 幻影雕琢

【PICO Space Program 参赛作品】

ShadowSculpt（幻影雕琢）是一款运行在 PICO OS 6 共享空间里的 3D 视错觉光影解谜与实时体素造物应用。

舞台中央悬着一尊 24³ 体素雕塑，背后是成 90° 夹角的两面光幕，脚下还可以打开第三面月银地幕。在 0° 展态下，暖金左幕投出「飞鸟」，青瓷右幕投出「跃鱼」；用手把雕塑水平转过 90°，左幕里的飞鸟会直接变成跃鱼，右幕的跃鱼同步变成飞鸟。同一套几何原理也藏进了汉字「空 ↔ 间」和三轴「圆·方·三角」里。除了 12 关递增解谜，你还能切到造物工坊，在左右两块 24×24 空间画板上直接画剪影，中间的 3D 雕塑会在几毫秒内重新雕琢成型，并导出经过半边拓扑校验的闭水 Binary `.stl` 和 `.shadow.json` 蓝图。

## 三窗空间结构（PICO Spatial SDK 6.3.4）

在传统 2D 屏幕上做双面投影，通常得在正视图、侧视图和 3D 预览之间来回切窗口。ShadowSculpt 把这三件事直接摊开在 PICO 共享空间里：

- **中央 `Form.Volumetric` 光影舞台**：90° 建筑双光幕（暖金 A 幕、青瓷 B 幕）配月银地幕 C，底部带独立高对比度悬浮 `Toolbar`。雕塑支持 2-DOF 空间拖转和 4 套馆藏 PBR 材质热切（哑光白石膏、拉丝鎏金铜、宋韵青瓷玉、抛光黑曜石）。
- **左侧 `Form.Planar` 寻影与 A 面画板窗**：解谜模式下显示各幕重合度进度条、寻影罗盘、偏航/俯仰滑块、「观赏 0° / 寻影挑战」切换和 12 关目录；切到工坊后变成 24×24 暖金画板，带 24 步撤销/重做和 19 枚原创模板。
- **右侧 `Form.Planar` 策展与导出窗**：集中放置三束聚光灯开关、3 种冗余雕刻策略、B/C 面画板、双/三面冲突行高亮与「一键对齐包络」，底部常驻实时 2-流形拓扑体检与 `.stl` / `.shadow.json` 双向读写入口。
- **独立草稿与冷重启恢复**：工坊草稿和解谜关卡分开存，来回切关卡或退出重进后，已解锁展品、材质偏好和未画完的自定义雕塑都会原样回来。

## 纯 Kotlin 计算几何核 `shadowcore`

所有几何计算封装在零外部依赖的 `shadowcore` 包里，离开 Android 和 PICO SDK 也能直接跑在普通 JVM 上：

- **24³ Visual Hull 求解**：支持双面（XY / ZY）与三面（XY / ZY / XZ）正交剪影求交。
- **可实现性检查与最小闭合包络对齐**：如果两面或三面手绘在某一行/列没有交集，`RowCompatibility` 会标出具体缺失像素并高亮冲突行，点一下就能按最小增补量补齐成可实现的视觉壳。
- **严格 6-邻域面连通 + 2×2×2 防捏合 2-流形雕刻**：普通 26-邻域雕刻容易留出点接触或棱接触的脆弱浮块，或者把 2×2 截面削成四面共一边的非流形捏合边。`VisualHullSolver` 用 3×3×3 6-邻域简单点判据配合 256 项 `2×2×2` 顶点流形查找表，在保持对齐态正交投影与闭水 2-流形的前提下雕除 52%–68% 冗余体素；遇到分离块先在视觉壳内部零误差回填，确实无法避免时再走 6-邻域曼哈顿 MST 面桥接，并在右窗直接写出外部桥接体素数。
- **无 T-junction 极小 `m - 2` 共形 Greedy Meshing**：先做六向共面矩形合并，再按共享边界顶点对每块矩形做 `m - 2` 极小三角化（不插额外内部点，保持严格外法线 CCW 绕序）。屏幕渲染网格和导出的 STL 用同一套网格，平均降面 **66.5%**（最高 **81.6%**），同时消掉所有 T-junction。
- **确定性离屏软半影投影**：不依赖硬件动态 ShadowMap。`SoftShadowProjector` 按旋转四元数实时栅格化表面体素并做两趟可分离半影模糊，128×128 单幕在 JVM 上均值 **0.63 ms**，写入双缓冲 `TextureResource` 后在模拟器上即可稳定看到柔和变影。
- **半边闭水校验 Binary/ASCII STL 与 `.shadow.json`**：导出自动转成 Z-Up、底面贴齐 `Z = 0`，`StlExporter.validateBinaryStl` 直接解析二进制字节做半边配对检查，确认 0 开放边界边、0 非流形边、0 退化面且封闭体积为正；`.shadow.json` 支持双向导出和载入。

## 实测数据与验证边界

完整逐关数据见 [BENCHMARK.md](BENCHMARK.md)。当前所有单测与运行时数据均在本地 JVM 与 PICO Emulator 6.3.0 上采集：

- **单元测试**：**46 / 46 通过**（29 项几何核测试 + 17 项状态仓与持久化测试）。
- **投影保真与 2-流形率**：12 关 × 3 种雕刻模式（共 36 组）在对齐态下的 24×24 离散正交投影零像素误差（**100.00%**），全部满足 `comp6 = 1`、0 非流形边、0 捏合顶点并通过 Binary STL 半边闭水校验；另已遍历 `19×19×3 = 1,083` 组工坊模板与雕刻模式组合（非空结果逐一执行拓扑检查，并按步长抽检 ≥50 组 STL 半边闭水）及 50 组随机双面自动对齐压测，均无流形缺陷。
- **耗时与降面**：无 T-junction 共形 Greedy Meshing 平均降面 **66.5%**（峰值 **81.6%**，相较无约束 70% 基线主动让渡约 3.5% 面数换取零 T-junction 闭水拓扑）；JVM 预热后 24³ 求解+共形建网平均 **1.39–1.49 ms**，128×128 单幕软半影投影平均 **0.63 ms**。
- **30 分钟稳定性与独立 STL 审计**：在 PICO Emulator 6.3.0 上完成 **1830 秒**流式日志连续压测 **PASS**（同 PID `13300`、0 异常、221 次状态回读 0 流形缺陷、PSS 稳态 **239.4–259.3 MB**，ART 几何重建均值 **6.81 ms**，光幕强制刷新路径端到端均值 **77.15 ms** / P50 **69.90 ms** / P95 **119.50 ms**，含软件渲染 5.71 ms 与模拟器纹理上传 71.43 ms）；模拟器内导出的 5 份 Binary STL 经独立 Python 半边脚本复核 **5 / 5 闭水 2-流形通过**（详见 [docs/STL_TOPOLOGY_REPORT.md](docs/STL_TOPOLOGY_REPORT.md) 与 [soak_evidence/SOAK_SUMMARY.md](soak_evidence/SOAK_SUMMARY.md)）。
- **验证边界说明**：图形渲染、状态回归、STL/JSON 落盘和稳定性压测均在 PICO Emulator 6.3.0 上完成，尚未在实体 PICO 头显上进行真机手势舒适度与端到端帧率验收，也尚未将导出的 STL 实际送入物理 3D 打印机切片打印；本地构建的 `app-release-unsigned.apk` 为未签名产物，正式发布包由 Vibe Lab 平台云构建与签名生成。

## 目录结构

```text
app/src/main/java/com/bykite/shadowsculpt/
├── shadowcore/                    # 纯 Kotlin 零依赖计算几何核
│   ├── SilhouetteGrid.kt          # 24x24 二值剪影网格与 ASCII 编解码
│   ├── VoxelVolume.kt             # 24³ 体素容器、正交投影、6/26-邻域连通与 2x2x2 流形 LUT
│   ├── RowCompatibility.kt        # 双/三面可实现性诊断与最小闭合包络对齐
│   ├── VisualHullSolver.kt        # 视觉壳求解、防捏合 6-邻域雕刻、流形修补与面桥接 MST
│   ├── GreedyMesher.kt            # 六向无 T-junction 共形 Greedy Meshing（极小 m-2 三角化）
│   ├── SoftShadowProjector.kt     # 确定性离屏软半影光幕投影与实时重合度评估
│   ├── StlExporter.kt             # Binary / ASCII STL 导出与半边闭水 2-流形拓扑校验
│   ├── ShadowBlueprintCodec.kt    # 开源 .shadow.json 蓝图编解码器
│   └── PresetCatalog.kt           # 12 关原创展品与 19 枚工坊模板
├── state/
│   ├── ShadowSculptStore.kt       # 三窗共享状态、24 步撤销重做、独立草稿与文件读写
│   └── ShadowSculptPersistence.kt # SharedPreferences 冷重启持久化与内存存储抽象
├── stage/ShadowGalleryStage.kt    # Volumetric 光影舞台、双缓冲纹理通道与上传耗时遥测
├── ui/                            # 左右双 Planar 窗与 24x24 交互画板
└── Main.kt                        # 3 窗共享空间容器注册与排布
```

## 本地构建与复现

环境要求：JDK 21、Android SDK 35（`minSdk 35`、`targetSdk 35`、`arm64-v8a`）。

```bash
# 运行全部 46 项 JVM 单元测试并输出 24³ 逐关基准
./gradlew testDebugUnitTest --no-daemon

# 构建 Debug APK / Release APK
./gradlew assembleDebug --no-daemon
./gradlew assembleRelease --no-daemon
```

## 开源协议

基于 [Apache-2.0](LICENSE) 协议开源。`.shadow.json` 格式定义见 [docs/SHADOW_BLUEPRINT_SPEC.md](docs/SHADOW_BLUEPRINT_SPEC.md)。
