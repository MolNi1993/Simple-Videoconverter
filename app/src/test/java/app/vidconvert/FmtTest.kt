package app.vidconvert

import app.vidconvert.core.Fmt
import org.junit.Assert.assertEquals
import org.junit.Test

class FmtTest {
    @Test fun timeLongFormatsHours() = assertEquals("01:02:03.004", Fmt.timeLong(3_723_004))
    @Test fun timeShortDropsHoursWhenZero() = assertEquals("2:03", Fmt.timeShort(123_000))
    @Test fun timeShortKeepsHours() = assertEquals("1:02:03", Fmt.timeShort(3_723_000))
    @Test fun ffSecondsUsesDotAsSeparator() = assertEquals("5.500", Fmt.ffSeconds(5500))
    @Test fun sizeUsesBinaryPrefixes() = assertEquals("1,0 MB", Fmt.size(1024L * 1024))
    @Test fun zeroSize() = assertEquals("0 B", Fmt.size(0))
}
