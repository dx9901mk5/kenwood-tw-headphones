package com.dx9901mk5.twsheadphones.rcsp

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.dx9901mk5.twsheadphones.codec.CodecController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** 已配對清單中的一台裝置。 */
data class FoundDevice(val name: String, val address: String, val audio: Boolean)

/** 耳機回報的曾配對裝置（唯讀，來自 0x00FF 類型 0x11；絕不寫入診斷紀錄或回報信）。 */
data class PairedHost(val name: String, val address: String, val status: Int) {
    val connected: Boolean get() = status == 2
}

enum class LinkState { DISCONNECTED, CONNECTING, CONNECTED, FAILED }

enum class NoiseMode { OFF, ANC, TRANSPARENT }

/** 電量（-1 表示未知）。agent 是與手機連線的那一耳，partner 是另一耳。 */
data class Battery(
    val agent: Int = -1,
    val partner: Int = -1,
    val case: Int = -1,
    /** agent 是否為右耳；null 表示耳機沒有回報左右。 */
    val agentIsRight: Boolean? = null,
)

data class HeadphoneState(
    val link: LinkState = LinkState.DISCONNECTED,
    val deviceName: String = "",
    val deviceAddress: String = "",
    val found: List<FoundDevice> = emptyList(),
    val battery: Battery = Battery(),
    /** 耳機回報的原始噪音模式代碼；null 表示尚未讀到。 */
    val filter: Int? = null,
    /** 耳機回報的噪音類型（達發定義：1 前饋、4 通透、5 全自適應降噪…）；-1 表示沒有回報。 */
    val noiseType: Int = -1,
    /** 從耳機學到的通透代碼；null 表示還沒學到，此時不會送出通透指令。 */
    val transparentFilter: Int? = null,
    /** 與通透代碼一起學到的類型；-1 表示未知。 */
    val transparentType: Int = -1,
    val eqPreset: Int? = null,
    /** 使用中的自訂 EQ 組別（0 起算）；null 表示使用內建音效。 */
    val customEq: Int? = null,
    /** 是否讀到原廠調音；false 時自訂 EQ 無法保留原廠音色。 */
    val hasTuning: Boolean = false,
    /** 耳機回報的曾配對裝置清單（唯讀，不寫入 log）。 */
    val pairedHosts: List<PairedHost> = emptyList(),
    val lastError: String? = null,
) {
    val mode: NoiseMode?
        get() = when {
            filter == null -> null
            filter == 0 -> NoiseMode.OFF
            isTransparent(filter, noiseType) -> NoiseMode.TRANSPARENT
            else -> NoiseMode.ANC
        }
}

/** 達發的通透類型：4 通透、6 混合、7 反饋、8 自適應、9 鮮明。 */
private val TRANSPARENT_TYPES = setOf(4, 6, 7, 8, 9)

private fun isTransparent(filter: Int, type: Int) = filter > 4 || (filter > 0 && type in TRANSPARENT_TYPES)

/**
 * 透過經典藍牙 RFCOMM 以達發 RACE 協定控制耳機：電量、降噪／通透／關閉。
 * 不含韌體升級，也不送出任何寫入儲存區的指令；自訂 EQ 只改耳機記憶體。[log] 為診斷紀錄。
 */
@SuppressLint("MissingPermission")
object HeadphoneManager {

    private val RACE_UUID: UUID = UUID.fromString("00000000-0000-0000-0099-aabbccddeeff")

