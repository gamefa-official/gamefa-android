package app.vitranslator.phone.xbox

import org.junit.Assert.assertEquals
import org.junit.Test

/** F273 (#1807): the phone's own hotspot is told from the networks Android names to apps. */
class OwnNetworkTest {
    @Test
    fun theHotspotIsItsOwn() {
        assertEquals(listOf("ap0"), XboxStream.ownOf(listOf("ap0"), listOf("rmnet_data1")))
        assertEquals("home Wi-Fi alone: as before", emptyList<String>(), XboxStream.ownOf(listOf("wlan0"), listOf("wlan0", "rmnet_data1")))
        assertEquals("both", listOf("swlan0"), XboxStream.ownOf(listOf("wlan0", "swlan0"), listOf("wlan0")))
        assertEquals(emptyList<String>(), XboxStream.ownOf(emptyList(), listOf("rmnet_data1")))
    }
}
