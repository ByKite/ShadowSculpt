package com.bykite.shadowsculpt.state

import com.bykite.shadowsculpt.shadowcore.SplineOutline
import com.bykite.shadowsculpt.shadowcore.PolishedSurface
import com.bykite.shadowsculpt.shadowcore.PrintLight
import com.bykite.shadowsculpt.shadowcore.ProjectionWall
import com.bykite.shadowsculpt.shadowcore.Rotation3
import com.bykite.shadowsculpt.shadowcore.SoftShadowProjector
import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.GallerySoundCue
import com.bykite.shadowsculpt.shadowcore.GallerySoundSink
import com.bykite.shadowsculpt.shadowcore.GreedyMesher
import com.bykite.shadowsculpt.shadowcore.PresetCatalog
import com.bykite.shadowsculpt.shadowcore.RowCompatibility
import com.bykite.shadowsculpt.shadowcore.ShadowBlueprint
import com.bykite.shadowsculpt.shadowcore.ShadowBlueprintCodec
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.shadowcore.StlExporter
import com.bykite.shadowsculpt.shadowcore.VoxelVolume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Test

/**
 * JVM tests covering [ShadowSculptStore] reactive state transitions, puzzle unlock flow,
 * 90-degree magic morph animation, live workshop painting + undo/redo, magnetic snap,
 * persistence cold-restart recovery, and 13-level full regression.
 */
class ShadowSculptStoreTest {
    @Test
    fun duetProtectsFirstDrawingAcrossHandoffUndoRestartAndExit() = with(ShadowSculptStore) {
        setMode(AppMode.WORKSHOP)
        paintCell('A', 1, 1)
        val solo = state.value.faceA
        startDuet()
        advanceDuet()
        assertEquals(DuetStep.GOLD, state.value.duet)
        val a = SilhouetteGrid.fromFunction { u, v -> u in 6..16 && v in 4..14 }
        applyStamp('A', a, "A")
        paintCell('B', 3, 4)
        assertTrue(state.value.faceB.isEmpty())
        advanceDuet()
        assertEquals(DuetStep.JADE, state.value.duet)
        clearFace('A')
        applyStamp('A', solo, "other")
        paintCell('A', 0, 0)
        flipFaceHorizontal('A')
        toggleTriAxisWorkshop(true)
        undoWorkshop()
        assertEquals(a, state.value.faceA)
        assertFalse(state.value.triAxisEnabled)
        applyStamp('B', a.shifted(1, 5), "B")
        advanceDuet()
        assertEquals(DuetStep.JADE, state.value.duet)
        autoAlignWorkshopEnvelopes()
        assertEquals(a, state.value.faceA)
        assertTrue(state.value.solved.compatibility.isCompatible)
        advanceDuet()
        assertEquals(DuetStep.REVEAL, state.value.duet)
        val b = state.value.faceB
        clearFace('B')
        assertEquals(b, state.value.faceB)
        exitDuet()
        assertEquals(solo, state.value.faceA)
        startDuet()
        assertEquals(b, state.value.faceB)
        val disk = InMemoryShadowStorage()
        attachStorage(disk, false)
        setPrintSettings(120, 150)
        attachStorage(disk)
        assertEquals(DuetStep.REVEAL, state.value.duet)
        assertEquals(a, state.value.faceA)
        assertEquals(120, state.value.printSizeMm)
        exitDuet()
        assertEquals(solo, state.value.faceA)
    }

    @Test
    fun lampDistanceAndPrintScaleUseActualMeshAndIncludeOverspill() = with(ShadowSculptStore) {
        setSurface(SurfaceFinish.EXACT)
        val st = state.value
        val near = PrintLight.measure(st.printMesh, st.faceB, true, 80, 25)
        val far = PrintLight.measure(st.printMesh, st.faceB, true, 80, 150)
        assertEquals(0.811, near.iou.toDouble(), 0.006)
        assertEquals(0.964, far.iou.toDouble(), 0.006)
        assertTrue(near.mask.contentEquals(PrintLight.measure(st.printMesh, st.faceB, true, 160, 50).mask))
        assertTrue(far.iou > near.iou)
        setPrintSettings(60, 100)
        assertEquals(60, state.value.printSizeMm)
        val small = StlExporter.validateBinaryStl(state.value.printBytes("small"))
        setPrintSettings(120, 100)
        val large = StlExporter.validateBinaryStl(state.value.printBytes("large"))
        assertEquals(8.0, large.signedVolumeMm3 / small.signedVolumeMm3, 0.001)
    }

    @Test
    fun sculptureOnlyPreservesOrientationMeshAndDrawing() = with(ShadowSculptStore) {
        setAngles(25f, 12f, 0f)
        toggleLightPaths()
        val before = state.value
        toggleSculptureOnly()
        assertTrue(state.value.sculptureOnly)
        assertFalse(state.value.showLightPaths)
        assertTrue(state.value.printMesh === before.printMesh)
        assertEquals(before.rotation, state.value.rotation)
        toggleSculptureOnly()
        assertFalse(state.value.sculptureOnly)
        assertEquals(before.faceA, state.value.faceA)
        assertEquals(before.faceB, state.value.faceB)
        assertTrue(state.value.lightAEnabled && state.value.lightBEnabled)
    }

    @Test
    fun vectorContoursCloseHolesAndKeepKissingIslandsSeparate() {
        val ring = SilhouetteGrid.fromFunction { x, y -> x in 4..13 && y in 5..15 && !(x in 6..11 && y in 8..12) }
        val loops = SplineOutline(ring).loops
        assertEquals(2, loops.size)
        assertTrue(loops.all { it.first().start == it.last().end })
        val islands = SilhouetteGrid.fromFunction { x, y -> x == y && x in 0..2 }
        assertEquals(3, SplineOutline(islands).loops.size)
        assertTrue(SplineOutline(SilhouetteGrid.empty()).loops.isEmpty())
    }

    @Test
    fun polishedExhibitsRemainClosedAndKeepBothShadows() = with(ShadowSculptStore) {
        setSurface(SurfaceFinish.POLISHED)
        checkGallery("polished", 0.90f)
    }

    @Test
    fun flowingSurfacesKeepClosedSculpturesAndShadows() = with(ShadowSculptStore) {
        assertEquals(SurfaceFinish.FLOW, state.value.finish)
        checkGallery("flow", 0.92f)
    }

