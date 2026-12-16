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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.state.SurfaceFinish
import com.bykite.shadowsculpt.shadowcore.CuratedLevel
import com.bykite.shadowsculpt.shadowcore.PresetCatalog
import com.bykite.shadowsculpt.state.AppMode
import com.bykite.shadowsculpt.state.ShadowSculptStore
import com.bykite.shadowsculpt.state.ShadowSculptUiState
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import kotlin.math.roundToInt

/**
 * Left `Form.Planar` Companion Window:
 * - Puzzle / Gallery Mode: Live alignment gauges, 3-axis angle controls, 15s Magic Tour trigger, and 13 curated levels
 * - Workshop Mode: Interactive 24x24 Face A painter with symmetry mirror, Bresenham strokes, nudge/smooth, local auto-align & stamps
 */
@Composable
fun LeftCanvasPanel() {
    val state by ShadowSculptStore.state.collectAsState()
    val totalLevels = PresetCatalog.levels.size

    GalleryPanelScaffold(modifier = Modifier.fillMaxSize()) {
        if (state.duet != null) {
            DuetPanel(state)
            return@GalleryPanelScaffold
        }
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header & Mode Switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "幻影雕琢 · ShadowSculpt",
                        color = GalleryPalette.ChampagneGold,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (state.mode == AppMode.PUZZLE) {
                            "第 ${state.currentLevelIndex + 1}/$totalLevels 展品 · ${state.currentLevel.blueprint.title}"
                        } else {
                            "画出封闭轮廓，点「填色」生成实心剪影"
                        },
                        color = GalleryPalette.MutedStoneText,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GalleryPillButton(
                        label = "寻影解谜",
                        selected = state.mode == AppMode.PUZZLE,
                        accent = GalleryPalette.ChampagneGold,
                        semanticId = "mode_puzzle",
                        onClick = { ShadowSculptStore.setMode(AppMode.PUZZLE) }
                    )
                    GalleryPillButton(
                        label = "造物工坊",
                        selected = state.mode == AppMode.WORKSHOP,
                        accent = GalleryPalette.CeladonJade,
                        semanticId = "mode_workshop",
                        onClick = { ShadowSculptStore.setMode(AppMode.WORKSHOP) }
                    )
                }
            }

            if (state.mode == AppMode.PUZZLE) {
                PuzzleLeftContent(state)
            } else {
                WorkshopFaceAContent(state)
            }
        }
    }
}

