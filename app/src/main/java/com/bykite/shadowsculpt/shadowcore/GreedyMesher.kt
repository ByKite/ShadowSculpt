package com.bykite.shadowsculpt.shadowcore

import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin triangle mesh produced by [GreedyMesher].
 *
 * - [positions]: 3 floats per vertex `(x, y, z)` in local normalized space `[-extent/2, +extent/2]`
 * - [normals]: 3 floats per vertex `(nx, ny, nz)`, strictly unit outward normals
 * - [uvs]: 2 floats per vertex `(u, v)`
 * - [indices]: 3 ints per triangle, CCW outward winding
 */
class VoxelMesh(
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray,
    val indices: IntArray,
    val minBounds: FloatArray,
    val maxBounds: FloatArray
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = indices.size / 3
    val isEmpty: Boolean get() = indices.isEmpty()

    companion object {
        fun empty(): VoxelMesh = VoxelMesh(
            positions = FloatArray(0),
            normals = FloatArray(0),
            uvs = FloatArray(0),
            indices = IntArray(0),
            minBounds = floatArrayOf(0f, 0f, 0f),
            maxBounds = floatArrayOf(0f, 0f, 0f)
        )
    }
}

/**
 * Six-direction Greedy Meshing algorithm for 3D voxel grids.
 *
 * Merges coplanar adjacent exposed voxel faces of identical outward orientation into maximal
 * rectangles, typically reducing triangle count by 70%-90% while preserving exact watertight
 * silhouette geometry and strict outward CCW triangle winding.
 */
object GreedyMesher {

    fun buildMesh(volume: VoxelVolume, extent: Float = 1.0f): VoxelMesh {
        val n = volume.size
        if (volume.isEmpty()) return VoxelMesh.empty()

        val posList = FloatArrayBuilder(4096)
        val normList = FloatArrayBuilder(4096)
        val uvList = FloatArrayBuilder(2048)
        val idxList = IntArrayBuilder(6144)

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        val mask = IntArray(n * n)
        val coord = IntArray(3)
        val scale = extent / n.toFloat()
        val halfExtent = extent * 0.5f

        // Cyclic axis triples (d, u, v) always satisfy e_u x e_v = +e_d
        for (d in 0 until 3) {
            val u = (d + 1) % 3
            val v = (d + 2) % 3

            val nxBase = if (d == 0) 1f else 0f
            val nyBase = if (d == 1) 1f else 0f
            val nzBase = if (d == 2) 1f else 0f

            for (slice in -1 until n) {
                // Build 2D signed face mask at boundary `plane = slice + 1`
                var maskIdx = 0
                for (j in 0 until n) {
                    for (i in 0 until n) {
                        coord[u] = i
                        coord[v] = j

                        coord[d] = slice
                        val backFilled = if (slice >= 0) volume.get(coord[0], coord[1], coord[2]) else false

                        coord[d] = slice + 1
                        val frontFilled = if (slice + 1 < n) volume.get(coord[0], coord[1], coord[2]) else false

                        mask[maskIdx++] = when {
                            backFilled && !frontFilled -> 1   // outward +e_d
                            !backFilled && frontFilled -> -1  // outward -e_d
                            else -> 0
                        }
                    }
                }

                // Greedily merge maximal rectangles of identical face sign
                val plane = slice + 1
                for (j in 0 until n) {
                    var i = 0
                    while (i < n) {
                        val side = mask[j * n + i]
                        if (side == 0) {
                            i++
                            continue
                        }

                        var w = 1
                        while (i + w < n && mask[j * n + i + w] == side) {
                            w++
                        }

                        var h = 1
                        outer@ while (j + h < n) {
                            val rowBase = (j + h) * n
                            for (k in 0 until w) {
                                if (mask[rowBase + i + k] != side) break@outer
                            }
                            h++
                        }

                        // Clear merged rectangle in mask
                        for (dj in 0 until h) {
                            val rowBase = (j + dj) * n
                            for (di in 0 until w) {
                                mask[rowBase + i + di] = 0
                            }
                        }

                        val baseVert = posList.size / 3
                        val nx = nxBase * side
                        val ny = nyBase * side
                        val nz = nzBase * side

                        // Emit 4 quad corners: p0=(i,j), p1=(i+w,j), p2=(i+w,j+h), p3=(i,j+h)
                        val cornersU = intArrayOf(i, i + w, i + w, i)
                        val cornersV = intArrayOf(j, j, j + h, j + h)
                        val uvU = floatArrayOf(0f, w.toFloat() / n, w.toFloat() / n, 0f)
                        val uvV = floatArrayOf(0f, 0f, h.toFloat() / n, h.toFloat() / n)

                        for (c in 0 until 4) {
                            coord[d] = plane
                            coord[u] = cornersU[c]
                            coord[v] = cornersV[c]
                            val px = coord[0] * scale - halfExtent
                            val py = coord[1] * scale - halfExtent
                            val pz = coord[2] * scale - halfExtent

                            posList.add(px, py, pz)
                            normList.add(nx, ny, nz)
                            uvList.add(uvU[c], uvV[c])

                            minX = min(minX, px)
                            minY = min(minY, py)
                            minZ = min(minZ, pz)
                            maxX = max(maxX, px)
                            maxY = max(maxY, py)
                            maxZ = max(maxZ, pz)
                        }

                        if (side > 0) {
                            // (p1 - p0) x (p2 - p0) = +w*h*(e_u x e_v) = +w*h*e_d
                            idxList.add(baseVert, baseVert + 1, baseVert + 2)
                            idxList.add(baseVert, baseVert + 2, baseVert + 3)
                        } else {
                            // Reversed winding for -e_d outward normal
                            idxList.add(baseVert, baseVert + 2, baseVert + 1)
                            idxList.add(baseVert, baseVert + 3, baseVert + 2)
                        }

                        i += w
                    }
                }
            }
        }

        if (idxList.size == 0) return VoxelMesh.empty()

        return VoxelMesh(
            positions = posList.toArray(),
            normals = normList.toArray(),
            uvs = uvList.toArray(),
            indices = idxList.toArray(),
            minBounds = floatArrayOf(minX, minY, minZ),
            maxBounds = floatArrayOf(maxX, maxY, maxZ)
        )
    }

    private class FloatArrayBuilder(initialCapacity: Int) {
        private var buf = FloatArray(initialCapacity)
        var size = 0
            private set

        private fun ensure(extra: Int) {
            if (size + extra > buf.size) {
                buf = buf.copyOf(max(buf.size * 2, size + extra))
            }
        }

        fun add(a: Float, b: Float) {
            ensure(2)
            buf[size++] = a
            buf[size++] = b
        }

        fun add(a: Float, b: Float, c: Float) {
            ensure(3)
            buf[size++] = a
            buf[size++] = b
            buf[size++] = c
        }

        fun toArray(): FloatArray = buf.copyOf(size)
    }

    private class IntArrayBuilder(initialCapacity: Int) {
        private var buf = IntArray(initialCapacity)
        var size = 0
            private set

        private fun ensure(extra: Int) {
            if (size + extra > buf.size) {
                buf = buf.copyOf(max(buf.size * 2, size + extra))
            }
        }

        fun add(a: Int, b: Int, c: Int) {
            ensure(3)
            buf[size++] = a
            buf[size++] = b
            buf[size++] = c
        }

        fun toArray(): IntArray = buf.copyOf(size)
    }
}
