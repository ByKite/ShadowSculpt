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
 * Six-direction Greedy Meshing algorithm for 3D voxel grids with optional exact conformal
 * T-junction resolution.
 *
 * Merges coplanar adjacent exposed voxel faces of identical outward orientation into maximal
 * rectangles, then optionally splits perimeter edges at shared boundary vertices so every
 * half-edge has an exact opposing twin (watertight, T-junction-free 2-manifold STL ready)
 * while retaining high triangle compression and strict outward CCW winding.
 */
object GreedyMesher {

    fun buildMesh(
        volume: VoxelVolume,
        extent: Float = 1.0f,
        conformal: Boolean = true
    ): VoxelMesh {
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

        // Pass 1: Collect maximal Greedy quads in packed IntArray (7 ints per quad)
        val quadBuf = IntArrayBuilder(4096)
        val strideV = n + 1
        val usedVerts = if (conformal) BooleanArray(strideV * strideV * strideV) else null

        fun markCorner(d: Int, plane: Int, u: Int, v: Int, cu: Int, cv: Int) {
            if (usedVerts == null) return
            coord[d] = plane
            coord[u] = cu
            coord[v] = cv
            usedVerts[(coord[1] * strideV + coord[2]) * strideV + coord[0]] = true
        }

        fun isUsed(d: Int, plane: Int, u: Int, v: Int, cu: Int, cv: Int): Boolean {
            if (usedVerts == null) return false
            coord[d] = plane
            coord[u] = cu
            coord[v] = cv
            return usedVerts[(coord[1] * strideV + coord[2]) * strideV + coord[0]]
        }

        // Cyclic axis triples (d, u, v) always satisfy e_u x e_v = +e_d
        for (d in 0 until 3) {
            val u = (d + 1) % 3
            val v = (d + 2) % 3

            for (slice in -1 until n) {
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

                        for (dj in 0 until h) {
                            val rowBase = (j + dj) * n
                            for (di in 0 until w) {
                                mask[rowBase + i + di] = 0
                            }
                        }

                        quadBuf.add7(d, plane, side, i, j, w, h)
                        if (conformal) {
                            markCorner(d, plane, u, v, i, j)
                            markCorner(d, plane, u, v, i + w, j)
                            markCorner(d, plane, u, v, i + w, j + h)
                            markCorner(d, plane, u, v, i, j + h)
                        }
                        i += w
                    }
                }
            }
        }

        val quadInts = quadBuf.toArray()
        val quadCount = quadInts.size / 7
        if (quadCount == 0) return VoxelMesh.empty()

        val perimU = IntArray(4 * n + 8)
        val perimV = IntArray(4 * n + 8)

        fun emitVertex(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float, uTex: Float, vTex: Float): Int {
            val idx = posList.size / 3
            posList.add(px, py, pz)
            normList.add(nx, ny, nz)
            uvList.add(uTex, vTex)
            minX = min(minX, px); minY = min(minY, py); minZ = min(minZ, pz)
            maxX = max(maxX, px); maxY = max(maxY, py); maxZ = max(maxZ, pz)
            return idx
        }

        fun emitGridVertex(
            d: Int,
            plane: Int,
            u: Int,
            v: Int,
            cu: Int,
            cv: Int,
            originU: Int,
            originV: Int,
            nx: Float,
            ny: Float,
            nz: Float
        ): Int {
            coord[d] = plane
            coord[u] = cu
            coord[v] = cv
            val px = coord[0] * scale - halfExtent
            val py = coord[1] * scale - halfExtent
            val pz = coord[2] * scale - halfExtent
            return emitVertex(px, py, pz, nx, ny, nz, (cu - originU).toFloat() / n, (cv - originV).toFloat() / n)
        }

        // Pass 2: Emit triangles, splitting perimeter edges at any shared boundary vertex when conformal=true
        for (q in 0 until quadCount) {
            val off = q * 7
            val d = quadInts[off]
            val plane = quadInts[off + 1]
            val side = quadInts[off + 2]
            val i = quadInts[off + 3]
            val j = quadInts[off + 4]
            val w = quadInts[off + 5]
            val h = quadInts[off + 6]

            val u = (d + 1) % 3
            val v = (d + 2) % 3
            val nx = (if (d == 0) 1f else 0f) * side
            val ny = (if (d == 1) 1f else 0f) * side
            val nz = (if (d == 2) 1f else 0f) * side

            var pCount = 0

            // Corner 0: (i, j) + bottom interior T-junction vertices
            val idxC0 = pCount
            perimU[pCount] = i; perimV[pCount] = j; pCount++
            if (conformal) {
                for (k in 1 until w) {
                    if (isUsed(d, plane, u, v, i + k, j)) {
                        perimU[pCount] = i + k; perimV[pCount] = j; pCount++
                    }
                }
            }
            // Corner 1: (i + w, j) + right interior T-junction vertices
            val idxC1 = pCount
            perimU[pCount] = i + w; perimV[pCount] = j; pCount++
            if (conformal) {
                for (k in 1 until h) {
                    if (isUsed(d, plane, u, v, i + w, j + k)) {
                        perimU[pCount] = i + w; perimV[pCount] = j + k; pCount++
                    }
                }
            }
            // Corner 2: (i + w, j + h) + top interior T-junction vertices
            val idxC2 = pCount
            perimU[pCount] = i + w; perimV[pCount] = j + h; pCount++
            if (conformal) {
                for (k in (w - 1) downTo 1) {
                    if (isUsed(d, plane, u, v, i + k, j + h)) {
                        perimU[pCount] = i + k; perimV[pCount] = j + h; pCount++
                    }
                }
            }
            // Corner 3: (i, j + h) + left interior T-junction vertices
            val idxC3 = pCount
            perimU[pCount] = i; perimV[pCount] = j + h; pCount++
            if (conformal) {
                for (k in (h - 1) downTo 1) {
                    if (isUsed(d, plane, u, v, i, j + k)) {
                        perimU[pCount] = i; perimV[pCount] = j + k; pCount++
                    }
                }
            }

            val baseVert = posList.size / 3
            for (p in 0 until pCount) {
                emitGridVertex(d, plane, u, v, perimU[p], perimV[p], i, j, nx, ny, nz)
            }

            fun emitTri(v0: Int, v1: Int, v2: Int) {
                if (side > 0) {
                    idxList.add(v0, v1, v2)
                } else {
                    idxList.add(v0, v2, v1)
                }
            }

            if (pCount == 4) {
                // Fast unsplit rectangle (2 triangles)
                emitTri(baseVert, baseVert + 1, baseVert + 2)
                emitTri(baseVert, baseVert + 2, baseVert + 3)
            } else {
                // Exact minimal (pCount - 2) triangulation without interior vertices:
                // split rectangle along diagonal C0 -> C2 into strictly convex Lower-Right and Upper-Left sub-polygons.
                val bSegs = idxC1 - idxC0
                val rSegs = idxC2 - idxC1
                val tSegs = idxC3 - idxC2
                val lSegs = pCount - idxC3

                val vC0 = baseVert + idxC0
                val vC2 = baseVert + idxC2

                // Lower-Right: fan B[0..b-1] to C2, then fan Right edges to B[b-1] (strictly left of Right edge)
                for (k in 0 until (bSegs - 1)) {
                    emitTri(vC2, baseVert + idxC0 + k, baseVert + idxC0 + k + 1)
                }
                val pivotB = baseVert + idxC1 - 1
                for (k in 0 until rSegs) {
                    emitTri(pivotB, baseVert + idxC1 + k, baseVert + idxC1 + k + 1)
                }

                // Upper-Left: fan T[0..t-1] to C0, then fan Left edges to T[t-1] (strictly right of Left edge)
                for (k in 0 until (tSegs - 1)) {
                    emitTri(vC0, baseVert + idxC2 + k, baseVert + idxC2 + k + 1)
                }
                val pivotT = baseVert + idxC3 - 1
                for (k in 0 until lSegs) {
                    val aVert = baseVert + ((idxC3 + k) % pCount)
                    val bVert = baseVert + ((idxC3 + k + 1) % pCount)
                    emitTri(pivotT, aVert, bVert)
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

        fun add7(a: Int, b: Int, c: Int, d: Int, e: Int, f: Int, g: Int) {
            ensure(7)
            buf[size++] = a
            buf[size++] = b
            buf[size++] = c
            buf[size++] = d
            buf[size++] = e
            buf[size++] = f
            buf[size++] = g
        }

        fun toArray(): IntArray = buf.copyOf(size)
    }
}
