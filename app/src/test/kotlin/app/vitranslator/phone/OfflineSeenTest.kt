package app.vitranslator.phone

import app.vitranslator.phone.run.OfflineSeen
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.6.80 (owner 2026-12-27: "the lines players send kept too, our pack more complete day by day"): a line met with no internet goes to its own game's list. */
class OfflineSeenTest {
    @Test
    fun aLineGoesWithItsOwnGame() {
        val kept = listOf(OfflineSeen.mark("gta6", "One."), OfflineSeen.mark("rdr2", "Two."), OfflineSeen.mark("gta6", "Three."))
        assertEquals("gta6" to listOf("One.", "Three."), OfflineSeen.batch(kept, 500))
        assertEquals("rdr2" to listOf("rdr2\tTwo."), OfflineSeen.batch(kept.drop(1), 500))
        assertEquals(1, OfflineSeen.batch(kept, 1).second.size)
        assertEquals("gta6" to emptyList<String>(), OfflineSeen.batch(emptyList(), 500))
    }
}
