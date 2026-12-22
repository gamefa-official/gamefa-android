package app.vitranslator.phone

import app.vitranslator.phone.run.Offline
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.6.32 (owner 2026-12-22): the offline pack's message once for each version */
class OfflineTellTest {
    @Test
    fun onceForEachVersion() {
        assertTrue("the first one", Offline.tells(true, "vi-all-v2", ""))
        assertFalse("the same again", Offline.tells(true, "vi-all-v2", "vi-all-v2"))
        assertFalse("the version not said", Offline.tells(true, "", "vi-all-v2"))
        assertTrue("a new one", Offline.tells(true, "vi-all-v3", "vi-all-v2"))
        assertTrue("the player asked for it", Offline.tells(false, "vi-all-v2", "vi-all-v2"))
    }
}
