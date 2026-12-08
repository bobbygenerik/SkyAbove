package com.skyabove.tv.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Generates a subtle, soft dual-tone aviation cockpit chime when an aircraft passes overhead.
 * Synthesizes pure PCM sine waves on-device with no external audio assets or licensing requirements.
 */
class OverheadAudioNotifier {

    private val notifiedCooldowns = ConcurrentHashMap<String, Long>()

    companion object {
        private const val SAMPLE_RATE = 22050
        private const val COOLDOWN_MS = 10L * 60L * 1000L // 10 minutes per aircraft
    }

    suspend fun notifyIfEligible(icao24: String) {
        val now = System.currentTimeMillis()
        val last = notifiedCooldowns[icao24] ?: 0L
        if (now - last < COOLDOWN_MS) return
        notifiedCooldowns[icao24] = now
        // Prune stale entries
        notifiedCooldowns.entries.removeIf { now - it.value > COOLDOWN_MS * 2 }

        withContext(Dispatchers.Default) {
            playSoftChime()
        }
    }

    private fun playSoftChime() {
        runCatching {
            val durationSec = 0.55
            val numSamples = (SAMPLE_RATE * durationSec).toInt()
            val pcm = ShortArray(numSamples)
            val split = (numSamples * 0.42).toInt()

            for (i in 0 until numSamples) {
                val t = i.toDouble() / SAMPLE_RATE
                val sample = if (i < split) {
                    val env = exp(-t * 8.0) * (1.0 - exp(-t * 140.0))
                    sin(2.0 * PI * 587.33 * t) * env // D5
                } else {
                    val t2 = (i - split).toDouble() / SAMPLE_RATE
                    val env = exp(-t2 * 6.5) * (1.0 - exp(-t2 * 140.0))
                    sin(2.0 * PI * 880.0 * t2) * env // A5
                }
                pcm[i] = (sample * Short.MAX_VALUE * 0.18).toInt().toShort()
            }

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep((durationSec * 1000).toLong() + 50L)
            track.stop()
            track.release()
        }
    }
}
