package com.dx9901mk5.twsheadphones

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dx9901mk5.twsheadphones.rcsp.DeviceProbe
import com.dx9901mk5.twsheadphones.rcsp.EqSlot
import com.dx9901mk5.twsheadphones.rcsp.EqSlots
import com.dx9901mk5.twsheadphones.rcsp.HeadphoneManager
import com.dx9901mk5.twsheadphones.rcsp.HeadphoneState
import com.dx9901mk5.twsheadphones.rcsp.LinkState
import com.dx9901mk5.twsheadphones.rcsp.SavedDevice
import com.dx9901mk5.twsheadphones.rcsp.SavedDevices
import com.dx9901mk5.twsheadphones.report.LogReporter
import com.dx9901mk5.twsheadphones.update.ApkInstaller
import com.dx9901mk5.twsheadphones.update.UpdateChecker
import com.dx9901mk5.twsheadphones.update.UpdateInfo
import com.jieli.bluetooth.bean.device.eq.EqInfo
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 畫面固定淺色，系統列圖示一律用深色才看得清楚
        val bars = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        LogReporter.installCrashRecorder(this)
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        HeadphoneManager.init(
            context = this,
            useAuth = prefs.getBoolean("device_auth", true),
            preferSpp = false,
        )
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen()
                }
            }
        }
    }
}

private fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

private fun hasBluetoothPermissions(context: Context): Boolean {
    val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    return needed.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
}

@Composable
private fun MainScreen() {
    val context = LocalContext.current
    val hp by HeadphoneManager.state.collectAsState()
    var granted by remember { mutableStateOf(hasBluetoothPermissions(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = hasBluetoothPermissions(context)
        if (granted) HeadphoneManager.loadBonded()
    }

    LaunchedEffect(granted) {
        if (granted) HeadphoneManager.loadBonded()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.version_label, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall
        )

        Spacer(Modifier.height(16.dp))
        HeadphoneCard(hp, granted) { permissionLauncher.launch(requiredPermissions()) }

        if (hp.link == LinkState.CONNECTED) {
            Spacer(Modifier.height(16.dp))
            NoiseModeCard(hp)
            Spacer(Modifier.height(16.dp))
            EqCard(hp)
        }

        Spacer(Modifier.height(16.dp))
        SettingsCard()
        Spacer(Modifier.height(16.dp))
        DiagnosticsCard()
    }
}

@Composable
private fun HeadphoneCard(hp: HeadphoneState, granted: Boolean, requestPermission: () -> Unit) {
    val context = LocalContext.current
    var saved by remember { mutableStateOf(SavedDevices.load(context)) }
    var expanded by remember { mutableStateOf(false) }

    fun update(list: List<SavedDevice>) {
        saved = list
        SavedDevices.save(context, list)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.headphone_section), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))

            if (!granted) {
                Text(stringResource(R.string.perm_needed), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = requestPermission, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.grant_permission))
                }
                return@Column
            }

            // 已勾選的耳機：點「連線」即連線或切換
            if (saved.isEmpty()) {
                Text(stringResource(R.string.none_selected), style = MaterialTheme.typography.bodyMedium)
            }
            saved.forEach { d ->
                SavedDeviceRow(
                    device = d,
                    hp = hp,
                    onMethod = { spp ->
                        update(saved.map { if (it.address == d.address) it.copy(viaSpp = spp) else it })
                    },
                )
            }

            if (hp.link == LinkState.FAILED) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.connect_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            hp.lastError?.let {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.last_error, it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    expanded = !expanded
                    if (expanded) HeadphoneManager.loadBonded() else HeadphoneManager.stopScan()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(if (expanded) R.string.collapse_list else R.string.expand_list))
            }

            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.pick_device), style = MaterialTheme.typography.bodySmall)
                TextButton(
                    onClick = { if (hp.scanning) HeadphoneManager.stopScan() else HeadphoneManager.startScan() }
                ) {
                    Text(stringResource(if (hp.scanning) R.string.stop_scan else R.string.scan))
                }
                if (hp.found.isEmpty()) {
                    Text(stringResource(R.string.no_devices), style = MaterialTheme.typography.bodySmall)
                }
                hp.found.forEach { f ->
                    val checked = saved.any { it.address == f.address }
                    val toggle = {
                        if (checked) {
                            if (hp.deviceAddress == f.address &&
                                (hp.link == LinkState.CONNECTED || hp.link == LinkState.CONNECTING)
                            ) HeadphoneManager.disconnect()
                            update(saved.filter { it.address != f.address })
                        } else {
                            update(saved + SavedDevice(f.address, f.name))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { toggle() },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { toggle() })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                f.address + (f.rssi?.let { "  ${it}dBm" } ?: ""),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedDeviceRow(device: SavedDevice, hp: HeadphoneState, onMethod: (Boolean) -> Unit) {
    val current = hp.deviceAddress == device.address
    val connected = current && hp.link == LinkState.CONNECTED
    val connecting = current && hp.link == LinkState.CONNECTING

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(device.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    when {
                        connected -> stringResource(R.string.connected)
                        connecting -> stringResource(R.string.connecting, "")
                        else -> stringResource(R.string.not_connected)
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            }
            when {
                connected -> OutlinedButton(onClick = { HeadphoneManager.disconnect() }) {
                    Text(stringResource(R.string.disconnect))
                }
                connecting -> OutlinedButton(onClick = { HeadphoneManager.disconnect() }) {
                    Text(stringResource(R.string.cancel))
                }
                else -> Button(onClick = { HeadphoneManager.connect(device) }) {
                    Text(stringResource(if (hp.link == LinkState.CONNECTED) R.string.switch_to else R.string.connect))
                }
            }
        }
        if (connected) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(batteryText(hp), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { HeadphoneManager.refreshAll() }) { Text(stringResource(R.string.refresh)) }
            }
        } else if (!connecting) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.connect_method), style = MaterialTheme.typography.bodySmall)
                FilterChip(selected = !device.viaSpp, onClick = { onMethod(false) }, label = { Text("BLE") })
                FilterChip(selected = device.viaSpp, onClick = { onMethod(true) }, label = { Text("SPP") })
            }
        }
    }
}

