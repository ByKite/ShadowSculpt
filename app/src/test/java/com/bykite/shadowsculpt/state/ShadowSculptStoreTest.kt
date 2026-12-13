package com.bykite.shadowsculpt.state

import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.PresetCatalog
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests covering [ShadowSculptStore] reactive state transitions, puzzle unlock flow,
 * 90-degree magic morph animation, and live workshop painting + envelope auto-alignment.
 */
class ShadowSculptStoreTest {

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

        // Reset cleanly to hero exhibit for subsequent callers
        ShadowSculptStore.selectLevel(index = 0, startScrambled = false)
        ShadowSculptStore.setMaterial(GalleryMaterialPreset.PLASTER)
        assertEquals(PresetCatalog.levels.first().blueprint.id, ShadowSculptStore.state.value.currentLevel.blueprint.id)
    }
}
