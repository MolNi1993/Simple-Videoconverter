package app.vidconvert.core

import java.util.Locale
import kotlin.math.abs

object Fmt {
    /** Zahlenformat der Oberfläche; wird von [Lang] auf die gewählte Sprache gesetzt. */
    @Volatile
    var locale: Locale = Locale.GERMANY

    fun size(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val u = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = bytes.toDouble(); var i = 0
        while (v >= 1024 && i < u.lastIndex) { v /= 1024; i++ }
        return if (i == 0) "${bytes} B" else String.format(locale, "%.1f %s", v, u[i])
    }

    /** hh:mm:ss.mmm */
    fun timeLong(ms: Long): String {
        val neg = ms < 0; val t = abs(ms)
        val h = t / 3_600_000; val m = (t / 60_000) % 60; val s = (t / 1000) % 60; val f = t % 1000
        return (if (neg) "-" else "") + String.format(Locale.US, "%02d:%02d:%02d.%03d", h, m, s, f)
    }

    /** mm:ss oder h:mm:ss */
    fun timeShort(ms: Long): String {
        val t = if (ms < 0) 0 else ms
        val h = t / 3_600_000; val m = (t / 60_000) % 60; val s = (t / 1000) % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    /** Sekunden mit Dezimalstellen für FFmpeg (-ss / -to) */
    fun ffSeconds(ms: Long): String = String.format(Locale.US, "%.3f", ms / 1000.0)

    fun bitrate(kbps: Int): String =
        if (kbps >= 1000) String.format(locale, "%.1f Mbit/s", kbps / 1000.0)
        else "$kbps kbit/s"

    fun speed(x: Double): String = String.format(locale, "%.2f×", x)

    fun percent(f: Float): String = String.format(locale, "%.0f %%", (f * 100f).coerceIn(0f, 100f))

    /** Bildrate ohne überflüssige Nachkommastellen: 30 → „30“, 29.97 → „29,97“. */
    fun fps(v: Double): String {
        val s = String.format(locale, "%.3f", v)
        val sep = java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return s.trimEnd('0').trimEnd(sep)
    }

    fun oneDecimal(v: Double): String = String.format(locale, "%.1f", v)

    fun signedOneDecimal(v: Double): String = String.format(locale, "%+.1f", v)
}
