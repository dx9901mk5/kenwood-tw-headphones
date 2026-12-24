package com.dx9901mk5.twsheadphones.rcsp

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.jieli.bluetooth.bean.BleScanMessage
import com.jieli.bluetooth.bean.BluetoothOption
import com.jieli.bluetooth.bean.base.BaseError
import com.jieli.bluetooth.bean.base.VoiceMode
import com.jieli.bluetooth.bean.device.eq.EqInfo
import com.jieli.bluetooth.bean.device.eq.EqPresetInfo
import com.jieli.bluetooth.bean.device.status.BatteryInfo
import com.jieli.bluetooth.bean.response.ADVInfoResponse
import com.jieli.bluetooth.constant.AttrAndFunCode
import com.jieli.bluetooth.constant.BluetoothConstant
import com.jieli.bluetooth.constant.StateCode
import com.jieli.bluetooth.impl.rcsp.RCSPController
import com.jieli.bluetooth.interfaces.rcsp.callback.BTRcspEventCallback
import com.jieli.bluetooth.interfaces.rcsp.callback.OnRcspActionCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 掃描或已配對清單中的一台裝置。 */
data class FoundDevice(
    val device: BluetoothDevice,
    val name: String,
    val address: String,
    val rssi: Int?,
    val bonded: Boolean,
    val audio: Boolean = false,
)

enum class LinkState { DISCONNECTED, CONNECTING, CONNECTED, FAILED }

/** 電量（-1 表示未知）。 */
data class Battery(
    val left: Int = -1,
    val right: Int = -1,
    val case: Int = -1,
    val single: Int = -1,
)

/** EQ 狀態：mode 為 SDK 的 EqInfo.MODE_*；gains 每個頻段的增益。 */
data class EqState(
    val mode: Int,
    val gains: List<Int>,
    val freqs: List<Int>,
)

data class HeadphoneState(
    val link: LinkState = LinkState.DISCONNECTED,
    val deviceName: String = "",
    val deviceAddress: String = "",
    val scanning: Boolean = false,
    val found: List<FoundDevice> = emptyList(),
    val battery: Battery = Battery(),
    /** 耳機回報支援的噪聲模式（VoiceMode.VOICE_MODE_*）；空表示尚未取得或不支援。 */
    val supportedModes: List<Int> = emptyList(),
    val currentMode: Int? = null,
    val eq: EqState? = null,
    val eqPresets: List<EqState> = emptyList(),
    val lastError: String? = null,
)

/**
 * 包裝杰理官方 RCSP SDK（Apache-2.0）：初始化、掃描、連線、電量、降噪/通透、EQ。
 * 不含 OTA。所有狀態經 [state] 給畫面；[log] 是診斷紀錄，方便實機測試時回報。
 */
@SuppressLint("MissingPermission")
object HeadphoneManager {

    const val MODE_OFF = VoiceMode.VOICE_MODE_CLOSE
    const val MODE_ANC = VoiceMode.VOICE_MODE_DENOISE
    const val MODE_TRANSPARENT = VoiceMode.VOICE_MODE_TRANSPARENT
    const val EQ_MODE_CUSTOM = EqInfo.MODE_CUSTOM

    private val _state = MutableStateFlow(HeadphoneState())
    val state: StateFlow<HeadphoneState> = _state

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    private var appContext: Context? = null
    private var voiceModes: List<VoiceMode> = emptyList()

    // 切換耳機：先斷開目前這支，收到斷線（或逾時）後再連下一支
    private val handler = Handler(Looper.getMainLooper())
    private var pending: SavedDevice? = null
    private var previousAddress: String? = null
    private val pendingTimeout = Runnable {
        if (pending != null) log("switch: no disconnect event, connecting anyway")
        connectPending()
    }
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private fun log(msg: String) {
        val line = "${timeFmt.format(Date())} $msg"
        _log.update { (it + line).takeLast(300) }
    }

    private val controller: RCSPController?
        get() = if (RCSPController.isInit()) RCSPController.getInstance() else null

