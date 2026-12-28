package app.vitranslator.phone

import app.vitranslator.phone.run.SaidOnce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F243 (owner 2026-12-25: "the dialogues must not be repeated twice"; support #1655); the same cases as the iPhone's and the PC's */
class SaidOnceTest {
    private fun same(a: String, b: String, fa: String = "", fb: String = "") = SaidOnce.same(a, fa, b, fb)

    @Test
    fun aLineReadAgain() {
        for ((a, b) in listOf(
            "Chase: See ya! Time for scritches!" to "Chase: See yal Time for scritehes!",
            // (some words read late: kept by the server as two lines, 2026-12-25)
            "Lucia: Okay if I pet" to "Lucia: Okay if I pet em",
            "Jason: We should get out of here before" to "Jason: We should get out of here before they come.",
            // (the name read late, or lost, or badly)
            "Get in the car right now." to "Jason: Get in the car right now.",
            "Jason: Get in the car right now." to "Get in the car right now.",
            "Lucla: Get in the car right now." to "Lucia: Get in the car right now.",
            "EESAME Jason: Get in the car right now." to "Jason: Get in the car right now.",
            // F288 (support #1863): two words read as one
            "and not to beat on my inmates." to "andnot to beat on my inmates. But here we are..",
        )) assertTrue("$a / $b", same(a, b))
        assertTrue(same("Cal: Yeah, alnght buddy boy", "Cal: Yeah alright, bud", "کال: آره، باشه رفیق", "کال: آره باشه رفیق"))
    }

    @Test
    fun anotherLine() {
        for ((a, b) in listOf(
            "Jason: Okay." to "Lucia: Okay.",
            "Okay." to "Jason: Okay.",
            "Jason: Let's get out of here." to "Lucia: Let's get out of here.",
            "Jason: No." to "Jason: No, wait for me at the car.",
            "Jason: Where is the money?" to "Jason: Who took the car?",
            "Jason: I told you" to "Jason: I told you we should have stayed at the marina tonight.",
        )) assertFalse("$a / $b", same(a, b))
        assertFalse(same("Jason: Come on.", "Lucia: Let's go!", "جیسون: بزن بریم دیگه", "لوسیا: بزن بریم دیگه"))
    }

    /** the game paused with a line on the screen: read for minutes, said once; said again later in the game: said */
    @Test
    fun aLineThatStays() {
        val s = SaidOnce()
        val en = "Jason: Get in the car right now."
        assertFalse(s.again(en, "", 0))
        s.add(en, "", 0)
        for (t in 5_000L..180_000L step 5_000L) assertTrue("at $t", s.again(en, "", t))
        assertFalse(s.again(en, "", 180_000L + 31_000L))
    }

    @Test
    fun theGamesTexts() {
        val s = SaidOnce(texts = true)
        s.add("Go to the marina.", "", 0)
        assertTrue(s.again("Go to the marlna.", "", 1000))
        assertFalse(s.again("Go to the marina with Lucia.", "", 1000))
    }

    @Test
    fun f279_two_speakers_read_as_one_line_are_two_lines() {
        val t = SaidOnce.turns(
            "Lucia: It's like a real kitchen, huh? Mia: You know, they say people spend more time in their kitchens",
            "لوسیا: انگار واقعاً یه آشپزخونه‌ست، نه؟ میا: می‌دونی، میگن آدما توی آشپزخونه وقت می‌گذرونن",
        )
        assertEquals(listOf("Lucia: It's like a real kitchen, huh?", "Mia: You know, they say people spend more time in their kitchens"), t.map { it.first })
        assertEquals("میا: می‌دونی، میگن آدما توی آشپزخونه وقت می‌گذرونن", t[1].second)
        assertEquals(1, SaidOnce.turns("Jason: Listen to me. The plan is this: we go in at night.", "جیسون: گوش کن. نقشه اینه: شب می‌ریم تو.").size)
        assertEquals(1, SaidOnce.turns("Mia: I figured it out. Lucia: You cannot go back.", "میا: فهمیدم چی شد، نمی‌تونی برگردی").size)
    }
}
