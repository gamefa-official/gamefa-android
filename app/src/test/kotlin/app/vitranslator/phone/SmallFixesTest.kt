package app.vitranslator.phone

import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.ps.PsStream
import app.vitranslator.phone.run.Reconnect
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

    /** F221, support #1548: the PS5 stopped hearing the phone (the Wi-Fi gone for some seconds) and the app stayed cut off */
    @Test
    fun aBreakOfTheWifiThePs5SawFirstIsConnectedAgain() {
        assertTrue(PsStream.lostConnection(11, "heartbeat failure"))
        assertTrue(PsStream.lostConnection(10, null))
        // ended on purpose, refused or in use: left as it is
        assertFalse(PsStream.lostConnection(11, "Server shutting down"))
        assertFalse(PsStream.lostConnection(11, null))
        for (kept in listOf(0, 1, 3, 4, 5, 6, 9, 12, 13)) assertFalse("$kept", PsStream.lostConnection(kept, "heartbeat failure"))
        val r = Reconnect()
        r.streaming(0L)
        assertTrue(r.shouldRetry(PsStream.lostConnection(11, "heartbeat failure"), wasStreaming = true, now = 90_000L))
        assertEquals(3_000L, r.delayMs())
    }

    /** #1906 (F295): after a drop a lost piece of the picture is asked for at once; before one, as the player chose */
    @Test
    fun aStreamThatDroppedAsksForAWholePictureAtOnce() {
        val r = Reconnect()
        val chosen = app.vitranslator.phone.read.StreamOptions()
        assertFalse(r.options(chosen).fastRecovery)
        r.streaming(0L)
        assertTrue(r.shouldRetry(dropped = true, wasStreaming = true, now = 5_000L))
        assertTrue(r.options(chosen).fastRecovery)
        assertEquals(chosen, r.options(chosen).copy(fastRecovery = chosen.fastRecovery))
        assertTrue(PsStream.STALL_MS <= 10_000L)
        r.reset()
        assertFalse(r.options(chosen).fastRecovery)
    }

    /** F309: a Wi-Fi that drops the picture again and again is given a lighter one; once is nothing, and long ago is forgotten */
    @Test
    fun aWeakWiFiGetsALighterPicture() {
        val r = Reconnect()
        val chosen = app.vitranslator.phone.read.StreamOptions(xboxResolution = 1080)
        fun drop(at: Long) { r.streaming(at - 70_000L); assertTrue(r.shouldRetry(dropped = true, wasStreaming = true, now = at)) }
        drop(100_000L)
        assertEquals(0, r.options(chosen).bitrateKbps)
        assertEquals(1080, r.options(chosen).xboxResolution)
        drop(200_000L)
        assertEquals(5_000, r.options(chosen).bitrateKbps)
        assertEquals(720, r.options(chosen).xboxResolution)
        assertEquals("the player's own, lighter still", 2_000, r.options(chosen.copy(bitrateKbps = 2_000)).bitrateKbps)
        drop(300_000L); drop(400_000L)
        assertEquals(3_000, r.options(chosen).bitrateKbps)
        drop(400_000L + Reconnect.DROPS_FOR_MS + 1)
        assertEquals("a quarter of an hour later", 0, r.options(chosen).bitrateKbps)
        drop(1_500_000L + Reconnect.DROPS_FOR_MS); r.reset()
        assertEquals(chosen, r.options(chosen))
    }

    /** #1571: the support report says which ways an Xbox connection had, never an address */
    @Test
    fun anXboxsWaysAreCountedWithoutAddresses() {
        val ways = listOf(
            "candidate:1 1 udp 2122260223 192.168.1.20 51000 typ host generation 0",
            "candidate:2 1 udp 2122194687 10.8.0.2 51001 typ host generation 0",
            "candidate:3 1 udp 1686052607 5.6.7.8 51000 typ srflx raddr 192.168.1.20 rport 51000",
        )
        assertEquals("host 2, srflx 1", app.vitranslator.phone.xbox.XboxStream.kinds(ways))
        assertEquals("none", app.vitranslator.phone.xbox.XboxStream.kinds(emptyList()))
    }
}
