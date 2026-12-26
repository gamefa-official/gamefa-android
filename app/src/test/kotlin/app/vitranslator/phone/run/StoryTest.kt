package app.vitranslator.phone.run

import org.junit.Assert.assertEquals
import org.junit.Test

/** F254: the lines kept for «کجا بودم؟», and the words of a line. */
class StoryTest {
    private fun put(vararg l: Pair<String, Long>): List<String> {
        val a = ArrayList<Story.Seen>()
        for ((en, at) in l) Story.put(a, Story.Seen(en, "فارسی " + en.hashCode(), at))
        return a.map { it.en }
    }

    @Test
    fun `a line read again is kept once, the fuller one`() {
        assertEquals(listOf("Lucia: Okay if I pet 'em?", "Jason: Go ahead."), put("Lucia: Okay if I pet" to 1000L, "Lucia: Okay if I pet 'em?" to 1600L, "Lucia: Okay if I pet" to 2200L, "Jason: Go ahead." to 5000L))
    }

    @Test
    fun `the same words later in the story are another line`() {
        assertEquals(2, put("Jason: Let's go, we are late." to 1000L, "Jason: Let's go, we are late." to 200_000L).size)
    }

    @Test
    fun `no more than four hundred`() {
        val a = ArrayList<Story.Seen>()
        for (i in 0 until 900) Story.put(a, Story.Seen("Dutch: plan number $i is a very different plan about " + "abcdefghij"[i % 10].toString().repeat(8 + i % 7) + i, "ف$i", i * 100_000L))
        assertEquals(400, a.size)
    }

    @Test
    fun `the words of a line that can be tapped`() {
        fun words(s: String) = Words.places(s).map { s.substring(it) }
        assertEquals(listOf("I", "ain't", "goin", "no-one"), words("Arthur: I ain't goin' … no-one 1899!"))
   assertEquals(listOf("You", "said", "it"), words("You said it"))
        assertEquals(emptyList<String>(), words("Leon: ۱۲ 34"))
    }

    @Test
    fun `the practice asks the least known first`() {
        val all = (0 until 20).map { Words.Word("w$it", "w$it", "", "م", "", "", known = if (it < 5) 0 else 3) }
        val p = Words.practice(all, 10)
        assertEquals(10, p.size)
        assertEquals((0 until 5).map { "w$it" }.toSet(), p.take(5).map { it.w }.toSet())
    }
}
