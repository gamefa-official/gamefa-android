package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.ui.Kit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 0.6.80: the long list of games has a search on a phone; a TV's remote goes down the list */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class SearchLookTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)

    private fun draw(box: View, k: Kit, file: String) {
        shadowOf(Looper.getMainLooper()).idle()
        box.measure(View.MeasureSpec.makeMeasureSpec(660, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1250, View.MeasureSpec.AT_MOST))
        box.layout(0, 0, 660, box.measuredHeight)
        val b = Bitmap.createBitmap(660, box.height, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(k.bg); box.draw(this) }
        File("build/tv-screens").mkdirs()
        File("build/tv-screens/$file.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun aLongListIsSearched() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val names = listOf("Grand Theft Auto VI", "God of War Ragnarök", "God of War (2018)", "God of War III") + (1..30).map { "Resident Evil $it" }
        val k = Kit(a, true)
        val box = k.pickBox("بازی شما", names.map { it to it }, names[0], null, "همان بازی‌ای را انتخاب کنید که الان بازی می‌کنید.", "بازی", true, search = true) {}
        a.setContentView(LinearLayout(a).apply { addView(box, LinearLayout.LayoutParams(-1, -2)) })
        draw(box, k, "search-0")
        val field = all(box).filterIsInstance<EditText>().firstOrNull()
        val remote = k.pickBox("بازی شما", names.map { it to it }, names[0], null, "", "بازی", true) {}
        assertEquals("a TV's remote goes down the list", 0, all(remote).filterIsInstance<EditText>().size)
        field!!
        field.setText("god war")
        draw(box, k, "search-1")
        fun seen() = all(box).filterIsInstance<TextView>().filter { it !is EditText && it.text.toString() in names && generateSequence(it as View) { v -> v.parent as? View }.takeWhile { v -> v !== box }.all { v -> v.visibility == View.VISIBLE } }.map { it.text.toString() }
        assertEquals(names.subList(1, 4), seen())
        field.setText("minecraft")
        assertEquals(emptyList<String>(), seen())
        draw(box, k, "search-2")
        val short = k.pickBox("زبان", names.take(4).map { it to it }, names[0], null, "", "گزینه", search = true) {}
        assertEquals(0, all(short).filterIsInstance<EditText>().size)
    }
}
