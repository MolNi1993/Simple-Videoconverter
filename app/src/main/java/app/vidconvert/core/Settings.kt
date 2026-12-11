package app.vidconvert.core

import android.content.Context
import android.content.SharedPreferences
import app.vidconvert.BuildConfig
import app.vidconvert.model.SpeedProfile
import app.vidconvert.model.WorkMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Settings(
    val mode: WorkMode = WorkMode.AUTO,
    val speed: SpeedProfile = SpeedProfile.BALANCED,
    /** Im Hardware-Modus nicht still auf CPU zurückfallen. */
    val hwStrict: Boolean = false,
    val recurseSubfolders: Boolean = true,
    /** Pfad ODER Tree-URI des Ausgabeordners; leer = Eingabeordner. */
    val outputFolder: String = "",
    val outputIsTree: Boolean = false,
    val outputLabel: String = "",
    /** rename | overwrite | skip */
    val overwritePolicy: String = "rename",
    val nameSuffix: String = "",
    val parallelJobs: Int = 1,
    val keepAwake: Boolean = true,
    val verboseLog: Boolean = false,
    val threads: Int = 0,
    val autoStartQueue: Boolean = true,
    val deleteSourceAfter: Boolean = false,
    /** Debug-Protokoll: Minuten nach jedem App-Start (nach Ablauf der ersten 24 Stunden). */
    val logMinutes: Int = LogPolicy.DEFAULT_MINUTES,
    /** Debug-Protokoll dauerhaft schreiben. */
    val logPermanent: Boolean = false
)

object SettingsStore {
    private const val FILE = "settings"
    private var sp: SharedPreferences? = null

    private val _state = MutableStateFlow(Settings())
    val state: StateFlow<Settings> get() = _state
    val current: Settings get() = _state.value

    fun currentOrNull(): Settings? = if (sp == null) null else _state.value

    fun init(ctx: Context) {
        val prefs = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        migrateLegacy(ctx, prefs)
        sp = prefs
        _state.value = Settings(
            mode = runCatching { WorkMode.valueOf(prefs.getString("mode", "AUTO")!!) }.getOrDefault(WorkMode.AUTO),
            speed = runCatching { SpeedProfile.valueOf(prefs.getString("speed", "BALANCED")!!) }
                .getOrDefault(SpeedProfile.BALANCED),
            hwStrict = prefs.getBoolean("hwStrict", false),
            recurseSubfolders = prefs.getBoolean("recurse", true),
            outputFolder = prefs.getString("outFolder", "") ?: "",
            outputIsTree = prefs.getBoolean("outIsTree", false),
            outputLabel = prefs.getString("outLabel", "") ?: "",
            overwritePolicy = prefs.getString("overwrite", "rename") ?: "rename",
            nameSuffix = prefs.getString("suffix", "") ?: "",
            parallelJobs = prefs.getInt("parallel", 1),
            keepAwake = prefs.getBoolean("keepAwake", true),
            verboseLog = prefs.getBoolean("verbose", false),
            threads = prefs.getInt("threads", 0),
            autoStartQueue = prefs.getBoolean("autoStart", true),
            deleteSourceAfter = prefs.getBoolean("delSrc", false),
            logMinutes = LogPolicy.clampMinutes(prefs.getInt("logMinutes", LogPolicy.DEFAULT_MINUTES)),
            logPermanent = prefs.getBoolean("logPermanent", false)
        )
        Logx.verboseFfmpeg = _state.value.verboseLog
    }

    /** Übernimmt einmalig die Einstellungen einer früheren Version (nur private Ausgabe). */
    private fun migrateLegacy(ctx: Context, target: SharedPreferences) {
        val legacy = BuildConfig.LEGACY_PREFS
        if (legacy.isBlank() || target.getBoolean("migrated", false)) return
        val old = ctx.getSharedPreferences(legacy, Context.MODE_PRIVATE)
        val e = target.edit()
        old.all.forEach { (k, v) ->
            when (v) {
                is String -> e.putString(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
            }
        }
        e.putBoolean("migrated", true).apply()
    }

    fun update(block: (Settings) -> Settings) {
        val s = block(_state.value)
        val logChanged = s.logMinutes != _state.value.logMinutes || s.logPermanent != _state.value.logPermanent
        _state.value = s
        Logx.verboseFfmpeg = s.verboseLog
        if (logChanged) Logx.refreshPolicy()
        sp?.edit()?.apply {
            putString("mode", s.mode.name)
            putString("speed", s.speed.name)
            putBoolean("hwStrict", s.hwStrict)
            putBoolean("recurse", s.recurseSubfolders)
            putString("outFolder", s.outputFolder)
            putBoolean("outIsTree", s.outputIsTree)
            putString("outLabel", s.outputLabel)
            putString("overwrite", s.overwritePolicy)
            putString("suffix", s.nameSuffix)
            putInt("parallel", s.parallelJobs)
            putBoolean("keepAwake", s.keepAwake)
            putBoolean("verbose", s.verboseLog)
            putInt("threads", s.threads)
            putBoolean("autoStart", s.autoStartQueue)
            putBoolean("delSrc", s.deleteSourceAfter)
            putInt("logMinutes", s.logMinutes)
            putBoolean("logPermanent", s.logPermanent)
        }?.apply()
    }

    fun outputFolderRef(fallbackLabel: String): FolderRef? {
        val s = current
        if (s.outputFolder.isBlank()) return null
        return if (s.outputIsTree) {
            FolderRef.TreeFolder(android.net.Uri.parse(s.outputFolder), s.outputLabel.ifBlank { fallbackLabel })
        } else {
            FolderRef.PathFolder(java.io.File(s.outputFolder))
        }
    }
}
