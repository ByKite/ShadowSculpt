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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import kotlin.math.floor

/**
 * Interactive 24x24 silhouette drawing grid with row-conflict margin bars.
 *
 * Supports both tap and continuous drag painting/erasing; every cell edit triggers
 * millisecond-level real-time 3D Visual Hull re-sculpting.
 */
@Composable
fun InteractiveSilhouetteCanvas(
    grid: SilhouetteGrid,
    fillColor: Color,
    conflictRowsBottomUp: Set<Int> = emptySet(),
    modifier: Modifier = Modifier,
    onStrokeStart: () -> Unit = {},
    onStrokeEnd: () -> Unit = {},
    onPaintCell: (col: Int, rowTopDown: Int) -> Unit
) {
    val n = grid.size
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0E0D11))
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(14.dp))
            .pointerInput(n, onStrokeStart, onStrokeEnd, onPaintCell) {
                detectTapGestures { pos ->
                    onStrokeStart()
                    val col = floor(pos.x / size.width * n).toInt().coerceIn(0, n - 1)
                    val row = floor(pos.y / size.height * n).toInt().coerceIn(0, n - 1)
                    onPaintCell(col, row)
                    onStrokeEnd()
                }
            }
            .pointerInput(n, onStrokeStart, onStrokeEnd, onPaintCell) {
                detectDragGestures(
                    onDragStart = { startPos ->
                        onStrokeStart()
                        val col = floor(startPos.x / size.width * n).toInt().coerceIn(0, n - 1)
                        val row = floor(startPos.y / size.height * n).toInt().coerceIn(0, n - 1)
                        onPaintCell(col, row)
                    },
                    onDragEnd = { onStrokeEnd() },
                    onDragCancel = { onStrokeEnd() }
                ) { change, _ ->
                    change.consume()
                    val pos = change.position
                    val col = floor(pos.x / size.width * n).toInt().coerceIn(0, n - 1)
                    val row = floor(pos.y / size.height * n).toInt().coerceIn(0, n - 1)
                    onPaintCell(col, row)
                }
            }
    ) {
        val cellW = size.width / n
        val cellH = size.height / n

        // Highlight any horizontal rows that have a Visual Hull row-coverage mismatch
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

        // Filled silhouette cells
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

        // Subtle gallery drafting grid lines
        val gridLineColor = Color(0x26FFFFFF)
        val midLineColor = Color(0x45E8BE70)
        for (i in 1 until n) {
            val x = i * cellW
            val y = i * cellH
            val isMid = (i == n / 2)
            drawLine(
                color = if (isMid) midLineColor else gridLineColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = if (isMid) 1.3f else 0.6f
            )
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
