package app.vidconvert.core

import android.content.Context
import android.content.res.Configuration
import app.vidconvert.BuildConfig
import java.util.Locale

/**
 * Sprache der Oberfläche. Die Wahl gilt nur für diese App und ist unabhängig
 * von der Systemsprache. Standard je Ausgabe: BuildConfig.DEFAULT_LANGUAGE.
 */
object Lang {

    data class Language(val code: String, val nativeName: String)

    /** Reihenfolge wie in der Vorgabe: Deutsch zuerst, dann die zehn weiteren Sprachen. */
    val all: List<Language> = listOf(
        Language("de", "Deutsch"),
        Language("en", "English"),
        Language("zh", "中文（普通话）"),
        Language("hi", "हिन्दी"),
        Language("es", "Español"),
        Language("fr", "Français"),
        Language("ar", "العربية"),
        Language("bn", "বাংলা"),
        Language("pt", "Português"),
        Language("ru", "Русский"),
        Language("ur", "اردو")
    )

    private const val PREFS = "ui_language"
    private const val KEY_CODE = "code"
    private const val KEY_CHOSEN = "chosen"

    @Volatile
    private var cached: Pair<String, Context>? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isSupported(code: String?): Boolean = code != null && all.any { it.code == code }

    fun code(ctx: Context): String {
        val stored = prefs(ctx).getString(KEY_CODE, null)
        return if (isSupported(stored)) stored!! else defaultCode()
    }

    fun defaultCode(): String =
        if (isSupported(BuildConfig.DEFAULT_LANGUAGE)) BuildConfig.DEFAULT_LANGUAGE else "de"

    fun set(ctx: Context, code: String) {
        if (!isSupported(code)) return
        prefs(ctx).edit().putString(KEY_CODE, code).apply()
        cached = null
        Fmt.locale = locale(code)
    }

    /** GitHub-Ausgabe: beim allerersten Start eine Sprache wählen lassen. */
    fun needsFirstStartPicker(ctx: Context): Boolean =
        BuildConfig.LANGUAGE_PICKER_ON_FIRST_START && !prefs(ctx).getBoolean(KEY_CHOSEN, false)

    fun markChosen(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_CHOSEN, true).apply()
    }

    fun locale(code: String): Locale = when (code) {
        "zh" -> Locale.SIMPLIFIED_CHINESE
        else -> Locale.forLanguageTag(code)
    }

    fun nameOf(code: String): String = all.firstOrNull { it.code == code }?.nativeName ?: code

    /** Für Activity.attachBaseContext(): liefert einen Kontext in der gewählten Sprache. */
    fun wrap(base: Context): Context {
        val loc = locale(code(base))
        Fmt.locale = loc
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(loc)
        cfg.setLayoutDirection(loc)
        return base.createConfigurationContext(cfg)
    }

    /** Kontext für Texte außerhalb der Oberfläche (Benachrichtigung, Meldungen der Engine). */
    fun localized(ctx: Context): Context {
        val app = ctx.applicationContext ?: ctx
        val c = code(app)
        cached?.let { if (it.first == c) return it.second }
        val w = wrap(app)
        cached = c to w
        return w
    }
}
