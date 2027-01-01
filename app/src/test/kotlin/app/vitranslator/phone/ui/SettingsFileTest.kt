package app.vitranslator.phone.ui

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** F318: what goes into the settings file and what comes back from it */
class SettingsFileTest {
    private val own = mapOf("sub_size" to "xl", "show_names" to false, "cache_mb" to 300, "token" to "SECRET1", "vault_dk" to "SECRET2", "tvs" to "SECRET3", "gsub" to "SECRET4", "dev_id" to "SECRET5")
    private val app = mapOf("game" to "rdr2", "live_text_size" to 36f, "card_4k" to true, "service_key" to "SECRET6")
    private val core = JSONObject("""{"profile":"custom-1","profiles":[{"id":"custom-1","game":"rdr2"}],"interval_ms":200,"stream_fps":60,
        "install_id":"SECRET7","deepl_key":"SECRET8","obs_password":"SECRET9","builtins":[{"id":"gta6"}]}""")

    @Test
    fun nothingThatOpensAnythingIsWritten() {
        val t = SettingsFile.text(own, app, core, "0.6.89")
        assertFalse(t, "SECRET" in t)
        assertFalse("builtins" in t)
    }

    @Test
    fun theSameSettingsComeBack() {
        val r = SettingsFile.read(SettingsFile.text(own, app, core, "0.6.89"))!!
        assertEquals(mapOf("sub_size" to "xl", "show_names" to false, "cache_mb" to 300), r.own)
        assertEquals(mapOf("game" to "rdr2", "live_text_size" to 36f, "card_4k" to true), r.app)
        assertEquals("custom-1", r.core.getString("profile"))
        assertEquals("rdr2", r.core.getJSONArray("profiles").getJSONObject(0).getString("game"))
        assertEquals(60, r.core.getInt("stream_fps"))
        assertFalse(r.core.has("install_id"))
    }

    @Test
    fun aStrangeFileChangesNothingWrong() {
        assertNull(SettingsFile.read("hello"))
        assertNull(SettingsFile.read("""{"kind":"other","own":{"sub_size":"xl"}}"""))
        // (another type than the setting's would stop the app where it is read; an unknown key is not taken)
        val r = SettingsFile.read("""{"kind":"gamefa-settings","own":{"sub_size":5,"show_names":"yes","cache_mb":"1","token":"x","tv_size":"l"},"core":{"server_url":"https://x","fps_badge":true}}""")!!
        assertEquals(mapOf<String, Any>("tv_size" to "l"), r.own)
        assertEquals(emptyMap<String, Any>(), r.app)
        assertEquals(setOf("fps_badge"), r.core.keys().asSequence().toSet())
    }
}
