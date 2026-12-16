package com.bykite.shadowsculpt.shadowcore

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin right-handed unit quaternion shared by [SoftShadowProjector] and the 3D gallery stage
 * so that software-projected wall shadows and 3D sculpture orientation stay 100% mathematically locked.
 */
data class Rotation3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val w: Float = 1f
) {
    fun normalized(): Rotation3 {
        val len = sqrt(x * x + y * y + z * z + w * w)
        return if (len > 1e-6f) Rotation3(x / len, y / len, z / len, w / len) else IDENTITY
    }

    operator fun times(other: Rotation3): Rotation3 = Rotation3(
        x = w * other.x + x * other.w + y * other.z - z * other.y,
        y = w * other.y - x * other.z + y * other.w + z * other.x,
        z = w * other.z + x * other.y - y * other.x + z * other.w,
        w = w * other.w - x * other.x - y * other.y - z * other.z
    ).normalized()

    fun toMatrix3x3(): FloatArray = writeMatrix(FloatArray(9))

    internal fun writeMatrix(out: FloatArray): FloatArray {
        val q = normalized()
        val xx = q.x * q.x
        val yy = q.y * q.y
        val zz = q.z * q.z
        val xy = q.x * q.y
        val xz = q.x * q.z
        val yz = q.y * q.z
        val wx = q.w * q.x
        val wy = q.w * q.y
        val wz = q.w * q.z
        out[0] = 1f - 2f * (yy + zz); out[1] = 2f * (xy - wz); out[2] = 2f * (xz + wy)
        out[3] = 2f * (xy + wz); out[4] = 1f - 2f * (xx + zz); out[5] = 2f * (yz - wx)
        out[6] = 2f * (xz - wy); out[7] = 2f * (yz + wx); out[8] = 1f - 2f * (xx + yy)
        return out
    }

    fun angularDistanceDeg(other: Rotation3): Float {
        val a = normalized()
        val b = other.normalized()
        val dot = abs(a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w).coerceIn(0f, 1f)
        return (2.0 * acos(dot.toDouble()) * 180.0 / PI).toFloat()
    }

    companion object {
        val IDENTITY = Rotation3(0f, 0f, 0f, 1f)

        fun fromAxisAngleDeg(ax: Float, ay: Float, az: Float, angleDeg: Float): Rotation3 {
            val len = sqrt(ax * ax + ay * ay + az * az)
            if (len < 1e-6f) return IDENTITY
            val halfRad = (angleDeg * PI / 360.0).toFloat()
            val s = sin(halfRad) / len
            return Rotation3(ax * s, ay * s, az * s, cos(halfRad)).normalized()
        }

        /**
         * Composes intrinsic/extrinsic gallery rotation `Ry(yaw) * Rx(pitch) * Rz(roll)`.
         */
        fun fromYawPitchRollDeg(yawDeg: Float, pitchDeg: Float, rollDeg: Float): Rotation3 {
            val qy = fromAxisAngleDeg(0f, 1f, 0f, yawDeg)
            val qx = fromAxisAngleDeg(1f, 0f, 0f, pitchDeg)
            val qz = fromAxisAngleDeg(0f, 0f, 1f, rollDeg)
            return (qy * qx * qz).normalized()
        }
    }
}

enum class ProjectionWall(
    val displayNameZh: String,
    val spotlightCenterRgb: Int,
    val spotlightMidRgb: Int,
    val wallEdgeRgb: Int,
    val shadowUmbraRgb: Int
) {
    /** Left-back gallery wall (warm museum amber spotlight, projects XY at identity rotation). */
    WALL_A_AMBER(
        displayNameZh = "暖金光幕 · A 面",
        spotlightCenterRgb = 0xFBF0D9,
        spotlightMidRgb = 0xC07940,
        wallEdgeRgb = 0x130E17,
        shadowUmbraRgb = 0x15141B
    ),

    /** Right-back gallery wall (cool celadon gallery spotlight, projects ZY at identity rotation). */
    WALL_B_CELADON(
        displayNameZh = "青瓷光幕 · B 面",
        spotlightCenterRgb = 0xDDF7F3,
        spotlightMidRgb = 0x318F95,
        wallEdgeRgb = 0x081321,
        shadowUmbraRgb = 0x131720
    ),

    /** Floor gallery light disc (lunar silver top-down beam, projects XZ at identity rotation). */
    WALL_C_LUNAR(
        displayNameZh = "月银地幕 · C 面",
        spotlightCenterRgb = 0xE7ECFA,
        spotlightMidRgb = 0x7A88AD,
        wallEdgeRgb = 0x141722,
        shadowUmbraRgb = 0x10131C
    )
}

