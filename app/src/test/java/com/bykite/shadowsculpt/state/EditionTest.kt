package com.bykite.shadowsculpt.state

import com.bykite.shadowsculpt.shadowcore.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

class EditionTest {
    private val disk = InMemoryShadowStorage()

    @Before fun init() {
        ShadowSculptStore.attachStorage(disk, false)
        ShadowSculptStore.resetAllProgress()
    }

    @Test fun sameDrawingsGiveDistinctClosedEditionsWithAReproducibleChoice() {
        val times = mutableListOf<Long>()
        for (level in PresetCatalog.levels) {
            val bp = level.blueprint
            if (bp.faceC != null) continue
            val solved = VisualHullSolver.solve(bp.faceA,bp.faceB,followRibbon = true)
            val mesh = PolishedSurface.build(solved,true)
            val start = System.nanoTime()
            val choices = Editions.compare(solved,mesh,80,200)
            times += (System.nanoTime()-start)/1_000_000
            val best = Editions.recommend(choices)!!
            assertTrue(bp.id, choices.isNotEmpty())
            if (bp.id == "bird_fish") {
                assertEquals(3, choices.size)
                assertNotEquals(RibbonPose.RISE,best.solved.pose)
                assertSame(mesh, choices.first().mesh)
                assertSame(best, Editions.recommend(choices.reversed()))
            }
            val baseline = choices.first()
            assertTrue(best.weakest >= baseline.weakest)
            assertTrue(best.iouA+best.iouB >= baseline.iouA+baseline.iouB)
            assertTrue(!baseline.hasFooting || best.hasFooting)
            for (item in choices) {
                assertEquals(bp.faceA,item.solved.targetA)
                assertEquals(bp.faceB,item.solved.targetB)
                assertTrue(item.solved.metrics.isPrintableSingleBody)
                assertTrue(item.preview.any { it > 0 })
                assertTrue(item.iouA in 0f..1f && item.iouB in 0f..1f)
                assertEquals(item.iouA, PrintLight.measure(item.mesh,bp.faceA,false,80,200).iou,0f)
                assertEquals(item.iouB, PrintLight.measure(item.mesh,bp.faceB,true,80,200).iou,0f)
                val stl = StlExporter.toBinaryStl(item.mesh,80f,"ShadowSculpt | ${bp.id} | 80mm | polished=true")
                assertTrue(StlExporter.validateBinaryStl(stl).canExport)
                System.getenv("SHADOW_EDITIONS_DIR")?.let { dir ->
                    File(dir,"${bp.id}_${item.solved.pose}.stl").writeBytes(stl)
                    if (item === best) File(dir,"best/${bp.id}.stl").writeBytes(stl)
                }
                println("support ${bp.id} ${item.solved.pose} ${PrintLight.hasFooting(item.mesh)}")
                println("edition ${bp.id} ${item.solved.pose} ${item.iouA} ${item.iouB} ${item.bend} ${item === best}")
            }
        }
        println("edition time_ms=${times.sorted()}")
    }

    @Test fun selectionSurvivesWorkshopUndoDuetAndColdStartAndRejectsOldResults() = with(ShadowSculptStore) {
        setMode(AppMode.WORKSHOP)
        val st = state.value
        val choices = Editions.compare(st.solved,st.printMesh,st.printSizeMm,st.lampDistanceCm)
        val other = choices.last()
        assertNotEquals(st.solved.pose,other.solved.pose)
        assertTrue(applyEdition(st,other))
        assertSame(other.mesh,state.value.printMesh)
        assertFalse(applyEdition(st,choices.first()))
        undoWorkshop()
        assertEquals(st.solved.pose,state.value.solved.pose)
        redoWorkshop()
        assertEquals(other.solved.pose,state.value.solved.pose)
        startDuet()
        exitDuet()
        attachStorage(disk)
        assertArrayEquals(other.mesh.positions,state.value.printMesh.positions,0f)
        val json = ShadowBlueprintCodec.encode(st.currentLevel.blueprint.copy(pose = other.solved.pose))
        assertEquals(other.solved.pose,ShadowBlueprintCodec.decode(json).pose)
        importBlueprintJsonString(json)
        assertArrayEquals(other.mesh.positions,state.value.printMesh.positions,0f)
        val old = state.value
        clearFace('A')
        assertFalse(applyEdition(old,other))
        assertTrue(state.value.faceA.isEmpty())
    }

    @Test fun galleryChoiceIsPerExhibitAndNeverAppliedToThreeShadows() = with(ShadowSculptStore) {
        val st = state.value
        val turn = Editions.compare(st.solved, st.printMesh, 80, 50).first { it.solved.pose == RibbonPose.TURN }
        setPrintSettings(80, 200)
        assertFalse(applyEdition(st, turn))
        setPrintSettings(80, 50)
        assertTrue(applyEdition(st, turn))
        selectLevel(1)
        assertEquals(RibbonPose.RISE, state.value.solved.pose)
        selectLevel(0)
        assertArrayEquals(turn.mesh.positions, state.value.printMesh.positions, 0f)
        attachStorage(disk)
        assertEquals(RibbonPose.TURN, state.value.solved.pose)
        selectLevel(PresetCatalog.levels.lastIndex)
        val tri = state.value
        assertFalse(tri.canCompare)
        assertTrue(Editions.compare(tri.solved,tri.printMesh,80,50).isEmpty())
    }

    @Test fun tinyIdenticalAlternativesCollapseIntoOne() {
        val dot = SilhouetteGrid.fromFunction { x,y -> x == 12 && y == 12 }
        val model = VisualHullSolver.solve(dot,dot,followRibbon = true)
        assertEquals(1, Editions.compare(model,PolishedSurface.build(model,true),80,200).size)
        assertNull(Editions.recommend(emptyList()))
    }
}