    /** 初始化 SDK。useAuth＝是否做裝置認證（預設開；連不上時可在設定關掉重試）。 */
    fun init(context: Context, useAuth: Boolean, preferSpp: Boolean) {
        if (RCSPController.isInit()) return
        val ctx = context.applicationContext
        appContext = ctx
        runCatching {
            val option = BluetoothOption.createDefaultOption()
                .setUseMultiDevice(false)
                .setUseDeviceAuth(useAuth)
                .setReconnect(false)
                .setPriority(if (preferSpp) BluetoothOption.PREFER_SPP else BluetoothOption.PREFER_BLE)
            RCSPController.init(ctx, option)
            RCSPController.getInstance().addBTRcspEventCallback(callback)
            log("SDK init ok (auth=$useAuth, prefer=${if (preferSpp) "SPP" else "BLE"})")
        }.onFailure {
            log("SDK init failed: ${it.javaClass.simpleName}: ${it.message}")
            _state.update { s -> s.copy(lastError = it.message) }
        }
    }

    /** 列出系統已配對的裝置（耳機通常已經用一般藍牙配對好）。 */
    fun loadBonded() {
        val ctx = appContext ?: return
        runCatching {
            val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            val bonded = adapter?.bondedDevices.orEmpty().map {
                FoundDevice(
                    it, it.name ?: it.address, it.address, null, true,
                    audio = it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO,
                )
            }.sortedByDescending { it.audio }
            _state.update { s ->
                val others = s.found.filter { f -> bonded.none { b -> b.address == f.address } }
                s.copy(found = bonded + others)
            }
            log("bonded devices: ${bonded.size}")
        }.onFailure { log("loadBonded failed: ${it.message}") }
    }

    fun startScan() {
        val bt = controller?.bluetoothManager ?: return
        val r = bt.scan(BluetoothConstant.SCAN_TYPE_BLE, 20_000)
        log("scan(BLE) -> $r")
    }

    fun stopScan() {
        controller?.bluetoothManager?.stopScan()
    }

    /** 連到指定耳機；若已連著另一支，會先斷開再切換。 */
    fun connect(target: SavedDevice) {
        stopScan()
        val cur = _state.value
        val busy = cur.link == LinkState.CONNECTED || cur.link == LinkState.CONNECTING
        if (busy && cur.deviceAddress != target.address) {
            log("switch ${cur.deviceName} -> ${target.name}")
            previousAddress = cur.deviceAddress
            pending = target
            handler.removeCallbacks(pendingTimeout)
            handler.postDelayed(pendingTimeout, 3_000)
            disconnectCurrent()
        } else {
            clearPending()
            doConnect(target)
        }
    }

    fun disconnect() {
        clearPending()
        disconnectCurrent()
    }

    private fun clearPending() {
        pending = null
        handler.removeCallbacks(pendingTimeout)
    }

    private fun connectPending() {
        val next = pending ?: return
        clearPending()
        doConnect(next)
    }

    private fun remoteDevice(address: String): BluetoothDevice? = runCatching {
        val ctx = appContext ?: return null
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.getRemoteDevice(address)
    }.getOrNull()

    private fun doConnect(target: SavedDevice) {
        val bt = controller?.bluetoothManager ?: return
        val device = remoteDevice(target.address)
        resetDeviceState()
        _state.update {
            it.copy(
                link = if (device == null) LinkState.FAILED else LinkState.CONNECTING,
                deviceName = target.name,
                deviceAddress = target.address,
                lastError = null,
            )
        }
        log("connect ${target.name} [${target.address}] via ${if (target.viaSpp) "SPP" else "BLE"}")
        if (device == null) return
        val type = if (target.viaSpp) BluetoothConstant.PROTOCOL_TYPE_SPP else BluetoothConstant.PROTOCOL_TYPE_BLE
        runCatching { bt.connect(device, type) }
            .onFailure {
                log("connect threw: ${it.message}")
                _state.update { s -> s.copy(link = LinkState.FAILED, lastError = it.message) }
            }
    }

    private fun disconnectCurrent() {
        val c = controller ?: return
        val dev = c.usingDevice ?: remoteDevice(_state.value.deviceAddress)
        log("disconnect")
        runCatching { if (dev != null) c.bluetoothManager?.disconnect(dev) else c.bluetoothManager?.disconnect() }
    }

