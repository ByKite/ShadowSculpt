package com.bykite.shadowsculpt.shadowcore

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Centre-plane projection. A lamp is on +Z, B on -X. Mask bits 1 = drawing, 2 = shadow. */
object PrintLight {
    val sizes = listOf(40, 60, 80, 120, 160)
    val distances = listOf(25, 50, 100, 150, 200)
    data class Result(val side: Int, val mask: ByteArray, val iou: Float)
    data class Proof(val cm: Int, val a: Result, val b: Result) {
        val weaker get() = minOf(a.iou, b.iou)
    }

    const val TARGET_PERCENT = 92

    fun measureBoth(mesh: VoxelMesh, a: SilhouetteGrid, b: SilhouetteGrid, mm: Int, cm: Int) =
        Proof(cm, measure(mesh, a, false, mm, cm), measure(mesh, b, true, mm, cm))

    // Once both shadows meet the target, prefer a shorter setup. Otherwise protect the weaker side.
    fun recommend(proofs: Collection<Proof>): Proof = proofs.minWith(
        compareByDescending<Proof> { minOf(it.weaker, TARGET_PERCENT / 100f) }.thenBy { it.cm }
    )

    /** Uniform solid at the STL orientation. Slicer infill and any added base are unknown. */
    fun hasFooting(mesh: VoxelMesh): Boolean {
        val p = mesh.positions
        val ids = mesh.indices
        var volume = 0.0
        var x = 0.0
        var z = 0.0
        for (k in ids.indices step 3) {
            val a = 3*ids[k]
            val b = 3*ids[k+1]
            val c = 3*ids[k+2]
            // Six times the signed tetrahedral volume. Each centroid is (a+b+c)/4.
            var v = 0.0
            for (d in 0..2) {
                val u = (d+1)%3
                val w = (d+2)%3
                v += p[a+d]*(p[b+u].toDouble()*p[c+w] - p[c+u].toDouble()*p[b+w])
            }
            volume += v
            x += v*(p[a]+p[b]+p[c])
            z += v*(p[a+2]+p[b+2]+p[c+2])
        }
        if (volume <= 0.0) return false
        x /= 4*volume
        z /= 4*volume
        // The centre lies strictly inside the convex hull iff no half-plane through
        // it contains all contacts. Duplicate bottom vertices are harmless.
        val rays = mutableListOf<Double>()
        for (i in p.indices step 3) {
            if (p[i+1] > mesh.minBounds[1]+1e-6f) continue
            val dx = p[i]-x
            val dz = p[i+2]-z
            if (dx*dx+dz*dz > 1e-12) rays += kotlin.math.atan2(dz,dx)
        }
        if (rays.size < 3) return false
        rays.sort()
        var prev = rays.last()-2*Math.PI
        for (ray in rays) {
            if (ray-prev >= Math.PI-1e-6) return false
            prev = ray
        }
        return true
    }

    fun measure(mesh: VoxelMesh, target: SilhouetteGrid, wallB: Boolean, mm: Int, cm: Int): Result {
        require(mm in sizes && cm in distances)
        val span = target.size * 8
        // The largest possible magnification is 250 / (250 - 80) < 1.5.
        val side = span * 3 / 2
        val pixels = FloatArray(side * side)
        raster(mesh, if (wallB) ProjectionWall.WALL_B_CELADON else ProjectionWall.WALL_A_AMBER,
            Rotation3.IDENTITY, mm / (10f * cm), side, span.toFloat(), pixels)
        val mask = ByteArray(pixels.size)
        var intersection = 0
        var union = 0
        for (i in pixels.indices) {
            val x = i % side - span/4
            val y = i / side - span/4
            val ink = x in 0 until span && y in 0 until span && target.getScreenPixel(x/8, y/8)
            val shadow = pixels[i] != 0f
            if (ink || shadow) union++
            if (ink && shadow) intersection++
            mask[i] = ((if (ink) 1 else 0) + (if (shadow) 2 else 0)).toByte()
        }
        return Result(side, mask, intersection.toFloat() / union.coerceAtLeast(1))
    }

    /** Rasterize the union of triangles at pixel centres. Zero convergence gives parallel light. */
    fun raster(mesh: VoxelMesh, wall: ProjectionWall, rotation: Rotation3, convergence: Float,
               side: Int, scale: Float, pixels: FloatArray) {
        val m = rotation.toMatrix3x3()
        val x = FloatArray(mesh.vertexCount)
        val y = FloatArray(mesh.vertexCount)
        val p = mesh.positions
        for (i in x.indices) {
            val j = i*3
            val rx = m[0]*p[j] + m[1]*p[j+1] + m[2]*p[j+2]
            val ry = m[3]*p[j] + m[4]*p[j+1] + m[5]*p[j+2]
            val rz = m[6]*p[j] + m[7]*p[j+1] + m[8]*p[j+2]
            val depth = when (wall) {
                ProjectionWall.WALL_A_AMBER -> rz
                ProjectionWall.WALL_B_CELADON -> -rx
                ProjectionWall.WALL_C_LUNAR -> ry
            }
            val k = scale / (1f - convergence * depth)
            x[i] = (side-1)*0.5f + k * (if (wall == ProjectionWall.WALL_B_CELADON) rz else rx)
            y[i] = (side-1)*0.5f - k * (if (wall == ProjectionWall.WALL_C_LUNAR) rz else ry)
        }
        val idx = mesh.indices
        for (t in idx.indices step 3) {
            val a = idx[t]; val b = idx[t+1]; val c = idx[t+2]
            val dx = x[b]-x[a]; val dy = y[b]-y[a]
            val ex = x[c]-x[a]; val ey = y[c]-y[a]
            val area = dx*ey - dy*ex
            if (abs(area) < 1e-7f) continue
            val left = ceil(minOf(x[a], x[b], x[c])).toInt().coerceAtLeast(0)
            val right = floor(maxOf(x[a], x[b], x[c])).toInt().coerceAtMost(side-1)
            val top = ceil(minOf(y[a], y[b], y[c])).toInt().coerceAtLeast(0)
            val bottom = floor(maxOf(y[a], y[b], y[c])).toInt().coerceAtMost(side-1)
            for (v in top..bottom) for (u in left..right) {
                val px = u-x[a]; val py = v-y[a]
                val s = (px*ey - py*ex)/area
                val r = (py*dx - px*dy)/area
                if (s >= -1e-5f && r >= -1e-5f && s+r <= 1.00001f) pixels[v*side+u] = 1f
            }
        }
    }
}
