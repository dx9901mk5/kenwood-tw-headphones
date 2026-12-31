package com.dx9901mk5.twsheadphones.codec

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** 單一可選藍牙編碼項目。 */
data class CodecChoice(
    val typeId: Int,
    val name: String,
    val extendedType: Any? = null,
) {
    val isLdac: Boolean get() = typeId == CodecController.TYPE_LDAC || name.equals("LDAC", ignoreCase = true)
}

/** LDAC 音質／碼率模式（AOSP BluetoothCodecConfig codecSpecific1 定義）。 */
enum class LdacQuality(val specific1: Long) {
    QUALITY_990(1000L),
    BALANCED_660(1001L),
    CONNECTION_330(1002L),
    AUTO_ABR(1003L);

    companion object {
        fun fromSpecific1(v: Long): LdacQuality? = entries.firstOrNull { it.specific1 == v }
    }
}

/** 使用者為特定耳機記憶的編碼、位元深度與 LDAC 碼率模式偏好。 */
data class SavedCodecPref(
    val codecType: Int,
    val codecName: String,
    val bitsPerSample: Int,
    val ldacSpecific1: Long,
)

/** 藍牙 A2DP 編碼目前狀態快照。 */
data class CodecSnapshot(
    val deviceName: String = "",
    val deviceAddress: String = "",
    val isA2dpConnected: Boolean = false,
    val isAssociated: Boolean = false,
    val cdmSupported: Boolean = false,
    val currentCodecType: Int = -1,
    val currentCodecName: String = "",
    val sampleRateLabel: String = "",
    val bitsLabel: String = "",
    val currentBitsMask: Int = BluetoothCodecConfig.BITS_PER_SAMPLE_NONE,
    val ldacQuality: LdacQuality? = null,
    val selectable: List<CodecChoice> = emptyList(),
    val statusNote: String? = null,
) {
    val isLdacActive: Boolean
        get() = currentCodecType == CodecController.TYPE_LDAC || currentCodecName.equals("LDAC", ignoreCase = true)
}

/**
 * 藍牙 A2DP 編碼顯示與免 Shizuku 切換引擎（精簡沿用自 DXCodecMaster）。
 * 透過 CompanionDeviceManager 關聯後，直接呼叫 BluetoothA2dp.getCodecStatus / setCodecConfigPreference。
 */
@SuppressLint("MissingPermission")
object CodecController {

    const val TYPE_SBC = 0
    const val TYPE_AAC = 1
    const val TYPE_APTX = 2
    const val TYPE_APTX_HD = 3
    const val TYPE_LDAC = 4
    const val TYPE_LC3 = 5
    const val TYPE_OPUS = 6

    private const val CODEC_PRIORITY_HIGHEST = 1_000_000
    private const val PREF_CODEC = "codec_prefs"

    @Volatile
    private var cachedA2dp: BluetoothA2dp? = null

    fun isAutoRestoreEnabled(context: Context): Boolean =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("auto_restore", true)

    fun savePreference(
        context: Context,
        address: String?,
        codecType: Int,
        codecName: String,
        bitsPerSample: Int,
        ldacSpecific1: Long,
    ) {
        if (address.isNullOrBlank()) return
        val key = address.uppercase()
        context.getSharedPreferences(PREF_CODEC, Context.MODE_PRIVATE).edit()
            .putInt("${key}#type", codecType)
            .putString("${key}#name", codecName)
            .putInt("${key}#bits", bitsPerSample)
            .putLong("${key}#ldac_q", ldacSpecific1)
            .apply()
    }

    fun loadPreference(context: Context, address: String?): SavedCodecPref? {
        if (address.isNullOrBlank()) return null
        val key = address.uppercase()
        val p = context.getSharedPreferences(PREF_CODEC, Context.MODE_PRIVATE)
        if (!p.contains("${key}#type")) return null
        return SavedCodecPref(
            codecType = p.getInt("${key}#type", -1),
            codecName = p.getString("${key}#name", "").orEmpty(),
            bitsPerSample = p.getInt("${key}#bits", BluetoothCodecConfig.BITS_PER_SAMPLE_NONE),
            ldacSpecific1 = p.getLong("${key}#ldac_q", LdacQuality.AUTO_ABR.specific1),
        )
    }