    /** 清掉上一支耳機的電量、模式與 EQ，避免切換後顯示舊資料。 */
    private fun resetDeviceState() {
        voiceModes = emptyList()
        _state.update {
            it.copy(
                battery = Battery(),
                supportedModes = emptyList(),
                currentMode = null,
                eq = null,
                eqPresets = emptyList(),
            )
        }
    }

    /** 連線成功後把耳機資訊全部讀一次。 */
    fun refreshAll() {
        val c = controller ?: return
        val dev = c.usingDevice ?: return
        c.getAllVoiceModes(dev, action("getAllVoiceModes"))
        c.getCurrentVoiceMode(dev, action("getCurrentVoiceMode"))
        c.getEqInfo(dev, action("getEqInfo"))
        c.getDeviceSettingsInfo(
            dev,
            0x01 shl AttrAndFunCode.ADV_TYPE_BATTERY_QUANTITY,
            object : OnRcspActionCallback<ADVInfoResponse> {
                override fun onSuccess(device: BluetoothDevice?, message: ADVInfoResponse?) {
                    log("battery(adv): L=${message?.leftDeviceQuantity} R=${message?.rightDeviceQuantity} case=${message?.chargingBinQuantity}")
                    if (message != null) applyAdv(message)
                }

                override fun onError(device: BluetoothDevice?, error: BaseError?) {
                    log("getDeviceSettingsInfo error: ${describe(error)}")
                }
            }
        )
    }

    /** 切換噪聲模式：MODE_OFF / MODE_ANC / MODE_TRANSPARENT。 */
    fun setMode(mode: Int) {
        val c = controller ?: return
        val dev = c.usingDevice ?: return
        val vm = voiceModes.firstOrNull { it.mode == mode } ?: VoiceMode().setMode(mode)
        log("setCurrentVoiceMode -> $mode")
        c.setCurrentVoiceMode(dev, vm, object : OnRcspActionCallback<Boolean> {
            override fun onSuccess(device: BluetoothDevice?, message: Boolean?) {
                log("setCurrentVoiceMode ok ($message)")
                _state.update { it.copy(currentMode = mode, lastError = null) }
                c.getCurrentVoiceMode(dev, action("getCurrentVoiceMode"))
            }

            override fun onError(device: BluetoothDevice?, error: BaseError?) {
                log("setCurrentVoiceMode error: ${describe(error)}")
                _state.update { it.copy(lastError = describe(error)) }
            }
        })
    }

    /** 套用 EQ：mode 用 SDK 的 EqInfo.MODE_*；自訂用 EQ_MODE_CUSTOM 並帶各頻段增益。 */
    fun setEq(mode: Int, gains: List<Int>) {
        val c = controller ?: return
        val dev = c.usingDevice ?: return
        val current = _state.value.eq
        val bytes = ByteArray(gains.size) { gains[it].toByte() }
        val info = if (current != null && current.freqs.isNotEmpty() && current.freqs.size == gains.size) {
            EqInfo(mode, bytes, current.freqs.toIntArray())
        } else {
            EqInfo(mode, bytes)
        }
        log("configEqInfo mode=$mode gains=$gains")
        c.configEqInfo(dev, info, object : OnRcspActionCallback<Boolean> {
            override fun onSuccess(device: BluetoothDevice?, message: Boolean?) {
                log("configEqInfo ok ($message)")
                _state.update { it.copy(eq = EqState(mode, gains, current?.freqs.orEmpty()), lastError = null) }
            }

            override fun onError(device: BluetoothDevice?, error: BaseError?) {
                log("configEqInfo error: ${describe(error)}")
                _state.update { it.copy(lastError = describe(error)) }
            }
        })
    }

    /** 供其他元件（例如晶片偵測）寫入同一份診斷紀錄。 */
    fun note(msg: String) = log(msg)

    fun clearLog() {
        _log.value = emptyList()
    }

    private fun action(name: String) = object : OnRcspActionCallback<Boolean> {
        override fun onSuccess(device: BluetoothDevice?, message: Boolean?) {
            log("$name ok ($message)")
        }

        override fun onError(device: BluetoothDevice?, error: BaseError?) {
            log("$name error: ${describe(error)}")
        }
    }

    private fun describe(error: BaseError?): String =
        if (error == null) "unknown" else "code=${error.code} sub=${error.subCode} ${error.message.orEmpty()}"

