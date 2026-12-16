package com.bykite.shadowsculpt.shadowcore

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 2D binary silhouette mask used as an orthogonal shadow target.
 *
 * Coordinate convention:
 * - u in [0, size): horizontal axis, left to right
 * - v in [0, size): vertical axis, bottom (0) to top (size - 1)
 *   For UI canvases (top-down row), use [getScreenPixel] / [withScreenPixel].
 */
data class SilhouetteGrid(
    val size: Int = DEFAULT_GRID_SIZE,
    private val bits: BooleanArray
) {
    init {
        require(size in 4..64) { "Grid size must be in 4..64, got $size" }
        require(bits.size == size * size) { "Expected ${size * size} bits, got ${bits.size}" }
    }

    fun get(u: Int, v: Int): Boolean {
        if (u !in 0 until size || v !in 0 until size) return false
        return bits[v * size + u]
    }

    fun getScreenPixel(col: Int, rowTopDown: Int): Boolean =
        get(col, size - 1 - rowTopDown)

    fun withPixel(u: Int, v: Int, filled: Boolean): SilhouetteGrid {
        if (u !in 0 until size || v !in 0 until size) return this
        val copy = bits.copyOf()
        copy[v * size + u] = filled
        return SilhouetteGrid(size, copy)
    }

    fun withScreenPixel(col: Int, rowTopDown: Int, filled: Boolean): SilhouetteGrid =
        withPixel(col, size - 1 - rowTopDown, filled)

    fun withBrush(col: Int, rowTopDown: Int, radius: Int, filled: Boolean): SilhouetteGrid =
        withBrushMirrored(col, rowTopDown, radius, filled, false)

    fun withBrushMirrored(col: Int, rowTopDown: Int, radius: Int, filled: Boolean, mirrorX: Boolean) =
        withBrushLine(col, rowTopDown, col, rowTopDown, radius, filled, mirrorX)

    fun withBrushLine(
        fromCol: Int, fromRowTopDown: Int, toCol: Int, toRowTopDown: Int,
        radius: Int, filled: Boolean, mirrorX: Boolean = false
    ): SilhouetteGrid {
        val copy = bits.copyOf()
        var x = fromCol
        var y = fromRowTopDown
        val dx = abs(toCol - x)
        val dy = -abs(toRowTopDown - y)
        val sx = if (x < toCol) 1 else -1
        val sy = if (y < toRowTopDown) 1 else -1
        var error = dx + dy
        while (true) {
            for (dv in -radius..radius) {
                val v = size - 1 - y + dv
                if (v !in 0 until size) continue
                for (du in -radius..radius) {
                    val u = x + du
                    if (u !in 0 until size || du * du + dv * dv > radius * radius) continue
                    copy[v * size + u] = filled
                    if (mirrorX) copy[v * size + size - 1 - u] = filled
                }
            }
            if (x == toCol && y == toRowTopDown) break
            val twice = 2 * error
            if (twice >= dy) { error += dy; x += sx }
            if (twice <= dx) { error += dx; y += sy }
        }
        return SilhouetteGrid(size, copy)
    }

    fun shifted(du: Int, dv: Int) = fromFunction(size) { u, v -> get(u - du, v - dv) }

    fun centered(): SilhouetteGrid {
        val x = activeColRange() ?: return this
        val y = activeRowRange() ?: return this
        return shifted((size - 1 - x.last + x.first) / 2 - x.first, (size - 1 - y.last + y.first) / 2 - y.first)
    }

    private fun surrounded(u: Int, v: Int) =
        get(u - 1, v) && get(u + 1, v) && get(u, v - 1) && get(u, v + 1)

    fun dilated4() = fromFunction(size) { u, v ->
        get(u, v) || get(u - 1, v) || get(u + 1, v) || get(u, v - 1) || get(u, v + 1)
    }

    fun eroded4() = fromFunction(size) { u, v -> get(u, v) && surrounded(u, v) }

    /** Close pinholes, then open isolated specks with the same cross-shaped brush. */
    /** Only fill pixels unreachable from the border, keeping diagonal pen strokes sealed. */
    fun fillEnclosed(): SilhouetteGrid {
        val outside = BooleanArray(bits.size)
        val queue = IntArray(bits.size)
        var head = 0
        var tail = 0
        fun visit(x: Int, y: Int) {
            if (x !in 0 until size || y !in 0 until size) return
            val i = y * size + x
            if (bits[i] || outside[i]) return
            outside[i] = true
            queue[tail++] = i
        }
        for (i in 0 until size) {
            visit(i, 0)
            visit(i, size - 1)
            visit(0, i)
            visit(size - 1, i)
        }
        while (head < tail) {
            val i = queue[head++]
            val x = i % size
            val y = i / size
            visit(x - 1, y)
            visit(x + 1, y)
            visit(x, y - 1)
            visit(x, y + 1)
        }
        return SilhouetteGrid(size, BooleanArray(bits.size) { !outside[it] })
    }

    fun morphSmooth() = dilated4().eroded4().eroded4().dilated4()

    fun rotated90CW() = fromFunction(size) { u, v -> get(size - 1 - v, u) }

    fun extractOutline() = fromFunction(size) { u, v -> get(u, v) && !surrounded(u, v) }

    fun filledCount(): Int {
        var c = 0
        for (b in bits) if (b) c++
        return c
    }

    fun isEmpty(): Boolean = filledCount() == 0

    fun hasRow(v: Int): Boolean {
        if (v !in 0 until size) return false
        val base = v * size
        for (u in 0 until size) {
            if (bits[base + u]) return true
        }
        return false
    }

    fun hasCol(u: Int): Boolean {
        if (u !in 0 until size) return false
        for (v in 0 until size) {
            if (bits[v * size + u]) return true
        }
        return false
    }

    fun activeRowRange(): IntRange? {
        var minV = size
        var maxV = -1
        for (v in 0 until size) {
            if (hasRow(v)) {
                minV = min(minV, v)
                maxV = max(maxV, v)
            }
        }
        return if (maxV >= minV) minV..maxV else null
    }

    fun activeColRange(): IntRange? {
        var minU = size
        var maxU = -1
        for (u in 0 until size) {
            if (hasCol(u)) {
                minU = min(minU, u)
                maxU = max(maxU, u)
            }
        }
        return if (maxU >= minU) minU..maxU else null
    }

    fun flippedHorizontal(): SilhouetteGrid {
        val out = BooleanArray(size * size)
        for (v in 0 until size) {
            for (u in 0 until size) {
                out[v * size + (size - 1 - u)] = get(u, v)
            }
        }
        return SilhouetteGrid(size, out)
    }

    fun rawBitsCopy(): BooleanArray = bits.copyOf()

    /**
     * Serializes as top-down ASCII rows (`#` = filled, `.` = empty).
     */
    fun toAsciiRows(): List<String> = List(size) { rowTopDown ->
        val v = size - 1 - rowTopDown
        buildString(size) {
            for (u in 0 until size) {
                append(if (get(u, v)) '#' else '.')
            }
        }
    }

    fun iouWith(other: SilhouetteGrid): Float = iou(other, false)

    fun iouWithFlippedHorizontal(other: SilhouetteGrid): Float = iou(other, true)

    private fun iou(other: SilhouetteGrid, flip: Boolean): Float {
        require(size == other.size) { "Grid sizes differ: $size vs ${other.size}" }
        var inter = 0
        var union = 0
        for (i in bits.indices) {
            val a = bits[i]
            val b = other.bits[if (flip) i + size - 1 - 2 * (i % size) else i]
            if (a && b) inter++
            if (a || b) union++
        }
        return if (union == 0) 1f else inter.toFloat() / union.toFloat()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SilhouetteGrid) return false
        return size == other.size && bits.contentEquals(other.bits)
    }

    override fun hashCode(): Int = 31 * size + bits.contentHashCode()

    companion object {
        const val DEFAULT_GRID_SIZE = 24

        fun empty(size: Int = DEFAULT_GRID_SIZE): SilhouetteGrid =
            SilhouetteGrid(size, BooleanArray(size * size))

        fun filled(size: Int = DEFAULT_GRID_SIZE): SilhouetteGrid =
            SilhouetteGrid(size, BooleanArray(size * size) { true })

        fun fromFunction(size: Int = DEFAULT_GRID_SIZE, predicate: (u: Int, v: Int) -> Boolean): SilhouetteGrid {
            val arr = BooleanArray(size * size)
            for (v in 0 until size) {
                for (u in 0 until size) {
                    arr[v * size + u] = predicate(u, v)
                }
            }
            return SilhouetteGrid(size, arr)
        }

        /**
         * Parses top-down ASCII rows (`#`, `X`, `1`, `@` treated as filled).
         * Resamples cleanly if row count or column count differs from [targetSize].
         */
        fun fromAscii(rows: List<String>, targetSize: Int = DEFAULT_GRID_SIZE): SilhouetteGrid {
            require(rows.isNotEmpty()) { "ASCII silhouette cannot be empty" }
            val srcH = rows.size
            val srcW = rows.maxOf { it.length }.coerceAtLeast(1)
            val arr = BooleanArray(targetSize * targetSize)
            for (v in 0 until targetSize) {
                val rowTopDown = targetSize - 1 - v
                val srcRowIdx = if (srcH == targetSize) {
                    rowTopDown
                } else {
                    ((rowTopDown + 0.5f) * srcH / targetSize).toInt().coerceIn(0, srcH - 1)
                }
                val line = rows[srcRowIdx]
                for (u in 0 until targetSize) {
                    val srcColIdx = if (srcW == targetSize) {
                        u
                    } else {
                        ((u + 0.5f) * srcW / targetSize).toInt().coerceIn(0, srcW - 1)
                    }
                    val ch = if (srcColIdx < line.length) line[srcColIdx] else '.'
                    arr[v * targetSize + u] = (ch == '#' || ch == 'X' || ch == '1' || ch == '@')
                }
            }
            return SilhouetteGrid(targetSize, arr)
        }

        /**
         * Resamples vertical rows from [srcRange] onto [dstRange] while preserving horizontal positions.
         */
        fun remapVerticalSpan(
            grid: SilhouetteGrid,
            srcRange: IntRange,
            dstRange: IntRange
        ): SilhouetteGrid {
            val n = grid.size
            val out = BooleanArray(n * n)
            val srcSpan = (srcRange.last - srcRange.first).coerceAtLeast(1)
            val dstSpan = (dstRange.last - dstRange.first).coerceAtLeast(1)
            for (v in dstRange) {
                val t = (v - dstRange.first).toFloat() / dstSpan.toFloat()
                val srcV = (srcRange.first + t * srcSpan).roundToInt().coerceIn(srcRange.first, srcRange.last)
                for (u in 0 until n) {
                    out[v * n + u] = grid.get(u, srcV)
                }
            }
            return SilhouetteGrid(n, out)
        }

        /**
         * Resamples both horizontal and vertical active ranges into [dstURange] x [dstVRange].
         */
        fun remapBox(
            grid: SilhouetteGrid,
            dstURange: IntRange,
            dstVRange: IntRange
        ): SilhouetteGrid {
            val srcU = grid.activeColRange() ?: return grid
            val srcV = grid.activeRowRange() ?: return grid
            val n = grid.size
            val out = BooleanArray(n * n)
            val srcUSpan = (srcU.last - srcU.first).coerceAtLeast(1)
            val srcVSpan = (srcV.last - srcV.first).coerceAtLeast(1)
            val dstUSpan = (dstURange.last - dstURange.first).coerceAtLeast(1)
            val dstVSpan = (dstVRange.last - dstVRange.first).coerceAtLeast(1)
            for (v in dstVRange) {
                val tv = (v - dstVRange.first).toFloat() / dstVSpan.toFloat()
                val sv = (srcV.first + tv * srcVSpan).roundToInt().coerceIn(srcV.first, srcV.last)
                for (u in dstURange) {
                    val tu = (u - dstURange.first).toFloat() / dstUSpan.toFloat()
                    val su = (srcU.first + tu * srcUSpan).roundToInt().coerceIn(srcU.first, srcU.last)
                    out[v * n + u] = grid.get(su, sv)
                }
            }
            return SilhouetteGrid(n, out)
        }
    }
}