@Composable
private fun batteryText(hp: HeadphoneState): String {
    val b = hp.battery
    fun pct(v: Int) = if (v > 0) "$v%" else "--"
    return if (b.left > 0 || b.right > 0 || b.case > 0) {
        stringResource(R.string.battery_lr, pct(b.left), pct(b.right), pct(b.case))
    } else {
        stringResource(R.string.battery_single, pct(b.single))
    }
}

@Composable
private fun NoiseModeCard(hp: HeadphoneState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.noise_mode), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val modes = listOf(
                HeadphoneManager.MODE_ANC to R.string.mode_anc,
                HeadphoneManager.MODE_TRANSPARENT to R.string.mode_transparent,
                HeadphoneManager.MODE_OFF to R.string.mode_off,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                modes.forEach { (mode, label) ->
                    val selected = hp.currentMode == mode
                    if (selected) {
                        Button(onClick = { HeadphoneManager.setMode(mode) }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(label))
                        }
                    } else {
                        OutlinedButton(onClick = { HeadphoneManager.setMode(mode) }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(label))
                        }
                    }
                }
            }
            if (hp.supportedModes.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.mode_unknown_hint), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun EqCard(hp: HeadphoneState) {
    val context = LocalContext.current
    val slotDefault = stringResource(R.string.slot_default)
    var slots by remember { mutableStateOf(EqSlots.load(context) { String.format(slotDefault, it) }) }
    var renaming by remember { mutableStateOf<Int?>(null) }
    val eq = hp.eq
    var gains by remember(eq?.gains) { mutableStateOf(eq?.gains.orEmpty()) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.eq), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))

            if (eq == null || eq.gains.isEmpty()) {
                Text(stringResource(R.string.eq_unavailable), style = MaterialTheme.typography.bodySmall)
                return@Column
            }

            // 耳機內建預設
            val presetNames = mapOf(
                EqInfo.MODE_STANDARD to R.string.eq_standard,
                EqInfo.MODE_ROCK to R.string.eq_rock,
                EqInfo.MODE_POPULAR to R.string.eq_pop,
                EqInfo.MODE_CLASSICAL to R.string.eq_classical,
                EqInfo.MODE_JAZZ to R.string.eq_jazz,
                EqInfo.MODE_COUNTRY to R.string.eq_country,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                presetNames.forEach { (mode, label) ->
                    val preset = hp.eqPresets.firstOrNull { it.mode == mode }
                    val onClick = {
                        HeadphoneManager.setEq(mode, preset?.gains ?: List(eq.gains.size) { 0 })
                    }
                    if (eq.mode == mode) {
                        Button(onClick = onClick) { Text(stringResource(label)) }
                    } else {
                        OutlinedButton(onClick = onClick) { Text(stringResource(label)) }
                    }
                }
            }

            // 自訂各頻段
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.eq_custom), style = MaterialTheme.typography.bodyLarge)
            gains.forEachIndexed { i, g ->
                val freq = eq.freqs.getOrNull(i)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = freq?.let { if (it >= 1000) "${it / 1000}k" else "$it" } ?: "${i + 1}",
                        modifier = Modifier.width(44.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = g.toFloat(),
                        onValueChange = { v ->
                            gains = gains.toMutableList().also { it[i] = v.toInt() }
                        },
                        valueRange = -8f..8f,
                        steps = 15,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (g > 0) "+$g" else "$g",
                        modifier = Modifier.width(32.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Button(
                onClick = { HeadphoneManager.setEq(HeadphoneManager.EQ_MODE_CUSTOM, gains) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.apply))
            }

            // 五組自訂（可儲存、改名）
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.my_eq), style = MaterialTheme.typography.bodyLarge)
            slots.forEachIndexed { i, slot ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            if (slot.gains.size == gains.size) {
                                gains = slot.gains
                                HeadphoneManager.setEq(HeadphoneManager.EQ_MODE_CUSTOM, slot.gains)
                            }
                        },
                        enabled = slot.gains.size == gains.size,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (slot.gains.isEmpty()) "${slot.name}${stringResource(R.string.empty_slot)}" else slot.name
                        )
                    }
                    TextButton(onClick = {
                        slots = slots.toMutableList().also { it[i] = slot.copy(gains = gains) }
                        EqSlots.save(context, slots)
                    }) { Text(stringResource(R.string.save_here)) }
                    TextButton(onClick = { renaming = i }) { Text(stringResource(R.string.rename)) }
                }
            }
        }
    }

    renaming?.let { index ->
        var text by remember(index) { mutableStateOf(slots[index].name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.rename)) },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it.take(20) }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = text.trim()
                    if (name.isNotEmpty()) {
                        slots = slots.toMutableList().also { it[index] = EqSlot(name, slots[index].gains) }
                        EqSlots.save(context, slots)
                    }
                    renaming = null
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun SettingsCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }

    var autoUpdate by remember { mutableStateOf(prefs.getBoolean("auto_update", true)) }
    var deviceAuth by remember { mutableStateOf(prefs.getBoolean("device_auth", true)) }
    var checking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }

    val checkingText = stringResource(R.string.checking_update)
    val noneText = stringResource(R.string.update_none)
    val failedText = stringResource(R.string.update_failed)
    val availableFmt = stringResource(R.string.update_available)
    val restartText = stringResource(R.string.restart_needed)

    fun runCheck() {
        scope.launch {
            checking = true
            status = checkingText
            val result = UpdateChecker.check()
            checking = false
            result.onSuccess { info ->
                update = info
                status = if (info != null) String.format(availableFmt, info.version) else noneText
            }.onFailure {
                update = null
                status = failedText
            }
        }
    }

    LaunchedEffect(Unit) {
        if (autoUpdate) runCheck()
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))

            SwitchRow(
                title = stringResource(R.string.auto_update_title),
                desc = stringResource(R.string.auto_update_desc),
                checked = autoUpdate,
            ) {
                autoUpdate = it
                prefs.edit().putBoolean("auto_update", it).apply()
            }
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                title = stringResource(R.string.device_auth_title),
                desc = stringResource(R.string.device_auth_desc),
                checked = deviceAuth,
            ) {
                deviceAuth = it
                prefs.edit().putBoolean("device_auth", it).apply()
                Toast.makeText(context, restartText, Toast.LENGTH_LONG).show()
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { runCheck() },
                enabled = !checking && !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.check_update_now))
            }

            status?.let {
                Spacer(Modifier.height(8.dp))
                Text(text = it, style = MaterialTheme.typography.bodyMedium)
            }

            val info = update
            if (info != null) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            try {
                                if (!ApkInstaller.canInstall(context)) {
                                    ApkInstaller.openInstallPermissionSettings(context)
                                } else {
                                    val file = UpdateChecker.download(context, info.apkUrl)
                                    ApkInstaller.install(context, file)
                                }
                            } catch (_: Exception) {
                                status = failedText
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.install))
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.GITHUB_RELEASES_URL))
                        runCatching { context.startActivity(intent) }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.open_releases))
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(text = desc, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun DiagnosticsCard() {
    val context = LocalContext.current
    val lines by HeadphoneManager.log.collectAsState()
    val hp by HeadphoneManager.state.collectAsState()
    val copiedText = stringResource(R.string.copied)
    val introText = stringResource(R.string.report_intro)
    val noMailText = stringResource(R.string.no_mail_app)
    val pickFirstText = stringResource(R.string.pick_first)
    val scope = rememberCoroutineScope()
    var probing by remember { mutableStateOf(false) }

    fun copyReport() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("log", LogReporter.buildReport(context, HeadphoneManager.state.value, HeadphoneManager.log.value)))
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.diagnostics), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.diagnostics_desc), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    val targets = SavedDevices.load(context)
                    if (targets.isEmpty()) {
                        Toast.makeText(context, pickFirstText, Toast.LENGTH_LONG).show()
                    } else {
                        scope.launch {
                            probing = true
                            try {
                                // 停掉進行中的連線嘗試，避免干擾偵測
                                if (hp.link == LinkState.CONNECTING) HeadphoneManager.disconnect()
                                DeviceProbe.run(context, targets)
                            } finally {
                                probing = false
                            }
                            val sent = LogReporter.sendByEmail(
                                context, introText, HeadphoneManager.state.value, HeadphoneManager.log.value
                            )
                            if (!sent) {
                                copyReport()
                                Toast.makeText(context, noMailText, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                },
                enabled = !probing,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (probing) {
                    CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(if (probing) R.string.probing else R.string.report_by_mail))
            }
            Spacer(Modifier.height(4.dp))
            Row {
                OutlinedButton(onClick = {
                    copyReport()
                    Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.copy_log)) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { HeadphoneManager.clearLog() }) {
                    Text(stringResource(R.string.clear_log))
                }
            }
            Spacer(Modifier.height(8.dp))
            lines.takeLast(40).forEach {
                Text(text = it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
    }
}
