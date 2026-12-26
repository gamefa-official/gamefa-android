package app.vitranslator.phone.phone

import app.vitranslator.phone.read.OcrCpu
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F235: only a processor whose name promises the optional instructions is looked at more closely */
class OcrCpuTest {
    private fun info(vararg parts: String) =
        parts.joinToString("\n") { "processor\t: 0\nCPU implementer\t: 0x41\nCPU variant\t: 0x2\nCPU part\t: $it\nCPU revision\t: 0\n" }

    @Test
    fun `the TV that closed, and later processors`() {
        for (p in listOf("0xd05", "0xd0a", "0xd0b", "0xd0d", "0xd41", "0xd46")) assertTrue(p, OcrCpu.named(info(p)))
        assertTrue(OcrCpu.named(info("0xd03", "0xd05")))
    }

    @Test
    fun `older ones stay as they are`() {
        for (p in listOf("0xc07", "0xc0f", "0xd03", "0xd04", "0xd07", "0xd08", "0xd09")) assertFalse(p, OcrCpu.named(info(p)))
        assertFalse(OcrCpu.named(""))
    }

    @Test
    fun `closed by an instruction it does not have, and nothing else`() {
        assertTrue(OcrCpu.illegal(5, 4))
        assertFalse(OcrCpu.illegal(5, 11))
        assertFalse(OcrCpu.illegal(4, 4))
    }
}
