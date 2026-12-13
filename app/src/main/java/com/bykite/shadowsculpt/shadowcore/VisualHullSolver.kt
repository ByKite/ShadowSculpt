package com.bykite.shadowsculpt.shadowcore

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class CarvingMode(val displayNameZh: String) {
    FULL_HULL("实心视觉壳"),
    SCULPTED("美术馆雕琢"),
    MINIMAL_ILLUSION("极简视错觉")
}

enum class BridgePolicy {
    /** Bridge strictly inside the Visual Hull (guarantees zero shadow distortion, may keep >1 component if hull itself is disjoint). */
    STRICT_SHADOW_ONLY,
    /** First bridge inside the Visual Hull; if strictly disjoint islands remain, add minimum 26-connected MST bridge for 3D printing. */
    PRINTABLE_SINGLE_COMPONENT
}

data class SculptureMetrics(
    val gridSize: Int,
    val hullVoxelCount: Int,
    val voxelCount: Int,
    val carvedRatio: Float,
    val componentCount: Int,
    val hullBridgeVoxelCount: Int,
    val externalBridgeVoxelCount: Int,
    val overhangVoxelCount: Int,
    val exactMatchRatioA: Float,
    val exactMatchRatioB: Float,
    val exactMatchRatioC: Float?,
    val surpriseIndex: Int,
    val naiveTriangleCount: Int,
    val greedyTriangleCount: Int,
    val meshReductionRatio: Float,
    val solveTimeMs: Double,
    val meshTimeMs: Double
) {
    val isPrintableSingleBody: Boolean get() = componentCount <= 1 && voxelCount > 0
}

data class SolvedSculpture(
    val volume: VoxelVolume,
    val surfaceVoxels: IntArray,
    val mesh: VoxelMesh,
    val targetA: SilhouetteGrid,
    val targetB: SilhouetteGrid,
    val targetC: SilhouetteGrid?,
    val compatibility: CompatibilityReport,
    val carvingMode: CarvingMode,
    val metrics: SculptureMetrics
)

/**
 * Pure-Kotlin 24^3 Visual Hull solver with:
 * 1. Exact orthogonal Visual Hull intersection (2-face XY/ZY or 3-face XY/ZY/XZ)
 * 2. Local 3x3x3 26-connectivity simple-point redundant voxel carving (preserves shadow & topology)
 * 3. Two-phase 26-neighborhood Minimum Spanning Tree bridging for 100% single-body 3D printability
 * 4. Integrated Greedy Meshing and quantitative telemetry
 */
object VisualHullSolver {

