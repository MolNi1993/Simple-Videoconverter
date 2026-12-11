package app.vidconvert

import app.vidconvert.core.Eta
import app.vidconvert.core.Fmt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Restzeit und Zeitanzeige der Fortschrittsleiste (Standardfeature 1.1). */
class EtaTest {
    @Test
    fun linearEstimate() {
        // 25 % nach 60 s → 180 s Rest
        assertEquals(180_000L, Eta.remainingMs(60_000L, 0.25f))
    }

    @Test
    fun unknownAtTheBeginning() {
        assertEquals(-1L, Eta.remainingMs(500L, 0.5f))
        assertEquals(-1L, Eta.remainingMs(10_000L, 0f))
    }

    @Test
    fun zeroWhenFinished() = assertEquals(0L, Eta.remainingMs(5_000L, 1f))

    @Test
    fun ignoresProgressFromEarlierRuns() {
        // Lauf beginnt bei 50 %, nach 30 s sind es 60 % → 10 % in 30 s → 40 % brauchen 120 s
        val r = Eta.remainingMs(30_000L, 0.6f, 0.5f)
        assertTrue("war $r", r in 119_000L..121_000L)
    }

    @Test
    fun fpsWithoutTrailingZeros() {
        val old = Fmt.locale
        try {
            Fmt.locale = Locale.US
            assertEquals("30", Fmt.fps(30.0))
            assertEquals("29.97", Fmt.fps(29.97))
            Fmt.locale = Locale.GERMANY
            assertEquals("23,976", Fmt.fps(23.976))
        } finally {
            Fmt.locale = old
        }
    }

    @Test
    fun percentIsClamped() {
        val old = Fmt.locale
        try {
            Fmt.locale = Locale.US
            assertEquals("100 %", Fmt.percent(1.7f))
            assertEquals("0 %", Fmt.percent(-0.2f))
        } finally {
            Fmt.locale = old
        }
    }
}
