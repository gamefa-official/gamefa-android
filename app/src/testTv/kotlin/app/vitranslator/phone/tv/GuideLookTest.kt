package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.vitranslator.phone.core.Recognizer
import app.vitranslator.phone.core.StubCore
import app.vitranslator.phone.core.Word
import app.vitranslator.phone.ui.Cfg
import app.vitranslator.phone.ui.GAMES
import app.vitranslator.phone.ui.GameOwn
import app.vitranslator.phone.ui.GuidePanel
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import org.json.JSONArray
import org.json.JSONObject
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

/** 0.6.79 (owner 2026-12-27: "somewhere the guide says it is only for GTA VI for now"): the phone's guide, drawn: every game is in it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w400dp-h2400dp-xhdpi")
class GuideLookTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)

    @Test
    fun `the guide is for every game`() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val core = StubCore(a, object : Recognizer {
            override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>()
        })
        val games = GAMES.filter { it != "other" }
        val c = Cfg(core).apply {
            set(JSONObject(core.configJson()).put("builtins", JSONArray(games.map { JSONObject().put("id", it).put("game", it).put("name", "Name-$it").put("areas", JSONArray()) })))
        }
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
        val p = GuidePanel(h)
        p.refresh()
        // (every section open: the pictures show the whole of each part)
        val bodies = GuidePanel::class.java.getDeclaredField("bodies").apply { isAccessible = true }.get(p) as Map<*, *>
        for (b in bodies.values) ((b as Pair<*, *>).first as View).visibility = View.VISIBLE
        a.setContentView(p.view)
        val w = all(p.view).filterIsInstance<TextView>().joinToString("\n") { it.text }
        for (g in games) assertTrue("$g is not in the guide", "Name-$g" in w && GameOwn.reads(g) in w)
        for (x in listOf("فعلاً فقط بازی GTA VI", "تنظیمات GTA VI غیر از", "برای ایکس‌باکس دکمهٔ «شروع ترجمه» نیست", "gamefa.net/app", "app.gamefa.com"))
            assertFalse("still says «$x»", x in w)
        for (part in listOf("ps5", "xbox", "tv", "faq")) {
            p.show(part)
            shadowOf(Looper.getMainLooper()).idle()
            p.view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            p.view.layout(0, 0, 800, p.view.measuredHeight)
            val b = Bitmap.createBitmap(800, p.view.height, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(h.k.bg); p.view.draw(this) }
            File("build/tv-screens").mkdirs()
            File("build/tv-screens/guide-$part.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
