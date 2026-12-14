package com.bykite.shadowsculpt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.PresetCatalog
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.state.AppMode
import com.bykite.shadowsculpt.state.GalleryMaterialPreset
import com.bykite.shadowsculpt.state.ShadowSculptStore
import com.bykite.shadowsculpt.state.ShadowSculptUiState
import com.bykite.shadowsculpt.state.WorkshopFaceTab
import com.pico.spatial.ui.design.Text
import java.util.Locale

/**
 * Right `Form.Planar` Companion Window:
 * - Puzzle Mode: Gallery spotlight switches, 4 museum PBR materials, 3 carving modes & target hint previews
 * - Workshop Mode: Interactive 24x24 Face B / Face C canvas, 3-axis toggle & one-tap Envelope Alignment
 * - Always visible footer: Quantitative `shadowcore` Geometry Inspector + Real `.STL` / `.shadow.json` Export Deck
 */
@Composable
fun RightInspectorPanel() {
    val state by ShadowSculptStore.state.collectAsState()
    val context = LocalContext.current

    GalleryPanelScaffold(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.mode == AppMode.WORKSHOP) {
                WorkshopFaceBCContent(state)
            } else {
                PuzzleCuratorControls(state)
            }

            // Always visible: Geometry Telemetry & Export Deck
            GeometryInspectorAndExportCard(
                state = state,
                onExportStl = { ShadowSculptStore.exportBinaryStl(context) },
                onExportJson = { ShadowSculptStore.exportBlueprintJson(context) },
                onImportJson = { ShadowSculptStore.importLatestBlueprintJson(context) }
            )
        }
    }
}