    private fun checkGallery(label: String, minimum: Float) = with(ShadowSculptStore) {
        var totalGain = 0f
        var total = 0f
        var worst = 1f
        for (i in PresetCatalog.levels.indices) {
            selectLevel(i)
            val st = state.value
            assertTrue(st.polished && st.printMesh === st.displayMesh)
            val normals = st.printMesh.normals
            for (j in normals.indices step 3) {
                val len2 = normals[j]*normals[j] + normals[j+1]*normals[j+1] + normals[j+2]*normals[j+2]
                assertEquals("normal $i:$j", 1f, len2, 0.0001f)
            }
            val bytes = st.printBytes(st.currentLevel.blueprint.id)
            if (label == "flow") System.getenv("SHADOW_STL_TEST_DIR")?.let { dir ->
                java.io.File(dir, "${st.currentLevel.blueprint.id}.stl").writeBytes(bytes)
            }
            val check = StlExporter.validateBinaryStl(bytes)
            assertTrue("level $i $check", check.canExport && check.invertedNormalCount == 0)
            assertEquals(0f, check.minZMm, 0.0001f)
            val free = if (label == "flow") PolishedSurface.build(st.solved, flow = true, constrained = false) else null
            for (b in listOf(false, true)) {
                val target = if (b) st.faceB else st.faceA
                val score = PrintLight.measure(st.printMesh, target, b, 80, 200).iou
                total += score
                println("$label level=$i wallB=$b iou=$score tris=${st.printMesh.triangleCount}")
                if (free != null) {
                    val near = PrintLight.measure(st.printMesh, target, b, 80, 50).iou
                    assertTrue("50 cm, level $i, wallB=$b, IoU=$near", near > 0.79f)
                    println("near level=$i wallB=$b iou=$near")
                    val unconstrained = PrintLight.measure(free, target, b, 80, 200).iou
                    totalGain += score - unconstrained
                    println("ablation level=$i wallB=$b free=$unconstrained fitted=$score")
                }
                worst = minOf(worst, score)
            }
        }
        assertTrue("$label projected IoU $worst", worst > minimum)
        if (label == "flow") {
            val mean = total / (2 * PresetCatalog.levels.size)
            assertTrue("Dual projection mean IoU $mean", mean > 0.948f)
        }
        if (label == "flow") assertTrue("Constraints should improve the average over free smoothing", totalGain > 0f)
    }


    @Test
    fun souvenirContainsBothOriginalsAndThePrintRecipe() = with(ShadowSculptStore) {
        startDuet()
        val bp = PresetCatalog.levels.first().blueprint
        applyStamp('A', bp.faceA, "bird")
        advanceDuet()
        applyStamp('B', bp.faceB, "fish")
        advanceDuet()
        setPrintSettings(80, 150)
        val st = state.value
        val svg = DuetCard.svg(st)
        val xml = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(svg.byteInputStream())
        assertEquals("svg", xml.documentElement.nodeName)
        assertTrue(svg.contains(DuetCard.number(st)))
        assertTrue(svg.contains("150 cm"))
        val paths = xml.getElementsByTagName("path")
        val originals = xml.getElementsByTagName("metadata").item(0).textContent.split('|')
        for ((i, face) in listOf(bp.faceA, bp.faceB).withIndex()) {
            val path = paths.item(i+2).attributes.getNamedItem("d").nodeValue
            assertTrue(path.contains("C") && path.endsWith("Z"))
            val area = Regex("h([0-9]+)v1").findAll(originals[i]).sumOf { it.groupValues[1].toInt() }
            assertEquals(face.filledCount(), area)
        }
        System.getenv("SHADOW_STL_TEST_DIR")?.let { dir ->
            java.io.File(dir, "../duet.svg").writeText(svg)
        }
        Unit
    }

    @Test
    fun stageAndProofUseTheSameUnblurredShadowAtIdentity() = with(ShadowSculptStore) {
        toggleLightPaths()
        showProof(true)
        assertFalse(state.value.showLightPaths)
        val st = state.value
        for (b in listOf(false, true)) {
            val target = if (b) st.faceB else st.faceA
            val wall = if (b) ProjectionWall.WALL_B_CELADON else ProjectionWall.WALL_A_AMBER
            val proof = PrintLight.measure(st.printMesh, target, b, 160, 25)
            val occupancy = FloatArray(proof.mask.size)
            SoftShadowProjector.renderWallShadow(
                gridSize = 24, surfaceVoxels = st.solved.surfaceVoxels,
                rotation = Rotation3.IDENTITY, wall = wall, resolution = proof.side,
                curtainHalfExtent = 0.75f, blurPasses = 0, reusableOcc = occupancy,
                surfaceMesh = st.printMesh, convergence = 160f/250f
            )
            assertTrue(proof.mask.indices.all { (proof.mask[it].toInt() >= 2) == (occupancy[it] > 0f) })
        }
        showProof(false)
        assertFalse(state.value.proofOpen)
    }

    @Test
    fun duetFreehandCanUndoHeightFitAndReopenBothTurns() = with(ShadowSculptStore) {
        startDuet()
        setWorkshopTool(brushRadius = 0)
        beginWorkshopStroke()
        paintStrokeSegment('A', 5, 5, 13, 9)
        endWorkshopStroke()
        val gold = state.value.faceA
        advanceDuet()
        beginWorkshopStroke()
        paintStrokeSegment('B', 7, 2, 9, 14)
        endWorkshopStroke()
        val before = state.value.faceB
        val preview = state.value.fitJade()
        autoAlignWorkshopEnvelopes()
        assertEquals(gold, state.value.faceA)
        assertEquals(preview, state.value.faceB)
        undoWorkshop()
        assertEquals(before, state.value.faceB)
        redoWorkshop()
        assertTrue(state.value.canAdvanceDuet)
        advanceDuet()
        assertTrue(state.value.proofOpen)
        previousTurn()
        assertFalse(state.value.proofOpen)
        previousTurn()
        assertEquals(gold, state.value.faceA)
        setMode(AppMode.PUZZLE)
        assertNull(state.value.duet)
        startDuet()
        assertEquals(gold, state.value.faceA)
        startDuet(fresh = true)
        assertTrue(state.value.faceA.isEmpty() && state.value.faceB.isEmpty())
    }

    @Test
    fun heldReleaseStopsMomentumButFlickStillSpins() {
        ShadowSculptStore.alignToIdentity()
        ShadowSculptStore.onDragReleased(90f, 40f, idleMs = 12)
        assertFalse(ShadowSculptStore.state.value.hasActiveInertia)
        ShadowSculptStore.setAngles(38f, 12f, 0f)
        ShadowSculptStore.onDragReleased(140f, 40f, idleMs = 180)
        assertFalse(ShadowSculptStore.state.value.hasActiveInertia)
        ShadowSculptStore.onDragReleased(140f, 40f, idleMs = 12)
        assertTrue(ShadowSculptStore.state.value.hasActiveInertia)
        ShadowSculptStore.beginGrab()
        assertFalse(ShadowSculptStore.state.value.hasActiveInertia)
        ShadowSculptStore.triggerMagicMorph90()
        ShadowSculptStore.beginGrab()
        assertNull(ShadowSculptStore.state.value.morphTargetYawDeg)
    }

