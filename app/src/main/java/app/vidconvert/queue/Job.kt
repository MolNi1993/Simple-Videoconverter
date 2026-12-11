package app.vidconvert.queue

import app.vidconvert.core.MediaRef
import app.vidconvert.core.SettingsStore
import app.vidconvert.model.EditOp
import app.vidconvert.model.ExportSpec
import app.vidconvert.model.JobKind
import app.vidconvert.model.JobStatus
import java.util.UUID

data class Job(
    val id: String = UUID.randomUUID().toString(),
    val kind: JobKind,
    val inputs: List<MediaRef>,
    val spec: ExportSpec,
    val edit: EditOp? = null,
    val outputFolderPath: String = "",
    val outputIsTree: Boolean = false,
    val outputLabel: String = "",
    val overwrite: String = "rename",
    val suffix: String = "",
    val title: String = inputs.firstOrNull()?.name ?: kind.name,
    /** Gewicht für den Gesamtfortschritt (Summe der Eingabegrößen in Byte). */
    val weight: Long = 1L
) {
    companion object {
        /** Übernimmt die aktuellen Einstellungen als Momentaufnahme. */
        fun create(
            kind: JobKind,
            inputs: List<MediaRef>,
            spec: ExportSpec,
            edit: EditOp? = null,
            title: String? = null
        ): Job {
            val s = SettingsStore.current
            return Job(
                kind = kind,
                inputs = inputs,
                spec = spec,
                edit = edit,
                outputFolderPath = s.outputFolder,
                outputIsTree = s.outputIsTree,
                outputLabel = s.outputLabel,
                overwrite = s.overwritePolicy,
                suffix = s.nameSuffix,
                title = title ?: (inputs.firstOrNull()?.name ?: kind.name),
                weight = runCatching { inputs.sumOf { it.sizeBytes.coerceAtLeast(0L) } }.getOrDefault(1L)
                    .coerceAtLeast(1L)
            )
        }
    }
}

data class JobState(
    val status: JobStatus = JobStatus.QUEUED,
    val progress: Float = 0f,
    val stage: String = "",
    val message: String = "",
    val outputs: List<String> = emptyList(),
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L
) {
    val done: Boolean
        get() = status == JobStatus.DONE || status == JobStatus.FAILED ||
            status == JobStatus.CANCELLED || status == JobStatus.SKIPPED
}

data class JobItem(val job: Job, val state: JobState = JobState())
