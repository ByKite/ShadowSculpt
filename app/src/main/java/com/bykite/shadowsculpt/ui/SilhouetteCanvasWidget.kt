package com.bykite.shadowsculpt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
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
            .pointerInput(n) {
                detectTapGestures { pos ->
                    latestStrokeStart()
                    val col = floor(pos.x / size.width * n).toInt().coerceIn(0, n - 1)
                    val row = floor(pos.y / size.height * n).toInt().coerceIn(0, n - 1)
                    val seg = latestPaintSegment
                    if (seg != null) seg(col, row, col, row) else latestPaintCell(col, row)
                    latestStrokeEnd()
                }
            }
            .pointerInput(n) {
                var lastCol = -1
                var lastRow = -1
                detectDragGestures(
                    onDragStart = { startPos ->
                        latestStrokeStart()
                        val col = floor(startPos.x / size.width * n).toInt().coerceIn(0, n - 1)
                        val row = floor(startPos.y / size.height * n).toInt().coerceIn(0, n - 1)
                        lastCol = col
                        lastRow = row
                        activeTouchCell = col to row
                        val seg = latestPaintSegment
                        if (seg != null) seg(col, row, col, row) else latestPaintCell(col, row)
                    },
                    onDragEnd = {
                        lastCol = -1
                        lastRow = -1
                        activeTouchCell = null
                        latestStrokeEnd()
                    },
                    onDragCancel = {
                        lastCol = -1
                        lastRow = -1
                        activeTouchCell = null
                        latestStrokeEnd()
                    }
                ) { change, _ ->
                    change.consume()
                    val pos = change.position
                    val col = floor(pos.x / size.width * n).toInt().coerceIn(0, n - 1)
                    val row = floor(pos.y / size.height * n).toInt().coerceIn(0, n - 1)
                    activeTouchCell = col to row
                    val prevC = if (lastCol >= 0) lastCol else col
                    val prevR = if (lastRow >= 0) lastRow else row
                    val seg = latestPaintSegment
                    if (seg != null) {
                        seg(prevC, prevR, col, row)
                    } else {
                        latestPaintCell(col, row)
                    }
                    lastCol = col
                    lastRow = row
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

        // 2. Filled silhouette cells
        for (row in 0 until n) {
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
        val gridLineColor = Color(0x26FFFFFF)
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
