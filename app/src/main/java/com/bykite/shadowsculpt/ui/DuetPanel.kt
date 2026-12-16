package com.bykite.shadowsculpt.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.state.SurfaceFinish
import com.bykite.shadowsculpt.state.DuetStep
import com.bykite.shadowsculpt.state.ShadowSculptStore as Store
import com.bykite.shadowsculpt.state.ShadowSculptUiState
import com.pico.spatial.ui.design.Text

@Composable
fun DuetPanel(state: ShadowSculptUiState) {
    val gold = state.duet == DuetStep.GOLD
    val reveal = state.duet == DuetStep.REVEAL
    val face = if (gold) 'A' else 'B'
    val grid = if (gold) state.faceA else state.faceB
    val tint = if (gold) GalleryPalette.ChampagneGold else GalleryPalette.CeladonJade
    var guide by remember(face) { mutableStateOf<SilhouetteGrid?>(null) }
    var confirm by remember(state.duet) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (reveal) "双人双影   /   我们的纪念品" else if (gold) "01   /   暖金 · 第一位" else "02   /   青瓷 · 第二位",
                fontSize = 17.sp, fontWeight = FontWeight.Bold, color = tint, modifier = Modifier.weight(1f))
            GalleryPillButton("保存并退出", false, semanticId = "duet_exit", onClick = Store::exitDuet)
        }
        if (reveal) {
            Text("两幅手稿，一件雕塑", fontSize = 22.sp, color = GalleryPalette.AlabasterText)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniSilhouettePreview(state.faceA, GalleryPalette.ChampagneGold, modifier = Modifier.weight(1f))
                MiniSilhouettePreview(state.faceB, GalleryPalette.CeladonJade, modifier = Modifier.weight(1f))
            }
            Text("轻点雕塑，让两幅影子换位。右窗可试光，导出 STL 和纪念卡。", color = GalleryPalette.MutedStoneText, fontSize = 13.sp)
            GalleryActionButton("转动 90° · 交换影子", tint, true, semanticId = "duet_swap", onClick = Store::triggerMagicMorph90)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GalleryPillButton("返回修改青影", false, semanticId = "duet_back", onClick = Store::previousTurn)
                GalleryPillButton("另做一件", false, semanticId = "duet_new") { confirm = true }
            }
            if (confirm) {
                Text("将替换这份双人草稿。请先导出想保留的作品。", color = GalleryPalette.TerracottaAlert, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GalleryPillButton("取消", false) { confirm = false }
                    GalleryPillButton("清空双人草稿", false, semanticId = "duet_reset") { Store.startDuet(fresh = true) }
                }
            }
        } else {
            Text(if (gold) "画下你的轮廓，完成后把头显交给搭档。" else "金影已锁定。画出第二幅轮廓，右窗可预览高度调整。",
                color = GalleryPalette.AlabasterText, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                GalleryPillButton("画笔", !state.workshopEraseMode, tint) { Store.setWorkshopTool(eraseMode = false) }
                GalleryPillButton("橡皮", state.workshopEraseMode, tint) { Store.setWorkshopTool(eraseMode = true) }
                GalleryPillButton("对称", state.workshopMirrorX, tint, onClick = Store::toggleWorkshopMirrorX)
                GalleryPillButton("填色", false) { Store.fillFace(face) }
                GalleryPillButton("撤销", false, enabled = state.canUndo, onClick = Store::undoWorkshop)
                GalleryPillButton("清空", false) { Store.clearFace(face) }
            }
            key(face) {
                InteractiveSilhouetteCanvas(grid = grid, fillColor = tint, guide = guide, flow = state.finish == SurfaceFinish.FLOW,
                    brushRadius = state.workshopBrushRadius, mirrorX = state.workshopMirrorX, eraseMode = state.workshopEraseMode,
                    modifier = Modifier.widthIn(max = 340.dp), semanticId = "duet_canvas_$face",
                    onStrokeStart = Store::beginWorkshopStroke, onStrokeEnd = Store::endWorkshopStroke,
                    onPaintCell = { x,y -> Store.paintCell(face, x, y) },
                    onPaintSegment = { x,y,u,v -> Store.paintStrokeSegment(face, x,y,u,v) })
            }
            StampShelf(face, grid, tint, guide) { guide = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!gold) GalleryPillButton("返回金影", false, semanticId = "duet_back", onClick = Store::previousTurn)
                GalleryActionButton(if (gold) "锁定金影 · 交给第二位" else "合成纪念品 · 试光", tint, true,
                    enabled = state.canAdvanceDuet, semanticId = "duet_next", modifier = Modifier.weight(1f),
                    onClick = Store::advanceDuet)
            }
        }
    }
}

@Composable
fun DuetCompanion(state: ShadowSculptUiState) {
    val gold = state.duet == DuetStep.GOLD
    val fit = remember(state.faceA, state.faceB) { if (gold) null else state.fitJade() }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (gold) "双人双影   /   一人一面" else "第一位的金影   /   已锁定", color = GalleryPalette.ChampagneGold,
            fontSize = 18.sp, fontWeight = FontWeight.Bold)
        MiniSilhouettePreview(state.faceA, GalleryPalette.ChampagneGold, modifier = Modifier.size(210.dp))
        if (gold) {
            Text("两人轮流在左窗画一幅画。第二位落笔后，两幅画在展台上合成一件雕塑。单人草稿会单独保留。",
                fontSize = 14.sp, color = GalleryPalette.AlabasterText)
        } else if (fit == null) {
            Text("请接过头显，在左窗画出你的青影。", fontSize = 14.sp, color = GalleryPalette.CeladonJade)
        } else if (!state.solved.compatibility.isCompatible) {
            Text("青影高度不一致   /   原稿与调整预览", color = GalleryPalette.CeladonJade, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MiniSilhouettePreview(state.faceB, GalleryPalette.MutedStoneText, modifier = Modifier.size(132.dp))
                MiniSilhouettePreview(fit, GalleryPalette.CeladonJade, modifier = Modifier.size(132.dp))
            }
            GalleryActionButton("只调整青影高度 · 可撤销", GalleryPalette.CeladonJade, true,
                semanticId = "duet_fit", onClick = Store::autoAlignWorkshopEnvelopes)
        } else {
            Text(if (state.canAdvanceDuet) "双影已对齐，在左窗合成并试光。" else "请连起分散的笔画，再合成纪念品。",
                color = GalleryPalette.CeladonJade, fontSize = 14.sp)
        }
    }
}
