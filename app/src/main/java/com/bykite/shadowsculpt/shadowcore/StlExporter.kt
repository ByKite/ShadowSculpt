package com.bykite.shadowsculpt.shadowcore

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

data class StlValidationResult(
    val isValid: Boolean,
    val triangleCount: Int,
    val byteSize: Int,
    val reason: String
)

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
        val norm = mesh.normals
        val idx = mesh.indices

        for (t in 0 until triCount) {
            val i0 = idx[t * 3]
            val i1 = idx[t * 3 + 1]
            val i2 = idx[t * 3 + 2]

            // Rotate Y-up -> Z-up: (x, y, z) -> (x, -z, y)
            val nx = norm[i0 * 3]
            val ny = -norm[i0 * 3 + 2]
            val nz = norm[i0 * 3 + 1]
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
        val norm = mesh.normals
        val idx = mesh.indices
        val triCount = mesh.triangleCount

        return buildString(triCount * 160 + 64) {
            append("solid ").append(safeName).append('\n')
            for (t in 0 until triCount) {
                val i0 = idx[t * 3]
                val i1 = idx[t * 3 + 1]
                val i2 = idx[t * 3 + 2]

                val nx = norm[i0 * 3]
                val ny = -norm[i0 * 3 + 2]
                val nz = norm[i0 * 3 + 1]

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
        val expectedBytes = HEADER_BYTES + 4 + triCount * BYTES_PER_TRIANGLE
        if (bytes.size != expectedBytes) {
            return StlValidationResult(
                false,
                triCount,
                bytes.size,
                "Byte size mismatch: got ${bytes.size}, expected $expectedBytes"
            )
        }
        for (t in 0 until triCount) {
            for (f in 0 until 12) {
                val v = buf.float
                if (!v.isFinite()) {
                    return StlValidationResult(false, triCount, bytes.size, "Non-finite float at triangle $t")
                }
            }
            buf.short // attribute
        }
        return StlValidationResult(true, triCount, bytes.size, "Valid Binary STL ($triCount triangles)")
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
