package app.vitranslator.phone.run

import app.vitranslator.phone.ui.PhoneTrCard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F246 (owner 2026-12-26): the phone's own translation: its words before and after, whom it is for, when it steps in. */
class PhoneTrTest {
    private val now = 1_800_000_000L

    @Test
    fun `what players say is said plainly first`() {
        for ((en, plain) in listOf(
            "Locals: What the fuck are you doing? No!" to "Locals: What are you doing? No!",
            "l'm gonna get outta here" to "I'm going to get out of here",
            "He ain't comin' back." to "He is not coming back.",
            "Lunatic motherfucker!" to "Lunatic bastard!",
            "Shut the fuck up!" to "Shut up!",
            "I got to find 'em" to "I got to find them",
            "You've gotta be fucking kidding me" to "You've got to be kidding me",
            "WE NEED TO LEAVE NOW" to "We need to leave now",
            "Jason: Move, move! Andrea: God damn it." to "Jason: Move, move! Andrea: Damn it.",
        )) assertEquals(plain, PhoneWords.plain(en))
    }

    @Test
    fun `a clean line is left as it is`() {
        for (s in listOf("Lucia: Open the van.", "Is this the class? It is a glass.", "Let's meet at the marina before the storm.", "Mr. Smith will see you.", "The assassin passed the bass.", "I shall ask."))
            assertEquals(s, PhoneWords.plain(s))
    }

    @Test
    fun `the light model comes by itself for whoever may use the app`() { // F251 (owner 2026-12-26)
        val t = 1_800_000_000_000L
        assertTrue(PhoneTr.fetchNow(on = true, mine = true, here = false, last = 0, now = t))
        assertFalse("it is here", PhoneTr.fetchNow(true, true, true, 0, t))
        assertFalse("the app's time is over: nothing of it", PhoneTr.fetchNow(true, false, false, 0, t))
        assertFalse("the player switched it off", PhoneTr.fetchNow(false, true, false, 0, t))
        assertFalse("just tried", PhoneTr.fetchNow(true, true, false, t - 60_000, t))
        assertTrue("tried ten minutes ago", PhoneTr.fetchNow(true, true, false, t - PhoneTr.FETCH_AGAIN_MS, t))
    }

    @Test
    fun `a line that stands still keeps its words`() { // F255 (#1740)
        var t = 1_000_000L
        val s = PhoneTr.Shown { t }
        assertEquals("الف", s.put("other", "I always wanted to meet a witcher!", "الف"))
        t += 400
        assertEquals("read with its spaces lost", "الف", s.of("other", "lalways wanted to meeta witcher!"))
        assertEquals("the light model's words don't take the strong one's place", "الف", s.put("other", "I always wanted to meet a witcher!", "ب"))
        assertEquals("a letter read otherwise", "الف", s.of("other", "I always wantod to meet a witcher!"))
        assertNull("another game", s.of("rdr2", "I always wanted to meet a witcher!"))
        s.put("other", "He can do it tomorrow", "ج")
        for (en in listOf("She can do it tomorrow", "He can't do it tomorrow", "He can do it tomorrow?", "He can do it")) assertNull(en, s.of("other", en))
        s.put("other", "Give me 20 dollars now", "د")
        assertNull(s.of("other", "Give me 50 dollars now"))
        assertNull(s.of("other", "Give me 20 dollars not"))
        t += PhoneTr.Shown.UP_MS
        assertNull("no longer up: only the same line itself", s.of("other", "I always wantod to meet a witcher!"))
        assertEquals("الف", s.of("other", "I always wanted to meet a witcher!"))
        t += PhoneTr.Shown.KEEP_MS
        assertNull("some minutes later it is made again", s.of("other", "I always wanted to meet a witcher!"))
    }

    @Test
    fun `a quick talk does not wait for the strong model`() { // F255 (#1740)
        assertTrue("its first line", PhoneTr.strongNow(busy = false, avg = 0, turn = 1))
        assertTrue(PhoneTr.strongNow(false, 817, 2))
        assertFalse("still at the line before", PhoneTr.strongNow(true, 817, 10))
        assertFalse("slower than the lines go", PhoneTr.strongNow(false, 2600, 3))
        assertTrue("tried again now and then", PhoneTr.strongNow(false, 2600, 20))
    }

