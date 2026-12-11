package app.vidconvert

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.core.app.ApplicationProvider
import app.vidconvert.core.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Start der Oberfläche, Sprachwahl, Zurücksetzen und Beenden (Standardfeatures 1.3, 1.5, 1.6). */
@RunWith(RobolectricTestRunner::class)
class UiTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun str(id: Int) = rule.activity.getString(id)

    /** GitHub-Ausgabe: Sprachwahl beim ersten Start überspringen. */
    private fun passFirstStartPicker() {
        if (BuildConfig.LANGUAGE_PICKER_ON_FIRST_START) {
            rule.onNodeWithText(str(R.string.btn_continue)).performClick()
            rule.waitForIdle()
        }
    }

    @Test
    fun firstStartLanguage() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(BuildConfig.DEFAULT_LANGUAGE, Lang.code(ctx))
        if (BuildConfig.LANGUAGE_PICKER_ON_FIRST_START) {
            // GitHub: englische Sprachwahl erscheint zuerst, mit allen elf Sprachen
            rule.onNodeWithText("Choose your language").assertIsDisplayed()
            rule.onNodeWithText("English").assertIsDisplayed()
            rule.onNodeWithText("Continue").performClick()
            assertTrue(rule.onAllNodesWithText("Convert").fetchSemanticsNodes().isNotEmpty())
        } else {
            // Privat: direkt die Hauptansicht auf Deutsch
            rule.onAllNodesWithText("Konvertieren").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        }
    }

    @Test
    fun resetAndExitButtonsExist() {
        passFirstStartPicker()
        rule.onNodeWithText(str(R.string.btn_reset)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.btn_exit)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.btn_reset)).performClick()
        rule.onNodeWithText(str(R.string.reset_confirm_title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.cancel)).performClick()
    }

    @Test
    fun languageListCollapsedByDefault() {
        passFirstStartPicker()
        rule.onNodeWithText(str(R.string.tab_settings)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(str(R.string.language_show)).assertIsDisplayed()
        // eingeklappt: die übrigen Sprachnamen sind nicht sichtbar
        assertTrue(rule.onAllNodesWithText("Русский").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText(str(R.string.language_show)).performClick()
        rule.waitForIdle()
        for (l in Lang.all) assertTrue(l.code, rule.onAllNodesWithText(l.nativeName).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun debugLogScreenOpensFromMenu() {
        passFirstStartPicker()
        rule.onNodeWithContentDescription(str(R.string.menu)).performClick()
        rule.onNodeWithText(str(R.string.menu_log)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(str(R.string.log_screen_hint)).assertExists()
        // Protokoll ist direkt nach der Installation aktiv
        rule.onNodeWithText(str(R.string.log_status_inactive)).assertDoesNotExist()
    }
}
