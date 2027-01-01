package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.core.Recognizer
import app.vitranslator.phone.core.StubCore
import app.vitranslator.phone.core.Word
import app.vitranslator.phone.ui.Cfg
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.OwnPlace
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** F310: a player's own copy that reads beside the subtitles is told on the play page, and one touch gives the game's place back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "w360dp-h800dp-xhdpi")
class OwnPlaceTest {
    private fun area(x: Double, y: Double, w: Double, h: Double, on: Boolean = true) =
        JSONArray().put(JSONObject().put("id", "subtitles").put("x", x).put("y", y).put("w", w).put("h", h).put("enabled", on))

    private val rdr = area(0.12, 0.765, 0.76, 0.145)
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)

    @Test
    fun `only a place that misses the subtitles`() {
        assertFalse("the same", OwnPlace.lost(rdr, rdr))
        assertFalse("a little lower and narrower", OwnPlace.lost(area(0.2, 0.79, 0.6, 0.12), rdr))
        assertFalse("the whole picture", OwnPlace.lost(area(0.0, 0.0, 1.0, 1.0), rdr))
        assertTrue("#2024: the middle of the picture", OwnPlace.lost(area(0.12, 0.32, 0.76, 0.145), rdr))
        assertTrue("under them", OwnPlace.lost(area(0.12, 0.88, 0.76, 0.1), rdr))
        assertTrue("a corner", OwnPlace.lost(area(0.0, 0.765, 0.3, 0.145), rdr))
        assertTrue("not read", OwnPlace.lost(area(0.12, 0.765, 0.76, 0.145, on = false), rdr))
        assertTrue("taken away", OwnPlace.lost(JSONArray(), rdr))
        assertFalse("a game with no place of its own to compare", OwnPlace.lost(rdr, JSONArray()))
    }

    private fun host(a: Activity, mine: JSONArray): Host {
        val stub = StubCore(a, object : Recognizer { override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>() })
        return object : Host {
            override val k = Kit(a, true)
            override val cfg = Cfg(stub).apply {
                set(JSONObject(stub.configJson())
                    .put("builtins", JSONArray().put(JSONObject().put("id", "rdr2").put("game", "rdr2").put("name", "Red Dead Redemption 2").put("areas", rdr)))
                    .put("profiles", JSONArray().put(JSONObject().put("id", "custom-x").put("game", "rdr2").put("name", "mine").put("areas", mine)))
                    .put("profile", "custom-x").put("areas", JSONArray(mine.toString())))
            }
            override val act: Activity = a
            override fun go(tab: String) = Unit
            override fun rerender() = Unit
            override fun io(block: () -> Unit) = Unit
            override fun ui(block: () -> Unit) = Unit
            override fun pickLanguage() = Unit
        }
    }

    @Test
    fun `one touch gives the game's place back, the copy stays`() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        app.vitranslator.phone.ui.T::class.java.let { t ->
            t.getDeclaredField("langs").apply { isAccessible = true }.set(null, listOf(app.vitranslator.phone.ui.T.UiLang("en", "English", false), app.vitranslator.phone.ui.T.UiLang("fa", "فارسی", true)))
            t.getDeclaredField("code").apply { isAccessible = true }.set(null, "fa")
        }
        assertNull("a copy that reads them: nothing is said", OwnPlace.note(host(a, area(0.1, 0.75, 0.8, 0.17))) {})
        val h = host(a, area(0.12, 0.32, 0.76, 0.145))
        var drawn = 0
        val v = OwnPlace.note(h) { drawn++ }
        assertNotNull(v)
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(v) }
        a.setContentView(box)
        shadowOf(Looper.getMainLooper()).idle()
        box.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        box.layout(0, 0, 720, box.measuredHeight)
        val b = Bitmap.createBitmap(720, box.height, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(h.k.bg); box.draw(this) }
        File("build/tv-screens").mkdirs()
        File("build/tv-screens/own-place.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        app.vitranslator.phone.ui.T::class.java.getDeclaredField("code").apply { isAccessible = true }.set(null, "en")
        all(v!!).filterIsInstance<TextView>().first { it.text.toString() == "برگشت به جای پیشنهادی" }.performClick()
        assertEquals(1, drawn)
        assertEquals("rdr2", h.cfg.str("profile"))
        assertEquals(0.765, h.cfg.areas().getJSONObject(0).getDouble("y"), 1e-9)
        assertEquals("the copy is still there", 1, h.cfg.profiles().size)
        assertNull("nothing more to say", OwnPlace.note(h) {})
    }

    @Test
    fun `meant so is meant so`() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val h = host(a, area(0.12, 0.32, 0.76, 0.145))
        all(OwnPlace.note(h) {}!!).filterIsInstance<TextView>().first { it.text.toString() == "همین‌طور خوب است" }.performClick()
        assertEquals("", OwnPlace.told(h))
        assertEquals("custom-x", h.cfg.str("profile"))
    }
}
