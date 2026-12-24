package com.dx9901mk5.twsheadphones.rcsp

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * 判斷耳機是哪家晶片：讀耳機公開的服務識別碼與 BLE 廣播，並試著開啟（隨即關閉）已知的控制通道。
 * 只讀取資訊，不對耳機送出任何指令。
 */
@SuppressLint("MissingPermission")
object DeviceProbe {

    private val AIROHA_SPP: UUID = UUID.fromString("00000000-0000-0000-0099-aabbccddeeff")
    private val STANDARD_SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")

    /** 已知的廠商服務，用來在紀錄裡標註。 */
    private val KNOWN = mapOf(
        AIROHA_SPP to "Airoha SPP",
        UUID.fromString("5052494d-2dab-0341-6972-6f6861424c45") to "Airoha BLE",
        UUID.fromString("0000ae00-0000-1000-8000-00805f9b34fb") to "JieLi BLE",
        STANDARD_SPP to "standard SPP",
    )

    private fun log(msg: String) = HeadphoneManager.note("probe: $msg")

    private fun label(uuid: UUID) = KNOWN[uuid]?.let { "$uuid  <= $it" } ?: uuid.toString()

    suspend fun run(context: Context, targets: List<SavedDevice>) {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) {
            log("bluetooth is off")
            return
        }
        targets.take(3).forEach { t ->
            try {
                probeOne(context, adapter.getRemoteDevice(t.address), t)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                log("failed: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        log("done")
    }

    private suspend fun probeOne(context: Context, device: BluetoothDevice, target: SavedDevice) {
        log("==== ${target.name} [${target.address}] type=${device.type} bond=${device.bondState} class=${device.bluetoothClass}")
        val cached = device.uuids?.map { it.uuid }.orEmpty()
        log("cached services: ${cached.size}")

        // SDP 查詢與 BLE 廣播互不相依，同時進行
        var fresh: List<UUID> = emptyList()
        coroutineScope {
            launch { fresh = fetchServices(context, device) }
            launch { scanAdvertisements(context, target) }
        }
        log("sdp services: ${fresh.size}")

        val all = (cached + fresh).distinct()
        all.forEach { log("service ${label(it)}") }

        if (AIROHA_SPP in all) tryOpen(device, AIROHA_SPP)
        if (STANDARD_SPP in all) tryOpen(device, STANDARD_SPP)
    }

    private suspend fun fetchServices(context: Context, device: BluetoothDevice): List<UUID> {
        val result = CompletableDeferred<List<UUID>>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                @Suppress("DEPRECATION")
                val from = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                if (from?.address != device.address) return
                @Suppress("DEPRECATION")
                val raw = intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID) ?: return
                result.complete(raw.filterIsInstance<ParcelUuid>().map { it.uuid })
            }
        }
        // ACTION_UUID 是系統保護的廣播，只有藍牙服務能發送
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothDevice.ACTION_UUID), ContextCompat.RECEIVER_EXPORTED
        )
        return try {
            if (!device.fetchUuidsWithSdp()) {
                log("sdp request refused")
                emptyList()
            } else {
                withTimeoutOrNull(12_000) { result.await() } ?: run { log("sdp timeout"); emptyList() }
            }
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private suspend fun scanAdvertisements(context: Context, target: SavedDevice) {
        val scanner = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager)
            .adapter?.bluetoothLeScanner ?: return
        val seen = HashSet<String>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val rec = result.scanRecord
                val name = rec?.deviceName ?: result.device.name
                val match = result.device.address == target.address ||
                    (name != null && (name.contains("KENWOOD", true) || name.equals(target.name, true)))
                if (!match || !seen.add(result.device.address)) return
                val makers = rec?.manufacturerSpecificData?.let { m ->
                    List(m.size()) { i -> "0x%04X".format(m.keyAt(i)) }
                }
                log("adv name=$name [${result.device.address}] rssi=${result.rssi} services=${rec?.serviceUuids} data=${rec?.serviceData?.keys} makers=$makers")
            }

            override fun onScanFailed(errorCode: Int) = log("adv scan failed: $errorCode")
        }
        scanner.startScan(callback)
        try {
            delay(8_000)
        } finally {
            runCatching { scanner.stopScan(callback) }
        }
        if (seen.isEmpty()) log("adv: no matching broadcast")
    }

    /** 只確認通道開得起來，開啟後立刻關閉，不傳送資料。 */
    private suspend fun tryOpen(device: BluetoothDevice, uuid: UUID) = withContext(Dispatchers.IO) {
        val socket = device.createRfcommSocketToServiceRecord(uuid)
        // connect() 不理會協程取消，逾時改用關閉 socket 中斷
        val watchdog = Thread {
            try {
                Thread.sleep(8_000)
                socket.close()
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }
        try {
            socket.connect()
            log("open ${KNOWN[uuid]}: OK")
        } catch (e: java.io.IOException) {
            log("open ${KNOWN[uuid]}: ${e.message}")
        } finally {
            watchdog.interrupt()
            runCatching { socket.close() }
        }
    }
}
