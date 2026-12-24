package app.vitranslator.phone

import app.vitranslator.phone.core.RustCore
import org.junit.Assert.assertEquals
import org.junit.Test

/** Support #1448, #1452: the TV page's usual port taken by another app; the port used last time goes first (the TV remembers it). */
class TvPortTest {
    @Test
    fun theUsualPortFirstThenTheOthers() {
        assertEquals(listOf(8791, 8795, 8796, 8797), RustCore.ports(8791, true))
        assertEquals(listOf(8795, 8791, 8796, 8797), RustCore.ports(8795, true))
    }

    /** F234 (#1595): no TV connected: back to the usual port, the only one a Samsung TV asks at. */
    @Test
    fun withNoTvConnectedTheUsualPortComesFirstAgain() {
        assertEquals(listOf(8791, 8795, 8796, 8797), RustCore.ports(8795, false))
        assertEquals(listOf(8791, 8797, 8795, 8796), RustCore.ports(8797, false))
        assertEquals(listOf(8791, 8795, 8796, 8797), RustCore.ports(8791, false))
    }
}
