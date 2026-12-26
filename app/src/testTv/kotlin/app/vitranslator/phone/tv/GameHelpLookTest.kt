package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.core.Line
import app.vitranslator.phone.core.Recognizer
import app.vitranslator.phone.core.StubCore
import app.vitranslator.phone.core.Word
import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.run.Story
import app.vitranslator.phone.run.Words
import app.vitranslator.phone.ui.Cfg
import app.vitranslator.phone.ui.GameHelp
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.Ps5Link
import app.vitranslator.phone.ui.Snaps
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

/** F252-F254: a Snapshot drawn with the core's own null, the PS4's steps, and «کمک بازی», as a phone draws them (build/tv-screens). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "w360dp-h800dp-xhdpi")
class GameHelpLookTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)
    private fun said(v: View) = all(v).filterIsInstance<TextView>().map { it.text.toString() }

    private fun draw(a: Activity, v: View, k: Kit, file: String) {
        a.setContentView(v)
        shadowOf(Looper.getMainLooper()).idle()
        v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, 720, v.measuredHeight)
        val b = Bitmap.createBitmap(720, v.height, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(k.bg); v.draw(this) }
        File("build/tv-screens").mkdirs()
        File("build/tv-screens/$file.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun persian(code: String) = app.vitranslator.phone.ui.T::class.java.let { t ->
        t.getDeclaredField("langs").apply { isAccessible = true }.set(null, listOf(app.vitranslator.phone.ui.T.UiLang("en", "English", false), app.vitranslator.phone.ui.T.UiLang("fa", "فارسی", true)))
        t.getDeclaredField("code").apply { isAccessible = true }.set(null, code)
    }

    private fun with(dark: Boolean, block: (Activity, Host) -> Unit) {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val stub = StubCore(a, object : Recognizer {
            override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>()
        })
        persian("fa")
        val now = System.currentTimeMillis() / 1000
        a.getSharedPreferences("gamefa", 0).edit().putString("gsub", JSONObject().put("free", false).put("until", now + 999999).put("trial", 0).put("waiting", false).put("open", true).put("days", 30).put("checked", now).put("said", true).toString()).commit()
        try {
            block(a, object : Host {
                override val k = Kit(a, dark)
                override val cfg = Cfg(stub).apply {
                    set(JSONObject(stub.configJson()).put("builtins", JSONArray().put(JSONObject().put("id", "rdr2").put("game", "rdr2").put("name", "Red Dead Redemption 2"))).put("profile", "rdr2"))
                }
                override val act: Activity = a
                override fun go(tab: String) = Unit
                override fun rerender() = Unit
                override fun io(block: () -> Unit) = Unit
                override fun ui(block: () -> Unit) = block()
                override fun pickLanguage() = Unit
            })
        } finally {
            persian("en")
            Ps5.choose(a, false)
            Story.forget()
            Words.forget()
        }
    }

    @Test
    fun `the three parts of the help`() = with(true) { a, h ->
        val l = listOf("Dutch: This ain't over, son. We just need money." to "داچ: این تموم نشده پسرم. فقط پول لازم داریم.", "Arthur: You always say that, Dutch." to "آرتور: همیشه همینو می‌گی داچ.", "Hosea: Get the horses. And bring the lockpick." to "هوزیا: اسب‌ها رو بیار. قفل‌بازکن هم یادت نره.")
        Story.add(a, "rdr2", l.mapIndexed { i, (en, fa) -> Line(i + 1L, "subtitles", en, fa, 0) })
        Story.save(a)
        Story.forget()
        assertEquals("kept on the phone", 3, Story.last(a, "rdr2", 10).size)
        assertEquals("each game its own", 0, Story.last(a, "gowr", 10).size)
        Words.add(a, Words.Word("owed", "owe", "فعل", "بدهکار بودن، مدیون بودن", "You owed me.", ""))
        Words.add(a, Words.Word("sketchy", "sketchy", "صفت", "مشکوک، مرموز، ناامن", "", ""))
        Words.add(a, Words.Word("ripe", "ripe", "صفت", "آماده، رسیده", "", ""))
        for (p in listOf(GameHelp.RECAP, GameHelp.STUCK, GameHelp.WORDS)) draw(a, GameHelp(h, p).page {}, h.k, "help-$p")
        val w = said(GameHelp(h, GameHelp.WORDS).page {})
        assertTrue(w.toString(), w.any { "sketchy" in it } && "تمرین کلمه‌ها" in w && w.any { "lockpick" in it })
        val row = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(24, 24, 24, 24); addView(GameHelp.buttons(h), LinearLayout.LayoutParams(-1, -2)) }
        draw(a, row, h.k, "help-buttons")
        for (t in all(row).filterIsInstance<TextView>()) assertEquals("one line: ${t.text}", 1, t.lineCount)
    }

    @Test
    fun `without the free hours or a subscription nothing of it`() = with(false) { a, h ->
        val now = System.currentTimeMillis() / 1000
        app.vitranslator.phone.run.Sub::class.java.declaredFields.firstOrNull { it.name == "state" }?.apply { isAccessible = true }?.set(null, null)
        a.getSharedPreferences("gamefa", 0).edit().putString("gsub", JSONObject().put("free", false).put("until", now - 10).put("trial", 0).put("waiting", false).put("open", false).put("days", 0).put("checked", now).put("said", true).toString()).commit()
        for (p in listOf(GameHelp.RECAP, GameHelp.STUCK, GameHelp.WORDS)) assertFalse(said(GameHelp(h, p).page {}).any { it == "برایم تعریف کن" || it == "قدم بعدی چیست؟" || "دفتر من" in it })
        app.vitranslator.phone.run.Sub::class.java.declaredFields.firstOrNull { it.name == "state" }?.apply { isAccessible = true }?.set(null, null)
    }

    @Test
    fun `the PS4 has its own steps, link and words`() = with(true) { a, h ->
        FakePs5.console = null
        a.getSharedPreferences("ps5", 0).edit().putString("account_id", "AQIDBAUGBwg=").putString("address", "192.168.1.5").commit()
        fun page() = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(24, 24, 24, 24); Ps5Link(h) {}.let { l -> l.build(this); l.close() } }
        val five = page()
        draw(a, five, h.k, "link-ps5")
        assertTrue(said(five).any { "Settings › System › Remote Play › Pair Device" in it })
        Ps5.choose(a, true)
        a.getSharedPreferences("ps5", 0).edit().putString("address_ps4", "192.168.1.9").commit()
        val four = page()
        draw(a, four, h.k, "link-ps4")
        val s = said(four).drop(2)
        assertTrue(s.toString(), s.any { "Remote Play Connection Settings › Add Device" in it } && s.any { "192.168.1.9" in it } && s.none { "PS5" in it || "192.168.1.5" in it })
        assertEquals("ps4", a.getSharedPreferences("ps5", 0).getString("kind", ""))
    }

    @Test
    fun `a Snapshot whose core says no picture of its own is drawn, not black`() = with(true) { _, h ->
        val b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 90, 160)) }
        val png = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val snap = JSONObject("{\"translated_image\": null, \"lang\": \"fa\", \"image\": \"data:image/png;base64," + android.util.Base64.encodeToString(png, android.util.Base64.NO_WRAP) +
            "\", \"blocks\": [{\"rect\": [0.2, 0.3, 0.5, 0.2], \"line_h\": 0.1, \"bg\": \"#000000\", \"fg\": \"#ffffff\", \"segs\": [[\"سلام\", \"\"]]}]}")
        for (style in listOf("blur", "solid")) {
            val d = Snaps.draw(h.k, snap, true, style)
            assertTrue("drawn", d != null)
            assertEquals("the game's picture under it", Color.rgb(40, 90, 160), d!!.getPixel(5, 5))
        }
    }

    @Test
    fun `the picture sent is small enough and still a picture`() {
        val rnd = java.util.Random(1)
        val px = ByteArray(1920 * 1080 * 4).also { rnd.nextBytes(it) }
        for (i in 3 until px.size step 4) px[i] = -1
        val j = GameHelp.jpeg(px, 1920, 1080)
        val o = BitmapFactory.decodeByteArray(j, 0, j.size)
        assertEquals(1280, o.width)
        assertEquals(720, o.height)
    }
}
