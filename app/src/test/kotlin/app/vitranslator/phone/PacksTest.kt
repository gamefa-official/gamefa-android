package app.vitranslator.phone

import app.vitranslator.phone.run.Packs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.6.53 (owner 2026-12-24): each game its own offline pack, by itself when there is one, the player's word first */
class PacksTest {
    @Test
    fun onlyTheGamesThatHaveOne() {
        val p = Packs.parse("""{"games": {"gta6": {"v": "vi-all-v2", "n": 458698, "mb": 15, "room": 100}, "rdr2": {"v": "own-all-v1", "n": 21000, "mb": 1, "room": 10}, "../x": {}}}""")!!
        assertEquals(setOf("gta6", "rdr2"), p.keys)
        assertEquals("own-all-v1", p["rdr2"]!!.version)
        assertEquals(15, p["gta6"]!!.mb)
        assertNull(Packs.parse("<html>502</html>"))
    }

    @Test
    fun thePlayersWordFirst() {
        assertTrue("by itself, as nothing was chosen", Packs.wanted(true, null, true))
        assertFalse("the switch off", Packs.wanted(true, null, false))
        assertFalse("online chosen for this game", Packs.wanted(true, false, true))
        assertTrue("the pack chosen, the switch off", Packs.wanted(true, true, false))
        assertFalse("a game that has none", Packs.wanted(false, true, true))
    }

    @Test
    fun byItselfOnlyOnWifiAndWithRoom() {
        assertTrue(Packs.quietly(metered = false, live = false, freeMb = 900, roomMb = 100))
        assertFalse("the SIM's internet", Packs.quietly(metered = true, live = false, freeMb = 900, roomMb = 100))
        assertFalse("while translating", Packs.quietly(metered = false, live = true, freeMb = 900, roomMb = 100))
        assertFalse("a full phone", Packs.quietly(metered = false, live = false, freeMb = 550, roomMb = 100))
    }
}
