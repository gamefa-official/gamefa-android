package app.vitranslator.phone.ui

import app.vitranslator.phone.run.Live.State
import org.junit.Assert.assertEquals
import org.junit.Test

/** F268 (support #1767): with the Xbox on its Home the app waits for a game, and says so instead of "connecting". */
class XboxSayTest {
    @Test
    fun `it says it waits only for an Xbox on its Home while the translation is on`() {
        val on = State.values().filter { XboxSay.waits(it, xbox = true, home = true) }
        assertEquals(listOf(State.CONNECTING, State.READING), on)
        for (s in State.values()) {
            assertEquals(false, XboxSay.waits(s, xbox = false, home = true))
            assertEquals(false, XboxSay.waits(s, xbox = true, home = false))
        }
    }
}
