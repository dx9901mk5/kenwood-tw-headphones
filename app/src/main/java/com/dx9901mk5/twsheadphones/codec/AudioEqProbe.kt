package com.dx9901mk5.twsheadphones.codec

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.os.Build
import com.dx9901mk5.twsheadphones.rcsp.HeadphoneManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 一次性唯讀偵測：
 * 1. Android 系統端軟體 EQ（DynamicsProcessing / Equalizer / BassBoost / Virtualizer / LoudnessEnhancer）
 *    與系統已註冊的 AudioEffect（含 OEM 音效如 Dolby / SoundAlive）及目前音訊輸出狀態。
 * 2. 藍牙 A2DP 編碼（LDAC 等）與 CompanionDeviceManager 關聯狀態。
 *
 * 所有 AudioEffect 僅做建立與能力讀取後立刻 release()，不啟用、不改變使用者音訊。
 */
object AudioEqProbe {

    @Volatile
    var lastCodecSummary: String = "-"
        private set

    @Volatile
    var lastSysEqSummary: String = "-"
        private set

    private fun log(msg: String) = HeadphoneManager.note("eqprobe: $msg")

    suspend fun run(context: Context, targetAddress: String?) = withContext(Dispatchers.IO) {
        // 1. 藍牙 A2DP 編碼與 CDM 狀態
        val snap = runCatching {
            CodecController.readSnapshot(context, targetAddress) { log(it) }
        }.getOrNull()

        lastCodecSummary = if (snap == null) {
            "read-error"
        } else {
            buildString {
                append("a2dp=").append(snap.isA2dpConnected)
                append(" cdmSupported=").append(snap.cdmSupported)
                append(" cdmAssociated=").append(snap.isAssociated)
                if (snap.currentCodecName.isNotBlank()) {
                    append(" cur=").append(snap.currentCodecName)
                    if (snap.sampleRateLabel.isNotBlank()) append("/").append(snap.sampleRateLabel)
                    if (snap.bitsLabel.isNotBlank()) append("/").append(snap.bitsLabel)
                    snap.ldacQuality?.let { append("/").append(it.name) }
                }
                if (snap.selectable.isNotEmpty()) {
                    append(" opts=[").append(snap.selectable.joinToString(",") { it.name }).append("]")
                }
                if (!snap.statusNote.isNullOrBlank()) {
                    append(" note=").append(snap.statusNote)
                }
            }
        }
        log("codec summary: $lastCodecSummary")

        // 2. AudioManager 輸出裝置與活躍播放
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            val outTypes = runCatching {
                am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .map { deviceTypeLabel(it.type) }
                    .distinct()
            }.getOrDefault(emptyList())
            val activePlaybacks = runCatching { am.activePlaybackConfigurations.size }.getOrDefault(-1)
            log("audio outputs=${outTypes.joinToString(",")} activePlaybacks=$activePlaybacks musicActive=${am.isMusicActive}")
        }

        // 3. 系統 AudioEffect 清單（確認有無 DynamicsProcessing 與 OEM 音效如 Dolby / SoundAlive）
        runCatching {
            val effects = AudioEffect.queryEffects() ?: emptyArray()
            val interesting = effects.mapNotNull { d ->
                val n = d.name.orEmpty()
                val impl = d.implementor.orEmpty()
                if (n.contains("Dynamic", true) || n.contains("Equalizer", true) ||
                    n.contains("Dolby", true) || n.contains("SoundAlive", true) ||
                    n.contains("DAP", true) || n.contains("Dirac", true) ||
                    n.contains("VAFX", true) || n.contains("Spatial", true)
                ) "$n ($impl)" else null
            }.distinct()
            log("audioEffects total=${effects.size} key=[${interesting.joinToString("; ")}]")
        }.onFailure {
            log("queryEffects failed: ${it.javaClass.simpleName}: ${it.message}")
        }

        // 4. 探測 DynamicsProcessing（API 28+，對應 DXCodecMaster 主力 10 段 PostEq + Limiter）
        val dpResult = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    false, 0,
                    false, 0,
                    true, 10,
                    true
                ).build()
                val dp = DynamicsProcessing(100, 0, cfg)
                try {
                    "OK(id=${dp.id},ch=${dp.channelCount})"
                } finally {
                    runCatching { dp.release() }
                }
            }.getOrElse { "FAIL(${it.javaClass.simpleName}:${it.message})" }
        } else {
            "UNSUPPORTED(SDK<28)"
        }

        // 5. 探測傳統 Equalizer（回退引擎）
        val eqResult = runCatching {
            val eq = Equalizer(0, 0)
            try {
                val bands = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                val freqs = (0 until bands).joinToString("/") { b ->
                    "${eq.getCenterFreq(b.toShort()) / 1000}Hz"
                }
                "OK(bands=$bands,range=${range[0]}..${range[1]}mB,freqs=$freqs)"
            } finally {
                runCatching { eq.release() }
            }
        }.getOrElse { "FAIL(${it.javaClass.simpleName}:${it.message})" }

        // 6. 探測附加音效（BassBoost / Virtualizer / LoudnessEnhancer）
        val bassResult = runCatching {
            val bb = BassBoost(0, 0)
            try { "OK(strength=${bb.strengthSupported})" } finally { runCatching { bb.release() } }
        }.getOrElse { "FAIL(${it.javaClass.simpleName})" }

        val virtResult = runCatching {
            @Suppress("DEPRECATION")
            val v = Virtualizer(0, 0)
            try { "OK(strength=${v.strengthSupported})" } finally { runCatching { v.release() } }
        }.getOrElse { "FAIL(${it.javaClass.simpleName})" }

        val loudResult = runCatching {
            val le = LoudnessEnhancer(0)
            try { "OK" } finally { runCatching { le.release() } }
        }.getOrElse { "FAIL(${it.javaClass.simpleName})" }

        lastSysEqSummary = "DP=$dpResult | EQ=$eqResult | Bass=$bassResult | Virt=$virtResult | Loud=$loudResult"
        log("sysEQ summary: $lastSysEqSummary")
    }

    private fun deviceTypeLabel(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "SPEAKER"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BT_A2DP"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BT_SCO"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "WIRED_HEADSET"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "WIRED_HP"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB_DEV"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB_HS"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "BLE_HS"
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "BLE_SPK"
        else -> "T$type"
    }
}