data class ShadowImageBuffer(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
    val shadowCoverageRatio: Float
)

data class LiveAlignmentStatus(
    val wallAMatchA: Float,
    val wallBMatchB: Float,
    val wallCMatchC: Float?,
    val wallAMatchSwappedB: Float,
    val combinedScore: Float,
    val isLocked: Boolean,
    val isSwapped90Locked: Boolean
)

/** Single-owner buffers. No grid here escapes in a LiveAlignmentStatus. */
class AlignmentScratch(val gridSize: Int = SilhouetteGrid.DEFAULT_GRID_SIZE) {
    internal val matrix = FloatArray(9)
    internal val nearest = FloatArray(gridSize * gridSize)
    internal val a = BooleanArray(gridSize * gridSize)
    internal val b = BooleanArray(a.size)
    internal val c = BooleanArray(a.size)
    internal val gridA = SilhouetteGrid(gridSize, a)
    internal val gridB = SilhouetteGrid(gridSize, b)
    internal val gridC = SilhouetteGrid(gridSize, c)
}

private fun mixRgb(a: Int, b: Int, weight: Int): Int {
    val rb = ((a and 0xff00ff) * (256 - weight) + (b and 0xff00ff) * weight) ushr 8
    val g = ((a and 0xff00) * (256 - weight) + (b and 0xff00) * weight) ushr 8
    return (rb and 0xff00ff) or (g and 0xff00)
}

class WallSpotlightLut private constructor(wall: ProjectionWall, n: Int) {
    internal val backgroundRgb = IntArray(n * n)
    internal val borderDistance = IntArray(n * n)

    init {
        var seed = 0x61c88647
        for (y in 0 until n) for (x in 0 until n) {
            val dx = x * 2f / n - 1f
            val dy = y * 2f / n - 1f
            val t = (1f - sqrt(dx * dx * 0.78f + dy * dy * 1.25f) * 0.98f).coerceIn(0f, 1f)
            val beam = t * t * (3f - 2f * t)
            val rgb = if (beam >= 0.45f) {
                mixRgb(wall.spotlightMidRgb, wall.spotlightCenterRgb, ((beam - 0.45f) * 256f / 0.55f).toInt())
            } else mixRgb(wall.wallEdgeRgb, wall.spotlightMidRgb, (beam * 256f / 0.45f).toInt())
            seed = seed * 1664525 + 1013904223
            val grain = 0.975f + (seed ushr 24) * (0.05f / 255)
            fun tint(c: Int) = (((c and 255) * grain + 0.5f).toInt()).coerceAtMost(255)
            backgroundRgb[y * n + x] = (tint(rgb shr 16) shl 16) or (tint(rgb shr 8) shl 8) or tint(rgb)
            borderDistance[y * n + x] = min(min(x, n - 1 - x), min(y, n - 1 - y))
        }
    }

    companion object {
        private val cache = LinkedHashMap<Int, WallSpotlightLut>(8, 0.75f, true)

        @Synchronized fun get(wall: ProjectionWall, resolution: Int): WallSpotlightLut {
            val key = resolution * 3 + wall.ordinal
            return cache.getOrPut(key) {
                if (cache.size >= 12) cache.remove(cache.keys.first())
                WallSpotlightLut(wall, resolution)
            }
        }
    }
}

/** Stage-owned scheduler. Signatures include non-occupancy inputs such as lights and ghost masks. */
class WallDirtyTracker {
    private val signatures = LongArray(3)
    private val hashes = LongArray(3)
    private val settled = BooleanArray(3)
    private val valid = BooleanArray(3)
    private var cursor = 0

    fun invalidate() { valid.fill(false); cursor = 0 }

