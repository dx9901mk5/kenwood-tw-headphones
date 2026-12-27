package com.dx9901mk5.twsheadphones.tuning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dx9901mk5.twsheadphones.R
import com.dx9901mk5.twsheadphones.rcsp.EqSlot
import com.dx9901mk5.twsheadphones.rcsp.HeadphoneManager
import com.dx9901mk5.twsheadphones.rcsp.Peq

private enum class TuningStage { CHOOSE, HEARING, AB_TEST, RESULT }

/**
 * 個人化音頻測試精靈：
 * - 模式 A：純音聽閾個人化測試（8 頻段漸強脈衝純音）
 * - 模式 B：音樂 A/B 盲測找聲音（5 輪即時 0x0E03 盲選）
 * 完成後可即時對比原音並一鍵存入自訂 EQ 1～5。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonalTuningDialog(
    slots: List<EqSlot>,
    onDismiss: () -> Unit,
    onSaveToSlot: (slotIndex: Int, name: String, gains: List<Int>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val player = remember { PureTonePlayer() }

    var stage by remember { mutableStateOf(TuningStage.CHOOSE) }
    var fromHearing by remember { mutableStateOf(true) }
    var didPreview by remember { mutableStateOf(false) }

    // 模式 A 狀態
    var hearingStep by remember { mutableIntStateOf(0) }
    var currentDb by remember { mutableFloatStateOf(PureTonePlayer.START_DB) }
    var hearingStarted by remember { mutableStateOf(false) }
    var hearingThresholds by remember { mutableStateOf(emptyList<Float>()) }

    // 模式 B 狀態
    var abStep by remember { mutableIntStateOf(0) }
    var abBase by remember { mutableStateOf(List(Peq.FREQS.size) { 0 }) }
    var abListeningA by remember { mutableStateOf(true) }

    // 結果頁狀態
    var resultGains by remember { mutableStateOf(List(Peq.FREQS.size) { 0 }) }
    var comparePersonal by remember { mutableStateOf(true) }
    var selectedSlot by remember { mutableIntStateOf(0) }
    val defaultHearingName = stringResource(R.string.tuning_default_hearing_name)
    val defaultAbName = stringResource(R.string.tuning_default_ab_name)
    var saveName by remember { mutableStateOf(defaultHearingName) }

    fun closeAndRestore() {
        player.stop()
        if (didPreview) HeadphoneManager.restoreAfterPreview()
        onDismiss()
    }

    DisposableEffect(Unit) {
        onDispose { player.stop() }
    }

    // 進入模式 A 且已按開始時，自動播當前頻段的漸強純音
    LaunchedEffect(stage, hearingStep, hearingStarted) {
        if (stage == TuningStage.HEARING && hearingStarted && hearingStep < PersonalTuning.HEARING_FREQS.size) {
            val freq = PersonalTuning.HEARING_FREQS[hearingStep]
            currentDb = PureTonePlayer.START_DB
            player.startRamp(
                scope = scope,
                freqHz = freq,
                onLevelDb = { db -> currentDb = db },
                onReachedMax = { /* 留在上限讓使用者決定按「聽到了」或「跳過」 */ }
            )
        } else {
            player.stop()
        }
    }

    // 進入模式 B 每一輪或切換 A/B 時即時送 0x0E03 試聽
    LaunchedEffect(stage, abStep, abListeningA) {
        if (stage == TuningStage.AB_TEST && abStep < PersonalTuning.AB_ROUNDS.size) {
            val round = PersonalTuning.AB_ROUNDS[abStep]
            val candidate = PersonalTuning.combine(abBase, if (abListeningA) round.deltaA else round.deltaB)
            didPreview = true
            HeadphoneManager.previewCustomEq(candidate)
        }
    }

    // 進入結果頁或切換「個人化 / 原音」比較時即時送 0x0E03
    LaunchedEffect(stage, comparePersonal) {
        if (stage == TuningStage.RESULT) {
            didPreview = true
            HeadphoneManager.previewCustomEq(if (comparePersonal) resultGains else List(Peq.FREQS.size) { 0 })
        }
    }

    AlertDialog(
        onDismissRequest = { closeAndRestore() },
        title = {
            Text(
                when (stage) {
                    TuningStage.CHOOSE -> stringResource(R.string.tuning_title)
                    TuningStage.HEARING -> stringResource(R.string.tuning_mode_hearing)
                    TuningStage.AB_TEST -> stringResource(R.string.tuning_mode_ab)
                    TuningStage.RESULT -> stringResource(R.string.tuning_result_title)
                }
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (stage) {
                    TuningStage.CHOOSE -> {
                        Text(stringResource(R.string.tuning_choose_desc), style = MaterialTheme.typography.bodyMedium)
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.tuning_mode_hearing), style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.tuning_mode_hearing_desc), style = MaterialTheme.typography.bodySmall)
                                Button(
                                    onClick = {
                                        fromHearing = true
                                        hearingStep = 0
                                        hearingThresholds = emptyList()
                                        hearingStarted = false
                                        stage = TuningStage.HEARING
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(stringResource(R.string.tuning_start_hearing)) }
                            }
                        }
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.tuning_mode_ab), style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.tuning_mode_ab_desc), style = MaterialTheme.typography.bodySmall)
                                Button(
                                    onClick = {
                                        fromHearing = false
                                        abStep = 0
                                        abBase = List(Peq.FREQS.size) { 0 }
                                        abListeningA = true
                                        stage = TuningStage.AB_TEST
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(stringResource(R.string.tuning_start_ab)) }
                            }
                        }
                    }

                    TuningStage.HEARING -> {
                        val total = PersonalTuning.HEARING_FREQS.size
                        val freq = PersonalTuning.HEARING_FREQS[hearingStep]
                        Text(
                            stringResource(R.string.tuning_step_progress, hearingStep + 1, total),
                            style = MaterialTheme.typography.labelLarge
                        )
                        LinearProgressIndicator(
                            progress = { (hearingStep + 1f) / total },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            stringResource(R.string.tuning_hearing_freq, if (freq >= 1000) "${freq / 1000} kHz" else "$freq Hz"),
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (!hearingStarted) {
                            Text(stringResource(R.string.tuning_hearing_prep), style = MaterialTheme.typography.bodySmall)
                            Button(
                                onClick = { hearingStarted = true },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(R.string.tuning_play_tone)) }
                        } else {
                            Text(
                                stringResource(R.string.tuning_hearing_level, currentDb.toInt()),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(stringResource(R.string.tuning_hearing_tip), style = MaterialTheme.typography.bodySmall)
                            fun record(db: Float) {
                                player.stop()
                                val nextList = hearingThresholds + db
                                hearingThresholds = nextList
                                if (hearingStep + 1 < total) {
                                    hearingStep += 1
                                } else {
                                    resultGains = PersonalTuning.hearingThresholdsToEq(nextList)
                                    saveName = defaultHearingName
                                    comparePersonal = true
                                    stage = TuningStage.RESULT
                                }
                            }
                            Button(
                                onClick = { record(currentDb) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(R.string.tuning_heard_it)) }
                            OutlinedButton(
                                onClick = { record(PureTonePlayer.MAX_DB) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(R.string.tuning_skip_band)) }
                        }
                    }

                    TuningStage.AB_TEST -> {
                        val total = PersonalTuning.AB_ROUNDS.size
                        val round = PersonalTuning.AB_ROUNDS[abStep]
                        Text(
                            stringResource(R.string.tuning_step_progress, abStep + 1, total),
                            style = MaterialTheme.typography.labelLarge
                        )
                        LinearProgressIndicator(
                            progress = { (abStep + 1f) / total },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(stringResource(R.string.tuning_ab_tip), style = MaterialTheme.typography.bodySmall)

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (abListeningA) {
                                Button(onClick = { abListeningA = true }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.tuning_listen_a))
                                }
                                OutlinedButton(onClick = { abListeningA = false }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.tuning_listen_b))
                                }
                            } else {
                                OutlinedButton(onClick = { abListeningA = true }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.tuning_listen_a))
                                }
                                Button(onClick = { abListeningA = false }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.tuning_listen_b))
                                }
                            }
                        }

                        fun pick(delta: List<Int>?) {
                            val nextBase = if (delta != null) PersonalTuning.combine(abBase, delta) else abBase
                            abBase = nextBase
                            if (abStep + 1 < total) {
                                abStep += 1
                                abListeningA = true
                            } else {
                                resultGains = nextBase
                                saveName = defaultAbName
                                comparePersonal = true
                                stage = TuningStage.RESULT
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Button(onClick = { pick(round.deltaA) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.tuning_pick_a))
                        }
                        Button(onClick = { pick(round.deltaB) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.tuning_pick_b))
                        }
                        OutlinedButton(onClick = { pick(null) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.tuning_pick_same))
                        }
                    }

                    TuningStage.RESULT -> {
                        Text(stringResource(R.string.tuning_result_desc), style = MaterialTheme.typography.bodySmall)
                        val summary = Peq.FREQS.indices.joinToString("  ") { i ->
                            val f = Peq.FREQS[i]
                            val fl = if (f >= 1000) "${f / 1000}k" else "$f"
                            val g = resultGains[i]
                            "$fl:${if (g > 0) "+" else ""}$g"
                        }
                        Text(summary, style = MaterialTheme.typography.bodySmall)

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (comparePersonal) {
                                Button(onClick = { comparePersonal = true }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.tuning_compare_personal))
                                }
                                OutlinedButton(onClick = { comparePersonal = false }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.tuning_compare_original))
                                }
                            } else {
                                OutlinedButton(onClick = { comparePersonal = true }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.tuning_compare_personal))
                                }
                                Button(onClick = { comparePersonal = false }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.tuning_compare_original))
                                }
                            }
                        }

                        OutlinedTextField(
                            value = saveName,
                            onValueChange = { saveName = it.take(20) },
                            label = { Text(stringResource(R.string.eq_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(stringResource(R.string.tuning_pick_slot), style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            slots.forEachIndexed { idx, slot ->
                                if (selectedSlot == idx) {
                                    Button(onClick = { selectedSlot = idx }) { Text("${idx + 1}. ${slot.name}") }
                                } else {
                                    OutlinedButton(onClick = { selectedSlot = idx }) { Text("${idx + 1}. ${slot.name}") }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (stage == TuningStage.RESULT) {
                Button(
                    onClick = {
                        player.stop()
                        val finalName = saveName.trim().ifBlank {
                            if (fromHearing) defaultHearingName else defaultAbName
                        }
                        onSaveToSlot(selectedSlot, finalName, resultGains)
                    }
                ) {
                    Text(stringResource(R.string.eq_save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { closeAndRestore() }) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
