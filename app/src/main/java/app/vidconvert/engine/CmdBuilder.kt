package app.vidconvert.engine

import app.vidconvert.model.AspectMode
import app.vidconvert.model.Codecs
import app.vidconvert.model.ExportSpec
import app.vidconvert.model.FrameRateMode
import app.vidconvert.model.RateControl
import app.vidconvert.model.ScaleMode
import app.vidconvert.model.WorkMode
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Baut die FFmpeg-Argumentliste aus einer Exporteinstellung. */
object CmdBuilder {

    data class Plan(
        val args: List<String>,
        val usedHardwareEncoder: Boolean,
        val usedHardwareDecoder: Boolean,
        val notes: List<String>
    ) {
        val pretty: String get() = args.joinToString(" ") { if (it.contains(' ')) "\"$it\"" else it }
    }

    private val hwDecoders = mapOf(
        "h264" to "h264_mediacodec",
        "hevc" to "hevc_mediacodec",
        "av1" to "av1_mediacodec",
        "vp8" to "vp8_mediacodec",
        "vp9" to "vp9_mediacodec",
        "mpeg2video" to "mpeg2_mediacodec",
        "mpeg4" to "mpeg4_mediacodec"
    )

    fun build(
        inputs: List<String>,
        info: MediaInfo,
        spec: ExportSpec,
        mode: WorkMode,
        trimStartMs: Long = 0,
        trimDurationMs: Long = 0,
        extAudio: String? = null,
        output: String
    ): Plan {
        val a = ArrayList<String>()
        val notes = ArrayList<String>()
        val container = Codecs.containerById(spec.containerId) ?: Codecs.containerById("mp4")!!
        val vDef = Codecs.videoById(spec.video.codecId)
        val aDef = Codecs.audioById(spec.audio.codecId)

        val wantVideo = !spec.video.removeVideo && !container.audioOnly && info.hasVideo
        val copyVideo = spec.video.copyVideo || spec.video.codecId == "copy"
        val copyAudio = spec.audio.copyAudio || spec.audio.codecId == "copy"

        a += listOf("-hide_banner", "-nostdin", "-y")

        // ---- Hardware-Decoder (nur sinnvoll, wenn neu kodiert wird) ----
        var hwDec = false
        if (wantVideo && !copyVideo && mode == WorkMode.HARDWARE) {
            val srcCodec = info.video?.codec ?: ""
            val dec = hwDecoders[srcCodec]
            val mime = mimeOfFfCodec(srcCodec)
            if (dec != null && HwCaps.decoderFor(mime) != null && (info.video?.pixFmt ?: "").let { it.isEmpty() || !it.contains("10") }) {
                a += listOf("-c:v", dec)
                hwDec = true
                notes += "Hardware-Decoder: $dec"
            }
        }

        // ---- Schnelles Suchen vor dem Input ----
        if (trimStartMs > 0) a += listOf("-ss", sec(trimStartMs))

        for (i in inputs) a += listOf("-i", i)
        if (extAudio != null) a += listOf("-i", extAudio)

        if (trimDurationMs > 0) a += listOf("-t", sec(trimDurationMs))

        // ---- Stream-Zuordnung ----
        val audioSrc = if (extAudio != null) inputs.size else 0
        if (wantVideo) a += listOf("-map", "0:v:0?")
        if (!spec.audio.removeAudio) {
            a += if (container.audioOnly || extAudio != null) listOf("-map", "$audioSrc:a:0?")
            else listOf("-map", "0:a?")
        } else a += listOf("-an")
        if (spec.copySubtitles && !container.audioOnly && container.id in setOf("mkv", "mp4", "mov", "webm", "ts")) {
            a += listOf("-map", "0:s?")
        } else a += listOf("-sn")
        a += listOf("-dn")
        a += listOf("-map_chapters", if (spec.copyMetadata) "0" else "-1")
        a += listOf("-map_metadata", if (spec.copyMetadata) "0" else "-1")

        // ---- Video ----
        var hwEnc = false
        if (!wantVideo) {
            a += "-vn"
        } else if (copyVideo) {
            a += listOf("-c:v", "copy")
        } else {
            requireNotNull(vDef) { "Unbekannter Videocodec: ${spec.video.codecId}" }
            val encoder = pickVideoEncoder(vDef, mode)
            hwEnc = encoder.endsWith("_mediacodec")
            a += listOf("-c:v", encoder)
            notes += "Videoencoder: $encoder"

            buildFilters(spec, info)?.let { a += listOf("-vf", it) }

            // Bildrate
            when (spec.video.fpsMode) {
                FrameRateMode.CFR -> {
                    a += listOf("-fps_mode", "cfr")
                    a += listOf("-r", String.format(Locale.US, "%.6f", spec.video.fps))
                }
                FrameRateMode.VFR -> a += listOf("-fps_mode", "vfr")
                FrameRateMode.SOURCE -> a += listOf("-fps_mode", "passthrough")
            }

            a += rateControlArgs(spec, encoder, info)

            // Keyframe-Abstand
            val fps = when (spec.video.fpsMode) {
                FrameRateMode.CFR -> spec.video.fps
                else -> (info.video?.fps ?: 30.0).takeIf { it > 0.5 } ?: 30.0
            }
            val g = max(1, (fps * spec.video.keyframeSec).roundToInt())
            a += listOf("-g", g.toString())

            val pix = spec.video.pixFmt.ifBlank { if (hwEnc) "" else vDef.defaultPixFmt }
            if (pix.isNotBlank()) a += listOf("-pix_fmt", pix)
        }

        // ---- Audio ----
        if (!spec.audio.removeAudio) {
            if (copyAudio || extAudio != null) {
                a += listOf("-c:a", "copy")
            } else {
                requireNotNull(aDef) { "Unbekannter Audiocodec: ${spec.audio.codecId}" }
                val enc = aDef.encoder ?: "aac"
                a += listOf("-c:a", enc)
                a += audioRateArgs(spec, enc, aDef.id)
                if (spec.audio.sampleRate > 0) a += listOf("-ar", spec.audio.sampleRate.toString())
                if (spec.audio.channels > 0) a += listOf("-ac", spec.audio.channels.toString())
                if (spec.audio.volumeDb != 0.0)
                    a += listOf("-af", String.format(Locale.US, "volume=%.2fdB", spec.audio.volumeDb))
                if (enc == "aac") a += listOf("-aac_coder", "twoloop")
            }
        }

        // ---- Untertitel ----
        if (spec.copySubtitles && !container.audioOnly) {
            when (container.id) {
                "mp4", "mov", "3gp" -> a += listOf("-c:s", "mov_text")
                "mkv", "webm", "ts" -> a += listOf("-c:s", "copy")
            }
        }

        // ---- Container ----
        if (spec.fastStart && container.id in setOf("mp4", "mov", "m4a", "3gp"))
            a += listOf("-movflags", "+faststart")
        if (container.id == "m2ts") a += listOf("-mpegts_m2ts_mode", "1")
        a += listOf("-f", container.muxer)

        val threads = if (spec.threads > 0) spec.threads else 0
        a += listOf("-threads", threads.toString())
        a += listOf("-max_muxing_queue_size", "4096")

        if (spec.customArgs.isNotBlank()) a += tokenize(spec.customArgs)

        a += output
        return Plan(a, hwEnc, hwDec, notes)
    }

