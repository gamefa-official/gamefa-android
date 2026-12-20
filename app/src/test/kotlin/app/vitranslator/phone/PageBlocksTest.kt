package app.vitranslator.phone

import app.vitranslator.phone.ui.pageBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Owner 2026-12-20: the map's missions on the whole black screen (PlayPanel's page panel). */
class PageBlocksTest {
    @Test
    fun theMapsMissionBoxAndListAreShownOthersAreNot() {
        val map = """{"layout": {"id": "gta6_pause", "cards": [{"head_ar": "کارهای جواهرات یاسمنی", "title_ar": "جواهرات رو به یاسمنی بفروش",
            "title_en": "SELL JEWELRY TO YASMANI", "text_ar": "جواهراتی که خواسته رو بهش بفروش.", "sub": [{"en": "Amethyst Necklace", "ar": ""}],
            "rows": [{"en": "SECURITY", "ar": "امنیت", "value_en": "LOW", "value_ar": "کم"}]}],
            "menu": [{"en": "MISSIONS", "ar": "مأموریت‌ها", "heading": true}, {"en": "x", "ar": ""}, {"en": "Rob a store", "ar": "از یه مغازه دزدی کن"}]}}"""
        val b = pageBlocks(map)!!
        assertEquals(listOf(
            "کارهای جواهرات یاسمنی" to 0, "جواهرات رو به یاسمنی بفروش" to 1, "جواهراتی که خواسته رو بهش بفروش." to 2,
            "• Amethyst Necklace" to 2, "امنیت: کم" to 2, "" to 5, "مأموریت‌ها" to 3, "از یه مغازه دزدی کن" to 4,
        ), b)
        // nothing translated yet, another page, none up: the subtitles stay
        assertNull(pageBlocks("""{"layout": {"id": "gta6_pause", "cards": [], "menu": [{"en": "MAP", "ar": ""}]}}"""))
        assertNull(pageBlocks("""{"layout": {"id": "gta6_lookup", "cards": [{"title_ar": "x"}]}}"""))
        assertNull(pageBlocks("""{"layout": null}"""))
        assertNull(pageBlocks(null))
    }
}