@Composable
private fun PuzzleCuratorControls(state: ShadowSculptUiState) {
    Text(
        text = "画廊灯光与材质台",
        color = GalleryPalette.CeladonJade,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold
    )

    // Spotlight Switches
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GalleryPalette.GalleryCard)
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text = "正交聚光灯控制", color = GalleryPalette.MutedStoneText, fontSize = 11.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GalleryPillButton(
                label = "暖金光 A",
                selected = state.lightAEnabled,
                accent = GalleryPalette.ChampagneGold,
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.setLights(a = !state.lightAEnabled) }
            )
            GalleryPillButton(
                label = "青瓷光 B",
                selected = state.lightBEnabled,
                accent = GalleryPalette.CeladonJade,
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.setLights(b = !state.lightBEnabled) }
            )
            GalleryPillButton(
                label = "月银地光 C",
                selected = state.lightCEnabled,
                accent = GalleryPalette.LunarSilver,
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.setLights(c = !state.lightCEnabled) }
            )
        }
    }

    // 4 Museum PBR Materials
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GalleryPalette.GalleryCard)
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text = "雕塑馆藏材质（4 套 PBR 质感）", color = GalleryPalette.MutedStoneText, fontSize = 11.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GalleryMaterialPreset.entries.forEach { preset ->
                val selected = state.materialPreset == preset
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) GalleryPalette.ChampagneGoldSoft else GalleryPalette.GalleryCardElevated)
                        .border(
                            1.dp,
                            if (selected) GalleryPalette.ChampagneGold else GalleryPalette.HairlineBorder,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { ShadowSculptStore.setMaterial(preset) }
                        .padding(vertical = 5.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Color((0xFF000000L or preset.baseRgbHex.toLong())))
                            .border(1.dp, Color(0x66FFFFFF), CircleShape)
                    )
                    Text(
                        text = preset.labelZh,
                        color = if (selected) GalleryPalette.AlabasterText else GalleryPalette.MutedStoneText,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }

    // Carving Modes
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GalleryPalette.GalleryCard)
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text = "冗余体素雕刻策略（100% 投影等价）", color = GalleryPalette.MutedStoneText, fontSize = 11.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CarvingMode.entries.forEach { mode ->
                GalleryPillButton(
                    label = mode.displayNameZh,
                    selected = state.carvingMode == mode,
                    accent = GalleryPalette.ChampagneGold,
                    modifier = Modifier.weight(1f),
                    onClick = { ShadowSculptStore.setCarvingMode(mode) }
                )
            }
        }
    }

    // Target Silhouette Reference Cards
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GalleryPalette.GalleryCard)
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "目标剪影参考", color = GalleryPalette.MutedStoneText, fontSize = 11.sp)
            GalleryPillButton(
                label = if (state.showTargetHints) "隐藏提示" else "显示提示",
                selected = state.showTargetHints,
                onClick = { ShadowSculptStore.toggleTargetHints() }
            )
        }
        if (state.showTargetHints) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    MiniSilhouettePreview(
                        grid = state.faceA,
                        fillColor = GalleryPalette.ChampagneGold,
                        modifier = Modifier.size(72.dp)
                    )
                    Text("A 幕 · ${state.currentLevel.faceALabel}", color = GalleryPalette.ChampagneGold, fontSize = 11.sp)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    MiniSilhouettePreview(
                        grid = state.faceB,
                        fillColor = GalleryPalette.CeladonJade,
                        modifier = Modifier.size(72.dp)
                    )
                    Text("B 幕 · ${state.currentLevel.faceBLabel}", color = GalleryPalette.CeladonJade, fontSize = 11.sp)
                }
                state.faceC?.let { gridC ->
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        MiniSilhouettePreview(
                            grid = gridC,
                            fillColor = GalleryPalette.LunarSilver,
                            modifier = Modifier.size(72.dp)
                        )
                        Text("C 幕 · ${state.currentLevel.faceCLabel ?: "地幕"}", color = GalleryPalette.LunarSilver, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkshopFaceBCContent(state: ShadowSculptUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GalleryPillButton(
                label = WorkshopFaceTab.FACE_B.labelZh,
                selected = state.rightFaceTab == WorkshopFaceTab.FACE_B,
                accent = GalleryPalette.CeladonJade,
                onClick = { ShadowSculptStore.setRightFaceTab(WorkshopFaceTab.FACE_B) }
            )
            GalleryPillButton(
                label = WorkshopFaceTab.FACE_C.labelZh,
                selected = state.rightFaceTab == WorkshopFaceTab.FACE_C,
                accent = GalleryPalette.LunarSilver,
                onClick = {
                    if (!state.triAxisEnabled) ShadowSculptStore.toggleTriAxisWorkshop(true)
                    ShadowSculptStore.setRightFaceTab(WorkshopFaceTab.FACE_C)
                }
            )
        }
        GalleryPillButton(
            label = if (state.triAxisEnabled) "三面体开" else "开启三面",
            selected = state.triAxisEnabled,
            accent = GalleryPalette.LunarSilver,
            onClick = { ShadowSculptStore.toggleTriAxisWorkshop(!state.triAxisEnabled) }
        )
    }

    val editingC = state.rightFaceTab == WorkshopFaceTab.FACE_C && state.triAxisEnabled
    val activeFaceChar = if (editingC) 'C' else 'B'
    val activeGrid = if (editingC) (state.faceC ?: SilhouetteGrid.empty(24)) else state.faceB
    val activeColor = if (editingC) GalleryPalette.LunarSilver else GalleryPalette.CeladonJade
    val conflictRows = if (editingC) emptySet() else state.solved.compatibility.bOnlyRows.toSet()

    InteractiveSilhouetteCanvas(
        grid = activeGrid,
        fillColor = activeColor,
        conflictRowsBottomUp = conflictRows,
        onStrokeStart = { ShadowSculptStore.beginWorkshopStroke() },
        onStrokeEnd = { ShadowSculptStore.endWorkshopStroke() },
        onPaintCell = { col, row -> ShadowSculptStore.paintCell(activeFaceChar, col, row) }
    )

    // Row Compatibility Banner + One-Tap Auto-Align Envelope
    val compat = state.solved.compatibility
    if (!compat.isCompatible) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(GalleryPalette.TerracottaSoft)
                .border(1.dp, GalleryPalette.TerracottaAlert, RoundedCornerShape(12.dp))
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val gapDetail = buildString {
                append("A缺${compat.missingPixelsA}·B缺${compat.missingPixelsB}")
                if (state.triAxisEnabled) append("·C缺${compat.missingPixelsC}")
            }
            Text(
                text = "投影冲突（$gapDetail）",
                color = GalleryPalette.AlabasterText,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f)
            )
            GalleryActionButton(
                label = "一键对齐包络",
                accent = GalleryPalette.ChampagneGold,
                filled = true,
                onClick = { ShadowSculptStore.autoAlignWorkshopEnvelopes() }
            )
        }
    }

    // Stamp Shelf for Face B / C + Carving Mode Switcher
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(PresetCatalog.workshopStamps, key = { "${activeFaceChar}_${it.id}" }) { stamp ->
            GalleryPillButton(
                label = stamp.label,
                selected = false,
                accent = activeColor,
                onClick = { ShadowSculptStore.applyStamp(activeFaceChar, stamp.grid, stamp.label) }
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CarvingMode.entries.forEach { mode ->
            GalleryPillButton(
                label = mode.displayNameZh,
                selected = state.carvingMode == mode,
                accent = GalleryPalette.ChampagneGold,
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.setCarvingMode(mode) }
            )
        }
    }
}

