package app.vidconvert.core

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue

/**
 * Debug-Protokoll als .txt in Android/data/<paket>/files/logs/.
 * Jede Sitzung (App-Start) bekommt eine eigene Datei. Geschrieben wird nur,
 * solange [LogPolicy] es erlaubt (24 h nach Erstinstallation, danach die
 * ersten Minuten nach jedem Start, „dauerhaft“ oder „sofort aktiviert“).
 */
object Logx {
    private const val TAG = "Vidconvert"
    private const val KEEP_FILES = 30
    const val FILE_PREFIX = "log_"

    private val lineFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val nameFmt = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)
    private val queue = LinkedBlockingQueue<String>(50000)

    @Volatile private var appCtx: Context? = null
    @Volatile private var dir: File? = null
    @Volatile var currentFile: File? = null
        private set
    @Volatile private var started = false

    /** Zeitpunkt des Prozessstarts = „App-Start“ im Sinne der Protokollregeln. */
    @Volatile var processStartMs: Long = System.currentTimeMillis()
        private set
    @Volatile var firstInstallMs: Long = 0L
        private set

    /** „Jetzt sofort aktivieren“ – gilt bis zum Beenden der App. */
    @Volatile var manualOn: Boolean = false
        private set

    @Volatile var activeUntil: Long = LogPolicy.UNLIMITED
        private set

    @Volatile private var wasActive = false

    @Volatile var verboseFfmpeg: Boolean = false

    fun init(ctx: Context) {
        if (started) return
        started = true
        appCtx = ctx.applicationContext ?: ctx
        processStartMs = System.currentTimeMillis()
        firstInstallMs = runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).firstInstallTime
        }.getOrDefault(processStartMs)
        val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val d = File(base, "logs").apply { mkdirs() }
        dir = d
        currentFile = File(d, FILE_PREFIX + nameFmt.format(Date()) + ".txt")
        refreshPolicy()
        Thread({ loop() }, "Vidconvert-Log").apply { isDaemon = true }.start()
        prune()
        if (isActive()) {
            wasActive = true
            writeHeader("App-Start")
        }
        installCrashHandler()
    }

    /** Neu berechnen, wenn sich die Protokoll-Einstellungen ändern. */
    fun refreshPolicy() {
        val s = SettingsStore.currentOrNull()
        activeUntil = LogPolicy.activeUntil(
            firstInstallMs = firstInstallMs,
            processStartMs = processStartMs,
            minutesAfterStart = s?.logMinutes ?: LogPolicy.DEFAULT_MINUTES,
            permanent = s?.logPermanent ?: false,
            manual = manualOn
        )
    }

    fun setManual(on: Boolean) {
        manualOn = on
        refreshPolicy()
        if (on) i("Log", "Protokoll manuell aktiviert (bis zum Beenden der App)")
    }

    fun isActive(now: Long = System.currentTimeMillis()): Boolean = LogPolicy.isActive(now, activeUntil)

    private fun loop() {
        var writer: FileWriter? = null
        while (true) {
            try {
                val line = queue.take()
                val f = currentFile ?: continue
                if (writer == null) writer = FileWriter(f, true)
                writer.write(line)
                writer.write("\n")
                if (queue.isEmpty()) writer.flush()
            } catch (t: Throwable) {
                try { writer?.flush() } catch (_: Throwable) {}
                writer = null
                try { Thread.sleep(200) } catch (_: InterruptedException) { return }
            }
        }
    }

    /** Prüft das Zeitfenster und schreibt beim Wechsel einen Hinweis bzw. den Kopf neu. */
    private fun gate(): Boolean {
        val active = isActive()
        if (active && !wasActive) {
            wasActive = true
            writeHeader("Protokoll wieder aktiv")
        } else if (!active && wasActive) {
            wasActive = false
            queue.offer(lineFmt.format(Date()) + "  I  Log             Zeitfenster abgelaufen – Protokoll pausiert")
        }
        return active
    }

    private fun put(level: String, tag: String, msg: String) {
        val line = lineFmt.format(Date()) + "  " + level + "  " + tag.padEnd(14).take(14) + "  " + msg
        queue.offer(line)
    }

    fun d(tag: String, msg: String) { if (gate()) { Log.d(TAG, "$tag: $msg"); put("D", tag, msg) } }
    fun i(tag: String, msg: String) { if (gate()) { Log.i(TAG, "$tag: $msg"); put("I", tag, msg) } }
    fun w(tag: String, msg: String) { if (gate()) { Log.w(TAG, "$tag: $msg"); put("W", tag, msg) } }
    fun e(tag: String, msg: String, t: Throwable? = null) {
        if (!gate()) return
        Log.e(TAG, "$tag: $msg", t)
        put("E", tag, msg + if (t != null) "\n" + stackToString(t) else "")
    }

    /** Roh-Ausgabe von FFmpeg, ohne zusätzliche Formatierung. */
    fun ffmpeg(msg: String) {
        if (!gate()) return
        val m = msg.trimEnd('\n', '\r')
        if (m.isEmpty()) return
        queue.offer("            ff  $m")
    }

    fun section(title: String) {
        if (!gate()) return
        sectionRaw(title)
    }

    private fun sectionRaw(title: String) {
        queue.offer("")
        queue.offer("=".repeat(78))
        queue.offer("  $title")
        queue.offer("=".repeat(78))
    }

    private fun stackToString(t: Throwable): String {
        val sw = StringWriter(); t.printStackTrace(PrintWriter(sw)); return sw.toString()
    }

    private fun writeHeader(reason: String) {
        val ctx = appCtx ?: return
        val pi = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
        sectionRaw("Sitzungsprotokoll – $reason")
        put("I", "Session", "Zeit: " + stamp.format(Date()))
        put("I", "Session", "App: ${pi?.versionName} (${pi?.longVersionCode})")
        put("I", "Device", "${Build.MANUFACTURER} ${Build.MODEL} – Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        put("I", "Device", "ABIs: " + Build.SUPPORTED_ABIS.joinToString(", "))
        put("I", "Device", "CPU-Kerne: " + Runtime.getRuntime().availableProcessors())
        put("I", "Device", "Heap max: " + (Runtime.getRuntime().maxMemory() / 1048576) + " MiB")
        put("I", "Log", "Aktiv bis: " +
            if (activeUntil == LogPolicy.UNLIMITED) "unbegrenzt" else stamp.format(Date(activeUntil)))
    }

    private fun installCrashHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, ex ->
            try {
                if (isActive()) {
                    sectionRaw("ABSTURZ in Thread ${th.name}")
                    put("E", "Crash", (ex.message ?: ex.javaClass.name) + "\n" + stackToString(ex))
                    Thread.sleep(400)
                }
            } catch (_: Throwable) {}
            prev?.uncaughtException(th, ex)
        }
    }

    fun files(): List<File> =
        dir?.listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    /** Alle Protokolle außer der laufenden Sitzung löschen; die laufende wird geleert. */
    fun deleteAll() {
        files().forEach { f -> if (f != currentFile) runCatching { f.delete() } }
        runCatching { currentFile?.writeText("") }
    }

    private fun prune() {
        val fs = files()
        if (fs.size > KEEP_FILES) fs.drop(KEEP_FILES).forEach { runCatching { it.delete() } }
    }

    fun flushBlocking(timeoutMs: Long = 1500) {
        val end = System.currentTimeMillis() + timeoutMs
        while (queue.isNotEmpty() && System.currentTimeMillis() < end) {
            try { Thread.sleep(30) } catch (_: InterruptedException) { return }
        }
    }
}
