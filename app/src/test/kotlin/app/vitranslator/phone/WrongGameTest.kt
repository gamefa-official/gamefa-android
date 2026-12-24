package app.vitranslator.phone

import app.vitranslator.phone.run.WrongGame
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 0.6.52 (owner 2026-12-24): the server says which game is really played; the app shows it until it is put right or closed. */
class WrongGameTest {
    private fun said(game: String, asked: String) = JSONObject().put("game", game).put("name", "Red Dead Redemption 2").put("asked", asked).put("text", "به نظر می‌رسد …")

    @Test fun shownUntilPutRight() {
        // the first time a notification too, after that only in the app
        assertNotNull(WrongGame.heard(said("rdr2", "gta6")))
        assertNull(WrongGame.heard(said("rdr2", "gta6")))
        val w = WrongGame.shown("gta6")!!
        assertEquals("rdr2", w.game)
        // the player chose another game meanwhile: not about that one
        assertNull(WrongGame.shown("rdr2"))
        // "no, it is right": not shown again for this pair
        WrongGame.close(w)
        assertNull(WrongGame.shown("gta6"))
        WrongGame.heard(said("rdr2", "gta6"))
        assertNull(WrongGame.shown("gta6"))
        // another pair is
        WrongGame.heard(said("re9", "gta6"))
        assertEquals("re9", WrongGame.shown("gta6")!!.game)
        // an answer without it: the game fits
        WrongGame.heard(null)
        assertNull(WrongGame.shown("gta6"))
        // nothing to say
        assertNull(WrongGame.heard(JSONObject()))
        assertNull(WrongGame.heard(said("gta6", "gta6")))
        assertNull(WrongGame.shown("gta6"))
    }
}
