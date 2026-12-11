package app.vidconvert

import app.vidconvert.core.MediaRef
import app.vidconvert.model.ExportSpec
import app.vidconvert.model.JobKind
import app.vidconvert.model.JobStatus
import app.vidconvert.queue.Job
import app.vidconvert.queue.JobItem
import app.vidconvert.queue.JobState
import app.vidconvert.queue.QueueRepo
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Gesamtfortschritt der Warteschlange, gewichtet nach Dateigröße. */
class QueueProgressTest {
    private fun job(size: Int): Job {
        val f = File.createTempFile("job", ".bin").apply { writeBytes(ByteArray(size)); deleteOnExit() }
        return Job.create(JobKind.CONVERT, listOf(MediaRef.PathRef(f)), ExportSpec())
    }

    @Test
    fun weightedBySize() {
        val small = JobItem(job(100), JobState(status = JobStatus.DONE))
        val big = JobItem(job(300), JobState(status = JobStatus.RUNNING, progress = 0.5f))
        // (100·1 + 300·0,5) / 400 = 0,625
        assertEquals(0.625f, QueueRepo.overallProgressOf(listOf(small, big)), 0.001f)
    }

    @Test
    fun emptyQueueIsZero() = assertEquals(0f, QueueRepo.overallProgressOf(emptyList()), 0f)
}