    @Test
    fun fillRespectsOpenContoursAndIsOneUndoStep() {
        val square = SilhouetteGrid.fromFunction(24) { x, y -> x in 5..17 && y in 4..16 }
        val ring = square.extractOutline()
        val open = ring.withPixel(5, 8, false)
        assertEquals(open, open.fillEnclosed())
        assertEquals(SilhouetteGrid.empty(), SilhouetteGrid.empty().fillEnclosed())
        assertEquals(square, ring.fillEnclosed())
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        for (face in "AB") {
            ShadowSculptStore.applyStamp(face, ring, "ring")
            ShadowSculptStore.fillFace(face)
        }
        val filled = ShadowSculptStore.state.value
        assertEquals(square, filled.faceA)
        assertEquals(square, filled.faceB)
        val stl = StlExporter.toBinaryStl(filled.solved.mesh)
        assertTrue(StlExporter.validateBinaryStl(stl).canExport)
        assertFalse(StlExporter.validateBinaryStl(stl.copyOf(90)).canExport)
        assertFalse(StlExporter.validateBinaryStl(stl).copy(shellCount = 2).canExport)
        ShadowSculptStore.undoWorkshop()
        assertEquals(ring, ShadowSculptStore.state.value.faceB)
    }

    @Test
    fun liveBrushQueuesOneFinalFitWithoutBlockingRelease() = runBlocking {
        val store = ShadowSculptStore
        store.setMode(AppMode.WORKSHOP)
        store.clearFace('A')
        val rev = store.state.value.sculptureRevision
        val worker = launch(start = CoroutineStart.UNDISPATCHED) { store.previewWorkshopStrokes() }
        try {
            store.beginWorkshopStroke()
            for (x in 4..14) store.paintCell('A', x, 12)
            store.endWorkshopStroke()
            assertTrue(store.state.value.pendingInk)
            val done = withTimeout(5000) { store.state.first { !it.pendingInk } }
            assertEquals(done.faceA, done.solved.targetA)
            assertEquals(rev+1, done.sculptureRevision)
            assertTrue(done.printMesh === done.displayMesh)
        } finally {
            worker.cancelAndJoin()
        }
    }

    @Test
    fun strokeShowsInkImmediatelyAndReleaseCommitsLatestShapeOnly() {
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        ShadowSculptStore.clearFace('A')
        val before = ShadowSculptStore.state.value
        ShadowSculptStore.beginWorkshopStroke()
        for (x in 4..14) ShadowSculptStore.paintCell('A', x, 12)
        val painting = ShadowSculptStore.state.value
        assertTrue(painting.faceA.getScreenPixel(14, 12))
        assertTrue(painting.pendingInk)
        assertEquals(before.sculptureRevision, painting.sculptureRevision)
        ShadowSculptStore.endWorkshopStroke()
        val done = ShadowSculptStore.state.value
        assertFalse(done.pendingInk)
        assertEquals(done.faceA, done.solved.targetA)
        assertEquals(before.sculptureRevision + 1, done.sculptureRevision)
        ShadowSculptStore.undoWorkshop()
        assertEquals(before.faceA, ShadowSculptStore.state.value.faceA)
    }

    @Test
    fun enteringWorkshopReorientsSwappedShadowsAndTraceFollowsOneVoxel() {
        ShadowSculptStore.setAngles(90f, 0f, 0f)
        val start = ShadowSculptStore.state.value
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        val drawing = ShadowSculptStore.state.value
        assertEquals(0f, drawing.yawDeg, 0f)
        assertTrue(drawing.alignment.isLocked)
        val p = checkNotNull(drawing.solved.tracePoint(drawing.rotation))
        val rotated = checkNotNull(drawing.solved.tracePoint(start.rotation))
        assertEquals(p[2], rotated[0], 0.00001f)
        assertEquals(p[1], rotated[1], 0.00001f)
        assertEquals(-p[0], rotated[2], 0.00001f)
        val cell = p.map { ((it + 0.5f) * 24).toInt() }
        assertTrue(drawing.solved.volume.get(cell[0], cell[1], cell[2]))
        assertTrue(drawing.faceA.get(cell[0], cell[1]))
        assertTrue(drawing.faceB.get(cell[2], cell[1]))
        ShadowSculptStore.clearFace('A')
        assertNull(ShadowSculptStore.state.value.solved.tracePoint(start.rotation))
    }

    @Test
    fun smallOvershootWhenReleasingInsideTheSnapZoneDoesNotLaunchInertia() {
        ShadowSculptStore.setAngles(42f, 20f, 0f)
        ShadowSculptStore.beginGrab()
        ShadowSculptStore.rotateByDelta(-40f, -19f)
        ShadowSculptStore.rotateByDelta(-3.9f, -2.5f)
        ShadowSculptStore.onDragReleased(-90f, -52f)
        assertTrue(ShadowSculptStore.state.value.alignment.isLocked)
        assertFalse(ShadowSculptStore.state.value.hasActiveInertia)
        ShadowSculptStore.beginGrab()
        ShadowSculptStore.rotateByDelta(5f, 3f)
        ShadowSculptStore.onDragReleased(90f, 52f)
        assertTrue(ShadowSculptStore.state.value.hasActiveInertia)
    }

    @Before
    fun resetStoreBeforeEach() {
        ShadowSculptStore.attachSoundSink(GallerySoundSink.NO_OP)
        ShadowSculptStore.attachStorage(InMemoryShadowStorage(), restoreIfPresent = false)
        ShadowSculptStore.resetAllProgress()
    }

    @Test
    fun t27_storeLevelSelectScrambleAndUnlockFlow() {
        ShadowSculptStore.setMode(AppMode.PUZZLE)
        ShadowSculptStore.selectLevel(index = 1, startScrambled = true) // kong_jian

        val scrambled = ShadowSculptStore.state.value
        assertEquals("kong_jian", scrambled.currentLevel.blueprint.id)
        assertFalse("Scrambled puzzle must start unlocked=false alignment", scrambled.alignment.isLocked)

        // Aligning to 0 deg locks shadows and unlocks the level
        ShadowSculptStore.alignToIdentity()
        val aligned = ShadowSculptStore.state.value
        assertTrue(aligned.alignment.isLocked)
        assertEquals(1.0f, aligned.alignment.combinedScore, 1e-4f)
        assertTrue("kong_jian" in aligned.unlockedLevelIds)
    }

