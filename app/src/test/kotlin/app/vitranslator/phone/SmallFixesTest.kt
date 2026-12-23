package app.vitranslator.phone

import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.ui.CardText
import app.vitranslator.phone.ui.LoginErrors
import app.vitranslator.phone.ui.SubShop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.6.43: what players of 0.6.42 wrote of */
class SmallFixesTest {
    /** owner 2026-12-23: the phone number beside «کد پیامک‌شده» came in reverse, for its spaces */
    @Test
    fun thePhoneNumberIsOnePieceLeftToRight() {
        assertEquals("\u206609123456789\u2069", LoginErrors.ltr("0912 345 6789"))
        assertEquals("\u20660912***89\u2069", LoginErrors.ltr("0912***89"))
        assertEquals("", LoginErrors.ltr(""))
    }

    /** support #1473: the PS5's new address */
    @Test
    fun aPs5ThatMoved() {
        val mine = "192.168.43.77" to "PS5-1"
        assertEquals("192.168.43.77", Ps5.movedTo(listOf(mine), "192.168.43.20", "PS5-1"))
        // (found by typing its address: no name kept)
        assertEquals("192.168.43.77", Ps5.movedTo(listOf(mine), "192.168.43.20", ""))
        // still there: something else is wrong; none answered
        assertEquals(null, Ps5.movedTo(listOf(mine), "192.168.43.77", "PS5-1"))
        assertEquals(null, Ps5.movedTo(emptyList(), "192.168.43.77", "PS5-1"))
        // two of them: the one of that name, never a guess
        val other = "192.168.43.90" to "PS5-2"
        assertEquals("192.168.43.77", Ps5.movedTo(listOf(other, mine), "192.168.43.20", "PS5-1"))
        assertEquals(null, Ps5.movedTo(listOf(other, mine), "192.168.43.20", ""))
        assertEquals(null, Ps5.movedTo(listOf(other, "192.168.43.91" to "PS5-2"), "192.168.43.20", "PS5-2"))
    }

    /** a newcomer's free hours, in the subscription's page */
    @Test
    fun newcomer() {
        val now = 1_800_000_000L
        fun say(s: String) = SubShop.newcomer(org.json.JSONObject(s), now) { "$it" }
        assertTrue(say("""{"newcomer":{"until":${now + 12 * 3600},"start":0}}""")!!.startsWith("۱۲ ساعت آزمایش رایگان دارید"))
        assertTrue(say("""{"newcomer":{"until":${now + 3600},"start":${now - 11 * 3600}}}""")!!.contains("تا ساعت ${now + 3600} "))
        assertEquals(null, say("""{"newcomer":null}"""))
        assertEquals(null, say("""{}"""))
        assertEquals(null, say("""{"newcomer":{"until":${now - 1},"start":${now - 12 * 3600}}}"""))
    }

    /** only a t.me address from the server is opened */
    @Test
    fun telegram() {
        assertEquals("https://t.me/gamefa_x", SubShop.telegram(org.json.JSONObject("""{"support":{"telegram":"gamefa_x","url":"https://t.me/gamefa_x"}}""")))
        for (s in listOf("""{"support":null}""", "{}", """{"support":{"url":"https://example.com/t.me/abcd"}}""", """{"support":{"url":"intent://t.me/abcd"}}"""))
            assertEquals(null, SubShop.telegram(org.json.JSONObject(s)))
    }

    /** support #1472: a card that is ready says so in a few words */
    @Test
    fun theCardIsReady() {
        assertTrue(CardText.READY.startsWith("✓") && CardText.READY.length < 70)
        assertFalse("درایور" in CardText.READY)
    }
}
