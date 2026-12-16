package com.bykite.shadowsculpt.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.shadowsculpt.shadowcore.Editions
import com.bykite.shadowsculpt.state.ShadowSculptStore
import com.bykite.shadowsculpt.state.ShadowSculptUiState
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun EditionShelf(st: ShadowSculptUiState) {
    // Keep the comparison across rotations and edition swaps, never across drawing edits.
    key(st.faceA, st.faceB, st.mode, st.duet, st.currentLevelIndex, st.printSizeMm, st.lampDistanceCm) {
        var open by remember { mutableStateOf(false) }
        val tint = GalleryPalette.CeladonJade
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GalleryPillButton(if (open) "收起造型" else "一稿三形", open, tint,
                enabled = st.canCompare, semanticId = "editions_toggle") { open = !open }
            Text(if (!st.canCompare) "两面画好并对齐后可比较造型"
                else if (open) "点选上展台   ·   金影 / 青影   ·   ${st.lampDistanceCm} cm"
                else "当前 · ${st.solved.pose.label}     同一双影，换一种造型",
                color = GalleryPalette.AlabasterText, fontSize = 12.sp)
        }
        if (open && st.canCompare) EditionOptions(st)
    }
}

@Composable
private fun EditionOptions(st: ShadowSculptUiState) {
    val tint = GalleryPalette.CeladonJade
    val choices by produceState<List<Editions.Choice>?>(null) {
        value = withContext(Dispatchers.Default) {
            Editions.compare(st.solved, st.printMesh, st.printSizeMm, st.lampDistanceCm)
        }
    }
    val options = choices
    if (options == null) {
        Text("正在比较造型与双影…", color = tint, fontSize = 13.sp)
        return
    }
    val pick = remember(options) { Editions.recommend(options) }
    if (pick == null) {
        Text("没有通过网格检查的造型，请连起分散的笔画。", color = tint, fontSize = 12.sp)
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (item in options) {
            val pose = item.solved.pose
            val active = pose == st.solved.pose
            val color = if (item === pick) GalleryPalette.ChampagneGold else tint
            val image = remember(item) {
                val pixels = IntArray(item.preview.size) { if (item.preview[it] > 0f)
                    (if (item === pick) 0xfff5cc90 else 0xff9ad7ca).toInt() else 0 }
                Bitmap.createBitmap(pixels, Editions.SIDE, Editions.SIDE, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
            val shape = RoundedCornerShape(14.dp)
            Column(Modifier.weight(1f).clip(shape).background(GalleryPalette.GalleryCard)
                .border(if (active) 2.dp else 1.dp, if (active) color else GalleryPalette.HairlineBorder, shape)
                .semantics { contentDescription = "edition_${pose.name.lowercase()}" }
                .clickable { ShadowSculptStore.applyEdition(st,item) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(pose.label + if (item === pick) " · 推荐" else "", color = color, fontSize = 13.sp)
                Image(image, "${pose.label}斜视轮廓", Modifier.size(76.dp))
                Text(String.format(Locale.US,"%.1f%% / %.1f%%", item.iouA*100, item.iouB*100),
                    color = GalleryPalette.AlabasterText, fontSize = 12.sp)
                Text(if (item.hasFooting) "重心在底面内" else "建议配底座",
                    color = GalleryPalette.MutedStoneText, fontSize = 11.sp)
            }
        }
    }
    Text(if (options.size == 1) "这组轮廓只生成了一种可用造型。"
        else "优先保住较弱的一面。精度相近时，兼顾曲面、重心与留白。",
        color = GalleryPalette.MutedStoneText, fontSize = 11.sp)
}
