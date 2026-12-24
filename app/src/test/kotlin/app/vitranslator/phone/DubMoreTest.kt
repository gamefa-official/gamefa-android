package app.vitranslator.phone

import app.vitranslator.phone.run.DubMore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F208 (owner 2026-12-23): the dub of the street's people and of everything, only for whoever turns it on */
class DubMoreTest {
    @Test
    fun whoIsOfTheStreet() {
        for (t in listOf("Local: Hey!", "Loca: Hey!", "Locak In Spanish: Hey!", "Tourtsts: Easy.", "Driver: Move!", "(ak ) Locals: Hey!", "Vagrants: Hey!"))
            assertTrue(t, DubMore.street(t))
        for (t in listOf("Taxi Driver: Hey!", "Cal: Hey!", "Lori: Hey!", "Lucia: the locals: no", "Hey there", "River: Hey!"))
            assertFalse(t, DubMore.street(t))
    }

    /** F226 (support #1547): in fast talk a line is left out only when it is really late */
    @Test
    fun fastTalkIsSaid() {
        assertFalse(DubMore.leaveOut(3, 2_500L, DubMore.STORY))
        assertFalse(DubMore.leaveOut(5, 5_900L, DubMore.STORY))
        assertTrue(DubMore.leaveOut(3, 6_100L, DubMore.STORY))
        assertFalse(DubMore.leaveOut(2, 14_000L, DubMore.STORY))
        assertTrue(DubMore.leaveOut(1, 15_100L, DubMore.STORY))
        assertTrue(DubMore.leaveOut(7, 0L, DubMore.STORY))
        assertTrue(DubMore.leaveOut(1, 8_100L, DubMore.STREET))
    }

    /** the default stays the story's characters: every other kind has its own switch, and nothing else is said */
    @Test
    fun whatALineIs() {
        assertEquals(DubMore.STORY, DubMore.kind("subtitles", "Jason: Okay.", "gta6"))
        assertEquals(DubMore.STREET, DubMore.kind("subtitles", "Locals: Okay.", "gta6"))
        assertEquals(DubMore.PLAIN, DubMore.kind("subtitles", "Okay then.", "gta6"))
        assertEquals(DubMore.PLAIN, DubMore.kind("subtitles", "Spanish: Okay then.", "gta6"))
        // (the other games' lines without a name were said before too)
        assertEquals(DubMore.STORY, DubMore.kind("subtitles", "Okay then.", "re9"))
        for (a in listOf("phone", "instructions", "mission_card", "help")) assertEquals(DubMore.TEXTS, DubMore.kind(a, "Go to the marina.", "gta6"))
        for (a in listOf("notices", "car_card")) assertEquals(null, DubMore.kind(a, "New message", "gta6"))
        assertEquals(setOf(DubMore.STREET, DubMore.PLAIN, DubMore.TEXTS), DubMore.KEYS.keys)
        assertEquals(3, DubMore.KEYS.values.toSet().size)
    }

    /** a line whose name was read late is not said twice */
    @Test
    fun nameReadLate() {
        val same = { a: String, b: String -> a == b }
        assertTrue(DubMore.same("Get in the car right now.", "Jason: Get in the car right now.", same))
        assertFalse(DubMore.same("Okay.", "Jason: Okay.", same))
        assertFalse(DubMore.same("Get in the car right now.", "Get in the car right now.", same))
    }

    /** the story's line never waits for the others, and is never left out for them */
    @Test
    fun theStoryFirst() {
        assertTrue(DubMore.joins(DubMore.STORY, listOf(DubMore.STREET, DubMore.STREET)))
        assertFalse(DubMore.joins(DubMore.STREET, listOf(DubMore.STORY)))
        assertTrue(DubMore.joins(DubMore.STREET, listOf(DubMore.STREET)))
        assertFalse(DubMore.joins(DubMore.TEXTS, listOf(DubMore.STREET)))
        assertTrue(DubMore.joins(DubMore.TEXTS, emptyList()))
        assertTrue(DubMore.late(DubMore.STREET) < DubMore.late(DubMore.STORY))
        // a goal is on the screen for minutes: read once
        assertTrue(DubMore.again(DubMore.TEXTS) >= 10 * 60_000L)
    }
}
