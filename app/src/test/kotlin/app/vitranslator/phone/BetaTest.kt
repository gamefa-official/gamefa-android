package app.vitranslator.phone

import app.vitranslator.phone.ui.About
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F236 (owner 2026-12-25): «نسخهٔ آزمایشی (بتا)». */
class BetaTest {
    @Test
    fun aBetaIsOfferedOnlyWhenNewerThanEveryonesVersion() {
        assertTrue(About.takeBeta("0.6.56", "0.6.57"))
        assertTrue(About.takeBeta("0.6.9", "0.6.10"))
        // finished (the same version for everyone now), closed, or older than what came out since
        assertFalse(About.takeBeta("0.6.57", "0.6.57"))
        assertFalse(About.takeBeta("0.6.58", "0.6.57"))
        assertFalse(About.takeBeta("0.6.56", ""))
    }

    @Test
    fun aDownloadedBetaThatWasTakenBackIsNotInstalled() {
        assertTrue(About.withdrawn("0.6.57", "0.6.56"))
        assertFalse(About.withdrawn("0.6.57", "0.6.57"))
        assertFalse(About.withdrawn("0.6.57", "0.6.58"))
        // no answer, or nothing downloaded: nothing thrown away
        assertFalse(About.withdrawn("0.6.57", ""))
        assertFalse(About.withdrawn("", "0.6.56"))
    }
}