    fun solve(
        faceA: SilhouetteGrid,
        faceB: SilhouetteGrid,
        faceC: SilhouetteGrid? = null,
        carvingMode: CarvingMode = CarvingMode.SCULPTED,
        bridgePolicy: BridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
        autoAlignIfIncompatible: Boolean = false
    ): SolvedSculpture {
        val solveStartNs = System.nanoTime()

        val initialCompat = RowCompatibility.check(faceA, faceB, faceC)
        val effA: SilhouetteGrid
        val effB: SilhouetteGrid
        val effC: SilhouetteGrid?
        val effCompat: CompatibilityReport

        if (!initialCompat.isCompatible && autoAlignIfIncompatible) {
            val aligned = RowCompatibility.autoAlignEnvelopes(faceA, faceB, faceC)
            effA = aligned.faceA
            effB = aligned.faceB
            effC = aligned.faceC
            effCompat = aligned.reportAfterAlign
        } else {
            effA = faceA
            effB = faceB
            effC = faceC
            effCompat = initialCompat
        }

        val n = effA.size
        val hull = VoxelVolume(n)
        val countA = IntArray(n * n)
        val countB = IntArray(n * n)
        val countC = if (effC != null) IntArray(n * n) else null

        var hullVoxelCount = 0
        for (y in 0 until n) {
            for (z in 0 until n) {
                if (!effB.get(z, y)) continue
                for (x in 0 until n) {
                    if (!effA.get(x, y)) continue
                    if (effC != null && !effC.get(x, z)) continue
                    hull.set(x, y, z, true)
                    countA[y * n + x]++
                    countB[y * n + z]++
                    if (countC != null) countC[z * n + x]++
                    hullVoxelCount++
                }
            }
        }

        val working = hull.copy()

        // Step 2: Redundant voxel carving with local simple-point topology preservation
        if (hullVoxelCount > 0 && carvingMode != CarvingMode.FULL_HULL) {
            carveRedundantVoxels(
                volume = working,
                countA = countA,
                countB = countB,
                countC = countC,
                carvingMode = carvingMode
            )
        }

        // Step 3: 26-neighbor component verification & two-phase MST bridging
        var hullBridgeCount = 0
        var externalBridgeCount = 0
        if (!working.isEmpty()) {
            val (c0, _) = working.labelComponents26()
            if (c0 > 1) {
                hullBridgeCount = bridgeWithinHull(working, hull)
                val (c1, _) = working.labelComponents26()
                if (c1 > 1 && bridgePolicy == BridgePolicy.PRINTABLE_SINGLE_COMPONENT) {
                    externalBridgeCount = bridgeViaMst26(working, effA, effB, effC)
                }
            }
        }

        val solveEndNs = System.nanoTime()

        // Step 4: Greedy Meshing
        val meshStartNs = System.nanoTime()
        val mesh = GreedyMesher.buildMesh(working)
        val meshEndNs = System.nanoTime()

        val finalVoxels = working.voxelCount()
        val (compCount, _) = working.labelComponents26()
        val surface = working.extractSurfaceVoxels()
        val exposedFaces = working.countExposedFaces()
        val naiveTris = exposedFaces * 2
        val greedyTris = mesh.triangleCount
        val meshReduction = if (naiveTris > 0) 1f - greedyTris.toFloat() / naiveTris.toFloat() else 0f

        val projA = working.projectA()
        val projB = working.projectB()
        val projC = if (effC != null) working.projectC() else null

        val matchA = projA.iouWith(effA)
        val matchB = projB.iouWith(effB)
        val matchC = if (effC != null && projC != null) projC.iouWith(effC) else null

        val carvedRatio = if (hullVoxelCount > 0) {
            ((hullVoxelCount - finalVoxels).coerceAtLeast(0)).toFloat() / hullVoxelCount.toFloat()
        } else 0f

        val surprise = computeSurpriseIndex(effA, effB, effC, carvedRatio, working)

        val metrics = SculptureMetrics(
            gridSize = n,
            hullVoxelCount = hullVoxelCount,
            voxelCount = finalVoxels,
            carvedRatio = carvedRatio,
            componentCount = compCount,
            hullBridgeVoxelCount = hullBridgeCount,
            externalBridgeVoxelCount = externalBridgeCount,
            overhangVoxelCount = working.countUnsupportedOverhangs(),
            exactMatchRatioA = matchA,
            exactMatchRatioB = matchB,
            exactMatchRatioC = matchC,
            surpriseIndex = surprise,
            naiveTriangleCount = naiveTris,
            greedyTriangleCount = greedyTris,
            meshReductionRatio = meshReduction,
            solveTimeMs = (solveEndNs - solveStartNs) / 1_000_000.0,
            meshTimeMs = (meshEndNs - meshStartNs) / 1_000_000.0
        )

        return SolvedSculpture(
            volume = working,
            surfaceVoxels = surface,
            mesh = mesh,
            targetA = effA,
            targetB = effB,
            targetC = effC,
            compatibility = effCompat,
            carvingMode = carvingMode,
            metrics = metrics
        )
    }

