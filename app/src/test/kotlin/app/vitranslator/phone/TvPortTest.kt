package app.vitranslator.phone

import app.vitranslator.phone.core.RustCore
import org.junit.Assert.assertEquals
import org.junit.Test

/** Support #1448, #1452: the TV page's usual port taken by another app; the port used last time goes first (the TV remembers it). */
class TvPortTest {
    @Test
    fun theUsualPortFirstThenTheOthers() {
        assertEquals(listOf(8791, 8795, 8796, 8797), RustCore.ports(8791))
        assertEquals(listOf(8795, 8791, 8796, 8797), RustCore.ports(8795))
    }
}
