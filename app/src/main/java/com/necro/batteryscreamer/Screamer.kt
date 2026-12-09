package com.necro.batteryscreamer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/** Synthesizes a looping scream and plays it on the ALARM stream at full volume. */
class Screamer(private val context: Context) {

    private var track: AudioTrack? = null
    private var savedVolume = -1
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    val isPlaying get() = track != null

    fun start() {
        if (track != null) return

        // Crank the alarm stream to max; restore it on stop.
        try {
            savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(
                AudioManager.STREAM_ALARM,
                audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0
            )
        } catch (_: Exception) { savedVolume = -1 }

        val samples = buildScream()
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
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
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
        t.write(samples, 0, samples.size)
        t.setLoopPoints(0, samples.size, -1)
        t.play()
        track = t

        vibrator()?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 250), 0))
    }

    fun stop() {
        track?.let {
            try { it.stop() } catch (_: Exception) {}
            it.release()
        }
        track = null
        vibrator()?.cancel()
        if (savedVolume >= 0) {
            try { audio.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) } catch (_: Exception) {}
            savedVolume = -1
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrator(): Vibrator? {
        return try {
            if (Build.VERSION.SDK_INT >= 31) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
        } catch (_: Exception) {
            null
        }
    }

    /** 1.3 s of rising-then-falling sawtooth + square with vibrato and a bit of noise. */
    private fun buildScream(): ShortArray {
        val n = (SAMPLE_RATE * 1.3).toInt()
        val out = ShortArray(n)
        val rnd = Random(7)
        var ph1 = 0.0
        var ph2 = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val base = if (t < 0.5) 700 + 800 * (t / 0.5) else 1500 - 600 * ((t - 0.5) / 0.8)
            val f = base + 60 * sin(2 * PI * 7 * t)
            ph1 += f / SAMPLE_RATE
            ph2 += (f + 10) / SAMPLE_RATE
            val saw = 2 * (ph1 - floor(ph1 + 0.5))
            val sq = if (ph2 - floor(ph2) < 0.5) 1.0 else -1.0
            val noise = rnd.nextDouble() * 2 - 1
            val s = (0.45 * saw + 0.25 * sq + 0.2 * noise).coerceIn(-1.0, 1.0)
            out[i] = (s * 0.95 * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    companion object { private const val SAMPLE_RATE = 44100 }
}