    /**
     * Carves redundant voxels (`countA > 1 && countB > 1 && (countC == null || countC > 1)`)
     * while preserving local 26-connectivity via a fast 3x3x3 simple-point check.
     *
     * Aesthetic scoring prioritizes peeling outer blocky corners first while retaining a smooth
     * helical sculptural ribbon so oblique views look abstract and mysterious.
     */
    private fun carveRedundantVoxels(
        volume: VoxelVolume,
        countA: IntArray,
        countB: IntArray,
        countC: IntArray?,
        carvingMode: CarvingMode
    ) {
        val n = volume.size
        val candidates = ArrayList<Long>(volume.voxelCount())
        val half = (n - 1) * 0.5f

        for (y in 0 until n) {
            val by = (y / 4) * 4 + 1.5f
            val angle = (by / n.toFloat()) * 3.2f
            val waveX = half + cos(angle) * (n * 0.18f)
            val waveZ = half + sin(angle) * (n * 0.18f)
            for (z in 0 until n) {
                val bz = (z / 4) * 4 + 1.5f
                for (x in 0 until n) {
                    if (!volume.get(x, y, z)) continue
                    val bx = (x / 4) * 4 + 1.5f
                    // Higher score = removed earlier
                    val score = if (carvingMode == CarvingMode.MINIMAL_ILLUSION) {
                        val ribbonTerm = abs((x - z).toFloat() * 0.7f - sin(y * 0.45f) * 4.5f)
                        val cornerDist = sqrt((x - half) * (x - half) + (y - half) * (y - half) + (z - half) * (z - half))
                        (ribbonTerm * 100f + cornerDist * 35f).toInt().coerceIn(0, 0xFFFF)
                    } else {
                        // Architectural block-quantized carving keeps flat coplanar facets for
                        // crisp gallery aesthetics and >=70% Greedy Meshing compression
                        val dx = bx - waveX
                        val dz = bz - waveZ
                        val blockSpineDist = sqrt(dx * dx + dz * dz)
                        val blockCornerDist = sqrt((bx - half) * (bx - half) + (by - half) * (by - half) + (bz - half) * (bz - half))
                        val macroBand = (blockSpineDist * 90f + blockCornerDist * 40f).toInt()
                        val microTie = (abs(x - half) + abs(z - half)).toInt()
                        (macroBand + microTie).coerceIn(0, 0xFFFF)
                    }
                    val packedCoord = VoxelVolume.packCoord(x, y, z).toLong() and 0xFFFFFFL
                    candidates.add((score.toLong() shl 24) or packedCoord)
                }
            }
        }

        // Sort descending by removal priority (highest score peeled first)
        candidates.sortDescending()

        val initialCount = candidates.size
        val targetMinRemaining = if (carvingMode == CarvingMode.SCULPTED) {
            (initialCount * 0.48f).toInt()
        } else {
            0
        }

        var remaining = initialCount
        val maxPasses = if (carvingMode == CarvingMode.MINIMAL_ILLUSION) 2 else 1
        for (pass in 0 until maxPasses) {
            var removedThisPass = 0
            for (entry in candidates) {
                if (remaining <= targetMinRemaining) break
                val packed = (entry and 0xFFFFFFL).toInt()
                val x = VoxelVolume.unpackX(packed)
                val y = VoxelVolume.unpackY(packed)
                val z = VoxelVolume.unpackZ(packed)
                if (!volume.get(x, y, z)) continue

                val idxA = y * n + x
                val idxB = y * n + z
                val idxC = z * n + x
                if (countA[idxA] <= 1 || countB[idxB] <= 1) continue
                if (countC != null && countC[idxC] <= 1) continue

                if (isLocallySimple26(volume, x, y, z)) {
                    volume.set(x, y, z, false)
                    countA[idxA]--
                    countB[idxB]--
                    if (countC != null) countC[idxC]--
                    remaining--
                    removedThisPass++
                }
            }
            if (removedThisPass == 0 || remaining <= targetMinRemaining) break
        }
    }