    private fun applyAdv(adv: ADVInfoResponse) {
        _state.update {
            it.copy(
                battery = it.battery.copy(
                    left = adv.leftDeviceQuantity,
                    right = adv.rightDeviceQuantity,
                    case = adv.chargingBinQuantity,
                )
            )
        }
    }

    private fun EqInfo.toState(): EqState = EqState(
        mode = mode,
        gains = value?.map { it.toInt() }.orEmpty(),
        freqs = freqs?.toList().orEmpty(),
    )

    private val callback = object : BTRcspEventCallback() {

        override fun onDiscoveryStatus(bBle: Boolean, bStart: Boolean) {
            log("discovery ble=$bBle start=$bStart")
            _state.update { it.copy(scanning = bStart) }
        }

        override fun onDiscovery(device: BluetoothDevice?, bleScanMessage: BleScanMessage?) {
            device ?: return
            val name = runCatching { device.name }.getOrNull() ?: return
            _state.update { s ->
                if (s.found.any { it.address == device.address }) s
                else s.copy(found = s.found + FoundDevice(device, name, device.address, bleScanMessage?.rssi, false))
            }
        }

        override fun onConnection(device: BluetoothDevice?, status: Int) {
            log("onConnection ${device?.address} status=$status")
            when (status) {
                StateCode.CONNECTION_OK -> {
                    _state.update { it.copy(link = LinkState.CONNECTED, lastError = null) }
                    refreshAll()
                }
                StateCode.CONNECTION_CONNECTING, StateCode.CONNECTION_CONNECTED ->
                    _state.update { it.copy(link = LinkState.CONNECTING) }
                StateCode.CONNECTION_FAILED ->
                    _state.update { it.copy(link = LinkState.FAILED) }
                else -> {
                    // 切換後才晚到的上一支斷線事件，不可影響目前這支
                    if (pending == null && device != null && device.address == previousAddress &&
                        device.address != _state.value.deviceAddress
                    ) return
                    resetDeviceState()
                    _state.update { it.copy(link = LinkState.DISCONNECTED) }
                    connectPending()
                }
            }
        }

        override fun onError(error: BaseError?) {
            log("onError: ${describe(error)}")
            _state.update { it.copy(lastError = describe(error)) }
        }

        override fun onBatteryChange(device: BluetoothDevice?, batteryInfo: BatteryInfo?) {
            log("onBatteryChange ${batteryInfo?.battery}")
            val v = batteryInfo?.battery ?: return
            _state.update { it.copy(battery = it.battery.copy(single = v)) }
        }

        override fun onDeviceSettingsInfo(device: BluetoothDevice?, mask: Int, dataInfo: ADVInfoResponse?) {
            log("onDeviceSettingsInfo mask=$mask L=${dataInfo?.leftDeviceQuantity} R=${dataInfo?.rightDeviceQuantity}")
            if (dataInfo != null && (mask and (0x01 shl AttrAndFunCode.ADV_TYPE_BATTERY_QUANTITY)) != 0) {
                applyAdv(dataInfo)
            }
        }

        override fun onVoiceModeList(device: BluetoothDevice?, voiceModes: MutableList<VoiceMode>?) {
            val list = voiceModes.orEmpty()
            this@HeadphoneManager.voiceModes = list
            log("onVoiceModeList ${list.map { it.mode }}")
            _state.update { it.copy(supportedModes = list.map { m -> m.mode }) }
        }

        override fun onCurrentVoiceMode(device: BluetoothDevice?, voiceMode: VoiceMode?) {
            log("onCurrentVoiceMode ${voiceMode?.mode}")
            _state.update { it.copy(currentMode = voiceMode?.mode) }
        }

        override fun onEqChange(device: BluetoothDevice?, eqInfo: EqInfo?) {
            log("onEqChange $eqInfo")
            if (eqInfo != null) _state.update { it.copy(eq = eqInfo.toState()) }
        }

        override fun onEqPresetChange(device: BluetoothDevice?, eqPresetInfo: EqPresetInfo?) {
            log("onEqPresetChange n=${eqPresetInfo?.number}")
            val presets = eqPresetInfo?.eqInfos.orEmpty().map { it.toState() }
            _state.update { it.copy(eqPresets = presets) }
        }
    }
}
