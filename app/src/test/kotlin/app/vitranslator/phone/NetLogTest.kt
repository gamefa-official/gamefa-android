package app.vitranslator.phone

import app.vitranslator.phone.run.NetLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** F223: the phone's network in the support report. */
class NetLogTest {
    @Test fun changesOnlyAndTheNewest() {
        NetLog.clear()
        NetLog.add("wifi, internet, -51dBm 5GHz 400Mbps", "1 wifi internet", "10:00:00")
        NetLog.add("wifi, internet, -58dBm 5GHz 300Mbps", "1 wifi internet", "10:00:05")
        NetLog.add("LOST", "lost", "10:01:00")
        NetLog.add("wifi, internet", "2 wifi internet", "10:01:20")
        assertEquals("10:00:00 wifi, internet, -51dBm 5GHz 400Mbps | 10:01:00 LOST | 10:01:20 wifi, internet | now, no Wi-Fi", NetLog.text())
        repeat(60) { NetLog.add("line $it", "n$it", "11:00:00") }
        assertEquals(25, NetLog.text().split(" | ").size)
        assertTrue(NetLog.text().contains("line 59") && !NetLog.text().contains("line 35 "))
        NetLog.clear()
    }

    @Test fun saysTheKind() {
        assertEquals("wifi+VPN", NetLog.kind(true, false, true, false))
        assertEquals("sim", NetLog.kind(false, true, false, false))
        assertEquals("other", NetLog.kind(false, false, false, false))
        assertEquals(", -80dBm WEAK 2.4GHz 24Mbps", NetLog.radio(-80, 2437, 24))
        assertEquals(", -45dBm 5GHz 866Mbps", NetLog.radio(-45, 5180, 866))
    }
}
