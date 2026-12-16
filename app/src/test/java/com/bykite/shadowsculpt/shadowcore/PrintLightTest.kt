package com.bykite.shadowsculpt.shadowcore

import org.junit.Assert.assertEquals
import org.junit.Test

class PrintLightTest {
    @Test
    fun nearestQualifyingLampTracksPhysicalSize() {
        val cube = VoxelVolume(8, BooleanArray(8*8*8) { true })
        val mesh = GreedyMesher.buildMesh(cube)
        val square = cube.projectA()
        fun lamp(mm: Int) = PrintLight.recommend(PrintLight.distances.map { cm ->
            PrintLight.measureBoth(mesh, square, square, mm, cm)
        }).cm
        assertEquals(50, lamp(40))
        assertEquals(200, lamp(160))
    }

    @Test
    fun fallbackProtectsTheWeakerShadowAndBreaksTiesByDistance() {
        fun score(iou: Float) = PrintLight.Result(1, byteArrayOf(3), iou)
        val far = PrintLight.Proof(200, score(0.90f), score(0.95f))
        val near = PrintLight.Proof(25, score(0.99f), score(0.87f))
        val middle = PrintLight.Proof(100, score(0.91f), score(0.90f))
        assertEquals(100, PrintLight.recommend(listOf(far, near, middle)).cm)
    }

    @Test
    fun supportUsesTheContactPolygonRatherThanItsBoundingBox() {
        val cube = VoxelVolume(8, BooleanArray(512) { true })
        assertEquals(true, PrintLight.hasFooting(GreedyMesher.buildMesh(cube)))
        // Top-heavy shelf over a triangular foot. Its centroid is within the foot's
        // bounding box but outside the triangle, even with a broad slab above it.
        for (x in 0..7) for (z in 0..7) if (x+z > 5) cube.set(x,0,z,false)
        assertEquals(false, PrintLight.hasFooting(GreedyMesher.buildMesh(cube)))
        assertEquals(false, PrintLight.hasFooting(VoxelMesh.empty()))
    }
}
