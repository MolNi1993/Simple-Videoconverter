package app.vidconvert.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.vidconvert.R
import app.vidconvert.core.Fmt
import app.vidconvert.core.MediaRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: MainViewModel) {
    val inputs by vm.inputs.collectAsState()
    val spec by vm.spec.collectAsState()
    val idx by vm.editIndex.collectAsState()
    val start by vm.trimStart.collectAsState()
    val end by vm.trimEnd.collectAsState()
    val cuts by vm.cutRanges.collectAsState()
    val splits by vm.splitPoints.collectAsState()
    val ref = inputs.getOrNull(idx)
    val info = vm.infoOf(ref)
    val duration = info?.durationMs ?: 0L

    if (inputs.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.edit_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            SectionCard(stringResource(R.string.edit_file)) {
                Picker(stringResource(R.string.edit_file_pick), inputs, ref, { it.name }) { r ->
                    vm.selectForEdit(inputs.indexOf(r))
                }
                if (info != null && info.ok) {
                    Spacer(Modifier.height(8.dp))
                    KeyValue(stringResource(R.string.length), Fmt.timeLong(duration))
                    KeyValue(stringResource(R.string.content), info.describe())
                }
            }
        }

        item {
            SectionCard(stringResource(R.string.edit_preview)) {
                Thumbnail(ref, start)
                Spacer(Modifier.height(10.dp))
                if (duration > 0) {
                    RangeSlider(
                        value = start.toFloat()..end.coerceAtLeast(start + 1).toFloat(),
                        onValueChange = { r ->
                            vm.trimStart.value = r.start.toLong().coerceIn(0, duration)
                            vm.trimEnd.value = r.endInclusive.toLong().coerceIn(0, duration)
                        },
                        valueRange = 0f..duration.toFloat()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(Fmt.timeLong(start), style = MaterialTheme.typography.bodySmall)
                        Text(
                            stringResource(R.string.selection, Fmt.timeShort(end - start)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(Fmt.timeLong(end), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(8.dp))
                NudgeRow(stringResource(R.string.start), start, duration) { vm.trimStart.value = it.coerceIn(0, end) }
                NudgeRow(stringResource(R.string.end), end, duration) { vm.trimEnd.value = it.coerceIn(start, duration) }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.trimEnd.value = duration; vm.trimStart.value = start },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.trim_start_only)) }
                    OutlinedButton(
                        onClick = { vm.trimStart.value = 0 },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.trim_end_only)) }
                }
            }
        }

        item {
            SectionCard(
                stringResource(R.string.mode_title),
                if (spec.video.copyVideo) stringResource(R.string.mode_copy_hint)
                else stringResource(R.string.mode_encode_hint)
            ) {
                SwitchRow(
                    stringResource(R.string.mode_copy_switch), null,
                    spec.video.copyVideo
                ) { v ->
                    vm.updateSpec {
                        it.copy(
                            video = it.video.copy(copyVideo = v, codecId = if (v) "copy" else "h264"),
                            audio = it.audio.copy(copyAudio = v, codecId = if (v) "copy" else "aac_lc")
                        )
                    }
                }
            }
        }

        item {
            SectionCard(stringResource(R.string.kind_trim), stringResource(R.string.trim_hint)) {
                Button(onClick = { vm.enqueueTrim() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.ContentCut, null); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.trim_btn, Fmt.timeShort(start), Fmt.timeShort(end)))
                }
            }
        }

        item {
            SectionCard(stringResource(R.string.kind_cut), stringResource(R.string.cut_hint)) {
                FilledTonalButton(onClick = { vm.addCutRange() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.cut_add))
                }
                cuts.forEachIndexed { i, (a, b) ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${i + 1}.  ${Fmt.timeLong(a)} – ${Fmt.timeLong(b)}",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            vm.cutRanges.value = cuts.toMutableList().also { it.removeAt(i) }
                        }) { Icon(Icons.Filled.Delete, stringResource(R.string.remove)) }
                    }
                }
                if (cuts.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = { vm.enqueueCut() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.cut_btn, cuts.size))
                    }
                }
            }
        }

        item {
            var minutes by remember { mutableStateOf(5) }
            SectionCard(stringResource(R.string.kind_split), stringResource(R.string.split_hint)) {
                FilledTonalButton(
                    onClick = { vm.addSplitPoint(start) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.split_add, Fmt.timeLong(start))) }
                if (splits.isNotEmpty()) {
                    Text(
                        splits.joinToString("  ·  ") { Fmt.timeShort(it) },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.enqueueSplit() }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.split_btn, splits.size + 1))
                        }
                        OutlinedButton(onClick = { vm.splitPoints.value = emptyList() }) { Text(stringResource(R.string.btn_clear)) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(stringResource(R.string.minutes_per_part), minutes, modifier = Modifier.weight(1f)) { minutes = it }
                    OutlinedButton(onClick = { vm.enqueueSplitEvery(minutes * 60_000L) }) {
                        Text(stringResource(R.string.split_even))
                    }
                }
            }
        }

        item {
            SectionCard(stringResource(R.string.kind_join), stringResource(R.string.join_hint)) {
                Button(
                    onClick = { vm.enqueueJoin() },
                    enabled = inputs.size >= 2,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.join_btn, inputs.size)) }
                if (inputs.size < 2) {
                    Text(
                        stringResource(R.string.join_need_two),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun NudgeRow(label: String, value: Long, max: Long, onSet: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp))
        Text(Fmt.timeLong(value), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        val tenth = Fmt.oneDecimal(0.1)
        listOf(-1000L to "−1 s", -100L to "−$tenth", 100L to "+$tenth", 1000L to "+1 s").forEach { (d, t) ->
            OutlinedButton(
                onClick = { onSet((value + d).coerceIn(0, max)) },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.padding(horizontal = 2.dp)
            ) { Text(t, style = MaterialTheme.typography.labelSmall) }
        }
    }
}

@Composable
private fun Thumbnail(ref: MediaRef?, atMs: Long) {
    val ctx = LocalContext.current
    var bmp by remember(ref?.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(ref?.key, atMs / 1000) {
        if (ref == null) return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) {
            runCatching {
                MediaMetadataRetriever().use { r ->
                    when (ref) {
                        is MediaRef.PathRef -> r.setDataSource(ref.file.absolutePath)
                        is MediaRef.SafRef -> {
                            val p = ref.realPath(ctx)
                            if (p != null) r.setDataSource(p) else r.setDataSource(ctx, ref.uri)
                        }
                    }
                    r.getFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            }.getOrNull()
        }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
        } else {
            Text(stringResource(R.string.no_preview), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
