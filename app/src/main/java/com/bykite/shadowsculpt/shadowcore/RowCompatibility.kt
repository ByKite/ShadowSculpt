package com.bykite.shadowsculpt.shadowcore

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Row / plane compatibility diagnosis between orthogonal silhouette targets.
 */
data class CompatibilityReport(
    val isCompatible: Boolean,
    val aOnlyRows: List<Int>,
    val bOnlyRows: List<Int>,
    val missingPixelsA: Int,
    val missingPixelsB: Int,
    val missingPixelsC: Int
) {
    val totalMissingPixels: Int get() = missingPixelsA + missingPixelsB + missingPixelsC
}

data class AlignedSilhouettes(
    val faceA: SilhouetteGrid,
    val faceB: SilhouetteGrid,
    val faceC: SilhouetteGrid?,
    val reportAfterAlign: CompatibilityReport
)

/**
 * Checks whether target silhouettes `(A, B)` or `(A, B, C)` admit an exact 3D Visual Hull
 * with zero projection error, and provides deterministic envelope alignment when users draw
 * heights that do not match row-for-row.
 */
object RowCompatibility {

    fun check(
        faceA: SilhouetteGrid,
        faceB: SilhouetteGrid,
        faceC: SilhouetteGrid? = null
    ): CompatibilityReport {
        require(faceA.size == faceB.size) { "Face A and B grid sizes must match" }
        if (faceC != null) require(faceC.size == faceA.size) { "Face C grid size must match" }

        val n = faceA.size
        val aOnly = mutableListOf<Int>()
        val bOnly = mutableListOf<Int>()

        for (y in 0 until n) {
            val ha = faceA.hasRow(y)
            val hb = faceB.hasRow(y)
            if (ha && !hb) aOnly.add(y)
            if (hb && !ha) bOnly.add(y)
        }

        // Exact realizability via maximal Visual Hull projection check
        var missingA = 0
        var missingB = 0
        var missingC = 0

        if (faceC == null) {
            for (y in 0 until n) {
                val ha = faceA.hasRow(y)
                val hb = faceB.hasRow(y)
                if (ha && !hb) {
                    for (x in 0 until n) if (faceA.get(x, y)) missingA++
                }
                if (hb && !ha) {
                    for (z in 0 until n) if (faceB.get(z, y)) missingB++
                }
            }
        } else {
            val coverA = BooleanArray(n * n)
            val coverB = BooleanArray(n * n)
            val coverC = BooleanArray(n * n)
            for (y in 0 until n) {
                for (z in 0 until n) {
                    if (!faceB.get(z, y)) continue
                    for (x in 0 until n) {
                        if (faceA.get(x, y) && faceC.get(x, z)) {
                            coverA[y * n + x] = true
                            coverB[y * n + z] = true
                            coverC[z * n + x] = true
                        }
                    }
                }
            }
            for (v in 0 until n) {
                for (u in 0 until n) {
                    val idx = v * n + u
                    if (faceA.get(u, v) && !coverA[idx]) missingA++
                    if (faceB.get(u, v) && !coverB[idx]) missingB++
                    if (faceC.get(u, v) && !coverC[idx]) missingC++
                }
            }
        }

        val ok = missingA == 0 && missingB == 0 && missingC == 0
        return CompatibilityReport(
            isCompatible = ok,
            aOnlyRows = aOnly,
            bOnlyRows = bOnly,
            missingPixelsA = missingA,
            missingPixelsB = missingB,
            missingPixelsC = missingC
        )
    }

