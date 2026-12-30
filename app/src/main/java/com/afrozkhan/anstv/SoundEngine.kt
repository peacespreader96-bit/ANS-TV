package com.afrozkhan.anstv

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Zero-asset synthesized PS5 / tvOS style audio engine using native SoundPool:
 * - Warm cinematic chord swell for "WELCOME BOSS" boot & wake splash
 * - Crisp subtle tactile tick for D-pad tile navigation
 * - Soft crystalline chime for app launch / confirmation
 */
class SoundEngine(
    private val context: Context,
    private val prefs: PrefsStore
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val soundPool: SoundPool

    @Volatile private var bootSoundId = 0
    @Volatile private var tickSoundId = 0
    @Volatile private var confirmSoundId = 0
    @Volatile private var ready = false

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()

        executor.execute {
            runCatching {
                val dir = File(context.cacheDir, "ans_sfx").apply { mkdirs() }
                val bootFile = File(dir, "boot_swell.wav")
                val tickFile = File(dir, "dpad_tick.wav")
                val confirmFile = File(dir, "confirm.wav")

                if (!bootFile.exists() || bootFile.length() == 0L) {
                    bootFile.writeBytes(synthesizeBootSwellWav())
                }
                if (!tickFile.exists() || tickFile.length() == 0L) {
                    tickFile.writeBytes(synthesizeTickWav())
                }
                if (!confirmFile.exists() || confirmFile.length() == 0L) {
                    confirmFile.writeBytes(synthesizeConfirmWav())
                }

                bootSoundId = soundPool.load(bootFile.absolutePath, 1)
                tickSoundId = soundPool.load(tickFile.absolutePath, 1)
                confirmSoundId = soundPool.load(confirmFile.absolutePath, 1)
                ready = true
            }
        }
    }

    fun playBootSwell() {
        if (!prefs.soundEnabled || !ready || bootSoundId == 0) return
        soundPool.play(bootSoundId, 0.72f, 0.72f, 2, 0, 1.0f)
    }

    fun playTick() {
        if (!prefs.soundEnabled || !ready || tickSoundId == 0) return
        soundPool.play(tickSoundId, 0.32f, 0.32f, 1, 0, 1.0f)
    }

    fun playConfirm() {
        if (!prefs.soundEnabled || !ready || confirmSoundId == 0) return
        soundPool.play(confirmSoundId, 0.50f, 0.50f, 1, 0, 1.0f)
    }

    fun release() {
        executor.shutdownNow()
        runCatching { soundPool.release() }
    }

    private fun synthesizeBootSwellWav(): ByteArray {
        val sampleRate = 22050
        val durationSec = 1.65
        val count = (sampleRate * durationSec).toInt()
        val pcm = ShortArray(count)
        // Lush Dmaj9 ambient chord: D2(73.4), A2(110), F#3(185), A3(220), D4(293.7), E4(329.6)
        val freqs = doubleArrayOf(73.42, 110.0, 185.0, 220.0, 293.66, 329.63)
        val weights = doubleArrayOf(0.28, 0.24, 0.16, 0.15, 0.11, 0.08)

        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val attack = (t / 0.26).coerceAtMost(1.0)
            val release = exp(-((t - 0.22).coerceAtLeast(0.0)) * 2.1)
            val env = attack * release
            var sample = 0.0
            for (k in freqs.indices) {
                val drift = 1.0 + 0.002 * sin(2.0 * PI * 1.4 * t + k)
                sample += weights[k] * sin(2.0 * PI * freqs[k] * drift * t)
            }
            pcm[i] = (sample * env * 28000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return encodeMono16Wav(pcm, sampleRate)
    }

    private fun synthesizeTickWav(): ByteArray {
        val sampleRate = 22050
        val count = (sampleRate * 0.028).toInt()
        val pcm = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 155.0)
            val s = 0.65 * sin(2.0 * PI * 860.0 * t) + 0.35 * sin(2.0 * PI * 1720.0 * t)
            pcm[i] = (s * env * 20000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return encodeMono16Wav(pcm, sampleRate)
    }

    private fun synthesizeConfirmWav(): ByteArray {
        val sampleRate = 22050
        val count = (sampleRate * 0.11).toInt()
        val pcm = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = (t / 0.008).coerceAtMost(1.0) * exp(-t * 28.0)
            val s = 0.55 * sin(2.0 * PI * 587.33 * t) + 0.45 * sin(2.0 * PI * 880.0 * t)
            pcm[i] = (s * env * 22000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return encodeMono16Wav(pcm, sampleRate)
    }

    private fun encodeMono16Wav(pcm: ShortArray, sampleRate: Int): ByteArray {
        val dataSize = pcm.size * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(1) // Mono
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray())
        header.putInt(dataSize)
        out.write(header.array())

        val body = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (s in pcm) body.putShort(s)
        out.write(body.array())
        return out.toByteArray()
    }
}
