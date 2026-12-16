package com.bykite.shadowsculpt.shadowcore

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.roundToLong
import kotlin.math.sqrt

data class StlValidationResult(
    val isValid: Boolean,
    val triangleCount: Int,
    val byteSize: Int,
    val reason: String,
    val openBoundaryEdgeCount: Int = 0,
    val nonManifoldEdgeCount: Int = 0,
    val degenerateTriangleCount: Int = 0,
    val signedVolumeMm3: Double = 0.0,
    val isWatertightManifold: Boolean = false,
    val shellCount: Int = 1,
    val invertedNormalCount: Int = 0,
    val eulerCharacteristic: Int = 2,
    val minZMm: Float = 0f
) {
    val canExport: Boolean get() = isValid && isWatertightManifold && shellCount == 1
}

/**
 * Pure-Kotlin Binary & ASCII STL exporter for 3D printing voxel sculptures.
 *
 * Converts gallery Y-up coordinates `(x, y, z)` into standard 3D-printer Z-up build-plate
 * coordinates `(x * mm, -z * mm, (y - minY) * mm)` (determinant = +1, preserving outward CCW winding)
 * so exported models sit flush on `Z = 0` in Bambu Studio, PrusaSlicer, or Cura.
 */
object StlExporter {

    private const val HEADER_BYTES = 80
    private const val BYTES_PER_TRIANGLE = 50

    private fun faceNormal(p: FloatArray, a: Int, b: Int, c: Int, out: FloatArray) {
        var squared = 0f
        for (d in 0..2) {
            val u = (d+1)%3
            val v = (d+2)%3
            out[d] = (p[3*b+u]-p[3*a+u])*(p[3*c+v]-p[3*a+v]) -
                (p[3*b+v]-p[3*a+v])*(p[3*c+u]-p[3*a+u])
            squared += out[d]*out[d]
        }
        val length = sqrt(squared).coerceAtLeast(1e-12f)
        for (d in 0..2) out[d] /= length
    }

    fun toBinaryStl(
        mesh: VoxelMesh,
        physicalSizeMm: Float = 80f,
        headerLabel: String = "ShadowSculpt v1.0 | ByKite | Units:mm"
    ): ByteArray {
        val triCount = mesh.triangleCount
        val totalBytes = HEADER_BYTES + 4 + triCount * BYTES_PER_TRIANGLE
        val buffer = ByteBuffer.allocate(totalBytes).order(ByteOrder.LITTLE_ENDIAN)

        // 80-byte ASCII header (never starting with "solid " to avoid binary/ASCII parser confusion)
        val safeHeader = headerLabel.replace("solid", "model", ignoreCase = true)
            .toByteArray(Charsets.US_ASCII)
        val header = ByteArray(HEADER_BYTES) { 0x20 }
        val copyLen = minOf(safeHeader.size, HEADER_BYTES)
        System.arraycopy(safeHeader, 0, header, 0, copyLen)
        buffer.put(header)

        buffer.putInt(triCount)

        val minY = if (mesh.isEmpty) 0f else mesh.minBounds[1]
        val pos = mesh.positions
        val norm = FloatArray(3)
        val idx = mesh.indices

        for (t in 0 until triCount) {
            val i0 = idx[t * 3]
            val i1 = idx[t * 3 + 1]
            val i2 = idx[t * 3 + 2]

            // Rotate Y-up -> Z-up: (x, y, z) -> (x, -z, y)
            faceNormal(pos, i0, i1, i2, norm)
            val nx = norm[0]
            val ny = -norm[2]
            val nz = norm[1]
            buffer.putFloat(nx)
            buffer.putFloat(ny)
            buffer.putFloat(nz)

            putPrinterVertex(buffer, pos, i0, minY, physicalSizeMm)
            putPrinterVertex(buffer, pos, i1, minY, physicalSizeMm)
            putPrinterVertex(buffer, pos, i2, minY, physicalSizeMm)

            buffer.putShort(0) // attribute byte count
        }

        return buffer.array()
    }

    fun toAsciiStl(
        mesh: VoxelMesh,
        physicalSizeMm: Float = 80f,
        solidName: String = "shadowsculpt"
    ): String {
        val safeName = solidName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "shadowsculpt" }
        val minY = if (mesh.isEmpty) 0f else mesh.minBounds[1]
        val pos = mesh.positions
        val norm = FloatArray(3)
        val idx = mesh.indices
        val triCount = mesh.triangleCount

