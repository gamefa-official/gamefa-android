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
import app.vitranslator.phone.run.PhoneTr
import app.vitranslator.phone.ui.Cfg
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.PhoneTrCard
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

/** F246 (owner 2026-12-26): the phone's own translation's card, drawn: what it says, on and off, and shut when the app is shut. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "w400dp-h1800dp-xhdpi")
class PhoneTrLookTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)

    @Test
    fun `the card says what it is, and is shut with the app`() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val stub = StubCore(a, object : Recognizer {
            override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>()
        })
        fun look(name: String, dark: Boolean, on: Boolean, state: String): String {
            a.getSharedPreferences("gamefa", 0).edit().putBoolean("phone_tr", on).putString("token", "t").commit()
            val sub = Class.forName("app.vitranslator.phone.run.Sub")
            val now = System.currentTimeMillis() / 1000
            val until = if (state == "open") now + 3600 else now - 60
            val st = app.vitranslator.phone.run.Sub.of(200, JSONObject("""{"ok":true,"required":true,"until":$until}"""), now)
            sub.declaredFields.first { it.type.simpleName == "State" }.apply { isAccessible = true }.set(null, st)
            val h = object : Host {
                override val k = Kit(a, dark)
                override val cfg = Cfg(stub).apply { set(JSONObject(stub.configJson())) }
                override val act: Activity = a
                override fun go(tab: String) = Unit
                override fun rerender() = Unit
                override fun io(block: () -> Unit) = Unit
                override fun ui(block: () -> Unit) = block()
                override fun pickLanguage() = Unit
            }
            val card = PhoneTrCard(h).view
            all(card).filterIsInstance<TextView>().first { it.text.toString() == "توضیح کامل" }.performClick()
            val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(card, LinearLayout.LayoutParams(-1, -2)) }
            a.setContentView(box)
            shadowOf(Looper.getMainLooper()).idle()
            box.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            box.layout(0, 0, 800, box.measuredHeight)
            val b = Bitmap.createBitmap(800, box.height, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(h.k.bg); box.draw(this) }
            File("build/tv-screens").mkdirs()
            File("build/tv-screens/phone-tr-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return all(box).filterIsInstance<TextView>().joinToString("\n") { it.text }
        }
        val t = app.vitranslator.phone.ui.T::class.java
        fun lang(code: String) {
            t.getDeclaredField("langs").apply { isAccessible = true }.set(null, listOf(app.vitranslator.phone.ui.T.UiLang("en", "English", false), app.vitranslator.phone.ui.T.UiLang("fa", "فارسی", true)))
            t.getDeclaredField("code").apply { isAccessible = true }.set(null, code)
        }
        lang("fa")
        // (this build is the TV's: it says "TV" where the phone's says "phone")
        fun tv(x: String) = x.replace("گوشی", "تلویزیون")
        val off = look("off", true, false, "open")
        val on = look("on", true, true, "open")
        look("light", false, true, "open")
        val shut = look("shut", true, true, "over")
        lang("en")
        for (w in listOf(off, on, shut)) assertTrue("its quality is said in full:\n$w", PhoneTrCard.QUALITY in w && tv(PhoneTrCard.WHAT) in w)
        assertTrue("مدل سبک" in on && "مدل قوی" in on && "مدل سبک" !in off)
        assertFalse("nothing to switch on when the time is over", "مدل سبک" in shut)
        assertTrue("دیدن اشتراک‌ها" in shut)
        assertFalse(PhoneTr.mine(a))
    }
}
