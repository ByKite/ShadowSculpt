package com.bykite.shadowsculpt.shadowcore

import kotlin.math.abs
import java.util.Arrays
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class CarvingMode(val displayNameZh: String) {
    FULL_HULL("实心视觉壳"),
    SCULPTED("美术馆雕琢"),
    MINIMAL_ILLUSION("极简视错觉")
}

enum class RibbonPose(val label: String) {
    RISE("舒展"), TURN("回旋"), ARCH("抱月")
}

enum class BridgePolicy {
    /** Bridge strictly inside the Visual Hull (guarantees zero shadow distortion, may keep >1 component if hull itself is disjoint). */
    STRICT_SHADOW_ONLY,
    /** First bridge inside the Visual Hull; if strictly disjoint islands remain, add minimum 6-connected MST bridge for 3D printing. */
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
    val metrics: SculptureMetrics,
    val bridgePreviewDiff: BridgePreviewDiff? = null,
    val pose: RibbonPose = RibbonPose.RISE
) {
    // Keep the same top voxel through the whole rotation so both endpoints tell one story.
    private val anchor by lazy { surfaceVoxels.maxByOrNull { VoxelVolume.unpackY(it) } }

    fun tracePoint(rotation: Rotation3): FloatArray? {
        val v = anchor ?: return null
        val n = volume.size
        val x = (VoxelVolume.unpackX(v) + 0.5f) / n - 0.5f
        val y = (VoxelVolume.unpackY(v) + 0.5f) / n - 0.5f
        val z = (VoxelVolume.unpackZ(v) + 0.5f) / n - 0.5f
        val m = rotation.toMatrix3x3()
        return FloatArray(3) { i -> m[i * 3] * x + m[i * 3 + 1] * y + m[i * 3 + 2] * z }
    }
}

/**
 * Pure-Kotlin 24^3 Visual Hull solver with:
 * 1. Exact orthogonal Visual Hull intersection (2-face XY/ZY or 3-face XY/ZY/XZ)
 * 2. Local 3x3x3 6-connectivity simple-point redundant voxel carving (preserves shadow & topology)
 * 3. Two-phase 6-neighborhood Minimum Spanning Tree bridging for 100% single-body 3D printability
 * 4. Integrated Greedy Meshing and quantitative telemetry
 */
object VisualHullSolver {
    private val dirsX = intArrayOf(-1, 1, 0, 0, 0, 0)
    private val dirsY = intArrayOf(0, 0, -1, 1, 0, 0)
    private val dirsZ = intArrayOf(0, 0, 0, 0, -1, 1)
    private val faceBits = intArrayOf(4, 10, 12, 14, 16, 22)

    fun solve(
        faceA: SilhouetteGrid,
        faceB: SilhouetteGrid,
        faceC: SilhouetteGrid? = null,
        carvingMode: CarvingMode = CarvingMode.SCULPTED,
        bridgePolicy: BridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
        autoAlignIfIncompatible: Boolean = false,
        followRibbon: Boolean = false,
        pose: RibbonPose = RibbonPose.RISE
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
                carvingMode = carvingMode,
                followRibbon = followRibbon,
                pose = pose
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

        // A later bridge or pinch repair can close an air channel that was open while peeling.
        var recheckAir = hullBridgeCount + externalBridgeCount > 0
        while (recheckAir) {
            val air = ExteriorAir(working)
            var filled = false
            for (y in 0 until n) for (z in 0 until n) for (x in 0 until n) {
                if (working.get(x, y, z) || air.contains(air.index(x, y, z))) continue
                if (!hull.get(x, y, z) && bridgePolicy == BridgePolicy.STRICT_SHADOW_ONLY) continue
                working.set(x, y, z, true)
                if (hull.get(x, y, z)) hullBridgeCount++ else externalBridgeCount++
                filled = true
            }
            if (!filled) break
            val (inside, outside) = repairNonManifoldPinches(working, hull, effA, effB, effC,
                bridgePolicy == BridgePolicy.PRINTABLE_SINGLE_COMPONENT)
            hullBridgeCount += inside
            externalBridgeCount += outside
            recheckAir = inside + outside > 0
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
            metrics = metrics,
            pose = pose,
            bridgePreviewDiff = RowCompatibility.bridgeDiff(projA, projB, projC, effA, effB, effC)
        )
    }