@Composable
private fun GeometryInspectorAndExportCard(
    state: ShadowSculptUiState,
    onExportStl: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit
) {
    val m = state.solved.metrics
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GalleryPalette.GalleryCard)
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "shadowcore 几何体检与 3D 导出",
                color = GalleryPalette.ChampagneGold,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = String.format(Locale.US, "重雕 %.1f ms", m.solveTimeMs + m.meshTimeMs),
                color = GalleryPalette.CeladonJade,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        // 2x2 Telemetry Grid
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MetricTile(
                title = "2-流形单实体",
                value = if (m.isWatertightManifold) "闭水流形 · 0缺陷" else "${m.componentCount}块 / ${m.nonManifoldEdgeCount}异边",
                sub = if (m.externalBridgeVoxelCount > 0) "6邻域面桥接 +${m.externalBridgeVoxelCount}" else "6邻域单连通 · 0捏合边",
                accent = if (m.isWatertightManifold) GalleryPalette.EmeraldValid else GalleryPalette.TerracottaAlert,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                title = "共形 Greedy 降面",
                value = String.format(Locale.US, "-%.1f%%", m.meshReductionRatio * 100f),
                sub = "${m.greedyTriangleCount}△ / 原 ${m.naiveTriangleCount}△",
                accent = GalleryPalette.CeladonJade,
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val fidelityStr = buildString {
                append("A ${(m.exactMatchRatioA * 100).toInt()}% · B ${(m.exactMatchRatioB * 100).toInt()}%")
                m.exactMatchRatioC?.let { append(" · C ${(it * 100).toInt()}%") }
            }
            MetricTile(
                title = "正交投影保真",
                value = fidelityStr,
                sub = "体素 ${m.voxelCount} (雕除 ${(m.carvedRatio * 100).toInt()}%)",
                accent = GalleryPalette.ChampagneGold,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                title = "视错觉惊奇度",
                value = "${m.surpriseIndex} / 100",
                sub = "悬垂体素 ${m.overhangVoxelCount}",
                accent = GalleryPalette.LunarSilver,
                modifier = Modifier.weight(1f)
            )
        }

        // Export & Blueprint Round-Trip Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GalleryActionButton(
                label = "导出 3D 打印 .STL",
                accent = GalleryPalette.ChampagneGold,
                filled = true,
                modifier = Modifier.weight(1f),
                onClick = onExportStl
            )
            GalleryActionButton(
                label = "导出蓝图",
                accent = GalleryPalette.CeladonJade,
                filled = false,
                modifier = Modifier.weight(if (state.mode == AppMode.WORKSHOP) 0.72f else 1f),
                onClick = onExportJson
            )
            if (state.mode == AppMode.WORKSHOP) {
                GalleryActionButton(
                    label = "载入蓝图",
                    accent = GalleryPalette.LunarSilver,
                    filled = false,
                    modifier = Modifier.weight(0.72f),
                    onClick = onImportJson
                )
            }
        }

        state.lastExportMessage?.let { msg ->
            Text(
                text = "✓ $msg",
                color = GalleryPalette.EmeraldValid,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun MetricTile(
    title: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(GalleryPalette.GalleryCardElevated)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = title, color = GalleryPalette.DimStoneText, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Text(
            text = value,
            color = accent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = sub,
            color = GalleryPalette.MutedStoneText,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
