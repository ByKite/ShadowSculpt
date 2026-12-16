package com.bykite.shadowsculpt.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.shadowsculpt.shadowcore.PrintLight
import com.bykite.shadowsculpt.state.ShadowSculptStore as Store
import com.bykite.shadowsculpt.state.ShadowSculptUiState
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun PrintProof(st: ShadowSculptUiState) {
    val mesh = st.printMesh
    if (mesh.isEmpty || st.pendingInk) {
        Text("请先画出两面有重叠高度的轮廓。", color = GalleryPalette.ChampagneGold, fontSize = 13.sp)
        return
    }
    val mm = st.printSizeMm
    val cm = st.lampDistanceCm
    // Show the current distance first. Changing lamps reuses both masks for this exact print.
    val proofs by key(mesh, st.faceA, st.faceB, mm) {
        produceState<Map<Int, PrintLight.Proof>>(emptyMap()) {
            for (distance in listOf(cm) + (PrintLight.distances - cm)) {
                val proof = withContext(Dispatchers.Default) {
                    PrintLight.measureBoth(mesh, st.faceA, st.faceB, mm, distance)
                }
                value = value + (distance to proof)
            }
        }
    }
    val footing by key(mesh) {
        produceState<Boolean?>(null) { value = withContext(Dispatchers.Default) { PrintLight.hasFooting(mesh) } }
    }
    val current = proofs[cm]
    fun extent(d: Int) = (mesh.maxBounds[d]-mesh.minBounds[d])*mm
    Text(String.format(Locale.US, "打印外形   %.1f × %.1f × %.1f mm   ·   宽 × 深 × 高", extent(0), extent(2), extent(1)),
        fontSize = 14.sp, color = GalleryPalette.AlabasterText, fontWeight = FontWeight.Bold)
    if (footing == false) {
        Text("按均匀实心估算，重心未落在支撑面内。建议另配底座，固定后再试光。",
            color = GalleryPalette.TerracottaAlert, fontSize = 12.sp)
    }
    ChoiceRow("设计边长 mm", PrintLight.sizes, mm, "size") { Store.setPrintSettings(it, cm) }
    ChoiceRow("距设计中心 cm", PrintLight.distances, cm, "lamp") { Store.setPrintSettings(mm, it) }
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (proofs.size < PrintLight.distances.size) {
            Text("正在比较五档灯距…", fontSize = 12.sp, color = GalleryPalette.MutedStoneText)
        } else {
            val best = PrintLight.recommend(proofs.values)
            val target = PrintLight.TARGET_PERCENT
            val reason = when {
                best.weaker < target / 100f -> String.format(Locale.US,
                    "五档均未达双面 $target%% · 推荐档较低一面 %.1f%%", best.weaker*100)
                cm < best.cm -> "灯距偏近 · 推荐双面达到 $target% 的最近档"
                else -> "双面达到 $target% 的最近档"
            }
            Text(reason, fontSize = 12.sp, color = GalleryPalette.AlabasterText, modifier = Modifier.weight(1f))
            if (best.cm == cm) {
                Text("已用推荐灯距  $cm cm", color = GalleryPalette.CeladonJade, fontSize = 12.sp)
            } else {
                GalleryPillButton("采用推荐  ${best.cm} cm", true, semanticId = "proof_recommend") {
                    Store.setPrintSettings(mm, best.cm)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (b in listOf(false, true)) {
            val proof = if (b) current?.b else current?.a
            val label = if (b) "青影 B" else "金影 A"
            val tint = if (b) GalleryPalette.CeladonJade else GalleryPalette.ChampagneGold
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (proof == null) {
                    Spacer(Modifier.size(158.dp))
                    Text("试光中…", color = tint, fontSize = 13.sp)
                } else {
                    val image = remember(proof) {
                        val colors = intArrayOf(0xff12131a.toInt(), 0xffff795c.toInt(), 0xff8695ff.toInt(),
                            if (b) 0xff83ddcf.toInt() else 0xffffd299.toInt())
                        val pixels = IntArray(proof.mask.size) { colors[proof.mask[it].toInt()] }
                        Bitmap.createBitmap(pixels, proof.side, proof.side, Bitmap.Config.ARGB_8888).asImageBitmap()
                    }
                    Image(image, label, Modifier.size(158.dp).clip(RoundedCornerShape(12.dp)))
                    Text(String.format(Locale.US, "%s   %.1f%%", label, proof.iou*100),
                        color = tint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    Text("金 / 青为重合，橙红为缺失，蓝紫为多出。百分比为与原稿的交并比。", fontSize = 11.sp, color = GalleryPalette.AlabasterText)
    Text("双幕随雕塑转动。上图按导出朝向模拟两盏相互垂直的点光源，已消除整体放大。近灯易失真，可移远灯或缩小作品。",
        fontSize = 11.sp, color = GalleryPalette.MutedStoneText)
    Text(String.format(Locale.US, "灯心相对底面 %+.1f mm   ·   打印前请检查薄壁与支撑", -mesh.minBounds[1]*mm),
        fontSize = 11.sp, color = GalleryPalette.ChampagneGold)
}

@Composable
private fun ChoiceRow(label: String, options: List<Int>, selected: Int, id: String, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = GalleryPalette.MutedStoneText)
        for (item in options) GalleryPillButton(item.toString(), item == selected,
            semanticId = "proof_${id}_$item", modifier = Modifier.weight(1f)) { onSelect(item) }
    }
}
