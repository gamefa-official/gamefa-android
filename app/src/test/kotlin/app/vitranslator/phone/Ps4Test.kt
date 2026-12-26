package app.vitranslator.phone

import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.ps.PsStream
import app.vitranslator.phone.ps.chiaki.Codec
import app.vitranslator.phone.ps.chiaki.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F253 (owner 2026-12-26: "the PS4 connection in the app"). */
class Ps4Test {
    @Test
    fun `how a console is registered with, by its software`() {
        assertEquals(Target.PS5_1, Ps5.target(false, "09200000"))
        assertEquals(Target.PS5_1, Ps5.target(false, null))
        for ((v, t) in listOf("11508001" to Target.PS4_10, "08000001" to Target.PS4_10, "07550001" to Target.PS4_9, "06720001" to Target.PS4_8, null to Target.PS4_10, "" to Target.PS4_10))
            assertEquals("$v", t, Ps5.target(true, v))
    }

    @Test
    fun `the words are of the PS4's own menus`() {
        assertEquals("در PS4: Settings › Remote Play Connection Settings › Add Device. یک کد ۸ رقمی", Ps5.onPs4("در PS5: Settings › System › Remote Play › Pair Device. یک کد ۸ رقمی"))
        assertEquals("در PS4: Settings › Remote Play Connection Settings › Enable Remote Play را روشن کنید", Ps5.onPs4("در PS5: Settings › System › Remote Play › Enable Remote Play را روشن کنید"))
        assertEquals("Settings › Power Save Settings › Set Features Available in Rest Mode › «Stay Connected to the Internet» و «Enable Turning On PS4 from Network»",
            Ps5.onPs4("Settings › System › Power Saving › Features Available in Rest Mode › «Stay Connected to the Internet» و «Enable Turning on PS5 from Network»"))
        assertEquals("به شبکه وصل نیست", Ps5.onPs4("به شبکه وصل نیست"))
    }

    @Test
    fun `no word of the failures speaks of a PS5 or its menus`() {
        for (d in listOf("80108b12", "shutting down", "in use", "80108b15", "connect failed", "80108b02", "version", "passcode", "ctrl", "heartbeat", "regist", "crash", "x", "80108b13", "80108b11", "session request")) {
            for (s in listOf(app.vitranslator.phone.ui.Setup.explain(d), app.vitranslator.phone.ui.Setup.fixSteps(d, "ps5"))) {
                val t = Ps5.onPs4(s)
                assertFalse("$d: $t", "PS5" in t || "Settings › System ›" in t || "Pair Device" in t)
            }
        }
        assertTrue("a PS5's words as they were", "PS5" in app.vitranslator.phone.ui.Setup.explain("80108b12"))
    }
}
