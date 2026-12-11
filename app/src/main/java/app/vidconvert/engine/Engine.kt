package app.vidconvert.engine

import android.content.Context
import com.antonkarpenko.ffmpegkit.FFmpegKit
import com.antonkarpenko.ffmpegkit.FFmpegSession
import com.antonkarpenko.ffmpegkit.FFmpegKitConfig
import com.antonkarpenko.ffmpegkit.Level
import com.antonkarpenko.ffmpegkit.LogCallback
import com.antonkarpenko.ffmpegkit.ReturnCode
import com.antonkarpenko.ffmpegkit.StatisticsCallback
import app.vidconvert.R
import app.vidconvert.core.Fmt
import app.vidconvert.core.Lang
import app.vidconvert.core.FolderRef
import app.vidconvert.core.Logx
import app.vidconvert.core.MediaRef
import app.vidconvert.core.OutputTarget
import app.vidconvert.core.Storage
import app.vidconvert.model.Codecs
import app.vidconvert.model.EditOp
import app.vidconvert.model.ExportSpec
import app.vidconvert.model.JobKind
import app.vidconvert.model.WorkMode
import app.vidconvert.queue.Job
import java.io.File
import java.util.Locale

class EngineResult(
    val ok: Boolean,
    val outputs: List<String>,
    val message: String,
    val cancelled: Boolean = false
)

/** Führt einen Auftrag aus: wählt den Weg, ruft FFmpeg bzw. MediaCodec, meldet Fortschritt. */
class Engine(private val ctx: Context) {

    @Volatile
    private var sessionId: Long = 0

    @Volatile
    private var cancelRequested = false

    fun cancel() {
        cancelRequested = true
        val id = sessionId
        if (id != 0L) runCatching { FFmpegKit.cancel(id) }
    }

    private fun cancelled() = cancelRequested

    /** Meldungen und Arbeitsschritte in der gewählten App-Sprache. */
    private val texts by lazy { Lang.localized(ctx) }
    private fun s(id: Int, vararg args: Any): String = texts.getString(id, *args)

    fun run(job: Job, onProgress: (Float, String) -> Unit): EngineResult {
        cancelRequested = false
        Logx.section("Auftrag ${job.kind.name}: ${job.title}")
        return try {
            when (job.kind) {
                JobKind.JOIN -> runJoin(job, onProgress)
                JobKind.SPLIT -> runSplit(job, onProgress)
                JobKind.CUT -> runCut(job, onProgress)
                else -> runSingle(job, onProgress)
            }
        } catch (t: Throwable) {
            Logx.e("Engine", "Auftrag fehlgeschlagen: ${job.title}", t)
            EngineResult(false, emptyList(), t.message ?: t.javaClass.simpleName)
        }
    }

    // ---------------------------------------------------------------- Einzeldatei

    private fun runSingle(job: Job, onProgress: (Float, String) -> Unit): EngineResult {
        val input = job.inputs.first()
        val info = Probe.of(ctx, input)
        if (!info.ok) return EngineResult(false, emptyList(), s(R.string.msg_unreadable_name, input.name))
        Logx.i("Engine", "Eingabe: ${input.name} – ${info.describe()} – ${Fmt.timeShort(info.durationMs)}")

        val trim = job.edit as? EditOp.Trim
        val startMs = trim?.startMs ?: 0
        val endMs = trim?.endMs ?: 0
        val durMs = if (endMs > startMs) endMs - startMs else info.durationMs - startMs

        val container = Codecs.containerById(job.spec.containerId) ?: Codecs.containerById("mp4")!!
        val baseName = job.inputs.first().baseName + job.suffix
        val target = Storage.resolveOutput(
            ctx, input, job.outputFolder(), baseName, container.ext,
            job.overwrite, Storage.mimeForExtension(container.ext)
        ) ?: return EngineResult(true, emptyList(), s(R.string.msg_skipped_exists))

        val r = transcodeOne(input, info, job.spec, startMs, endMs, durMs, target.ffOutput, onProgress)
        if (!r.first) {
            target.discard()
            return EngineResult(false, emptyList(), r.second, cancelled())
        }
        val finalPath = target.commit()
        Logx.i("Engine", "Fertig: $finalPath")
        return EngineResult(true, listOf(finalPath), r.second)
    }