    @Test
    fun `sentence by sentence`() {
        assertEquals(listOf("One pair.", "Go to the penthouse"), PhoneWords.sentences("One pair. Go to the penthouse"))
        assertEquals(listOf("Mr. Smith is here."), PhoneWords.sentences("Mr. Smith is here."))
    }

    @Test
    fun `its Persian is tidied, the names in Persian letters`() {
        val names = mapOf("Lucia" to "لوسیا")
        assertEquals("لوسیا: او می\u200cآید؟", PhoneWords.shown("Lucia: Is he coming?", "Lucia: او مي آيد?") { names[it] })
        assertEquals("خانه\u200cها", PhoneWords.shown("Houses here", "خانه ها"))
    }

    @Test
    fun `no ugly word, no made up line, no English`() {
        assertEquals("لعنتی", PhoneWords.shown("Damn!", "فاک"))
        for (bad in listOf("چه سکس خوبی", "This is English", "Roxy goes home و", "", "بله بله بله بله بله بله")) assertNull(bad, PhoneWords.shown("Some line here", bad))
        assertNull(PhoneWords.shown("Hi.", "سلام ".repeat(30)))
        // (words that only look like one)
        for (good in listOf("اکنون می\u200cرویم", "کسی این\u200cجا نیست", "دیکتاتور رفت", "کیرا متز")) assertNotNull(good, PhoneWords.shown("A line of the game", good))
    }

    @Test
    fun `the larger model gives its translation and nothing about it`() {
        assertEquals("بیا بریم.", PhoneWords.answer("Let's go.", "بیا بریم."))
        for (bad in listOf("**بیا بریم**", "ترجمه: بیا بریم.", "بیا بریم.\n(غیررسمی)\nیا: بریم", "(بیا بریم)")) assertNull(bad, PhoneWords.answer("Let's go.", bad))
        assertNotNull(PhoneWords.answer("Can you translate this?", "می\u200cتونی اینو ترجمه کنی؟"))
    }

    @Test
    fun `the names are in the line before the larger model sees it`() {
        assertEquals("آرتور مورگان: Dutchess and داچ", PhoneTr.named("Arthur Morgan: Dutchess and Dutch", mapOf("Arthur" to "آرتور", "Arthur Morgan" to "آرتور مورگان", "Dutch" to "داچ")))
    }

    /** (owner 2026-12-26: "when it is over nothing may be open, not even the phone's own translation"): `answer` asks Sub before
     *  any translation, the phone's too, and PhoneTr itself is open only while Sub is */
    @Test
    fun `open in the free hours and with a subscription, shut after them, without the internet too`() {
        fun s(j: String) = Sub.of(200, JSONObject(j), now)!!
        // 0.6.88: the member's subscription number, shown under the account; an older server does not tell it
        assertEquals(219872L, s("""{"ok":true,"required":true,"number":219872}""").number)
        assertEquals(0L, s("""{"ok":true,"required":true}""").number)
        assertTrue(s("""{"ok":true,"required":true,"until":${now + 86400}}""").active(now))
        val free = s("""{"ok":true,"required":true,"until":${now + 3600},"newcomer":{"until":${now + 3600},"start":${now - 60}}}""")
        assertTrue(free.active(now) && !free.active(now + 3601))
        val src = java.io.File("src/main/kotlin/app/vitranslator/phone/run")
        val answer = java.io.File(src, "Offline.kt").readText().substringAfter("private fun answer(body: String)")
        assertTrue(answer.indexOf("if (!Sub.allowed(ctx)) return subClosed(ctx)") in 0 until answer.indexOf("withPhone("))
        assertTrue("fun mine(ctx: Context): Boolean = Sub.allowed(ctx)" in java.io.File(src, "PhoneTr.kt").readText())
    }