    /** Zusammenfügen mehrerer Dateien über die concat-Demuxer-Liste. */
    fun buildConcat(listFile: String, spec: ExportSpec, streamCopy: Boolean, output: String, info: MediaInfo): Plan {
        val a = ArrayList<String>()
        val container = Codecs.containerById(spec.containerId) ?: Codecs.containerById("mp4")!!
        a += listOf("-hide_banner", "-nostdin", "-y")
        a += listOf("-f", "concat", "-safe", "0", "-i", listFile)
        if (streamCopy) {
            a += listOf("-c", "copy")
        } else {
            val sub = build(
                inputs = emptyList(), info = info, spec = spec, mode = spec.mode, output = output
            )
            // Codec-Optionen aus dem Standardplan übernehmen, Mapping/Eingaben verwerfen
            var skip = false
            val drop = setOf("-map", "-i", "-map_chapters", "-map_metadata")
            val it2 = sub.args.iterator()
            val kept = ArrayList<String>()
            while (it2.hasNext()) {
                val t = it2.next()
                if (t in drop) { if (it2.hasNext()) it2.next(); continue }
                if (t == "-hide_banner" || t == "-nostdin" || t == "-y") continue
                kept.add(t)
            }
            kept.removeAll { it == output }
            a += kept
            skip = skip
        }
        if (spec.fastStart && container.id in setOf("mp4", "mov", "m4a", "3gp"))
            a += listOf("-movflags", "+faststart")
        a += listOf("-f", container.muxer)
        a += output
        return Plan(a, false, false, listOf("concat-Demuxer"))
    }