    /**
     * Kernroutine: kodiert eine Quelle in genau eine Zieldatei.
     * Rückgabe: Erfolg + Meldung.
     */
    private fun transcodeOne(
        input: MediaRef,
        info: MediaInfo,
        spec: ExportSpec,
        startMs: Long,
        endMs: Long,
        durMs: Long,
        output: String,
        onProgress: (Float, String) -> Unit
    ): Pair<Boolean, String> {

        val mode = resolveMode(spec, info)
        Logx.i("Engine", "Arbeitsmodus: ${mode.name}  Geschwindigkeit: ${spec.speed.name}")

        val vDef = Codecs.videoById(spec.video.codecId)
        val needsNative = vDef?.id == "apv" && !spec.video.copyVideo && !spec.video.removeVideo && info.hasVideo
        val nativeCapable = needsNative || (mode == WorkMode.HARDWARE && nativePossible(spec, info))

        // --- HE-AAC braucht den AAC-Encoder des Geräts ---
        var extAudio: String? = null
        val heProfile = Codecs.audioById(spec.audio.codecId)?.takeIf { it.mime != null && it.encoder == null }
        if (heProfile != null && !spec.audio.removeAudio && !spec.audio.copyAudio && info.hasAudio) {
            onProgress(0f, s(R.string.stage_prepare_audio, heProfile.label))
            extAudio = buildHeAac(input, spec, heProfile.aacProfile, startMs, durMs)
                ?: return false to s(R.string.msg_heaac_failed)
        }

        // --- Weg 1: native MediaCodec-Pipeline ---
        if (nativeCapable) {
            val nativeOut = if (output.endsWith(".mp4", true) || output.endsWith(".webm", true) ||
                output.endsWith(".3gp", true)
            ) output else File(Storage.tempDir(ctx), "hw_" + System.nanoTime() + ".mp4").absolutePath
            try {
                onProgress(0f, s(R.string.stage_hw_pipeline))
                val ok = HwTranscoder(
                    ctx, input, extAudio, nativeOut, spec, info, startMs, endMs
                ).run({ p -> onProgress(p, s(R.string.stage_hw_encoder)) }, ::cancelled)
                if (ok) {
                    if (nativeOut != output) {
                        val rc = runFfmpeg(
                            listOf("-hide_banner", "-nostdin", "-y", "-i", nativeOut, "-c", "copy", output),
                            durMs
                        ) { p -> onProgress(p, s(R.string.stage_remux)) }
                        File(nativeOut).delete()
                        if (!ReturnCode.isSuccess(ReturnCode(rc))) return false to s(R.string.msg_remux_failed, rc)
                    }
                    return true to s(R.string.msg_via_hw_pipeline)
                }
                if (cancelled()) return false to s(R.string.msg_cancelled)
                Logx.w("Engine", "Native Hardware-Pipeline ohne Ergebnis – weiche auf FFmpeg aus")
            } catch (t: Throwable) {
                if (nativeOut != output) runCatching { File(nativeOut).delete() }
                Logx.w("Engine", "Hardware-Pipeline nicht nutzbar: ${t.message}")
                if (needsNative) return false to (t.message ?: s(R.string.msg_apv_unavailable))
                if (spec.mode == WorkMode.HARDWARE && hwStrict()) return false to (t.message ?: s(R.string.msg_hw_failed))
            }
        }

        // --- Weg 2: FFmpeg ---
        var plan = CmdBuilder.build(
            inputs = listOf(input.ffInput(ctx)), info = info, spec = spec, mode = mode,
            trimStartMs = startMs, trimDurationMs = if (endMs > startMs) durMs else 0,
            extAudio = extAudio, output = output
        )
        Logx.i("Engine", "FFmpeg: " + plan.pretty)
        plan.notes.forEach { Logx.d("Engine", it) }

        var rc = runFfmpeg(plan.args, durMs) { p -> onProgress(p, if (plan.usedHardwareEncoder) s(R.string.stage_hw_encoder) else s(R.string.stage_cpu_encoder)) }
        if (ReturnCode.isSuccess(ReturnCode(rc))) {
            return true to if (plan.usedHardwareEncoder) s(R.string.msg_via_hw_ffmpeg) else s(R.string.msg_via_cpu)
        }
        if (cancelled()) return false to s(R.string.msg_cancelled)

        // --- Weg 3: Rückfall auf reine Software ---
        if (mode == WorkMode.HARDWARE && !hwStrict()) {
            Logx.w("Engine", "Hardware-Kodierung scheiterte (Code $rc) – wiederhole mit CPU-Encoder")
            onProgress(0f, s(R.string.stage_retry_cpu))
            runCatching { File(output).delete() }
            plan = CmdBuilder.build(
                inputs = listOf(input.ffInput(ctx)), info = info, spec = spec, mode = WorkMode.SOFTWARE,
                trimStartMs = startMs, trimDurationMs = if (endMs > startMs) durMs else 0,
                extAudio = extAudio, output = output
            )
            Logx.i("Engine", "FFmpeg (Rückfall): " + plan.pretty)
            rc = runFfmpeg(plan.args, durMs) { p -> onProgress(p, s(R.string.stage_cpu_encoder)) }
            if (ReturnCode.isSuccess(ReturnCode(rc))) return true to s(R.string.msg_via_cpu_fallback)
        }
        return false to s(R.string.msg_ffmpeg_failed, rc)
    }