    /**
     * Checks whether all occupied 26-neighbors of `(x, y, z)` remain mutually 26-connected
     * inside the local 3x3x3 neighborhood when `(x, y, z)` is removed.
     *
     * Because any global path passing through `(x, y, z)` enters and exits through its
     * 3x3x3 neighborhood, local connectivity of those neighbors is a sufficient condition
     * guaranteeing that global 26-connectivity cannot decrease.
     */
    private fun isLocallySimple26(volume: VoxelVolume, x: Int, y: Int, z: Int): Boolean {
        var neighborMask = 0
        var firstBit = -1
        var neighborCount = 0

        for (dy in -1..1) {
            for (dz in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0 && dz == 0) continue
                    if (volume.get(x + dx, y + dy, z + dz)) {
                        val bit = (dy + 1) * 9 + (dz + 1) * 3 + (dx + 1)
                        neighborMask = neighborMask or (1 shl bit)
                        if (firstBit < 0) firstBit = bit
                        neighborCount++
                    }
                }
            }
        }
        // Keep isolated singletons from being deleted if somehow reached; 1 neighbor is always a leaf
        if (neighborCount <= 1) return neighborCount == 1

        // BFS inside 27-bit local grid excluding center bit 13
        var visited = 1 shl firstBit
        var frontier = visited
        while (frontier != 0) {
            var nextFrontier = 0
            var f = frontier
            while (f != 0) {
                val bit = Integer.numberOfTrailingZeros(f)
                f = f and (f - 1)
                val by = bit / 9
                val rem = bit % 9
                val bz = rem / 3
                val bx = rem % 3

                for (ny in max(0, by - 1)..min(2, by + 1)) {
                    for (nz in max(0, bz - 1)..min(2, bz + 1)) {
                        for (nx in max(0, bx - 1)..min(2, bx + 1)) {
                            val nBit = ny * 9 + nz * 3 + nx
                            if (nBit == 13) continue
                            val maskBit = 1 shl nBit
                            if ((neighborMask and maskBit) != 0 && (visited and maskBit) == 0) {
                                visited = visited or maskBit
                                nextFrontier = nextFrontier or maskBit
                            }
                        }
                    }
                }
            }
            frontier = nextFrontier
        }

        return visited == neighborMask
    }

    /**
     * Phase 1 bridging: tries to reconnect separate components strictly by restoring voxels
     * inside [hull] (zero shadow error).
     */
    private fun bridgeWithinHull(volume: VoxelVolume, hull: VoxelVolume): Int {
        val n = volume.size
        val total = n * n * n
        var added = 0

        while (true) {
            val (compCount, labels) = volume.labelComponents26()
            if (compCount <= 1) break

            // Multi-source BFS from component 0 through hull voxels to reach any other component
            val parent = IntArray(total) { -1 }
            val visited = BooleanArray(total)
            val queue = IntArray(total)
            var head = 0
            var tail = 0

            for (y in 0 until n) {
                for (z in 0 until n) {
                    for (x in 0 until n) {
                        val idx = volume.index(x, y, z)
                        if (labels[idx] == 0) {
                            visited[idx] = true
                            queue[tail++] = idx
                        }
                    }
                }
            }

            var reachedIdx = -1
            while (head < tail && reachedIdx < 0) {
                val cur = queue[head++]
                val cx = cur % n
                val cz = (cur / n) % n
                val cy = cur / (n * n)

                for (dy in -1..1) {
                    val ny = cy + dy
                    if (ny !in 0 until n) continue
                    for (dz in -1..1) {
                        val nz = cz + dz
                        if (nz !in 0 until n) continue
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0 && dz == 0) continue
                            val nx = cx + dx
                            if (nx !in 0 until n) continue
                            val nIdx = volume.index(nx, ny, nz)
                            if (visited[nIdx] || !hull.data[nIdx]) continue
                            visited[nIdx] = true
                            parent[nIdx] = cur
                            if (labels[nIdx] > 0) {
                                reachedIdx = nIdx
                                break
                            }
                            queue[tail++] = nIdx
                        }
                        if (reachedIdx >= 0) break
                    }
                    if (reachedIdx >= 0) break
                }
            }

            if (reachedIdx < 0) break // Remaining components live in disjoint hull islands

            // Backtrack and restore voxels inside hull
            var trace = parent[reachedIdx]
            while (trace >= 0 && !volume.data[trace]) {
                volume.data[trace] = true
                added++
                trace = parent[trace]
            }
        }
        return added
    }

    /**
     * Phase 2 bridging: Prim's Minimum Spanning Tree over remaining 26-connected components
     * using exact nearest-voxel Euclidean distance, connected via 26-connected 3D Bresenham paths
     * that prefer voxels already inside Face A or Face B silhouettes.
     */
    private fun bridgeViaMst26(
        volume: VoxelVolume,
        faceA: SilhouetteGrid,
        faceB: SilhouetteGrid,
        faceC: SilhouetteGrid?
    ): Int {
        val (compCount, labels) = volume.labelComponents26()
        if (compCount <= 1) return 0

        val n = volume.size
        val compVoxels = Array(compCount) { ArrayList<Int>() }
        for (y in 0 until n) {
            for (z in 0 until n) {
                for (x in 0 until n) {
                    val c = labels[volume.index(x, y, z)]
                    if (c >= 0) {
                        // Only boundary voxels need to participate in closest-pair search
                        val exposed = !volume.get(x - 1, y, z) || !volume.get(x + 1, y, z) ||
                            !volume.get(x, y - 1, z) || !volume.get(x, y + 1, z) ||
                            !volume.get(x, y, z - 1) || !volume.get(x, y, z + 1)
                        if (exposed) {
                            compVoxels[c].add(VoxelVolume.packCoord(x, y, z))
                        }
                    }
                }
            }
        }

        // Prim's MST with incremental frontier min-distance cache (O(K^2) component pairs instead of O(K^3))
        val inTree = BooleanArray(compCount)
        val minDist2 = IntArray(compCount) { Int.MAX_VALUE }
        val bestFrom = IntArray(compCount)
        val bestTo = IntArray(compCount)

        inTree[0] = true
        var lastAdded = 0
        var added = 0

        repeat(compCount - 1) {
            val newlyAddedList = compVoxels[lastAdded]
            for (c2 in 0 until compCount) {
                if (inTree[c2]) continue
                val list2 = compVoxels[c2]
                var curMin = minDist2[c2]
                for (p1 in newlyAddedList) {
                    val x1 = VoxelVolume.unpackX(p1)
                    val y1 = VoxelVolume.unpackY(p1)
                    val z1 = VoxelVolume.unpackZ(p1)
                    for (p2 in list2) {
                        val dx = x1 - VoxelVolume.unpackX(p2)
                        val dy = y1 - VoxelVolume.unpackY(p2)
                        val dz = z1 - VoxelVolume.unpackZ(p2)
                        val d2 = dx * dx + dy * dy + dz * dz
                        if (d2 < curMin) {
                            curMin = d2
                            minDist2[c2] = d2
                            bestFrom[c2] = p1
                            bestTo[c2] = p2
                        }
                    }
                }
            }

            var bestTargetComp = -1
            var globalMin = Int.MAX_VALUE
            for (c in 0 until compCount) {
                if (!inTree[c] && minDist2[c] < globalMin) {
                    globalMin = minDist2[c]
                    bestTargetComp = c
                }
            }

            if (bestTargetComp >= 0) {
                inTree[bestTargetComp] = true
                lastAdded = bestTargetComp
                added += rasterizeBridge26(volume, bestFrom[bestTargetComp], bestTo[bestTargetComp], faceA, faceB, faceC)
            }
        }
        return added
    }

    /**
     * Connects [fromPacked] to [toPacked] using a 26-connected voxel step sequence,
     * picking tie-breaking steps that satisfy silhouette masks when possible.
     */
    private fun rasterizeBridge26(
        volume: VoxelVolume,
        fromPacked: Int,
        toPacked: Int,
        faceA: SilhouetteGrid,
        faceB: SilhouetteGrid,
        faceC: SilhouetteGrid?
    ): Int {
        var cx = VoxelVolume.unpackX(fromPacked)
        var cy = VoxelVolume.unpackY(fromPacked)
        var cz = VoxelVolume.unpackZ(fromPacked)
        val tx = VoxelVolume.unpackX(toPacked)
        val ty = VoxelVolume.unpackY(toPacked)
        val tz = VoxelVolume.unpackZ(toPacked)

        var added = 0
        var guard = volume.size * 4
        while ((cx != tx || cy != ty || cz != tz) && guard-- > 0) {
            val sx = (tx - cx).coerceIn(-1, 1)
            val sy = (ty - cy).coerceIn(-1, 1)
            val sz = (tz - cz).coerceIn(-1, 1)

            // Evaluate candidate 26-steps that reduce Chebyshev/L2 distance to target
            var bestX = cx + sx
            var bestY = cy + sy
            var bestZ = cz + sz
            var bestCost = Int.MAX_VALUE

            val curD2 = (tx - cx) * (tx - cx) + (ty - cy) * (ty - cy) + (tz - cz) * (tz - cz)
            for (dy in -1..1) {
                val ny = cy + dy
                if (ny !in 0 until volume.size) continue
                for (dz in -1..1) {
                    val nz = cz + dz
                    if (nz !in 0 until volume.size) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0 && dz == 0) continue
                        val nx = cx + dx
                        if (nx !in 0 until volume.size) continue
                        val nd2 = (tx - nx) * (tx - nx) + (ty - ny) * (ty - ny) + (tz - nz) * (tz - nz)
                        if (nd2 >= curD2) continue

                        // Shadow penalty: prefer voxels already inside Face A / B / C silhouettes
                        var shadowPenalty = 0
                        if (!faceA.get(nx, ny)) shadowPenalty += 3
                        if (!faceB.get(nz, ny)) shadowPenalty += 3
                        if (faceC != null && !faceC.get(nx, nz)) shadowPenalty += 3
                        val cost = nd2 * 10 + shadowPenalty
                        if (cost < bestCost) {
                            bestCost = cost
                            bestX = nx
                            bestY = ny
                            bestZ = nz
                        }
                    }
                }
            }

            cx = bestX
            cy = bestY
            cz = bestZ
            if (!volume.get(cx, cy, cz)) {
                volume.set(cx, cy, cz, true)
                added++
            }
        }
        return added
    }

    private fun computeSurpriseIndex(
        faceA: SilhouetteGrid,
        faceB: SilhouetteGrid,
        faceC: SilhouetteGrid?,
        carvedRatio: Float,
        volume: VoxelVolume
    ): Int {
        val crossDissimilarity = (1f - faceA.iouWith(faceB)).coerceIn(0f, 1f)
        val mirroredDissimilarity = (1f - faceA.iouWith(faceB.flippedHorizontal())).coerceIn(0f, 1f)
        val shapeContrast = min(crossDissimilarity, mirroredDissimilarity)

        val triBonus = if (faceC != null) {
            val cDiff = ((1f - faceA.iouWith(faceC)) + (1f - faceB.iouWith(faceC))) * 0.5f
            cDiff * 22f
        } else 0f

        val density = volume.voxelCount().toFloat() / (volume.size * volume.size * volume.size).toFloat()
        val airiness = (1f - density * 3f).coerceIn(0f, 1f)

        val raw = shapeContrast * 58f + carvedRatio * 24f + airiness * 18f + triBonus
        return raw.toInt().coerceIn(0, 100)
    }
}