    @Test
    fun `the server first, the phone at once only while it does not answer`() {
        PhoneTr.serverAnswered()
        assertEquals(PhoneTr.PATIENCE_MS, PhoneTr.patience(1000))
        PhoneTr.serverFailed(1000)
        assertEquals(0L, PhoneTr.patience(1000 + PhoneTr.DOWN_MS - 1))
        assertEquals(PhoneTr.PATIENCE_MS, PhoneTr.patience(1000 + PhoneTr.DOWN_MS))
        PhoneTr.serverFailed(1000)
        PhoneTr.serverAnswered()
        assertEquals(PhoneTr.PATIENCE_MS, PhoneTr.patience(1001))
    }

    @Test
    fun `its lines are known by their Persian, with the name or without`() {
        assertFalse(PhoneTr.made("لوسیا: بیا بریم."))
        PhoneTr.remember("لوشیا: بیا بریم.")
        assertTrue(PhoneTr.made("لوسیا: بیا بریم") && PhoneTr.made("بیا بریم.") && PhoneTr.made("یک خط دیگر\nلوسیا: بیا بریم"))
        assertFalse(PhoneTr.made("لوسیا: نه، بمون."))
    }

    @Test
    fun `which phones the strong model is for`() {
        assertNull(Gemma.cannot(true, 7400, false))
        assertNotNull(Gemma.cannot(true, 5600, false))
        assertNotNull(Gemma.cannot(false, 7400, false))
        assertNotNull(Gemma.cannot(true, 7400, true))
    }

    /** 0.6.87 (owner 2026-12-29: "a phone that can should not be held back"): the graphics chip, and back by itself */
    @Test
    fun `the strong model on the graphics chip or the processor`() {
        assertTrue(Gemma.way(0, 0, 0) && Gemma.way(0, 0, 2000) && Gemma.way(1, 700, 300))
        assertFalse(Gemma.way(Gemma.OFF, 0, 0) || Gemma.way(0, 2500, 0) || Gemma.way(0, 2500, 1500))
        assertTrue(Gemma.way(0, 1200, 1500))
        // (a crash in native code: never again in this version; closed by the player or an update: nothing; unknown: the second time)
        assertEquals(Gemma.OFF, Gemma.strikes(0, 5, false))
        assertEquals(Gemma.OFF, Gemma.strikes(0, 6, true))
        assertEquals(0, Gemma.strikes(0, 10, true))
        assertEquals(0, Gemma.strikes(0, 3, false))
        assertEquals(1, Gemma.strikes(0, 0, true))
        assertEquals(Gemma.OFF, Gemma.strikes(1, 3, true))
        // (it hung while loading and the player closed the app; closed after a few seconds it is nobody's fault)
        assertEquals(Gemma.OFF, Gemma.strikes(0, 10, true, 300_000))
        assertEquals(0, Gemma.strikes(0, 10, true, 20_000))
        assertEquals(0, Gemma.strikes(0, 10, false, 3_000_000))
        assertTrue(Gemma.sane("این چیه؟") && Gemma.sane("این چیست؟\n"))
        assertFalse(Gemma.sane("") || Gemma.sane("ااااااااا") || Gemma.sane("What is این چیه") || Gemma.sane("این چیه ".repeat(9)))
    }

    /** both are asked for in the manifest, as Google's guide says; without them the chip is not found on Android 12 and later */
    @Test
    fun `the manifest names the graphics chip's libraries`() {
        val m = java.io.File("src/main/AndroidManifest.xml").readText()
        for (l in listOf("libOpenCL.so", "libvndksupport.so")) assertTrue(Regex("uses-native-library android:name=\"$l\" android:required=\"false\"").containsMatchIn(m))
    }

    @Test
    fun `the player is told that gamefa's own is better`() {
        assertTrue("پایین‌تر" in PhoneTrCard.QUALITY && "هوش مصنوعی" in PhoneTrCard.QUALITY)
    }

    /** (0.6.68: seen here: ~790 MB written beside the model at its first load; in the app's own cache it would have been wiped each time) */
    @Test
    fun `what the strong model writes is kept with it and gone with it`() {
        val g = java.io.File("src/main/kotlin/app/vitranslator/phone/run/Gemma.kt").readText()
        assertTrue("cacheDir = cache.path" in g && "File(dir(ctx), if (chip) \"cache-gpu\" else \"cache\")" in g && "ctx.cacheDir" !in g && "dir(app).deleteRecursively()" in g)
    }
}
