package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.vitranslator.phone.ui.About
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.Wish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** «پشتیبانی» with its two tabs (owner 2026-12-29), drawn (build/tv-screens): one part at a time, the message first */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class WishLookTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)
    private fun words(v: View) = all(v).filterIsInstance<TextView>().filter { x -> generateSequence(x as View) { it.parent as? View }.all { it.visibility == View.VISIBLE } }.map { it.text.toString() }

    private fun shot(v: View, k: Kit, name: String) {
        v.layoutDirection = View.LAYOUT_DIRECTION_RTL
        v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, 720, v.measuredHeight)
        val b = Bitmap.createBitmap(720, v.height, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(k.bg); v.draw(this) }
        File("build/tv-screens").mkdirs()
        File("build/tv-screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun twoTabs() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val k = Kit(a, true)
        val about = About(a, k)
        about.content()
        about.draw()
        val v = about.supportCol
        shot(v, k, "support-message")
        assertTrue("${words(v)}", "ارسال به پشتیبانی" in words(v) && "ثبت پیشنهاد" !in words(v))
        all(v).filterIsInstance<TextView>().first { it.text.toString() == "بازی پیشنهادی" && it.isClickable }.performClick()
        val tab = About::class.java.getDeclaredField("wish").apply { isAccessible = true }.get(about) as Wish.Tab
        tab.draw(Wish.State(5, listOf(Wish.Game("gta5", "Grand Theft Auto V", false), Wish.Game("re4", "Resident Evil 4", true)), "", ""))
        shot(v, k, "support-wish")
        assertTrue("${words(v)}", "ثبت پیشنهاد" in words(v) && "ارسال به پشتیبانی" !in words(v) && "Grand Theft Auto V" in words(v))
        assertEquals(2, all(v).count { it.contentDescription?.startsWith("برداشتن") == true })
    }
}
