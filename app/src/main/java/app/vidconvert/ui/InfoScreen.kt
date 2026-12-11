package app.vidconvert.ui

import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.vidconvert.R
import androidx.compose.ui.unit.dp
import app.vidconvert.engine.Engine
import app.vidconvert.engine.HwCaps
import app.vidconvert.model.Codecs
import app.vidconvert.ui.theme.MonoStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun InfoScreen() {
    val caps by produceState(initialValue = emptyList<String>()) {
        value = withContext(Dispatchers.Default) { HwCaps.summary() }
    }

    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            SectionCard(stringResource(R.string.info_engine)) {
                KeyValue("FFmpeg", Engine.ffmpegVersion())
                KeyValue("ffmpeg-kit", Engine.kitVersion())
                KeyValue(stringResource(R.string.info_device), "${Build.MANUFACTURER} ${Build.MODEL}")
                KeyValue("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                KeyValue("ABI", Build.SUPPORTED_ABIS.firstOrNull() ?: "-")
                KeyValue(stringResource(R.string.info_cores), Runtime.getRuntime().availableProcessors().toString())
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.info_offline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            SectionCard(stringResource(R.string.info_hw_title), stringResource(R.string.info_hw_hint)) {
                caps.forEach {
                    Text(it, style = MonoStyle, maxLines = 1,
                        modifier = Modifier.horizontalScroll(rememberScrollState()))
                }
            }
        }
        item {
            SectionCard(stringResource(R.string.info_video_codecs)) {
                val importOnly = stringResource(R.string.info_import_only)
                val exportHwOnly = stringResource(R.string.info_export_hw_only)
                val exportBoth = stringResource(R.string.info_export_both)
                val exportCpu = stringResource(R.string.info_export_cpu)
                Codecs.video.filter { it.id != "copy" }.forEach { c ->
                    val dir = when {
                        c.swEncoder == null && c.mime == null -> importOnly
                        c.swEncoder == null -> exportHwOnly
                        c.hwEncoder != null -> exportBoth
                        else -> exportCpu
                    }
                    KeyValue(c.title(), dir)
                }
            }
        }
        item {
            SectionCard(stringResource(R.string.info_audio_codecs)) {
                val viaDevice = stringResource(R.string.info_export_device)
                val both = stringResource(R.string.info_import_export)
                Codecs.audio.filter { it.id != "copy" }.forEach { c ->
                    KeyValue(c.title(), if (c.encoder == null) viaDevice else both)
                }
            }
        }
        item {
            SectionCard(stringResource(R.string.container_label)) {
                Codecs.containers.forEach { KeyValue(it.label, "." + it.ext) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
