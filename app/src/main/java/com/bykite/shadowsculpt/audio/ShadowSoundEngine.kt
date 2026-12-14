package com.bykite.shadowsculpt.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import com.bykite.shadowsculpt.shadowcore.GalleryAcousticSynth
import com.bykite.shadowsculpt.shadowcore.GallerySoundCue
import com.bykite.shadowsculpt.shadowcore.GallerySoundSink
import com.bykite.shadowsculpt.state.TAG_SHADOW
import java.util.EnumMap
import java.util.concurrent.Executors

/**
 * Zero-asset museum acoustic engine backed by pure-Kotlin PCM16 synthesis and a single daemon
 * Android [AudioTrack] worker thread. Degrades silently on headless environments without audio sinks.
 */
object ShadowSoundEngine : GallerySoundSink {
    private val worker = Executors.newSingleThreadExecutor { job ->
        Thread(job, "ShadowSoundEngine").apply { isDaemon = true }
    }
    private val pcmCache = EnumMap<GallerySoundCue, ShortArray>(GallerySoundCue::class.java)
    private val lastPlayedMs = EnumMap<GallerySoundCue, Long>(GallerySoundCue::class.java)

    private var track: AudioTrack? = null
    private var unavailable = false

    @Volatile
    private var generation = 0L

    @Volatile
    var muted: Boolean = false
        @Synchronized set(value) {
            if (field == value) return
            field = value
            if (value) {
                generation++
                worker.execute {
                    try {
                        track?.pause()
                        track?.flush()
                    } catch (t: Throwable) {
                        disable(t)
                    }
                }
            }
        }

    @Synchronized
    override fun play(cue: GallerySoundCue) {
        val now = runCatching { SystemClock.uptimeMillis() }.getOrElse { System.currentTimeMillis() }
        val prev = lastPlayedMs[cue] ?: 0L
        if (cue.minIntervalMs > 0L && now - prev < cue.minIntervalMs) return
        lastPlayedMs[cue] = now

        if (cue == GallerySoundCue.SHADOW_LOCK_CHORD ||
            cue == GallerySoundCue.MORPH_SWOOSH ||
            cue == GallerySoundCue.CONFLICT_WOOD_PULSE ||
            cue == GallerySoundCue.PROXIMITY_NEAR_85 ||
            cue == GallerySoundCue.CHISEL_TAP
        ) {
            runCatching { Log.e(TAG_SHADOW, "AUDIO_CUE cue=${cue.name} muted=$muted") }
        }
        if (muted || unavailable) return

        val ticket = ++generation
        worker.execute {
            if (ticket != generation || unavailable || muted) return@execute
            try {
                val pcm = pcmCache.getOrPut(cue) { GalleryAcousticSynth.synthesizePcm16(cue) }
                if (ticket != generation || muted) return@execute
                val output = track ?: createTrack().also { track = it }
                if (output.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    output.play()
                }
                var offset = 0
                while (offset < pcm.size && ticket == generation && !muted) {
                    val chunk = minOf(512, pcm.size - offset)
                    val written = output.write(pcm, offset, chunk, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) {
                        throw IllegalStateException("AudioTrack.write returned $written")
                    }
                    offset += written
                }
            } catch (t: Throwable) {
                disable(t)
            }
        }
    }

    private fun createTrack(): AudioTrack {
        val rate = GalleryAcousticSynth.SAMPLE_RATE
        val channel = AudioFormat.CHANNEL_OUT_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBytes = AudioTrack.getMinBufferSize(rate, channel, encoding)
        check(minBytes > 0) { "Audio output unavailable: minBytes=$minBytes" }
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setChannelMask(channel)
                    .setEncoding(encoding)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBytes, 4096))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun disable(t: Throwable) {
        unavailable = true
        runCatching { Log.e(TAG_SHADOW, "ShadowSoundEngine fallback-muted: ${t.message}") }
        closeTrack()
    }

    private fun closeTrack() {
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
    }

    @Synchronized
    fun release() {
        generation++
        worker.execute {
            closeTrack()
            pcmCache.clear()
            unavailable = false
        }
    }
}
