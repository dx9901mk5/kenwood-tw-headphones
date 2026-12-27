package com.dx9901mk5.twsheadphones.tuning

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * 乾淨室純音脈衝合成播放器（使用 Android 原生 AudioTrack，零外部依賴）。
 * 用於個人化聽閾測試：音量由極小聲（-54 dB）緩慢階梯上升，並封頂於 -12 dB 保護聽力。
 */
class PureTonePlayer {

    companion object {
        private const val SAMPLE_RATE = 48_000
        private const val PULSE_MS = 260
        private const val GAP_MS = 220
        private const val FADE_MS = 20
        const val START_DB = -54f
        const val MAX_DB = -12f
        const val STEP_DB = 3f
        private const val STEP_INTERVAL_MS = 950L
    }

    @Volatile
    private var track: AudioTrack? = null
    private var job: Job? = null

    /**
     * 以 [freqHz] 開始播放由小聲漸強的脈衝純音。
     * 每升一階呼叫 [onLevelDb] 回報目前音量（dB）；到達上限仍未停止時呼叫 [onReachedMax]。
     */
    fun startRamp(
        scope: CoroutineScope,
        freqHz: Int,
        onLevelDb: (Float) -> Unit,
        onReachedMax: () -> Unit,
    ) {
        stop()
        job = scope.launch(Dispatchers.Default) {
            val pcmUnit = buildPulsePcm(freqHz)
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(pcmUnit.size * 2)

            val audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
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
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            track = audioTrack
            try {
                audioTrack.play()
                var db = START_DB
                val scaled = ShortArray(pcmUnit.size)
                var lastStepAt = System.currentTimeMillis()
                onLevelDb(db)

                while (isActive) {
                    val now = System.currentTimeMillis()
                    if (now - lastStepAt >= STEP_INTERVAL_MS) {
                        lastStepAt = now
                        db += STEP_DB
                        if (db > MAX_DB) {
                            onLevelDb(MAX_DB)
                            onReachedMax()
                            break
                        }
                        onLevelDb(db)
                    }
                    val amp = 10.0.pow(db / 20.0)
                    for (i in pcmUnit.indices) {
                        scaled[i] = (pcmUnit[i] * amp).toInt().coerceIn(-32767, 32767).toShort()
                    }
                    audioTrack.write(scaled, 0, scaled.size)
                    // 脈衝之間留短暫間隔，更易辨識是否聽見
                    delay(GAP_MS.toLong())
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { audioTrack.stop() }
                runCatching { audioTrack.release() }
                if (track === audioTrack) track = null
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        val t = track
        track = null
        if (t != null) {
            runCatching { t.pause() }
            runCatching { t.flush() }
            runCatching { t.stop() }
            runCatching { t.release() }
        }
    }

    /** 產生單段帶淡入淡出包絡的標準化純音（-1..1 對應 Short 全幅）。 */
    private fun buildPulsePcm(freqHz: Int): ShortArray {
        val totalSamples = SAMPLE_RATE * PULSE_MS / 1000
        val fadeSamples = (SAMPLE_RATE * FADE_MS / 1000).coerceAtMost(totalSamples / 3)
        val out = ShortArray(totalSamples)
        val w = 2.0 * PI * freqHz / SAMPLE_RATE
        for (i in 0 until totalSamples) {
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i >= totalSamples - fadeSamples -> (totalSamples - 1 - i).toDouble() / fadeSamples
                else -> 1.0
            }
            out[i] = (sin(w * i) * env * 32000.0).toInt().toShort()
        }
        return out
    }
}