    @Test
    fun t28_storeMagicMorph90ConvergesToBirdFishSwap() {
        ShadowSculptStore.selectLevel(index = 0, startScrambled = false) // bird_fish at 0 deg
        ShadowSculptStore.triggerMagicMorph90()

        // Step animation frames (~1.5s total)
        repeat(50) {
            ShadowSculptStore.stepAnimationFrame(0.033f)
        }
        val morphed = ShadowSculptStore.state.value
        assertEquals(90f, morphed.yawDeg, 1.5f)
        assertTrue("Wall A must morph into Fish at 90°", morphed.alignment.isSwapped90Locked)

        // Trigger again returns smoothly to 0 deg
        ShadowSculptStore.triggerMagicMorph90()
        repeat(50) {
            ShadowSculptStore.stepAnimationFrame(0.033f)
        }
        val returned = ShadowSculptStore.state.value
        assertEquals(0f, returned.yawDeg, 1.5f)
        assertTrue(returned.alignment.isLocked)
    }

    @Test
    fun t29_storeWorkshopPaintRowConflictAndAutoAlign() {
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        ShadowSculptStore.selectLevel(index = 0, startScrambled = false)
        val revBefore = ShadowSculptStore.state.value.sculptureRevision

        // Paint a high pixel on Face A (row 0 -> top v=23) creating a row mismatch with Face B
        ShadowSculptStore.setWorkshopTool(eraseMode = false, brushRadius = 0)
        ShadowSculptStore.paintCell('A', col = 12, rowTopDown = 0)
        val conflicted = ShadowSculptStore.state.value
        assertTrue(conflicted.sculptureRevision > revBefore)
        assertFalse("Painting extra top row on A must trigger row conflict", conflicted.solved.compatibility.isCompatible)
        assertTrue(23 in conflicted.solved.compatibility.aOnlyRows)

        // One-tap auto-align resolves the conflict cleanly
        ShadowSculptStore.autoAlignWorkshopEnvelopes()
        val fixed = ShadowSculptStore.state.value
        assertTrue("Auto-align must restore 100% compatibility", fixed.solved.compatibility.isCompatible)
        assertEquals(1, fixed.solved.metrics.componentCount)
    }

    @Test
    fun t30_storeTriAxisAndCarvingMaterialSwitchesPreserveInvariants() {
        ShadowSculptStore.selectLevel(index = 11, startScrambled = false) // geb_trinity
        val tri = ShadowSculptStore.state.value
        assertTrue(tri.triAxisEnabled)
        assertNotNull(tri.faceC)
        assertEquals(1.0f, tri.solved.metrics.exactMatchRatioC!!, 1e-4f)

        ShadowSculptStore.setMaterial(GalleryMaterialPreset.GILDED_BRONZE)
        ShadowSculptStore.setCarvingMode(CarvingMode.MINIMAL_ILLUSION)
        val updated = ShadowSculptStore.state.value
        assertEquals(GalleryMaterialPreset.GILDED_BRONZE, updated.materialPreset)
        assertEquals(CarvingMode.MINIMAL_ILLUSION, updated.carvingMode)
        assertEquals(1, updated.solved.metrics.componentCount)
    }

    @Test
    fun t31_storeWorkshopUndoRedoAndStrokeCoalescing() {
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        val initialA = ShadowSculptStore.state.value.faceA
        assertFalse(ShadowSculptStore.state.value.canUndo)
        assertFalse(ShadowSculptStore.state.value.canRedo)

        // Simulate a 3-cell continuous stroke -> must push exactly 1 undo checkpoint
        ShadowSculptStore.setWorkshopTool(eraseMode = false, brushRadius = 0)
        ShadowSculptStore.beginWorkshopStroke()
        ShadowSculptStore.paintCell('A', col = 1, rowTopDown = 1)
        ShadowSculptStore.paintCell('A', col = 2, rowTopDown = 1)
        ShadowSculptStore.paintCell('A', col = 3, rowTopDown = 1)
        ShadowSculptStore.endWorkshopStroke()

        val afterStroke = ShadowSculptStore.state.value
        assertEquals("Continuous stroke must coalesce into 1 undo step", 1, afterStroke.undoHistory.size)
        assertTrue(afterStroke.canUndo)
        assertFalse(afterStroke.canRedo)
        assertTrue(afterStroke.faceA.getScreenPixel(3, 1))

        // Undo reverts all 3 cells in one step
        ShadowSculptStore.undoWorkshop()
        val afterUndo = ShadowSculptStore.state.value
        assertEquals(initialA, afterUndo.faceA)
        assertFalse(afterUndo.canUndo)
        assertTrue(afterUndo.canRedo)

        // Redo restores the stroke cleanly
        ShadowSculptStore.redoWorkshop()
        val afterRedo = ShadowSculptStore.state.value
        assertEquals(afterStroke.faceA, afterRedo.faceA)
        assertTrue(afterRedo.canUndo)
        assertFalse(afterRedo.canRedo)
    }

    @Test
    fun t32_storePersistenceColdRestartRoundTrip() {
        val backing = InMemoryShadowStorage()
        ShadowSculptStore.attachStorage(backing, restoreIfPresent = false)

        // Perform user progress: unlock level 2, switch to Gilded Bronze + Minimal carving, stamp custom Workshop
        ShadowSculptStore.selectLevel(index = 2, startScrambled = false)
        ShadowSculptStore.setMaterial(GalleryMaterialPreset.GILDED_BRONZE)
        ShadowSculptStore.setCarvingMode(CarvingMode.MINIMAL_ILLUSION)
        ShadowSculptStore.setPuzzleChallengeMode(true)
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        val sunStamp = PresetCatalog.workshopStamps.first { it.id == "sun" }
        val moonStamp = PresetCatalog.workshopStamps.first { it.id == "crescent" }
        ShadowSculptStore.applyStamp('A', sunStamp.grid, sunStamp.label)
        ShadowSculptStore.applyStamp('B', moonStamp.grid, moonStamp.label)
        val savedA = ShadowSculptStore.state.value.faceA
        val savedB = ShadowSculptStore.state.value.faceB

        // Simulate process death: attach a dummy storage + reset memory, then re-attach real backing storage
        ShadowSculptStore.attachStorage(InMemoryShadowStorage(), restoreIfPresent = false)
        ShadowSculptStore.resetAllProgress()
        assertEquals(GalleryMaterialPreset.PLASTER, ShadowSculptStore.state.value.materialPreset)
        assertEquals(AppMode.PUZZLE, ShadowSculptStore.state.value.mode)

        // Cold restart restore
        ShadowSculptStore.attachStorage(backing, restoreIfPresent = true)
        val restored = ShadowSculptStore.state.value
        assertEquals(AppMode.WORKSHOP, restored.mode)
        assertEquals(2, restored.currentLevelIndex)
        assertTrue("heart_bolt" in restored.unlockedLevelIds)
        assertEquals(GalleryMaterialPreset.GILDED_BRONZE, restored.materialPreset)
        assertEquals(CarvingMode.MINIMAL_ILLUSION, restored.carvingMode)
        assertTrue(restored.puzzleChallengeMode)
        assertEquals(savedA, restored.faceA)
        assertEquals(savedB, restored.faceB)
        assertEquals(1, restored.solved.metrics.componentCount)
    }