    /** Extrahiert PCM-WAV – Vorstufe für die HE-AAC-Kodierung über MediaCodec. */
    fun buildWavExtract(input: String, spec: ExportSpec, trimStartMs: Long, trimDurMs: Long, output: String): List<String> {
        val a = ArrayList<String>()
        a += listOf("-hide_banner", "-nostdin", "-y")
        if (trimStartMs > 0) a += listOf("-ss", sec(trimStartMs))
        a += listOf("-i", input)
        if (trimDurMs > 0) a += listOf("-t", sec(trimDurMs))
        a += listOf("-vn", "-map", "0:a:0?")
        a += listOf("-c:a", "pcm_s16le")
        if (spec.audio.sampleRate > 0) a += listOf("-ar", spec.audio.sampleRate.toString())
        if (spec.audio.channels > 0) a += listOf("-ac", spec.audio.channels.toString())
        if (spec.audio.volumeDb != 0.0)
            a += listOf("-af", String.format(Locale.US, "volume=%.2fdB", spec.audio.volumeDb))
        a += listOf("-f", "wav", output)
        return a
    }

    // ------------------------------------------------------------------ intern

    private fun pickVideoEncoder(def: app.vidconvert.model.VideoCodecDef, mode: WorkMode): String {
        val hw = def.hwEncoder
        val sw = def.swEncoder
        return when (mode) {
            WorkMode.HARDWARE -> if (hw != null && HwCaps.hasAnyEncoder(def.mime)) hw else (sw ?: hw ?: "libx264")
            WorkMode.SOFTWARE -> sw ?: hw ?: "libx264"
            WorkMode.AUTO ->
                if (hw != null && HwCaps.hasHardwareEncoder(def.mime)) hw else (sw ?: hw ?: "libx264")
        }
    }

    private fun buildFilters(spec: ExportSpec, info: MediaInfo): String? {
        val f = ArrayList<String>()
        val v = spec.video

        when (v.rotateDeg) {
            90 -> f += "transpose=1"
            180 -> { f += "transpose=1"; f += "transpose=1" }
            270 -> f += "transpose=2"
        }

        if (v.scaleMode != ScaleMode.ORIGINAL) {
            val w = if (v.width > 0) v.width else -2
            val h = if (v.height > 0) v.height else -2
            when (v.aspect) {
                AspectMode.STRETCH -> f += "scale=$w:$h"
                AspectMode.KEEP -> f += "scale=$w:$h:force_original_aspect_ratio=decrease"
                AspectMode.LETTERBOX -> {
                    f += "scale=$w:$h:force_original_aspect_ratio=decrease"
                    f += "pad=$w:$h:(ow-iw)/2:(oh-ih)/2:color=black"
                }
                AspectMode.CROP -> {
                    f += "scale=$w:$h:force_original_aspect_ratio=increase"
                    f += "crop=$w:$h"
                }
            }
        }
        // Encoder verlangen gerade Kantenlängen
        f += "scale=trunc(iw/2)*2:trunc(ih/2)*2"
        return if (f.isEmpty()) null else f.joinToString(",")
    }

    private fun rateControlArgs(spec: ExportSpec, encoder: String, info: MediaInfo): List<String> {
        val v = spec.video
        val out = ArrayList<String>()
        val hw = encoder.endsWith("_mediacodec")

        // Presets / Geschwindigkeit
        when {
            encoder == "libx264" || encoder == "libx265" -> out += listOf("-preset", spec.speed.x26xPreset)
            encoder == "libaom-av1" -> out += listOf("-cpu-used", spec.speed.cpuUsed.toString(), "-row-mt", "1")
            encoder == "libvpx-vp9" -> out += listOf("-cpu-used", spec.speed.cpuUsed.toString(), "-row-mt", "1", "-deadline", "good")
            encoder == "libvpx" -> out += listOf("-cpu-used", spec.speed.cpuUsed.toString(), "-deadline", "good")
        }

        val autoBitrate = autoBitrateKbps(spec, info)
        val rc = if (v.rateControl == RateControl.AUTO) {
            if (hw) RateControl.VBR_BITRATE
            else if (Codecs.videoById(v.codecId)?.supportsCrf == true) RateControl.VBR_QUALITY
            else RateControl.VBR_BITRATE
        } else v.rateControl

        when (rc) {
            RateControl.VBR_QUALITY -> {
                if (hw) {
                    out += listOf("-bitrate_mode", "1")
                    out += listOf("-b:v", "${if (v.bitrateKbps > 0) v.bitrateKbps else autoBitrate}k")
                } else when {
                    encoder == "libvpx-vp9" || encoder == "libvpx" || encoder == "libaom-av1" ->
                        out += listOf("-crf", v.quality.toString(), "-b:v", "0")
                    encoder == "libx264" || encoder == "libx265" -> out += listOf("-crf", v.quality.toString())
                    else -> out += listOf("-q:v", v.quality.toString())
                }
            }
            RateControl.VBR_BITRATE -> {
                val br = if (v.bitrateKbps > 0) v.bitrateKbps else autoBitrate
                out += listOf("-b:v", "${br}k")
                if (hw) out += listOf("-bitrate_mode", "1")
                if (v.maxrateKbps > 0) out += listOf("-maxrate", "${v.maxrateKbps}k", "-bufsize", "${v.maxrateKbps * 2}k")
            }
            RateControl.CBR -> {
                val br = if (v.bitrateKbps > 0) v.bitrateKbps else autoBitrate
                out += listOf("-b:v", "${br}k", "-minrate", "${br}k", "-maxrate", "${br}k", "-bufsize", "${br * 2}k")
                if (hw) out += listOf("-bitrate_mode", "2")
                if (encoder == "libx264") out += listOf("-x264-params", "nal-hrd=cbr:force-cfr=1")
            }
            RateControl.AUTO -> {}
        }
        if (hw) out += listOf("-operating_rate", "2147483647")
        return out
    }

