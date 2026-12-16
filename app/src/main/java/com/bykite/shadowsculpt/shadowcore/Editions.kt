package com.bykite.shadowsculpt.shadowcore

import kotlin.math.sqrt

/** Alternatives derived from the same two drawings. Only built on explicit request. */
object Editions {
    const val SIDE = 96

    class Choice internal constructor(
        val solved: SolvedSculpture, val mesh: VoxelMesh, val preview: FloatArray,
        val iouA: Float, val iouB: Float, val bend: Float, val balance: Float
    ) {
        val weakest = minOf(iouA, iouB)
        val hasFooting = PrintLight.hasFooting(mesh)
    }

    fun compare(source: SolvedSculpture, current: VoxelMesh, mm: Int, cm: Int): List<Choice> {
        if (source.targetC != null || source.carvingMode != CarvingMode.SCULPTED ||
            !source.compatibility.isCompatible || source.volume.isEmpty()) return emptyList()
        val choices = mutableListOf<Choice>()
        for (pose in RibbonPose.entries) {
            val model = if (pose == source.pose) source else VisualHullSolver.solve(
                source.targetA, source.targetB, followRibbon = true, pose = pose)
            val m = model.metrics
            if (!m.isPrintableSingleBody || m.exactMatchRatioA < source.metrics.exactMatchRatioA ||
                m.exactMatchRatioB < source.metrics.exactMatchRatioB) continue
            if (choices.any { it.solved.volume.data.contentEquals(model.volume.data) }) continue
            val mesh = if (model === source) current else PolishedSurface.build(model, flow = true)
            if (!StlExporter.validateBinaryStl(StlExporter.toBinaryStl(mesh, mm.toFloat())).canExport) continue
            val preview = FloatArray(SIDE*SIDE)
            PrintLight.raster(mesh, ProjectionWall.WALL_A_AMBER,
                Rotation3.fromYawPitchRollDeg(34f, -19f, 0f), 0f, SIDE, SIDE*0.62f, preview)
            val proof = PrintLight.measureBoth(mesh, model.targetA, model.targetB, mm, cm)
            choices += Choice(model, mesh, preview, proof.a.iou, proof.b.iou, bend(mesh), balance(model.volume))
        }
        return choices
    }

    // Keep the weaker shadow within half a percentage point of the best available option.
    // In that band prefer smooth highlights, a lower centre and more negative space.
    fun recommend(choices: List<Choice>): Choice? {
        // Never recommend losing the default footprint or sacrificing its weaker
        // shadow for a better average. All valid variants remain manually selectable.
        val base = choices.find { it.solved.pose == RibbonPose.RISE }
        val pool = if (base == null) choices else choices.filter {
            it.weakest >= base.weakest && it.iouA+it.iouB >= base.iouA+base.iouB &&
                (it.hasFooting || !base.hasFooting)
        }
        val best = pool.maxOfOrNull { it.weakest } ?: return null
        return pool.filter { it.weakest >= best-0.005f }.maxWithOrNull(
            compareBy<Choice> { (it.iouA+it.iouB)*0.5f - 0.35f*it.bend -
                0.04f*it.balance + 0.02f*it.solved.metrics.carvedRatio }
                .thenBy { -it.solved.pose.ordinal })
    }

    // Edge-length weighted change of surface normals, independent of world-space scale.
    private fun bend(mesh: VoxelMesh): Float {
        val p = mesh.positions
        val n = mesh.normals
        var sum = 0f
        var length = 0f
        for (k in mesh.indices.indices) {
            val a = mesh.indices[k]*3
            val b = mesh.indices[if (k%3 == 2) k-2 else k+1]*3
            var d2 = 0f
            var dot = 0f
            for (i in 0..2) {
                val d = p[a+i]-p[b+i]
                d2 += d*d
                dot += n[a+i]*n[b+i]
            }
            val w = sqrt(d2)
            sum += w*(1f-dot.coerceIn(-1f,1f))
            length += w
        }
        return sum/length.coerceAtLeast(1e-6f)
    }

    private fun balance(v: VoxelVolume): Float {
        val layer = v.size*v.size
        val bottom = v.data.indexOfFirst { it }/layer
        val top = v.data.indexOfLast { it }/layer
        var y = 0f
        var count = 0
        for (i in v.data.indices) if (v.data[i]) {
            y += i/layer-bottom+0.5f
            count++
        }
        return y/count/(top-bottom+1)
    }
}
