package app.vitranslator.phone

import app.vitranslator.phone.run.Dub
import app.vitranslator.phone.ui.overlayDocument
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** F284 (support #1847): what the TV draws of the answers and the papers, on the phone's black screen too; and #1848, the TV's voice */
class DocumentTest {
    private fun doc(look: String, vararg t: Pair<String, Boolean>) = JSONObject(
        """{"help":{"look":"$look","doc":[${t.joinToString(",") { """{"t":["${it.first}"],"title":${it.second},"top":0.7,"bottom":0.72}""" }}]}}""",
    )

    @Test
    fun theAnswersToChooseFrom() {
        assertEquals(false to listOf("• قبول می‌کنم." to 2, "• نه، راه خودم را می‌روم." to 2), overlayDocument(doc("answers", "قبول می‌کنم." to false, "نه، راه خودم را می‌روم." to false, "Not yet here" to false)))
    }

    @Test
    fun aPageTakesTheScreenWithItsTitle() {
        assertEquals(true to listOf("آنا استرنگر" to 1, "گرالت او را ندید." to 2), overlayDocument(doc("cover", "آنا استرنگر" to true, "گرالت او را ندید." to false)))
        assertEquals(true, overlayDocument(doc("page", "گزارش" to true))!!.first)
        assertEquals(false, overlayDocument(doc("card", "گردنبند ایدا" to true))!!.first)
    }

    @Test
    fun nothingToDraw() {
        assertNull(overlayDocument(JSONObject("{}")))
        assertNull(overlayDocument(JSONObject("""{"help":{"ar":"x"}}""")))
        assertNull(overlayDocument(doc("answers", "Still English" to false)))
        assertNull(overlayDocument(JSONObject("""{"help":null}""")))
    }

    @Test
    fun aTvThatTookALineHasLongerForTheNext() {
        assertEquals(600L, Dub.tvWait(10_000_000, 4000))
        assertEquals(1500L, Dub.tvWait(5000, 4000))
        assertEquals(1050L, Dub.tvWait(5000, 1300))
        assertEquals(600L, Dub.tvWait(5000, 500))
        // F324 (#2136): «only the TV»: a line missed for a moment is not said by the phone; a TV that is gone is not waited for
        assertEquals(listOf(true, true, false, true), listOf(Dub.phoneSays(false, 5000), Dub.phoneSays(false, 100_000), Dub.phoneSays(true, 5000), Dub.phoneSays(true, 100_000)))
    }

    /** F326: a phone set to German, Arabic, Turkish … showed another app's name under our icon. */
    @Test
    fun theAppHasItsOwnNameInEveryLanguage() {
        val files = java.io.File("src").walk().filter { it.name == "strings.xml" && it.parentFile!!.name.startsWith("values") }.toList()
        assertTrue("${files.size}", files.size > 25)
        assertEquals(emptyList<String>(), files.filter { "VI Translator" in it.readText() }.map { it.path })
    }
}
