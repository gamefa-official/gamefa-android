package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.vitranslator.phone.BuildConfig
import app.vitranslator.phone.Updater
import app.vitranslator.phone.ui.About
import app.vitranslator.phone.ui.Kit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** F239 (owner 2026-12-25: "I do not see beta under the version's number"): 0.6.59 installed, no «بتا» in «درباره» */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30], qualifiers = "fa")
class VersionLineTest {
    private fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun f239_beta_is_written_when_the_server_answers_after_the_page_was_drawn() {
        // (needs a real number: -Pversion=0.6.60 -PtvPublic, as the published app is built)
        assumeFalse(BuildConfig.TEST_APP || BuildConfig.VERSION_NAME == "dev")
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        // (what the version before this one had heard)
        act.getSharedPreferences("gamefa", 0).edit().putString("public_v", "0.6.1").putString("public_for", "0.6.2").commit()
        val about = About(act, Kit(act, true))
        about.draw()
        fun line() = texts(about.view).single { it.startsWith("نسخهٔ " + BuildConfig.VERSION_NAME) }
        assertFalse(line(), "بتا" in line())
        System.gc()
        // the same number for everyone as before: only who asked is new
        Updater.heard(act, "0.6.1")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(line(), line().endsWith("(بتا)"))
        // later the same file is everyone's
        Updater.heard(act, BuildConfig.VERSION_NAME)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("نسخهٔ " + BuildConfig.VERSION_NAME, line())
    }

    @Test
    fun f239_a_line_is_written_again_when_the_server_answers() {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val line = TextView(act)
        var beta = false
        Updater.versionLine(line) { if (beta) "beta" else "no" }
        assertEquals("no", line.text.toString())
        beta = true
        System.gc()
        Updater.heard(act, "0.6.1")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("beta", line.text.toString())
    }
}
