# ShadowSculpt · 幻影雕琢

【PICO Space Program 参赛作品】

一件雕塑能藏下两幅画。打开幻影雕琢，左幕是一只飞鸟，右幕是一条跃鱼。轻点展台让雕塑转过 90°，再看两幅影子怎样换位。点「只看雕塑」可以收起光幕和双窗，拖动作品，从侧面观察翼下的留白。

## V2.0 使用指南

1. 点「选展品」打开双窗，从 13 件作品中挑一件。也可以点「亲手创作」在两块画板上画轮廓。两人共用头显时，选「双人双影」，先画金影，锁定后交给搭档画青影。
2. 双面作品对齐后，在右窗选择「流线」和「美术馆雕琢」，点「一稿三形」。舒展、回旋、抱月使用同一对原稿。点缩略图把造型放上展台，金色标记表示推荐，边框表示当前选择。简单轮廓可能只有一种可用造型。三面作品仍按三面约束求解。
3. 打开「打印前试光」。选择设计边长，查看实际外形和两面重合度。应用在 25、50、100、150、200 cm 中推荐两面均达到 92% 的最近一档。没有一档达标时，优先照顾较弱的影子。可以直接采用推荐，也可以手选灯距。
4. 点「导出打印 STL」。雕塑和双人纪念卡写入设备的 `Download/ShadowSculpt`，普通蓝图保存在应用专属目录。场景中的圆台不随雕塑导出。试光页会提示均匀实心模型的重心是否落在底部支撑范围内，实际打印还要检查底座、壁厚、填充和支撑。

[查看 V2 测试条件、造型选择与复现步骤](docs/V2.md)

## 三窗美术馆空间架构（PICO Spatial SDK 6.3.4）

在传统 2D 屏幕上做双面或三面投影，通常要在正视图、侧视图和 3D 视口之间反复切页。ShadowSculpt 把这三部分并排放进 PICO 共享空间里：

- **中央 `Form.Volumetric` 闭角光影舞台**：`1300×1200×1360` 体积空间内建 90° 严密闭角双光幕（暖金 A 幕、青瓷 B 幕）与月银地幕 C，顶装聚光灯具与加色体积光锥营造暗厅景深。雕塑自带 27 邻域顶点环境光遮蔽（AO）与 4 套 `128²` 程序化 PBR 材质（白石膏、拉丝鎏金铜、宋韵青瓷玉、抛光黑曜石），支持轻点触发 90° 魔术变影、2-DOF 空间拖转与一键「15 秒导览」五段自动展演（用户随时拖转即可接管）。
- **幕墙内自适应细丝引导与实时声学**：进入「寻影挑战」后，两/三面光幕会直接叠绘自适应对比度的目标细丝轮廓（亮光斑上显深墨色、暗影区内显象牙白），顶部浮牌实时报角度偏差与贴合度；配合纯 Kotlin 离线合成的 44.1 kHz 美术馆拟真声学（石质刻度声、晶振滑音、五声音阶锁影和弦与工坊落笔木击声，底部支持一键静音），只靠眼睛盯住光幕与双耳听觉反馈就能找到真影。
- **左侧 `Form.Planar` 寻影与 A 面画板窗**：解谜态展示重合度进度条、寻影罗盘、偏航/俯仰滑块与 13 关典藏目录；切入造物工坊后展开为 24×24 暖金画板，内置对称画笔、四向微移、居中、平滑润色、水平翻转、24 步撤销/重做和 19 枚原创模板。
- **右侧 `Form.Planar` 策展与导出窗**：集中放置三束聚光灯开关、4 套材质、3 种冗余雕刻模式与 B/C 面画板，冲突行会标红并支持「一键对齐包络」。下方提供 `[导出 3D 打印 .STL]`、`[导出蓝图]`、`[载入蓝图]`，上方为可折叠的 `几何体检` 面板；工坊草稿与解谜进度分开落盘，冷重启后原样恢复。

## 纯 Kotlin 计算几何与声学核 `shadowcore`

几何求解、投影与声学合成都在本机完成。下列旧版基准使用离散视觉壳和原切面网格。流线模式对曲面进行拟合，实际阴影精度以试光页为准。