    /** Call once per frame, then mark each successful upload. Bit i corresponds to wall ordinal i. */
    fun dirtyMask(signatures: LongArray, occupancyHashes: LongArray, interactive: Boolean, activeMask: Int = 7): Int {
        var mask = 0
        for (offset in 0..2) {
            val i = (cursor + offset) % 3
            val bit = 1 shl i
            if (activeMask and bit == 0) continue
            if (valid[i] && signatures[i] == this.signatures[i] && hashes[i] == occupancyHashes[i] &&
                (interactive || settled[i])) continue
            if (interactive) {
                cursor = (i + 1) % 3
                return bit
            }
            mask = mask or bit
        }
        return mask
    }

    fun markRendered(wall: ProjectionWall, signature: Long, occupancyHash: Long, interactive: Boolean) {
        val i = wall.ordinal
        signatures[i] = signature
        hashes[i] = occupancyHash
        settled[i] = !interactive
        valid[i] = true
    }

    companion object {
        fun occupancyHash(grid: SilhouetteGrid): Long {
            var hash = -3750763034362895579L
            for (v in 0 until grid.size) for (u in 0 until grid.size) {
                hash = (hash xor if (grid.get(u, v)) 1L else 0L) * 1099511628211L
            }
            return hash
        }
    }
}

/**
 * Deterministic offscreen soft-penumbra shadow projector.
 *
 * Projects rotated surface voxels onto orthogonal gallery light curtains without requiring
 * hardware dynamic ShadowMaps, ensuring 100% geometric accuracy and identical visuals across
 * PICO Emulator 6.3.0 and standalone headsets.
 */
object SoftShadowProjector {
    private val alignmentBuffers = ThreadLocal<AlignmentScratch>()
    private val depthBuffers = ThreadLocal<FloatArray>()

    private fun buffers(n: Int): AlignmentScratch {
        val existing = alignmentBuffers.get()
        if (existing != null && existing.gridSize == n) return existing
        return AlignmentScratch(n).also { alignmentBuffers.set(it) }
    }


    /** Default half-extent (> sqrt(3)/2 = 0.866 so arbitrary 3D rotations never clip). */
    const val CURTAIN_HALF_EXTENT = 0.885f

