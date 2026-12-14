package com.bykite.shadowsculpt.shadowcore

/**
 * Compact 3D voxel occupancy volume over `[0, size)^3`.
 *
 * Axes:
 * - X: left -> right (`[0, size)`)
 * - Y: bottom -> top (`[0, size)`)
 * - Z: back -> front (`[0, size)`)
 *
 * Orthogonal projections:
 * - Face A (XY, projected along Z): `(u = x, v = y)`
 * - Face B (ZY, projected along X): `(u = z, v = y)`
 * - Face C (XZ, projected along Y): `(u = x, v = z)`
 */
class VoxelVolume(
    val size: Int = SilhouetteGrid.DEFAULT_GRID_SIZE,
    val data: BooleanArray = BooleanArray(size * size * size)
) {
    init {
        require(size in 4..64) { "Volume size must be in 4..64, got $size" }
        require(data.size == size * size * size) { "Expected ${size * size * size} voxels, got ${data.size}" }
    }

    fun index(x: Int, y: Int, z: Int): Int = (y * size + z) * size + x

    fun get(x: Int, y: Int, z: Int): Boolean {
        if (x !in 0 until size || y !in 0 until size || z !in 0 until size) return false
        return data[index(x, y, z)]
    }

    fun set(x: Int, y: Int, z: Int, occupied: Boolean) {
        if (x !in 0 until size || y !in 0 until size || z !in 0 until size) return
        data[index(x, y, z)] = occupied
    }

    fun copy(): VoxelVolume = VoxelVolume(size, data.copyOf())

    fun voxelCount(): Int {
        var c = 0
        for (b in data) if (b) c++
        return c
    }

    fun isEmpty(): Boolean = voxelCount() == 0

    fun projectA(): SilhouetteGrid {
        val bits = BooleanArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                var hit = false
                for (z in 0 until size) {
                    if (get(x, y, z)) {
                        hit = true
                        break
                    }
                }
                bits[y * size + x] = hit
            }
        }
        return SilhouetteGrid(size, bits)
    }

    fun projectB(): SilhouetteGrid {
        val bits = BooleanArray(size * size)
        for (y in 0 until size) {
            for (z in 0 until size) {
                var hit = false
                for (x in 0 until size) {
                    if (get(x, y, z)) {
                        hit = true
                        break
                    }
                }
                bits[y * size + z] = hit
            }
        }
        return SilhouetteGrid(size, bits)
    }

    fun projectC(): SilhouetteGrid {
        val bits = BooleanArray(size * size)
        for (z in 0 until size) {
            for (x in 0 until size) {
                var hit = false
                for (y in 0 until size) {
                    if (get(x, y, z)) {
                        hit = true
                        break
                    }
                }
                bits[z * size + x] = hit
            }
        }
        return SilhouetteGrid(size, bits)
    }

    /**
     * Returns packed integer coordinates `(x | (y shl 8) | (z shl 16))` of all surface voxels
     * (occupied voxels with at least one empty 6-neighbor).
     */
    fun extractSurfaceVoxels(): IntArray {
        val out = IntArray(voxelCount())
        var count = 0
        for (y in 0 until size) {
            for (z in 0 until size) {
                for (x in 0 until size) {
                    if (!get(x, y, z)) continue
                    val exposed = !get(x - 1, y, z) || !get(x + 1, y, z) ||
                        !get(x, y - 1, z) || !get(x, y + 1, z) ||
                        !get(x, y, z - 1) || !get(x, y, z + 1)
                    if (exposed) {
                        out[count++] = packCoord(x, y, z)
                    }
                }
            }
        }
        return out.copyOf(count)
    }

    /**
     * Counts exposed 6-neighborhood faces (used to measure naive triangle count = exposedFaces * 2).
     */
    fun countExposedFaces(): Int {
        var faces = 0
        for (y in 0 until size) {
            for (z in 0 until size) {
                for (x in 0 until size) {
                    if (!get(x, y, z)) continue
                    if (!get(x - 1, y, z)) faces++
                    if (!get(x + 1, y, z)) faces++
                    if (!get(x, y - 1, z)) faces++
                    if (!get(x, y + 1, z)) faces++
                    if (!get(x, y, z - 1)) faces++
                    if (!get(x, y, z + 1)) faces++
                }
            }
        }
        return faces
    }

    /**
     * Counts voxels that sit above empty space (no voxel in the 3x3 layer immediately below)
     * excluding the lowest occupied layer of the sculpture.
     */
    fun countUnsupportedOverhangs(): Int {
        var minY = size
        for (y in 0 until size) {
            for (z in 0 until size) {
                for (x in 0 until size) {
                    if (get(x, y, z)) {
                        minY = y
                        break
                    }
                }
                if (minY < size) break
            }
            if (minY < size) break
        }
        if (minY >= size) return 0

        var unsupported = 0
        for (y in (minY + 1) until size) {
            for (z in 0 until size) {
                for (x in 0 until size) {
                    if (!get(x, y, z)) continue
                    var supported = false
                    for (dz in -1..1) {
                        for (dx in -1..1) {
                            if (get(x + dx, y - 1, z + dz)) {
                                supported = true
                                break
                            }
                        }
                        if (supported) break
                    }
                    if (!supported) unsupported++
                }
            }
        }
        return unsupported
    }

    /**
     * Labels strict 6-connected (face-adjacent) solid components using iterative BFS.
     * Required for physical 3D-printable single-body verification (rejects edge-only or vertex-only contacts).
     */
    fun labelComponents6(): Pair<Int, IntArray> {
        val total = size * size * size
        val labels = IntArray(total) { -1 }
        val queue = IntArray(total)
        var compCount = 0
        val dirsX = intArrayOf(-1, 1, 0, 0, 0, 0)
        val dirsY = intArrayOf(0, 0, -1, 1, 0, 0)
        val dirsZ = intArrayOf(0, 0, 0, 0, -1, 1)

        for (y in 0 until size) {
            for (z in 0 until size) {
                for (x in 0 until size) {
                    val startIdx = index(x, y, z)
                    if (!data[startIdx] || labels[startIdx] != -1) continue
                    val compId = compCount++
                    var head = 0
                    var tail = 0
                    labels[startIdx] = compId
                    queue[tail++] = packCoord(x, y, z)

                    while (head < tail) {
                        val packed = queue[head++]
                        val cx = unpackX(packed)
                        val cy = unpackY(packed)
                        val cz = unpackZ(packed)
                        for (d in 0 until 6) {
                            val nx = cx + dirsX[d]
                            val ny = cy + dirsY[d]
                            val nz = cz + dirsZ[d]
                            if (nx !in 0 until size || ny !in 0 until size || nz !in 0 until size) continue
                            val nIdx = index(nx, ny, nz)
                            if (data[nIdx] && labels[nIdx] == -1) {
                                labels[nIdx] = compId
                                queue[tail++] = packCoord(nx, ny, nz)
                            }
                        }
                    }
                }
            }
        }
        return compCount to labels
    }

    /**
     * Labels 26-connected components using iterative BFS.
     * Returns `(componentCount, labels)` where `labels[index]` is `-1` for empty or `0 until componentCount`.
     */
    fun labelComponents26(): Pair<Int, IntArray> {
        val total = size * size * size
        val labels = IntArray(total) { -1 }
        val queue = IntArray(total)
        var compCount = 0

        for (y in 0 until size) {
            for (z in 0 until size) {
                for (x in 0 until size) {
                    val startIdx = index(x, y, z)
                    if (!data[startIdx] || labels[startIdx] != -1) continue
                    val compId = compCount++
                    var head = 0
                    var tail = 0
                    labels[startIdx] = compId
                    queue[tail++] = packCoord(x, y, z)

                    while (head < tail) {
                        val packed = queue[head++]
                        val cx = unpackX(packed)
                        val cy = unpackY(packed)
                        val cz = unpackZ(packed)
                        for (dy in -1..1) {
                            val ny = cy + dy
                            if (ny !in 0 until size) continue
                            for (dz in -1..1) {
                                val nz = cz + dz
                                if (nz !in 0 until size) continue
                                for (dx in -1..1) {
                                    if (dx == 0 && dy == 0 && dz == 0) continue
                                    val nx = cx + dx
                                    if (nx !in 0 until size) continue
                                    val nIdx = index(nx, ny, nz)
                                    if (data[nIdx] && labels[nIdx] == -1) {
                                        labels[nIdx] = compId
                                        queue[tail++] = packCoord(nx, ny, nz)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return compCount to labels
    }

    companion object {
        fun packCoord(x: Int, y: Int, z: Int): Int =
            (x and 0xFF) or ((y and 0xFF) shl 8) or ((z and 0xFF) shl 16)

        fun unpackX(packed: Int): Int = packed and 0xFF
        fun unpackY(packed: Int): Int = (packed ushr 8) and 0xFF
        fun unpackZ(packed: Int): Int = (packed ushr 16) and 0xFF
    }
}
