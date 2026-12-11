package app.vidconvert.core

/**
 * Regeln für das Debug-Protokoll:
 *  - nach der Erstinstallation 24 Stunden lang aktiv,
 *  - danach nur in den ersten N Minuten nach jedem App-Start (Standard: 1 Minute),
 *  - „dauerhaft“ oder „sofort aktiviert“ (bis zum Beenden der App) schalten die Grenze ab.
 */
object LogPolicy {
    const val FIRST_INSTALL_WINDOW_MS = 24L * 60 * 60 * 1000
    const val DEFAULT_MINUTES = 1
    const val MAX_MINUTES = 43_200 // 30 Tage
    const val UNLIMITED = Long.MAX_VALUE

    fun clampMinutes(m: Int): Int = m.coerceIn(1, MAX_MINUTES)

    /** Zeitpunkt (ms), bis zu dem protokolliert wird; [UNLIMITED] = ohne Ende. */
    fun activeUntil(
        firstInstallMs: Long,
        processStartMs: Long,
        minutesAfterStart: Int,
        permanent: Boolean,
        manual: Boolean
    ): Long {
        if (permanent || manual) return UNLIMITED
        val installWindow = if (firstInstallMs > 0) firstInstallMs + FIRST_INSTALL_WINDOW_MS else 0L
        val startWindow = processStartMs + clampMinutes(minutesAfterStart) * 60_000L
        return maxOf(installWindow, startWindow)
    }

    fun isActive(nowMs: Long, activeUntil: Long): Boolean = nowMs < activeUntil
}