    /**
     * Renders an ARGB8888 shadow curtain texture for [wall] given the sculpture's [surfaceVoxels]
     * and current 3D [rotation].
     *
     * Pixel row `0` is the TOP of the image (`+v`), matching Android Bitmap top-down layout.
     * Pass the three reusable buffers to avoid allocating pixel arrays every frame.
     */
    fun renderWallShadow(
        gridSize: Int,
        surfaceVoxels: IntArray,
        rotation: Rotation3,
        wall: ProjectionWall,
        resolution: Int = 128,
        blurPasses: Int = 2,
        lockedHalo: Boolean = false,
        lightEnabled: Boolean = true,
        curtainHalfExtent: Float = CURTAIN_HALF_EXTENT,
        reusableArgb: IntArray? = null,
        reusableOcc: FloatArray? = null,
        reusableBlurTmp: FloatArray? = null,
        subpixelAa: Boolean = false,
        depthGradedPenumbra: Boolean = false,
        targetGhostOutline: SilhouetteGrid? = null,
        targetGhostFill: SilhouetteGrid? = null,
        lockRimGlow: Boolean = false,
        surfaceMesh: VoxelMesh? = null,
        convergence: Float = 0f
    ): ShadowImageBuffer {
        require(resolution in 1..4096)
        val totalPixels = resolution * resolution
        val pixels = if (reusableArgb != null && reusableArgb.size == totalPixels) {
            reusableArgb
        } else {
            IntArray(totalPixels)
        }

        if (!lightEnabled) {
            val dark = (0xFF shl 24) or (wall.wallEdgeRgb and 0xFFFFFF)
            pixels.fill(dark)
            return ShadowImageBuffer(resolution, resolution, pixels, 0f)
        }

        val scratch = buffers(gridSize)
        val m = rotation.writeMatrix(scratch.matrix)
        val r00 = m[0]; val r01 = m[1]; val r02 = m[2]
        val r10 = m[3]; val r11 = m[4]; val r12 = m[5]
        val r20 = m[6]; val r21 = m[7]; val r22 = m[8]

        val invN = 1f / gridSize.toFloat()
        val halfStep = 0.5f * invN
        val safeHalfExtent = curtainHalfExtent.coerceAtLeast(0.52f)
        val span = safeHalfExtent * 2f
        val worldToPx = resolution.toFloat() / span

        // Projected half-size of a rotated voxel cube along curtain U and V axes
        val projHalfUWorld: Float
        val projHalfVWorld: Float
        when (wall) {
            ProjectionWall.WALL_A_AMBER -> {
                projHalfUWorld = halfStep * (abs(r00) + abs(r01) + abs(r02))
                projHalfVWorld = halfStep * (abs(r10) + abs(r11) + abs(r12))
            }
            ProjectionWall.WALL_B_CELADON -> {
                projHalfUWorld = halfStep * (abs(r20) + abs(r21) + abs(r22))
                projHalfVWorld = halfStep * (abs(r10) + abs(r11) + abs(r12))
            }
            ProjectionWall.WALL_C_LUNAR -> {
                projHalfUWorld = halfStep * (abs(r00) + abs(r01) + abs(r02))
                projHalfVWorld = halfStep * (abs(r20) + abs(r21) + abs(r22))
            }
        }
        val diagBias = if (abs(r00) > 0.99f && abs(r11) > 0.99f && abs(r22) > 0.99f) 1.02f else 0.92f
        val halfUPx = if (subpixelAa) projHalfUWorld * worldToPx else max(0.75f, projHalfUWorld * worldToPx * diagBias)
        val halfVPx = if (subpixelAa) projHalfVWorld * worldToPx else max(0.75f, projHalfVWorld * worldToPx * diagBias)

        val occ = if (reusableOcc != null && reusableOcc.size == totalPixels) {
            reusableOcc.fill(0f)
            reusableOcc
        } else {
            FloatArray(totalPixels)
        }

        val depth = if (subpixelAa && depthGradedPenumbra && blurPasses > 0) {
            val cached = depthBuffers.get()
            if (cached != null && cached.size == totalPixels) cached.apply { fill(0f) }
            else FloatArray(totalPixels).also { depthBuffers.set(it) }
        } else null

        // Axis-aligned footprints tile exactly. Collapse depth duplicates before summing shared pixels.
        val tiled = subpixelAa && abs(projHalfUWorld - halfStep) < 1e-7f && abs(projHalfVWorld - halfStep) < 1e-7f
        val nearest = scratch.nearest
        if (tiled) nearest.fill(Float.POSITIVE_INFINITY)

        fun splat(uWorld: Float, vWorld: Float, farWeight: Float) {
            val cxPx = (uWorld + safeHalfExtent) * worldToPx
            val cyPx = (safeHalfExtent - vWorld) * worldToPx // top-down image row

            val rawMinX = floor(cxPx - halfUPx).toInt()
            val rawMaxX = floor(cxPx + halfUPx).toInt()
            val rawMinY = floor(cyPx - halfVPx).toInt()
            val rawMaxY = floor(cyPx + halfVPx).toInt()

            // Reject voxels completely outside the curtain so they never smear onto the border
            if (rawMaxX < 0 || rawMinX >= resolution || rawMaxY < 0 || rawMinY >= resolution) return

            val minX = rawMinX.coerceIn(0, resolution - 1)
            val maxX = rawMaxX.coerceIn(0, resolution - 1)
            val minY = rawMinY.coerceIn(0, resolution - 1)
            val maxY = rawMaxY.coerceIn(0, resolution - 1)

            for (py in minY..maxY) {
                val rowOff = py * resolution
                if (!subpixelAa) {
                    occ.fill(1f, rowOff + minX, rowOff + maxX + 1)
                    continue
                }
                val height = min(py + 1f, cyPx + halfVPx) - max(py.toFloat(), cyPx - halfVPx)
                for (px in minX..maxX) {
                    val width = min(px + 1f, cxPx + halfUPx) - max(px.toFloat(), cxPx - halfUPx)
                    val area = width * height
                    val i = rowOff + px
                    if (tiled) {
                        occ[i] = min(1f, occ[i] + area)
                        if (depth != null) depth[i] = min(occ[i], depth[i] + area * farWeight)
                    } else if (area > occ[i]) {
                        occ[i] = area
                        if (depth != null) depth[i] = area * farWeight
                    } else if (depth != null && area == occ[i]) depth[i] = min(depth[i], area * farWeight)
                }
            }
        }

        if (surfaceMesh != null) {
            PrintLight.raster(surfaceMesh, wall, rotation, convergence, resolution, worldToPx, occ)
        } else for (packed in surfaceVoxels) {
            val vx = (VoxelVolume.unpackX(packed) + 0.5f) * invN - 0.5f
            val vy = (VoxelVolume.unpackY(packed) + 0.5f) * invN - 0.5f
            val vz = (VoxelVolume.unpackZ(packed) + 0.5f) * invN - 0.5f

            val rx = r00 * vx + r01 * vy + r02 * vz
            val ry = r10 * vx + r11 * vy + r12 * vz
            val rz = r20 * vx + r21 * vy + r22 * vz

            val uWorld: Float
            val vWorld: Float
            when (wall) {
                ProjectionWall.WALL_A_AMBER -> { uWorld = rx; vWorld = ry }
                ProjectionWall.WALL_B_CELADON -> { uWorld = rz; vWorld = ry }
                ProjectionWall.WALL_C_LUNAR -> { uWorld = rx; vWorld = rz }
            }

            val distance = when (wall) {
                ProjectionWall.WALL_A_AMBER -> rz
                ProjectionWall.WALL_B_CELADON -> -rx
                ProjectionWall.WALL_C_LUNAR -> ry
            }
            val farWeight = (distance + 0.5f).coerceIn(0f, 1f)
            if (tiled) {
                val u = ((uWorld + 0.5f) * gridSize).toInt().coerceIn(0, gridSize - 1)
                val v = ((vWorld + 0.5f) * gridSize).toInt().coerceIn(0, gridSize - 1)
                val cell = v * gridSize + u
                nearest[cell] = min(nearest[cell], farWeight)
            } else splat(uWorld, vWorld, farWeight)
        }
        if (tiled) for (i in nearest.indices) {
            if (!nearest[i].isFinite()) continue
            splat((i % gridSize + 0.5f) * invN - 0.5f, (i / gridSize + 0.5f) * invN - 0.5f, nearest[i])
        }

        if (blurPasses > 0 && resolution >= 16) {
            val tmp = reusableBlurTmp?.takeIf { it.size == totalPixels } ?: FloatArray(totalPixels)
            if (depth != null) for (i in occ.indices) occ[i] -= depth[i]
            repeat(if (subpixelAa) blurPasses else 1) {
                blurHorizontal3(occ, tmp, resolution)
                blurVertical3(tmp, occ, resolution)
            }
            if (depth != null) {
                repeat(blurPasses + 3) {
                    blurHorizontal3(depth, tmp, resolution)
                    blurVertical3(tmp, depth, resolution)
                }
                for (i in occ.indices) occ[i] = (occ[i] + depth[i]).coerceIn(0f, 1f)
            }
        }

        val lut = WallSpotlightLut.get(wall, resolution)
        val frameWidth = max(2, resolution / 90)
        val outlineLitInk = when (wall) {
            ProjectionWall.WALL_A_AMBER -> 0x6E3208
            ProjectionWall.WALL_B_CELADON -> 0x064D49
            ProjectionWall.WALL_C_LUNAR -> 0x203875
        }
        val outlineShadowGlow = when (wall) {
            ProjectionWall.WALL_A_AMBER -> 0xFFF5D4
            ProjectionWall.WALL_B_CELADON -> 0xD2FFF8
            ProjectionWall.WALL_C_LUNAR -> 0xE6EEFF
        }
        val ghostFillTint = when (wall) {
            ProjectionWall.WALL_A_AMBER -> 0x9E5510
            ProjectionWall.WALL_B_CELADON -> 0x0E7E78
            ProjectionWall.WALL_C_LUNAR -> 0x4E6BC4
        }
        val ghost = !lockedHalo && (targetGhostOutline != null || targetGhostFill != null)
        var shadowedPixels = 0
        for (i in pixels.indices) {
            val raw = occ[i]
            if (raw > 0.5f) shadowedPixels++
            var rgb = mixRgb(lut.backgroundRgb[i], wall.shadowUmbraRgb, (raw * 241f).toInt())
            if (ghost) {
                val u = floor(((i % resolution + 0.5f) / worldToPx - safeHalfExtent + 0.5f) * gridSize).toInt()
                val v = floor((safeHalfExtent + 0.5f - (i / resolution + 0.5f) / worldToPx) * gridSize).toInt()
                if (targetGhostOutline?.get(u, v) == true) {
                    rgb = if (raw < 0.38f) {
                        mixRgb(rgb, outlineLitInk, 212)
                    } else {
                        mixRgb(rgb, outlineShadowGlow, 218)
                    }
                } else if (raw < 0.5f && targetGhostFill?.get(u, v) == true) {
                    rgb = mixRgb(rgb, ghostFillTint, (34 * (1f - raw)).toInt())
                }
            }
            if (lockedHalo && lockRimGlow) {
                rgb = mixRgb(rgb, outlineShadowGlow, (raw * (1f - raw) * 610f).toInt())
            }
            val edge = lut.borderDistance[i]
            if (lockedHalo && edge < frameWidth) {
                rgb = mixRgb(rgb, wall.spotlightMidRgb, 218 * (frameWidth - edge) / frameWidth)
            } else if (edge < 2) rgb = mixRgb(rgb, 0, 90)
            pixels[i] = (0xff shl 24) or rgb
        }

        return ShadowImageBuffer(
            width = resolution,
            height = resolution,
            argbPixels = pixels,
            shadowCoverageRatio = shadowedPixels.toFloat() / totalPixels.toFloat()
        )
    }