    // ---------------------------------------------------------------- Teilen

    private fun runSplit(job: Job, onProgress: (Float, String) -> Unit): EngineResult {
        val input = job.inputs.first()
        val info = Probe.of(ctx, input)
        if (!info.ok) return EngineResult(false, emptyList(), s(R.string.msg_unreadable))
        val points = when (val e = job.edit) {
            is EditOp.SplitAt -> e.pointsMs.filter { it > 0 && it < info.durationMs }.sorted()
            is EditOp.SplitEvery -> generateSequence(e.chunkMs) { it + e.chunkMs }
                .takeWhile { it < info.durationMs }.toList()
            else -> emptyList()
        }
        val bounds = (listOf(0L) + points + listOf(info.durationMs))
        val segments = bounds.zipWithNext().filter { it.second - it.first > 50 }
        if (segments.isEmpty()) return EngineResult(false, emptyList(), s(R.string.msg_no_segments))

        val container = Codecs.containerById(job.spec.containerId)!!
        val outs = ArrayList<String>()
        segments.forEachIndexed { idx, (a, b) ->
            if (cancelled()) return EngineResult(false, outs, s(R.string.msg_cancelled), true)
            val name = String.format(
                Locale.ROOT, "%s%s%s%02d", input.baseName, job.suffix, s(R.string.file_suffix_part), idx + 1
            )
            val t = Storage.resolveOutput(
                ctx, input, job.outputFolder(), name, container.ext, job.overwrite,
                Storage.mimeForExtension(container.ext)
            ) ?: return@forEachIndexed
            val r = transcodeOne(input, info, job.spec, a, b, b - a, t.ffOutput) { p, st ->
                onProgress((idx + p) / segments.size, s(R.string.stage_segment, idx + 1, segments.size, st))
            }
            if (r.first) outs.add(t.commit()) else { t.discard(); Logx.w("Engine", "Abschnitt ${idx + 1}: ${r.second}") }
        }
        return EngineResult(outs.isNotEmpty(), outs, s(R.string.msg_segments_created, outs.size))
    }

    // ---------------------------------------------------------------- Herausschneiden

    private fun runCut(job: Job, onProgress: (Float, String) -> Unit): EngineResult {
        val input = job.inputs.first()
        val info = Probe.of(ctx, input)
        if (!info.ok) return EngineResult(false, emptyList(), s(R.string.msg_unreadable))
        val remove = (job.edit as? EditOp.RemoveRanges)?.ranges?.sortedBy { it.first } ?: emptyList()
        if (remove.isEmpty()) return EngineResult(false, emptyList(), s(R.string.msg_no_range))

        val keep = ArrayList<Pair<Long, Long>>()
        var cursor = 0L
        for ((a, b) in remove) {
            if (a > cursor) keep.add(cursor to a)
            cursor = maxOf(cursor, b)
        }
        if (cursor < info.durationMs) keep.add(cursor to info.durationMs)
        if (keep.isEmpty()) return EngineResult(false, emptyList(), s(R.string.msg_nothing_left))

        val container = Codecs.containerById(job.spec.containerId)!!
        val parts = ArrayList<File>()
        keep.forEachIndexed { idx, (a, b) ->
            if (cancelled()) return EngineResult(false, emptyList(), s(R.string.msg_cancelled), true)
            val tmp = File(Storage.tempDir(ctx), "cut_${System.nanoTime()}_$idx.${container.ext}")
            val r = transcodeOne(input, info, job.spec, a, b, b - a, tmp.absolutePath) { p, st ->
                onProgress((idx + p) / (keep.size + 1), s(R.string.stage_part, idx + 1, keep.size, st))
            }
            if (r.first) parts.add(tmp) else tmp.delete()
        }
        if (parts.isEmpty()) return EngineResult(false, emptyList(), s(R.string.msg_no_parts))

        val target = Storage.resolveOutput(
            ctx, input, job.outputFolder(), input.baseName + job.suffix.ifBlank { s(R.string.file_suffix_cut) },
            container.ext, job.overwrite, Storage.mimeForExtension(container.ext)
        ) ?: return EngineResult(true, emptyList(), s(R.string.msg_skipped))

        val ok = concatFiles(parts.map { it.absolutePath }, target.ffOutput, job.spec, info, true) { p ->
            onProgress((keep.size + p) / (keep.size + 1), s(R.string.stage_joining))
        }
        parts.forEach { it.delete() }
        if (!ok) { target.discard(); return EngineResult(false, emptyList(), s(R.string.msg_join_failed)) }
        return EngineResult(true, listOf(target.commit()), s(R.string.msg_parts_joined, keep.size))
    }

