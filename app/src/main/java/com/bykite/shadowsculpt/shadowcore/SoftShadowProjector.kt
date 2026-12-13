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

    fun toMatrix3x3(): FloatArray {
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
        return floatArrayOf(
            1f - 2f * (yy + zz), 2f * (xy - wz), 2f * (xz + wy),
            2f * (xy + wz), 1f - 2f * (xx + zz), 2f * (yz - wx),
            2f * (xz - wy), 2f * (yz + wx), 1f - 2f * (xx + yy)
        )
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
        spotlightMidRgb = 0xC69A61,
        wallEdgeRgb = 0x221B15,
        shadowUmbraRgb = 0x15141B
    ),

    /** Right-back gallery wall (cool celadon gallery spotlight, projects ZY at identity rotation). */
    WALL_B_CELADON(
        displayNameZh = "青瓷光幕 · B 面",
        spotlightCenterRgb = 0xDDF7F3,
        spotlightMidRgb = 0x62A8A3,
        wallEdgeRgb = 0x132225,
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

/**
 * Deterministic offscreen soft-penumbra shadow projector.
 *
 * Projects rotated surface voxels onto orthogonal gallery light curtains without requiring
 * hardware dynamic ShadowMaps, ensuring 100% geometric accuracy and identical visuals across
 * PICO Emulator 6.3.0 and standalone headsets.
 */
object SoftShadowProjector {

    /** Default half-extent (> sqrt(3)/2 = 0.866 so arbitrary 3D rotations never clip). */
    const val CURTAIN_HALF_EXTENT = 0.885f

    /**
     * Renders an ARGB8888 shadow curtain texture for [wall] given the sculpture's [surfaceVoxels]
     * and current 3D [rotation].
     *
     * Pixel row `0` is the TOP of the image (`+v`), matching Android Bitmap top-down layout.
     * Pass [reusableOcc] and [reusableBlurTmp] to achieve zero per-frame heap allocations.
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
        reusableBlurTmp: FloatArray? = null
    ): ShadowImageBuffer {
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

        val m = rotation.toMatrix3x3()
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
        val halfUPx = max(0.75f, projHalfUWorld * worldToPx * diagBias)
        val halfVPx = max(0.75f, projHalfVWorld * worldToPx * diagBias)

        val occ = if (reusableOcc != null && reusableOcc.size == totalPixels) {
            reusableOcc.fill(0f)
            reusableOcc
        } else {
            FloatArray(totalPixels)
        }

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

            val cxPx = (uWorld + safeHalfExtent) * worldToPx
            val cyPx = (safeHalfExtent - vWorld) * worldToPx // top-down image row

            val rawMinX = floor(cxPx - halfUPx).toInt()
            val rawMaxX = floor(cxPx + halfUPx).toInt()
            val rawMinY = floor(cyPx - halfVPx).toInt()
            val rawMaxY = floor(cyPx + halfVPx).toInt()

            // Reject voxels completely outside the curtain so they never smear onto the border
            if (rawMaxX < 0 || rawMinX >= resolution || rawMaxY < 0 || rawMinY >= resolution) continue

            val minX = rawMinX.coerceIn(0, resolution - 1)
            val maxX = rawMaxX.coerceIn(0, resolution - 1)
            val minY = rawMinY.coerceIn(0, resolution - 1)
            val maxY = rawMaxY.coerceIn(0, resolution - 1)

            for (py in minY..maxY) {
                val rowOff = py * resolution
                for (px in minX..maxX) {
                    occ[rowOff + px] = 1f
                }
            }
        }

        // Separable soft-penumbra blur (box-3 / Gaussian approximation)
        var blurred = occ
        if (blurPasses > 0 && resolution >= 16) {
            val tmp = if (reusableBlurTmp != null && reusableBlurTmp.size == totalPixels) {
                reusableBlurTmp
            } else {
                FloatArray(totalPixels)
            }
            repeat(blurPasses) {
                blurHorizontal3(occ, tmp, resolution)
                blurVertical3(tmp, occ, resolution)
            }
            blurred = occ
        }

        // Compose gallery spotlight + velvety shadow umbra + optional golden lock halo
        val cR = (wall.spotlightCenterRgb ushr 16) and 0xFF
        val cG = (wall.spotlightCenterRgb ushr 8) and 0xFF
        val cB = wall.spotlightCenterRgb and 0xFF

        val mR = (wall.spotlightMidRgb ushr 16) and 0xFF
        val mG = (wall.spotlightMidRgb ushr 8) and 0xFF
        val mB = wall.spotlightMidRgb and 0xFF

        val eR = (wall.wallEdgeRgb ushr 16) and 0xFF
        val eG = (wall.wallEdgeRgb ushr 8) and 0xFF
        val eB = wall.wallEdgeRgb and 0xFF

        val uR = (wall.shadowUmbraRgb ushr 16) and 0xFF
        val uG = (wall.shadowUmbraRgb ushr 8) and 0xFF
        val uB = wall.shadowUmbraRgb and 0xFF

        var shadowedPixels = 0
        val invHalf = 2f / resolution.toFloat()

        for (py in 0 until resolution) {
            val ny = py * invHalf - 1f // [-1, 1]
            val rowOff = py * resolution
            for (px in 0 until resolution) {
                val nx = px * invHalf - 1f
                val dist = sqrt(nx * nx + ny * ny)
                val radial = (1f - dist * 0.88f).coerceIn(0f, 1f)
                val beam = radial * radial * (3f - 2f * radial) // smoothstep spotlight pool

                // Background illuminated wall color
                val bgR: Float
                val bgG: Float
                val bgB: Float
                if (beam >= 0.45f) {
                    val t = ((beam - 0.45f) / 0.55f).coerceIn(0f, 1f)
                    bgR = mR + (cR - mR) * t
                    bgG = mG + (cG - mG) * t
                    bgB = mB + (cB - mB) * t
                } else {
                    val t = (beam / 0.45f).coerceIn(0f, 1f)
                    bgR = eR + (mR - eR) * t
                    bgG = eG + (mG - eG) * t
                    bgB = eB + (mB - eB) * t
                }

                val shadowRaw = blurred[rowOff + px]
                if (shadowRaw > 0.5f) shadowedPixels++
                // Crisp umbra core with soft penumbra shoulder
                val shadowStrength = (shadowRaw * 0.94f).coerceIn(0f, 0.94f)

                var r = bgR + (uR - bgR) * shadowStrength
                var g = bgG + (uG - bgG) * shadowStrength
                var b = bgB + (uB - bgB) * shadowStrength

                // Subtle gallery frame border / luminous golden halo when locked
                val edgeDist = min(min(px, resolution - 1 - px), min(py, resolution - 1 - py))
                val frameWidth = max(2, resolution / 32)
                if (lockedHalo && edgeDist < frameWidth + 2) {
                    val glow = 1f - edgeDist.toFloat() / (frameWidth + 2f)
                    r = r + (248f - r) * glow * 0.88f
                    g = g + (204f - g) * glow * 0.88f
                    b = b + (108f - b) * glow * 0.88f
                } else if (edgeDist < 2) {
                    r *= 0.65f
                    g *= 0.65f
                    b *= 0.65f
                }

                val ir = r.toInt().coerceIn(0, 255)
                val ig = g.toInt().coerceIn(0, 255)
                val ib = b.toInt().coerceIn(0, 255)
                pixels[rowOff + px] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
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
        lockThreshold: Float = 0.90f
    ): LiveAlignmentStatus {
        val n = sculpture.volume.size
        val projA = projectDiscreteGrid(n, sculpture.surfaceVoxels, rotation, ProjectionWall.WALL_A_AMBER)
        val projB = projectDiscreteGrid(n, sculpture.surfaceVoxels, rotation, ProjectionWall.WALL_B_CELADON)
        val projC = if (sculpture.targetC != null) {
            projectDiscreteGrid(n, sculpture.surfaceVoxels, rotation, ProjectionWall.WALL_C_LUNAR)
        } else null

        val matchA = projA.iouWith(sculpture.targetA)
        val matchB = projB.iouWith(sculpture.targetB)
        val matchC = if (sculpture.targetC != null && projC != null) projC.iouWith(sculpture.targetC) else null

        // Strict +90° dual-wall swap verification:
        // At yaw=+90°, (x,y,z) -> (z,y,-x), so Wall A displays Target B and Wall B displays mirrored Target A.
        val swapPos90A = projA.iouWith(sculpture.targetB)
        val swapPos90B = projB.iouWith(sculpture.targetA.flippedHorizontal())
        val swapPos90Locked = swapPos90A >= lockThreshold && swapPos90B >= lockThreshold

        val swapNeg90A = projA.iouWith(sculpture.targetB.flippedHorizontal())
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
