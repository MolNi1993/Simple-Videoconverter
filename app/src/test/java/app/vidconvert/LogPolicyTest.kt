package app.vidconvert

import app.vidconvert.core.LogPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regeln des Debug-Protokolls (Standardfeature 1.2). */
class LogPolicyTest {
    private val h = 60L * 60 * 1000
    private val install = 1_000_000_000_000L

    @Test
    fun activeForFirst24HoursAfterInstall() {
        val start = install + 5 * h
        val until = LogPolicy.activeUntil(install, start, 1, permanent = false, manual = false)
        assertEquals(install + 24 * h, until)
        assertTrue(LogPolicy.isActive(install + 23 * h, until))
        assertFalse(LogPolicy.isActive(install + 24 * h + 1, until))
    }

    @Test
    fun afterwardsOnlyFirstMinuteAfterStart() {
        val start = install + 48 * h
        val until = LogPolicy.activeUntil(install, start, LogPolicy.DEFAULT_MINUTES, false, false)
        assertEquals(start + 60_000L, until)
        assertTrue(LogPolicy.isActive(start + 59_000L, until))
        assertFalse(LogPolicy.isActive(start + 61_000L, until))
    }

    @Test
    fun configurableMinutes() {
        val start = install + 72 * h
        assertEquals(start + 15 * 60_000L, LogPolicy.activeUntil(install, start, 15, false, false))
    }

    @Test
    fun permanentAndManualHaveNoEnd() {
        val start = install + 72 * h
        assertEquals(LogPolicy.UNLIMITED, LogPolicy.activeUntil(install, start, 1, permanent = true, manual = false))
        assertEquals(LogPolicy.UNLIMITED, LogPolicy.activeUntil(install, start, 1, permanent = false, manual = true))
    }

    @Test
    fun minutesAreClamped() {
        assertEquals(1, LogPolicy.clampMinutes(0))
        assertEquals(1, LogPolicy.clampMinutes(-5))
        assertEquals(LogPolicy.MAX_MINUTES, LogPolicy.clampMinutes(Int.MAX_VALUE))
    }
}