    /**
     * Projects the rotated sculpture onto a discrete [gridSize] x [gridSize] silhouette grid
     * for quantitative IoU matching against target silhouettes.
     *
     * At [Rotation3.IDENTITY], reproduces [VoxelVolume.projectA]/[projectB]/[projectC] bit-for-bit.
     */
    fun projectDiscreteGrid(
        gridSize: Int,
        surfaceVoxels: IntArray,
        rotation: Rotation3,
        wall: ProjectionWall
    ): SilhouetteGrid {
        val m = rotation.toMatrix3x3()
        val r00 = m[0]; val r01 = m[1]; val r02 = m[2]
        val r10 = m[3]; val r11 = m[4]; val r12 = m[5]
        val r20 = m[6]; val r21 = m[7]; val r22 = m[8]

        val invN = 1f / gridSize.toFloat()
        val bits = BooleanArray(gridSize * gridSize)

        for (packed in surfaceVoxels) {
            val vx = (VoxelVolume.unpackX(packed) + 0.5f) * invN - 0.5f
            val vy = (VoxelVolume.unpackY(packed) + 0.5f) * invN - 0.5f
            val vz = (VoxelVolume.unpackZ(packed) + 0.5f) * invN - 0.5f

            val rx = r00 * vx + r01 * vy + r02 * vz
            val ry = r10 * vx + r11 * vy + r12 * vz
            val rz = r20 * vx + r21 * vy + r22 * vz

            val uWorld: Float
            val vWorld: Float
            when (wall) {
                ProjectionWall.WALL_A_AMBER -> { uWorld = rx; vWorld = ry }
                ProjectionWall.WALL_B_CELADON -> { uWorld = rz; vWorld = ry }
                ProjectionWall.WALL_C_LUNAR -> { uWorld = rx; vWorld = rz }
            }

            val u = floor((uWorld + 0.5f) * gridSize).toInt()
            val v = floor((vWorld + 0.5f) * gridSize).toInt()
            if (u in 0 until gridSize && v in 0 until gridSize) {
                bits[v * gridSize + u] = true
            }
        }
        return SilhouetteGrid(gridSize, bits)
    }

