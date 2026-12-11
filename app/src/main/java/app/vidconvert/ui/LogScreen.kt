package app.vidconvert.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.vidconvert.R
import app.vidconvert.core.Fmt
import app.vidconvert.core.Lang
import app.vidconvert.core.Logx
import app.vidconvert.ui.theme.MonoStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogScreen(onSaveAs: (File) -> Unit) {
    val ctx = LocalContext.current
    var reload by remember { mutableIntStateOf(0) }
    var files by remember { mutableStateOf(Logx.files()) }
    var selected by remember { mutableStateOf(Logx.currentFile?.takeIf { it.exists() } ?: Logx.files().firstOrNull()) }
    var lines by remember { mutableStateOf(listOf<String>()) }
    var loading by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(Logx.manualOn) }
    val unreadable = stringResource(R.string.log_unreadable)

    LaunchedEffect(selected, reload) {
        val f = selected
        if (f == null) { lines = emptyList(); return@LaunchedEffect }
        loading = true
        Logx.flushBlocking(600)
        lines = withContext(Dispatchers.IO) {
            runCatching { f.readLines().takeLast(4000) }.getOrElse { listOf(String.format(unreadable, it.message ?: "")) }
        }
        loading = false
    }

    Column(Modifier.fillMaxWidth()) {
        SectionCard(stringResource(R.string.menu_log), stringResource(R.string.log_screen_hint)) {
            Text(logStatusText(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            if (!manual && !Logx.isActive()) {
                Spacer(Modifier.height(6.dp))
                FilledTonalButton(
                    onClick = { manual = true; Logx.setManual(true) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.log_now)) }
            }
            Spacer(Modifier.height(8.dp))
            if (files.isEmpty()) {
                Text(stringResource(R.string.log_none), style = MaterialTheme.typography.bodySmall)
            } else {
                Picker(
                    stringResource(R.string.log_session), files, selected, { f ->
                        f.name.removePrefix(Logx.FILE_PREFIX).removeSuffix(".txt") + "   (" + Fmt.size(f.length()) + ")"
                    }
                ) { selected = it }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { selected?.let { shareLog(ctx, it) } },
                    enabled = selected != null, modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.log_share), maxLines = 1) }
                OutlinedButton(
                    onClick = { selected?.let(onSaveAs) },
                    enabled = selected != null, modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.log_save), maxLines = 1) }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    files = Logx.files()
                    selected = Logx.currentFile?.takeIf { it.exists() } ?: files.firstOrNull()
                    reload++
                }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.log_reload), maxLines = 1) }
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    enabled = files.isNotEmpty(), modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.log_delete), maxLines = 1) }
            }
        }

        if (loading) {
            Text(stringResource(R.string.log_loading), Modifier.padding(16.dp))
        } else {
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                if (lines.isEmpty() && selected != null) {
                    item { Text(stringResource(R.string.log_empty), Modifier.padding(8.dp)) }
                }
                items(lines.size) { i ->
                    Text(
                        lines[i],
                        style = MonoStyle,
                        maxLines = 1,
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.log_delete_confirm_title),
            text = stringResource(R.string.log_delete_confirm_text),
            confirm = stringResource(R.string.log_delete),
            onConfirm = {
                confirmDelete = false
                Logx.deleteAll()
                files = Logx.files()
                selected = Logx.currentFile?.takeIf { it.exists() }
                reload++
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

private fun shareLog(ctx: Context, f: File) {
    runCatching {
        Logx.flushBlocking(800)
        val texts = Lang.localized(ctx)
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(f.lastModified()))
        ctx.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, texts.getString(R.string.log_share_subject, stamp))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, texts.getString(R.string.log_share_title)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