    @Test
    fun t33_storeMagneticSoftSnapApproachesWithoutSticking() {
        ShadowSculptStore.setMode(AppMode.PUZZLE)
        ShadowSculptStore.selectLevel(index = 0, startScrambled = false)

        // Start 7 deg away and drag 3 deg toward 0 -> enters <=5 deg snap zone -> snaps to exact 0
        ShadowSculptStore.setAngles(yawDeg = 7f, pitchDeg = 0f, rollDeg = 0f)
        ShadowSculptStore.rotateByDelta(deltaYawDeg = -3f, deltaPitchDeg = 0f)
        assertEquals(0f, ShadowSculptStore.state.value.yawDeg, 1e-4f)
        assertTrue(ShadowSculptStore.state.value.alignment.isLocked)

        // Drag AWAY from 0 by +3 deg -> must NOT stick back to 0!
        ShadowSculptStore.rotateByDelta(deltaYawDeg = 3f, deltaPitchDeg = 0f)
        assertEquals(3f, ShadowSculptStore.state.value.yawDeg, 1e-4f)
    }

    @Test
    fun t34_storePuzzleUnlockCelebrationAndNextLevel() {
        ShadowSculptStore.setMode(AppMode.PUZZLE)
        ShadowSculptStore.setPuzzleChallengeMode(true)
        ShadowSculptStore.selectLevel(index = 3, startScrambled = true)
        assertNull(ShadowSculptStore.state.value.justUnlockedLevelTitle)

        // Solving triggers unlock banner
        ShadowSculptStore.alignToIdentity()
        val solved = ShadowSculptStore.state.value
        assertEquals(PresetCatalog.levels[3].blueprint.title, solved.justUnlockedLevelTitle)
        assertTrue(PresetCatalog.levels[3].blueprint.id in solved.unlockedLevelIds)

        // Next level advances to index 4 (scrambled because challenge mode is on) and clears banner
        ShadowSculptStore.selectNextLevel()
        val next = ShadowSculptStore.state.value
        assertEquals(4, next.currentLevelIndex)
        assertNull(next.justUnlockedLevelTitle)
        assertFalse("Challenge mode next level should start scrambled", next.alignment.isLocked)
    }

    @Test
    fun t35_storeBlueprintJsonImportRoundTrip() {
        val level = PresetCatalog.byId("geb_trinity")
        val bp = ShadowBlueprint(
            id = "custom_tri",
            title = "三面导入测试",
            subtitle = "单元测试",
            gridSize = 24,
            carvingMode = CarvingMode.FULL_HULL,
            faceA = level.blueprint.faceA,
            faceB = level.blueprint.faceB,
            faceC = level.blueprint.faceC
        )
        val encoded = ShadowBlueprintCodec.encode(bp)

        val msg = ShadowSculptStore.importBlueprintJsonString(encoded, "custom_tri.shadow.json")
        val st = ShadowSculptStore.state.value
        assertTrue(msg.contains("custom_tri.shadow.json"))
        assertEquals(AppMode.WORKSHOP, st.mode)
        assertTrue(st.triAxisEnabled)
        assertEquals(CarvingMode.FULL_HULL, st.carvingMode)
        assertEquals(bp.faceA, st.faceA)
        assertEquals(bp.faceB, st.faceB)
        assertEquals(bp.faceC, st.faceC)
        assertEquals(1, st.solved.metrics.componentCount)
    }

    @Test
    fun t36_storeAll13LevelsScrambledAndIdentityFullRegression() {
        assertEquals(13, PresetCatalog.levels.size)
        for (level in PresetCatalog.levels) {
            ShadowSculptStore.selectLevel(level.index, startScrambled = true)
            val scrambled = ShadowSculptStore.state.value
            assertFalse("Level ${level.blueprint.id} scrambled must not start locked", scrambled.alignment.isLocked)

            ShadowSculptStore.alignToIdentity()
            val aligned = ShadowSculptStore.state.value
            assertTrue("Level ${level.blueprint.id} identity must lock", aligned.alignment.isLocked)
            assertEquals("Level ${level.blueprint.id} must be single-body", 1, aligned.solved.metrics.componentCount)
            assertEquals(1.0f, aligned.solved.metrics.exactMatchRatioA, 1e-4f)
            assertEquals(1.0f, aligned.solved.metrics.exactMatchRatioB, 1e-4f)

            val stl = StlExporter.toBinaryStl(aligned.solved.mesh, physicalSizeMm = 80f)
            val check = StlExporter.validateBinaryStl(stl)
            assertTrue("Level ${level.blueprint.id} Binary STL must validate: ${check.reason}", check.isValid)
        }
        assertEquals(PresetCatalog.levels.size, ShadowSculptStore.state.value.unlockedLevelIds.size)
    }

    @Test
    fun t37_storeCorruptedStorageFallsBackSafely() {
        val corrupted = InMemoryShadowStorage().apply {
            writeString("schema_ver", "1")
            writeString("app_mode", "NON_EXISTENT_MODE")
            writeString("level_index", "not_a_number")
            writeString("material_preset", "BROKEN_MAT")
            writeString("carving_mode", "BROKEN_CARVE")
            writeString("workshop_blueprint_json", "{not valid json!!!")
        }
        ShadowSculptStore.attachStorage(corrupted, restoreIfPresent = true)
        val st = ShadowSculptStore.state.value
        assertEquals(AppMode.PUZZLE, st.mode)
        assertEquals(0, st.currentLevelIndex)
        assertEquals(GalleryMaterialPreset.PLASTER, st.materialPreset)
        assertEquals(1, st.solved.metrics.componentCount)
    }

    @Test
    fun t38_storeNoOpPaintCellSkipsRedundantSolve() {
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        ShadowSculptStore.setWorkshopTool(eraseMode = false, brushRadius = 0)
        // Find an already-filled pixel on Face A
        val gridA = ShadowSculptStore.state.value.faceA
        var filledCol = -1
        var filledRow = -1
        outer@ for (r in 0 until gridA.size) {
            for (c in 0 until gridA.size) {
                if (gridA.getScreenPixel(c, r)) {
                    filledCol = c; filledRow = r; break@outer
                }
            }
        }
        assertTrue(filledCol >= 0)
        val revBefore = ShadowSculptStore.state.value.sculptureRevision
        ShadowSculptStore.paintCell('A', filledCol, filledRow)
        assertEquals(revBefore, ShadowSculptStore.state.value.sculptureRevision)
        assertFalse("No-op paint must not push undo snapshot", ShadowSculptStore.state.value.canUndo)
    }

