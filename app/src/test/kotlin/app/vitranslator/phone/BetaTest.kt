package app.vitranslator.phone

import app.vitranslator.phone.ui.About
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F236 (owner 2026-12-25): «نسخهٔ آزمایشی (بتا)». */
class BetaTest {
    @Test
    fun aBetaIsOfferedOnlyWhenNewerThanEveryonesVersion() {
        assertTrue(About.takeBeta("0.6.56", "0.6.57"))
        assertTrue(About.takeBeta("0.6.9", "0.6.10"))
        // finished (the same version for everyone now), closed, or older than what came out since
        assertFalse(About.takeBeta("0.6.57", "0.6.57"))
        assertFalse(About.takeBeta("0.6.58", "0.6.57"))
        assertFalse(About.takeBeta("0.6.56", ""))
    }

    @Test
    fun aDownloadedBetaThatWasTakenBackIsNotInstalled() {
        assertTrue(About.withdrawn("0.6.57", "0.6.56", "0.6.56"))
        assertFalse(About.withdrawn("0.6.57", "0.6.57", "0.6.56"))
        assertFalse(About.withdrawn("0.6.57", "0.6.58", "0.6.56"))
        // no answer, or nothing downloaded: nothing thrown away
        assertFalse(About.withdrawn("0.6.57", "", "0.6.56"))
        assertFalse(About.withdrawn("", "0.6.56", "0.6.56"))
    }

    private fun j(v: String, code: Int = 0) = org.json.JSONObject().put("version", v).put("code", code).put("url", "https://x/$v-$code.apk")
    private val steps = org.json.JSONObject().put("steps", org.json.JSONArray(listOf(j("0.6.57", 6583), j("0.6.57", 6581), j("0.6.58", 6582))))

    /** owner 2026-12-25: "switching the beta off installs the last version published for everyone" */
    @Test
    fun outOfABetaAndIntoItAgain() {
        // on the beta, 0.6.58 (6580): everyone's 0.6.57 does not fit as it is, and comes under the next number
        assertFalse(Updater.fits(j("0.6.57", 6570), "0.6.58", 6580))
        assertEquals("https://x/0.6.57-6581.apk", Updater.step(j("0.6.57", 6570), steps, 6580).optString("url"))
        // the beta again, and out of it again
        assertFalse(Updater.fits(j("0.6.58", 6580), "0.6.57", 6581))
        assertEquals(6582, Updater.step(j("0.6.58", 6580), steps, 6581).optInt("code"))
        assertEquals(6583, Updater.step(j("0.6.57", 6570), steps, 6582).optInt("code"))
        // no more numbers: told so, never an APK Android would refuse
        val none = Updater.step(j("0.6.58", 6580), steps, 6583)
        assertTrue(none.optBoolean("none"))
        assertFalse(About.isNewer(none))
        // what comes next fits every one of them, and so does a version named without its number, as before
        assertTrue(Updater.fits(j("0.6.58", 6589), "0.6.57", 6583))
        assertTrue(Updater.fits(j("0.6.59", 6590), "0.6.57", 6583))
        assertTrue(Updater.fits(j("0.6.58"), "0.6.57", 657))
        assertFalse(Updater.fits(j("0.6.56"), "0.6.57", 6570))
    }

    /** owner 2026-12-25: "the version's number under Gamefa: if it is a beta, write so beside it" */
    @Test
    fun aBetaSaysSoBesideItsNumber() {
        assertTrue(Updater.beta("0.6.59", "0.6.56", "0.6.59"))
        assertFalse("everyone's now: the same file", Updater.beta("0.6.59", "0.6.59", "0.6.59"))
        assertFalse(Updater.beta("0.6.59", "0.6.60", "0.6.59"))
        // everyone's 0.6.59, just installed: what 0.6.56 had heard does not make it a beta; nor does no answer
        assertFalse(Updater.beta("0.6.59", "0.6.56", "0.6.56"))
        assertFalse(Updater.beta("0.6.59", "", "0.6.59"))
    }

    @Test
    fun theBetaOnAgainDropsTheVersionToGoBackTo() {
        assertTrue(About.withdrawn("0.6.57", "0.6.58", "0.6.58"))
        assertFalse(About.withdrawn("0.6.57", "0.6.57", "0.6.58"))
        assertFalse("half of a newer one stays", About.withdrawn("0.6.59", "0.6.60", "0.6.58"))
    }

    /** F266: what the version offered adds, for whoever skipped some; nothing when going back */
    @Test
    fun whatTheNewVersionAdds() {
        val n = org.json.JSONObject("""{"0.6.75":["a"],"0.6.77":["c","d"],"0.6.76":["b"],"0.6.78":["e"]}""")
        assertEquals("نسخهٔ 0.6.77\n• c\n• d\n\nنسخهٔ 0.6.76\n• b", Updater.news(n, "0.6.75", "0.6.77"))
        assertEquals("", Updater.news(n, "0.6.77", "0.6.75"))
        assertEquals("", Updater.news(null, "0.6.75", "0.6.77"))
    }
}
