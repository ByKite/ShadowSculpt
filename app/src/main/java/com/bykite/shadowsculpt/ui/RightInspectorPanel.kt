package com.bykite.shadowsculpt.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.state.AppMode
import com.bykite.shadowsculpt.state.SurfaceFinish
import com.bykite.shadowsculpt.state.DuetStep
import com.bykite.shadowsculpt.state.GalleryMaterialPreset
import com.bykite.shadowsculpt.state.ShadowSculptStore
import com.bykite.shadowsculpt.state.ShadowSculptUiState
import com.bykite.shadowsculpt.state.WorkshopFaceTab
import com.pico.spatial.ui.design.Text
import java.util.Locale

/**
 * Right `Form.Planar` Companion Window:
 * - Puzzle Mode: Gallery spotlight switches, 4 museum procedural PBR materials, 3 carving modes & target hint previews
 * - Workshop Mode: Interactive 24x24 Face B / Face C canvas with symmetry, Bresenham strokes, right-side Undo/Redo, nudge/rotate90 & auto-align
 * - Two-Tier Museum Export Deck: compact single-bar topology seal + 1-tap expandable `shadowcore` telemetry drawer + Real `.STL` / `.shadow.json` Export
 */
@Composable
fun RightInspectorPanel() {
    val state by ShadowSculptStore.state.collectAsState()
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }

    fun export(write: () -> Unit) {
        exporting = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { write() }
            } finally {
                exporting = false
            }
        }
    }

    GalleryPanelScaffold(modifier = Modifier.fillMaxSize()) {
        if (state.duet == DuetStep.GOLD || state.duet == DuetStep.JADE) {
            DuetCompanion(state)
            return@GalleryPanelScaffold
        }
        val scroll = rememberScrollState()
        androidx.compose.runtime.LaunchedEffect(state.proofOpen, state.mode) { scroll.scrollTo(0) }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.duet == null) {
                    GalleryActionButton(if (state.proofOpen) "返回编辑" else "打印前试光",
                        GalleryPalette.ChampagneGold, true, semanticId = "proof_toggle", modifier = Modifier.weight(1f)) {
                        ShadowSculptStore.showProof(!state.proofOpen)
                    }
                } else {
                    Text("双影试光", color = GalleryPalette.ChampagneGold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                }
                SurfaceFinish.entries.forEach { finish ->
                    GalleryPillButton(finish.label, state.finish == finish,
                        enabled = !state.pendingInk, semanticId = "surface_${finish.name.lowercase()}") {
                        ShadowSculptStore.setSurface(finish)
                    }
                }
            }
            // Keep the B canvas stationary while a stroke temporarily breaks compatibility.
            if (!state.triAxisEnabled && state.finish == SurfaceFinish.FLOW &&
                state.carvingMode == CarvingMode.SCULPTED && !state.magicTourActive) EditionShelf(state)
            when {
                state.proofOpen || state.duet != null -> PrintProof(state)
                state.mode == AppMode.WORKSHOP -> WorkshopFaceBCContent(state)
                else -> PuzzleCuratorControls(state)
            }

            // Two-Tier Compact Museum Export Deck & Expandable Telemetry Drawer
            CompactMuseumExportCard(
                state = state,
                exporting = exporting,
                onExportStl = { export { ShadowSculptStore.exportBinaryStl(context, state, downloads = true) } },
                onSaveArtwork = {
                    if (state.duet == DuetStep.REVEAL) export { ShadowSculptStore.exportDuetCard(context, state) }
                    else ShadowSculptStore.exportBlueprintJson(context)
                },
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
        Text(text = "正交聚光灯控制（亦可直点 3D 光幕切换）", color = GalleryPalette.MutedStoneText, fontSize = 11.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GalleryPillButton(
                label = "暖金光 A",
                selected = state.lightAEnabled,
                accent = GalleryPalette.ChampagneGold,
                semanticId = "light_a_toggle",
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.setLights(a = !state.lightAEnabled) }
            )
            GalleryPillButton(
                label = "青瓷光 B",
                selected = state.lightBEnabled,
                accent = GalleryPalette.CeladonJade,
                semanticId = "light_b_toggle",
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.setLights(b = !state.lightBEnabled) }
            )
            GalleryPillButton(
                label = "月银地光 C",
                selected = state.lightCEnabled,
                accent = GalleryPalette.LunarSilver,
                semanticId = "light_c_toggle",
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
        Text(text = "材质 · 转动雕塑观察高光", color = GalleryPalette.MutedStoneText, fontSize = 11.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GalleryMaterialPreset.entries.forEach { preset ->
                val selected = state.materialPreset == preset
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = "mat_${preset.name.lowercase(Locale.US)}" }
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) GalleryPalette.ChampagneGoldSoft else GalleryPalette.GalleryCardElevated)
                        .border(
                            1.dp,
                            if (selected) GalleryPalette.ChampagneGold else GalleryPalette.HairlineBorder,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { ShadowSculptStore.setMaterial(preset) }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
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
        Text(text = "雕刻方式 · 选择美术馆雕琢与流线可比较造型", color = GalleryPalette.MutedStoneText, fontSize = 11.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CarvingMode.entries.forEach { mode ->
                GalleryPillButton(
                    label = mode.displayNameZh,
                    selected = state.carvingMode == mode,
                    accent = GalleryPalette.ChampagneGold,
                    semanticId = "carve_${mode.name.lowercase(Locale.US)}",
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
                semanticId = "toggle_target_hints",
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
                semanticId = "tab_face_b",
                onClick = { ShadowSculptStore.setRightFaceTab(WorkshopFaceTab.FACE_B) }
            )
            GalleryPillButton(
                label = WorkshopFaceTab.FACE_C.labelZh,
                selected = state.rightFaceTab == WorkshopFaceTab.FACE_C,
                accent = GalleryPalette.LunarSilver,
                semanticId = "tab_face_c",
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
            semanticId = "toggle_tri_axis",
            onClick = { ShadowSculptStore.toggleTriAxisWorkshop(!state.triAxisEnabled) }
        )
    }

    val editingC = state.rightFaceTab == WorkshopFaceTab.FACE_C && state.triAxisEnabled
    val activeFaceChar = if (editingC) 'C' else 'B'
    var guide by remember(activeFaceChar) { mutableStateOf<SilhouetteGrid?>(null) }
    val activeGrid = if (editingC) (state.faceC ?: SilhouetteGrid.empty(24)) else state.faceB
    val activeColor = if (editingC) GalleryPalette.LunarSilver else GalleryPalette.CeladonJade
    val conflictRows = if (editingC) emptySet() else state.solved.compatibility.bOnlyRows.toSet()
    val spillGrid = if (editingC) state.solved.bridgePreviewDiff?.extraShadowC else state.solved.bridgePreviewDiff?.extraShadowB

    // Right-panel ergonomic quick toolbar (Undo / Redo / Mirror / Flip / Clear)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GalleryPillButton(
            label = "撤(${state.undoHistory.size})",
            selected = state.canUndo,
            enabled = state.canUndo,
            accent = GalleryPalette.CeladonJade,
            semanticId = "workshop_undo_right",
            onClick = { ShadowSculptStore.undoWorkshop() }
        )
        GalleryPillButton(
            label = "重(${state.redoHistory.size})",
            selected = state.canRedo,
            enabled = state.canRedo,
            accent = GalleryPalette.LunarSilver,
            semanticId = "workshop_redo_right",
            onClick = { ShadowSculptStore.redoWorkshop() }
        )
        GalleryPillButton(
            label = "对称笔",
            selected = state.workshopMirrorX,
            accent = GalleryPalette.ChampagneGold,
            semanticId = "workshop_mirror_right",
            onClick = { ShadowSculptStore.toggleWorkshopMirrorX() }
        )
        Spacer(Modifier.weight(1f))
        GalleryPillButton(
            label = "翻转",
            selected = false,
            semanticId = "flip_bc",
            onClick = { ShadowSculptStore.flipFaceHorizontal(activeFaceChar) }
        )
        GalleryPillButton(
            label = "清空",
            selected = false,
            accent = GalleryPalette.TerracottaAlert,
            semanticId = "clear_bc",
            onClick = { ShadowSculptStore.clearFace(activeFaceChar) }
        )
    }

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        InteractiveSilhouetteCanvas(
            grid = activeGrid,
            guide = guide, flow = state.finish == SurfaceFinish.FLOW,
            fillColor = activeColor,
            conflictRowsBottomUp = conflictRows,
            mirrorX = state.workshopMirrorX,
            brushRadius = state.workshopBrushRadius,
            eraseMode = state.workshopEraseMode,
            bridgeSpillGrid = spillGrid,
            semanticId = "canvas_face_bc",
            modifier = Modifier.widthIn(max = 316.dp),
            onStrokeStart = { ShadowSculptStore.beginWorkshopStroke() },
            onStrokeEnd = { ShadowSculptStore.endWorkshopStroke() },
            onPaintCell = { col, row -> ShadowSculptStore.paintCell(activeFaceChar, col, row) },
            onPaintSegment = { fc, fr, tc, tr -> ShadowSculptStore.paintStrokeSegment(activeFaceChar, fc, fr, tc, tr) }
        )
    }

    // Nudge / Center / Smooth / Rotate 90° (especially useful for Face C top-down orientation)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GalleryPillButton(label = "←", selected = false, onClick = { ShadowSculptStore.nudgeFace(activeFaceChar, -1, 0) })
        GalleryPillButton(label = "↑", selected = false, onClick = { ShadowSculptStore.nudgeFace(activeFaceChar, 0, -1) })
        GalleryPillButton(label = "↓", selected = false, onClick = { ShadowSculptStore.nudgeFace(activeFaceChar, 0, 1) })
        GalleryPillButton(label = "→", selected = false, onClick = { ShadowSculptStore.nudgeFace(activeFaceChar, 1, 0) })
        Spacer(Modifier.weight(1f))
        GalleryPillButton(
            label = "居中",
            selected = false,
            accent = activeColor,
            onClick = { ShadowSculptStore.centerFace(activeFaceChar) }
        )
        GalleryPillButton(
            label = "填色",
            selected = false,
            semanticId = "fill_bc",
            onClick = { ShadowSculptStore.fillFace(activeFaceChar) }
        )
        GalleryPillButton(
            label = "润色",
            selected = false,
            accent = GalleryPalette.ChampagneGold,
            onClick = { ShadowSculptStore.smoothFace(activeFaceChar) }
        )
        if (editingC) {
            GalleryPillButton(
                label = "旋90°",
                selected = false,
                accent = GalleryPalette.LunarSilver,
                semanticId = "rotate_c_90",
                onClick = { ShadowSculptStore.rotateFace90('C') }
            )
        }
    }

    // Row Compatibility Banner + One-Tap Auto-Align Envelope
    val compat = state.solved.compatibility
    if (!compat.isCompatible) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(GalleryPalette.TerracottaSoft)
                .border(1.dp, GalleryPalette.TerracottaAlert, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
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
                semanticId = "workshop_auto_align_right",
                onClick = { ShadowSculptStore.autoAlignWorkshopEnvelopes() }
            )
        }
    }

    // Stamp Shelf for Face B / C + Carving Mode Switcher
    StampShelf(activeFaceChar, activeGrid, activeColor, guide) { guide = it }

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
private fun CompactMuseumExportCard(
    state: ShadowSculptUiState,
    exporting: Boolean,
    onExportStl: () -> Unit,
    onSaveArtwork: () -> Unit,
    onImportJson: () -> Unit
) {
    val m = state.solved.metrics
    val expanded = state.topologyDrawerExpanded
    val sealOk = !state.pendingInk && m.isPrintableSingleBody && !state.printMesh.isEmpty
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GalleryPalette.GalleryCard)
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Tier 1: Compact Museum Topology Seal + 1-Tap Drawer Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "topology_drawer_toggle" }
                .clip(RoundedCornerShape(10.dp))
                .background(GalleryPalette.GalleryCardElevated)
                .clickable { ShadowSculptStore.toggleTopologyDrawer() }
                .padding(horizontal = 9.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = if (state.pendingInk) "正在生成雕塑…" else if (sealOk) "单体 · 导出时校验闭水" else "⚠ ${m.componentCount}块 / ${m.nonManifoldEdgeCount}异边",
                    color = if (sealOk) GalleryPalette.EmeraldValid else GalleryPalette.TerracottaAlert,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${state.finish.label} · ${state.printMesh.triangleCount}△ · 设计边长 ${state.printSizeMm} mm",
                    color = GalleryPalette.MutedStoneText,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (expanded) "收起 ▴" else "几何体检 ▾",
                color = GalleryPalette.ChampagneGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        // Export & Blueprint Round-Trip Buttons (Always accessible above the expandable drawer!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GalleryActionButton(
                label = if (exporting) "处理中…" else "导出打印 STL",
                enabled = sealOk && !exporting,
                accent = GalleryPalette.ChampagneGold,
                filled = true,
                semanticId = "export_stl_btn",
                modifier = Modifier.weight(1f),
                onClick = onExportStl
            )
            GalleryActionButton(
                label = if (state.duet != null) "保存纪念卡" else "导出蓝图",
                enabled = !exporting,
                accent = GalleryPalette.CeladonJade,
                filled = false,
                semanticId = if (state.duet != null) "duet_card" else "export_json_btn",
                modifier = Modifier.weight(if (state.mode == AppMode.WORKSHOP) 0.72f else 0.9f),
                onClick = onSaveArtwork
            )
            if (state.mode == AppMode.WORKSHOP && state.duet == null) {
                GalleryActionButton(
                    label = "载入蓝图",
                    accent = GalleryPalette.LunarSilver,
                    filled = false,
                    semanticId = "import_json_btn",
                    modifier = Modifier.weight(0.72f),
                    onClick = onImportJson
                )
            }
        }

        state.lastExportMessage?.let { msg ->
            Text(
                text = msg,
                color = if (msg.startsWith("未导出")) GalleryPalette.TerracottaAlert else GalleryPalette.AlabasterText,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Tier 2: Collapsible Quantitative shadowcore 2x2 Telemetry Drawer
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetricTile(
                        title = "体素原稿 · 单实体",
                        value = if (sealOk) "单体 · 拓扑通过" else "${m.componentCount}块 / ${m.nonManifoldEdgeCount}异边",
                        sub = if (m.externalBridgeVoxelCount > 0) "6邻域面桥接 +${m.externalBridgeVoxelCount}" else "6邻域单连通 · 0捏合边",
                        accent = if (sealOk) GalleryPalette.EmeraldValid else GalleryPalette.TerracottaAlert,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        title = "原切面 · 共形降面",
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
                        title = "体素原稿 · 正交投影",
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
            }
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
