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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * - Puzzle / Gallery Mode: Live alignment gauges, 3-axis angle controls, and 12 curated levels
 * - Workshop Mode: Interactive 24x24 Face A (Warm Amber Curtain) silhouette painter + stamp shelf
 */
@Composable
fun LeftCanvasPanel() {
    val state by ShadowSculptStore.state.collectAsState()

    GalleryPanelScaffold(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                            "第 ${state.currentLevelIndex + 1}/12 展品 · ${state.currentLevel.blueprint.title}"
                        } else {
                            "A 面暖金光幕画板 · 实时 Visual Hull 雕琢"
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
                        onClick = { ShadowSculptStore.setMode(AppMode.PUZZLE) }
                    )
                    GalleryPillButton(
                        label = "造物工坊",
                        selected = state.mode == AppMode.WORKSHOP,
                        accent = GalleryPalette.CeladonJade,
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
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val badgeText = when {
                state.alignment.isLocked -> "✦ 光影合璧 · 双幕精准锁定"
                state.alignment.isSwapped90Locked -> "✦ 90° 变影成立 · A 幕已幻化 B 影"
                else -> "拖转中央雕塑或微调角度寻找真影"
            }
            Text(
                text = badgeText,
                color = if (state.alignment.isLocked || state.alignment.isSwapped90Locked) {
                    GalleryPalette.ChampagneGold
                } else {
                    GalleryPalette.AlabasterText
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "已解锁 ${state.unlockedLevelIds.size}/${PresetCatalog.levels.size}",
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
                    onClick = { ShadowSculptStore.selectNextLevel() }
                )
            }
        } else if (!state.alignment.isLocked && !state.alignment.isSwapped90Locked) {
            val yawDiff = (-state.yawDeg).roundToInt()
            val pitchDiff = (-state.pitchDeg).roundToInt()
            val guidance = if (state.alignment.combinedScore >= 0.80f) {
                "✦ 逼近真影（${(state.alignment.combinedScore * 100).toInt()}%）· 继续微调可磁吸锁定"
            } else {
                val yawHint = if (yawDiff >= 0) "右转 ${yawDiff}°" else "左转 ${-yawDiff}°"
                val pitchHint = if (pitchDiff >= 0) "上抬 ${pitchDiff}°" else "下压 ${-pitchDiff}°"
                "寻影罗盘：偏航$yawHint · 俯仰$pitchHint"
            }
            Text(
                text = guidance,
                color = if (state.alignment.combinedScore >= 0.80f) GalleryPalette.ChampagneGold else GalleryPalette.MutedStoneText,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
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
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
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
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.alignToIdentity() }
            )
            GalleryActionButton(
                label = "90° 变影",
                accent = GalleryPalette.ChampagneGold,
                filled = true,
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.triggerMagicMorph90() }
            )
            GalleryActionButton(
                label = "打乱挑战",
                accent = GalleryPalette.TerracottaAlert,
                modifier = Modifier.weight(1f),
                onClick = { ShadowSculptStore.scrambleCurrentLevel() }
            )
        }
    }

    // 12-Level Gallery Catalog + Exhibition / Scramble Challenge Mode Switch
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "12 关美术馆典藏",
            color = GalleryPalette.MutedStoneText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            GalleryPillButton(
                label = "观赏 0°",
                selected = !state.puzzleChallengeMode,
                accent = GalleryPalette.ChampagneGold,
                onClick = { ShadowSculptStore.setPuzzleChallengeMode(false) }
            )
            GalleryPillButton(
                label = "寻影挑战",
                selected = state.puzzleChallengeMode,
                accent = GalleryPalette.TerracottaAlert,
                onClick = { ShadowSculptStore.setPuzzleChallengeMode(true) }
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
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = if (unlocked) "✓ 已点亮" else "★".repeat(level.difficultyStars),
            color = if (unlocked) GalleryPalette.EmeraldValid else GalleryPalette.MutedStoneText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun WorkshopFaceAContent(state: ShadowSculptUiState) {
    val compat = state.solved.compatibility
    val conflictRows = compat.aOnlyRows.toSet()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GalleryPillButton(
            label = "画笔",
            selected = !state.workshopEraseMode,
            accent = GalleryPalette.ChampagneGold,
            onClick = { ShadowSculptStore.setWorkshopTool(eraseMode = false) }
        )
        GalleryPillButton(
            label = "橡皮",
            selected = state.workshopEraseMode,
            accent = GalleryPalette.TerracottaAlert,
            onClick = { ShadowSculptStore.setWorkshopTool(eraseMode = true) }
        )
        GalleryPillButton(
            label = if (state.workshopBrushRadius == 0) "细笔" else "中笔",
            selected = true,
            accent = GalleryPalette.AlabasterText,
            onClick = {
                val nextRadius = if (state.workshopBrushRadius == 0) 1 else 0
                ShadowSculptStore.setWorkshopTool(brushRadius = nextRadius)
            }
        )
        Spacer(Modifier.weight(1f))
        GalleryPillButton(
            label = "撤销",
            selected = state.canUndo,
            accent = GalleryPalette.CeladonJade,
            onClick = { ShadowSculptStore.undoWorkshop() }
        )
        GalleryPillButton(
            label = "重做",
            selected = state.canRedo,
            accent = GalleryPalette.LunarSilver,
            onClick = { ShadowSculptStore.redoWorkshop() }
        )
        GalleryPillButton(
            label = "翻转",
            selected = false,
            onClick = { ShadowSculptStore.flipFaceHorizontal('A') }
        )
        GalleryPillButton(
            label = "清空",
            selected = false,
            accent = GalleryPalette.TerracottaAlert,
            onClick = { ShadowSculptStore.clearFace('A') }
        )
    }

    // 24x24 Interactive Canvas A
    InteractiveSilhouetteCanvas(
        grid = state.faceA,
        fillColor = GalleryPalette.ChampagneGold,
        conflictRowsBottomUp = conflictRows,
        onStrokeStart = { ShadowSculptStore.beginWorkshopStroke() },
        onStrokeEnd = { ShadowSculptStore.endWorkshopStroke() },
        onPaintCell = { col, row -> ShadowSculptStore.paintCell('A', col, row) }
    )

    if (conflictRows.isNotEmpty()) {
        Text(
            text = "⚠ 左侧红标行仅 A 面有像素（缺 B 面对应层），可在右窗一键对齐包络",
            color = GalleryPalette.TerracottaAlert,
            fontSize = 11.sp
        )
    } else {
        Text(
            text = "点选下方模板快速填充 A 面（每次落笔 2ms 实时重雕中央 3D 雕塑）",
            color = GalleryPalette.MutedStoneText,
            fontSize = 11.sp
        )
    }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(PresetCatalog.workshopStamps, key = { "A_${it.id}" }) { stamp ->
            GalleryPillButton(
                label = stamp.label,
                selected = false,
                accent = GalleryPalette.ChampagneGold,
                onClick = { ShadowSculptStore.applyStamp('A', stamp.grid, stamp.label) }
            )
        }
    }
    Spacer(Modifier.height(2.dp))
}
