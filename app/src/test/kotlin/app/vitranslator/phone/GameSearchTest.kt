package app.vitranslator.phone

import app.vitranslator.phone.ui.foundNames
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.6.80: forty-six games in one list, found by a piece of the name as players write it */
class GameSearchTest {
    private val names = listOf("Grand Theft Auto VI", "God of War Ragnarök", "God of War (2018)", "Resident Evil 4", "Resident Evil Village", "Red Dead Redemption 2", "Marvel's Spider-Man")
    private fun f(q: String) = foundNames(names, q).map { names[it] }

    @Test
    fun aGameIsFoundByAPieceOfItsName() {
        assertEquals(names, f(""))
        assertEquals(names, f("  "))
        assertEquals(listOf("God of War Ragnarök", "God of War (2018)"), f("god war"))
        assertEquals(listOf("God of War Ragnarök"), f("RAGNAROK"))
        assertEquals(listOf("Resident Evil 4"), f("evil ۴"))
        assertEquals(listOf("Red Dead Redemption 2"), f("rdr"))
        assertEquals(listOf("Grand Theft Auto VI"), f("gta"))
        assertEquals(listOf("Marvel's Spider-Man"), f("spider man"))
        assertEquals(emptyList<String>(), f("minecraft"))
    }
}