    @Test
    fun t39_strict6ConnectivityOnAll13LevelsAndEmptyStlRejected() {
        // Empty 0-triangle STL must be rejected by StlExporter validator
        val emptyStl = StlExporter.toBinaryStl(GreedyMesher.buildMesh(VoxelVolume(24)))
        val emptyCheck = StlExporter.validateBinaryStl(emptyStl)
        assertFalse("0-triangle STL must fail validation", emptyCheck.isValid)

        // Every single curated level (including heart_bolt and kong_jian) must be strictly 6-connected
        for (level in PresetCatalog.levels) {
            ShadowSculptStore.selectLevel(level.index, startScrambled = false)
            val st = ShadowSculptStore.state.value
            val (comp6, _) = st.solved.volume.labelComponents6()
            assertEquals("Level ${level.blueprint.id} must be strictly 6-connected (face-adjacent)", 1, comp6)
            assertEquals(1, st.solved.metrics.componentCount)
            assertEquals(1.0f, st.solved.metrics.exactMatchRatioA, 1e-4f)
            assertEquals(1.0f, st.solved.metrics.exactMatchRatioB, 1e-4f)
            st.solved.metrics.exactMatchRatioC?.let { assertEquals(1.0f, it, 1e-4f) }
        }
    }

    @Test
    fun t40_triAxisAutoAlignResolvesAuditCounterexamples() {
        val triC = PresetCatalog.byId("geb_trinity").blueprint.faceC!!

        // Counterexample 1: Hero Bird/Fish + Triangle C
        val hero = PresetCatalog.byId("bird_fish").blueprint
        val alignedHero = RowCompatibility.autoAlignEnvelopes(hero.faceA, hero.faceB, triC)
        assertTrue(
            "Hero + Triangle C must reach 0 missing pixels after align (got A=${alignedHero.reportAfterAlign.missingPixelsA}, B=${alignedHero.reportAfterAlign.missingPixelsB}, C=${alignedHero.reportAfterAlign.missingPixelsC})",
            alignedHero.reportAfterAlign.isCompatible
        )

        // Counterexample 2: Sun/Crescent + Triangle C
        val sun = PresetCatalog.workshopStamps.first { it.id == "sun" }.grid
        val crescent = PresetCatalog.workshopStamps.first { it.id == "crescent" }.grid
        val alignedSun = RowCompatibility.autoAlignEnvelopes(sun, crescent, triC)
        assertTrue(
            "Sun + Crescent + Triangle C must reach 0 missing pixels after align (got total=${alignedSun.reportAfterAlign.totalMissingPixels})",
            alignedSun.reportAfterAlign.isCompatible
        )
    }

    @Test
    fun t41_workshopDraftSurvivesPuzzleSwitchAndColdRestart() {
        val backing = InMemoryShadowStorage()
        ShadowSculptStore.attachStorage(backing, restoreIfPresent = false)

        // Edit custom draft in Workshop
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        val rocket = PresetCatalog.workshopStamps.first { it.id == "rocket" }.grid
        val owl = PresetCatalog.workshopStamps.first { it.id == "owl" }.grid
        ShadowSculptStore.applyStamp('A', rocket, "火箭")
        ShadowSculptStore.applyStamp('B', owl, "夜枭")
        val draftA = ShadowSculptStore.state.value.faceA
        val draftB = ShadowSculptStore.state.value.faceB

        // Switch to PUZZLE and browse another exhibit -> must NOT clobber Workshop draft
        ShadowSculptStore.setMode(AppMode.PUZZLE)
        ShadowSculptStore.selectLevel(index = 4, startScrambled = false)
        assertEquals("butterfly_hourglass", ShadowSculptStore.state.value.currentLevel.blueprint.id)

        // Return to WORKSHOP in same session -> exact draft restored
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        assertEquals(draftA, ShadowSculptStore.state.value.faceA)
        assertEquals(draftB, ShadowSculptStore.state.value.faceB)

        // Switch back to PUZZLE, simulate cold restart, then open WORKSHOP -> draft STILL intact!
        ShadowSculptStore.setMode(AppMode.PUZZLE)
        ShadowSculptStore.attachStorage(InMemoryShadowStorage(), restoreIfPresent = false)
        ShadowSculptStore.resetAllProgress()
        ShadowSculptStore.attachStorage(backing, restoreIfPresent = true)
        assertEquals(AppMode.PUZZLE, ShadowSculptStore.state.value.mode)

        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        assertEquals(draftA, ShadowSculptStore.state.value.faceA)
        assertEquals(draftB, ShadowSculptStore.state.value.faceB)
    }

    @Test
    fun t42_all13LevelsManuallySolvableViaYawPitchOnly() {
        for (level in PresetCatalog.levels) {
            assertEquals("Level ${level.blueprint.id} scrambleRollDeg must be 0 for 2-DOF solvability", 0f, level.blueprint.scrambleRollDeg, 1e-4f)
            ShadowSculptStore.setMode(AppMode.PUZZLE)
            ShadowSculptStore.selectLevel(level.index, startScrambled = true)
            val scrambled = ShadowSculptStore.state.value
            assertFalse("Scrambled ${level.blueprint.id} should not start locked", scrambled.alignment.isLocked)

            // Solve using ONLY yaw and pitch adjustments (leaving roll untouched)
            ShadowSculptStore.setAngles(yawDeg = 0f, pitchDeg = 0f, rollDeg = scrambled.rollDeg)
            val solved = ShadowSculptStore.state.value
            assertTrue("Level ${level.blueprint.id} must lock using Yaw+Pitch alone", solved.alignment.isLocked)
        }
    }

    @Test
    fun t45_incrementalDragDeltasSolveAll13LevelsWithMagneticSnap() {
        for (level in PresetCatalog.levels) {
            ShadowSculptStore.setMode(AppMode.PUZZLE)
            ShadowSculptStore.selectLevel(level.index, startScrambled = true)
            assertFalse("Level ${level.blueprint.id} should start unlocked", ShadowSculptStore.state.value.alignment.isLocked)

            repeat(12) { idx ->
                val cur = ShadowSculptStore.state.value
                if (!cur.alignment.isLocked) {
                    val rem = (12 - idx).coerceAtLeast(1)
                    ShadowSculptStore.rotateByDelta(
                        deltaYawDeg = -cur.yawDeg / rem,
                        deltaPitchDeg = -cur.pitchDeg / rem
                    )
                }
            }
            val finalState = ShadowSculptStore.state.value
            assertTrue("Level ${level.blueprint.id} must lock via incremental 2-DOF drag deltas", finalState.alignment.isLocked)
            assertTrue("Level ${level.blueprint.id} must be watertight 2-manifold", finalState.solved.metrics.isWatertightManifold)
        }
        assertEquals(PresetCatalog.levels.size, ShadowSculptStore.state.value.unlockedLevelIds.size)
    }

