package app.vidconvert.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.vidconvert.R
import app.vidconvert.core.Fmt
import app.vidconvert.core.Lang
import app.vidconvert.core.LogPolicy
import app.vidconvert.core.Logx
import app.vidconvert.core.SettingsStore
import app.vidconvert.core.Storage
import app.vidconvert.model.SpeedProfile
import app.vidconvert.model.WorkMode
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@Composable
fun SettingsScreen(vm: MainViewModel, onPickOutput: () -> Unit, onChangeLanguage: (String) -> Unit) {
    val s by SettingsStore.state.collectAsState()
    val ctx = LocalContext.current
    val cores = Runtime.getRuntime().availableProcessors()
    val modeLabels = WorkMode.entries.associateWith { stringResource(it.labelRes) }
    val speedLabels = SpeedProfile.entries.associateWith { stringResource(it.labelRes) }
    val threadsAuto = stringResource(R.string.threads_auto, cores)
    val existsLabels = mapOf(
        "rename" to stringResource(R.string.exists_rename),
        "overwrite" to stringResource(R.string.exists_overwrite),
        "skip" to stringResource(R.string.exists_skip)
    )
    val tempCleared = stringResource(R.string.temp_cleared)

    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            LanguageCard(Lang.code(ctx), onChangeLanguage)
        }

        item {
            SectionCard(stringResource(R.string.work_mode), stringResource(s.mode.descRes)) {
                Picker(stringResource(R.string.mode_label), WorkMode.entries.toList(), s.mode, { modeLabels[it] ?: it.name }) { m ->
                    SettingsStore.update { it.copy(mode = m) }
                }
                Spacer(Modifier.height(8.dp))
                Picker(
                    stringResource(R.string.speed_profile), SpeedProfile.entries.toList(), s.speed,
                    { speedLabels[it] ?: it.name }
                ) { p -> SettingsStore.update { it.copy(speed = p) } }
                SwitchRow(
                    stringResource(R.string.hw_strict), stringResource(R.string.hw_strict_hint), s.hwStrict
                ) { v -> SettingsStore.update { it.copy(hwStrict = v) } }
                Spacer(Modifier.height(4.dp))
                Picker(
                    stringResource(R.string.cpu_threads), listOf(0) + (1..cores).toList(), s.threads,
                    { if (it == 0) threadsAuto else "$it" }
                ) { t -> SettingsStore.update { it.copy(threads = t) } }
            }
        }

        item {
            SectionCard(stringResource(R.string.btn_files)) {
                SwitchRow(
                    stringResource(R.string.recurse), stringResource(R.string.recurse_hint), s.recurseSubfolders
                ) { v -> SettingsStore.update { it.copy(recurseSubfolders = v) } }
                Spacer(Modifier.height(8.dp))
                Picker(
                    stringResource(R.string.if_exists),
                    listOf("rename", "overwrite", "skip"), s.overwritePolicy,
                    { existsLabels[it] ?: it }
                ) { p -> SettingsStore.update { it.copy(overwritePolicy = p) } }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = s.nameSuffix,
                    onValueChange = { v -> SettingsStore.update { it.copy(nameSuffix = v.take(24)) } },
                    label = { Text(stringResource(R.string.name_suffix)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SwitchRow(
                    stringResource(R.string.delete_source), stringResource(R.string.delete_source_hint),
                    s.deleteSourceAfter
                ) { v -> SettingsStore.update { it.copy(deleteSourceAfter = v) } }
            }
        }

        item {
            SectionCard(
                stringResource(R.string.out_title),
                if (s.outputFolder.isBlank()) stringResource(R.string.out_not_set_input)
                else s.outputLabel.ifBlank { s.outputFolder }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onPickOutput, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.btn_choose_folder))
                    }
                    OutlinedButton(onClick = {
                        SettingsStore.update { it.copy(outputFolder = "", outputLabel = "", outputIsTree = false) }
                    }) { Text(stringResource(R.string.btn_reset)) }
                }
            }
        }

        item {
            SectionCard(stringResource(R.string.background_title), stringResource(R.string.background_limit_hint)) {
                SwitchRow(stringResource(R.string.autostart), null, s.autoStartQueue) { v ->
                    SettingsStore.update { it.copy(autoStartQueue = v) }
                }
                SwitchRow(
                    stringResource(R.string.keep_awake), stringResource(R.string.keep_awake_hint), s.keepAwake
                ) { v -> SettingsStore.update { it.copy(keepAwake = v) } }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { openBatterySettings(ctx) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.battery_btn)) }
                Text(
                    stringResource(R.string.battery_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SectionCard(
                stringResource(R.string.storage_title),
                if (Storage.hasAllFilesAccess()) stringResource(R.string.storage_granted)
                else stringResource(R.string.storage_missing)
            ) {
                if (!Storage.hasAllFilesAccess()) {
                    Button(onClick = { openAllFilesAccess(ctx) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.storage_btn))
                    }
                }
            }
        }

        item {
            LogSettingsCard(s.logMinutes, s.logPermanent, s.verboseLog)
        }

        item {
            SectionCard(stringResource(R.string.temp_title)) {
                OutlinedButton(
                    onClick = { Storage.clearTemp(ctx); vm.notify(tempCleared) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.clear_temp)) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Status des Debug-Protokolls als Text („aktiv bis …“, „unbegrenzt“, „inaktiv“). */
@Composable
fun logStatusText(): String {
    val now by produceState(System.currentTimeMillis()) {
        while (true) { value = System.currentTimeMillis(); delay(5000) }
    }
    val until = Logx.activeUntil
    return when {
        !Logx.isActive(now) -> stringResource(R.string.log_status_inactive)
        until == LogPolicy.UNLIMITED -> stringResource(R.string.log_status_unlimited)
        else -> {
            val sameDay = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.DAY_OF_YEAR) ==
                Calendar.getInstance().apply { timeInMillis = until }.get(Calendar.DAY_OF_YEAR)
            val fmt = if (sameDay) DateFormat.getTimeInstance(DateFormat.SHORT, Fmt.locale)
            else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Fmt.locale)
            stringResource(R.string.log_status_active_until, fmt.format(Date(until)))
        }
    }
}

@Composable
private fun LogSettingsCard(minutes: Int, permanent: Boolean, verbose: Boolean) {
    var manual by remember { mutableStateOf(Logx.manualOn) }
    var minutesText by remember(minutes) { mutableIntStateOf(minutes) }
    SectionCard(stringResource(R.string.menu_log), stringResource(R.string.log_rule_hint)) {
        Text(logStatusText(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        FilledTonalButton(
            onClick = { manual = !manual; Logx.setManual(manual) },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(if (manual) R.string.log_now_off else R.string.log_now)) }
        Text(
            stringResource(R.string.log_now_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        SwitchRow(stringResource(R.string.log_permanent), null, permanent) { v ->
            SettingsStore.update { it.copy(logPermanent = v) }
        }
        NumberField(
            stringResource(R.string.log_minutes), minutesText, enabled = !permanent, modifier = Modifier.fillMaxWidth()
        ) { m ->
            minutesText = m
            if (m > 0) SettingsStore.update { it.copy(logMinutes = LogPolicy.clampMinutes(m)) }
        }
        Spacer(Modifier.height(4.dp))
        SwitchRow(stringResource(R.string.verbose), stringResource(R.string.verbose_hint), verbose) { v ->
            SettingsStore.update { it.copy(verboseLog = v) }
        }
    }
}

private fun openAllFilesAccess(ctx: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

private fun openBatterySettings(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
