package app.vitranslator.phone

import app.vitranslator.phone.Gtr
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.6.37 (owner 2026-12-22): which of the two servers is used */
class ServerPickTest {
    private fun pick(c: String, now: String, ir: Int, cdn: Int, tr: Int, net: Int = -1, info: Int = -1) =
        Gtr.pick(c, now) { mapOf(Gtr.MAIN to ir, Gtr.BACKUP to cdn, Gtr.TURKEY to tr, Gtr.NET to net, Gtr.INFO to info).getValue(it) }

    /** 0.6.51 (owner 2026-12-23): app.diginoy.com and app2.diginoy.com, then app2.gamefa.net, the last app.gamefa.com */
    @Test
    fun the_third_address_when_neither_of_the_first_two_answers() {
        for (c in listOf("ir", "tr", "auto")) {
            assertEquals(Gtr.NET, pick(c, Gtr.MAIN, -1, 20, -1, 80))
            assertEquals(Gtr.BACKUP, pick(c, Gtr.MAIN, -1, 20, -1, -1))
            // (0.6.88, owner 2027-01-01) app.gamefa.info between them
            assertEquals(Gtr.INFO, pick(c, Gtr.MAIN, -1, 20, -1, -1, 80))
            assertEquals(Gtr.NET, pick(c, Gtr.INFO, -1, 20, -1, 90, 80))
            assertEquals(Gtr.MAIN, pick(c, Gtr.INFO, 90, 20, -1, -1, 80))
            // back by itself, as soon as one of the first two answers
            assertEquals(Gtr.MAIN, pick(c, Gtr.NET, 90, 20, -1, 20))
            assertEquals(Gtr.TURKEY, pick(c, Gtr.NET, -1, 20, 90, 20))
            // no internet at all: nothing changes
            assertEquals(Gtr.NET, pick(c, Gtr.NET, -1, -1, -1, -1))
        }
    }

    @Test
    fun the_choice_first_the_other_when_it_is_down() {
        assertEquals(Gtr.MAIN, pick("ir", Gtr.MAIN, 90, 200, 20))
        assertEquals(Gtr.TURKEY, pick("ir", Gtr.MAIN, -1, -1, 20))
        assertEquals(Gtr.TURKEY, pick("ir", Gtr.MAIN, -1, 200, 20))
        assertEquals(Gtr.BACKUP, pick("ir", Gtr.MAIN, -1, 200, -1))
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
