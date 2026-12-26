package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.vitranslator.phone.App
import app.vitranslator.phone.core.Core
import app.vitranslator.phone.core.Recognizer
import app.vitranslator.phone.core.StubCore
import app.vitranslator.phone.core.Word
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.ui.Cfg
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.MorePanel
import app.vitranslator.phone.ui.PlayPanel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** F237 (owner 2026-12-25): the phone's own Play screen, drawn: the menu under it is the chosen game's, at once. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "w400dp-h2400dp-xhdpi")
class PlayMenuTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)
    private fun words(v: View) = all(v).filterIsInstance<TextView>().filter { it.isShown }.joinToString("\n") { it.text }

    @Test
    fun `each game its own menu`() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        a.getSharedPreferences("gamefa", 0).edit().putBoolean("dub_extra", true).putString("token", "t").commit()
        val stub = StubCore(a, object : Recognizer {
            override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>()
        })
        val names = listOf("gta6" to "GTA VI", "rdr2" to "Red Dead Redemption 2", "gowr" to "God of War Ragnarök", "witcher3" to "The Witcher 3: Wild Hunt", "other" to "بازی‌های دیگر (ترجمهٔ خود گوشی)")
        val conf = JSONObject(stub.configJson()).put("profile", "gta6")
            .put("builtins", JSONArray(names.map { (id, n) -> JSONObject().put("id", id).put("game", id).put("name", n).put("areas", JSONArray()) }))
        val core = object : Core by stub {
            override fun configJson() = conf.toString()
            override fun updateConfig(patch: String) = Unit
        }
        App::class.java.getDeclaredField("core").apply { isAccessible = true }.set(null, core)
        Live.set(Live.State.IDLE, null)
        val c = Cfg(core).apply { set(JSONObject(conf.toString())) }
        val h = object : Host {
            override val k = Kit(a, true)
            override val cfg = c
            override val act: Activity = a
            override fun go(tab: String) = Unit
            override fun rerender() = Unit
            override fun io(block: () -> Unit) = Unit
            override fun ui(block: () -> Unit) = block()
            override fun pickLanguage() = Unit
        }
        // (the words another test class of this run may have left)
        app.vitranslator.phone.ui.T::class.java.getDeclaredField("dict").apply { isAccessible = true }.set(null, HashMap<String, String>())
        val p = PlayPanel(h)
        a.setContentView(p.view)
        val gta = listOf("مردم خیابان", "پیامک‌ها", "هدف مأموریت", "منوها و اعلان‌ها\n")
        fun look(game: String): String {
            c.c.put("profile", game)
            p.refresh()
            shadowOf(Looper.getMainLooper()).idle()
            p.view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            p.view.layout(0, 0, 800, p.view.measuredHeight)
            val b = Bitmap.createBitmap(800, p.view.height, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(h.k.bg); p.view.draw(this) }
            File("build/tv-screens").mkdirs()
            File("build/tv-screens/phone-play-$game.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return words(p.view)
        }
        fun menus(w: String) = Regex("تنظیمات \u2068(.*?)\u2069").findAll(w).map { it.groupValues[1] }.toList()
        for (round in 1..2) { // (there and back: nothing is lost, nothing is there twice)
            val g = look("gta6")
            for (w in gta) assertTrue("GTA VI has lost «$w»:\n$g", w in g)
            assertEquals(listOf("GTA VI"), menus(g))
            for ((id, n) in names.drop(1).filter { it.first != "other" }) {
                val w = look(id)
                for (x in gta) assertFalse("$n shows GTA VI's «$x»:\n$w", x in w)
                assertEquals(listOf(n), menus(w))
                assertTrue("$n: the TV's speaker is for every game", "بلندگوی تلویزیون" in w)
            }
        }
        // F249 (owner 2026-12-26: "with the phone's own subtitles the dub's menus and the extra things are hidden"), also when the
        // player's choice was a dub; and it is as it was when a game of the list is chosen again
        for (mode in listOf("both", "dub", "sub")) {
            a.getSharedPreferences("gamefa", 0).edit().putString("show_mode", mode).commit()
            val w = look("other")
            assertFalse("no word of a dub with $mode:\n$w", "دوبله" in w)
            assertFalse("no warning about the list's games:\n$w", "ترجمه و دوبله اشتباه" in w)
            assertTrue(w, "فقط زیرنویس فارسی" in w && "بازی و زیرنویس روی" in w && "باز کردن زیرنویس تمام‌صفحه" in w)
            assertEquals(listOf("بازی‌های دیگر"), menus(w))
            assertFalse(app.vitranslator.phone.ui.dubOn(a))
            val g = look("gta6")
            assertTrue("GTA VI's dub is back with $mode:\n$g", "زیرنویس و دوبله" in g && "امتحان دوبله" in g && "بلندگوی تلویزیون" in g)
            assertTrue(app.vitranslator.phone.ui.dubOn(a))
            assertEquals(mode, app.vitranslator.phone.ui.showMode(a))
        }
        // F250 (owner 2026-12-26, F228): the preview's buttons beside its title, none over another; one eye turns it on and off
        fun eyes() = all(p.view).filterIsInstance<android.widget.ImageView>().filter { it.isShown && it.contentDescription != null }
        for (on in listOf(false, true, false)) {
            app.vitranslator.phone.Prefs(a).preview = on
            look("rdr2")
            val b = eyes().filter { it.contentDescription.toString().let { d -> "پیش‌نمایش" in d || d == "Full screen" || d == "Translate the whole picture" } }
            assertEquals("the preview's buttons ($on)", if (on) 3 else 2, b.size)
            val at = b.map { v -> android.graphics.Rect(0, 0, v.width, v.height).also { p.view.let { r -> (r as ViewGroup).offsetDescendantRectToMyCoords(v, it) } } }
            for (x in at.indices) for (y in at.indices) if (x < y) assertFalse("one over another: ${at[x]} ${at[y]}", android.graphics.Rect.intersects(at[x], at[y]))
            assertFalse("Preview is off" in words(p.view))
            val eye = b.single { "پیش‌نمایش" in it.contentDescription.toString() }
            eye.performClick()
            assertEquals("the eye turns it round", !on, app.vitranslator.phone.Prefs(a).preview)
            eyes().single { "پیش‌نمایش" in it.contentDescription.toString() }.performClick()
            assertEquals(on, app.vitranslator.phone.Prefs(a).preview)
            File("build/tv-screens/phone-play-rdr2.png").copyTo(File("build/tv-screens/phone-preview-$on.png"), true)
        }
        // (the full-screen subtitles: the preview off by itself)
        app.vitranslator.phone.Prefs(a).preview = true
        p.refresh()
        all(p.view).filterIsInstance<TextView>().single { it.text.toString() == "باز کردن زیرنویس تمام‌صفحه" }.performClick()
        assertFalse("still on under the full-screen subtitles", app.vitranslator.phone.Prefs(a).preview)
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
        fun more(game: String) = c.c.put("profile", game).let { MorePanel(h).apply { a.setContentView(view); refresh() } }.let { words(it.view) }
        assertTrue("Game pages" in more("gta6"))
        assertFalse("Game pages" in more("rdr2"))
    }
}