    /**
     * Aligns vertical spans of [faceA] and [faceB] (and optional [faceC] bounding envelopes)
     * so row coverage matches across faces.
     *
     * For 2-face inputs (faceC == null) where both faces are non-empty, guarantees
     * `reportAfterAlign.isCompatible == true`.
     */
    fun autoAlignEnvelopes(
        faceA: SilhouetteGrid,
        faceB: SilhouetteGrid,
        faceC: SilhouetteGrid? = null
    ): AlignedSilhouettes {
        val n = faceA.size
        val rangeYA = faceA.activeRowRange()
        val rangeYB = faceB.activeRowRange()
        if (rangeYA == null || rangeYB == null) {
            val report = check(faceA, faceB, faceC)
            return AlignedSilhouettes(faceA, faceB, faceC, report)
        }

        if (faceC == null) {
            val targetMinY = min(rangeYA.first, rangeYB.first)
            val targetMaxY = max(rangeYA.last, rangeYB.last)
            val dstRange = targetMinY..targetMaxY

            var alignedA = if (rangeYA == dstRange) faceA else SilhouetteGrid.remapVerticalSpan(faceA, rangeYA, dstRange)
            var alignedB = if (rangeYB == dstRange) faceB else SilhouetteGrid.remapVerticalSpan(faceB, rangeYB, dstRange)

            // Repair any isolated interior row gap where one face has pixels and the other is blank
            val bitsA = alignedA.rawBitsCopy()
            val bitsB = alignedB.rawBitsCopy()
            for (y in 0 until n) {
                val ha = rowHasAny(bitsA, n, y)
                val hb = rowHasAny(bitsB, n, y)
                if (ha && !hb) {
                    val col = nearestRowCentroidCol(bitsB, n, y)
                    bitsB[y * n + col] = true
                } else if (hb && !ha) {
                    val col = nearestRowCentroidCol(bitsA, n, y)
                    bitsA[y * n + col] = true
                }
            }
            alignedA = SilhouetteGrid(n, bitsA)
            alignedB = SilhouetteGrid(n, bitsB)
            return AlignedSilhouettes(alignedA, alignedB, null, check(alignedA, alignedB, null))
        } else {
            val rangeXA = faceA.activeColRange() ?: return AlignedSilhouettes(faceA, faceB, faceC, check(faceA, faceB, faceC))
            val rangeZB = faceB.activeColRange() ?: return AlignedSilhouettes(faceA, faceB, faceC, check(faceA, faceB, faceC))
            val rangeXC = faceC.activeColRange() ?: return AlignedSilhouettes(faceA, faceB, faceC, check(faceA, faceB, faceC))
            val rangeZC = faceC.activeRowRange() ?: return AlignedSilhouettes(faceA, faceB, faceC, check(faceA, faceB, faceC))

            val dstX = min(rangeXA.first, rangeXC.first)..max(rangeXA.last, rangeXC.last)
            val dstY = min(rangeYA.first, rangeYB.first)..max(rangeYA.last, rangeYB.last)
            val dstZ = min(rangeZB.first, rangeZC.first)..max(rangeZB.last, rangeZC.last)

            val alignedA = SilhouetteGrid.remapBox(faceA, dstX, dstY)
            val alignedB = SilhouetteGrid.remapBox(faceB, dstZ, dstY)
            val alignedC = SilhouetteGrid.remapBox(faceC, dstX, dstZ)
            return AlignedSilhouettes(alignedA, alignedB, alignedC, check(alignedA, alignedB, alignedC))
        }
    }

    private fun rowHasAny(bits: BooleanArray, n: Int, y: Int): Boolean {
        val base = y * n
        for (u in 0 until n) if (bits[base + u]) return true
        return false
    }

    private fun nearestRowCentroidCol(bits: BooleanArray, n: Int, targetY: Int): Int {
        var bestDist = Int.MAX_VALUE
        var bestRow = -1
        for (y in 0 until n) {
            if (!rowHasAny(bits, n, y)) continue
            val d = abs(y - targetY)
            if (d < bestDist) {
                bestDist = d
                bestRow = y
            }
        }
        if (bestRow < 0) return n / 2
        var sum = 0
        var count = 0
        val base = bestRow * n
        for (u in 0 until n) {
            if (bits[base + u]) {
                sum += u
                count++
            }
        }
        return if (count > 0) (sum / count).coerceIn(0, n - 1) else n / 2
    }
}