    /**
     * 連上耳機後自動檢查並切換回上次記憶的編碼、位元深度與 LDAC 碼率模式。
     * 回傳已自動切換的描述字串；不需切換或條件不足時回傳 null。
     */
    suspend fun autoRestoreIfNeeded(
        context: Context,
        targetAddress: String?,
        onLog: (String) -> Unit = {},
    ): String? {
        if (!isAutoRestoreEnabled(context)) return null
        val snap = readSnapshot(context, targetAddress, onLog)
        if (!snap.isA2dpConnected || snap.deviceAddress.isBlank()) return null
        val saved = loadPreference(context, snap.deviceAddress) ?: return null
        val choice = snap.selectable.firstOrNull {
            it.typeId == saved.codecType || it.name.equals(saved.codecName, ignoreCase = true)
        } ?: return null

        val desiredQ = if (choice.isLdac) LdacQuality.fromSpecific1(saved.ldacSpecific1) ?: LdacQuality.AUTO_ABR else null
        val desiredBits = if (choice.isLdac) saved.bitsPerSample else BluetoothCodecConfig.BITS_PER_SAMPLE_NONE

        val codecSame = snap.currentCodecType == choice.typeId && snap.currentCodecName.equals(choice.name, ignoreCase = true)
        val qSame = !choice.isLdac || snap.ldacQuality == desiredQ
        val bitsSame = !choice.isLdac || desiredBits == BluetoothCodecConfig.BITS_PER_SAMPLE_NONE || (snap.currentBitsMask and desiredBits) != 0
        if (codecSame && qSame && bitsSame) return null

        val res = applyCodec(
            context = context,
            targetAddress = snap.deviceAddress,
            choice = choice,
            ldacQuality = desiredQ,
            bitsPerSample = desiredBits,
            onLog = onLog,
        )
        return if (res.isSuccess) {
            val bitsLabel = formatBits(desiredBits)
            val desc = listOf(choice.name, bitsLabel).filter { it.isNotBlank() }.joinToString(" ")
            onLog("codec auto-restore: $desc -> OK")
            desc
        } else {
            null
        }
    }

