package app.vitranslator.phone.run

import org.junit.Assert.assertEquals
import org.junit.Test

/** F299 (#1918, #1934, #1938): the lines of the players' own reports */
class WhoSaidTest {
    @Test
    fun aLineWithoutANameIsTheLastSpeakers() {
        val w = WhoSaid()
        val g = "tlou2"
        assertEquals("Dina: Oof.", w.named(g, "Dina: Oof.", 1_000))
        assertEquals("Dina: Not how I'd want to go out.", w.named(g, "> Not how I'd want to go out.", 2_000))
        assertEquals("Ellie: Exactly.", w.named(g, "Ellie: Exactly.", 20_000))
        assertEquals("Ellie: These guys were just killed.", w.named(g, "These guys were just killed.", 21_000))
        // a song: line after line, each a few seconds after the one before
        assertEquals("Ellie: We're talking away", w.named(g, "We're talking away", 31_000))
        assertEquals("Ellie: I don't know what", w.named(g, "I don't know what", 41_000))
        // noise in front of a name
        assertEquals("a Dina: C'mon, that was a good one.", w.named(g, "a Dina: C'mon, that was a good one.", 42_000))
        assertEquals("Dina: Really?", w.named(g, "Really?", 43_000))
        // long after anybody spoke, or nothing to say: nobody's
        assertEquals("Options", w.named(g, "Options", 60_000))
        assertEquals("...", WhoSaid().named(g, "...", 1))
    }

    @Test
    fun theOtherGamesAreAsTheyWere() {
        val w = WhoSaid()
        w.named("gta6", "Lucia: Go.", 1_000)
        assertEquals("Now.", w.named("gta6", "Now.", 2_000))
        w.named("witcher3", "Geralt: Hm.", 1_000)
        assertEquals("Now.", w.named("witcher3", "Now.", 2_000))
    }
}
