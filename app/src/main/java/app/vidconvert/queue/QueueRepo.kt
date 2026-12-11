package app.vidconvert.queue

import app.vidconvert.core.Eta
import app.vidconvert.core.Logx
import app.vidconvert.model.JobStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Zentrale Warteschlange – wird von der UI beobachtet und vom Dienst abgearbeitet. */
object QueueRepo {

    private val _items = MutableStateFlow<List<JobItem>>(emptyList())
    val items: StateFlow<List<JobItem>> get() = _items

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> get() = _running

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> get() = _paused

    // ------------------------------------------------------------ Zeitmessung des Laufs
    @Volatile private var runStartedAt = 0L
    @Volatile private var pausedAccumMs = 0L
    @Volatile private var pausedSince = 0L

    /** Gesamtfortschritt beim Start des Laufs (bereits erledigte Aufträge zählen nicht zur Rate). */
    @Volatile var progressAtRunStart = 0f
        private set

    fun add(jobs: List<Job>) {
        if (jobs.isEmpty()) return
        _items.update { it + jobs.map { j -> JobItem(j) } }
        Logx.i("Queue", "${jobs.size} Auftrag/Aufträge hinzugefügt (gesamt ${_items.value.size})")
        if (_running.value) progressAtRunStart = minOf(progressAtRunStart, overallProgress)
    }

    fun add(job: Job) = add(listOf(job))

    fun remove(id: String) {
        _items.update { l -> l.filterNot { it.job.id == id } }
    }

    fun clearFinished() {
        _items.update { l -> l.filterNot { it.state.done } }
    }

    fun clearAll() {
        _items.value = emptyList()
        progressAtRunStart = 0f
    }

    fun moveUp(id: String) {
        _items.update { cur ->
            val l = cur.toMutableList()
            val i = l.indexOfFirst { it.job.id == id }
            if (i > 0) { val t = l[i - 1]; l[i - 1] = l[i]; l[i] = t }
            l
        }
    }

    fun moveDown(id: String) {
        _items.update { cur ->
            val l = cur.toMutableList()
            val i = l.indexOfFirst { it.job.id == id }
            if (i >= 0 && i < l.size - 1) { val t = l[i + 1]; l[i + 1] = l[i]; l[i] = t }
            l
        }
    }

    fun nextQueued(): JobItem? = _items.value.firstOrNull { it.state.status == JobStatus.QUEUED }

    fun update(id: String, block: (JobState) -> JobState) {
        _items.update { l -> l.map { if (it.job.id == id) it.copy(state = block(it.state)) else it } }
    }

    fun setRunning(v: Boolean) {
        if (v && !_running.value) {
            runStartedAt = System.currentTimeMillis()
            pausedAccumMs = 0L
            pausedSince = 0L
            progressAtRunStart = overallProgress
        }
        if (!v) { runStartedAt = 0L; pausedSince = 0L }
        _running.value = v
    }

    fun setPaused(v: Boolean) {
        val now = System.currentTimeMillis()
        if (v && !_paused.value && runStartedAt > 0) pausedSince = now
        if (!v && pausedSince > 0) { pausedAccumMs += now - pausedSince; pausedSince = 0L }
        _paused.value = v
    }

    fun resetFailed() {
        _items.update { l ->
            l.map {
                if (it.state.status == JobStatus.FAILED || it.state.status == JobStatus.CANCELLED)
                    it.copy(state = JobState()) else it
            }
        }
    }

    val pendingCount: Int get() = _items.value.count { !it.state.done }
    val totalCount: Int get() = _items.value.size

    /** Gesamtfortschritt über alle Aufträge, gewichtet nach Dateigröße. */
    val overallProgress: Float
        get() = overallProgressOf(_items.value)

    fun overallProgressOf(all: List<JobItem>): Float {
        if (all.isEmpty()) return 0f
        var sumW = 0.0
        var sum = 0.0
        for (it in all) {
            val w = it.job.weight.coerceAtLeast(1L).toDouble()
            sumW += w
            sum += w * (if (it.state.done) 1.0 else it.state.progress.toDouble().coerceIn(0.0, 1.0))
        }
        return (sum / sumW).toFloat()
    }

    /** Reine Arbeitszeit des aktuellen Laufs (ohne Pausen). */
    fun runElapsedMs(now: Long = System.currentTimeMillis()): Long {
        if (runStartedAt == 0L) return 0L
        val pausedNow = if (pausedSince > 0) now - pausedSince else 0L
        return (now - runStartedAt - pausedAccumMs - pausedNow).coerceAtLeast(0L)
    }

    /** Restzeit der ganzen Warteschlange in ms, -1 = noch nicht schätzbar. */
    fun runRemainingMs(now: Long = System.currentTimeMillis()): Long =
        Eta.remainingMs(runElapsedMs(now), overallProgress, progressAtRunStart)

    /** Der gerade laufende Auftrag, falls vorhanden. */
    fun current(): JobItem? = _items.value.firstOrNull { it.state.status == JobStatus.RUNNING }
}
