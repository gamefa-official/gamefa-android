package app.vitranslator.phone.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** F300 (#1942): what the site's page asks for, as the phone's chooser knows it */
class SiteFileTest {
    private val ends = mapOf("jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png")

    @Test
    fun theTypesOfThePage() {
        fun t(vararg a: String) = SiteFile.types(arrayOf(*a)) { ends[it] }
        assertEquals(listOf("image/*"), t("image/*"))
        assertEquals(listOf("image/jpeg", "image/png"), t(".jpg,.jpeg", ".png"))
        assertEquals(listOf("image/png", "image/gif"), t("image/png, image/gif"))
        // nothing said, or nothing known: any file
        assertEquals(emptyList<String>(), t(""))
        assertEquals(emptyList<String>(), t(".xyz"))
        assertEquals(emptyList<String>(), SiteFile.types(null) { null })
    }
}
