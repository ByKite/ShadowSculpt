package com.bykite.shadowsculpt.shadowcore

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

enum class GallerySoundCue(val minIntervalMs: Long) {
    PROXIMITY_WARM_70(260L), PROXIMITY_NEAR_85(260L), SHADOW_LOCK_CHORD(350L),
    CHISEL_TAP(45L), ERASE_BRUSH(55L), MORPH_SWOOSH(250L),
    CONFLICT_WOOD_PULSE(300L), AUTO_ALIGN_RESOLVE(150L), UI_SOFT_TICK(40L)
}

fun interface GallerySoundSink {
    fun play(cue: GallerySoundCue)

    companion object {
        val NO_OP = GallerySoundSink { }
    }
}

object GalleryAcousticSynth {
    const val SAMPLE_RATE = 44100

    fun peakAbs(samples: FloatArray): Float {
        var peak = 0f
        for (sample in samples) peak = maxOf(peak, abs(sample))
        return peak
    }

    fun synthesizeFloat(cue: GallerySoundCue, sampleRate: Int = SAMPLE_RATE): FloatArray {
        require(sampleRate > 0)
        val seconds = when (cue) {
            GallerySoundCue.PROXIMITY_WARM_70 -> 0.42
            GallerySoundCue.PROXIMITY_NEAR_85 -> 0.55
            GallerySoundCue.SHADOW_LOCK_CHORD -> 1.35
            GallerySoundCue.CHISEL_TAP -> 0.09
            GallerySoundCue.ERASE_BRUSH -> 0.14
            GallerySoundCue.MORPH_SWOOSH -> 0.58
            GallerySoundCue.CONFLICT_WOOD_PULSE -> 0.21
            GallerySoundCue.AUTO_ALIGN_RESOLVE -> 0.68
            GallerySoundCue.UI_SOFT_TICK -> 0.065
        }
        var seed = 71839
        var low = 0.0
        var high = 0.0
        val output = FloatArray((seconds * sampleRate).roundToInt().coerceAtLeast(2))
        for (i in output.indices) {
            val t = i.toDouble() / sampleRate
            val phase = 2 * PI * t
            val u = i.toDouble() / output.lastIndex
            fun mode(hz: Double, decay: Double) = sin(phase * hz) * exp(-t * decay)
            fun bronze(hz: Double) = mode(hz, 5.0) + 0.36 * mode(hz * 2.011, 9.0) + 0.14 * mode(hz * 3.93, 15.0)
            fun noise(): Double {
                seed = seed * 1664525 + 1013904223
                val white = seed / 2147483648.0
                low += (white - low) * 0.042
                high += (white - high) * 0.36
                return high - low
            }
            val signal = when (cue) {
                GallerySoundCue.PROXIMITY_WARM_70 -> bronze(392.0)
                GallerySoundCue.PROXIMITY_NEAR_85 -> bronze(587.33) + 0.26 * mode(1760.0, 6.0)
                GallerySoundCue.SHADOW_LOCK_CHORD -> bronze(392.0) + 0.8 * bronze(493.88) +
                    0.72 * bronze(587.33) + 0.5 * mode(1568.0, 3.0)
                GallerySoundCue.CHISEL_TAP -> 1.6 * noise() * exp(-115 * t) + mode(1720.0, 79.0) + 0.6 * mode(3150.0, 95.0)
                GallerySoundCue.ERASE_BRUSH -> noise() * sin(PI * u) * (1.0 + 0.32 * sin(phase * 27))
                GallerySoundCue.MORPH_SWOOSH -> {
                    val swell = sin(PI * u)
                    val air = noise()
                    (low + 0.12 * air + 0.055 * sin(phase * (150 + 220 * u))) * swell * swell
                }
                GallerySoundCue.CONFLICT_WOOD_PULSE -> mode(192.0, 24.0) + 0.52 * mode(421.0, 35.0)
                GallerySoundCue.AUTO_ALIGN_RESOLVE -> bronze(523.25) * (1 - u) + 1.4 * sin(PI * u) * mode(783.99, 3.2)
                GallerySoundCue.UI_SOFT_TICK -> mode(950.0, 82.0) + 0.2 * mode(1900.0, 125.0)
            }
            val edge = minOf(t / 0.003, (1.0 - u) * 5, 1.0)
            output[i] = (signal * edge * edge * (3 - 2 * edge)).toFloat()
        }
        val gain = when (cue) {
            GallerySoundCue.SHADOW_LOCK_CHORD -> 0.62f
            GallerySoundCue.UI_SOFT_TICK, GallerySoundCue.ERASE_BRUSH -> 0.25f
            else -> 0.43f
        } / peakAbs(output).coerceAtLeast(1e-6f)
        for (i in output.indices) output[i] *= gain
        return output
    }

    fun synthesizePcm16(cue: GallerySoundCue, sampleRate: Int = SAMPLE_RATE): ShortArray {
        val samples = synthesizeFloat(cue, sampleRate)
        return ShortArray(samples.size) { (samples[it] * Short.MAX_VALUE).roundToInt().toShort() }
    }
}
