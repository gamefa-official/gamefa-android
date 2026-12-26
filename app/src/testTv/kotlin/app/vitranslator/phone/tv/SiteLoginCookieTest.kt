package app.vitranslator.phone.tv

import android.app.Application
import android.webkit.CookieManager
import app.vitranslator.phone.ui.SiteLogin
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

/** F245 (owner 2026-12-26): the site's answer to the app's key, and its login cookie in the web view's own cookies */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class SiteLoginCookieTest {
    private lateinit var srv: HttpServer
    private var code = 303
    private var cookies = listOf<String>()
    private var body = ""
    private val base get() = "http://127.0.0.1:${srv.address.port}"

    @Before
    fun up() {
        CookieManager.getInstance().removeAllCookies(null)
        srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/") { x ->
            body = x.requestURI.toString() + " " + x.requestBody.bufferedReader().readText()
            x.responseHeaders["Location"] = listOf("https://gamefa.com/")
            if (cookies.isNotEmpty()) x.responseHeaders["Set-Cookie"] = cookies
            x.sendResponseHeaders(code, -1)
            x.close()
        }
        srv.start()
    }

    @After
    fun down() = srv.stop(0)

    @Test
    fun aMemberIsLoggedInOnTheSite() {
        cookies = listOf("wordpress_sec_4d6e=ali%7C1%7Cx%7Cy; path=/wp-admin; secure; HttpOnly", "gfsl_in=1; path=/; secure",
            "wordpress_logged_in_4d6e=ali%7C1799999999%7Cabc%7Cdef; path=/; secure; HttpOnly")
        assertFalse(SiteLogin.hasCookie())
        assertEquals(true, SiteLogin.ask("gfa_1", base))
        assertEquals("/?gfapp_web=1 token=gfa_1&to=https%3A%2F%2Fgamefa.com%2F", body)
        assertTrue(SiteLogin.hasCookie())
        assertEquals("HTTP 303 logged in", SiteLogin.last)
    }

    @Test
    fun aRefusalIsNotAFailure() {
        assertEquals(false, SiteLogin.ask("gfa_1", base))
        assertFalse(SiteLogin.hasCookie())
        // a page of the CDN's says nothing about the login
        code = 503
        assertNull(SiteLogin.ask("gfa_1", base))
    }
}
