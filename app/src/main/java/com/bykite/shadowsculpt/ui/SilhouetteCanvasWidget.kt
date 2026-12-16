package com.bykite.shadowsculpt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import com.bykite.shadowsculpt.shadowcore.SplineOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bykite.shadowsculpt.shadowcore.PresetCatalog
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.state.ShadowSculptStore
import kotlin.math.floor

/**
 * Interactive 24x24 silhouette drawing grid with:
 * - Seamless Bresenham stroke interpolation (`onPaintSegment`) so fast drags never skip pixels
 * - Optional horizontal symmetry mirror (`mirrorX`) with a champagne-gold centerline & live mirrored footprint
 * - Row-conflict margin bars & translucent external bridge spillover preview (`bridgeSpillGrid`)
 */
@Composable
fun InteractiveSilhouetteCanvas(
    grid: SilhouetteGrid,
    fillColor: Color,
    guide: SilhouetteGrid? = null,
    flow: Boolean = false,
    conflictRowsBottomUp: Set<Int> = emptySet(),
    mirrorX: Boolean = false,
    brushRadius: Int = 1,
    eraseMode: Boolean = false,
    bridgeSpillGrid: SilhouetteGrid? = null,
    semanticId: String? = null,
    modifier: Modifier = Modifier,
    onStrokeStart: () -> Unit = {},
    onStrokeEnd: () -> Unit = {},
    onPaintCell: (col: Int, rowTopDown: Int) -> Unit,
    onPaintSegment: ((fromCol: Int, fromRowTopDown: Int, toCol: Int, toRowTopDown: Int) -> Unit)? = null
) {
    val n = grid.size
    val contour = remember(grid, flow) {
        if (!flow) null else Path().apply {
            for (loop in SplineOutline(grid).loops) {
                val p = loop.first().start
                moveTo(p.x, n-p.y)
                for (s in loop) cubicTo(s.c1.x, n-s.c1.y, s.c2.x, n-s.c2.y, s.end.x, n-s.end.y)
                close()
            }
        }
    }
    val latestStrokeStart by rememberUpdatedState(onStrokeStart)
    val latestStrokeEnd by rememberUpdatedState(onStrokeEnd)
    val latestPaintCell by rememberUpdatedState(onPaintCell)
    val latestPaintSegment by rememberUpdatedState(onPaintSegment)
    var activeTouchCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .then(if (semanticId != null) Modifier.semantics { contentDescription = semanticId } else Modifier)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0E0D11))
            .border(
                width = if (mirrorX) 1.5.dp else 1.dp,
                color = if (mirrorX) GalleryPalette.ChampagneGold.copy(alpha = 0.72f) else GalleryPalette.HairlineBorder,
                shape = RoundedCornerShape(14.dp)
            )
            .pointerInput(n, semanticId) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    latestStrokeStart()
                    try {
                        var previous: Pair<Int, Int>? = null
                        var change = down
                        while (true) {
                            val pos = change.position
                            val col = floor(pos.x / size.width * n).toInt().coerceIn(0, n - 1)
                            val row = floor(pos.y / size.height * n).toInt().coerceIn(0, n - 1)
                            val cell = col to row
                            change.consume()
                            if (cell != previous) {
                                activeTouchCell = cell
                                val from = previous ?: cell
                                latestPaintSegment?.invoke(from.first, from.second, col, row)
                                    ?: latestPaintCell(col, row)
                                previous = cell
                            }
                            if (!change.pressed) break
                            change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        }
                    } finally {
                        activeTouchCell = null
                        latestStrokeEnd()
                    }
                }
            }
    ) {
        val cellW = size.width / n
        val cellH = size.height / n

        // 1. Highlight horizontal rows that have a Visual Hull row-coverage mismatch
        for (v in conflictRowsBottomUp) {
            val rowTopDown = n - 1 - v
            if (rowTopDown in 0 until n) {
                drawRect(
                    color = GalleryPalette.TerracottaAlert.copy(alpha = 0.22f),
                    topLeft = Offset(0f, rowTopDown * cellH),
                    size = Size(size.width, cellH)
                )
                drawRect(
                    color = GalleryPalette.TerracottaAlert,
                    topLeft = Offset(0f, rowTopDown * cellH),
                    size = Size(4.dp.toPx(), cellH)
                )
            }
        }

        // The tracing layer never enters the solver, undo history or STL.
        if (guide != null) {
            for (row in 0 until n) for (col in 0 until n) {
                if (guide.getScreenPixel(col, row) && !grid.getScreenPixel(col, row)) {
                    drawRect(fillColor.copy(alpha = 0.45f),
                        topLeft = Offset((col + 0.13f) * cellW, (row + 0.13f) * cellH),
                        size = Size(cellW * 0.74f, cellH * 0.74f),
                        style = Stroke(width = 1.2.dp.toPx()))
                }
            }
        }

        // The brush still edits the source grid. Render the very curves used in surface fitting.
        if (contour != null) {
            scale(cellW, cellH, pivot = Offset.Zero) { drawPath(contour, fillColor) }
        } else for (row in 0 until n) {
            for (col in 0 until n) {
                if (grid.getScreenPixel(col, row)) {
                    drawRect(
                        color = fillColor,
                        topLeft = Offset(col * cellW + 0.5f, row * cellH + 0.5f),
                        size = Size((cellW - 1f).coerceAtLeast(1f), (cellH - 1f).coerceAtLeast(1f))
                    )
                }
            }
        }

        // 3. Optional external-bridge shadow spillover ghost overlay
        if (bridgeSpillGrid != null && bridgeSpillGrid.size == n) {
            for (row in 0 until n) {
                for (col in 0 until n) {
                    if (bridgeSpillGrid.getScreenPixel(col, row)) {
                        drawRect(
                            color = GalleryPalette.TerracottaAlert.copy(alpha = 0.45f),
                            topLeft = Offset(col * cellW + 1f, row * cellH + 1f),
                            size = Size((cellW - 2f).coerceAtLeast(1f), (cellH - 2f).coerceAtLeast(1f))
                        )
                        drawRect(
                            color = GalleryPalette.ChampagneGold.copy(alpha = 0.80f),
                            topLeft = Offset(col * cellW + 1f, row * cellH + 1f),
                            size = Size((cellW - 2f).coerceAtLeast(1f), (cellH - 2f).coerceAtLeast(1f)),
                            style = Stroke(width = 1.2f)
                        )
                    }
                }
            }
        }

        // 4. Live brush footprint preview (+ mirrored footprint when mirrorX is enabled)
        activeTouchCell?.let { (tc, tr) ->
            val previewColor = if (eraseMode) GalleryPalette.TerracottaAlert else GalleryPalette.AlabasterText
            val r = brushRadius.coerceIn(0, 2)
            fun drawFootprint(centerCol: Int, centerRow: Int, alpha: Float) {
                for (dr in -r..r) {
                    for (dc in -r..r) {
                        if (r > 0 && dc * dc + dr * dr > r * r + 1) continue
                        val c = centerCol + dc
                        val rr = centerRow + dr
                        if (c in 0 until n && rr in 0 until n) {
                            drawRect(
                                color = previewColor.copy(alpha = alpha),
                                topLeft = Offset(c * cellW + 0.5f, rr * cellH + 0.5f),
                                size = Size((cellW - 1f).coerceAtLeast(1f), (cellH - 1f).coerceAtLeast(1f)),
                                style = Stroke(width = 1.6f)
                            )
                        }
                    }
                }
            }
            drawFootprint(tc, tr, 0.85f)
            if (mirrorX) {
                val mirrorCol = n - 1 - tc
                if (mirrorCol != tc) drawFootprint(mirrorCol, tr, 0.58f)
            }
        }

        // 5. Subtle gallery drafting grid lines + glowing symmetry centerline when mirrorX is active
        val gridLineColor = if (flow) Color(0x0EFFFFFF) else Color(0x26FFFFFF)
        val midLineColor = Color(0x45E8BE70)
        for (i in 1 until n) {
            val x = i * cellW
            val y = i * cellH
            val isMid = (i == n / 2)
            if (isMid && mirrorX) {
                drawLine(
                    color = GalleryPalette.ChampagneGold.copy(alpha = 0.34f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 6.0f
                )
                drawLine(
                    color = GalleryPalette.ChampagneGold,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 2.2f
                )
            } else {
                drawLine(
                    color = if (isMid) midLineColor else gridLineColor,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = if (isMid) 1.3f else 0.6f
                )
            }
            drawLine(
                color = if (isMid) midLineColor else gridLineColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = if (isMid) 1.3f else 0.6f
            )
        }
    }
}

