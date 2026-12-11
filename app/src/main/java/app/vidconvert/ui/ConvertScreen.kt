package app.vidconvert.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vidconvert.R
import app.vidconvert.core.Fmt
import app.vidconvert.core.SettingsStore
import app.vidconvert.core.Storage
import app.vidconvert.model.AspectMode
import app.vidconvert.model.Codecs
import app.vidconvert.model.FrameRateMode
import app.vidconvert.model.RateControl
import app.vidconvert.model.ScaleMode
import app.vidconvert.model.SpeedProfile
import app.vidconvert.model.WorkMode

@Composable
fun ConvertScreen(
    vm: MainViewModel,
    onPickFiles: () -> Unit,
    onPickFolder: () -> Unit,
    onPickOutput: () -> Unit
) {
    val inputs by vm.inputs.collectAsState()
    val infos by vm.infos.collectAsState()
    val spec by vm.spec.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val settings by SettingsStore.state.collectAsState()

    val container = Codecs.containerById(spec.containerId) ?: Codecs.containers.first()
    val vDef = Codecs.videoById(spec.video.codecId)
    val aDef = Codecs.audioById(spec.audio.codecId)
    val videoEnabled = !container.audioOnly && !spec.video.removeVideo
    val reEncodeVideo = videoEnabled && !spec.video.copyVideo

    // Übersetzte Bezeichnungen vorab holen (Picker erwartet eine einfache Funktion)
    val hwOnlyFmt = stringResource(R.string.codec_hw_only)
    val videoLabels = Codecs.video.associate { it.id to it.title() }
    val audioLabels = Codecs.audio.associate { it.id to it.title() }
    val scaleLabels = ScaleMode.entries.associateWith { stringResource(it.labelRes) }
    val aspectLabels = AspectMode.entries.associateWith { stringResource(it.labelRes) }
    val fpsLabels = FrameRateMode.entries.associateWith { stringResource(it.labelRes) }
    val rcLabels = RateControl.entries.associateWith { stringResource(it.labelRes) }
    val modeLabels = WorkMode.entries.associateWith { stringResource(it.labelRes) }
    val speedLabels = SpeedProfile.entries.associateWith { stringResource(it.labelRes) }
    val none = stringResource(R.string.rotation_none)
    val likeSource = stringResource(R.string.like_source)
    val mono = stringResource(R.string.mono)
    val stereo = stringResource(R.string.stereo)

    LazyColumn(Modifier.fillMaxWidth()) {

        // ------------------------------------------------ Eingabe
        item {
            SectionCard(stringResource(R.string.conv_inputs_title), stringResource(R.string.conv_inputs_hint)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onPickFiles, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.VideoFile, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.btn_files))
                    }
                    FilledTonalButton(onClick = onPickFolder, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.btn_folder))
                    }
                }
                if (inputs.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.conv_inputs_summary, inputs.size, Fmt.size(inputs.sumOf { it.sizeBytes })),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { vm.clearInputs() }) { Text(stringResource(R.string.btn_clear)) }
                    }
                }
                if (scanning) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.conv_scanning))
                    }
                }
            }
        }

        items(inputs.size) { idx ->
            val ref = inputs[idx]
            val info = infos[ref.key]
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(ref.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (info == null) stringResource(R.string.conv_analyzing)
                        else if (!info.ok) stringResource(R.string.conv_unreadable)
                        else "${Fmt.timeShort(info.durationMs)} · ${info.describe()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { vm.removeAt(idx) }) { Icon(Icons.Filled.Close, stringResource(R.string.remove)) }
            }
        }

        // ------------------------------------------------ Ausgabeordner
        item {
            SectionCard(
                stringResource(R.string.out_title),
                if (settings.outputFolder.isBlank()) stringResource(R.string.out_not_set_input) else null
            ) {
                if (settings.outputFolder.isNotBlank()) {
                    Text(
                        settings.outputLabel.ifBlank { settings.outputFolder },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(6.dp))
                }
                if (settings.outputFolder.isBlank() && !Storage.hasAllFilesAccess()) {
                    Text(
                        stringResource(R.string.out_need_access),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onPickOutput, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.CreateNewFolder, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.btn_choose))
                    }
                    if (settings.outputFolder.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                SettingsStore.update { it.copy(outputFolder = "", outputLabel = "", outputIsTree = false) }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.btn_reset)) }
                    }
                }
            }
        }

        // ------------------------------------------------ Container
        item {
            SectionCard(stringResource(R.string.container_title), textOf(container.noteRes)) {
                Picker(
                    stringResource(R.string.container_label), Codecs.containers, container, { "${it.label}  (.${it.ext})" }
                ) { vm.setContainer(it.id) }
            }
        }

        // ------------------------------------------------ Video
        if (!container.audioOnly) {
            item {
                SectionCard(stringResource(R.string.video_title), textOf(vDef?.noteRes)) {
                    SwitchRow(
                        stringResource(R.string.video_remove), stringResource(R.string.video_remove_hint),
                        spec.video.removeVideo
                    ) { v -> vm.updateVideo { it.copy(removeVideo = v) } }

                    if (videoEnabled) {
                        Picker(
                            stringResource(R.string.video_codec), Codecs.videoFor(container.id), vDef,
                            {
                                val l = videoLabels[it.id] ?: it.label
                                if (it.swEncoder == null && it.mime != null) String.format(hwOnlyFmt, l) else l
                            }
                        ) { vm.setVideoCodec(it.id) }

                        Spacer(Modifier.height(8.dp))
                        Picker(
                            stringResource(R.string.resolution), ScaleMode.entries.toList(), spec.video.scaleMode,
                            { scaleLabels[it] ?: it.name }, enabled = reEncodeVideo
                        ) { m -> vm.updateVideo { it.copy(scaleMode = m) } }

                        if (spec.video.scaleMode == ScaleMode.PRESET) {
                            Spacer(Modifier.height(8.dp))
                            Picker(
                                stringResource(R.string.scale_preset), Codecs.resolutionPresets,
                                Codecs.resolutionPresets.firstOrNull {
                                    it.second == spec.video.width && it.third == spec.video.height
                                }, { it.first }, enabled = reEncodeVideo
                            ) { p -> vm.updateVideo { it.copy(width = p.second, height = p.third) } }
                        }
                        if (spec.video.scaleMode == ScaleMode.CUSTOM) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NumberField(stringResource(R.string.width), spec.video.width, reEncodeVideo, Modifier.weight(1f)) { w ->
                                    vm.updateVideo { it.copy(width = w) }
                                }
                                NumberField(stringResource(R.string.height), spec.video.height, reEncodeVideo, Modifier.weight(1f)) { h ->
                                    vm.updateVideo { it.copy(height = h) }
                                }
                            }
                        }
                        if (spec.video.scaleMode != ScaleMode.ORIGINAL) {
                            Spacer(Modifier.height(8.dp))
                            Picker(
                                stringResource(R.string.aspect), AspectMode.entries.toList(), spec.video.aspect,
                                { aspectLabels[it] ?: it.name }, enabled = reEncodeVideo
                            ) { a -> vm.updateVideo { it.copy(aspect = a) } }
                        }

                        Spacer(Modifier.height(8.dp))
                        Picker(
                            stringResource(R.string.framerate), FrameRateMode.entries.toList(), spec.video.fpsMode,
                            { fpsLabels[it] ?: it.name }, enabled = reEncodeVideo
                        ) { m -> vm.updateVideo { it.copy(fpsMode = m) } }

                        if (spec.video.fpsMode == FrameRateMode.CFR) {
                            Spacer(Modifier.height(8.dp))
                            Picker(
                                stringResource(R.string.fps_value),
                                listOf(23.976, 24.0, 25.0, 29.97, 30.0, 48.0, 50.0, 59.94, 60.0, 90.0, 120.0, 240.0),
                                spec.video.fps, { Fmt.fps(it) + " fps" },
                                enabled = reEncodeVideo
                            ) { f -> vm.updateVideo { it.copy(fps = f) } }
                        }

                        Spacer(Modifier.height(8.dp))
                        Picker(
                            stringResource(R.string.rate_control), RateControl.entries.toList(), spec.video.rateControl,
                            { rcLabels[it] ?: it.name }, enabled = reEncodeVideo
                        ) { r -> vm.updateVideo { it.copy(rateControl = r) } }

                        val usesQuality = spec.video.rateControl == RateControl.VBR_QUALITY
                        if (usesQuality && vDef?.supportsCrf == true) {
                            SliderRow(
                                stringResource(R.string.crf_quality),
                                spec.video.quality.toFloat(),
                                vDef.crfRange.first.toFloat()..vDef.crfRange.last.toFloat(),
                                valueText = spec.video.quality.toString(), enabled = reEncodeVideo
                            ) { q -> vm.updateVideo { it.copy(quality = q.toInt()) } }
                        }
                        if (spec.video.rateControl == RateControl.VBR_BITRATE ||
                            spec.video.rateControl == RateControl.CBR
                        ) {
                            Spacer(Modifier.height(4.dp))
                            NumberField(
                                stringResource(R.string.video_bitrate), spec.video.bitrateKbps,
                                reEncodeVideo, Modifier.fillMaxWidth()
                            ) { b -> vm.updateVideo { it.copy(bitrateKbps = b) } }
                        }

                        Spacer(Modifier.height(6.dp))
                        SliderRow(
                            stringResource(R.string.keyframe), spec.video.keyframeSec.toFloat(), 0.5f..10f, steps = 18,
                            valueText = Fmt.oneDecimal(spec.video.keyframeSec) + " s", enabled = reEncodeVideo
                        ) { s -> vm.updateVideo { it.copy(keyframeSec = s.toDouble()) } }

                        Picker(
                            stringResource(R.string.rotation), listOf(0, 90, 180, 270), spec.video.rotateDeg,
                            { if (it == 0) none else "$it°" }, enabled = reEncodeVideo
                        ) { r -> vm.updateVideo { it.copy(rotateDeg = r) } }
                    }
                }
            }
        }

        // ------------------------------------------------ Audio
        item {
            SectionCard(stringResource(R.string.audio_title), textOf(aDef?.noteRes)) {
                SwitchRow(stringResource(R.string.audio_remove), null, spec.audio.removeAudio) { v ->
                    vm.updateAudio { it.copy(removeAudio = v) }
                }
                if (!spec.audio.removeAudio) {
                    Picker(
                        stringResource(R.string.audio_codec), Codecs.audioFor(container.id), aDef,
                        { audioLabels[it.id] ?: it.label }
                    ) { vm.setAudioCodec(it.id) }
                    val reAudio = spec.audio.codecId != "copy"
                    if (reAudio && aDef?.lossless != true) {
                        Spacer(Modifier.height(8.dp))
                        if (aDef?.supportsVbr == true) {
                            SwitchRow(stringResource(R.string.vbr), null, spec.audio.useVbr) { v ->
                                vm.updateAudio { it.copy(useVbr = v) }
                            }
                        }
                        if (spec.audio.useVbr && aDef?.supportsVbr == true && spec.audio.codecId != "opus") {
                            SliderRow(
                                stringResource(R.string.vbr_quality), spec.audio.vbrQuality.toFloat(),
                                aDef.vbrRange.first.toFloat()..aDef.vbrRange.last.toFloat(),
                                valueText = spec.audio.vbrQuality.toString()
                            ) { q -> vm.updateAudio { it.copy(vbrQuality = q.toInt()) } }
                        } else {
                            Picker(
                                stringResource(R.string.audio_bitrate),
                                listOf(32, 48, 64, 96, 128, 160, 192, 224, 256, 320, 384, 448, 512, 640),
                                spec.audio.bitrateKbps, { "$it kbit/s" }
                            ) { b -> vm.updateAudio { it.copy(bitrateKbps = b) } }
                        }
                    }
                    if (reAudio && aDef?.lossless == true && spec.audio.codecId == "flac") {
                        SliderRow(
                            stringResource(R.string.flac_level), spec.audio.vbrQuality.toFloat(), 0f..12f, steps = 11,
                            valueText = spec.audio.vbrQuality.toString()
                        ) { q -> vm.updateAudio { it.copy(vbrQuality = q.toInt()) } }
                    }
                    if (reAudio) {
                        Spacer(Modifier.height(8.dp))
                        Picker(
                            stringResource(R.string.sample_rate),
                            listOf(0, 8000, 16000, 22050, 32000, 44100, 48000, 96000, 192000),
                            spec.audio.sampleRate, { if (it == 0) likeSource else "$it Hz" }
                        ) { r -> vm.updateAudio { it.copy(sampleRate = r) } }
                        Spacer(Modifier.height(8.dp))
                        Picker(
                            stringResource(R.string.channels), listOf(0, 1, 2, 6, 8), spec.audio.channels,
                            {
                                when (it) {
                                    0 -> likeSource; 1 -> mono; 2 -> stereo
                                    6 -> "5.1"; else -> "7.1"
                                }
                            }
                        ) { c -> vm.updateAudio { it.copy(channels = c) } }
                        SliderRow(
                            stringResource(R.string.volume), spec.audio.volumeDb.toFloat(), -20f..20f, steps = 79,
                            valueText = Fmt.signedOneDecimal(spec.audio.volumeDb) + " dB"
                        ) { v -> vm.updateAudio { it.copy(volumeDb = (Math.round(v * 2) / 2.0)) } }
                    }
                }
            }
        }

        // ------------------------------------------------ Erweitert
        item {
            SectionCard(stringResource(R.string.more_title)) {
                SwitchRow(stringResource(R.string.copy_metadata), null, spec.copyMetadata) { v ->
                    vm.updateSpec { it.copy(copyMetadata = v) }
                }
                SwitchRow(stringResource(R.string.copy_subtitles), null, spec.copySubtitles) { v ->
                    vm.updateSpec { it.copy(copySubtitles = v) }
                }
                SwitchRow(
                    stringResource(R.string.faststart), stringResource(R.string.faststart_hint),
                    spec.fastStart
                ) { v -> vm.updateSpec { it.copy(fastStart = v) } }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = spec.customArgs,
                    onValueChange = { s -> vm.updateSpec { it.copy(customArgs = s) } },
                    label = { Text(stringResource(R.string.custom_args)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // ------------------------------------------------ Start
        item {
            SectionCard(
                stringResource(R.string.start_title),
                stringResource(R.string.start_summary, modeLabels[settings.mode] ?: "", speedLabels[settings.speed] ?: "")
            ) {
                Picker(
                    stringResource(R.string.work_mode), WorkMode.entries.toList(), settings.mode,
                    { modeLabels[it] ?: it.name }
                ) { m -> SettingsStore.update { it.copy(mode = m) } }
                Spacer(Modifier.height(8.dp))
                Picker(
                    stringResource(R.string.speed), SpeedProfile.entries.toList(), settings.speed,
                    { speedLabels[it] ?: it.name }
                ) { p -> SettingsStore.update { it.copy(speed = p) } }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { vm.enqueueConvert() },
                    enabled = inputs.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (inputs.size > 1) stringResource(R.string.btn_start_many, inputs.size)
                        else stringResource(R.string.btn_start_one)
                    )
                }
                if (inputs.size > 1) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { vm.enqueueJoin() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.btn_join_instead))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
