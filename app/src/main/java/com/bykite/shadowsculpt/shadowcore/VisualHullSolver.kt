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
    val nonManifoldEdgeCount: Int,
    val nonManifoldVertexCount: Int,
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
    val isWatertightManifold: Boolean
        get() = componentCount == 1 && nonManifoldEdgeCount == 0 && nonManifoldVertexCount == 0 && voxelCount > 0

    val isPrintableSingleBody: Boolean
        get() = isWatertightManifold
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

        // Step 3: Strict 6-neighbor (face-adjacent) component verification & two-phase MST bridging
        var hullBridgeCount = 0
        var externalBridgeCount = 0
        if (!working.isEmpty()) {
            val (c0, _) = working.labelComponents6()
            if (c0 > 1) {
                hullBridgeCount += bridgeWithinHull6(working, hull)
                val (c1, _) = working.labelComponents6()
                if (c1 > 1 && bridgePolicy == BridgePolicy.PRINTABLE_SINGLE_COMPONENT) {
                    externalBridgeCount += bridgeViaMst6(working, effA, effB, effC)
                }
            }
            // Step 3b: Eliminate any 2x2 diagonal pinch edges or 2x2x2 pinch vertices for strict 2-manifold topology
            val (hullPinchFixes, extPinchFixes) = repairNonManifoldPinches(
                volume = working,
                hull = hull,
                faceA = effA,
                faceB = effB,
                faceC = effC,
                allowExternalFill = bridgePolicy == BridgePolicy.PRINTABLE_SINGLE_COMPONENT
            )
            hullBridgeCount += hullPinchFixes
            externalBridgeCount += extPinchFixes
        }

        val solveEndNs = System.nanoTime()

        // Step 4: Conformal (T-junction-free) Greedy Meshing
        val meshStartNs = System.nanoTime()
        val mesh = GreedyMesher.buildMesh(working, conformal = true)
        val meshEndNs = System.nanoTime()

        val finalVoxels = working.voxelCount()
        val (compCount, _) = working.labelComponents6()
        val nonManifoldEdges = working.countNonManifoldEdges()
        val nonManifoldVertices = working.countNonManifoldVertices()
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
            nonManifoldEdgeCount = nonManifoldEdges,
            nonManifoldVertexCount = nonManifoldVertices,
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

                if (isLocallySimple6(volume, x, y, z) && preservesLocalManifold(volume, x, y, z)) {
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
     * Checks whether all occupied 6-neighbors (face-adjacent neighbors) of `(x, y, z)` remain
     * mutually 6-connected inside the local 3x3x3 neighborhood when `(x, y, z)` is removed.
     *
     * Any global 6-connected path passing through `(x, y, z)` enters and exits through its
     * 6-neighbors, so preserving their mutual 6-connectivity inside `3x3x3 \ {center}` is a
     * sufficient condition guaranteeing that global face-adjacent 6-connectivity never decreases.
     */
    private fun isLocallySimple6(volume: VoxelVolume, x: Int, y: Int, z: Int): Boolean {
        var localOccMask = 0
        for (dy in -1..1) {
            for (dz in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0 && dz == 0) continue
                    if (volume.get(x + dx, y + dy, z + dz)) {
                        val bit = (dy + 1) * 9 + (dz + 1) * 3 + (dx + 1)
                        localOccMask = localOccMask or (1 shl bit)
                    }
                }
            }
        }

        // The 6 face-adjacent bit positions inside the 3x3x3 neighborhood (center is bit 13)
        val faceBits = intArrayOf(4, 10, 12, 14, 16, 22)
        var faceMask = 0
        var firstFaceBit = -1
        var faceCount = 0
        for (b in faceBits) {
            if ((localOccMask and (1 shl b)) != 0) {
                faceMask = faceMask or (1 shl b)
                if (firstFaceBit < 0) firstFaceBit = b
                faceCount++
            }
        }
        // Isolated voxel (0 face neighbors) must not be removed; leaf (1 face neighbor) is always simple
        if (faceCount <= 1) return faceCount == 1

        // 6-connected BFS inside localOccMask excluding center bit 13
        var visited = 1 shl firstFaceBit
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

                // 6-neighbors within [0..2]^3
                if (bx > 0) {
                    val nb = bit - 1
                    val m = 1 shl nb
                    if (nb != 13 && (localOccMask and m) != 0 && (visited and m) == 0) {
                        visited = visited or m; nextFrontier = nextFrontier or m
                    }
                }
                if (bx < 2) {
                    val nb = bit + 1
                    val m = 1 shl nb
                    if (nb != 13 && (localOccMask and m) != 0 && (visited and m) == 0) {
                        visited = visited or m; nextFrontier = nextFrontier or m
                    }
                }
                if (bz > 0) {
                    val nb = bit - 3
                    val m = 1 shl nb
                    if (nb != 13 && (localOccMask and m) != 0 && (visited and m) == 0) {
                        visited = visited or m; nextFrontier = nextFrontier or m
                    }
                }
                if (bz < 2) {
                    val nb = bit + 3
                    val m = 1 shl nb
                    if (nb != 13 && (localOccMask and m) != 0 && (visited and m) == 0) {
                        visited = visited or m; nextFrontier = nextFrontier or m
                    }
                }
                if (by > 0) {
                    val nb = bit - 9
                    val m = 1 shl nb
                    if (nb != 13 && (localOccMask and m) != 0 && (visited and m) == 0) {
                        visited = visited or m; nextFrontier = nextFrontier or m
                    }
                }
                if (by < 2) {
                    val nb = bit + 9
                    val m = 1 shl nb
                    if (nb != 13 && (localOccMask and m) != 0 && (visited and m) == 0) {
                        visited = visited or m; nextFrontier = nextFrontier or m
                    }
                }
            }
            frontier = nextFrontier
        }

        return (visited and faceMask) == faceMask
    }

    /**
     * Checks whether clearing `(x, y, z)` preserves 2-manifoldness at all 8 incident 2x2x2 corners
     * (never turns a manifold corner into a 4-face diagonal pinch edge or 2-cone pinch vertex).
     */
    private fun preservesLocalManifold(volume: VoxelVolume, x: Int, y: Int, z: Int): Boolean {
        var beforeBad = 0
        for (dy in 0..1) {
            for (dz in 0..1) {
                for (dx in 0..1) {
                    if (!volume.isCornerManifold(x + dx, y + dy, z + dz)) beforeBad++
                }
            }
        }
        volume.set(x, y, z, false)
        var afterBad = 0
        for (dy in 0..1) {
            for (dz in 0..1) {
                for (dx in 0..1) {
                    if (!volume.isCornerManifold(x + dx, y + dy, z + dz)) afterBad++
                }
            }
        }
        volume.set(x, y, z, true)
        return afterBad <= beforeBad
    }

    /**
     * Eliminates residual 2x2 axial pinch edges and 2x2x2 pinch vertices by filling the minimum
     * empty voxel at each non-manifold corner. Always prefers voxels inside [hull] (zero shadow
     * distortion); falls back to minimal external fill only when [allowExternalFill] is enabled.
     */
    private fun repairNonManifoldPinches(
        volume: VoxelVolume,
        hull: VoxelVolume,
        faceA: SilhouetteGrid,
        faceB: SilhouetteGrid,
        faceC: SilhouetteGrid?,
        allowExternalFill: Boolean
    ): Pair<Int, Int> {
        val n = volume.size
        var hullAdded = 0
        var externalAdded = 0

        repeat(64) {
            var changed = false
            for (vy in 0..n) {
                for (vz in 0..n) {
                    for (vx in 0..n) {
                        if (volume.isCornerManifold(vx, vy, vz)) continue

                        var bestX = -1
                        var bestY = -1
                        var bestZ = -1
                        var bestScore = Int.MAX_VALUE
                        var bestInHull = false

                        for (oy in 0..1) {
                            val cy = vy + oy - 1
                            if (cy !in 0 until n) continue
                            for (oz in 0..1) {
                                val cz = vz + oz - 1
                                if (cz !in 0 until n) continue
                                for (ox in 0..1) {
                                    val cx = vx + ox - 1
                                    if (cx !in 0 until n) continue
                                    if (volume.get(cx, cy, cz)) continue

                                    val inHull = hull.get(cx, cy, cz)
                                    if (!inHull && !allowExternalFill) continue

                                    var beforeBad = 0
                                    for (dy in 0..1) for (dz in 0..1) for (dx in 0..1) {
                                        if (!volume.isCornerManifold(cx + dx, cy + dy, cz + dz)) beforeBad++
                                    }
                                    volume.set(cx, cy, cz, true)
                                    val fixesTarget = volume.isCornerManifold(vx, vy, vz)
                                    var afterBad = 0
                                    for (dy in 0..1) for (dz in 0..1) for (dx in 0..1) {
                                        if (!volume.isCornerManifold(cx + dx, cy + dy, cz + dz)) afterBad++
                                    }
                                    volume.set(cx, cy, cz, false)

                                    // Prefer voxels 6-adjacent to an occupied voxel inside this 2x2x2 cell
                                    // so multi-step 3D antipodal vertex pinches bridge along shortest face paths.
                                    val adjInCell =
                                        volume.get(vx + (1 - ox) - 1, cy, cz) ||
                                        volume.get(cx, vy + (1 - oy) - 1, cz) ||
                                        volume.get(cx, cy, vz + (1 - oz) - 1)

                                    var shadowPenalty = 0
                                    if (!faceA.get(cx, cy)) shadowPenalty++
                                    if (!faceB.get(cz, cy)) shadowPenalty++
                                    if (faceC != null && !faceC.get(cx, cz)) shadowPenalty++

                                    val hullPenalty = if (inHull) 0 else 1000
                                    val deltaBad = afterBad - beforeBad
                                    val fixPenalty = if (fixesTarget) 0 else 200
                                    val adjPenalty = if (adjInCell) 0 else 25
                                    val score = hullPenalty + fixPenalty + shadowPenalty * 40 + adjPenalty + deltaBad * 10
                                    if (score < bestScore) {
                                        bestScore = score
                                        bestX = cx
                                        bestY = cy
                                        bestZ = cz
                                        bestInHull = inHull
                                    }
                                }
                            }
                        }

                        if (bestX >= 0) {
                            volume.set(bestX, bestY, bestZ, true)
                            if (bestInHull) hullAdded++ else externalAdded++
                            changed = true
                        }
                    }
                }
            }
            if (!changed) return hullAdded to externalAdded
        }
        return hullAdded to externalAdded
    }

    /**
     * Phase 1 bridging: reconnects separate 6-connected components strictly by restoring voxels
     * inside [hull] via 6-adjacent shortest paths (zero shadow distortion).
     */
    private fun bridgeWithinHull6(volume: VoxelVolume, hull: VoxelVolume): Int {
        val n = volume.size
        val total = n * n * n
        var added = 0
        val dirsX = intArrayOf(-1, 1, 0, 0, 0, 0)
        val dirsY = intArrayOf(0, 0, -1, 1, 0, 0)
        val dirsZ = intArrayOf(0, 0, 0, 0, -1, 1)

        while (true) {
            val (compCount, labels) = volume.labelComponents6()
            if (compCount <= 1) break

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

                for (d in 0 until 6) {
                    val nx = cx + dirsX[d]
                    val ny = cy + dirsY[d]
                    val nz = cz + dirsZ[d]
                    if (nx !in 0 until n || ny !in 0 until n || nz !in 0 until n) continue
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
            }

            if (reachedIdx < 0) break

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
     * Phase 2 bridging: Prim's Minimum Spanning Tree over remaining 6-connected components
     * connected via strict 6-adjacent (face-to-face) Manhattan steps so exported STLs never
     * rely on non-manifold edge-only or vertex-only contacts.
     */
    private fun bridgeViaMst6(
        volume: VoxelVolume,
        faceA: SilhouetteGrid,
        faceB: SilhouetteGrid,
        faceC: SilhouetteGrid?
    ): Int {
        val (compCount, labels) = volume.labelComponents6()
        if (compCount <= 1) return 0

        val n = volume.size
        val compVoxels = Array(compCount) { ArrayList<Int>() }
        for (y in 0 until n) {
            for (z in 0 until n) {
                for (x in 0 until n) {
                    val c = labels[volume.index(x, y, z)]
                    if (c >= 0) {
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

        val inTree = BooleanArray(compCount)
        val minDist = IntArray(compCount) { Int.MAX_VALUE }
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
                var curMin = minDist[c2]
                for (p1 in newlyAddedList) {
                    val x1 = VoxelVolume.unpackX(p1)
                    val y1 = VoxelVolume.unpackY(p1)
                    val z1 = VoxelVolume.unpackZ(p1)
                    for (p2 in list2) {
                        val d1 = abs(x1 - VoxelVolume.unpackX(p2)) +
                            abs(y1 - VoxelVolume.unpackY(p2)) +
                            abs(z1 - VoxelVolume.unpackZ(p2))
                        if (d1 < curMin) {
                            curMin = d1
                            minDist[c2] = d1
                            bestFrom[c2] = p1
                            bestTo[c2] = p2
                        }
                    }
                }
            }

            var bestTargetComp = -1
            var globalMin = Int.MAX_VALUE
            for (c in 0 until compCount) {
                if (!inTree[c] && minDist[c] < globalMin) {
                    globalMin = minDist[c]
                    bestTargetComp = c
                }
            }

            if (bestTargetComp >= 0) {
                inTree[bestTargetComp] = true
                lastAdded = bestTargetComp
                added += rasterizeBridge6(volume, bestFrom[bestTargetComp], bestTo[bestTargetComp], faceA, faceB, faceC)
            }
        }
        return added
    }

    /**
     * Connects [fromPacked] to [toPacked] using strict 6-connected face-adjacent voxel steps
     * (1 axis moved per step), picking tie-breaking axes that stay inside target silhouettes when possible.
     */
    private fun rasterizeBridge6(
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
        var guard = volume.size * 6
        val dirsX = intArrayOf(-1, 1, 0, 0, 0, 0)
        val dirsY = intArrayOf(0, 0, -1, 1, 0, 0)
        val dirsZ = intArrayOf(0, 0, 0, 0, -1, 1)

        while ((cx != tx || cy != ty || cz != tz) && guard-- > 0) {
            val curL1 = abs(tx - cx) + abs(ty - cy) + abs(tz - cz)
            var bestX = cx
            var bestY = cy
            var bestZ = cz
            var bestCost = Int.MAX_VALUE

            for (d in 0 until 6) {
                val nx = cx + dirsX[d]
                val ny = cy + dirsY[d]
                val nz = cz + dirsZ[d]
                if (nx !in 0 until volume.size || ny !in 0 until volume.size || nz !in 0 until volume.size) continue
                val nL1 = abs(tx - nx) + abs(ty - ny) + abs(tz - nz)
                if (nL1 >= curL1) continue

                var shadowPenalty = 0
                if (!faceA.get(nx, ny)) shadowPenalty += 4
                if (!faceB.get(nz, ny)) shadowPenalty += 4
                if (faceC != null && !faceC.get(nx, nz)) shadowPenalty += 4
                val occupiedBonus = if (volume.get(nx, ny, nz)) -2 else 0
                val nL2 = (tx - nx) * (tx - nx) + (ty - ny) * (ty - ny) + (tz - nz) * (tz - nz)
                val cost = shadowPenalty * 20 + nL2 + occupiedBonus
                if (cost < bestCost) {
                    bestCost = cost
                    bestX = nx
                    bestY = ny
                    bestZ = nz
                }
            }

            if (bestX == cx && bestY == cy && bestZ == cz) break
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