    /**
     * Evaluates live puzzle/showcase shadow alignment scores across active walls.
     */
    fun evaluateLiveAlignment(
        sculpture: SolvedSculpture,
        rotation: Rotation3,
        lockThreshold: Float = 0.90f,
        scratch: AlignmentScratch = buffers(sculpture.volume.size)
    ): LiveAlignmentStatus {
        val n = sculpture.volume.size
        require(n == scratch.gridSize)
        val m = rotation.writeMatrix(scratch.matrix)
        val invN = 1f / n
        val tri = sculpture.targetC != null
        scratch.a.fill(false)
        scratch.b.fill(false)
        if (tri) scratch.c.fill(false)
        for (packed in sculpture.surfaceVoxels) {
            val x = (VoxelVolume.unpackX(packed) + 0.5f) * invN - 0.5f
            val y = (VoxelVolume.unpackY(packed) + 0.5f) * invN - 0.5f
            val z = (VoxelVolume.unpackZ(packed) + 0.5f) * invN - 0.5f
            val rx = floor((m[0] * x + m[1] * y + m[2] * z + 0.5f) * n).toInt()
            val ry = floor((m[3] * x + m[4] * y + m[5] * z + 0.5f) * n).toInt()
            val rz = floor((m[6] * x + m[7] * y + m[8] * z + 0.5f) * n).toInt()
            if (ry in 0 until n) {
                if (rx in 0 until n) scratch.a[ry * n + rx] = true
                if (rz in 0 until n) scratch.b[ry * n + rz] = true
            }
            if (tri && rz in 0 until n && rx in 0 until n) scratch.c[rz * n + rx] = true
        }
        val projA = scratch.gridA
        val projB = scratch.gridB
        val projC = scratch.gridC

        val matchA = projA.iouWith(sculpture.targetA)
        val matchB = projB.iouWith(sculpture.targetB)
        val matchC = if (sculpture.targetC != null) projC.iouWith(sculpture.targetC) else null

        // Strict +90° dual-wall swap verification:
        // At yaw=+90°, (x,y,z) -> (z,y,-x), so Wall A displays Target B and Wall B displays mirrored Target A.
        val swapPos90A = projA.iouWith(sculpture.targetB)
        val swapPos90B = projB.iouWithFlippedHorizontal(sculpture.targetA)
        val swapPos90Locked = swapPos90A >= lockThreshold && swapPos90B >= lockThreshold

        val swapNeg90A = projA.iouWithFlippedHorizontal(sculpture.targetB)
        val swapNeg90B = projB.iouWith(sculpture.targetA)
        val swapNeg90Locked = swapNeg90A >= lockThreshold && swapNeg90B >= lockThreshold

        val swappedWallA = if (swapPos90A >= swapNeg90A) swapPos90A else swapNeg90A

        val combined = if (matchC != null) {
            (matchA + matchB + matchC) / 3f
        } else {
            (matchA + matchB) * 0.5f
        }

        val locked = if (matchC != null) {
            matchA >= lockThreshold && matchB >= lockThreshold && matchC >= lockThreshold
        } else {
            matchA >= lockThreshold && matchB >= lockThreshold
        }

        return LiveAlignmentStatus(
            wallAMatchA = matchA,
            wallBMatchB = matchB,
            wallCMatchC = matchC,
            wallAMatchSwappedB = swappedWallA,
            combinedScore = combined,
            isLocked = locked,
            isSwapped90Locked = swapPos90Locked || swapNeg90Locked
        )
    }

    private fun blurHorizontal3(src: FloatArray, dst: FloatArray, n: Int) {
        for (y in 0 until n) {
            val row = y * n
            dst[row] = (src[row] * 2f + src[row + 1]) / 3f
            for (x in 1 until n - 1) {
                dst[row + x] = (src[row + x - 1] + src[row + x] * 2f + src[row + x + 1]) * 0.25f
            }
            dst[row + n - 1] = (src[row + n - 2] + src[row + n - 1] * 2f) / 3f
        }
    }

    private fun blurVertical3(src: FloatArray, dst: FloatArray, n: Int) {
        for (x in 0 until n) {
            dst[x] = (src[x] * 2f + src[n + x]) / 3f
            for (y in 1 until n - 1) {
                dst[y * n + x] = (src[(y - 1) * n + x] + src[y * n + x] * 2f + src[(y + 1) * n + x]) * 0.25f
            }
            val last = (n - 1) * n + x
            dst[last] = (src[(n - 2) * n + x] + src[last] * 2f) / 3f
        }
    }
}
