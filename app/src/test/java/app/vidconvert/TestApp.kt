package app.vidconvert

import android.app.Application
import app.vidconvert.core.Logx
import app.vidconvert.core.SettingsStore

/** Test-Application ohne FFmpeg (native Bibliotheken laufen nicht in Robolectric). */
class TestApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SettingsStore.init(this)
        Logx.init(this)
    }
}
