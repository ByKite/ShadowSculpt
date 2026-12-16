package com.bykite.shadowsculpt.shadowcore

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceV2Test {
    @Test
    fun flowingBirdReducesSharpCreasesAtTheSameResolution() {
        val bp = PresetCatalog.levels.first().blueprint
        val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, followRibbon = true)
        val mesh = PolishedSurface.build(solved, flow = true)
        assertEquals(solved.volume.countExposedFaces()*8, mesh.triangleCount)
        assertTrue(PrintLight.measure(mesh, bp.faceA, false, 80, 200).iou > 0.92f)
        assertTrue(PrintLight.measure(mesh, bp.faceB, true, 80, 200).iou > 0.92f)

        // Compare actual facet normals in the print file, independent of shading normals.
        val stl = ByteBuffer.wrap(StlExporter.toBinaryStl(mesh)).order(ByteOrder.LITTLE_ENDIAN)
        val edges = HashMap<Pair<Int, Int>, Int>()
        var total = 0.0
        var sharp = 0.0
        for (t in 0 until mesh.triangleCount) {
            val normal = 84 + 50*t
            for (j in 0..2) {
                val a = mesh.indices[t*3+j]
                val b = mesh.indices[t*3+(j+1)%3]
                val other = edges.remove(b to a)
                if (other == null) {
                    edges[a to b] = normal
                    continue
                }
                var dot = 0f
                var squared = 0f
                for (d in 0..2) {
                    dot += stl.getFloat(normal+4*d)*stl.getFloat(other+4*d)
                    val e = mesh.positions[a*3+d]-mesh.positions[b*3+d]
                    squared += e*e
                }
                val length = sqrt(squared)
                total += length
                if (dot <= 0.7071068f) sharp += length
            }
        }
        assertTrue(edges.isEmpty())
        // The V1.5 reference measured 2.49% at 45 degrees or more.
        assertTrue("sharp fraction ${sharp/total}", sharp/total < 0.022)
    }
}
