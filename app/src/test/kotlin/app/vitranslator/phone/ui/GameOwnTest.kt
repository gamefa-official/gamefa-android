package app.vitranslator.phone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F237 (owner 2026-12-25): GTA VI's options only with GTA VI; every game says what it has itself. */
class GameOwnTest {
    private val gtaWords = Regex("پیامک|مردم خیابان|هدف مأموریت|GTA")

    @Test
    fun `only GTA VI has switches of its own`() = assertEquals(listOf("gta6"), GAMES.filter { GameOwn.switches(it) })

    @Test
    fun `no other game speaks of GTA VI's phone and streets`() {
        for (g in GAMES) {
            val rows = GameOwn.rows(g)
            assertEquals(g, if (g == "other") 2 else 3, rows.size) // (F249: no word of a dub)
            assertTrue(g, rows.all { it.first.isNotBlank() && it.second.isNotBlank() })
            if (g != "gta6") assertFalse(g, rows.any { gtaWords.containsMatchIn(it.second) })
        }
    }

    @Test
    fun `any other game says it has the phone alone and no dub`() {
        // (the TV's app has no such tool: not among its games)
        assertTrue(("other" in GAMES) == !app.vitranslator.phone.BuildConfig.TV_APP && "خود گوشی" in GameOwn.reads("other") && "ندارد" in GameOwn.voice("other"))
    }

    @Test
    fun `a game whose subtitles never name the speaker is not told to turn the names on`() {
        for (g in GAMES.filter { GameOwn.nameless(it) }) {
            assertFalse(g, "Speaker" in GameOwn.setup(g))
            assertTrue(g, "یک صدای ثابت برای همه" in GameOwn.voice(g))
        }
    }
}
