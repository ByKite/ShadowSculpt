package com.bykite.shadowsculpt.shadowcore

import kotlin.math.abs
import kotlin.math.sqrt

/** Weld the exposed lattice, then diffuse curvature without removing a one-cell stroke. */
object PolishedSurface {
    fun build(solved: SolvedSculpture, flow: Boolean, constrained: Boolean = true): VoxelMesh {
        val volume = solved.volume
        val n = volume.size
        val faces = volume.countExposedFaces()
        if (faces == 0) return VoxelMesh.empty()
        // Bound the vertex budget on densely perforated drawings.
        val split = if (faces <= 5000 && n <= 32) 2 else 1
        val side = n * split + 1
        val strides = intArrayOf(1, side, side * side)
        val ids = IntArray(side * side * side) { -1 }
        val quads = IntArray(faces * split * split * 4)
        var count = 0
        var cursor = 0
        fun id(key: Int): Int {
            if (ids[key] == -1) ids[key] = count++
            return ids[key]
        }
        for (y in 0 until n) for (z in 0 until n) for (x in 0 until n) {
            if (!volume.get(x, y, z)) continue
            val base = (x + side * (y + z * side)) * split
            for (axis in 0..2) for (sign in -1..1 step 2) {
                val hidden = when (axis) {
                    0 -> volume.get(x + sign, y, z)
                    1 -> volume.get(x, y + sign, z)
                    else -> volume.get(x, y, z + sign)
                }
                if (hidden) continue
                val u = strides[(axis + 3 + sign) % 3]
                val v = strides[(axis + 3 - sign) % 3]
                val origin = if (sign > 0) base + strides[axis] * split else base
                for (j in 0 until split) for (i in 0 until split) {
                    val a = origin + i * u + j * v
                    quads[cursor++] = id(a)
                    quads[cursor++] = id(a + u)
                    quads[cursor++] = id(a + u + v)
                    quads[cursor++] = id(a + v)
                }
            }
        }
        val original = FloatArray(count * 3)
        var floor = 1f
        for (key in ids.indices) {
            val i = ids[key]
            if (i < 0) continue
            for (d in 0..2) original[3*i+d] = (key / strides[d] % side).toFloat() / (side-1) - 0.5f
            floor = minOf(floor, original[3*i+1])
        }
        val degree = IntArray(count)
        for (i in quads) degree[i]++
        val sums = FloatArray(original.size)
        // Each oriented edge occurs once in each direction.
        fun sumNeighbors(values: FloatArray) {
            sums.fill(0f)
            for (k in quads.indices) {
                val a = quads[k] * 3
                val b = quads[if (k % 4 == 3) k-3 else k+1] * 3
                for (d in 0..2) sums[a+d] += values[b+d]
            }
        }
        val pos = if (flow) SurfaceFit.solve(solved, original, quads, split, degree, constrained) else {
            val pos = original.copyOf()
            val limit = 0.38f / n
            repeat(if (split == 2) 9 else 3) {
                sumNeighbors(pos)
                for (i in pos.indices) {
                    if (i % 3 == 1 && original[i] == floor) continue
                    val relaxed = pos[i] + 0.7f * (sums[i] / degree[i/3] - pos[i])
                    pos[i] = relaxed.coerceIn(original[i]-limit, original[i]+limit)
                }
            }

            // Restore the thickness lost to shrinkage using each vertex's local mean displacement.
            val displacement = FloatArray(pos.size) { pos[it]-original[it] }
            sumNeighbors(displacement)
            for (i in pos.indices) {
                if (i % 3 == 1 && original[i] == floor) continue
                val shift = 0.85f * sums[i] / degree[i/3]
                pos[i] = (pos[i]-shift).coerceIn(original[i]-limit, original[i]+limit)
            }
            pos
        }
        val normal = FloatArray(pos.size)
        val triangles = IntArray(quads.size / 4 * 6)
        // A common area-weighted normal on each quad avoids a diagonal lighting seam.
        for (k in quads.indices step 4) {
            val a = quads[k]; val b = quads[k+1]; val c = quads[k+2]; val d = quads[k+3]
            for (axis in 0..2) {
                val u = (axis+1)%3; val v = (axis+2)%3
                val cross = (pos[3*c+u]-pos[3*a+u])*(pos[3*d+v]-pos[3*b+v]) -
                    (pos[3*c+v]-pos[3*a+v])*(pos[3*d+u]-pos[3*b+u])
                for (j in k..k+3) normal[3*quads[j]+axis] += cross
            }
        }
        // Filter the highlight across short staircase edges without moving the silhouette.
        sumNeighbors(normal)
        for (i in normal.indices) normal[i] = 0.4f*normal[i] + 0.6f*sums[i]/degree[i/3]
        // Split each flowing patch along the chord with the smaller change in tangent
        // plane. A fixed diagonal can turn a gentle twist into a repeated sharp crease.
        fun bend(a: Int, b: Int): Float {
            var dot = 0f
            for (d in 0..2) {
                dot += (pos[3*a+d]-pos[3*b+d]) * (normal[3*a+d]-normal[3*b+d])
            }
            return abs(dot)
        }
        cursor = 0
        for (k in quads.indices step 4) {
            val a = quads[k]; val b = quads[k+1]; val c = quads[k+2]; val d = quads[k+3]
            val flip = flow && bend(b, d) < bend(a, c)
            triangles[cursor++] = a
            triangles[cursor++] = b
            triangles[cursor++] = if (flip) d else c
            triangles[cursor++] = if (flip) b else a
            triangles[cursor++] = c
            triangles[cursor++] = d
        }
        val low = FloatArray(3) { 1f }
        val high = FloatArray(3) { -1f }
        val uv = FloatArray(count*2)
        val ao = FloatArray(count*2)
        val tangent = FloatArray(count*4)
        val color = ByteArray(count*4) { -1 }
        for (i in 0 until count) {
            val j = 3*i
            val length = sqrt(normal[j]*normal[j]+normal[j+1]*normal[j+1]+normal[j+2]*normal[j+2])
            var cavity = 0f
            for (d in 0..2) {
                val t = j+d
                normal[t] /= length.coerceAtLeast(1e-12f)
                cavity += (pos[t]-original[t]) * normal[t] * n
                low[d] = minOf(low[d], pos[t])
                high[d] = maxOf(high[d], pos[t])
            }
            val shade = 1f - 0.65f * cavity.coerceIn(0f, 0.55f)
            ao[i*2] = shade
            for (d in 0..2) color[4*i+d] = (shade*255).toInt().toByte()
            uv[i*2] = pos[j] + 0.5f + 0.35f*pos[j+2]
            uv[i*2+1] = pos[j+1] + 0.5f + 0.2f*pos[j+2]
            val axis = if (abs(normal[j+1]) < 0.95f) 1 else 2
            val len = sqrt((1f-normal[j+axis]*normal[j+axis]).coerceAtLeast(1e-6f))
            tangent[i*4+(axis+1)%3] = normal[j+(axis+2)%3]/len
            tangent[i*4+(axis+2)%3] = -normal[j+(axis+1)%3]/len
            tangent[i*4+3] = 1f
        }
        return VoxelMesh(pos, normal, uv, triangles, low, high, ao, tangent, color)
    }
}
