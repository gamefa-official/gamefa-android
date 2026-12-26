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
import app.vitranslator.phone.ui.AreasPanel
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** F259 (owner 2026-12-26: "adding a read area, now it can't be done"): with a ready-made game too, in the player's own copy of it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "w360dp-h800dp-xhdpi")
class AreaAddTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)

    private fun draw(a: Activity, v: View, k: Kit, file: String) {
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(v, LinearLayout.LayoutParams(-1, -2)) }
        a.setContentView(box)
        shadowOf(Looper.getMainLooper()).idle()
        box.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        box.layout(0, 0, 720, box.measuredHeight)
        val b = Bitmap.createBitmap(720, box.height, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(k.bg); box.draw(this) }
        File("build/tv-screens").mkdirs()
        File("build/tv-screens/$file.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `a read area is added to a ready-made game, in the player's own copy`() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val stub = StubCore(a, object : Recognizer {
            override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>()
        })
        app.vitranslator.phone.App::class.java.getDeclaredField("core").apply { isAccessible = true }.set(null, stub)
        val sub = JSONObject().put("id", "subtitles").put("name", "Game subtitles").put("enabled", true).put("x", 0.1).put("y", 0.8).put("w", 0.8).put("h", 0.12)
        var drawn = 0
        val h = object : Host {
            override val k = Kit(a, true)
            override val cfg = Cfg(stub).apply {
                val c = JSONObject(stub.configJson())
                c.put("builtins", JSONArray().put(JSONObject().put("id", "kcd2").put("game", "kcd2").put("name", "Kingdom Come: Deliverance II").put("areas", JSONArray().put(sub)))).put("profile", "kcd2").put("areas", JSONArray().put(JSONObject(sub.toString())))
                set(c)
            }
            override val act: Activity = a
            override fun go(tab: String) = Unit
            override fun rerender() { drawn++ }
            override fun io(block: () -> Unit) = Unit
            override fun ui(block: () -> Unit) = Unit
            override fun pickLanguage() = Unit
        }
        val p = AreasPanel(h)
        fun button() = all(p.view).filterIsInstance<TextView>().first { "Add read area" in it.text || "افزودن ناحیه" in it.text }
        fun note() = all(p.view).filterIsInstance<TextView>().any { "یک نسخهٔ خودتان" in it.text }
        p.refresh()
        assertTrue("a ready-made game", h.cfg.locked() && button().isEnabled && note())
        draw(a, p.view, h.k, "area-add-0")
        button().performClick()
        assertFalse("the player's own copy is in use", h.cfg.locked())
        assertEquals("the same game", "kcd2", h.cfg.profileGame())
        assertEquals(1, drawn)
        assertEquals("the ready-made one as it was", 1, h.cfg.builtins()[0].getJSONArray("areas").length())
        (p.view.parent as ViewGroup).removeView(p.view)
        p.refresh()
        assertFalse(note())
        button().performClick()
        assertEquals("no second copy", 1, h.cfg.profiles().size)
        val ids = (0 until h.cfg.areas().length()).map { h.cfg.areas().getJSONObject(it).getString("id") }
        assertEquals(ids.toString(), 3, ids.toSet().size)
        assertTrue(ids.toString(), ids[0] == "subtitles" && ids.drop(1).all { app.vitranslator.phone.core.GameAreas.own(it) })
        draw(a, p.view, h.k, "area-add-1")
        // what is read there is no spoken line: in its own box, not dubbed
        assertFalse(app.vitranslator.phone.core.Line(1, ids[1], "Open", "باز", 0).dialogue)
        assertTrue(app.vitranslator.phone.core.Line(1, "subtitles", "Open", "باز", 0).dialogue)
    }
}
