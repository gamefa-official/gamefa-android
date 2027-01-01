package app.vitranslator.phone

import app.vitranslator.phone.run.FloatSub
import app.vitranslator.phone.run.ScreenSource
import app.vitranslator.phone.run.TranslateService
import app.vitranslator.phone.ui.Setup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.6.91: this phone's own screen, read with the Persian over it. */
class PhoneScreenTest {
    @Test
    fun thePictureAskedOfAndroid() {
        assertEquals(Pair(2400, 1080), ScreenSource.scaled(2400, 1080))
        assertEquals(Pair(1080, 2400), ScreenSource.scaled(1080, 2400))
        // (a 1440p phone: 1080 lines, even numbers)
        assertEquals(Pair(2316, 1080), ScreenSource.scaled(3088, 1440))
        assertEquals(Pair(1600, 720), ScreenSource.scaled(1600, 720))
    }

    @Test
    fun theFailuresHaveTheirOwnWords() {
        for (d in listOf(TranslateService.SCREEN_ENDED, TranslateService.SCREEN_REFUSED)) assertTrue(d, "اندروید" in Setup.explain(d))
        assertTrue("کل صفحه" in Setup.fixSteps(TranslateService.SCREEN_ENDED, "phone"))
    }

    @Test
    fun whereTheSubtitleStands() {
        // over the game's line (from 0.70 of the picture down), never on it
        assertEquals(324, FloatSub.at("above", 1080).second)
        assertEquals(listOf("above", "top"), FloatSub.PLACES.map { it.first })
    }
}
