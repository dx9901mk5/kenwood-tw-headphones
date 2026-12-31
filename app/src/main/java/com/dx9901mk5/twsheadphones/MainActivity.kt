package com.dx9901mk5.twsheadphones

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothCodecConfig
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
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.dx9901mk5.twsheadphones.codec.AudioEqProbe
import com.dx9901mk5.twsheadphones.codec.CdmHelper
import com.dx9901mk5.twsheadphones.codec.CodecChoice
import com.dx9901mk5.twsheadphones.codec.CodecController
import com.dx9901mk5.twsheadphones.codec.CodecSnapshot
import com.dx9901mk5.twsheadphones.codec.LdacQuality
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
import com.dx9901mk5.twsheadphones.tuning.PersonalTuningDialog
import com.dx9901mk5.twsheadphones.update.ApkInstaller
import com.dx9901mk5.twsheadphones.update.UpdateChecker
import com.dx9901mk5.twsheadphones.update.UpdateInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrapContext(newBase))
    }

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
    var tab by rememberSaveable { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = hasBluetoothPermissions(context)
        if (granted) HeadphoneManager.loadBonded()
    }

    LaunchedEffect(granted) {
        if (granted) HeadphoneManager.loadBonded()
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Outlined.Headphones, contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_control)) }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_settings)) }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            if (tab == 0) {
                ControlTab(hp, granted) { permissionLauncher.launch(requiredPermissions()) }
            } else {
                SettingsTab()
            }
        }
    }
}

@Composable
private fun ControlTab(hp: HeadphoneState, granted: Boolean, requestPermission: () -> Unit) {
    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodyMedium)

    Spacer(Modifier.height(16.dp))
    HeadphoneCard(hp, granted, requestPermission)

    if (hp.link == LinkState.CONNECTED) {
        Spacer(Modifier.height(16.dp))
        NoiseModeCard(hp)
    }

    if (granted) {
        Spacer(Modifier.height(16.dp))
        CodecCard(hp)
    }

    if (hp.link == LinkState.CONNECTED) {
        Spacer(Modifier.height(16.dp))
        SoundModeCard(hp)
        Spacer(Modifier.height(16.dp))
        CustomEqCard(hp)
        Spacer(Modifier.height(16.dp))
        PairedHostsCard(hp)
    }
}

