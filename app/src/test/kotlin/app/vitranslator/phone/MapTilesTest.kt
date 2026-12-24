package app.vitranslator.phone

import app.vitranslator.phone.ui.MapTiles
import org.junit.Assert.assertEquals
import org.junit.Test

/** F222: a tile kept from before its map was repaired is asked again; the others never */
class MapTilesTest {
    @Test fun repaired() {
        val d = """{"game":"w3mists","title":"The Witcher 3: Isle of Mists","view":{"lat":83.9,"lng":-167.9,"zoom":11,"bg":"#868a82","tv":1798106400},"sections":[]}"""
        assertEquals(1798106400000L, MapTiles.at(d.toByteArray()))
        assertEquals(true, MapTiles.stale(1798106399000L, 1798106400000L))
        assertEquals(false, MapTiles.stale(1798106401000L, 1798106400000L))
        // (a map never repaired, a server that says nothing of it, no kept file)
        assertEquals(0L, MapTiles.at("""{"game":"gta6","view":{"lat":1}}""".toByteArray()))
        assertEquals(false, MapTiles.stale(1798106399000L, 0))
        assertEquals(false, MapTiles.stale(0, 1798106400000L))
    }
}
