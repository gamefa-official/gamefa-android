package app.vitranslator.phone

import app.vitranslator.phone.ui.SiteTheme
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.6.53 (owner 2026-12-24): the site inside the app wears the app's look; the reader's own pick on the site stays */
class SiteThemeTest {
    private var cookie = ""
    private var wrote = ""

    private fun open(app: String): String {
        val (set, own) = SiteTheme.next(cookie, wrote, app)
        if (set != null) cookie = set
        wrote = own
        return cookie.ifEmpty { "light" } // (what the site shows)
    }

    @Test
    fun theSiteFollowsTheApp() {
        assertEquals("dark", open("dark"))
        assertEquals("light", open("light"))
        assertEquals("dark", open("dark"))
        assertEquals("dark", open("dark"))
    }

    @Test
    fun aLightAppWritesNothingAtFirst() {
        assertEquals("light", open("light"))
        assertEquals("", cookie)
        assertEquals("dark", open("dark"))
    }

    @Test
    fun thePickOnTheSiteStays() {
        open("light")
        cookie = "dark" // picked on the site itself
        for (app in listOf("light", "dark", "light", "light")) assertEquals("dark", open(app))
        // picked back to what the app had given: it follows again
        cookie = "light"
        assertEquals("light", open("light"))
        assertEquals("dark", open("dark"))
        cookie = "auto"
        assertEquals("auto", open("light"))
    }

    /** a pick made before this version is the reader's too */
    @Test
    fun anOldPickStays() {
        cookie = "dark"
        assertEquals("dark", open("light"))
        assertEquals("dark", open("dark"))
        assertEquals("dark", open("light"))
    }

    @Test
    fun theCookieAmongTheOthers() {
        assertEquals("dark", SiteTheme.of("a=1; gamefa_theme_mod=dark; b=2"))
        assertEquals("", SiteTheme.of("x_gamefa_theme_mod=dark"))
        assertEquals("", SiteTheme.of(null))
    }
}
