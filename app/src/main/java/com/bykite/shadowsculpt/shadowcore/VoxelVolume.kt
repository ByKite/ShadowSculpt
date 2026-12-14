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

    /**
     * Checks whether the 2x2x2 voxel neighborhood around integer corner `(vx, vy, vz)` in `0..size`
     * forms a locally valid 2-manifold surface (both occupied and empty subsets are 6-connected in
     * the 2x2x2 cell, ruling out all 4-face diagonal pinch edges and 2-cone pinch vertices).
     */
    fun isCornerManifold(vx: Int, vy: Int, vz: Int): Boolean {
        var mask = 0
        for (oy in 0..1) {
            val y = vy + oy - 1
            for (oz in 0..1) {
                val z = vz + oz - 1
                for (ox in 0..1) {
                    val x = vx + ox - 1
                    if (get(x, y, z)) {
                        mask = mask or (1 shl ((oy shl 2) or (oz shl 1) or ox))
                    }
                }
            }
        }
        return MANIFOLD_VERTEX_LUT[mask]
    }

    /**
     * Counts non-manifold axial diagonal pinch edges (2x2 axial cross-sections in checkerboard
     * pattern where 4 exposed voxel faces share a single edge).
     */
    fun countNonManifoldEdges(): Int {
        var count = 0
        // Edges parallel to X (2x2 cross-section in YZ)
        for (x in 0 until size) {
            for (y in 0 until size - 1) {
                for (z in 0 until size - 1) {
                    val a = get(x, y, z)
                    val b = get(x, y + 1, z)
                    val c = get(x, y, z + 1)
                    val d = get(x, y + 1, z + 1)
                    if ((a && d && !b && !c) || (b && c && !a && !d)) count++
                }
            }
        }
        // Edges parallel to Y (2x2 cross-section in XZ)
        for (y in 0 until size) {
            for (x in 0 until size - 1) {
                for (z in 0 until size - 1) {
                    val a = get(x, y, z)
                    val b = get(x + 1, y, z)
                    val c = get(x, y, z + 1)
                    val d = get(x + 1, y, z + 1)
                    if ((a && d && !b && !c) || (b && c && !a && !d)) count++
                }
            }
        }
        // Edges parallel to Z (2x2 cross-section in XY)
        for (z in 0 until size) {
            for (x in 0 until size - 1) {
                for (y in 0 until size - 1) {
                    val a = get(x, y, z)
                    val b = get(x + 1, y, z)
                    val c = get(x, y + 1, z)
                    val d = get(x + 1, y + 1, z)
                    if ((a && d && !b && !c) || (b && c && !a && !d)) count++
                }
            }
        }
        return count
    }

    /**
     * Counts non-manifold grid vertices (2x2x2 corners where the surface fails to be a single disk).
     */
    fun countNonManifoldVertices(): Int {
        var count = 0
        for (vy in 0..size) {
            for (vz in 0..size) {
                for (vx in 0..size) {
                    if (!isCornerManifold(vx, vy, vz)) count++
                }
            }
        }
        return count
    }

    companion object {
        private val dirsX = intArrayOf(-1, 1, 0, 0, 0, 0)
        private val dirsY = intArrayOf(0, 0, -1, 1, 0, 0)
        private val dirsZ = intArrayOf(0, 0, 0, 0, -1, 1)

        /**
         * Exact 256-entry LUT for 2x2x2 voxel corner 2-manifoldness.
         * Bit index = `(oy shl 2) | (oz shl 1) | ox`.
         */
        val MANIFOLD_VERTEX_LUT: BooleanArray = BooleanArray(256) { mask ->
            if (mask == 0 || mask == 0xFF) {
                true
            } else {
                is2x2x2Subset6Connected(mask) && is2x2x2Subset6Connected(mask xor 0xFF)
            }
        }

        private fun is2x2x2Subset6Connected(subsetMask: Int): Boolean {
            if (subsetMask == 0) return true
            val firstBit = Integer.numberOfTrailingZeros(subsetMask)
            var visited = 1 shl firstBit
            var frontier = visited
            while (frontier != 0) {
                var next = 0
                var f = frontier
                while (f != 0) {
                    val bit = Integer.numberOfTrailingZeros(f)
                    f = f and (f - 1)
                    val n1 = 1 shl (bit xor 1)
                    val n2 = 1 shl (bit xor 2)
                    val n4 = 1 shl (bit xor 4)
                    if ((subsetMask and n1) != 0 && (visited and n1) == 0) { visited = visited or n1; next = next or n1 }
                    if ((subsetMask and n2) != 0 && (visited and n2) == 0) { visited = visited or n2; next = next or n2 }
                    if ((subsetMask and n4) != 0 && (visited and n4) == 0) { visited = visited or n4; next = next or n4 }
                }
                frontier = next
            }
            return visited == subsetMask
        }

        fun packCoord(x: Int, y: Int, z: Int): Int =
            (x and 0xFF) or ((y and 0xFF) shl 8) or ((z and 0xFF) shl 16)

        fun unpackX(packed: Int): Int = packed and 0xFF
        fun unpackY(packed: Int): Int = (packed ushr 8) and 0xFF
        fun unpackZ(packed: Int): Int = (packed ushr 16) and 0xFF
    }
}
