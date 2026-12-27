package app.vitranslator.phone

import app.vitranslator.phone.core.Line
import app.vitranslator.phone.run.Clip
import app.vitranslator.phone.run.ClipRing
import app.vitranslator.phone.run.ClipSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The last thirty seconds of the game (0.6.78). */
class ClipTest {
    private fun pic(ms: Long) = ClipRing.Pic(ByteArray(1), ms * 1000, ms % 1000 == 0L)

    @Test
    fun `the last half minute begins with a whole picture`() {
        val r = ClipRing(33_000_000)
        for (ms in 0L..100_050L step 50) r.add(pic(ms))
        val l = r.last(30_000_000)
        assertTrue(l.first().key)
        assertEquals(70_000_000L, l.first().us)
        assertEquals(100_050_000L, l.last().us)
    }

    @Test
    fun `a short game gives what there is, and a new clock begins again`() {
        val r = ClipRing(33_000_000)
        for (ms in 950L..5000L step 50) r.add(pic(ms))
        assertEquals(1_000_000L, r.last(30_000_000).first().us)
        r.add(pic(0))
        assertEquals(1, r.last(30_000_000).size)
        r.clear()
        assertTrue(r.last(30_000_000).isEmpty())
    }

    private fun tone(hz: Double, rate: Int, s: Double) = ShortArray((rate * s).toInt()) { (8000 * sin(2 * PI * hz * it / rate)).toInt().toShort() }

    /** how often it goes up through zero in a second */
    private fun hz(s: ShortArray, rate: Int): Double = (1 until s.size).count { s[it - 1] < 0 && s[it] >= 0 } * rate / s.size.toDouble()

    @Test
    fun `a voice said faster is shorter and keeps its pitch`() {
        val s = tone(220.0, 24000, 2.0)
        for (speed in listOf(1.15f, 1.4f, 1.7f)) {
            val f = ClipSound.faster(s, 24000, speed)
            assertEquals(2.0 / speed, f.size / 24000.0, 0.06)
            assertEquals(220.0, hz(f, 24000), 9.0)
            assertTrue(f.maxOf { abs(it.toInt()) } < 11000)
        }
        assertTrue(ClipSound.faster(s, 24000, 1f) === s)
    }

    @Test
    fun `the dub is laid where it was said, over the game's sound`() {
        val game = ShortArray(48000 * 2 * 3) { 1000 }
        ClipSound.lay(game, 2, 48000, tone(300.0, 24000, 1.0), 24000, 48000, 1f)
        assertEquals(1000, game[2 * 47999].toInt())
        val part = game.copyOfRange(2 * 48000, 2 * 96000).filterIndexed { i, _ -> i % 2 == 0 }.map { (it - 600).toShort() }.toShortArray()
        assertEquals(300.0, hz(part, 48000), 4.0)
        assertEquals(1000, game[2 * 96001].toInt())
        // (begun before the first picture, or longer than the film: no matter)
        ClipSound.lay(game, 2, 48000, tone(300.0, 24000, 1.0), 24000, -24000, 1f)
        ClipSound.lay(game, 2, 48000, tone(300.0, 24000, 1.0), 24000, 48000 * 3 - 100, 1f)
    }

    @Test
    fun `a line stays as long as it takes to read`() {
        assertEquals(2_500_000_000L, Clip.holdNs(Line(1, "subtitles", "Yes.", "بله.", 0)))
        assertEquals(8_000_000_000L, Clip.holdNs(Line(1, "subtitles", "x", "ی".repeat(200), 0)))
    }
}