    // ---------------------------------------------------------------- Zusammenfügen

    private fun runJoin(job: Job, onProgress: (Float, String) -> Unit): EngineResult {
        if (job.inputs.size < 2) return EngineResult(false, emptyList(), s(R.string.msg_need_two))
        val infos = job.inputs.map { Probe.of(ctx, it) }
        val container = Codecs.containerById(job.spec.containerId)!!
        val first = infos.first()

        val uniform = infos.all { i ->
            i.ok && i.video?.codec == first.video?.codec && i.video?.width == first.video?.width &&
                i.video?.height == first.video?.height && i.audio?.codec == first.audio?.codec
        }
        val streamCopy = uniform && job.spec.video.copyVideo

        // Uneinheitliche Quellen werden zuerst vereinheitlicht
        val parts = ArrayList<String>()
        val temps = ArrayList<File>()
        if (uniform) {
            job.inputs.forEach { parts.add(it.realPath(ctx) ?: stageToTemp(it, temps)) }
        } else {
            job.inputs.forEachIndexed { idx, ref ->
                if (cancelled()) return EngineResult(false, emptyList(), s(R.string.msg_cancelled), true)
                val tmp = File(Storage.tempDir(ctx), "join_${System.nanoTime()}_$idx.${container.ext}")
                val r = transcodeOne(ref, infos[idx], job.spec, 0, 0, infos[idx].durationMs, tmp.absolutePath) { p, st ->
                    onProgress((idx + p) / (job.inputs.size + 1), s(R.string.stage_align, idx + 1, job.inputs.size, st))
                }
                if (r.first) { parts.add(tmp.absolutePath); temps.add(tmp) } else tmp.delete()
            }
        }
        if (parts.size < 2) { temps.forEach { it.delete() }; return EngineResult(false, emptyList(), s(R.string.msg_too_few_parts)) }

        val base = job.inputs.first().baseName + (job.suffix.ifBlank { s(R.string.file_suffix_joined) })
        val target = Storage.resolveOutput(
            ctx, job.inputs.first(), job.outputFolder(), base, container.ext, job.overwrite,
            Storage.mimeForExtension(container.ext)
        ) ?: return EngineResult(true, emptyList(), s(R.string.msg_skipped))

        val ok = concatFiles(parts, target.ffOutput, job.spec, first, streamCopy || !uniform) { p ->
            onProgress((job.inputs.size + p) / (job.inputs.size + 1), s(R.string.stage_joining))
        }
        temps.forEach { it.delete() }
        if (!ok) { target.discard(); return EngineResult(false, emptyList(), s(R.string.msg_join_failed)) }
        return EngineResult(true, listOf(target.commit()), s(R.string.msg_files_joined, parts.size))
    }

    private fun stageToTemp(ref: MediaRef, temps: MutableList<File>): String {
        val tmp = File(Storage.tempDir(ctx), "in_${System.nanoTime()}_${ref.name}")
        ctx.contentResolver.openInputStream((ref as MediaRef.SafRef).uri)!!.use { i ->
            tmp.outputStream().use { o -> i.copyTo(o, 1 shl 20) }
        }
        temps.add(tmp)
        return tmp.absolutePath
    }

    private fun concatFiles(
        parts: List<String>, output: String, spec: ExportSpec, info: MediaInfo,
        streamCopy: Boolean, onProgress: (Float) -> Unit
    ): Boolean {
        val list = File(Storage.tempDir(ctx), "concat_${System.nanoTime()}.txt")
        list.writeText(parts.joinToString("\n") { "file '" + it.replace("'", "'\\''") + "'" })
        val plan = CmdBuilder.buildConcat(list.absolutePath, spec, streamCopy, output, info)
        Logx.i("Engine", "FFmpeg (concat): " + plan.pretty)
        val rc = runFfmpeg(plan.args, 0, onProgress = { p -> onProgress(p) })
        list.delete()
        return ReturnCode.isSuccess(ReturnCode(rc))
    }

    // ---------------------------------------------------------------- Hilfen

