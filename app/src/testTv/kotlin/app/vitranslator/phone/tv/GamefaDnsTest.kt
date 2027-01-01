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
import app.vitranslator.phone.ui.GamefaDns
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** The DNS page for the consoles: what the server says, whom it is shown to, and how it looks. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "w360dp-h800dp-xhdpi")
class GamefaDnsTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)
    private fun said(open: Boolean, until: Long) = JSONObject().put("ok", true).put("open", open).put("first", "46.249.103.178").put("second", "1.1.1.1").put("ip", "5.120.3.4").put("until", until).put("hours", 72)
    private val now get() = System.currentTimeMillis() / 1000

    private fun sub(a: Activity, until: Long, trial: Long) {
        app.vitranslator.phone.run.Sub.forget(a)
        app.vitranslator.phone.run.Sub.heard(a, 200, JSONObject().put("ok", true).put("required", true).put("active", until > now).put("until", until).put("trial", trial).put("waiting", false).put("offline_days", 14))
    }

    @Test
    fun `nothing of it before the server opens it, and only for who has a subscription`() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        sub(a, now + 86400 * 30, 0)
        GamefaDns.last = null
        assertFalse(GamefaDns.shown(a))
        GamefaDns.last = GamefaDns.of(200, said(false, now + 1000))
        assertFalse("not open yet", GamefaDns.shown(a))
        GamefaDns.last = GamefaDns.of(200, said(true, now + 1000))
        assertTrue(GamefaDns.shown(a))
        sub(a, now + 3600, now + 3600)
        assertFalse("the free hours", GamefaDns.shown(a))
        sub(a, now - 5, 0)
        assertFalse("run out", GamefaDns.shown(a))
        assertNull("an older server", GamefaDns.of(404, JSONObject().put("ok", false)))
        assertNull(GamefaDns.of(200, null))
        GamefaDns.last = null
    }

    @Test
    fun `how it looks`() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        app.vitranslator.phone.ui.T::class.java.let { t ->
            t.getDeclaredField("langs").apply { isAccessible = true }.set(null, listOf(app.vitranslator.phone.ui.T.UiLang("en", "English", false), app.vitranslator.phone.ui.T.UiLang("fa", "فارسی", true)))
            t.getDeclaredField("code").apply { isAccessible = true }.set(null, "fa")
        }
        try {
            val stub = StubCore(a, object : Recognizer { override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>() })
            for ((console, until) in listOf("ps5" to now + 1000, "xbox" to 0L)) {
                val h = object : Host {
                    override val k = Kit(a, console == "ps5")
                    override val cfg = Cfg(stub)
                    override val act: Activity = a
                    override fun go(tab: String) = Unit
                    override fun rerender() = Unit
                    override fun io(block: () -> Unit) = Unit
                    override fun ui(block: () -> Unit) = Unit
                    override fun pickLanguage() = Unit
                }
                GamefaDns.last = GamefaDns.of(200, said(true, until))
                val v = GamefaDns.build(h, console)!!
                val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(v) }
                a.setContentView(box)
                shadowOf(Looper.getMainLooper()).idle()
                box.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                box.layout(0, 0, 720, box.measuredHeight)
                val b = Bitmap.createBitmap(720, box.height, Bitmap.Config.ARGB_8888)
                Canvas(b).apply { drawColor(h.k.bg); box.draw(this) }
                File("build/tv-screens").mkdirs()
                File("build/tv-screens/dns-$console.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val w = all(v).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue("46.249.103.178" in w && "1.1.1.1" in w)
                assertEquals(if (console == "xbox") listOf("Xbox") else listOf("PS5", "PS4"), w.filter { it in listOf("Xbox", "PS5", "PS4") })
                assertEquals(until > 0, w.any { it.startsWith("✓") })
            }
        } finally {
            GamefaDns.last = null
            app.vitranslator.phone.ui.T::class.java.getDeclaredField("code").apply { isAccessible = true }.set(null, "en")
        }
    }
}