@Composable
private fun SettingsTab() {
    Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall)
    Text(
        stringResource(R.string.version_label, BuildConfig.VERSION_NAME),
        style = MaterialTheme.typography.bodySmall
    )
    Spacer(Modifier.height(16.dp))
    SettingsCard()
    Spacer(Modifier.height(16.dp))
    DiagnosticsCard()
    Spacer(Modifier.height(16.dp))
    AboutCard()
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodecCard(hp: HeadphoneState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(CodecSnapshot()) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    val targetAddress = hp.deviceAddress.ifBlank { null }
    val associateOkText = stringResource(R.string.codec_associate_ok)
    val associateFailFmt = stringResource(R.string.codec_associate_failed)
    val switchOkFmt = stringResource(R.string.codec_switch_ok)
    val switchFailFmt = stringResource(R.string.codec_switch_failed)
    val autoRestoredFmt = stringResource(R.string.codec_auto_restored)
    var autoRestoredAddr by remember { mutableStateOf<String?>(null) }

    fun refreshCodec(delayMs: Long = 0L, tryAutoRestore: Boolean = false) {
        scope.launch {
            busy = true
            if (delayMs > 0L) delay(delayMs)
            var current = CodecController.readSnapshot(context, targetAddress) { HeadphoneManager.note(it) }
            if (tryAutoRestore && current.isA2dpConnected && current.deviceAddress.isNotBlank() &&
                autoRestoredAddr != current.deviceAddress
            ) {
                autoRestoredAddr = current.deviceAddress
                val restored = CodecController.autoRestoreIfNeeded(context, current.deviceAddress) {
                    HeadphoneManager.note(it)
                }
                if (restored != null) {
                    feedback = String.format(autoRestoredFmt, restored)
                    delay(600L)
                    current = CodecController.readSnapshot(context, current.deviceAddress) {
                        HeadphoneManager.note(it)
                    }
                }
            }
            snapshot = current
            busy = false
        }
    }

    val cdmLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            feedback = associateOkText
            HeadphoneManager.note("cdm: association approved")
            refreshCodec(delayMs = 500L, tryAutoRestore = true)
        } else {
            HeadphoneManager.note("cdm: association cancelled (${res.resultCode})")
        }
    }

    LaunchedEffect(hp.link, hp.deviceAddress) {
        refreshCodec(delayMs = if (hp.link == LinkState.CONNECTED) 900L else 0L, tryAutoRestore = true)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.codec_section),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(onClick = { refreshCodec() }, enabled = !busy) {
                    Text(stringResource(R.string.refresh))
                }
            }

            if (!snapshot.isA2dpConnected) {
                Text(stringResource(R.string.codec_not_connected), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }

            val detail = listOf(snapshot.currentCodecName, snapshot.sampleRateLabel, snapshot.bitsLabel)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            Text(
                if (detail.isNotBlank()) stringResource(R.string.codec_current, detail)
                else stringResource(R.string.codec_unknown),
                style = MaterialTheme.typography.bodyLarge
            )

            if (snapshot.cdmSupported && !snapshot.isAssociated && snapshot.deviceAddress.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        CdmHelper.requestAssociation(
                            context = context,
                            address = snapshot.deviceAddress,
                            onIntentSender = { sender ->
                                cdmLauncher.launch(IntentSenderRequest.Builder(sender).build())
                            },
                            onCreated = {
                                feedback = associateOkText
                                refreshCodec(delayMs = 400L)
                            },
                            onError = { err ->
                                feedback = String.format(associateFailFmt, err)
                                HeadphoneManager.note("cdm: error $err")
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.codec_associate_btn))
                }
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.codec_associate_hint), style = MaterialTheme.typography.bodySmall)
            } else if (snapshot.isAssociated) {
                Text(stringResource(R.string.codec_associated), style = MaterialTheme.typography.bodySmall)
            }

            if (snapshot.selectable.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    snapshot.selectable.forEach { choice: CodecChoice ->
                        val active = choice.typeId == snapshot.currentCodecType &&
                            choice.name.equals(snapshot.currentCodecName, ignoreCase = true)
                        val onClick: () -> Unit = {
                            scope.launch {
                                busy = true
                                val targetQ = if (choice.isLdac) snapshot.ldacQuality ?: LdacQuality.AUTO_ABR else null
                                val targetBits = if (choice.isLdac) snapshot.currentBitsMask else BluetoothCodecConfig.BITS_PER_SAMPLE_NONE
                                val res = CodecController.applyCodec(
                                    context = context,
                                    targetAddress = snapshot.deviceAddress,
                                    choice = choice,
                                    ldacQuality = targetQ,
                                    bitsPerSample = targetBits,
                                    onLog = { HeadphoneManager.note(it) }
                                )
                                if (res.isSuccess) {
                                    CodecController.savePreference(
                                        context = context,
                                        address = snapshot.deviceAddress,
                                        codecType = choice.typeId,
                                        codecName = choice.name,
                                        bitsPerSample = targetBits,
                                        ldacSpecific1 = targetQ?.specific1 ?: 0L,
                                    )
                                }
                                feedback = res.fold(
                                    onSuccess = { String.format(switchOkFmt, choice.name) },
                                    onFailure = { String.format(switchFailFmt, it.message ?: it.javaClass.simpleName) }
                                )
                                delay(600L)
                                snapshot = CodecController.readSnapshot(context, snapshot.deviceAddress) {
                                    HeadphoneManager.note(it)
                                }
                                busy = false
                            }
                        }
                        if (active) {
                            Button(onClick = onClick, enabled = !busy) { Text(choice.name) }
                        } else {
                            OutlinedButton(onClick = onClick, enabled = !busy) { Text(choice.name) }
                        }
                    }
                }
            }

            // LDAC 啟用時提供 4 檔音質切換（990 / 660 / 330 / ABR）與位元深度切換（32 / 24 / 16 bit）
            val ldacChoice = snapshot.selectable.firstOrNull { it.isLdac }
            if (snapshot.isLdacActive && ldacChoice != null) {
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.codec_ldac_quality), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                val items = listOf(
                    LdacQuality.QUALITY_990 to R.string.ldac_990,
                    LdacQuality.BALANCED_660 to R.string.ldac_660,
                    LdacQuality.CONNECTION_330 to R.string.ldac_330,
                    LdacQuality.AUTO_ABR to R.string.ldac_abr,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items.forEach { (q, labelRes) ->
                        val selected = snapshot.ldacQuality == q
                        val label = stringResource(labelRes)
                        val onClick: () -> Unit = {
                            scope.launch {
                                busy = true
                                val res = CodecController.applyCodec(
                                    context = context,
                                    targetAddress = snapshot.deviceAddress,
                                    choice = ldacChoice,
                                    ldacQuality = q,
                                    bitsPerSample = snapshot.currentBitsMask,
                                    onLog = { HeadphoneManager.note(it) }
                                )
                                if (res.isSuccess) {
                                    CodecController.savePreference(
                                        context = context,
                                        address = snapshot.deviceAddress,
                                        codecType = ldacChoice.typeId,
                                        codecName = ldacChoice.name,
                                        bitsPerSample = snapshot.currentBitsMask,
                                        ldacSpecific1 = q.specific1,
                                    )
                                }
                                feedback = res.fold(
                                    onSuccess = { String.format(switchOkFmt, "LDAC $label") },
                                    onFailure = { String.format(switchFailFmt, it.message ?: it.javaClass.simpleName) }
                                )
                                delay(600L)
                                snapshot = CodecController.readSnapshot(context, snapshot.deviceAddress) {
                                    HeadphoneManager.note(it)
                                }
                                busy = false
                            }
                        }
                        if (selected) {
                            Button(onClick = onClick, enabled = !busy) { Text(label) }
                        } else {
                            OutlinedButton(onClick = onClick, enabled = !busy) { Text(label) }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.codec_ldac_bits), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                val bitItems = listOf(
                    BluetoothCodecConfig.BITS_PER_SAMPLE_32 to "32-bit",
                    BluetoothCodecConfig.BITS_PER_SAMPLE_24 to "24-bit",
                    BluetoothCodecConfig.BITS_PER_SAMPLE_16 to "16-bit",
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    bitItems.forEach { (mask, label) ->
                        val selected = (snapshot.currentBitsMask and mask) != 0
                        val onClick: () -> Unit = {
                            scope.launch {
                                busy = true
                                val targetQ = snapshot.ldacQuality ?: LdacQuality.AUTO_ABR
                                val res = CodecController.applyCodec(
                                    context = context,
                                    targetAddress = snapshot.deviceAddress,
                                    choice = ldacChoice,
                                    ldacQuality = targetQ,
                                    bitsPerSample = mask,
                                    onLog = { HeadphoneManager.note(it) }
                                )
                                if (res.isSuccess) {
                                    CodecController.savePreference(
                                        context = context,
                                        address = snapshot.deviceAddress,
                                        codecType = ldacChoice.typeId,
                                        codecName = ldacChoice.name,
                                        bitsPerSample = mask,
                                        ldacSpecific1 = targetQ.specific1,
                                    )
                                }
                                feedback = res.fold(
                                    onSuccess = { String.format(switchOkFmt, "LDAC $label") },
                                    onFailure = { String.format(switchFailFmt, it.message ?: it.javaClass.simpleName) }
                                )
                                delay(600L)
                                snapshot = CodecController.readSnapshot(context, snapshot.deviceAddress) {
                                    HeadphoneManager.note(it)
                                }
                                busy = false
                            }
                        }
                        if (selected) {
                            Button(onClick = onClick, enabled = !busy) { Text(label) }
                        } else {
                            OutlinedButton(onClick = onClick, enabled = !busy) { Text(label) }
                        }
                    }
                }
            }

            feedback?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundModeCard(hp: HeadphoneState) {
    val presets = listOf(
        1 to "1 FLAT",
        2 to "2 BASS",
        3 to "3 CLEAR",
        4 to "4 DYNAMIC",
        5 to "5 VOCAL",
    )
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.sound_mode), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                presets.forEach { (i, label) ->
                    val onClick: () -> Unit = { HeadphoneManager.setEqPreset(i) }
                    if (hp.eqPreset == i) {
                        Button(onClick) { Text(label) }
                    } else {
                        OutlinedButton(onClick) { Text(label) }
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
    val savedToastFmt = stringResource(R.string.eq_saved_toast)
    var slots by remember { mutableStateOf(EqSlots.load(context) { String.format(nameFmt, it) }) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var renamingIdx by remember { mutableStateOf<Int?>(null) }
    var saveAsGains by remember { mutableStateOf<List<Int>?>(null) }
    var showTuning by remember { mutableStateOf(false) }

    fun persist(next: List<EqSlot>) {
        slots = next
        EqSlots.save(context, next)
    }

    if (showTuning) {
        PersonalTuningDialog(
            slots = slots,
            onDismiss = { showTuning = false },
            onSaveToSlot = { idx, name, gains ->
                persist(slots.toMutableList().also { it[idx] = EqSlot(name, gains) })
                showTuning = false
                HeadphoneManager.applyCustomEq(idx, gains)
                Toast.makeText(context, String.format(savedToastFmt, name), Toast.LENGTH_SHORT).show()
            }
        )
    }

    renamingIdx?.let { idx ->
        val target = slots.getOrNull(idx)
        if (target != null) {
            EqNameDialog(
                title = stringResource(R.string.eq_rename_title),
                initialName = target.name,
                onDismiss = { renamingIdx = null },
                onConfirm = { newName ->
                    val finalName = newName.trim().ifBlank { String.format(nameFmt, idx + 1) }
                    persist(slots.toMutableList().also { it[idx] = target.copy(name = finalName) })
                    renamingIdx = null
                    Toast.makeText(context, String.format(savedToastFmt, finalName), Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    saveAsGains?.let { pendingGains ->
        EqNameDialog(
            title = stringResource(R.string.eq_save_as_title),
            initialName = String.format(nameFmt, slots.size + 1),
            onDismiss = { saveAsGains = null },
            onConfirm = { newName ->
                val finalName = newName.trim().ifBlank { String.format(nameFmt, slots.size + 1) }
                val newIdx = slots.size
                persist(slots + EqSlot(finalName, pendingGains))
                saveAsGains = null
                editing = null
                HeadphoneManager.applyCustomEq(newIdx, pendingGains)
                Toast.makeText(context, String.format(savedToastFmt, finalName), Toast.LENGTH_SHORT).show()
            }
        )
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.custom_eq),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium
                )
                if (hp.customEq != null) {
                    TextButton(onClick = { HeadphoneManager.disableCustomEq() }) {
                        Text(stringResource(R.string.eq_disable))
                    }
                }
            }
            Text(
                stringResource(if (hp.hasTuning) R.string.custom_eq_note else R.string.custom_eq_no_tuning),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { showTuning = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.tuning_open_btn))
            }
            Spacer(Modifier.height(8.dp))
            slots.forEachIndexed { i, slot ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        slot.name,
                        modifier = Modifier.weight(1f).clickable { renamingIdx = i },
                        style = MaterialTheme.typography.bodyLarge
                    )
                    IconButton(onClick = { renamingIdx = i }) {
                        Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.eq_rename_title))
                    }
                    if (slots.size > EqSlots.MIN_COUNT && i >= EqSlots.MIN_COUNT) {
                        IconButton(onClick = {
                            if (hp.customEq == i) HeadphoneManager.disableCustomEq()
                            if (editing == i) editing = null
                            persist(slots.filterIndexed { idx, _ -> idx != i })
                        }) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.eq_delete))
                        }
                    }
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
                    EqEditor(
                        slot = slot,
                        onSave = { saved ->
                            val named = if (saved.name.isBlank()) saved.copy(name = String.format(nameFmt, i + 1)) else saved
                            persist(slots.toMutableList().also { it[i] = named })
                            editing = null
                            HeadphoneManager.applyCustomEq(i, named.gains)
                            Toast.makeText(context, String.format(savedToastFmt, named.name), Toast.LENGTH_SHORT).show()
                        },
                        onSaveAsNew = { gains -> saveAsGains = gains }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { saveAsGains = List(Peq.FREQS.size) { 0 } },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.eq_add_new))
            }
        }
    }
}

