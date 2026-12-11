package app.vidconvert.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vidconvert.R
import app.vidconvert.core.Eta
import app.vidconvert.core.Fmt
import app.vidconvert.core.Lang
import app.vidconvert.model.AudioCodecDef
import app.vidconvert.model.JobStatus
import app.vidconvert.model.VideoCodecDef
import app.vidconvert.queue.QueueRepo
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ Bezeichnungen

@Composable
fun VideoCodecDef.title(): String = labelRes?.let { stringResource(it) } ?: label

@Composable
fun AudioCodecDef.title(): String = labelRes?.let { stringResource(it) } ?: label

@Composable
fun textOf(res: Int?): String? = res?.let { stringResource(it) }

@Composable
fun etaText(ms: Long): String =
    if (ms < 0) stringResource(R.string.eta_unknown) else stringResource(R.string.eta_approx, Fmt.timeShort(ms))

// ------------------------------------------------------------------ Dialog

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

// ------------------------------------------------------------------ Fortschritt

/**
 * Fortschrittsleiste während eine Warteschlange läuft: Prozent, vergangene Zeit und
 * geschätzte Restzeit – für die ganze Warteschlange und für die aktuelle Datei.
 */
@Composable
fun ProgressPanel() {
    val items by QueueRepo.items.collectAsState()
    val running by QueueRepo.running.collectAsState()
    val paused by QueueRepo.paused.collectAsState()
    if (!running) return

    val now by produceState(System.currentTimeMillis(), running) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    val overall = QueueRepo.overallProgressOf(items)
    val elapsed = QueueRepo.runElapsedMs(now)
    val remaining = Eta.remainingMs(elapsed, overall, QueueRepo.progressAtRunStart)
    val doneCount = items.count { it.state.done }
    val cur = items.firstOrNull { it.state.status == JobStatus.RUNNING }

    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                stringResource(if (paused) R.string.progress_paused_title else R.string.progress_title),
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { overall }, modifier = Modifier.fillMaxWidth().height(8.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.progress_overall, Fmt.percent(overall), doneCount, items.size),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                stringResource(R.string.progress_times, Fmt.timeShort(elapsed), etaText(remaining)),
                style = MaterialTheme.typography.bodySmall
            )
            if (cur != null) {
                val p = cur.state.progress
                val el = if (cur.state.startedAt > 0) (now - cur.state.startedAt).coerceAtLeast(0) else 0L
                Spacer(Modifier.height(8.dp))
                Text(
                    cur.job.title, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                Text(
                    stringResource(
                        R.string.progress_file, Fmt.percent(p), Fmt.timeShort(el), etaText(Eta.remainingMs(el, p))
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                if (cur.state.stage.isNotBlank()) {
                    Text(
                        cur.state.stage, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Sprache

@Composable
private fun LanguageOptions(current: String, onSelect: (String) -> Unit) {
    Column {
        Lang.all.forEach { l ->
            Row(
                Modifier.fillMaxWidth()
                    .selectable(selected = l.code == current, role = Role.RadioButton) { onSelect(l.code) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = l.code == current, onClick = null)
                Spacer(Modifier.width(10.dp))
                Text(l.nativeName, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Sprachwahl in den Einstellungen – standardmäßig eingeklappt. */
@Composable
fun LanguageCard(current: String, onSelect: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    SectionCard(stringResource(R.string.settings_language), Lang.nameOf(current)) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Language, null)
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(if (expanded) R.string.language_hide else R.string.language_show),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
        }
        if (expanded) LanguageOptions(current, onSelect)
    }
}

/** Erster Start der GitHub-Ausgabe: Sprache wählen, dann weiter. */
@Composable
fun LanguageSetupScreen(current: String, onSelect: (String) -> Unit, onContinue: () -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Language, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.lang_setup_title), style = MaterialTheme.typography.headlineSmall)
        }
        Text(
            stringResource(R.string.lang_setup_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyColumn(Modifier.weight(1f)) {
            items(Lang.all) { l ->
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(selected = l.code == current, role = Role.RadioButton) { onSelect(l.code) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = l.code == current, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(l.nativeName, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.btn_continue))
        }
    }
}
