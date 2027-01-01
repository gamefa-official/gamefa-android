package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import app.vitranslator.phone.App
import app.vitranslator.phone.Prefs
import app.vitranslator.phone.core.Core
import app.vitranslator.phone.core.Line
import app.vitranslator.phone.core.Recognizer
import app.vitranslator.phone.core.StubCore
import app.vitranslator.phone.core.Word
import app.vitranslator.phone.run.FloatSub
import app.vitranslator.phone.run.ScreenSource
import app.vitranslator.phone.ui.Cfg
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.SourcePanel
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
import org.robolectric.shadows.ShadowSettings
import java.io.File
import java.time.Duration

/** 0.6.91: «این گوشی»: what is read of the screen, the subtitle over the game, and its page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "w400dp-h2400dp-xhdpi")
class PhoneScreenLookTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)
    private fun words(v: View) = all(v).filterIsInstance<TextView>().joinToString("\n") { it.text }
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val stub = StubCore(a, object : Recognizer {
        override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>()
    })
    private fun core(c: Core) = App::class.java.getDeclaredField("core").apply { isAccessible = true }.set(null, c)

    @Test
    fun `the part of the screen a game fills`() {
        assertNull("held upright", ScreenSource.part(1080, 2400))
        assertEquals(Rect(240, 0, 2160, 1080), ScreenSource.part(2400, 1080))
        assertEquals(Rect(0, 0, 1920, 1080), ScreenSource.part(1920, 1080))
        // a tablet: the console's picture, black above and under it
        assertEquals(Rect(0, 60, 1920, 1140), ScreenSource.part(1920, 1200))
        // the subtitle's own place, in the picture taken of it

        assertEquals(390, FloatSub.scaled(Rect(1600, 800, 3200, 1000), Pair(4800, 2160), 2400, 1080).top)
    }

    @Test
    fun `the subtitle comes over the game and goes with its line`() {
        var on = mapOf<String, String>()
        core(object : Core by stub {
            override fun onScreen() = on
            override fun lines(max: Int) = listOf(Line(1, "subtitles", "Dina: Behind the red door.", "دینا: پشت در قرمز.", 0))
        })
        App::class.java.getDeclaredField("inFront").apply { isAccessible = true }.set(null, false)
        val wm = a.getSystemService(WindowManager::class.java)
        val views = { shadowOf(wm as Any as android.view.WindowManager).let { org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowWindowManagerImpl>(wm).views } }
        val f = FloatSub(a)
        ShadowSettings.setCanDrawOverlays(false)
        f.start()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("not allowed: nothing, and no crash", views().none { it is TextView })
        ShadowSettings.setCanDrawOverlays(true)
        f.start()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        val v = views().filterIsInstance<TextView>().single()
        assertEquals(View.GONE, v.visibility)
        assertNull(f.where(2400, 1080))
        on = mapOf("subtitles" to "دینا: پشت در قرمز.", "help" to "چیز دیگر")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertEquals(View.VISIBLE, v.visibility)
        assertTrue("پشت در قرمز" in v.text)
        val p = v.layoutParams as WindowManager.LayoutParams
        assertTrue("touches go to the game", p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        assertTrue("Android lets them through", p.alpha <= 0.8f)
        on = emptyMap()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertEquals(View.GONE, v.visibility)
        f.stop()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(views().none { it is TextView })
    }

    @Test
    fun `its page`() {
        app.vitranslator.phone.ui.T::class.java.let { t ->
            t.getDeclaredField("langs").apply { isAccessible = true }.set(null, listOf(app.vitranslator.phone.ui.T.UiLang("en", "English", false), app.vitranslator.phone.ui.T.UiLang("fa", "فارسی", true)))
            t.getDeclaredField("code").apply { isAccessible = true }.set(null, "fa")
        }
        core(stub)
        val h = object : Host {
            override val k = Kit(a, true)
            override val cfg = Cfg(stub)
            override val act: Activity = a
            override fun go(tab: String) = Unit
            override fun rerender() = Unit
            override fun io(block: () -> Unit) = Unit
            override fun ui(block: () -> Unit) = block()
            override fun pickLanguage() = Unit
        }
        ShadowSettings.setCanDrawOverlays(false)
        val p = SourcePanel(h)
        app.vitranslator.phone.ui.PhoneScreen.tvApp = true
        p.refresh()
        assertFalse("not on a television", all(p.view).any { it.contentDescription == "این گوشی" })
        app.vitranslator.phone.ui.PhoneScreen.tvApp = false
        fun picture(name: String): String {
            p.refresh()
            val v = p.view
            v.layoutDirection = View.LAYOUT_DIRECTION_RTL
            v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            v.layout(0, 0, 720, v.measuredHeight)
            val b = Bitmap.createBitmap(720, v.height, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(h.k.bg); v.draw(this) }
            File("build/tv-screens").mkdirs()
            File("build/tv-screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return words(v)
        }
        val before = picture("phone-source")
        assertTrue(all(p.view).any { it.contentDescription == "این گوشی" })
        assertFalse("جای زیرنویس فارسی" in before)
        all(p.view).first { it.contentDescription == "این گوشی" }.performClick()
        assertEquals("phone", Prefs(a).console)
        val asked = picture("phone-screen")
        assertTrue(asked, "دادن اجازه" in asked && "جای زیرنویس فارسی" in asked)
        ShadowSettings.setCanDrawOverlays(true)
        assertFalse("دادن اجازه" in picture("phone-screen-ok"))
        assertNotNull(p)
    }
}
