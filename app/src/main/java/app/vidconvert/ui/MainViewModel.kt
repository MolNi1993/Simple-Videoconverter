package app.vidconvert.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.vidconvert.R
import app.vidconvert.core.FolderRef
import app.vidconvert.core.Lang
import app.vidconvert.core.Logx
import app.vidconvert.core.MediaRef
import app.vidconvert.core.SettingsStore
import app.vidconvert.core.Storage
import app.vidconvert.engine.MediaInfo
import app.vidconvert.engine.Probe
import app.vidconvert.model.AudioSpec
import app.vidconvert.model.Codecs
import app.vidconvert.model.EditOp
import app.vidconvert.model.ExportSpec
import app.vidconvert.model.JobKind
import app.vidconvert.model.VideoSpec
import app.vidconvert.queue.ConvertService
import app.vidconvert.queue.Job
import app.vidconvert.queue.QueueRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(app: Application) : AndroidViewModel(app) {

    val inputs = MutableStateFlow<List<MediaRef>>(emptyList())
    val infos = MutableStateFlow<Map<String, MediaInfo>>(emptyMap())
    val spec = MutableStateFlow(ExportSpec())
    val scanning = MutableStateFlow(false)
    val notice = MutableSharedFlow<String>(extraBufferCapacity = 8)

    // Editor
    val editIndex = MutableStateFlow(0)
    val trimStart = MutableStateFlow(0L)
    val trimEnd = MutableStateFlow(0L)
    val splitPoints = MutableStateFlow<List<Long>>(emptyList())
    val cutRanges = MutableStateFlow<List<Pair<Long, Long>>>(emptyList())

    val editRef: MediaRef? get() = inputs.value.getOrNull(editIndex.value)
    fun infoOf(ref: MediaRef?): MediaInfo? = ref?.let { infos.value[it.key] }

    private fun say(msg: String) {
        viewModelScope.launch { notice.emit(msg) }
    }

    /** Kurze Meldung unten am Bildschirm (Snackbar). */
    fun notify(msg: String) = say(msg)

    /** Text in der gewählten App-Sprache. */
    private fun tr(id: Int, vararg args: Any): String =
        Lang.localized(getApplication()).getString(id, *args)

    private fun titled(kind: JobKind, name: String) = tr(R.string.job_title, tr(kind.labelRes), name)

    private fun queued(kind: JobKind) {
        say(tr(R.string.msg_job_queued, tr(kind.labelRes)))
        autoStart()
    }

    /**
     * „Zurücksetzen“: bricht eine laufende Warteschlange ab und leert Dateiliste,
     * Schnittmarken, Exporteinstellungen und Warteschlange. Die Einstellungen bleiben.
     */
    fun resetAll() {
        if (QueueRepo.running.value) stopQueue()
        QueueRepo.clearAll()
        clearInputs()
        spec.value = ExportSpec()
        Probe.clear()
        Logx.i("UI", "Alle Eingaben zurückgesetzt")
        say(tr(R.string.reset_done))
    }

    // ------------------------------------------------------------ Eingaben

    fun addRefs(refs: List<MediaRef>) {
        if (refs.isEmpty()) return
        val existing = inputs.value.map { it.key }.toSet()
        val fresh = refs.filterNot { it.key in existing }
        inputs.value = inputs.value + fresh
        say(tr(R.string.msg_files_added, fresh.size))
        probe(fresh)
    }

    fun addFolder(folder: FolderRef) {
        viewModelScope.launch {
            scanning.value = true
            val found = withContext(Dispatchers.IO) {
                Storage.listFolder(
                    getApplication(), folder,
                    SettingsStore.current.recurseSubfolders, Codecs.allExtensions
                )
            }
            scanning.value = false
            Logx.i("Scan", "Ordner durchsucht: ${found.size} Mediendatei(en)")
            if (found.isEmpty()) say(tr(R.string.msg_no_media)) else addRefs(found)
        }
    }

    private fun probe(refs: List<MediaRef>) {
        if (refs.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            for (r in refs) {
                val i = Probe.of(ctx, r)
                infos.value = infos.value + (r.key to i)
                if (inputs.value.size == 1 && r.key == inputs.value.firstOrNull()?.key) {
                    trimStart.value = 0; trimEnd.value = i.durationMs
                }
            }
        }
    }

    fun removeAt(index: Int) {
        val l = inputs.value.toMutableList()
        if (index in l.indices) { l.removeAt(index); inputs.value = l }
        if (editIndex.value >= l.size) editIndex.value = maxOf(0, l.size - 1)
    }

    fun clearInputs() {
        inputs.value = emptyList(); infos.value = emptyMap()
        splitPoints.value = emptyList(); cutRanges.value = emptyList()
        trimStart.value = 0; trimEnd.value = 0; editIndex.value = 0
    }

    fun selectForEdit(i: Int) {
        editIndex.value = i
        val info = infoOf(inputs.value.getOrNull(i))
        trimStart.value = 0
        trimEnd.value = info?.durationMs ?: 0
        splitPoints.value = emptyList(); cutRanges.value = emptyList()
    }

    // ------------------------------------------------------------ Einstellungen

    fun setContainer(id: String) {
        val c = Codecs.containerById(id) ?: return
        var s = spec.value.copy(containerId = id)
        if (s.video.codecId !in c.video) {
            val first = c.video.firstOrNull { it != "copy" } ?: "copy"
            s = s.copy(video = s.video.copy(codecId = first, copyVideo = first == "copy"))
        }
        if (s.audio.codecId !in c.audio) {
            val first = c.audio.firstOrNull { it != "copy" } ?: "copy"
            s = s.copy(audio = s.audio.copy(codecId = first, copyAudio = first == "copy"))
        }
        if (c.audioOnly) s = s.copy(video = s.video.copy(removeVideo = true))
        spec.value = s
    }

    fun setVideoCodec(id: String) {
        val cur = spec.value
        var s = cur.copy(video = cur.video.copy(codecId = id, copyVideo = id == "copy"))
        val def = Codecs.videoById(id)
        if (def != null && def.supportsCrf) s = s.copy(video = s.video.copy(quality = def.crfDefault))
        val c = Codecs.containerById(s.containerId)
        if (c == null || id !in c.video) {
            val alt = Codecs.containersForVideo(id).firstOrNull()
            if (alt != null) { s = s.copy(containerId = alt.id); say(tr(R.string.msg_container_switched, alt.label)) }
        }
        spec.value = s
    }

    fun setAudioCodec(id: String) {
        val cur = spec.value
        val def = Codecs.audioById(id)
        spec.value = cur.copy(
            audio = cur.audio.copy(
                codecId = id,
                copyAudio = id == "copy",
                bitrateKbps = def?.defaultBitrate ?: cur.audio.bitrateKbps
            )
        )
    }

    fun updateVideo(block: (VideoSpec) -> VideoSpec) {
        spec.value = spec.value.copy(video = block(spec.value.video))
    }

    fun updateAudio(block: (AudioSpec) -> AudioSpec) {
        spec.value = spec.value.copy(audio = block(spec.value.audio))
    }

    fun updateSpec(block: (ExportSpec) -> ExportSpec) {
        spec.value = block(spec.value)
    }

    // ------------------------------------------------------------ Warteschlange

    fun enqueueConvert() {
        val list = inputs.value
        if (list.isEmpty()) { say(tr(R.string.msg_no_inputs)); return }
        val s = spec.value.copy(mode = SettingsStore.current.mode, speed = SettingsStore.current.speed,
            threads = SettingsStore.current.threads)
        QueueRepo.add(list.map { Job.create(JobKind.CONVERT, listOf(it), s) })
        say(tr(R.string.msg_jobs_queued, list.size))
        autoStart()
    }

    fun enqueueTrim() {
        val ref = editRef ?: return say(tr(R.string.msg_no_file))
        val a = trimStart.value; val b = trimEnd.value
        if (b <= a) return say(tr(R.string.msg_end_before_start))
        QueueRepo.add(Job.create(JobKind.TRIM, listOf(ref), currentSpec(), EditOp.Trim(a, b), titled(JobKind.TRIM, ref.name)))
        queued(JobKind.TRIM)
    }

    fun enqueueSplit() {
        val ref = editRef ?: return say(tr(R.string.msg_no_file))
        val pts = splitPoints.value.sorted()
        if (pts.isEmpty()) return say(tr(R.string.msg_no_split_points))
        QueueRepo.add(Job.create(JobKind.SPLIT, listOf(ref), currentSpec(), EditOp.SplitAt(pts), titled(JobKind.SPLIT, ref.name)))
        queued(JobKind.SPLIT)
    }

    fun enqueueSplitEvery(chunkMs: Long) {
        val ref = editRef ?: return say(tr(R.string.msg_no_file))
        if (chunkMs < 1000) return say(tr(R.string.msg_chunk_too_short))
        QueueRepo.add(Job.create(JobKind.SPLIT, listOf(ref), currentSpec(), EditOp.SplitEvery(chunkMs), titled(JobKind.SPLIT, ref.name)))
        queued(JobKind.SPLIT)
    }

    fun enqueueCut() {
        val ref = editRef ?: return say(tr(R.string.msg_no_file))
        val r = cutRanges.value
        if (r.isEmpty()) return say(tr(R.string.msg_no_ranges))
        QueueRepo.add(Job.create(JobKind.CUT, listOf(ref), currentSpec(), EditOp.RemoveRanges(r), titled(JobKind.CUT, ref.name)))
        queued(JobKind.CUT)
    }

    fun enqueueJoin() {
        val list = inputs.value
        if (list.size < 2) return say(tr(R.string.msg_need_two))
        QueueRepo.add(Job.create(JobKind.JOIN, list, currentSpec(), null, tr(R.string.job_title_count, tr(JobKind.JOIN.labelRes), list.size)))
        queued(JobKind.JOIN)
    }

    fun addCutRange() {
        val a = trimStart.value; val b = trimEnd.value
        if (b > a) cutRanges.value = cutRanges.value + (a to b)
    }

    fun addSplitPoint(ms: Long) {
        if (ms > 0) splitPoints.value = (splitPoints.value + ms).distinct().sorted()
    }

    private fun currentSpec(): ExportSpec = spec.value.copy(
        mode = SettingsStore.current.mode,
        speed = SettingsStore.current.speed,
        threads = SettingsStore.current.threads
    )

    fun autoStart() {
        if (SettingsStore.current.autoStartQueue) ConvertService.start(getApplication())
    }

    fun startQueue() = ConvertService.start(getApplication())
    fun pauseQueue() = ConvertService.send(getApplication(), ConvertService.ACTION_PAUSE)
    fun resumeQueue() = ConvertService.send(getApplication(), ConvertService.ACTION_RESUME)
    fun skipCurrent() = ConvertService.send(getApplication(), ConvertService.ACTION_SKIP)
    fun stopQueue() = ConvertService.send(getApplication(), ConvertService.ACTION_STOP)
}