    private fun getA2dpProxy(context: Context): BluetoothA2dp? {
        cachedA2dp?.let { return it }
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return null
        val adapter = bm.adapter ?: return null
        if (!adapter.isEnabled) return null

        val latch = CountDownLatch(1)
        val ref = AtomicReference<BluetoothA2dp?>(null)
        try {
            adapter.getProfileProxy(context.applicationContext, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
                    if (profile == BluetoothProfile.A2DP && proxy is BluetoothA2dp) {
                        cachedA2dp = proxy
                        ref.set(proxy)
                    }
                    latch.countDown()
                }

                override fun onServiceDisconnected(profile: Int) {
                    if (profile == BluetoothProfile.A2DP) cachedA2dp = null
                }
            }, BluetoothProfile.A2DP)
            latch.await(1500, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
        }
        return ref.get() ?: cachedA2dp
    }

    private fun resolveDevice(a2dp: BluetoothA2dp, targetAddress: String?): BluetoothDevice? {
        val connected = try {
            a2dp.connectedDevices
        } catch (_: Throwable) {
            emptyList()
        }
        if (!targetAddress.isNullOrBlank()) {
            connected.firstOrNull { it.address.equals(targetAddress, ignoreCase = true) }?.let { return it }
        }
        try {
            val active = BluetoothA2dp::class.java.getMethod("getActiveDevice").invoke(a2dp) as? BluetoothDevice
            if (active != null) return active
        } catch (_: Throwable) {
        }
        return connected.firstOrNull()
    }

    suspend fun readSnapshot(
        context: Context,
        targetAddress: String? = null,
        onLog: (String) -> Unit = {},
    ): CodecSnapshot = withContext(Dispatchers.IO) {
        val cdmSupported = CdmHelper.isSupported(context)
        val a2dp = getA2dpProxy(context)
        if (a2dp == null) {
            return@withContext CodecSnapshot(
                cdmSupported = cdmSupported,
                statusNote = "A2DP proxy unavailable",
            )
        }
        val device = resolveDevice(a2dp, targetAddress)
        if (device == null) {
            val addr = targetAddress.orEmpty()
            return@withContext CodecSnapshot(
                deviceAddress = addr,
                isA2dpConnected = false,
                isAssociated = CdmHelper.isAssociated(context, addr),
                cdmSupported = cdmSupported,
            )
        }

        val addr = device.address.orEmpty()
        val name = try {
            device.name ?: addr
        } catch (_: Throwable) {
            addr
        }
        val associated = CdmHelper.isAssociated(context, addr)

        val statusResult = getCodecStatusDirect(a2dp, device)
        val status = statusResult.getOrNull()
        if (status == null) {
            val err = statusResult.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
            onLog("codec read: failed (cdm=$associated) ${err ?: "null"}")
            return@withContext CodecSnapshot(
                deviceName = name,
                deviceAddress = addr,
                isA2dpConnected = true,
                isAssociated = associated,
                cdmSupported = cdmSupported,
                statusNote = err,
            )
        }

        val current = status.codecConfig
        val currentType = current?.codecType ?: -1
        val currentName = current?.let { formatCodecName(it) }.orEmpty()
        val sampleRate = current?.let { formatSampleRate(it.sampleRate) }.orEmpty()
        val currentBits = current?.bitsPerSample ?: BluetoothCodecConfig.BITS_PER_SAMPLE_NONE
        val bits = current?.let { formatBits(it.bitsPerSample) }.orEmpty()
        val ldacQ = if (current != null && (currentType == TYPE_LDAC || currentName.equals("LDAC", true))) {
            LdacQuality.fromSpecific1(current.codecSpecific1)
        } else null

        val seen = LinkedHashSet<String>()
        val selectable = mutableListOf<CodecChoice>()
        (status.codecsSelectableCapabilities ?: emptyList()).forEach { cap ->
            val label = formatCodecName(cap)
            if (label.isNotBlank() && seen.add(label.uppercase())) {
                selectable += CodecChoice(
                    typeId = cap.codecType,
                    name = label,
                    extendedType = extractExtendedCodecType(cap),
                )
            }
        }
        // LDAC 優先排最前，方便一鍵切換
        selectable.sortWith(compareBy<CodecChoice> { !it.isLdac }.thenBy { it.typeId })

        onLog("codec read: $currentName $sampleRate $bits (cdm=$associated, options=${selectable.joinToString("/") { it.name }})")
        CodecSnapshot(
            deviceName = name,
            deviceAddress = addr,
            isA2dpConnected = true,
            isAssociated = associated,
            cdmSupported = cdmSupported,
            currentCodecType = currentType,
            currentCodecName = currentName,
            sampleRateLabel = sampleRate,
            bitsLabel = bits,
            currentBitsMask = currentBits,
            ldacQuality = ldacQ,
            selectable = selectable,
        )
    }

    suspend fun applyCodec(
        context: Context,
        targetAddress: String?,
        choice: CodecChoice,
        ldacQuality: LdacQuality? = null,
        bitsPerSample: Int = BluetoothCodecConfig.BITS_PER_SAMPLE_NONE,
        onLog: (String) -> Unit = {},
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val a2dp = getA2dpProxy(context)
            ?: return@withContext Result.failure(IllegalStateException("A2DP proxy unavailable"))
        val device = resolveDevice(a2dp, targetAddress)
            ?: return@withContext Result.failure(IllegalStateException("No connected A2DP device"))

        val specific1 = if (choice.isLdac) (ldacQuality ?: LdacQuality.AUTO_ABR).specific1 else 0L
        val bitsMask = if (choice.isLdac) bitsPerSample else BluetoothCodecConfig.BITS_PER_SAMPLE_NONE
        val config = buildCodecConfig(
            codecType = choice.typeId,
            extendedType = choice.extendedType,
            bitsPerSample = bitsMask,
            codecSpecific1 = specific1,
        ) ?: return@withContext Result.failure(IllegalStateException("Cannot build BluetoothCodecConfig"))

        val res = setCodecConfigDirect(a2dp, device, config)
        if (res.isSuccess) {
            onLog("codec set: ${choice.name} (q=$specific1, bits=$bitsMask) -> OK")
        } else {
            val e = res.exceptionOrNull()
            onLog("codec set: ${choice.name} (q=$specific1, bits=$bitsMask) -> FAILED (${e?.javaClass?.simpleName}: ${e?.message})")
        }
        res
    }

    private fun getCodecStatusDirect(a2dp: BluetoothA2dp, device: BluetoothDevice): Result<BluetoothCodecStatus?> = try {
        val m = BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java)
        Result.success(m.invoke(a2dp, device) as? BluetoothCodecStatus)
    } catch (t: Throwable) {
        val cause = (t as? InvocationTargetException)?.targetException ?: t
        Result.failure(cause)
    }

    private fun setCodecConfigDirect(
        a2dp: BluetoothA2dp,
        device: BluetoothDevice,
        config: BluetoothCodecConfig,
    ): Result<Unit> = try {
        val m = BluetoothA2dp::class.java.getMethod(
            "setCodecConfigPreference",
            BluetoothDevice::class.java,
            BluetoothCodecConfig::class.java,
        )
        m.invoke(a2dp, device, config)
        Result.success(Unit)
    } catch (t: Throwable) {
        val cause = (t as? InvocationTargetException)?.targetException ?: t
        Result.failure(cause)
    }

    private fun buildCodecConfig(
        codecType: Int,
        extendedType: Any?,
        bitsPerSample: Int,
        codecSpecific1: Long,
    ): BluetoothCodecConfig? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val builder = BluetoothCodecConfig.Builder()
                var usedExt = false
                if (Build.VERSION.SDK_INT >= 34 && extendedType != null) {
                    try {
                        val m = BluetoothCodecConfig.Builder::class.java.getMethod(
                            "setExtendedCodecType",
                            extendedType.javaClass,
                        )
                        m.invoke(builder, extendedType)
                        usedExt = true
                    } catch (_: Throwable) {
                    }
                }
                if (!usedExt) builder.setCodecType(codecType)
                return builder
                    .setCodecPriority(CODEC_PRIORITY_HIGHEST)
                    .setSampleRate(BluetoothCodecConfig.SAMPLE_RATE_NONE)
                    .setBitsPerSample(bitsPerSample)
                    .setChannelMode(BluetoothCodecConfig.CHANNEL_MODE_NONE)
                    .setCodecSpecific1(codecSpecific1)
                    .build()
            } catch (_: Throwable) {
            }
        }
        return try {
            val ctor = BluetoothCodecConfig::class.java.getConstructor(
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
            )
            ctor.newInstance(
                codecType,
                CODEC_PRIORITY_HIGHEST,
                0,
                bitsPerSample,
                0,
                codecSpecific1,
                0L,
                0L,
                0L,
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractExtendedCodecType(cfg: BluetoothCodecConfig): Any? {
        if (Build.VERSION.SDK_INT < 34) return null
        return try {
            BluetoothCodecConfig::class.java.getMethod("getExtendedCodecType").invoke(cfg)
        } catch (_: Throwable) {
            null
        }
    }

    private fun formatCodecName(cfg: BluetoothCodecConfig): String {
        extractExtendedCodecType(cfg)?.let { ext ->
            try {
                val n = ext.javaClass.getMethod("getCodecName").invoke(ext) as? String
                if (!n.isNullOrBlank()) return normalizeName(n)
            } catch (_: Throwable) {
            }
        }
        try {
            val n = BluetoothCodecConfig::class.java.getMethod("getCodecName").invoke(cfg) as? String
            if (!n.isNullOrBlank() && !n.startsWith("INVALID", true)) return normalizeName(n)
        } catch (_: Throwable) {
        }
        return when (cfg.codecType) {
            TYPE_SBC -> "SBC"
            TYPE_AAC -> "AAC"
            TYPE_APTX -> "aptX"
            TYPE_APTX_HD -> "aptX HD"
            TYPE_LDAC -> "LDAC"
            TYPE_LC3 -> "LC3"
            TYPE_OPUS -> "Opus"
            else -> "Codec #${cfg.codecType}"
        }
    }

    private fun normalizeName(raw: String): String = when (raw.trim().uppercase()) {
        "APTX" -> "aptX"
        "APTX HD", "APTX_HD" -> "aptX HD"
        "APTX ADAPTIVE", "APTX_ADAPTIVE" -> "aptX Adaptive"
        "OPUS" -> "Opus"
        else -> raw.trim()
    }

    private fun formatSampleRate(mask: Int): String = when {
        mask and BluetoothCodecConfig.SAMPLE_RATE_192000 != 0 -> "192 kHz"
        mask and BluetoothCodecConfig.SAMPLE_RATE_176400 != 0 -> "176.4 kHz"
        mask and BluetoothCodecConfig.SAMPLE_RATE_96000 != 0 -> "96 kHz"
        mask and BluetoothCodecConfig.SAMPLE_RATE_88200 != 0 -> "88.2 kHz"
        mask and BluetoothCodecConfig.SAMPLE_RATE_48000 != 0 -> "48 kHz"
        mask and BluetoothCodecConfig.SAMPLE_RATE_44100 != 0 -> "44.1 kHz"
        else -> ""
    }

    private fun formatBits(mask: Int): String = when {
        mask and BluetoothCodecConfig.BITS_PER_SAMPLE_32 != 0 -> "32-bit"
        mask and BluetoothCodecConfig.BITS_PER_SAMPLE_24 != 0 -> "24-bit"
        mask and BluetoothCodecConfig.BITS_PER_SAMPLE_16 != 0 -> "16-bit"
        else -> ""
    }
}