    /** KENWOOD 自訂通知：<類型 功能編號 值…>；類型 03 為數值變更，類型 11 為曾配對裝置清單（含名稱與位址）。 */
    private const val ID_VENDOR = 0x00FF
    private const val VENDOR_VALUE = 0x03
    private const val VENDOR_PAIRED_LIST = 0x11
    private const val PAIRED_ENTRY_SIZE = 39
    private const val VENDOR_SOUND_MODE = 19
    private const val VENDOR_NOISE_MODE = 34
    private const val ID_CASE_BATTERY = 0x0040
    private const val ID_STATUS = 0x0901
    private const val ID_SELECT = 0x0900
    private const val ID_NV_READ = 0x0A00
    private const val ID_LIVE_EQ = 0x0E03
    private const val NV_CHIP_NAME = 0x1002
    private const val NV_SOUND_LIST = 0xE402
    private const val EQ_SUFFIX = "#eq"
    private const val ID_AGENT_SIDE = 0x0CD4
    private const val ID_BATTERY = 0x0CD6
    private const val ID_RELAY_LIST = 0x0D00
    private const val ID_RELAY = 0x0D01
    private const val ID_ANC = 0x0E06
    private const val MODULE_EQ = 0
    private const val MODULE_ANC = 5
    private const val PREF = "noise_filters"
    private const val TYPE_SUFFIX = "#type"
    private const val MODE_SUFFIX = "#last_mode"

    /** GLASS Core Pro 原廠的降噪為代碼 1、類型 5（全自適應）；其他類型會降低效果，只在被拒絕時備用。 */
    private const val ANC_FILTER = 1
    private val ANC_TYPES = listOf(0x05, 0x01)

    /** 已在實機確認過通透代碼與類型的機型；其他機型仍要先從耳機學到。 */
    private const val KNOWN_MODEL = "KENWOOD GLASS Core Pro"
    private const val KNOWN_TRANSPARENT_FILTER = 5
    private const val KNOWN_TRANSPARENT_TYPE = 6

    private val _state = MutableStateFlow(HeadphoneState())
    val state: StateFlow<HeadphoneState> = _state

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var appContext: Context? = null
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    /** 一次連線的所有狀態；換耳機時整個丟棄，舊連線的事件就不會影響新的。 */
    private class Session(val target: SavedDevice) {
        @Volatile var socket: BluetoothSocket? = null
        @Volatile var partnerId: Int? = null
        @Volatile var lastStatus: String? = null
        /** 尚可嘗試的 type 位元組；耳機拒絕時換下一個。 */
        @Volatile var pendingTypes: List<Int> = emptyList()
        @Volatile var pendingFilter = 0
        /** 等待中的讀取／等化器回覆；兩者的回覆都不帶編號，所以一次只送一個。 */
        @Volatile var nvReply: CompletableDeferred<RaceFrame>? = null
        @Volatile var eqReply: CompletableDeferred<RaceFrame>? = null
        /** 原廠各組內建音效的曲線（1 起算），讀取完成（或失敗）後才有值。 */
        val tuning = CompletableDeferred<Map<Int, Peq.Curve>>()
        /** 目前使用中的自訂 EQ 增益（切換內建音效時用來自動重新疊加）。 */
        @Volatile var activeGains: List<Int>? = null
        val eqLock = Mutex()
        var job: Job? = null
    }

    @Volatile private var session: Session? = null

    private fun log(msg: String) {
        val line = synchronized(timeFmt) { timeFmt.format(Date()) } + " " + msg
        _log.update { (it + line).takeLast(400) }
    }

    /** 供其他元件（例如晶片偵測）寫入同一份診斷紀錄。 */
    fun note(msg: String) = log(msg)

