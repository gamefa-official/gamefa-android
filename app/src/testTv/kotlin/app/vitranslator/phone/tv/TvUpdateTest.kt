package app.vitranslator.phone.tv

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest

/** The TV app's own updates: only a newer whole one, carried on where it stopped, never a file that isn't the one named. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class TvUpdateTest {
    private val apk = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private val asked = mutableListOf<String>()

    private fun json(v: String, sha: String = this.sha, url: String = "https://dl.gamefa.com/a.apk") =
        """{"version":"$v","url":"$url","mirror":"https://play.gamefa.com/gtr/dl/a.apk","sha256":"$sha","size":300000}"""

    /** /cut gives the first half once, then goes on from there; /bad another file; /none nothing */
    private fun <T> server(run: (String) -> T): T {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var cut = true
        s.createContext("/") { x ->
            val range = x.requestHeaders.getFirst("Range")
            asked += x.requestURI.path + (range?.let { " $it" } ?: "")
            when (x.requestURI.path) {
                "/none" -> x.sendResponseHeaders(503, -1)
                "/bad" -> ByteArray(apk.size) { 7 }.let { x.sendResponseHeaders(200, it.size.toLong()); x.responseBody.write(it) }
                else -> {
                    val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                    val to = if (x.requestURI.path == "/cut" && cut) apk.size / 2 else apk.size
                    cut = false
                    x.sendResponseHeaders(if (range != null) 206 else 200, (to - from).toLong())
                    x.responseBody.write(apk, from, to - from)
                }
            }
            x.close()
        }
        s.start()
        return try { run("http://127.0.0.1:${s.address.port}") } finally { s.stop(0) }
    }

    private fun file() = File.createTempFile("tv-update", ".apk").apply { delete(); deleteOnExit() }

    @Test
    fun the_least_version_that_may_be_used() {
        assertEquals("0.6.61" to "m", TvUpdate.least("""{"android":"0.6.70","tvsolo":"0.6.61","msg":"m"}"""))
        assertEquals("0.0.0", TvUpdate.least("""{"android":"0.6.70"}""").first)
    }

    @Test
    fun only_a_newer_and_whole_one() {
        assertNotNull(TvUpdate.read(json("0.6.55"), "0.6.54"))
        assertEquals("https://dl.gamefa.com/a.apk", TvUpdate.read(json("0.6.55"), "0.6.54")!!.urls[0])
        assertNull(TvUpdate.read(json("0.6.54"), "0.6.54"))
        assertNull(TvUpdate.read(json("0.6.9"), "0.6.54"))
        assertNull(TvUpdate.read(json("0.6.55", sha = ""), "0.6.54"))
        assertEquals(1, TvUpdate.read(json("0.6.55", url = "http://dl.gamefa.com/a.apk"), "0.6.54")!!.urls.count { "play.gamefa.com" in it })
        assertEquals(0, TvUpdate.read(json("0.6.55", url = "http://dl.gamefa.com/a.apk"), "0.6.54")!!.urls.count { it.startsWith("http:") })
    }

    @Test
    fun a_download_cut_in_the_middle_goes_on_from_there() = server { at ->
        val f = file()
        val seen = mutableListOf<Int>()
        TvUpdate.load(TvUpdate.New("1.0.0", listOf("$at/cut"), sha, apk.size.toLong()), f, 1) { seen += it }
        assertArrayEquals(apk, f.readBytes())
        assertEquals(listOf("/cut", "/cut bytes=150000-"), asked)
        assertEquals(100, seen.last())
    }

    @Test
    fun an_address_that_fails_or_gives_another_file_is_left_for_the_next() = server { at ->
        val f = file()
        TvUpdate.load(TvUpdate.New("1.0.0", listOf("$at/none", "$at/bad", "$at/good"), sha, apk.size.toLong()), f, 1) { }
        assertArrayEquals(apk, f.readBytes())
        assertEquals(listOf("/none", "/bad", "/good"), asked)
    }

    @Test
    fun never_a_file_that_is_not_the_one_named() = server { at ->
        val f = file()
        assertThrows(IOException::class.java) { TvUpdate.load(TvUpdate.New("1.0.0", listOf("$at/bad"), sha, apk.size.toLong()), f, 1) { } }
        assertEquals(false, f.exists())
    }

    @Test
    fun `a beta is taken only when it is newer than everyone's`() {
        val all = json("0.6.57")
        assertEquals(json("0.6.58"), TvUpdate.pick(all, json("0.6.58")))
        for (b in listOf(json("0.6.57"), json("0.6.56"), "{}", "<html>", null)) assertEquals(all, TvUpdate.pick(all, b))
    }

    @Test
    fun `a beta taken back is not installed`() {
        assertTrue(TvUpdate.gone("0.6.58", json("0.6.57")))
        assertFalse(TvUpdate.gone("0.6.58", json("0.6.58")))
        assertFalse(TvUpdate.gone("0.6.57", json("0.6.58")))
        assertFalse(TvUpdate.gone("0.6.58", "{}"))
    }

    /** owner 2026-12-25: the beta switched off: everyone's version comes, under a number Android takes */
    @Test
    fun back_from_a_beta() {
        fun at(v: String, code: Int) = JSONObject(json(v)).put("code", code)
        val steps = JSONObject().put("steps", org.json.JSONArray(listOf(at("0.6.57", 6581), at("0.6.58", 6582)))).toString()
        val all = at("0.6.57", 6570).toString()
        val back = TvUpdate.fitting(all, true, "0.6.58", 6580) { steps }
        assertEquals("0.6.57", TvUpdate.read(back, "0.6.58")!!.version)
        assertEquals(6581, JSONObject(back).optInt("code"))
        // (not asked for: a newer one put on by hand stays, and nothing more is asked)
        assertNull(TvUpdate.read(TvUpdate.fitting(all, false, "0.6.58", 6580) { error("asked") }, "0.6.58"))
        // back on everyone's version: nothing to do; the next one as always
        assertNull(TvUpdate.read(TvUpdate.fitting(all, true, "0.6.57", 6581) { error("asked") }, "0.6.57"))
        assertEquals("0.6.59", TvUpdate.read(TvUpdate.fitting(at("0.6.59", 6590).toString(), true, "0.6.57", 6581) { error("asked") }, "0.6.57")!!.version)
        // the beta again; and with no number left, nothing Android would refuse
        assertEquals(6582, JSONObject(TvUpdate.fitting(at("0.6.58", 6580).toString(), false, "0.6.57", 6581) { steps }).optInt("code"))
        assertNull(TvUpdate.read(TvUpdate.fitting(at("0.6.58", 6580).toString(), false, "0.6.57", 6582) { steps }, "0.6.57"))
    }
}
