package com.bykite.shadowsculpt.shadowcore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class GalleryAcousticSynthTest {
    @Test fun allNineCuesHaveSmoothEdgesAndPcmHeadroom() {
        assertEquals(9, GallerySoundCue.entries.size)
        for (rate in listOf(44100, 48000)) {
            val hashes = mutableSetOf<Int>()
            for (cue in GallerySoundCue.entries) {
                val samples = GalleryAcousticSynth.synthesizeFloat(cue, rate)
                val pcm = GalleryAcousticSynth.synthesizePcm16(cue, rate)
                assertEquals(samples.size, pcm.size)
                assertTrue(cue.name, samples.all { it.isFinite() })
                assertTrue(cue.name, abs(samples.first()) < 0.01f && abs(samples.last()) < 0.01f)
                assertTrue(cue.name, GalleryAcousticSynth.peakAbs(samples) in 0.05f..0.65f)
                assertTrue(cue.name, pcm.indices.all { pcm[it].toInt() == (samples[it] * 32767).roundToInt() })
                assertTrue(cue.name, hashes.add(pcm.contentHashCode()))
            }
        }
    }
}
