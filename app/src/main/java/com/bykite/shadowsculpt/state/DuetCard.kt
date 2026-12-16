package com.bykite.shadowsculpt.state

import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.shadowcore.SplineOutline
import java.util.Locale

/** A self-contained, printable card. The two paths record the authors' ink before mesh repair. */
object DuetCard {
    private fun ink(grid: SilhouetteGrid) = buildString {
        for (y in 0 until grid.size) {
            var x = 0
            while (x < grid.size) {
                if (!grid.getScreenPixel(x, y)) { x++; continue }
                val start = x
                while (x < grid.size && grid.getScreenPixel(x, y)) x++
                append("M$start $y h${x-start}v1H${start}Z")
            }
        }
    }

    private fun curves(grid: SilhouetteGrid) = buildString {
        fun point(p: SplineOutline.Point) = "${p.x} ${grid.size-p.y}"
        for (loop in SplineOutline(grid).loops) {
            append("M${point(loop.first().start)}")
            for (s in loop) append("C${point(s.c1)} ${point(s.c2)} ${point(s.end)}")
            append('Z')
        }
    }

    fun number(st: ShadowSculptUiState) =
        "%08X".format(Locale.US, 31*st.faceA.hashCode() + st.faceB.hashCode())

    fun svg(st: ShadowSculptUiState): String {
        require(st.duet == DuetStep.REVEAL && !st.printMesh.isEmpty)
        val mesh = st.printMesh
        val flow = st.finish == SurfaceFinish.FLOW
        fun drawing(grid: SilhouetteGrid) = if (flow) curves(grid) else ink(grid)
        val style = if (flow && st.carvingMode == CarvingMode.SCULPTED)
            "${st.finish.label} · ${st.solved.pose.label}" else st.finish.label
        val kind = if (flow) "曲线" else "原稿"
        val dimensions = listOf(0, 2, 1).joinToString(" × ") {
            "%.1f".format(Locale.US, (mesh.maxBounds[it]-mesh.minBounds[it])*st.printSizeMm)
        }
        val lampHeight = "%.1f".format(Locale.US, -mesh.minBounds[1]*st.printSizeMm)
        return """
            <svg xmlns="http://www.w3.org/2000/svg" width="1200" height="760" viewBox="0 0 1200 760">
              <title>双人双影 · ${number(st)}</title>
              <metadata id="original-ink">${ink(st.faceA)}|${ink(st.faceB)}</metadata>
              <defs>
                <radialGradient id="gold"><stop stop-color="#fff0c4"/><stop offset=".62" stop-color="#e7a95d"/><stop offset="1" stop-color="#693923"/></radialGradient>
                <radialGradient id="jade"><stop stop-color="#dbfff1"/><stop offset=".62" stop-color="#72cabf"/><stop offset="1" stop-color="#174a50"/></radialGradient>
                <linearGradient id="paper" x2="1" y2="1"><stop stop-color="#231f20"/><stop offset="1" stop-color="#09161b"/></linearGradient>
              </defs>
              <rect width="1200" height="760" fill="url(#paper)"/>
              <rect x="28" y="28" width="1144" height="704" rx="8" fill="none" stroke="#897762"/>
              <g font-family="Microsoft YaHei, PingFang SC, sans-serif" fill="#f7eccf">
                <text x="75" y="111" font-size="46" letter-spacing="9">双人双影</text>
                <text x="350" y="109" font-size="18" fill="#c7beb0" letter-spacing="4">幻影雕琢   /   SHADOWSCULPT</text>
                <text x="1125" y="108" text-anchor="end" font-size="20" letter-spacing="3">N° ${number(st)}</text>
                <path d="M75 146H1125 M75 594H1125" stroke="#736a5b"/>
                <circle cx="332" cy="350" r="163" fill="url(#gold)"/>
                <circle cx="868" cy="350" r="163" fill="url(#jade)"/>
                <path d="M495 350H705 M600 340l10 10-10 10-10-10Z" stroke="#d4bd87" fill="#d4bd87"/>
                <path d="${drawing(st.faceA)}" transform="translate(224 242) scale(9)" fill="#201b1d"/>
                <path d="${drawing(st.faceB)}" transform="translate(760 242) scale(9)" fill="#102328"/>
                <g font-size="22" text-anchor="middle" letter-spacing="5">
                  <text x="332" y="558" fill="#efc082">01   /   暖金$kind</text>
                  <text x="868" y="558" fill="#86d8ca">02   /   青瓷$kind</text>
                </g>
                <text x="75" y="648" font-size="23">$style   ·   $dimensions mm</text>
                <text x="1125" y="648" text-anchor="end" font-size="23">试光灯距   ${st.lampDistanceCm} cm</text>
                <text x="75" y="693" fill="#bdb9ad" font-size="18">按 STL 坐标，金灯从 −Y 侧、青灯从 −X 侧分别照向设计中心 (0, 0, $lampHeight) mm。实物投影可能与原稿有差异。</text>
              </g>
            </svg>
        """.trimIndent()
    }
}
