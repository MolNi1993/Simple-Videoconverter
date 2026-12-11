package app.vidconvert

import android.app.Application
import app.vidconvert.core.Fmt
import app.vidconvert.core.Lang
import app.vidconvert.core.Logx
import app.vidconvert.core.SettingsStore
import app.vidconvert.core.Storage
import app.vidconvert.engine.Engine
import app.vidconvert.engine.HwCaps
import com.antonkarpenko.ffmpegkit.FFmpegKitConfig
import com.antonkarpenko.ffmpegkit.Level
import com.antonkarpenko.ffmpegkit.LogRedirectionStrategy
import kotlin.concurrent.thread

class VidconvertApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Einstellungen zuerst: sie bestimmen das Zeitfenster des Protokolls.
        SettingsStore.init(this)
        Logx.init(this)
        Fmt.locale = Lang.locale(Lang.code(this))
        Logx.i("App", "Sprache der Oberfläche: ${Lang.code(this)}")
        runCatching {
            FFmpegKitConfig.setLogLevel(Level.AV_LOG_INFO)
            FFmpegKitConfig.setLogRedirectionStrategy(LogRedirectionStrategy.NEVER_PRINT_LOGS)
            FFmpegKitConfig.setSessionHistorySize(20)
        }.onFailure { Logx.e("App", "FFmpeg-Konfiguration fehlgeschlagen", it) }

        thread(isDaemon = true, name = "vc-init") {
            Logx.i("App", "FFmpeg ${Engine.ffmpegVersion()} / ffmpeg-kit ${Engine.kitVersion()}")
            Logx.i("App", "Vollzugriff auf Dateien: " + Storage.hasAllFilesAccess())
            HwCaps.logAll()
            Storage.clearTemp(this)
        }
    }
}
