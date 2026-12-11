package app.vidconvert.core

/** Schätzung der Restzeit aus bisheriger Dauer und Fortschritt. */
object Eta {
    /** Erst nach dieser Zeit und diesem Fortschritt ist die Schätzung brauchbar. */
    const val MIN_ELAPSED_MS = 1_500L
    const val MIN_PROGRESS = 0.005f

    /**
     * @param elapsedMs      bisher vergangene Arbeitszeit
     * @param progress       aktueller Fortschritt 0..1
     * @param progressAtStart Fortschritt beim Beginn der Zeitmessung (für Warteschlangen,
     *                       in denen schon Aufträge aus einem früheren Lauf fertig sind)
     * @return Restzeit in ms, 0 wenn fertig, -1 wenn noch nicht schätzbar
     */
    fun remainingMs(elapsedMs: Long, progress: Float, progressAtStart: Float = 0f): Long {
        if (progress >= 1f) return 0
        val done = progress - progressAtStart
        if (elapsedMs < MIN_ELAPSED_MS || done < MIN_PROGRESS) return -1
        val perUnit = elapsedMs / done.toDouble()
        return (perUnit * (1f - progress)).toLong().coerceAtLeast(0)
    }
}