@Composable
private fun PuzzleLeftContent(state: ShadowSculptUiState) {
    val totalLevels = PresetCatalog.levels.size

    // Alignment Telemetry Card
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GalleryPalette.GalleryCard)
            .border(
                1.dp,
                if (state.alignment.isLocked || state.alignment.isSwapped90Locked) {
                    GalleryPalette.ChampagneGold
                } else {
                    GalleryPalette.HairlineBorder
                },
                RoundedCornerShape(16.dp)
            )
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val badgeText = when {
                state.magicTourActive -> "✦ 15秒光影导览进行中 (${state.magicTourStep}/5)"
                state.alignment.isLocked -> "✦ 光影合璧 · 精准锁定"
                state.alignment.isSwapped90Locked -> "✦ 90° 变影成立 · A 幕已幻化 B 影"
                else -> "拖转中央雕塑或微调角度寻找真影"
            }
            Text(
                text = badgeText,
                color = if (state.alignment.isLocked || state.alignment.isSwapped90Locked || state.magicTourActive) {
                    GalleryPalette.ChampagneGold
                } else {
                    GalleryPalette.AlabasterText
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "已解锁 ${state.unlockedLevelIds.size}/$totalLevels",
                color = GalleryPalette.CeladonJade,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }

        MatchProgressBar(
            label = "暖金 A 幕（${state.currentLevel.faceALabel}）",
            ratio = state.alignment.wallAMatchA,
            accent = GalleryPalette.ChampagneGold
        )
        MatchProgressBar(
            label = "青瓷 B 幕（${state.currentLevel.faceBLabel}）",
            ratio = state.alignment.wallBMatchB,
            accent = GalleryPalette.CeladonJade
        )
        state.alignment.wallCMatchC?.let { matchC ->
            MatchProgressBar(
                label = "月银 C 地幕（${state.currentLevel.faceCLabel ?: "三面"}）",
                ratio = matchC,
                accent = GalleryPalette.LunarSilver
            )
        }

        if (state.justUnlockedLevelTitle != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(GalleryPalette.ChampagneGoldSoft)
                    .border(1.dp, GalleryPalette.ChampagneGold, RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "✦ 影魂归位！已点亮「${state.justUnlockedLevelTitle}」",
                    color = GalleryPalette.AlabasterText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                GalleryActionButton(
                    label = "下一展品 →",
                    accent = GalleryPalette.ChampagneGold,
                    filled = true,
                    semanticId = "btn_next_level",
                    onClick = { ShadowSculptStore.selectNextLevel() }
                )
            }
        } else if (!state.alignment.isLocked && !state.alignment.isSwapped90Locked) {
            val yawDiff = (-state.yawDeg).roundToInt()
            val pitchDiff = (-state.pitchDeg).roundToInt()
            val guidance = if (state.alignment.combinedScore >= 0.80f) {
                "✦ 逼近真影（${(state.alignment.combinedScore * 100).toInt()}%）· 松手或微调将磁吸锁定"
            } else {
                val yawHint = if (yawDiff >= 0) "右转 ${yawDiff}°" else "左转 ${-yawDiff}°"
                val pitchHint = if (pitchDiff >= 0) "上抬 ${pitchDiff}°" else "下压 ${-pitchDiff}°"
                "寻影罗盘：偏航$yawHint · 俯仰$pitchHint（光幕虚线为目标轮廓）"
            }
            Text(
                text = guidance,
                color = if (state.alignment.combinedScore >= 0.80f) GalleryPalette.ChampagneGold else GalleryPalette.MutedStoneText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    // Precision Angle Sliders + Quick Actions
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GalleryPalette.GalleryCard)
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(16.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        AngleSliderRow(
            label = "偏航 Yaw",
            valueDeg = state.yawDeg,
            range = -180f..180f,
            onChange = { ShadowSculptStore.setAngles(it, state.pitchDeg, state.rollDeg) }
        )
        AngleSliderRow(
            label = "俯仰 Pitch",
            valueDeg = state.pitchDeg,
            range = -85f..85f,
            onChange = { ShadowSculptStore.setAngles(state.yawDeg, it, state.rollDeg) }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GalleryActionButton(
                label = "0° 对齐",
                accent = GalleryPalette.EmeraldValid,
                semanticId = "btn_align_0",
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.alignToIdentity() }
            )
            GalleryActionButton(
                label = "90° 变影",
                accent = GalleryPalette.ChampagneGold,
                filled = true,
                semanticId = "btn_morph_90",
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.triggerMagicMorph90() }
            )
            GalleryActionButton(
                label = "打乱寻影",
                accent = GalleryPalette.TerracottaAlert,
                semanticId = "btn_scramble",
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.scrambleCurrentLevel() }
            )
        }
    }

    // 13-Level Gallery Catalog + Exhibition / Scramble Challenge / 15s Tour Controls
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$totalLevels 关美术馆典藏",
            color = GalleryPalette.MutedStoneText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            GalleryPillButton(
                label = "观赏 0°",
                selected = !state.puzzleChallengeMode,
                accent = GalleryPalette.ChampagneGold,
                semanticId = "challenge_mode_off",
                onClick = { ShadowSculptStore.setPuzzleChallengeMode(false) }
            )
            GalleryPillButton(
                label = "寻影挑战",
                selected = state.puzzleChallengeMode,
                accent = GalleryPalette.TerracottaAlert,
                semanticId = "challenge_mode_on",
                onClick = { ShadowSculptStore.setPuzzleChallengeMode(true) }
            )
            GalleryPillButton(
                label = if (state.magicTourActive) "停止导览" else "15s导览",
                selected = state.magicTourActive,
                accent = GalleryPalette.CeladonJade,
                semanticId = "btn_magic_tour",
                onClick = { ShadowSculptStore.toggleMagicTour() }
            )
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(PresetCatalog.levels, key = { it.blueprint.id }) { level ->
            LevelCatalogRow(
                level = level,
                selected = level.index == state.currentLevelIndex,
                unlocked = level.blueprint.id in state.unlockedLevelIds,
                onClick = {
                    ShadowSculptStore.selectLevel(level.index, startScrambled = state.puzzleChallengeMode)
                }
            )
        }
    }
}