- **24³ 双/三面视觉壳与可打印悬挑优化**：`VisualHullSolver` 支持双面（XY / ZY）与三面（XY / ZY / XZ）正交剪影求交；行/列无交集时由 `RowCompatibility` 标出具体缺口像素，并支持按最小增补量一键补齐。雕刻阶段结合 `3×3×3` 6-邻域简单点判据与 `256` 项 `2×2×2` 顶点流形查找表，按高悬挑优先次序削减冗余体素——在 `MINIMAL_ILLUSION` 模式下把 13 关底部高悬挑体素从 **1,848 降至 340（-81.6%）**，同时严格保持单连通、0 非流形边/顶点和 100% 投影保真；遇到天然分离块优先做视觉壳内部零误差回填，再走 6-邻域曼哈顿 MST 面桥接，并在右窗明示外部桥接体素数。
- **无 T-junction 极小 `m - 2` 共形 Greedy Meshing + 顶点 AO**：六向共面矩形合并后沿共享边界顶点做 `m - 2` 极小三角化，屏幕网格与导出 STL 共享同一套闭水拓扑，13 关平均降面 **68.5%**（峰值 **81.5%**），并同步烘焙每顶点 27 邻域 AO 亮度。
- **双档自适应离屏软半影投影**：`SoftShadowProjector` 使用查表加速的四元数正交栅格化与双趟软半影模糊。拖转、导览或自转期间自动切至 `FAST_96`（`96×96`，JVM 单帧 **0.378 ms**）保证跟手顺滑，静止 120 ms 后自动精修为 `HQ_256`（`256×256`）锐利画廊影。
- **离线 44.1 kHz 空间声学与半边闭水 STL 校验**：`GalleryAcousticSynth` 离线生成 0 削波（峰值 ≤ 0.95）单声道 PCM 采样，经低延迟 `AudioTrack` 播放；`StlExporter.validateBinaryStl` 直接解析导出的 Z-Up 零底面二进制 STL 做半边配对校验，确保 0 开放边界边、0 非流形边、0 退化面且封闭体积为正。

## V1.1 归档数据与验证边界

完整逐关基准见 [BENCHMARK.md](BENCHMARK.md)。以下为 V1.1 历史记录，采集自本地 JVM（OpenJDK 17）与 PICO Emulator 6.3.0（`emulator-5554`）：

- **单元测试**：**67 / 67 项 JVM 测试全部通过**（`42` 项 `ShadowCoreTest` + `24` 项 `ShadowSculptStoreTest` + `1` 项 `GalleryAcousticSynthTest`）。
- **投影保真与 100% 矩阵闭水验证**：13 关 × 3 种雕刻模式（39 组）对齐态 24×24 离散正交投影零像素误差（**100.00%**）；**全部 `19×19×3 = 1,083` 组**工坊模板与雕刻模式组合及 50 组随机双面压测逐一通过严格 6-邻域单连通、0 非流形边/顶点与 **Binary STL 半边闭水校验（1,083 / 1,083 全量覆检）**。
- **耗时、降面与悬挑控制**：无 T-junction 共形 Greedy Meshing 均值降面 **68.5%**（最高 **81.5%**）；`MINIMAL_ILLUSION` 悬挑体素下降 **81.6%**（`1,848 → 340`）；JVM 预热后 24³ 重雕+建网+AO 均值 **2.35 ms**，`FAST_96` 单帧 **0.378 ms**，`128²` 单幕参照 **0.39 ms**。
- **零调试探针真实输入验真（`docs/REAL_INPUT_REPORT.md`）**：在 `0` 调试探针调用前提下，用真实手柄与眼手射线输入完成轻点触发 90° 变影（2 次）、双通道拖转雕塑（4 次）、15 秒导览中途真拖动打断、实时 `AudioTrack` 声学触发与静音切换，以及真实点击 UI 导出闭水 STL，全程 `0` 异常。
- **全关 14 份导出 STL 独立 Python 半边审计（`docs/STL_TOPOLOGY_REPORT.md`）**：从模拟器拉回全部 **13 关典藏 + 1 份工坊自绘** 共 **14 份**原始 Binary STL，经独立 Python 半边脚本核验 **14 / 14 闭水 2-流形 PASS**（`shells=1`、`open=0`、`nonManifold=0`、`degen=0`、`minZ=0.000 mm`）。
- **30 分钟连续流式稳定性压测（`soak_evidence/SOAK_SUMMARY.md`）**：在 PICO Emulator 6.3.0 上完成 **1830 秒**流式日志压测 **PASS**（2,886 行无截断日志、同 PID `23413→23413`、`0` 异常、221 次状态回读 0 流形缺陷、113 次实时声学触发、6 次 15 秒导览与 6 轮闭水 STL/JSON 双向读写、PSS 稳态 **230.7–250.7 MB** / 均值 `243.3 MB`）；模拟器 ART `Rebuild` 均值 **21.83 ms**，`FAST_96` 交互投影（2,251 样本）纯渲染均值 **3.97 ms**、端到端中位数 **P50 43.19 ms** / P95 `147.76 ms`，静止精修 `HQ_256`（115 样本）渲染均值 **19.8 ms**、中位数 **P50 232.85 ms**。
- **验证边界说明**：图形渲染、真输入测试、STL/JSON 落盘与稳定性压测均在 PICO Emulator 6.3.0 上完成，尚未在实体 PICO 头显上进行真机佩戴舒适度与硬件端到端帧率验收，也尚未将导出的 STL 实际送入物理 3D 打印机完成切片与打印；本地构建的 `app-release-unsigned.apk` 为未签名产物，正式发布包由 Vibe Lab 云构建平台签名生成。