    // A connected one-cell moat makes every side of a completely filled grid accessible.
    private class ExteriorAir(volume: VoxelVolume) {
        private val stride = volume.size + 2
        private val layer = stride * stride
        private val air = BooleanArray(layer * stride)

        init {
            val queue = IntArray(air.size)
            air[0] = true
            var head = 0
            var tail = 1
            while (head < tail) {
                val i = queue[head++]
                val x = i % stride
                val y = i / layer
                val z = i / stride % stride
                for (d in 0..5) {
                    val a = x + dirsX[d]
                    val b = y + dirsY[d]
                    val c = z + dirsZ[d]
                    if (a !in 0 until stride || b !in 0 until stride || c !in 0 until stride) continue
                    val j = b * layer + c * stride + a
                    if (air[j] || volume.get(a - 1, b - 1, c - 1)) continue
                    air[j] = true
                    queue[tail++] = j
                }
            }
        }

        fun index(x: Int, y: Int, z: Int) = (y + 1) * layer + (z + 1) * stride + x + 1
        fun exposed(i: Int) = air[i - 1] || air[i + 1] || air[i - stride] || air[i + stride] ||
            air[i - layer] || air[i + layer]
        fun peel(i: Int) { air[i] = true }
        fun contains(i: Int) = air[i]
    }

    private fun supportCount(v: VoxelVolume, x: Int, y: Int, z: Int): Int {
        var count = 0
        for (dz in -1..1) for (dx in -1..1) if (v.get(x + dx, y - 1, z + dz)) count++
        return count
    }

    // Work in the occupied bounds so moving the drawing on the pad does not change its pose.
    // Positive scores peel first. The two (or three) ray counts remain hard constraints.
    private class Ribbon(volume: VoxelVolume, private val pose: RibbonPose) {
        private val n = volume.size
        private val centre = FloatArray(3)
        private val radius = FloatArray(3)

        init {
            val low = IntArray(3) { n }
            val high = IntArray(3)
            for (i in volume.data.indices) if (volume.data[i]) {
                var k = i
                for (axis in 0..2) {
                    low[axis] = min(low[axis], k % n)
                    high[axis] = max(high[axis], k % n)
                    k /= n
                }
            }
            for (axis in 0..2) {
                centre[axis] = (low[axis] + high[axis]) * 0.5f
                radius[axis] = max(1f, (high[axis] - low[axis]) * 0.5f)
            }
        }

        private val bend = FloatArray(n) { y -> 0.26f*sin((y-centre[2])/radius[2]*2.55f) }

        fun score(x: Int, y: Int, z: Int): Int {
            // Storage order is X, Z, Y. Turn the cross section about the vertical axis.
            val u = (x-centre[0])/radius[0]
            val depth = (z-centre[1])/radius[1]
            val v = if (pose == RibbonPose.TURN) -depth else depth
            val h = (y-centre[2])/radius[2]
            val along = (u-v)*0.5f
            // The counter-turn crosses the other diagonal. The arch wraps around a hollow.
            if (pose == RibbonPose.ARCH) {
                val arc = (u+v)*0.5f + 0.53f*along*along - 0.24f + 0.32f*h*along
                val width = 0.22f + 0.12f*(1f-h*h) - 0.05f*h
                return ((abs(arc-0.5f*bend[y])-width)*10000f).toInt()
            }
            val tilt = if (pose == RibbonPose.TURN) -0.60f*h else 0.37f*h
            val across = (u+v)*0.5f - tilt*along - bend[y]
            // Cut an open crescent into the upper flank, keeping a fuller counterweight
            // below it. Taper the outer ends instead of thinning the entire sheet equally.
            val a = (along+0.23f)/0.68f
            val b = (h-0.05f)/0.44f
            val cove = max(0f, 1f-a*a-b*b)
            val focus = max(0f, 1f-1.6f*along*along-3.2f*(h+0.36f)*(h+0.36f))
            val width = 0.24f + 0.12f*focus - 0.05f*along*along - 0.025f*h
            val distance = max(across, -across+0.35f*cove*cove)
            return ((distance-width)*10000f).toInt()
        }
    }