@Composable
private fun AngleSliderRow(
    label: String,
    valueDeg: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            color = GalleryPalette.MutedStoneText,
            fontSize = 11.sp,
            modifier = Modifier.width(66.dp)
        )
        Slider(
            value = valueDeg.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "${valueDeg.roundToInt()}°",
            color = GalleryPalette.AlabasterText,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(38.dp)
        )
    }
}

@Composable
private fun LevelCatalogRow(
    level: CuratedLevel,
    selected: Boolean,
    unlocked: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) GalleryPalette.ChampagneGoldSoft else GalleryPalette.GalleryCard
    val border = if (selected) GalleryPalette.ChampagneGold else GalleryPalette.HairlineBorder
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "level_${level.blueprint.id}" }
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (level.blueprint.isTriAxis) GalleryPalette.LunarSoft else GalleryPalette.GalleryCardElevated)
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = String.format("%02d", level.index + 1),
                    color = if (level.blueprint.isTriAxis) GalleryPalette.LunarSilver else GalleryPalette.ChampagneGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Column {
                Text(
                    text = level.blueprint.title,
                    color = GalleryPalette.AlabasterText,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${level.wing.displayNameZh} · ${level.blueprint.subtitle}",
                    color = GalleryPalette.DimStoneText,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = if (unlocked) "✓ 已点亮" else "★".repeat(level.difficultyStars),
            color = if (unlocked) GalleryPalette.EmeraldValid else GalleryPalette.MutedStoneText,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun WorkshopFaceAContent(state: ShadowSculptUiState) {
    val compat = state.solved.compatibility
    var guide by remember { mutableStateOf<SilhouetteGrid?>(null) }
    val conflictRows = compat.aOnlyRows.toSet()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Row 1: Brush / Erase / Radius / Mirror / Undo(N) / Redo(N)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GalleryPillButton(
                label = "画笔",
                selected = !state.workshopEraseMode,
                accent = GalleryPalette.ChampagneGold,
                semanticId = "workshop_tool_brush",
                onClick = { ShadowSculptStore.setWorkshopTool(eraseMode = false) }
            )
            GalleryPillButton(
                label = "橡皮",
                selected = state.workshopEraseMode,
                accent = GalleryPalette.TerracottaAlert,
                semanticId = "workshop_tool_erase",
                onClick = { ShadowSculptStore.setWorkshopTool(eraseMode = true) }
            )
            GalleryPillButton(
                label = if (state.workshopBrushRadius == 0) "细笔" else "中笔",
                selected = true,
                accent = GalleryPalette.AlabasterText,
                semanticId = "workshop_tool_radius",
                onClick = {
                    val nextRadius = if (state.workshopBrushRadius == 0) 1 else 0
                    ShadowSculptStore.setWorkshopTool(brushRadius = nextRadius)
                }
            )
            GalleryPillButton(
                label = "对称笔",
                selected = state.workshopMirrorX,
                accent = GalleryPalette.ChampagneGold,
                semanticId = "workshop_mirror_x",
                onClick = { ShadowSculptStore.toggleWorkshopMirrorX() }
            )
            Spacer(Modifier.weight(1f))
            GalleryPillButton(
                label = "撤(${state.undoHistory.size})",
                selected = state.canUndo,
                enabled = state.canUndo,
                accent = GalleryPalette.CeladonJade,
                semanticId = "workshop_undo",
                onClick = { ShadowSculptStore.undoWorkshop() }
            )
            GalleryPillButton(
                label = "重(${state.redoHistory.size})",
                selected = state.canRedo,
                enabled = state.canRedo,
                accent = GalleryPalette.LunarSilver,
                semanticId = "workshop_redo",
                onClick = { ShadowSculptStore.redoWorkshop() }
            )
        }

        // 24x24 Interactive Canvas A (capped width so tools + local align banner + stamps fit cleanly)
        InteractiveSilhouetteCanvas(
            grid = state.faceA,
            guide = guide, flow = state.finish == SurfaceFinish.FLOW,
            fillColor = GalleryPalette.ChampagneGold,
            conflictRowsBottomUp = conflictRows,
            mirrorX = state.workshopMirrorX,
            brushRadius = state.workshopBrushRadius,
            eraseMode = state.workshopEraseMode,
            bridgeSpillGrid = state.solved.bridgePreviewDiff?.extraShadowA,
            semanticId = "canvas_face_a",
            modifier = Modifier.widthIn(max = 356.dp),
            onStrokeStart = { ShadowSculptStore.beginWorkshopStroke() },
            onStrokeEnd = { ShadowSculptStore.endWorkshopStroke() },
            onPaintCell = { col, row -> ShadowSculptStore.paintCell('A', col, row) },
            onPaintSegment = { fc, fr, tc, tr -> ShadowSculptStore.paintStrokeSegment('A', fc, fr, tc, tr) }
        )

        // Row 2: Compact Nudge & Geometry Helpers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GalleryPillButton(
                label = "←",
                selected = false,
                semanticId = "nudge_a_left",
                onClick = { ShadowSculptStore.nudgeFace('A', -1, 0) }
            )
            GalleryPillButton(
                label = "↑",
                selected = false,
                semanticId = "nudge_a_up",
                onClick = { ShadowSculptStore.nudgeFace('A', 0, -1) }
            )
            GalleryPillButton(
                label = "↓",
                selected = false,
                semanticId = "nudge_a_down",
                onClick = { ShadowSculptStore.nudgeFace('A', 0, 1) }
            )
            GalleryPillButton(
                label = "→",
                selected = false,
                semanticId = "nudge_a_right",
                onClick = { ShadowSculptStore.nudgeFace('A', 1, 0) }
            )
            Spacer(Modifier.weight(1f))
            GalleryPillButton(
                label = "居中",
                selected = false,
                accent = GalleryPalette.ChampagneGold,
                semanticId = "center_a",
                onClick = { ShadowSculptStore.centerFace('A') }
            )
            GalleryPillButton(
                label = "填色",
                selected = false,
                semanticId = "fill_a",
                onClick = { ShadowSculptStore.fillFace('A') }
            )
            GalleryPillButton(
                label = "润色",
                selected = false,
                accent = GalleryPalette.CeladonJade,
                semanticId = "smooth_a",
                onClick = { ShadowSculptStore.smoothFace('A') }
            )
            GalleryPillButton(
                label = "翻转",
                selected = false,
                semanticId = "flip_a",
                onClick = { ShadowSculptStore.flipFaceHorizontal('A') }
            )
            GalleryPillButton(
                label = "清空",
                selected = false,
                accent = GalleryPalette.TerracottaAlert,
                semanticId = "clear_a",
                onClick = { ShadowSculptStore.clearFace('A') }
            )
        }

        // Local 1-Tap Auto-Align Banner when any row/tri-axis conflict exists (no cross-panel hunt!)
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
                Text(
                    text = "⚠ 红标行包络冲突（A缺${compat.missingPixelsA} · B缺${compat.missingPixelsB}）",
                    color = GalleryPalette.AlabasterText,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                GalleryActionButton(
                    label = "一键对齐包络",
                    accent = GalleryPalette.ChampagneGold,
                    filled = true,
                    semanticId = "workshop_auto_align_left",
                    onClick = { ShadowSculptStore.autoAlignWorkshopEnvelopes() }
                )
            }
        } else {
            val spillCount = state.solved.bridgePreviewDiff?.totalExtraPixels ?: 0
            val tipText = if (guide != null) {
                "可清空画面后沿虚线描画。下方模板只换底稿，不会改动雕塑。"
            } else if (spillCount > 0) {
                "✦ 金框格为 6-邻域单壳桥接的额外投影（+$spillCount 像素）· 落笔实时重雕"
            } else {
                "点模板直接套用，或先点「描摹」保留底稿再清空画面"
            }
            Text(
                text = tipText,
                color = if (spillCount > 0) GalleryPalette.ChampagneGold else GalleryPalette.MutedStoneText,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth()
            )
        }

        StampShelf('A', state.faceA, GalleryPalette.ChampagneGold, guide) { guide = it }
        Spacer(Modifier.height(2.dp))
    }
}
