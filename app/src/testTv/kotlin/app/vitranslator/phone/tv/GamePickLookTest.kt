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
import app.vitranslator.phone.ui.GamePick
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.OneLine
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

/** F248 (owner 2026-12-26, F226): every game's name on one line with large letters too; «بازی‌های دیگر» by itself under the list. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "w360dp-h800dp-xhdpi")
class GamePickLookTest {
    private val names = linkedMapOf(
        "gta6" to "Grand Theft Auto VI", "rdr2" to "Red Dead Redemption 2", "gowr" to "God of War Ragnarök", "re9" to "Resident Evil Requiem", "cyberpunk" to "Cyberpunk 2077",
        "witcher3" to "The Witcher 3: Wild Hunt", "ds2" to "Death Stranding 2: On the Beach", "eldenring" to "Elden Ring", "pbz" to "Phantom Blade Zero",
        "mw4" to "Call of Duty: Modern Warfare 4", "bf6" to "Battlefield 6", "kcd2" to "Kingdom Come: Deliverance II", "crimson" to "Crimson Desert", "other" to "بازی‌های دیگر (ترجمهٔ خود گوشی)",
    )

    // 0.6.80: and the thirty-three of the scripts, as the core names them: none may be cut
    init {
        val core = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "native/gamefa-core/core/src/gamefa_games.rs") }.first { it.exists() }.readText().substringBefore("SCRIPT_NAMES_FA")
        for (m in Regex("(?m)^    \\(\"([a-z0-9]+)\", \"(.*)\"\\),$").findAll(core)) names[m.groupValues[1]] = m.groupValues[2]
    }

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

    private fun check(scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val stub = StubCore(a, object : Recognizer {
            override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>()
        })
        app.vitranslator.phone.ui.T::class.java.let { t ->
            t.getDeclaredField("langs").apply { isAccessible = true }.set(null, listOf(app.vitranslator.phone.ui.T.UiLang("en", "English", false), app.vitranslator.phone.ui.T.UiLang("fa", "فارسی", true)))
            t.getDeclaredField("code").apply { isAccessible = true }.set(null, "fa")
        }
        try {
            for (now in listOf("kcd2", "other")) {
                val h = object : Host {
                    override val k = Kit(a, now == "kcd2")
                    override val cfg = Cfg(stub).apply {
                        val c = JSONObject(stub.configJson())
                        c.put("builtins", JSONArray().apply { names.forEach { (id, n) -> put(JSONObject().put("id", id).put("game", id).put("name", n)) } }).put("profile", now)
                        set(c)
                    }
                    override val act: Activity = a
                    override fun go(tab: String) = Unit
                    override fun rerender() = Unit
                    override fun io(block: () -> Unit) = Unit
                    override fun ui(block: () -> Unit) = Unit
                    override fun pickLanguage() = Unit
                }
                val list = GamePick.list(h.cfg)
                assertFalse("not one of the list's games", list.any { it.first == "other" })
                // (the thirteen of before and every one of the core's generated list: none forgotten, however many there are)
                val made = Regex("""SCRIPT_GAMES: \[\(&str, &str\); (\d+)]""").find(File("../native/gamefa-core/core/src/gamefa_games.rs").readText())!!.groupValues[1].toInt()
                assertTrue("$made", made >= 33)
                assertEquals(13 + made, list.size)
                val v = GamePick.view(h, "برای دیدن همهٔ بازی‌ها روی نام بازی بزنید و فهرست را پایین بکشید.", other = true) {}
                draw(a, v, h.k, "games-$now-$scale")
                val said = all(v).filterIsInstance<TextView>().map { it.text.toString() }
                assertEquals(GamePick.OTHER_NAME, said.filter { it.startsWith("بازی‌های دیگر") }.joinToString())
                assertTrue(said.toString(), (if (now == "other") "انتخاب از فهرست بازی‌ها" else names[now]!!) in said)
                val box = h.k.pickBox("بازی شما", list, now, null, GamePick.NOTE, "بازی", true) {}
                val looked = OneLine.looked
                draw(a, box, h.k, "games-list-$now-$scale")
                // (F315: 130 names are measured together, not by each of the 130 rows: a few times for the whole list, the chosen one is bold)
                assertTrue("measured ${OneLine.looked - looked} times", OneLine.looked - looked <= 24)
                val rows = all(box).filterIsInstance<OneLine>()
                assertEquals(list.size, rows.size)
                assertTrue("one size of letters in the list", rows.minOf { it.textSize } > rows.maxOf { it.textSize } * 0.88f) // (the chosen one is bold: wider)
                for (r in rows + all(v).filterIsInstance<OneLine>()) {
                    assertEquals("one line: ${r.text} at $scale", 1, r.lineCount)
                    assertEquals("not cut: ${r.text} at $scale", 0, r.layout.getEllipsisCount(0))
                }
            }
        } finally {
            app.vitranslator.phone.ui.T::class.java.getDeclaredField("code").apply { isAccessible = true }.set(null, "en")
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test
    fun `usual letters`() = check(1f)

    @Test
    fun `large letters, as on the owner's phone`() = check(1.45f)

    /** 0.6.88: the games played last at the head of the list, each once; nothing changes for who plays one game */
    @Test
    fun theGamesPlayedLastComeFirst() {
        val list = listOf("gta6" to "GTA VI", "rdr2" to "RDR 2", "tlou2" to "TLOU 2", "re9" to "RE 9")
        assertEquals(list, GamePick.lastFirst(list, listOf("gta6")))
        assertEquals(list, GamePick.lastFirst(list, listOf("gta6", "gone", "other")))
        val m = GamePick.lastFirst(list, listOf("re9", "gta6", "re9", "gone"))
        assertEquals(listOf("re9", "gta6", "rdr2", "tlou2"), m.filterNot { it.first.startsWith(Kit.GROUP) }.map { it.first })
        assertEquals(listOf(0, 3), m.indices.filter { m[it].first.startsWith(Kit.GROUP) })
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("last-games-test", 0)
        p.edit().clear().putString("prof_rdr2", "rdr2").putString("prof_gta6", "custom-1").putString("x", "1").commit()
        assertEquals(listOf("gta6", "rdr2"), GamePick.last(p))
        p.edit().putString("games_last", "re9,gta6").commit()
        assertEquals(listOf("re9", "gta6"), GamePick.last(p))
    }

    /** F306 (#2018): the Xbox player's sound is a game's, never a phone call's (the dub went to the earpiece with it) */
    @Test
    fun theXboxsSoundIsNoPhoneCall() {
        val a = app.vitranslator.phone.xbox.XboxStream.GAME_SOUND
        assertEquals(android.media.AudioAttributes.USAGE_GAME, a.usage)
        assertEquals(android.media.AudioAttributes.CONTENT_TYPE_MUSIC, a.contentType)
    }

    /** F316: an answer that comes when the screen is gone closes nothing */
    @Test
    fun `a window for a screen that is gone is dropped`() {
        var after = false
        app.vitranslator.phone.ui.shownStill { throw android.view.WindowManager.BadTokenException("token is not valid; is your activity running?") }
        app.vitranslator.phone.ui.shownStill { after = true }
        assertTrue(after)
    }

    /** F266 (support #1765): the update's banner says what is new; pressed, it is there to read */
    @Test
    fun `what the new version adds is under the banner's words`() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        app.vitranslator.phone.ui.T::class.java.let { t ->
            t.getDeclaredField("langs").apply { isAccessible = true }.set(null, listOf(app.vitranslator.phone.ui.T.UiLang("en", "English", false), app.vitranslator.phone.ui.T.UiLang("fa", "فارسی", true)))
            t.getDeclaredField("code").apply { isAccessible = true }.set(null, "fa")
        }
        val k = Kit(a, true)
        val news = "نسخهٔ 0.6.77\n• یک\n• دو"
        fun words() = k.text("نسخهٔ تازهٔ برنامه دریافت شد", k.base - 1f, android.graphics.Color.WHITE, k.bold)
        val alone = words()
        assertTrue(alone === app.vitranslator.phone.ui.newsUnder(a, k, alone, ""))
        val v = app.vitranslator.phone.ui.newsUnder(a, k, words(), news)
        val row = LinearLayout(a).apply {
            setBackgroundColor(app.vitranslator.phone.ui.Shell.RED)
            setPadding(28, 20, 28, 20)
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(v, LinearLayout.LayoutParams(0, -2, 1f))
            addView(k.text("نصب", k.base, android.graphics.Color.WHITE, k.bold))
        }
        draw(a, row, k, "update-news")
        all(v).filterIsInstance<TextView>().last().performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val d = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertEquals(news, shadowOf(d).message.toString())
    }
}
