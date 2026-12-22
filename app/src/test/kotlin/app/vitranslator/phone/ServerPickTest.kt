package app.vitranslator.phone

import app.vitranslator.phone.Gtr
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.6.37 (owner 2026-12-22): which of the two servers is used */
class ServerPickTest {
    private fun pick(c: String, now: String, ir: Int, cdn: Int, tr: Int) =
        Gtr.pick(c, now) { mapOf(Gtr.MAIN to ir, Gtr.BACKUP to cdn, Gtr.TURKEY to tr).getValue(it) }

    @Test
    fun the_choice_first_the_other_when_it_is_down() {
        assertEquals(Gtr.MAIN, pick("ir", Gtr.MAIN, 90, 200, 20))
        assertEquals(Gtr.TURKEY, pick("ir", Gtr.MAIN, -1, -1, 20))
        assertEquals(Gtr.BACKUP, pick("ir", Gtr.MAIN, -1, 200, 20))
        assertEquals(Gtr.TURKEY, pick("tr", Gtr.MAIN, 20, 200, 90))
        assertEquals(Gtr.MAIN, pick("tr", Gtr.TURKEY, 20, 200, -1))
        assertEquals(Gtr.TURKEY, pick("tr", Gtr.TURKEY, -1, -1, -1))
    }

    @Test
    fun by_itself_the_faster_one_without_going_back_and_forth() {
        assertEquals(Gtr.MAIN, pick("auto", Gtr.MAIN, 60, 200, 50))
        assertEquals(Gtr.TURKEY, pick("auto", Gtr.MAIN, 100, 200, 50))
        assertEquals(Gtr.TURKEY, pick("auto", Gtr.TURKEY, 60, 200, 55))
        assertEquals(Gtr.MAIN, pick("auto", Gtr.TURKEY, 50, 200, 60))
        assertEquals(Gtr.TURKEY, pick("auto", Gtr.MAIN, -1, -1, 300))
        assertEquals(Gtr.MAIN, pick("auto", Gtr.TURKEY, 300, 200, -1))
        assertEquals(Gtr.BACKUP, pick("auto", Gtr.MAIN, -1, 200, -1))
    }
}