    @Test
    fun t46_magicTour5BeatsPreserveUserWorkshopDraftAndCancelOnGesture() {
        // Save a custom workshop draft first
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        val rocket = PresetCatalog.workshopStamps.first { it.id == "rocket" }.grid
        val owl = PresetCatalog.workshopStamps.first { it.id == "owl" }.grid
        ShadowSculptStore.applyStamp('A', rocket, "火箭")
        ShadowSculptStore.applyStamp('B', owl, "夜枭")
        val draftA = ShadowSculptStore.state.value.faceA
        val draftB = ShadowSculptStore.state.value.faceB
        ShadowSculptStore.setMode(AppMode.PUZZLE)

        // Run all 5 tour beats
        ShadowSculptStore.startMagicTour()
        assertTrue(ShadowSculptStore.state.value.magicTourActive)
        assertEquals(1, ShadowSculptStore.state.value.magicTourStep)
        assertEquals("bird_fish", ShadowSculptStore.state.value.currentLevel.blueprint.id)

        ShadowSculptStore.applyMagicTourBeat(2)
        assertEquals(90f, ShadowSculptStore.state.value.morphTargetYawDeg!!, 1e-4f)

        ShadowSculptStore.applyMagicTourBeat(3)
        assertEquals("kong_jian", ShadowSculptStore.state.value.currentLevel.blueprint.id)
        assertEquals(GalleryMaterialPreset.GILDED_BRONZE, ShadowSculptStore.state.value.materialPreset)

        ShadowSculptStore.applyMagicTourBeat(4)
        assertEquals("geb_monogram", ShadowSculptStore.state.value.currentLevel.blueprint.id)
        assertEquals(GalleryMaterialPreset.CELADON_JADE, ShadowSculptStore.state.value.materialPreset)
        assertTrue(ShadowSculptStore.state.value.triAxisEnabled)

        ShadowSculptStore.applyMagicTourBeat(5)
        assertEquals(AppMode.WORKSHOP, ShadowSculptStore.state.value.mode)

        // Complete tour cleanly -> returns to Hero 0° Plaster while preserving user's saved workshopDraft!
        ShadowSculptStore.cancelMagicTour(reason = "completed", completed = true)
        val afterTour = ShadowSculptStore.state.value
        assertFalse(afterTour.magicTourActive)
        assertEquals(AppMode.PUZZLE, afterTour.mode)
        assertEquals(0, afterTour.currentLevelIndex)
        assertEquals(GalleryMaterialPreset.PLASTER, afterTour.materialPreset)

        // Re-entering workshop restores user's exact pre-tour draft (not Beat 5 preview)
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        assertEquals(draftA, ShadowSculptStore.state.value.faceA)
        assertEquals(draftB, ShadowSculptStore.state.value.faceB)

        // Starting tour again and dragging immediately cancels the tour
        ShadowSculptStore.startMagicTour()
        assertTrue(ShadowSculptStore.state.value.magicTourActive)
        ShadowSculptStore.rotateByDelta(12f, 0f)
        assertFalse("Any spatial drag must cancel tour immediately", ShadowSculptStore.state.value.magicTourActive)
    }

    @Test
    fun t47_stageTapTargetsAndScaleClampWorkCleanly() {
        ShadowSculptStore.selectLevel(index = 0, startScrambled = false)
        // Tap sculpture triggers 90° morph
        ShadowSculptStore.onStageEntityTapped(StageTapTarget.SCULPTURE)
        assertEquals(90f, ShadowSculptStore.state.value.morphTargetYawDeg!!, 1e-4f)

        // Tap Wall A / B toggles lights A / B
        assertTrue(ShadowSculptStore.state.value.lightAEnabled)
        ShadowSculptStore.onStageEntityTapped(StageTapTarget.WALL_A)
        assertFalse(ShadowSculptStore.state.value.lightAEnabled)
        ShadowSculptStore.onStageEntityTapped(StageTapTarget.WALL_B)
        assertFalse(ShadowSculptStore.state.value.lightBEnabled)

        // Wall C ignored on 2-axis exhibit, works on tri-axis exhibit
        ShadowSculptStore.onStageEntityTapped(StageTapTarget.WALL_C)
        assertFalse(ShadowSculptStore.state.value.lightCEnabled)
        ShadowSculptStore.selectLevel(index = 12, startScrambled = false) // geb_monogram
        assertTrue(ShadowSculptStore.state.value.lightCEnabled)
        ShadowSculptStore.onStageEntityTapped(StageTapTarget.WALL_C)
        assertFalse(ShadowSculptStore.state.value.lightCEnabled)

        // Scale clamps strictly within [0.65, 1.50] and ignores NaN/non-positive
        ShadowSculptStore.adjustScale(3.0f)
        assertEquals(1.50f, ShadowSculptStore.state.value.sculptureScale, 1e-4f)
        ShadowSculptStore.adjustScale(0.1f)
        assertEquals(0.65f, ShadowSculptStore.state.value.sculptureScale, 1e-4f)
        ShadowSculptStore.adjustScale(Float.NaN)
        ShadowSculptStore.adjustScale(-2f)
        assertEquals(0.65f, ShadowSculptStore.state.value.sculptureScale, 1e-4f)
    }

