package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import app.vitranslator.phone.App
import app.vitranslator.phone.Prefs
import app.vitranslator.phone.core.Core
import app.vitranslator.phone.core.Recognizer
import app.vitranslator.phone.core.StubCore
import app.vitranslator.phone.core.Word
import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.ps.PsConsole
import app.vitranslator.phone.ps.chiaki.Chiaki
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.ui.LoginActivity
import app.vitranslator.phone.ui.T
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowWindowManagerGlobal
import java.io.File
import java.time.Duration

/** The interface's Persian words, read from the core's own files (setUp): the native core gives them in the app. */
@Implements(T::class)
class FakeWords {
    @Implementation
    fun load(ctx: Context, wanted: String) = Unit
}

/** The linked console, kept here: its JSON is made by the native core, which this computer has no library of. */
@Implements(Ps5::class)
class FakePs5 {
    @Implementation
    fun saved(ctx: Context): PsConsole? = console

    @Implementation
    fun save(ctx: Context, c: PsConsole?) {
        console = c
    }

    companion object {
        var console: PsConsole? = null
    }
}

/**
 * The TV app's screens as a TV draws them (1920x1080), every button of each reached with the remote's four arrows. Drawn into
 * build/tv-screens to be looked at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], shadows = [FakePs5::class, FakeWords::class], instrumentedPackages = ["app.vitranslator.phone.ps", "app.vitranslator.phone.ui"], qualifiers = "w960dp-h540dp-land-television-xhdpi-notouch-dpad")
class ScreensTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val gf get() = ctx.getSharedPreferences("gamefa", 0)

    @Before
    fun setUp() {
        // (a TV has no touch: buttons take the remote's place)
        ShadowWindowManagerGlobal::class.java.getDeclaredMethod("setInTouchMode", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(null, false)
        val stub = StubCore(ctx, object : Recognizer {
            override fun recognize(bgra: ByteArray, width: Int, height: Int) = emptyList<Word>()
        })
        val names = listOf("gta6" to "GTA VI", "rdr2" to "Red Dead Redemption 2", "gowr" to "God of War Ragnarök", "witcher3" to "The Witcher 3: Wild Hunt")
        val conf = JSONObject(stub.configJson()).put("profile", "gta6").put("builtins", JSONArray(names.map { (id, n) -> JSONObject().put("id", id).put("game", id).put("name", n).put("areas", JSONArray()) }))
        val core = object : Core by stub {
            override fun configJson() = conf.toString()
            override fun updateConfig(patch: String) = Unit
        }
        App::class.java.getDeclaredField("core").apply { isAccessible = true }.set(null, core)
        // (the app does this at every start)
        Prefs(ctx).uiLanguage = "fa"
        fun words(k: String, v: Any) = T::class.java.getDeclaredField(k).apply { isAccessible = true }.set(null, v)
        val dict = HashMap<String, String>()
        for (f in listOf("web/i18n/fa.js", "phrases/phone/fa.json", "phrases/android/fa.json")) {
            for (m in PHRASE.findAll(File("../native/gamefa-core/core/$f").readText())) JSONArray("[${m.groupValues[1]},${m.groupValues[2]}]").let { dict[it.getString(0)] = it.getString(1) }
        }
        words("langs", listOf(T.UiLang("en", "English", false), T.UiLang("fa", "فارسی", true)))
        words("code", "fa")
        words("dict", dict)
        gf.edit().putString("token", "t").putString("name", "Ali").commit()
        FakePs5.console = null
        Live.set(Live.State.IDLE, null)
        // (never the real server's answer)
        TvUpdate.minJson = { throw java.io.IOException("a test") }
    }

    @After
    fun tearDown() = Live.set(Live.State.IDLE, null)

    private fun settle() {
        // (the settings are read on another thread)
        repeat(20) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun link() = Ps5.save(ctx, PsConsole("192.168.1.20", "PS5-Ali", ByteArray(6), ByteArray(16), ByteArray(16)))

    private fun open(): TvActivity = Robolectric.buildActivity(TvActivity::class.java).setup().get().also { settle() }

    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)
    private fun words(v: View) = all(v).filterIsInstance<TextView>().filter { it.isShown }.joinToString("\n") { it.text }
    private fun find(v: View, s: String): View = all(v).filterIsInstance<TextView>().first { s in it.text }.let { t ->
        generateSequence<View>(t) { it.parent as? View }.first { it.isClickable }
    }

    private fun shot(v: View, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/tv-screens").mkdirs()
        File("build/tv-screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** every place the remote can stop at is reached from where it starts, with the arrows alone */
    private fun walk(root: View, name: String) {
        val start = root.findFocus()
        assertNotNull("$name: nothing under the remote", start)
        val seen = linkedSetOf<View>(start!!)
        val todo = ArrayDeque(listOf<View>(start))
        while (todo.isNotEmpty()) {
            val v = todo.removeFirst()
            for (d in listOf(View.FOCUS_DOWN, View.FOCUS_UP, View.FOCUS_LEFT, View.FOCUS_RIGHT)) {
                v.requestFocus()
                shadowOf(Looper.getMainLooper()).idle()
                val n = v.focusSearch(d) ?: continue
                if (seen.add(n)) todo += n
            }
        }
        val missed = all(root).filter { it.isFocusable && it.isShown && it.isEnabled && it !is ScrollView && it.width > 0 && it.hasOnClickListeners() } - seen
        assertTrue("$name: the remote cannot reach " + missed.map { words(it).ifEmpty { it.toString() } }, missed.isEmpty())
        start.requestFocus()
    }

    private fun page(a: Activity, name: String): String {
        settle()
        val v = a.window.decorView
        shot(v, name)
        walk(v, name)
        val w = words(v)
        assertFalse("$name says a phone where a TV is meant:\n$w", Regex("گوشی به|این گوشی|گوشی شما|روی گوشی\\b(?! یا کامپیوتر)").containsMatchIn(w))
        return w
    }

    private fun dialog(name: String): Dialog {
        settle()
        val d = ShadowDialog.getLatestDialog()
        assertTrue("$name: no dialog", d != null && d.isShowing)
        shot(d.window!!.decorView, name)
        walk(d.window!!.decorView, name)
        return d
    }

    /** owner 2026-12-29: the member's subscription number beside the account, once the server has told it */
    @Test
    fun the_subscription_number_stands_beside_the_account() {
        link()
        assertFalse("شمارهٔ اشتراک" in page(open(), "home-no-number"))
        app.vitranslator.phone.run.Sub.heard(ctx, 200, JSONObject("""{"ok":true,"required":true,"until":${System.currentTimeMillis() / 1000 + 9000000},"number":219872}"""))
        assertTrue("وارد شده: Ali · شمارهٔ اشتراک: \u2066219872\u2069" in page(open(), "home-number"))
        app.vitranslator.phone.run.Sub.forget(ctx)
    }

    /** only in the app for everyone (-PtvPublic): the test app has no updates of its own */
    @Test
    fun beta_updates_are_off_until_switched_on() {
        link()
        val a = open()
        assertFalse(TvUpdate.beta(a))
        val row = find(a.window.decorView, "نسخهٔ آزمایشی (بتا)")
        row.requestFocus()
        assertTrue(page(a, "home-beta"), "خاموش" in words(row))
        row.requestFocus()
        settle()
        shot(a.window.decorView, "home-beta-row")
        row.performClick()
        val d = dialog("pick-beta")
        find(d.window!!.decorView, "روشن:").performClick()
        settle()
        assertTrue(TvUpdate.beta(a))
        assertTrue("روشن" in words(find(a.window.decorView, "نسخهٔ آزمایشی (بتا)")))
    }

    @Test
    fun first_screen_before_and_after_the_ps5_is_linked() {
        val a = open()
        val w = page(a, "home-new")
        assertTrue(w, "شروع ترجمه" in w && "هنوز انجام نشده" in w && "GTA VI" in w)
        // the remote starts on the main button
        assertTrue("شروع ترجمه" in words(a.window.decorView.findFocus()))
        link()
        a.rerender()
        assertTrue("PS5-Ali" in page(a, "home-linked"))
    }

    @Test
    fun choices_open_with_the_one_in_use_under_the_remote() {
        link()
        val a = open()
        for ((row, name) in listOf("بازی شما" to "pick-game", "نمایش" to "pick-show", "صدای بازی" to "pick-sound", "حالت سازگاری" to "pick-soft", "کجا می‌بینید" to "pick-way")) {
            find(a.window.decorView, row).performClick()
            dialog(name).dismiss()
            settle()
        }
        find(a.window.decorView, "خروج از حساب").performClick()
        dialog("ask-out").dismiss()
    }

    @Test
    fun translating_and_when_it_fails() {
        link()
        val a = open()
        Live.set(Live.State.CONNECTING, null)
        assertTrue("توقف ترجمه" in page(a, "home-connecting"))
        Live.set(Live.State.READING, null)
        assertTrue("رفتن به بازی" in page(a, "home-reading"))
        for (d in listOf("0x80108b02 regist failed", "heartbeat timeout", "0x80108b10 in use", "Server shutting down")) {
            Live.set(Live.State.FAILED, d)
            val w = page(a, "home-failed-" + d.takeWhile { it != ' ' })
            assertTrue(w, "راهنمای رفع خطا" in w)
        }
        find(a.window.decorView, "راهنمای رفع خطا").performClick()
        dialog("fix")
    }

    @Test
    fun linking_step_by_step() {
        // (no native library here: the steps are drawn, nothing is searched)
        val lib = Chiaki::class.java.getDeclaredField("available\$delegate").apply { isAccessible = true }.get(null)
        lib.javaClass.getDeclaredField("_value").apply { isAccessible = true }.set(lib, true)
        val a = open()
        val l = app.vitranslator.phone.ui.Ps5Link(a) { a.rerender() }
        fun put(n: String, v: Any) = l.javaClass.getDeclaredField(n).apply { isAccessible = true }.set(l, v)
        put("searched", true)
        TvActivity::class.java.getDeclaredField("link").apply { isAccessible = true }.set(a, l)
        TvActivity::class.java.getDeclaredField("screen").apply { isAccessible = true }.set(a, "link")
        a.rerender()
        page(a, "link-1-psn")
        assertTrue("the remote is on the box to fill", a.window.decorView.findFocus() is EditText)
        Ps5.saveAccountId(ctx, java.util.Base64.getEncoder().encodeToString(ByteArray(8) { 7 }))
        put("searching", true)
        a.rerender()
        page(a, "link-2-searching")
        put("searching", false)
        a.rerender()
        page(a, "link-2-none")
        ctx.getSharedPreferences("ps5", 0).edit().putString("address", "192.168.1.20").putString("name", "PS5-Ali").commit()
        a.rerender()
        page(a, "link-3-pin")
        assertTrue("the remote is on the code", a.window.decorView.findFocus() is EditText)
        link()
        a.rerender()
        page(a, "link-done")
        assertTrue("تمام" in words(a.window.decorView.findFocus()))
    }

    @Test
    fun look_guide_support_and_the_permission() {
        link()
        val a = open()
        for (s in listOf("look", "help", "support", "allow")) {
            a.go(s)
            page(a, s)
        }
        a.go("home")
        page(a, "home-back")
    }

    @Test
    fun the_game_inside_the_app() {
        link()
        Live.set(Live.State.CONNECTING, null)
        val i = android.content.Intent(ctx, PlayActivity::class.java).putExtra("way", Way.STREAM)
        val c = Robolectric.buildActivity(PlayActivity::class.java, i).setup()
        val a = c.get()
        settle()
        shot(a.window.decorView, "play-connecting")
        Live.set(Live.State.READING, null)
        a.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent(0, android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        settle()
        shot(a.window.decorView, "play-panel")
        walk(a.window.decorView, "play-panel")
        // the buttons go away by themselves
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
        assertFalse(find(a.window.decorView, "بازگشت به بازی").isShown)
        // Back: first the buttons, then out
        val back = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK)
        a.onKeyDown(back.keyCode, back)
        assertFalse(a.isFinishing)
        a.onKeyDown(back.keyCode, back)
        assertTrue(a.isFinishing)
        c.pause().stop().destroy()
    }

    /** F219: another TV (or phone) took this login's place: why, in place of «buy a subscription», and the way back in */
    @Test
    fun a_login_that_ended_says_why() {
        val a = open()
        // (no key: nothing is asked of the real server here)
        gf.edit().remove("token").commit()
        val why = "با همین حساب روی یک تلویزیون دیگر وارد شده‌اید، برای همین این تلویزیون از حساب بیرون آمده است."
        app.vitranslator.phone.run.Sub.heard(ctx, 403, JSONObject().put("gone", JSONObject().put("text", why)))
        val k = app.vitranslator.phone.ui.Kit(a, true)
        val page = android.widget.FrameLayout(a).apply { setBackgroundColor(k.bg); addView(app.vitranslator.phone.ui.SubShop.view(a, k)) }
        a.setContentView(page)
        settle()
        shot(a.window.decorView, "login-ended-sub")
        assertTrue(words(page), why in words(page) && "ورود دوباره" in words(page) && "تازه کردن" !in words(page))
        var gone = false
        app.vitranslator.phone.ui.SubShop.gate(a, k, { gone = true }) { gone = true }
        val d = dialog("login-ended-start")
        assertTrue(why in words(d.window!!.decorView))
        find(d.window!!.decorView, "ورود دوباره").performClick()
        settle()
        assertTrue("the login screen, not the shop and not the game", a.isFinishing && !gone)
        assertEquals(LoginActivity::class.java.name, shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity.component!!.className)
        assertEquals(null, app.vitranslator.phone.run.Sub.gone)
        val l = Robolectric.buildActivity(LoginActivity::class.java, android.content.Intent().putExtra(LoginActivity.WHY, why)).setup().get()
        settle()
        shot(l.window.decorView, "login-ended")
        assertTrue(why in words(l.window.decorView))
    }

    @Test
    fun login_with_the_remote() {
        gf.edit().remove("token").commit()
        val a = Robolectric.buildActivity(LoginActivity::class.java).setup().get()
        settle()
        shot(a.window.decorView, "login")
        walk(a.window.decorView, "login")
        a.window.decorView.findFocus().performClick()
        settle()
        shot(a.window.decorView, "login-number")
        assertTrue("the remote is on the number", a.window.decorView.findFocus() is EditText)
        walk(a.window.decorView, "login-number")
    }

    /** a newer version: the first line of the choices, with the remote */
    @Test
    fun a_newer_version_is_offered_at_the_top() {
        link()
        fun put(k: String, v: Any?) = TvUpdate::class.java.getDeclaredField(k).apply { isAccessible = true }.set(null, v)
        put("found", TvUpdate.New("0.6.99", listOf("https://dl.gamefa.com/a.apk"), "0".repeat(64), 1))
        put("state", TvUpdate.State.FOUND)
        // (this version has asked already: the app for everyone, -PtvPublic, would ask the real server at once)
        app.vitranslator.phone.Updater.heard(ctx, "0.6.99")
        try {
            val a = open()
            val v = a.window.decorView
            page(a, "home-update")
            assertTrue("نسخهٔ 0.6.99؛ نصب" in words(v))
            assertTrue(find(v, "به‌روزرسانی").isFocusable)
        } finally {
            put("found", null)
            put("state", TvUpdate.State.NONE)
        }
    }

    /** 0.6.64: a version below min.json's "tvsolo": nothing but the update; not in the middle of a game, not when there is none newer */
    @Test
    fun too_old_a_version_is_not_used() {
        link()
        fun put(k: String, v: Any?) = TvUpdate::class.java.getDeclaredField(k).apply { isAccessible = true }.set(null, v)
        val kept = ctx.getSharedPreferences("updates", 0)
        put("found", TvUpdate.New("9.9.9", listOf("https://dl.gamefa.com/a.apk"), "0".repeat(64), 1))
        put("state", TvUpdate.State.FOUND)
        app.vitranslator.phone.Updater.heard(ctx, "9.9.9")
        TvUpdate.minJson = { """{"android":"0.0.1","tvsolo":"9.9.9","msg":""}""" }
        try {
            val a = open()
            val w = page(a, "locked")
            assertTrue(w, "به‌روزرسانی لازم است" in w && "نسخهٔ تازه 9.9.9" in w)
            assertFalse(w, "شروع ترجمه" in w || "پشتیبانی" in w)
            assertTrue("به‌روزرسانی" in words(a.window.decorView.findFocus()))
            a.go("support")
            assertTrue("به‌روزرسانی لازم است" in page(a, "locked"))
            for ((s, t) in listOf(TvUpdate.State.LOADING to "در حال دریافت", TvUpdate.State.BROKEN to "دریافت نشد")) {
                put("state", s)
                a.rerender()
                assertTrue(t in page(a, "locked-" + s.name.lowercase()))
            }
            put("state", TvUpdate.State.FOUND)
            a.go("home")
            Live.set(Live.State.READING, null)
            a.rerender()
            assertTrue("a game going on is not stopped", "توقف ترجمه" in page(a, "locked-playing"))
            Live.set(Live.State.IDLE, null)
            a.rerender()
            assertTrue("به‌روزرسانی لازم است" in words(a.window.decorView))
            put("state", TvUpdate.State.LATEST)
            a.rerender()
            assertTrue("nothing newer: it opens", "شروع ترجمه" in words(a.window.decorView))
            put("state", TvUpdate.State.NONE)
            assertEquals("the server's answer is kept", "9.9.9", kept.getString("force_min", ""))
            kept.edit().putString("force_min", app.vitranslator.phone.BuildConfig.VERSION_NAME).commit()
            a.rerender()
            assertTrue("this very version is new enough", "شروع ترجمه" in words(a.window.decorView))
        } finally {
            put("found", null)
            put("state", TvUpdate.State.NONE)
            kept.edit().clear().commit()
        }
    }

    /** #1619, #1711: the TV's own HDMI screen came over the game inside the app */
    @Test
    fun the_tv_took_the_screen() {
        assertTrue(Way.taken(Way.HDMI_INSIDE, finishing = false, home = false, sinceTuneMs = 900))
        assertTrue("F312: the TV's own screen, told as «the user leaves»", Way.taken(Way.HDMI_INSIDE, false, true, 2_500))
        assertFalse("Home was pressed", Way.taken(Way.HDMI_INSIDE, false, true, 9_000))
        assertFalse("left by the player", Way.taken(Way.HDMI_INSIDE, true, false, 900))
        assertFalse("played for a while", Way.taken(Way.HDMI_INSIDE, false, false, 60_000))
        assertFalse("nothing was opened", Way.taken(Way.HDMI_INSIDE, false, false, -1))
        assertFalse(Way.taken(Way.STREAM, false, false, 900))
        link()
        Way.setTaken(ctx, true)
        val a = open()
        assertTrue("نگذاشت تصویر HDMI" in page(a, "home-taken"))
        find(a.window.decorView, "با ریموت پلی").performClick()
        settle()
        assertFalse("نگذاشت تصویر HDMI" in words(a.window.decorView))
        assertFalse(Way.tookOver(ctx))
    }

    /** Android 8, the oldest it is for */
    @Test
    @Config(sdk = [26])
    fun the_first_screen_on_android_8() {
        link()
        page(open(), "home-android8")
    }

    private companion object {
        /** "English": "Persian", in the core's own files */
        val PHRASE = Regex("""("(?:[^"\\]|\\.)*")\s*:\s*("(?:[^"\\]|\\.)*")""")
    }

    @Test
    fun ways_by_what_the_device_has() {
        assertEquals(listOf(Way.STREAM), Way.possible(0))
        assertEquals(Way.STREAM, Way.of(Way.HDMI, 0))
        assertEquals(Way.HDMI, Way.of(null, 3))
        assertEquals(Way.HDMI_INSIDE, Way.of(Way.HDMI_INSIDE, 3))
        assertEquals(Way.HDMI, Way.of("old", 2))
    }
}