    private fun carveRedundantVoxels(
        volume: VoxelVolume,
        countA: IntArray,
        countB: IntArray,
        countC: IntArray?,
        carvingMode: CarvingMode,
        followRibbon: Boolean,
        pose: RibbonPose
    ) {
        val n = volume.size
        val initial = volume.voxelCount()
        val minimal = carvingMode == CarvingMode.MINIMAL_ILLUSION
        val density = initial.toFloat() / (n * n * n)
        val ratio = 0.43f + 0.15f * ((density - 0.11f) / 0.05f).coerceIn(0f, 1f)
        val ribbon = if (followRibbon && !minimal) Ribbon(volume, pose) else null
        val budget = when {
            minimal -> initial
            ribbon != null && pose == RibbonPose.TURN -> (initial * (ratio + 0.09f)).toInt()
            ribbon != null && pose == RibbonPose.ARCH -> (initial * ratio).toInt()
            ribbon != null -> (initial * (ratio + 0.035f)).toInt()
            else -> (initial * ratio).toInt()
        }
        val candidates = LongArray(initial)
        val exterior = ExteriorAir(volume)
        val half = (n - 1) * 0.5f
        val base = volume.data.indexOfFirst { it } / (n * n)
        var removed = 0
        for (wave in 0..1) {
            var length = 0
            for (y in base until n) {
                val height = (y - half) / half
                val bend = sin(height * 2.8f) * half * 0.28f
                val t = (0.5f + height * half).coerceIn(0f, 1f)
                val tilt = t * t * (3f - 2f * t)
                for (z in 0 until n) for (x in 0 until n) {
                    if (!volume.get(x, y, z)) continue
                    if (countA[y * n + x] <= 1 || countB[y * n + z] <= 1) continue
                    if (countC != null && countC[z * n + x] <= 1) continue
                    val score = if (ribbon != null) ribbon.score(x, y, z) else if (minimal) {
                        val unsupported = y > base && supportCount(volume, x, y, z) == 0
                        val distance = abs((x - z) * 0.7f - bend)
                        val radius = sqrt((x - half) * (x - half) + (z - half) * (z - half))
                        (if (unsupported) 100000 else 0) + (distance * 100 + radius * 35).toInt()
                    } else {
                        val along = (x - z) * 0.5f
                        val across = (x + z) * 0.5f - half - bend - height * along * 0.38f
                        val energy = abs(across)
                        var faces = 0
                        for (d in 0..5) if (volume.get(x + dirsX[d], y + dirsY[d], z + dirsZ[d])) faces++
                        val penalty = if (faces <= 1) n * 0.2f else 0f
                        // Opposite flanks meet at the waist; equal-depth strips share a plane.
                        val terrace = tilt * z + (1f - tilt) * (n - 1 - x)
                        (terrace + energy * 0.1f + penalty).toInt()
                    }
                    candidates[length++] = (score.toLong() shl 24) or VoxelVolume.packCoord(x, y, z).toLong()
                }
            }
            Arrays.sort(candidates, 0, length)
            val limit = if (!minimal && wave == 0) budget * 2 / 3 else budget
            for (k in length - 1 downTo 0) {
                if (removed >= limit) break
                val packed = candidates[k].toInt()
                val x = VoxelVolume.unpackX(packed)
                val y = VoxelVolume.unpackY(packed)
                val z = VoxelVolume.unpackZ(packed)
                val idxA = y * n + x
                val idxB = y * n + z
                val idxC = z * n + x
                if (countA[idxA] <= 1 || countB[idxB] <= 1) continue
                if (countC != null && countC[idxC] <= 1) continue
                val airIndex = exterior.index(x, y, z)
                if (!exterior.exposed(airIndex)) continue
                if (minimal && removesLastSupport(volume, x, y, z)) continue
                if (!isLocallySimple6(volume, x, y, z) || !preservesLocalManifold(volume, x, y, z)) continue
                volume.set(x, y, z, false)
                exterior.peel(airIndex)
                countA[idxA]--
                countB[idxB]--
                if (countC != null) countC[idxC]--
                removed++
            }
        }
    }

    private fun removesLastSupport(volume: VoxelVolume, x: Int, y: Int, z: Int): Boolean {
        for (dz in -1..1) for (dx in -1..1) {
            if (volume.get(x + dx, y + 1, z + dz) && supportCount(volume, x + dx, y + 1, z + dz) == 1) return true
        }
        return false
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
        val mirroredDissimilarity = (1f - faceA.iouWithFlippedHorizontal(faceB)).coerceIn(0f, 1f)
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
