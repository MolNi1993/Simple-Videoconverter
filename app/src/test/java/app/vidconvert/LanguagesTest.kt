package app.vidconvert

import app.vidconvert.core.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Elf Sprachen der Oberfläche (Standardfeature 1.3). */
class LanguagesTest {
    private val res = File("src/main/res")
    private val ph = Regex("%\\d+\\$[sd]")

    private fun load(folder: String): Map<String, String> {
        val f = File(res, "$folder/strings.xml")
        assertTrue("fehlt: $f", f.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate {
            val n = nodes.item(it)
            n.attributes.getNamedItem("name").nodeValue to n.textContent
        }
    }

    private fun folderOf(code: String) = if (code == "de") "values" else "values-$code"

    @Test
    fun elevenLanguagesInRequiredOrder() {
        assertEquals(
            listOf("de", "en", "zh", "hi", "es", "fr", "ar", "bn", "pt", "ru", "ur"),
            Lang.all.map { it.code }
        )
    }

    @Test
    fun everyLanguageHasEveryTextWithSamePlaceholders() {
        val base = load("values")
        assertTrue(base.size > 300)
        for (l in Lang.all) {
            val t = load(folderOf(l.code))
            assertEquals("Schlüssel in ${l.code}", base.keys, t.keys)
            for ((k, v) in base) {
                assertEquals(
                    "Platzhalter ${l.code}:$k",
                    ph.findAll(v).map { it.value }.sorted().toList(),
                    ph.findAll(t.getValue(k)).map { it.value }.sorted().toList()
                )
                assertTrue("leer ${l.code}:$k", t.getValue(k).isNotBlank())
            }
        }
    }

    @Test
    fun translationsDifferFromGerman() {
        val de = load("values")
        for (l in Lang.all.filter { it.code != "de" }) {
            val t = load(folderOf(l.code))
            val same = listOf("tab_settings", "reset_confirm_text", "log_rule_hint").count { t[it] == de[it] }
            assertEquals("${l.code} scheint unübersetzt", 0, same)
        }
    }

    @Test
    fun defaultLanguageMatchesEdition() {
        assertEquals(BuildConfig.DEFAULT_LANGUAGE, Lang.defaultCode())
        assertTrue(Lang.isSupported(BuildConfig.DEFAULT_LANGUAGE))
    }

    @Test
    fun localesResolve() {
        assertEquals("zh", Lang.locale("zh").language)
        assertEquals("ar", Lang.locale("ar").language)
        assertEquals("ur", Lang.locale("ur").language)
    }
}
