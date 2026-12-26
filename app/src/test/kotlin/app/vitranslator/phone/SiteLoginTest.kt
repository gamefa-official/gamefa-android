package app.vitranslator.phone

import app.vitranslator.phone.ui.SiteLogin
import app.vitranslator.phone.ui.SiteLogin.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F245 (owner 2026-12-26): logged in in the app = logged in on the site inside the app */
class SiteLoginTest {
    private val key = "gfa_x"

    /** an old cookie the site no longer takes: the page comes as a guest's, and the app logs in by itself */
    @Test
    fun aGuestsPageAsksForTheLogin() {
        val s = SiteLogin()
        assertEquals(Step.ASK, s.page(false, key, 5))
        s.asked(5)
        s.answered(true)
        assertEquals(Step.NOTHING, s.page(true, key, 900))
        // the login ended later in the same run: asked again (until now a run had one try)
        assertEquals(Step.ASK, s.page(false, key, 5 + SiteLogin.GAP))
    }

    /** a guest's page kept by the browser, right after the login: read again once, never in a circle */
    @Test
    fun anOldCopyIsReadAgainOnce() {
        val s = SiteLogin()
        s.asked(10)
        s.answered(true)
        assertEquals(Step.RELOAD, s.page(false, key, 20))
        assertEquals(Step.NOTHING, s.page(false, key, 30))
        assertEquals(Step.NOTHING, s.page(false, key, 40))
    }

    /** the site refuses (someone who writes on it): its own form is left alone from then on */
    @Test
    fun aRefusalIsNotAskedAgain() {
        val s = SiteLogin()
        assertTrue(s.mayAsk(key, 1))
        s.asked(1)
        s.answered(false)
        assertFalse(s.mayAsk(key, 1 + 10 * SiteLogin.GAP))
        assertEquals(Step.NOTHING, s.page(false, key, 1 + 10 * SiteLogin.GAP))
    }

    /** no internet at that moment: asked again a minute later */
    @Test
    fun noAnswerIsAskedAgain() {
        val s = SiteLogin()
        s.asked(1)
        s.answered(null)
        assertFalse(s.mayAsk(key, 1000))
        assertTrue(s.mayAsk(key, 1 + SiteLogin.GAP))
        assertFalse(s.mayAsk("", 1 + SiteLogin.GAP))
    }

    @Test
    fun theSitesLoginPage() {
        for (u in listOf("https://gamefa.com/?login=true", "https://gamefa.com?login=true", "https://www.gamefa.com/?login=true&redirect_to=x",
            "https://gamefa.com/?a=1&login=true#top", "https://gamefa.com/wp-login.php")) assertTrue(u, SiteLogin.isLogin(u))
        for (u in listOf("https://gamefa.com/", "https://gamefa.com/wp-login.php?action=logout&_wpnonce=1", "https://gamefa.com/?login=true&reauth=1",
            "https://gamefa.com/?s=login=trues", "https://en.gamefa.com/?login=true", "https://evilgamefa.com/?login=true",
            "https://gamefa.com.evil.net/?login=true", "https://evil.net/?u=https://gamefa.com/?login=true", "http://gamefa.com/?login=true")) assertFalse(u, SiteLogin.isLogin(u))
    }

    @Test
    fun whereItWasGoing() {
        assertEquals("https://gamefa.com/user/a/?b=1", SiteLogin.target("https://gamefa.com/?login=true&redirect_to=https%3A%2F%2Fgamefa.com%2Fuser%2Fa%2F%3Fb%3D1"))
        assertEquals("", SiteLogin.target("https://gamefa.com/?login=true"))
        assertEquals("", SiteLogin.target("https://gamefa.com/?login=true&redirect_to=https%3A%2F%2Fevil.net%2F"))
        assertEquals("", SiteLogin.target("https://gamefa.com/?login=true&redirect_to=https%3A%2F%2Fgamefa.com%2F%3Flogin%3Dtrue"))
    }

    @Test
    fun theLoginAmongTheCookies() {
        assertTrue(SiteLogin.loggedIn(listOf("a=1", " wordpress_logged_in_4d6e=ali%7C179%7Cabc%7Cdef")))
        assertTrue(SiteLogin.loggedIn(listOf("wordpress_logged_in_4d6e=ali%7C179%7Cabc; expires=Sat, 25 Jan 2027 10:00:00 GMT; path=/; secure; HttpOnly")))
        assertFalse(SiteLogin.loggedIn(listOf("wordpress_logged_in_4d6e=%20; expires=Thu, 26 Dec 2025 10:00:00 GMT; path=/", "wordpress_logged_in_4d6e=deleted; Max-Age=0")))
        assertFalse(SiteLogin.loggedIn(emptyList()))
        assertFalse(SiteLogin.loggedIn(listOf("x_wordpress_logged_in_4d6e=ali%7C179%7Cabc")))
    }
}