/**
 * Compact read-only preview of a 24x24 silhouette target (used in hint cards and level badges).
 */
@Composable
fun MiniSilhouettePreview(
    grid: SilhouetteGrid,
    fillColor: Color,
    bgColor: Color = Color(0xFF141218),
    modifier: Modifier = Modifier
) {
    val n = grid.size
    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(10.dp))
    ) {
        val pad = size.width * 0.08f
        val drawSize = size.width - pad * 2f
        val cell = drawSize / n
        for (row in 0 until n) {
            for (col in 0 until n) {
                if (grid.getScreenPixel(col, row)) {
                    drawRect(
                        color = fillColor,
                        topLeft = Offset(pad + col * cell, pad + row * cell),
                        size = Size(cell + 0.4f, cell + 0.4f)
                    )
                }
            }
        }
    }
}

@Composable
fun StampShelf(face: Char, grid: SilhouetteGrid, accent: Color, guide: SilhouetteGrid?, setGuide: (SilhouetteGrid?) -> Unit) {
    val id = face.lowercaseChar()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GalleryPillButton(
            label = if (guide == null) "描摹" else "退出描摹",
            selected = guide != null,
            accent = accent,
            semanticId = "trace_$id",
            onClick = { setGuide(if (guide == null) grid.extractOutline() else null) }
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(PresetCatalog.workshopStamps, key = { "${id}_${it.id}" }) { stamp ->
                GalleryPillButton(
                    label = stamp.label,
                    selected = false,
                    accent = accent,
                    semanticId = "stamp_${id}_${stamp.id}",
                    onClick = {
                        if (guide != null) setGuide(stamp.grid.extractOutline())
                        else ShadowSculptStore.applyStamp(face, stamp.grid, stamp.label)
                    }
                )
            }
        }
    }
}