        return buildString(triCount * 160 + 64) {
            append("solid ").append(safeName).append('\n')
            for (t in 0 until triCount) {
                val i0 = idx[t * 3]
                val i1 = idx[t * 3 + 1]
                val i2 = idx[t * 3 + 2]

                faceNormal(pos, i0, i1, i2, norm)
                val nx = norm[0]
                val ny = -norm[2]
                val nz = norm[1]

                append(String.format(Locale.US, "  facet normal %.6f %.6f %.6f\n", nx, ny, nz))
                append("    outer loop\n")
                appendPrinterVertex(this, pos, i0, minY, physicalSizeMm)
                appendPrinterVertex(this, pos, i1, minY, physicalSizeMm)
                appendPrinterVertex(this, pos, i2, minY, physicalSizeMm)
                append("    endloop\n")
                append("  endfacet\n")
            }
            append("endsolid ").append(safeName).append('\n')
        }
    }

    fun validateBinaryStl(bytes: ByteArray): StlValidationResult {
        if (bytes.size < HEADER_BYTES + 4) {
            return StlValidationResult(false, 0, bytes.size, "File shorter than 84-byte STL header")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(HEADER_BYTES)
        val triCount = buf.int
        if (triCount <= 0) {
            return StlValidationResult(false, triCount, bytes.size, "Empty or invalid mesh ($triCount triangles)")
        }
        val expectedBytes = HEADER_BYTES + 4L + triCount.toLong() * BYTES_PER_TRIANGLE
        if (bytes.size.toLong() != expectedBytes) {
            return StlValidationResult(
                false,
                triCount,
                bytes.size,
                "Byte size mismatch: got ${bytes.size}, expected $expectedBytes"
            )
        }

        data class QuantizedVertex(val x: Long, val y: Long, val z: Long)

        val vertexIds = HashMap<QuantizedVertex, Int>(triCount)
        class Edge(val first: Int, var forward: Int = 0, var backward: Int = 0)
        val edges = HashMap<Long, Edge>(triCount * 2)
        // Each edge owns a circular list of incident half-edges (normally just a twin pair).
        val next = IntArray(triCount * 3) { it }
        val tetra = DoubleArray(triCount)
        var minZ = Float.POSITIVE_INFINITY
        val reversed = BooleanArray(triCount)
        var degenerateCount = 0
        var signedVol6 = 0.0

        fun vertId(x: Float, y: Float, z: Float): Int {
            val q = QuantizedVertex(
                (x.toDouble() * 1000.0).roundToLong(),
                (y.toDouble() * 1000.0).roundToLong(),
                (z.toDouble() * 1000.0).roundToLong()
            )
            return vertexIds.getOrPut(q) { vertexIds.size }
        }

        fun recordHalfEdge(a: Int, b: Int, half: Int) {
            val key = (minOf(a, b).toLong() shl 32) or maxOf(a, b).toLong()
            val edge = edges.getOrPut(key) { Edge(half) }
            if (a < b) edge.forward++ else edge.backward++
            next[half] = next[edge.first]
            next[edge.first] = half
        }

        for (t in 0 until triCount) {
            val nx = buf.float; val ny = buf.float; val nz = buf.float
            val x0 = buf.float; val y0 = buf.float; val z0 = buf.float
            val x1 = buf.float; val y1 = buf.float; val z1 = buf.float
            val x2 = buf.float; val y2 = buf.float; val z2 = buf.float
            buf.short // attribute

            if (!nx.isFinite() || !ny.isFinite() || !nz.isFinite() ||
                !x0.isFinite() || !y0.isFinite() || !z0.isFinite() ||
                !x1.isFinite() || !y1.isFinite() || !z1.isFinite() ||
                !x2.isFinite() || !y2.isFinite() || !z2.isFinite()
            ) {
                return StlValidationResult(false, triCount, bytes.size, "Non-finite float at triangle $t")
            }

            val e1x = (x1 - x0).toDouble(); val e1y = (y1 - y0).toDouble(); val e1z = (z1 - z0).toDouble()
            val e2x = (x2 - x0).toDouble(); val e2y = (y2 - y0).toDouble(); val e2z = (z2 - z0).toDouble()
            val cx = e1y * e2z - e1z * e2y
            val cy = e1z * e2x - e1x * e2z
            val cz = e1x * e2y - e1y * e2x
            val area2 = sqrt(cx * cx + cy * cy + cz * cz)
            minZ = minOf(minZ, minOf(z0, z1, z2))
            reversed[t] = area2 >= 1e-7 && nx * cx + ny * cy + nz * cz <= 0.0

            // 6 * signed tetrahedron volume relative to origin
            val v1x2x = y1.toDouble() * z2.toDouble() - z1.toDouble() * y2.toDouble()
            val v1x2y = z1.toDouble() * x2.toDouble() - x1.toDouble() * z2.toDouble()
            val v1x2z = x1.toDouble() * y2.toDouble() - y1.toDouble() * x2.toDouble()
            tetra[t] = x0.toDouble() * v1x2x + y0.toDouble() * v1x2y + z0.toDouble() * v1x2z

            signedVol6 += tetra[t]
            val id0 = vertId(x0, y0, z0)
            val id1 = vertId(x1, y1, z1)
            val id2 = vertId(x2, y2, z2)
            if (area2 < 1e-7 || id0 == id1 || id1 == id2 || id2 == id0) {
                degenerateCount++
            } else {
                recordHalfEdge(id0, id1, t * 3)
                recordHalfEdge(id1, id2, t * 3 + 1)
                recordHalfEdge(id2, id0, t * 3 + 2)
            }
        }

        var openBoundaryEdges = 0
        var nonManifoldEdges = 0
        for (edge in edges.values) {
            val fwd = edge.forward
            val bwd = edge.backward
            if (fwd == 1 && bwd == 1) continue
            if (fwd + bwd > 2) {
                nonManifoldEdges++
            } else {
                openBoundaryEdges++
            }
        }

        var shells = 0
        val visited = BooleanArray(triCount)
        val queue = IntArray(triCount)
        var inverted = 0
        for (start in 0 until triCount) {
            if (visited[start]) continue
            shells++
            visited[start] = true
            queue[0] = start
            var head = 0
            var tail = 1
            var volume6 = 0.0
            var wrongNormals = 0
            while (head < tail) {
                val t = queue[head++]
                volume6 += tetra[t]
                if (reversed[t]) wrongNormals++
                for (k in 0..2) {
                    val neighbor = next[t * 3 + k] / 3
                    if (visited[neighbor]) continue
                    visited[neighbor] = true
                    queue[tail++] = neighbor
                }
            }
            inverted += if (volume6 < 0.0 && openBoundaryEdges == 0) tail else wrongNormals
        }
        val signedVolumeMm3 = signedVol6 / 6.0
        val watertight = openBoundaryEdges == 0 &&
            nonManifoldEdges == 0 &&
            degenerateCount == 0 && inverted == 0 &&
            signedVolumeMm3 > 0.0

        val reason = if (watertight) {
            String.format(
                Locale.US,
                "Watertight 2-manifold Binary STL (%d tris, 0 open/non-manifold edges, %.1f mm^3)",
                triCount,
                signedVolumeMm3
            )
        } else {
            String.format(
                Locale.US,
                "Topology defect: open=%d nonManifold=%d degen=%d inverted=$inverted vol=%.1f mm^3",
                openBoundaryEdges,
                nonManifoldEdges,
                degenerateCount,
                signedVolumeMm3
            )
        }

        return StlValidationResult(
            isValid = watertight,
            triangleCount = triCount,
            byteSize = bytes.size,
            reason = reason,
            openBoundaryEdgeCount = openBoundaryEdges,
            nonManifoldEdgeCount = nonManifoldEdges,
            degenerateTriangleCount = degenerateCount,
            signedVolumeMm3 = signedVolumeMm3,
            shellCount = shells,
            invertedNormalCount = inverted,
            eulerCharacteristic = vertexIds.size - edges.size + triCount,
            minZMm = minZ,
            isWatertightManifold = watertight
        )
    }

    private fun putPrinterVertex(
        buffer: ByteBuffer,
        pos: FloatArray,
        vertexIndex: Int,
        minY: Float,
        scaleMm: Float
    ) {
        val x = pos[vertexIndex * 3] * scaleMm
        val y = -pos[vertexIndex * 3 + 2] * scaleMm
        val z = (pos[vertexIndex * 3 + 1] - minY) * scaleMm
        buffer.putFloat(x)
        buffer.putFloat(y)
        buffer.putFloat(z)
    }

    private fun appendPrinterVertex(
        sb: StringBuilder,
        pos: FloatArray,
        vertexIndex: Int,
        minY: Float,
        scaleMm: Float
    ) {
        val x = pos[vertexIndex * 3] * scaleMm
        val y = -pos[vertexIndex * 3 + 2] * scaleMm
        val z = (pos[vertexIndex * 3 + 1] - minY) * scaleMm
        sb.append(String.format(Locale.US, "      vertex %.6f %.6f %.6f\n", x, y, z))
    }
}
