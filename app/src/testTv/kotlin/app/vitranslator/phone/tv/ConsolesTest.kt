package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.core.Recognizer
import app.vitranslator.phone.core.StubCore
import app.vitranslator.phone.core.Word
import app.vitranslator.phone.ps.Consoles
import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.ui.Cfg
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.Ps5Link
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** More than one console or account (2027-01-01): nothing of a link is lost when another is made or chosen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "fa-ldrtl-w400dp-h800dp-port-xhdpi")
class ConsolesTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val p = a.getSharedPreferences("ps5", 0)
    private fun link(four: Boolean, name: String, host: String, account: String) {
        Ps5.choose(a, four)
        p.edit().putString(Ps5.own("console"), "{\"host\":\"$host\",\"k\":\"$name\"}").putString(Ps5.own("address"), host).putString(Ps5.own("name"), name)
            .putString("account_id", "id-$account").putString("online_id", account).commit()
    }
    private fun now() = listOf(Ps5.ps4, p.getString(Ps5.own("console"), ""), p.getString(Ps5.own("address"), ""), p.getString(Ps5.own("name"), ""), p.getString("account_id", ""), p.getString("online_id", ""))

    @Test
    fun `there and back with nothing lost`() {
        link(false, "PS5-Salon", "192.168.1.5", "Ali_2")
        val first = now()
        Consoles.another(a)
        assertEquals("ready for another", listOf(false, "", "", "", "", ""), now())
        assertEquals(listOf("PS5-Salon" to "Ali_2"), Consoles.list(a).map { it.name to it.account })
        // changed their mind before linking: the first again, and nothing left in the list
        Consoles.use(a, 0)
        assertEquals(first, now())
        assertTrue(Consoles.list(a).isEmpty())
        // another one linked, a PS4: one press each way
        Consoles.another(a)
        link(true, "PS4-Room", "192.168.1.9", "Sara")
        val second = now()
        Consoles.use(a, 0)
        assertEquals(first, now())
        assertEquals(listOf(true to "PS4-Room"), Consoles.list(a).map { it.four to it.name })
        assertEquals("the PS4's own place is empty", "", p.getString("console_ps4", "")!!)
        Consoles.use(a, 0)
        assertEquals(second, now())
        assertEquals(listOf(false to "PS5-Salon"), Consoles.list(a).map { it.four to it.name })
        // two accounts on one console
        Consoles.another(a)
        link(true, "PS4-Room", "192.168.1.9", "Reza")
        assertEquals(listOf("Ali_2", "Sara"), Consoles.list(a).map { it.account })
        Consoles.drop(a, 0)
        assertEquals(listOf("Sara"), Consoles.list(a).map { it.account })
        Consoles.use(a, 5)
        assertEquals("Reza", now()[5])
        // a list that cannot be read stops nothing
        p.edit().putString("others", "not a list").commit()
        assertTrue(Consoles.list(a).isEmpty())
    }

    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)

    @Test
    fun `the card on the connect screen`() {
        link(false, "PS5-Salon", "192.168.1.5", "Ali_2"); Consoles.another(a)
        link(true, "PS4-Room", "192.168.1.9", "Sara_Translate_2026"); Consoles.another(a)
        link(false, "PS5-Bala", "192.168.1.7", "Reza")
        // (the app's own direction)
        app.vitranslator.phone.ui.T::class.java.let { t ->
            t.getDeclaredField("langs").apply { isAccessible = true }.set(null, listOf(app.vitranslator.phone.ui.T.UiLang("en", "English", false), app.vitranslator.phone.ui.T.UiLang("fa", "فارسی", true)))
            t.getDeclaredField("code").apply { isAccessible = true }.set(null, "fa")
        }
        val stub = StubCore(a, object : Recognizer {
            override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>()
        })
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
        var drawn = 0
        val link = Ps5Link(h) { drawn++ }
        val into = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(24, 24, 24, 24) }
        val others = Ps5Link::class.java.getDeclaredMethod("others", LinearLayout::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        others.invoke(link, into, true)
        a.setContentView(into)
        into.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        into.layout(0, 0, 800, into.measuredHeight)
        val b = Bitmap.createBitmap(800, into.height, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(h.k.bg); into.draw(this) }
        File("build/tv-screens").mkdirs()
        File("build/tv-screens/phone-consoles.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val words = all(into).filterIsInstance<TextView>()
        assertEquals(2, words.count { it.text.toString() == "استفاده" })
        assertTrue(words.any { "Sara_Translate_2026" in it.text })
        // pressed: that one is in use, the screen is drawn again
        words.first { it.text.toString() == "استفاده" }.let { t -> generateSequence<View>(t) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick() }
        assertEquals("PS5-Salon", p.getString("name", ""))
        assertTrue(drawn > 0)
        assertFalse(Consoles.list(a).any { it.name == "PS5-Salon" })
    }
}