    private fun buildHeAac(input: MediaRef, spec: ExportSpec, profile: Int, startMs: Long, durMs: Long): String? {
        val wav = File(Storage.tempDir(ctx), "pcm_${System.nanoTime()}.wav")
        val args = CmdBuilder.buildWavExtract(input.ffInput(ctx), spec, startMs, durMs, wav.absolutePath)
        Logx.i("Engine", "FFmpeg (PCM für HE-AAC): " + args.joinToString(" "))
        val rc = runFfmpeg(args, durMs) { }
        if (!ReturnCode.isSuccess(ReturnCode(rc))) { wav.delete(); return null }
        val m4a = File(Storage.tempDir(ctx), "he_${System.nanoTime()}.m4a")
        val ok = HeAacEncoder.encodeWavToM4a(
            wav, m4a, profile, spec.audio.bitrateKbps, { }, ::cancelled
        )
        wav.delete()
        if (!ok) { m4a.delete(); return null }
        Logx.i("Engine", "HE-AAC erzeugt: ${m4a.name} (${Fmt.size(m4a.length())})")
        return m4a.absolutePath
    }

    private fun hwStrict() = app.vidconvert.core.SettingsStore.current.hwStrict

    private fun resolveMode(spec: ExportSpec, info: MediaInfo): WorkMode {
        if (spec.mode != WorkMode.AUTO) return spec.mode
        val v = Codecs.videoById(spec.video.codecId) ?: return WorkMode.SOFTWARE
        if (spec.video.copyVideo || spec.video.removeVideo || !info.hasVideo) return WorkMode.SOFTWARE
        if (v.lossless) return WorkMode.SOFTWARE
        return if (HwCaps.hasHardwareEncoder(v.mime)) WorkMode.HARDWARE else WorkMode.SOFTWARE
    }

    /** Kann der Auftrag komplett über MediaCodec + MediaMuxer laufen? */
    private fun nativePossible(spec: ExportSpec, info: MediaInfo): Boolean {
        if (!info.hasVideo || spec.video.copyVideo || spec.video.removeVideo) return false
        if (spec.containerId !in setOf("mp4", "webm", "3gp")) return false
        val v = Codecs.videoById(spec.video.codecId) ?: return false
        if (v.mime == null || !HwCaps.hasHardwareEncoder(v.mime)) return false
        if (!spec.audio.removeAudio && !spec.audio.copyAudio &&
            spec.audio.codecId !in setOf("aac_he", "aac_he_v2")
        ) return false
        return true
    }

    private fun runFfmpeg(args: List<String>, totalMs: Long, onProgress: (Float) -> Unit): Int {
        if (cancelled()) return ReturnCode.CANCEL
        val verbose = Logx.verboseFfmpeg
        val logCb = LogCallback { log ->
            val lvl = log.level
            if (verbose || lvl == Level.AV_LOG_ERROR || lvl == Level.AV_LOG_FATAL ||
                lvl == Level.AV_LOG_WARNING || lvl == Level.AV_LOG_PANIC
            ) Logx.ffmpeg(log.message)
        }
        val statCb = StatisticsCallback { st ->
            if (totalMs > 0) {
                val p = (st.time / totalMs.toDouble()).toFloat().coerceIn(0f, 1f)
                onProgress(p)
            }
        }
        val session: FFmpegSession = FFmpegSession.create(args.toTypedArray(), null, logCb, statCb)
        sessionId = session.sessionId
        val t0 = System.currentTimeMillis()
        FFmpegKitConfig.ffmpegExecute(session)
        sessionId = 0
        val rc = session.returnCode?.value ?: -1
        val dt = System.currentTimeMillis() - t0
        Logx.i("Engine", "FFmpeg beendet: Code $rc nach ${dt / 1000.0} s")
        if (!ReturnCode.isSuccess(ReturnCode(rc)) && !ReturnCode.isCancel(ReturnCode(rc))) {
            session.allLogsAsString?.takeLast(4000)?.let { Logx.ffmpeg("--- letzte Ausgabe ---\n$it") }
        }
        if (rc == ReturnCode.SUCCESS) onProgress(1f)
        return rc
    }

    companion object {
        fun ffmpegVersion(): String = runCatching { FFmpegKitConfig.getFFmpegVersion() }.getOrDefault("?")
        fun kitVersion(): String = runCatching { FFmpegKitConfig.getVersion() }.getOrDefault("?")
    }
}

private fun Job.outputFolder(): FolderRef? {
    if (outputFolderPath.isBlank()) return null
    return if (outputIsTree)
        FolderRef.TreeFolder(android.net.Uri.parse(outputFolderPath), outputLabel.ifBlank { "…" })
    else FolderRef.PathFolder(File(outputFolderPath))
}
