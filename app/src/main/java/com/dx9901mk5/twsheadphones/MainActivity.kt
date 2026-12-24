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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dx9901mk5.twsheadphones.rcsp.DeviceProbe
import com.dx9901mk5.twsheadphones.rcsp.EqSlot
import com.dx9901mk5.twsheadphones.rcsp.EqSlots
import com.dx9901mk5.twsheadphones.rcsp.HeadphoneManager
import com.dx9901mk5.twsheadphones.rcsp.HeadphoneState
import com.dx9901mk5.twsheadphones.rcsp.LinkState
import com.dx9901mk5.twsheadphones.rcsp.NoiseMode
import com.dx9901mk5.twsheadphones.rcsp.Peq
import com.dx9901mk5.twsheadphones.rcsp.SavedDevice
import com.dx9901mk5.twsheadphones.rcsp.SavedDevices
import com.dx9901mk5.twsheadphones.report.LogReporter
import com.dx9901mk5.twsheadphones.update.ApkInstaller
import com.dx9901mk5.twsheadphones.update.UpdateChecker
import com.dx9901mk5.twsheadphones.update.UpdateInfo
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 系統列圖示深淺跟著系統主題，才看得清楚
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        LogReporter.installCrashRecorder(this)
        HeadphoneManager.init(this)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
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

/** Android 11 以下的藍牙權限在安裝時就已授予，不需要詢問。 */
private fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        emptyArray()
    }

private fun hasBluetoothPermissions(context: Context): Boolean = requiredPermissions().all {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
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
            SoundModeCard(hp)
            Spacer(Modifier.height(16.dp))
            CustomEqCard(hp)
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
                SavedDeviceRow(d, hp)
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
                    if (expanded) HeadphoneManager.loadBonded()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(if (expanded) R.string.collapse_list else R.string.expand_list))
            }

            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.pick_device), style = MaterialTheme.typography.bodySmall)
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
                                f.address,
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
private fun SavedDeviceRow(device: SavedDevice, hp: HeadphoneState) {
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
        }
    }
}

@Composable
private fun batteryText(hp: HeadphoneState): String {
    val b = hp.battery
    fun pct(v: Int) = if (v > 0) "$v%" else "--"
    return when (b.agentIsRight) {
        true -> stringResource(R.string.battery_lr, pct(b.partner), pct(b.agent), pct(b.case))
        false -> stringResource(R.string.battery_lr, pct(b.agent), pct(b.partner), pct(b.case))
        null -> stringResource(R.string.battery_two, pct(b.agent), pct(b.partner), pct(b.case))
    }
}

@Composable
private fun SoundModeCard(hp: HeadphoneState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.sound_mode), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val pad = PaddingValues(0.dp)
                (1..5).forEach { i ->
                    val onClick: () -> Unit = { HeadphoneManager.setEqPreset(i) }
                    if (hp.customEq == null && hp.eqPreset == i) {
                        Button(onClick, Modifier.weight(1f), contentPadding = pad) { Text("$i") }
                    } else {
                        OutlinedButton(onClick, Modifier.weight(1f), contentPadding = pad) { Text("$i") }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.sound_mode_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CustomEqCard(hp: HeadphoneState) {
    val context = LocalContext.current
    val nameFmt = stringResource(R.string.eq_slot_name)
    var slots by remember { mutableStateOf(EqSlots.load(context) { String.format(nameFmt, it) }) }
    var editing by remember { mutableStateOf<Int?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.custom_eq), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (hp.hasTuning) R.string.custom_eq_note else R.string.custom_eq_no_tuning),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            slots.forEachIndexed { i, slot ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(slot.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    TextButton(onClick = { editing = if (editing == i) null else i }) {
                        Text(stringResource(if (editing == i) R.string.cancel else R.string.eq_edit))
                    }
                    if (hp.customEq == i) {
                        Button(onClick = { HeadphoneManager.applyCustomEq(i, slot.gains) }) {
                            Text(stringResource(R.string.eq_in_use))
                        }
                    } else {
                        OutlinedButton(onClick = { HeadphoneManager.applyCustomEq(i, slot.gains) }) {
                            Text(stringResource(R.string.eq_apply))
                        }
                    }
                }
                if (editing == i) {
                    EqEditor(slot) { saved ->
                        val named = if (saved.name.isBlank()) saved.copy(name = String.format(nameFmt, i + 1)) else saved
                        slots = slots.toMutableList().also { it[i] = named }
                        EqSlots.save(context, slots)
                        editing = null
                        HeadphoneManager.applyCustomEq(i, named.gains)
                    }
                }
            }
        }
    }
}

@Composable
private fun EqEditor(slot: EqSlot, onSave: (EqSlot) -> Unit) {
    var name by remember { mutableStateOf(slot.name) }
    var gains by remember { mutableStateOf(List(Peq.FREQS.size) { slot.gains.getOrElse(it) { 0 } }) }

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(20) },
            label = { Text(stringResource(R.string.eq_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Peq.FREQS.forEachIndexed { i, f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (f >= 1000) "${f / 1000}k" else "$f",
                    modifier = Modifier.width(40.dp),
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = gains[i].toFloat(),
                    onValueChange = { v -> gains = gains.toMutableList().also { it[i] = v.roundToInt() } },
                    valueRange = -Peq.MAX_GAIN.toFloat()..Peq.MAX_GAIN.toFloat(),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    (if (gains[i] > 0) "+" else "") + gains[i],
                    modifier = Modifier.width(36.dp),
                    textAlign = TextAlign.End,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { gains = gains.map { 0 } }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.eq_reset))
            }
            Button(onClick = { onSave(EqSlot(name.trim(), gains)) }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.eq_save))
            }
        }
    }
}

@Composable
private fun NoiseModeCard(hp: HeadphoneState) {
    val context = LocalContext.current
    val learnText = stringResource(R.string.learn_transparent)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.noise_mode), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val modes = listOf(
                NoiseMode.ANC to R.string.mode_anc,
                NoiseMode.TRANSPARENT to R.string.mode_transparent,
                NoiseMode.OFF to R.string.mode_off,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                modes.forEach { (mode, label) ->
                    val onClick: () -> Unit = {
                        // 通透代碼要先從耳機學到；還沒學到時改為提示做法
                        if (!HeadphoneManager.setMode(mode) && mode == NoiseMode.TRANSPARENT) {
                            Toast.makeText(context, learnText, Toast.LENGTH_LONG).show()
                        }
                    }
                    if (hp.mode == mode) {
                        Button(onClick = onClick, modifier = Modifier.weight(1f)) { Text(stringResource(label)) }
                    } else {
                        OutlinedButton(onClick = onClick, modifier = Modifier.weight(1f)) {
                            Text(stringResource(label))
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            if (hp.transparentFilter == null) {
                Text(learnText, style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(stringResource(R.string.transparent_ready), style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                stringResource(R.string.raw_code, hp.filter?.let { "$it / ${hp.noiseType}" } ?: "--"),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun SettingsCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }

    var autoUpdate by remember { mutableStateOf(prefs.getBoolean("auto_update", true)) }
    var checking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }

    val checkingText = stringResource(R.string.checking_update)
    val noneText = stringResource(R.string.update_none)
    val failedText = stringResource(R.string.update_failed)
    val availableFmt = stringResource(R.string.update_available)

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
                                // 已連上就直接回報，偵測會搶用同一個控制通道
                                if (hp.link != LinkState.CONNECTED) DeviceProbe.run(context, targets)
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
