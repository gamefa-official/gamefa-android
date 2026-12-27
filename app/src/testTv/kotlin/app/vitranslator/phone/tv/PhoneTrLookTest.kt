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
        // (a phone the strong model runs on: 64-bit, 8 GB)
        org.robolectric.shadows.ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a"))
        shadowOf(a.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 7600L * 1048576; availMem = 4000L * 1048576 })
        var press: ((List<TextView>) -> Unit)? = null
        fun look(name: String, dark: Boolean, on: Boolean, state: String, strong: Boolean = false): String {
            a.getSharedPreferences("gamefa", 0).edit().putBoolean("phone_tr", on).putBoolean("phone_tr_strong", strong).putString("token", "t").commit()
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
                override fun ui(block: () -> Unit) { android.os.Handler(Looper.getMainLooper()).post(block) } // (as the app does)
                override fun pickLanguage() = Unit
            }
            val card = PhoneTrCard(h).view
            press?.invoke(all(card).filterIsInstance<TextView>()) ?: all(card).filterIsInstance<TextView>().first { it.text.toString() == "توضیح کامل" }.performClick()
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
        // F267 (owner 2026-12-26 "not downloaded again with every update"): until ML Kit has answered nothing says "not downloaded"
        @Suppress("UNCHECKED_CAST")
        val asked = app.vitranslator.phone.run.MlTranslate::class.java.getDeclaredField("asked").apply { isAccessible = true }.get(null) as MutableSet<String>
        asked.clear()
        var first = ""
        press = { v -> first = v.joinToString("\n") { it.text } }
        val then = look("first", true, true, "open")
        press = null
        assertTrue(first, "در حال بررسی…" in first && "دانلود (حدود ۳۰ مگابایت)" !in first)
        assertTrue("then its answer:\n$then", "در حال بررسی…" !in then && "دانلود (حدود ۳۰ مگابایت)" in then)
        asked += "fa"
        assertTrue("on for everyone who chose nothing (F251)", PhoneTr.on(a))
        // (this build is the TV's: it says "TV" where the phone's says "phone")
        fun tv(x: String) = x.replace("گوشی", "تلویزیون")
        val off = look("off", true, false, "open")
        val on = look("on", true, true, "open")
        assertTrue("دوباره دانلود نمی‌شود" in on)
        look("light", false, true, "open")
        press = { v -> v.first { it.text.toString() == "انتخاب و دانلود (حدود ۳۰ مگابایت)" }.performClick() }
        val picked = look("picked", true, false, "open", strong = true)
        assertTrue(PhoneTr.on(a) && !PhoneTr.strong(a))
        press = null
        val shut = look("shut", true, true, "over")
        lang("en")
        for (w in listOf(off, on, shut)) assertTrue("its quality is said in full:\n$w", PhoneTrCard.QUALITY in w && tv(PhoneTrCard.WHAT) in w)
        // F247 (owner 2026-12-26: "there is no option to choose the model"): both models with their buttons before anything is switched on
        for (w in listOf(off, on)) assertTrue("both models, each with its button:\n$w", "مدل سبک" in w && "مدل قوی" in w && "حدود ۳۰ مگابایت)" in w && "انتخاب و دانلود (حدود ۲٫۵ گیگابایت)" in w)
        assertFalse("nothing to switch on when the time is over", "مدل سبک" in shut)
        assertTrue("دیدن اشتراک‌ها" in shut)
        assertFalse(PhoneTr.mine(a))
        // (choosing one is enough: it is switched on with it, and the other one is not the one in use any more)
        assertTrue("drawn once:\n$picked", picked.split("مدل قوی").size == 2)
    }
}
