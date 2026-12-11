package app.vidconvert.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.vidconvert.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vidconvert.core.Fmt
import app.vidconvert.model.JobStatus
import app.vidconvert.queue.QueueRepo

@Composable
fun QueueScreen(vm: MainViewModel) {
    val items by QueueRepo.items.collectAsState()
    val running by QueueRepo.running.collectAsState()
    val paused by QueueRepo.paused.collectAsState()

    Column(Modifier.fillMaxWidth()) {
        SectionCard(
            stringResource(R.string.queue_title),
            stringResource(
                R.string.queue_summary,
                items.count { !it.state.done },
                items.count { it.state.status == JobStatus.DONE },
                items.count { it.state.status == JobStatus.FAILED }
            )
        ) {
            if (items.isNotEmpty()) {
                LinearProgressIndicator(
                    progress = { QueueRepo.overallProgressOf(items) },
                    modifier = Modifier.fillMaxWidth().height(8.dp)
                )
                Text(
                    stringResource(R.string.queue_overall, Fmt.percent(QueueRepo.overallProgressOf(items))),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Spacer(Modifier.height(10.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!running) {
                    Button(
                        onClick = { vm.startQueue() },
                        enabled = items.any { !it.state.done },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.queue_start)) }
                } else if (paused) {
                    Button(onClick = { vm.resumeQueue() }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.queue_resume)) }
                } else {
                    Button(onClick = { vm.pauseQueue() }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.queue_pause)) }
                }
                OutlinedButton(onClick = { vm.skipCurrent() }, enabled = running) { Text(stringResource(R.string.queue_skip)) }
                OutlinedButton(onClick = { vm.stopQueue() }, enabled = running) { Text(stringResource(R.string.queue_stop)) }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { QueueRepo.clearFinished() }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.queue_clear_done))
                }
                OutlinedButton(onClick = { QueueRepo.resetFailed() }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.queue_retry))
                }
            }
        }

        if (items.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.queue_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return
        }

        LazyColumn(Modifier.fillMaxWidth()) {
            items(items.size) { i ->
                val item = items[i]
                val st = item.state
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = when (st.status) {
                            JobStatus.RUNNING -> MaterialTheme.colorScheme.primaryContainer
                            JobStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.job.title, style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    stringResource(item.job.kind.labelRes) + " → " + item.job.spec.containerId.uppercase() + " · " + stringResource(statusRes(st.status)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (st.status == JobStatus.QUEUED) {
                                IconButton(onClick = { QueueRepo.moveUp(item.job.id) }) {
                                    Icon(Icons.Filled.ArrowUpward, stringResource(R.string.move_up), Modifier.size(18.dp))
                                }
                                IconButton(onClick = { QueueRepo.moveDown(item.job.id) }) {
                                    Icon(Icons.Filled.ArrowDownward, stringResource(R.string.move_down), Modifier.size(18.dp))
                                }
                            }
                            IconButton(onClick = { QueueRepo.remove(item.job.id) }) {
                                Icon(Icons.Filled.Close, stringResource(R.string.remove), Modifier.size(18.dp))
                            }
                        }
                        if (st.status == JobStatus.RUNNING) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { st.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                "${Fmt.percent(st.progress)} · ${st.stage}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (st.message.isNotBlank() && st.done) {
                            Text(
                                st.message, style = MaterialTheme.typography.bodySmall,
                                color = if (st.status == JobStatus.FAILED) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        st.outputs.forEach {
                            Text(
                                "→ $it", style = MaterialTheme.typography.bodySmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (st.finishedAt > st.startedAt && st.startedAt > 0) {
                            Text(
                                stringResource(R.string.duration, Fmt.timeShort(st.finishedAt - st.startedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

private fun statusRes(s: JobStatus) = when (s) {
    JobStatus.QUEUED -> R.string.status_queued
    JobStatus.RUNNING -> R.string.status_running
    JobStatus.DONE -> R.string.status_done
    JobStatus.FAILED -> R.string.status_failed
    JobStatus.CANCELLED -> R.string.status_cancelled
    JobStatus.SKIPPED -> R.string.status_skipped
}