@Composable
private fun EqNameDialog(
    title: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(24) },
                label = { Text(stringResource(R.string.eq_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(text) }) {
                Text(stringResource(R.string.eq_save_name_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun EqEditor(
    slot: EqSlot,
    onSave: (EqSlot) -> Unit,
    onSaveAsNew: (List<Int>) -> Unit,
) {
    var name by remember(slot) { mutableStateOf(slot.name) }
    var gains by remember(slot) { mutableStateOf(List(Peq.FREQS.size) { slot.gains.getOrElse(it) { 0 } }) }

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(24) },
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
                    onValueChangeFinished = { HeadphoneManager.previewCustomEq(gains) },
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
            OutlinedButton(
                onClick = {
                    val zero = gains.map { 0 }
                    gains = zero
                    HeadphoneManager.previewCustomEq(zero)
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.eq_reset))
            }
            OutlinedButton(
                onClick = { onSaveAsNew(gains) },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.eq_save_as))
            }
        }
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = { onSave(EqSlot(name.trim(), gains)) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.eq_save))
        }
    }
}

@Composable
private fun PairedHostsCard(hp: HeadphoneState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.paired_hosts_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            if (hp.pairedHosts.isEmpty()) {
                Text(stringResource(R.string.paired_hosts_waiting), style = MaterialTheme.typography.bodySmall)
            } else {
                hp.pairedHosts.forEachIndexed { idx, host ->
                    if (idx > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(host.name, style = MaterialTheme.typography.bodyLarge)
                            Text(host.address, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            stringResource(if (host.connected) R.string.paired_host_connected else R.string.paired_host_saved),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (host.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.paired_hosts_readonly_note), style = MaterialTheme.typography.bodySmall)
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
    var autoRestore by remember { mutableStateOf(prefs.getBoolean("auto_restore", true)) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }

    val selectedLanguageTag = AppLanguage.getSelectedTag(context)
    val systemLanguageLabel = stringResource(R.string.settings_language_system)
    val currentLanguageLabel = AppLanguage.options
        .firstOrNull { it.tag == selectedLanguageTag }
        ?.nativeName ?: systemLanguageLabel

    val checkingText = stringResource(R.string.checking_update)
    val noneText = stringResource(R.string.update_none)
    val failedText = stringResource(R.string.update_failed)
    val availableFmt = stringResource(R.string.update_available)

    if (showLanguageDialog) {
        LanguagePickerDialog(
            selectedTag = selectedLanguageTag,
            systemLabel = systemLanguageLabel,
            onDismiss = { showLanguageDialog = false },
            onSelect = { tag ->
                showLanguageDialog = false
                AppLanguage.apply(context, tag)
            }
        )
    }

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
            Text(stringResource(R.string.settings_general), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.settings_theme_title), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.settings_theme_desc), style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showLanguageDialog = true }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.settings_language_title),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        currentLanguageLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = null
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SwitchRow(
                title = stringResource(R.string.auto_restore_title),
                desc = stringResource(R.string.auto_restore_desc),
                checked = autoRestore,
            ) {
                autoRestore = it
                prefs.edit().putBoolean("auto_restore", it).apply()
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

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
            }
            Spacer(Modifier.height(6.dp))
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

@Composable
private fun LanguagePickerDialog(
    selectedTag: String,
    systemLabel: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_language_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                AppLanguage.options.forEach { option ->
                    val label = option.nativeName ?: systemLabel
                    val selected = option.tag == selectedTag
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option.tag) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun AboutCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.settings_about_desc), style = MaterialTheme.typography.bodySmall)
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
    val logLabel = stringResource(R.string.diagnostics)
    val introText = stringResource(R.string.report_intro)
    val noMailText = stringResource(R.string.no_mail_app)
    val pickFirstText = stringResource(R.string.pick_first)
    val scope = rememberCoroutineScope()
    var probing by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }

    fun copyReport() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(logLabel, LogReporter.buildReport(context, HeadphoneManager.state.value, HeadphoneManager.log.value)))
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
                                // 一次性偵測：藍牙編碼 / CDM 狀態 + Android 系統軟體 EQ 能力（唯讀不影響音訊）
                                val addr = hp.deviceAddress.ifBlank { targets.firstOrNull()?.address }
                                AudioEqProbe.run(context, addr)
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
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { showLog = !showLog }) {
                Text(stringResource(if (showLog) R.string.hide_log else R.string.show_log))
            }
            if (showLog) {
                lines.takeLast(40).forEach {
                    Text(text = it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
        }
    }
}