## 目录结构

```text
app/src/main/java/com/bykite/shadowsculpt/
├── shadowcore/                    # 纯 Kotlin 零依赖计算几何与离线声学核
│   ├── SilhouetteGrid.kt          # 24x24 二值剪影、对称/微移/居中/润色/翻转与 ASCII 编解码
│   ├── VoxelVolume.kt             # 24³ 体素容器、6/26-邻域连通与 2x2x2 流形查找表
│   ├── RowCompatibility.kt        # 双/三面可实现性诊断与最小闭合包络对齐
│   ├── VisualHullSolver.kt        # 视觉壳求解、悬挑优先防捏合雕刻、流形修补与 MST 面桥接
│   ├── Editions.kt               # 三种构图的投影比较与推荐
│   ├── SurfaceFit.kt             # 轮廓约束与连续曲面拟合
│   ├── PrintLight.kt             # 点光源试光、灯距和底部支撑估算
│   ├── GreedyMesher.kt            # 无 T-junction 共形 Greedy Meshing + 27 邻域顶点 AO
│   ├── SoftShadowProjector.kt     # 双档（FAST_96 / HQ_256）软半影投影与自适应目标细丝轮廓
│   ├── GalleryAcousticSynth.kt    # 纯 Kotlin 44.1 kHz 离线美术馆声学合成器（0 削波）
│   ├── StlExporter.kt             # Binary / ASCII STL 导出与半边闭水 2-流形拓扑校验
│   ├── ShadowBlueprintCodec.kt    # 开源 .shadow.json 蓝图编解码器
│   └── PresetCatalog.kt           # 13 关原创展品（含零桥接 G·E·B）与 19 枚工坊模板
├── audio/ShadowSoundEngine.kt     # 低延迟 AudioTrack 空间反馈引擎与静音开关
├── stage/
│   ├── GalleryProceduralMaterials.kt # 4 套 128² 程序化 PBR 纹理、灯具与加色体积光锥
│   └── ShadowGalleryStage.kt      # 90° 闭角舞台、双缓冲纹理、15s 导览与 2D/3D 统一输入
├── state/
│   ├── ShadowSculptStore.kt       # 三窗共享状态、24 步撤销重做、独立草稿与文件读写
│   └── ShadowSculptPersistence.kt # SharedPreferences 冷重启持久化与内存存储抽象
├── ui/                            # 左右双 Planar 窗、24x24 交互画板与可折叠几何体检抽屉
└── Main.kt                        # 3 窗共享空间容器注册与排布
```

## 本地构建与复现

环境要求：JDK 17、Gradle 8.13、AGP 8.13.2、Android SDK 35（`minSdk 35`、`targetSdk 35`、`arm64-v8a`）。

```bash
# 运行 JVM 单元测试
./gradlew :app:testDebugUnitTest --no-daemon

# 构建 Debug APK / Release APK
./gradlew :app:assembleDebug --no-daemon
./gradlew :app:assembleRelease --no-daemon
```

## 开源协议

基于 [Apache-2.0](LICENSE) 协议开源。`.shadow.json` 蓝图规范见 [docs/SHADOW_BLUEPRINT_SPEC.md](docs/SHADOW_BLUEPRINT_SPEC.md)。