    /** Heuristik: ca. 0,08 bit pro Pixel und Bild, codecabhängig skaliert. */
    fun autoBitrateKbps(spec: ExportSpec, info: MediaInfo): Int {
        val v = info.video
        val w = if (spec.video.scaleMode != ScaleMode.ORIGINAL && spec.video.width > 0) spec.video.width else (v?.width ?: 1920)
        val h = if (spec.video.scaleMode != ScaleMode.ORIGINAL && spec.video.height > 0) spec.video.height else (v?.height ?: 1080)
        val fps = when (spec.video.fpsMode) {
            FrameRateMode.CFR -> spec.video.fps
            else -> (v?.fps ?: 30.0).coerceIn(1.0, 240.0)
        }
        val factor = when (spec.video.codecId) {
            "hevc" -> 0.60; "av1" -> 0.50; "vp9" -> 0.65; "apv" -> 4.0
            "mpeg2", "mpeg4", "wmv" -> 1.60; else -> 1.0
        }
        val bits = w.toDouble() * h * fps * 0.075 * factor
        return (bits / 1000.0).roundToInt().coerceIn(120, 400_000)
    }

    private fun audioRateArgs(spec: ExportSpec, encoder: String, codecId: String): List<String> {
        val au = spec.audio
        return when {
            codecId.startsWith("pcm") -> emptyList()
            codecId == "flac" -> listOf("-compression_level", au.vbrQuality.coerceIn(0, 12).toString())
            codecId == "alac" -> emptyList()
            au.useVbr && encoder == "libmp3lame" -> listOf("-q:a", au.vbrQuality.coerceIn(0, 9).toString())
            au.useVbr && encoder == "libvorbis" -> listOf("-q:a", au.vbrQuality.coerceIn(0, 10).toString())
            au.useVbr && encoder == "libopus" -> listOf("-b:a", "${au.bitrateKbps}k", "-vbr", "on")
            encoder == "libopus" -> listOf("-b:a", "${au.bitrateKbps}k", "-vbr", "off")
            else -> listOf("-b:a", "${au.bitrateKbps}k")
        }
    }

    private fun mimeOfFfCodec(c: String): String? = when (c) {
        "h264" -> "video/avc"; "hevc" -> "video/hevc"; "av1" -> "video/av01"
        "vp8" -> "video/x-vnd.on2.vp8"; "vp9" -> "video/x-vnd.on2.vp9"
        "mpeg4" -> "video/mp4v-es"; "mpeg2video" -> "video/mpeg2"
        "apv" -> "video/apv"
        else -> null
    }

    private fun sec(ms: Long) = String.format(Locale.US, "%.3f", ms / 1000.0)

    fun tokenize(s: String): List<String> {
        val out = ArrayList<String>(); val sb = StringBuilder()
        var quote = ' '
        for (ch in s) {
            when {
                quote != ' ' -> if (ch == quote) quote = ' ' else sb.append(ch)
                ch == '"' || ch == '\'' -> quote = ch
                ch.isWhitespace() -> if (sb.isNotEmpty()) { out.add(sb.toString()); sb.clear() }
                else -> sb.append(ch)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }
}