    @Test
    fun t48_audioSinkEmitsCuesWithHysteresisAndRespectsMute() {
        val played = mutableListOf<GallerySoundCue>()
        ShadowSculptStore.attachSoundSink(object : GallerySoundSink {
            override fun play(cue: GallerySoundCue) {
                played.add(cue)
            }
        })

        // Scramble and solve -> emits SHADOW_LOCK_CHORD + marks hasSolvedScrambledOnce
        ShadowSculptStore.selectLevel(index = 1, startScrambled = true)
        played.clear()
        ShadowSculptStore.alignToIdentity()
        assertTrue("Solving scrambled exhibit must emit SHADOW_LOCK_CHORD", GallerySoundCue.SHADOW_LOCK_CHORD in played)
        assertTrue(ShadowSculptStore.state.value.hasSolvedScrambledOnce)

        // Morph emits MORPH_SWOOSH
        played.clear()
        ShadowSculptStore.triggerMagicMorph90()
        assertTrue(GallerySoundCue.MORPH_SWOOSH in played)

        // Workshop paint + conflict + autoAlign emit CHISEL_TAP / CONFLICT_WOOD_PULSE / AUTO_ALIGN_RESOLVE
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        ShadowSculptStore.selectLevel(index = 0, startScrambled = false)
        played.clear()
        ShadowSculptStore.setWorkshopTool(eraseMode = false, brushRadius = 0)
        ShadowSculptStore.paintCell('A', col = 12, rowTopDown = 0)
        assertTrue(GallerySoundCue.CHISEL_TAP in played)
        assertTrue(GallerySoundCue.CONFLICT_WOOD_PULSE in played)

        played.clear()
        ShadowSculptStore.autoAlignWorkshopEnvelopes()
        assertTrue(GallerySoundCue.AUTO_ALIGN_RESOLVE in played)

        // Muting suppresses all subsequent sound cues
        ShadowSculptStore.toggleSoundMuted(true)
        assertTrue(ShadowSculptStore.state.value.soundMuted)
        played.clear()
        ShadowSculptStore.triggerMagicMorph90()
        ShadowSculptStore.setMaterial(GalleryMaterialPreset.OBSIDIAN)
        assertTrue("Muted store must not emit cues", played.isEmpty())
    }

    @Test
    fun t49_workshopMirrorBresenhamNudgeCenterSmoothRotate90() {
        ShadowSculptStore.setMode(AppMode.WORKSHOP)
        ShadowSculptStore.clearFace('A')
        ShadowSculptStore.setWorkshopTool(eraseMode = false, brushRadius = 0)
        ShadowSculptStore.toggleWorkshopMirrorX()
        assertTrue(ShadowSculptStore.state.value.workshopMirrorX)

        // Continuous diagonal stroke with Mirror X on -> sets both sides & all intermediate cells
        ShadowSculptStore.beginWorkshopStroke()
        ShadowSculptStore.paintStrokeSegment('A', 2, 10, 6, 14)
        ShadowSculptStore.endWorkshopStroke()
        val afterMirror = ShadowSculptStore.state.value.faceA
        assertTrue(afterMirror.getScreenPixel(4, 12))
        assertTrue("Mirrored column must also be painted", afterMirror.getScreenPixel(23 - 4, 12))

        // Nudge right by 1 shifts bounding box
        ShadowSculptStore.toggleWorkshopMirrorX()
        ShadowSculptStore.clearFace('A')
        ShadowSculptStore.paintCell('A', col = 3, rowTopDown = 5)
        ShadowSculptStore.nudgeFace('A', dCol = 2, dRowTopDown = 1)
        assertTrue(ShadowSculptStore.state.value.faceA.getScreenPixel(5, 6))
        assertFalse(ShadowSculptStore.state.value.faceA.getScreenPixel(3, 5))

        // Center moves single pixel near canvas center
        ShadowSculptStore.centerFace('A')
        val rangeX = ShadowSculptStore.state.value.faceA.activeColRange()!!
        assertTrue("Centered pixel should be near middle", rangeX.first in 11..12)

        // Rotate 90° on Face C works and pushes undo
        ShadowSculptStore.toggleTriAxisWorkshop(true)
        val cBefore = ShadowSculptStore.state.value.faceC!!
        ShadowSculptStore.rotateFace90('C')
        assertEquals(cBefore.rotated90CW(), ShadowSculptStore.state.value.faceC)

        // Smooth operation executes cleanly and stays single-component
        ShadowSculptStore.smoothFace('B')
        assertEquals(1, ShadowSculptStore.state.value.solved.metrics.componentCount)
    }

    @Test
    fun t50_dragReleaseInertiaCoastsAndMagneticSettles() {
        ShadowSculptStore.setMode(AppMode.PUZZLE)
        ShadowSculptStore.selectLevel(index = 0, startScrambled = false)

        // Case 1: Slow release within 8.5° triggers smooth morphTargetYawDeg = 0° settle
        ShadowSculptStore.setAngles(yawDeg = 6.5f, pitchDeg = 1.0f, rollDeg = 0f)
        ShadowSculptStore.onDragReleased(velYawDegPerSec = 5f, velPitchDegPerSec = 0f)
        assertEquals(0f, ShadowSculptStore.state.value.morphTargetYawDeg!!, 1e-4f)

        // Case 2: Brisk flick far from 0° imparts damped angular velocity that coasts & decays
        ShadowSculptStore.setAngles(yawDeg = 42f, pitchDeg = 0f, rollDeg = 0f)
        ShadowSculptStore.onDragReleased(velYawDegPerSec = 120f, velPitchDegPerSec = 0f)
        assertTrue(ShadowSculptStore.state.value.hasActiveInertia)
        val yawStart = ShadowSculptStore.state.value.yawDeg
        repeat(40) { ShadowSculptStore.stepAnimationFrame(0.033f) }
        assertTrue("Inertia flick should advance yaw", ShadowSculptStore.state.value.yawDeg > yawStart + 10f)
        assertFalse("Damped inertia should decay to rest", ShadowSculptStore.state.value.hasActiveInertia)
    }

    @Test
    fun t51_persistenceRoundTripsSoundMutedAndSolvedOnce() {
        val backing = InMemoryShadowStorage()
        ShadowSculptStore.attachStorage(backing, restoreIfPresent = false)
        ShadowSculptStore.toggleSoundMuted(true)
        ShadowSculptStore.selectLevel(index = 1, startScrambled = true)
        ShadowSculptStore.alignToIdentity()

        ShadowSculptStore.attachStorage(InMemoryShadowStorage(), restoreIfPresent = false)
        ShadowSculptStore.resetAllProgress()
        assertFalse(ShadowSculptStore.state.value.soundMuted)
        assertFalse(ShadowSculptStore.state.value.hasSolvedScrambledOnce)

        ShadowSculptStore.attachStorage(backing, restoreIfPresent = true)
        assertTrue(ShadowSculptStore.state.value.soundMuted)
        assertTrue(ShadowSculptStore.state.value.hasSolvedScrambledOnce)
    }

    @Test
    fun t52_displayMeshHasAoUv1TangentsAndCanonicalStlMeshRemainsWatertight() {
        val st = ShadowSculptStore.state.value
        val display = st.displayMesh
        val stlMesh = st.solved.mesh
        assertTrue(display.vertexCount > 0)
        assertEquals(display.vertexCount * 2, display.uv1.size)
        assertEquals(display.vertexCount * 4, display.tangents.size)
        assertEquals(display.vertexCount * 4, display.colorBytes.size)
        assertTrue("Canonical STL mesh must remain strictly smaller or equal to AO-split display mesh", stlMesh.triangleCount <= display.triangleCount)
    }
}