    fun clearLog() {
        _log.value = emptyList()
    }

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun adapter() =
        (appContext?.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** 列出系統已配對的裝置，音訊裝置排前面。 */
    fun loadBonded() {
        runCatching {
            val list = adapter()?.bondedDevices.orEmpty().map {
                FoundDevice(
                    it.name ?: it.address, it.address,
                    it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO,
                )
            }.sortedByDescending { it.audio }
            _state.update { it.copy(found = list) }
        }.onFailure { log("loadBonded failed: ${it.message}") }
    }

    /** 連到指定耳機；若已連著另一支會直接切換。 */
    fun connect(target: SavedDevice) {
        closeSession()
        val s = Session(target)
        session = s
        val learned = loadPref(target.address, 1)
        val known = target.name.trim().equals(KNOWN_MODEL, ignoreCase = true)
        _state.update {
            HeadphoneState(
                link = LinkState.CONNECTING,
                deviceName = target.name,
                deviceAddress = target.address,
                found = it.found,
                transparentFilter = learned ?: KNOWN_TRANSPARENT_FILTER.takeIf { known },
                transparentType = when {
                    learned != null -> loadPref(target.address + TYPE_SUFFIX, 0) ?: -1
                    known -> KNOWN_TRANSPARENT_TYPE
                    else -> -1
                },
            )
        }
        log("connect ${target.name} [${target.address}]")
        s.job = scope.launch { runSession(s) }
    }

    fun disconnect() {
        log("disconnect")
        closeSession()
        _state.update { HeadphoneState(found = it.found) }
    }

    private fun closeSession() {
        val old = session ?: return
        session = null
        old.job?.cancel()
        runCatching { old.socket?.close() }
    }

    private suspend fun runSession(s: Session) {
        try {
            val device = adapter()?.getRemoteDevice(s.target.address) ?: throw IOException("Bluetooth is off")
            val socket = openSocket(s, device)
            if (session !== s) {
                socket.close()
                return
            }
            log("connected")
            _state.update { it.copy(link = LinkState.CONNECTED, lastError = null) }
            val poll = scope.launch {
                readAll(s)
                loadTuning(s)
                restoreCustomEq(s)
                restoreNoiseMode(s)
                restoreCodec(s)
                // 使用者在耳機上觸控切換時，部分機型不會主動通知，所以定時讀取模式
                while (isActive && session === s) {
                    // 等待使用者用觸控切到通透時讀快一點，才不會漏掉
                    delay(if (_state.value.transparentFilter == null) 1_000 else 3_000)
                    send(s, RaceFrame.command(ID_STATUS, MODULE_ANC, 0), quiet = true)
                }
            }
            try {
                val parser = RaceParser()
                val chunk = ByteArray(1024)
                val input = socket.inputStream
                while (session === s) {
                    val n = input.read(chunk)
                    if (n < 0) throw IOException("closed by headphones")
                    parser.feed(chunk, n).forEach { handle(s, it) }
                }
            } finally {
                poll.cancel()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // 使用者主動斷線或切換時 session 已不是自己，不需回報錯誤
            if (session === s) {
                val wasUp = _state.value.link == LinkState.CONNECTED
                log("link lost: ${e.javaClass.simpleName}: ${e.message}")
                closeSession()
                _state.update {
                    HeadphoneState(
                        link = if (wasUp) LinkState.DISCONNECTED else LinkState.FAILED,
                        deviceName = it.deviceName,
                        deviceAddress = it.deviceAddress,
                        found = it.found,
                        lastError = e.message,
                    )
                }
            }
        }
    }

    /** RFCOMM 第一次常因耳機忙碌失敗，隔一秒再試一次。 */
    private suspend fun openSocket(s: Session, device: BluetoothDevice): BluetoothSocket {
        var error: IOException? = null
        repeat(2) { attempt ->
            if (attempt > 0) delay(1_000)
            val socket = device.createRfcommSocketToServiceRecord(RACE_UUID)
            s.socket = socket
            // connect() 不理會協程取消，逾時以關閉 socket 中斷
            val watchdog = scope.launch {
                delay(12_000)
                runCatching { socket.close() }
            }
            try {
                socket.connect()
                return socket
            } catch (e: IOException) {
                log("open attempt ${attempt + 1}: ${e.message}")
                runCatching { socket.close() }
                error = e
            } finally {
                watchdog.cancel()
            }
        }
        throw error ?: IOException("connect failed")
    }

    private fun send(s: Session, frame: RaceFrame, quiet: Boolean = false) {
        if (!quiet) log(if (frame.payload.size > 32) "> %04X (%d bytes)".format(frame.id, frame.payload.size) else "> $frame")
        try {
            val out = s.socket?.outputStream ?: return
            synchronized(s) {
                out.write(frame.encode())
                out.flush()
            }
        } catch (e: IOException) {
            log("send failed: ${e.message}")
        }
    }

    /** 重新讀取全部狀態（只有讀取指令）。 */
    fun refreshAll() {
        val s = session ?: return
        scope.launch { readAll(s) }
    }

    private suspend fun readAll(s: Session) {
        s.lastStatus = null
        listOf(
            RaceFrame.command(ID_AGENT_SIDE),
            RaceFrame.command(ID_BATTERY, 0),
            RaceFrame.command(ID_BATTERY, 1),
            RaceFrame.command(ID_CASE_BATTERY),
            RaceFrame.command(ID_STATUS, MODULE_ANC, 0),
            RaceFrame.command(ID_STATUS, MODULE_EQ, 0),
            RaceFrame.command(ID_RELAY_LIST),
        ).forEach {
            if (session !== s) return
            send(s, it)
            delay(200)
        }
    }

    /** 切換噪音模式。通透代碼必須先從耳機學到，否則不送指令並回傳 false。 */
    fun setMode(mode: NoiseMode): Boolean {
        val s = session ?: return false
        if (_state.value.link != LinkState.CONNECTED) return false
        when (mode) {
            NoiseMode.OFF -> {
                s.pendingTypes = emptyList()
                sendNoise(s, 0x00, 0x0B)
            }
            NoiseMode.ANC -> setFilter(s, ANC_FILTER, ANC_TYPES)
            NoiseMode.TRANSPARENT -> {
                val f = _state.value.transparentFilter ?: return false
                val learned = _state.value.transparentType
                // 耳機自己回報過類型就只用那一個；沒有回報類型的機型才逐一嘗試
                setFilter(s, f, if (learned >= 0) listOf(learned) else listOf(0x04, 0x00, 0x01))
            }
        }
        prefs()?.edit()?.putString(s.target.address + MODE_SUFFIX, mode.name)?.apply()
        return true
    }

    /** 連上耳機後自動恢復上次記憶的噪音控制模式（降噪／通透／關閉）。 */
    private suspend fun restoreNoiseMode(s: Session) {
        val context = appContext ?: return
        if (!CodecController.isAutoRestoreEnabled(context)) return
        val savedName = prefs()?.getString(s.target.address + MODE_SUFFIX, null) ?: return
        val targetMode = runCatching { NoiseMode.valueOf(savedName) }.getOrNull() ?: return
        if (session !== s || _state.value.mode == targetMode) return
        delay(250)
        if (session !== s || _state.value.mode == targetMode) return
        if (setMode(targetMode)) {
            log("auto-restore noise mode: $targetMode")
        }
    }

    /** 連上耳機後自動恢復上次記憶的藍牙編碼、位元深度與 LDAC 碼率模式。 */
    private suspend fun restoreCodec(s: Session) {
        val context = appContext ?: return
        if (!CodecController.isAutoRestoreEnabled(context)) return
        delay(500)
        if (session !== s) return
        CodecController.autoRestoreIfNeeded(context, s.target.address) { log(it) }
    }

    private fun setFilter(s: Session, filter: Int, types: List<Int>) {
        s.pendingFilter = filter
        s.pendingTypes = types.drop(1)
        sendNoise(s, 0x00, 0x0A, filter, types.first())
    }

    /** 切換耳機內建音效；若目前有啟用自訂 EQ，會改以新選的內建音效曲線為底重新疊加。 */
    fun setEqPreset(index: Int) {
        val s = session ?: return
        if (_state.value.link != LinkState.CONNECTED) return
        scope.launch {
            s.eqLock.withLock {
                val now = _state.value
                val activeSlot = now.customEq
                val activeGains = s.activeGains
                send(s, RaceFrame.command(ID_SELECT, MODULE_EQ, 0, index))
                delay(300)
                send(s, RaceFrame.command(ID_STATUS, MODULE_EQ, 0))
                _state.update { it.copy(eqPreset = index) }
                if (activeSlot != null && activeGains != null) {
                    delay(150)
                    sendCustomEqLocked(s, activeSlot, activeGains, index)
                }
            }
        }
    }

    /** 關閉自訂 EQ，還原為目前選中的純內建音效。 */
    fun disableCustomEq() {
        val s = session ?: return
        if (_state.value.link != LinkState.CONNECTED) return
        scope.launch {
            s.eqLock.withLock {
                val index = _state.value.eqPreset ?: 1
                clearCustomEq(s)
                // 重選同一個音效時耳機可能不會重新載入，先切到隔壁再切回來
                send(s, RaceFrame.command(ID_SELECT, MODULE_EQ, 0, if (index == 1) 2 else 1))
                delay(300)
                send(s, RaceFrame.command(ID_SELECT, MODULE_EQ, 0, index))
                delay(300)
                send(s, RaceFrame.command(ID_STATUS, MODULE_EQ, 0))
            }
        }
    }

    /** 套用自訂 EQ：疊加在目前選中的內建音效曲線上，即時生效、不寫入耳機儲存區。 */
    fun applyCustomEq(slot: Int, gains: List<Int>) {
        val s = session ?: return
        if (_state.value.link != LinkState.CONNECTED) return
        scope.launch {
            s.eqLock.withLock {
                sendCustomEqLocked(s, slot, gains, _state.value.eqPreset)
            }
        }
    }

    /** 個人化測試用即時試聽：只送 0x0E03 到耳機記憶體，不改動目前選中的自訂組別與儲存紀錄。 */
    fun previewCustomEq(gains: List<Int>) {
        val s = session ?: return
        if (_state.value.link != LinkState.CONNECTED) return
        scope.launch {
            s.eqLock.withLock {
                val curves = withTimeoutOrNull(15_000) { s.tuning.await() }.orEmpty()
                val baseIdx = _state.value.eqPreset?.takeIf { it in curves } ?: 1
                val base = curves[baseIdx] ?: curves.values.firstOrNull()
                val leads = if (base != null) listOf(0x01, 0x00) else listOf(0x00, 0x01)
                for (lead in leads) {
                    val reply = CompletableDeferred<RaceFrame>()
                    s.eqReply = reply
                    val frame = RaceFrame(RaceFrame.CMD, ID_LIVE_EQ, Peq.payload(gains, base, lead))
                    log("preview EQ: $gains base=#$baseIdx lead=%02X".format(lead))
                    send(s, frame)
                    val status = withTimeoutOrNull(3_000) { reply.await() }?.u8(0)
                    s.eqReply = null
                    if (session !== s || status == 0 || status == null) break
                }
            }
        }
    }

    /** 取消測試預覽時還原回原本的 EQ 狀態（有開自訂就重送原本自訂，沒有就還原純內建音效）。 */
    fun restoreAfterPreview() {
        val s = session ?: return
        if (_state.value.link != LinkState.CONNECTED) return
        val activeSlot = _state.value.customEq
        val activeGains = s.activeGains
        if (activeSlot != null && activeGains != null) {
            applyCustomEq(activeSlot, activeGains)
        } else {
            disableCustomEq()
        }
    }

    private suspend fun sendCustomEqLocked(s: Session, slot: Int, gains: List<Int>, presetIndex: Int?) {
        val curves = withTimeoutOrNull(15_000) { s.tuning.await() }.orEmpty()
        val baseIdx = presetIndex?.takeIf { it in curves } ?: 1
        val base = curves[baseIdx] ?: curves.values.firstOrNull()
        // 達發 V3 晶片（AB1585 等，有 0xE402 原廠曲線）0x0E03 第一個位元組用 0x01；若被拒才退回 0x00
        val leads = if (base != null) listOf(0x01, 0x00) else listOf(0x00, 0x01)
        var status: Int? = null
        for (lead in leads) {
            val reply = CompletableDeferred<RaceFrame>()
            s.eqReply = reply
            val frame = RaceFrame(RaceFrame.CMD, ID_LIVE_EQ, Peq.payload(gains, base, lead))
            log("custom EQ ${slot + 1}: $gains base=#$baseIdx(${base != null}) lead=%02X".format(lead))
            send(s, frame)
            status = withTimeoutOrNull(3_000) { reply.await() }?.u8(0)
            s.eqReply = null
            if (session !== s) return
            if (status == 0) break
            log("custom EQ lead=%02X rejected: status=$status".format(lead))
            if (status == null) break // 逾時不重複送
        }
        if (status == 0) {
            s.activeGains = gains
            _state.update { it.copy(customEq = slot, lastError = null) }
            prefs()?.edit()?.putInt(s.target.address + EQ_SUFFIX, slot)?.apply()
        } else {
            log("custom EQ failed: status=$status")
            _state.update { it.copy(lastError = if (status == null) "eq no reply" else "eq status=%02X".format(status)) }
        }
    }

    private fun clearCustomEq(s: Session) {
        s.activeGains = null
        _state.update { it.copy(customEq = null) }
        prefs()?.edit()?.remove(s.target.address + EQ_SUFFIX)?.apply()
    }

    /** 自訂 EQ 只存在耳機記憶體，重新連線後要再送一次。 */
    private suspend fun restoreCustomEq(s: Session) {
        val context = appContext ?: return
        val slot = loadPref(s.target.address + EQ_SUFFIX, 0) ?: return
        val gains = EqSlots.load(context) { "" }.getOrNull(slot)?.gains ?: return
        s.eqLock.withLock {
            sendCustomEqLocked(s, slot, gains, _state.value.eqPreset)
        }
    }

    /** 讀取原廠內建音效的所有曲線（唯讀），供自訂 EQ 依目前選中的內建音效即時疊加。 */
    private suspend fun loadTuning(s: Session) {
        val curves = LinkedHashMap<Int, Peq.Curve>()
        try {
            val chip = readNv(s, NV_CHIP_NAME) ?: return
            log("chip: " + String(chip, Charsets.US_ASCII).filter { it in ' '..'~' })
            val list = readNv(s, NV_SOUND_LIST) ?: return
            log("sound list: " + hex(list))
            Peq.parseGroups(list).forEachIndexed { i, key ->
                val raw = readNv(s, key) ?: return
                val curve = Peq.parse(raw)
                log("sound ${i + 1} [%04X]: ".format(key) + (curve?.describe() ?: "? " + hex(raw)))
                if (curve != null) curves[i + 1] = curve
            }
        } finally {
            s.tuning.complete(curves)
            if (session === s) _state.update { it.copy(hasTuning = curves.isNotEmpty()) }
        }
    }

    private suspend fun readNv(s: Session, key: Int): ByteArray? {
        if (session !== s) return null
        val reply = CompletableDeferred<RaceFrame>()
        s.nvReply = reply
        send(s, RaceFrame.command(ID_NV_READ, key and 0xFF, key shr 8, 0xE8, 0x03))
        val f = withTimeoutOrNull(2_000) { reply.await() }
        s.nvReply = null
        if (f == null || f.payload.size < 2) {
            log("read %04X: no data".format(key))
            return null
        }
        val len = f.u8(0) or (f.u8(1) shl 8)
        return f.payload.copyOfRange(2, minOf(2 + len, f.payload.size))
    }

    private fun hex(d: ByteArray) = d.take(64).joinToString(" ") { "%02X".format(it) }

    private fun prefs() = appContext?.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 噪音指令只影響收到的那一耳，所以也轉送給另一耳，最後讀回確認。 */
    private fun sendNoise(s: Session, vararg payload: Int) {
        val frame = RaceFrame.command(ID_ANC, *payload)
        scope.launch {
            send(s, frame)
            delay(150)
            s.partnerId?.let { send(s, relay(it, frame)) }
            delay(500)
            s.lastStatus = null
            send(s, RaceFrame.command(ID_STATUS, MODULE_ANC, 0))
        }
    }

    private fun relay(partner: Int, inner: RaceFrame) =
        RaceFrame(RaceFrame.CMD, ID_RELAY, byteArrayOf(0x05, partner.toByte()) + inner.encode())

    private fun handle(s: Session, f: RaceFrame) {
        // 定時讀取的相同回覆不重複寫進紀錄
        val text = f.toString()
        val isAncStatus = f.id == ID_STATUS && f.u8(0) == MODULE_ANC
        if (f.id == ID_VENDOR && f.payload.size > 8) {
            // 內容可能是其他裝置的名稱與藍牙位址，不可寫進紀錄或回報信
            log("< 00FF type=%02X (%d bytes hidden)".format(f.u8(0), f.payload.size))
        } else if (f.id == ID_NV_READ) {
            log("< 0A00 (${f.payload.size} bytes)")
        } else if (!isAncStatus || text != s.lastStatus) {
            log("< $text")
        }
        if (isAncStatus) s.lastStatus = text
        if (session !== s) return

        when (f.id) {
            ID_AGENT_SIDE -> if (f.type == RaceFrame.RSP && f.u8(0) == 0 && f.u8(1) in 0..1) {
                _state.update { it.copy(battery = it.battery.copy(agentIsRight = f.u8(1) == 1)) }
            }

            ID_BATTERY -> if (f.type == RaceFrame.IND && f.u8(0) == 0 && f.u8(2) in 1..100) {
                val v = f.u8(2)
                _state.update {
                    it.copy(battery = if (f.u8(1) == 0) it.battery.copy(agent = v) else it.battery.copy(partner = v))
                }
            }

            ID_CASE_BATTERY -> if (f.type == RaceFrame.RSP && f.u8(0) == 0 && f.u8(1) in 1..100) {
                _state.update { it.copy(battery = it.battery.copy(case = f.u8(1))) }
            }

            ID_STATUS -> if (f.u8(1) == 0 && f.u8(2) == 0 && f.u8(3) >= 0) {
                when (f.u8(0)) {
                    MODULE_ANC -> onFilter(s, f.u8(3), f.u8(6))
                    MODULE_EQ -> _state.update { it.copy(eqPreset = f.u8(3)) }
                }
            }

            // 在耳機上觸控切換時立刻讀回，不必等定時讀取；類型 11 則為耳機內曾配對裝置清單（唯讀）
            ID_VENDOR -> when (f.u8(0)) {
                VENDOR_VALUE -> when (f.u8(1)) {
                    VENDOR_SOUND_MODE -> {
                        clearCustomEq(s)
                        send(s, RaceFrame.command(ID_STATUS, MODULE_EQ, 0))
                    }
                    VENDOR_NOISE_MODE -> send(s, RaceFrame.command(ID_STATUS, MODULE_ANC, 0))
                }
                VENDOR_PAIRED_LIST -> {
                    val hosts = parsePairedHosts(f.payload)
                    _state.update { it.copy(pairedHosts = hosts) }
                }
            }

            ID_NV_READ -> if (f.type == RaceFrame.RSP) s.nvReply?.complete(f)

            ID_LIVE_EQ -> if (f.type == RaceFrame.RSP) s.eqReply?.complete(f)

            ID_SELECT -> if (f.type == RaceFrame.RSP && f.u8(0) == MODULE_EQ) {
                val st = f.u8(2)
                _state.update { it.copy(lastError = if (st > 0) "eq status=%02X".format(st) else null) }
            }

            ID_ANC -> if (f.type == RaceFrame.RSP) onNoiseReply(s, f)

            ID_RELAY_LIST -> {
                // 內容為 <類型 編號> 一對一對排列，類型 5 是另一耳；編號會變，每次以最新的為準
                val at = (0 until f.payload.size - 1 step 2).firstOrNull { f.u8(it) == 0x05 }
                val id = at?.let { f.u8(it + 1) }
                s.partnerId = id
                if (id != null && _state.value.battery.partner < 0) {
                    send(s, relay(id, RaceFrame.command(ID_BATTERY, 0)))
                }
            }

            ID_RELAY -> if (f.type == RaceFrame.IND && f.payload.size > 8) {
                val inner = f.payload.copyOfRange(2, f.payload.size)
                RaceParser().feed(inner, inner.size).forEach { i ->
                    if (i.id == ID_BATTERY && i.type == RaceFrame.IND && i.u8(0) == 0 && i.u8(2) in 1..100) {
                        _state.update { it.copy(battery = it.battery.copy(partner = i.u8(2))) }
                    }
                }
            }
        }
    }

    private fun onNoiseReply(s: Session, f: RaceFrame) {
        if (f.u8(0) == 0) {
            s.pendingTypes = emptyList()
            _state.update { it.copy(lastError = null) }
            return
        }
        val next = s.pendingTypes.firstOrNull()
        if (next != null) {
            s.pendingTypes = s.pendingTypes.drop(1)
            sendNoise(s, 0x00, 0x0A, s.pendingFilter, next)
        } else {
            _state.update { it.copy(lastError = "status=%02X".format(f.u8(0))) }
        }
    }

    private fun onFilter(s: Session, filter: Int, type: Int) {
        val transparent = isTransparent(filter, type)
        val now = _state.value
        if (transparent && (now.transparentFilter != filter || now.transparentType != type)) {
            log("learned transparency filter=$filter type=$type")
            prefs()?.edit()
                ?.putInt(s.target.address, filter)
                ?.putInt(s.target.address + TYPE_SUFFIX, type)
                ?.apply()
        }
        _state.update {
            if (transparent) {
                it.copy(filter = filter, noiseType = type, transparentFilter = filter, transparentType = type)
            } else {
                it.copy(filter = filter, noiseType = type)
            }
        }
    }

    /**
     * 解析 0x00FF 類型 0x11 的耳機曾配對裝置清單：
     * Byte 0 = 0x11；之後每 39 bytes 一筆：[status:1B][name:32B UTF-8 NUL-padded][mac:6B]。
     */
    private fun parsePairedHosts(payload: ByteArray): List<PairedHost> {
        if (payload.size < 1 + PAIRED_ENTRY_SIZE) return emptyList()
        val out = ArrayList<PairedHost>()
        var offset = 1
        while (offset + PAIRED_ENTRY_SIZE <= payload.size) {
            val status = payload[offset].toInt() and 0xFF
            if (status != 0) {
                var nameEnd = offset + 1
                val nameLimit = offset + 33
                while (nameEnd < nameLimit && payload[nameEnd] != 0.toByte()) nameEnd++
                val name = String(payload, offset + 1, nameEnd - (offset + 1), Charsets.UTF_8).trim()
                val mac = (0 until 6).joinToString(":") { k ->
                    "%02X".format(payload[offset + 33 + k].toInt() and 0xFF)
                }
                if (name.isNotEmpty() || mac != "00:00:00:00:00:00") {
                    out += PairedHost(name.ifEmpty { mac }, mac, status)
                }
            }
            offset += PAIRED_ENTRY_SIZE
        }
        return out
    }

    private fun loadPref(key: String, min: Int): Int? =
        prefs()?.getInt(key, -1)?.takeIf { it >= min }
}
