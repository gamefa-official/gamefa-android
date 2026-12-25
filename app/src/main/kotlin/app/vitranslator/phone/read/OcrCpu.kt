package app.vitranslator.phone.read

import android.os.Process
import android.util.Log
import java.io.File

/**
 * F235 (2026-12-24, a MiTV-AFMU0 on Android 12, 32-bit): the app closed as soon as a game started. Google's text library picks
 * its code by the processor's name, and gives every Cortex-A55 and later the dot product instructions, which are optional
 * there; this TV has none (SIGILL in libmlkit_google_ocr_pipeline.so). Where the name promises them and the processor does not
 * have them, the library is made to take it for a Cortex-A53 (native/jni/ocr-cpu.c): ordinary code, the same words read.
 * Every other device: one look at /proc/cpuinfo, nothing more.
 */
internal object OcrCpu {
    /** for the support report */
    @Volatile
    var state = "not looked at"
        private set

    fun start() {
        state = try {
            when {
                Process.is64Bit() -> "64-bit, as it is"
                !named(File("/proc/cpuinfo").readText()) -> "32-bit, as it is"
                else -> {
                    System.loadLibrary("gf-ocr")
                    if (dotWorks()) {
                        "32-bit, as it is (dot product tried: works)"
                    } else {
                        System.loadLibrary("mlkit_google_ocr_pipeline")
                        val r = plain()
                        if (r == 1) "32-bit, read as a Cortex-A53 (no dot product)" else "32-bit, no dot product, NOT changed ($r)"
                    }
                }
            }
        } catch (e: Throwable) {
            Log.w("OcrCpu", "start", e)
            "failed: $e"
        }
        Log.i("OcrCpu", state)
    }

    /** the processor's name is one the library gives the optional instructions to: Cortex-A55, and A75 and later */
    fun named(cpuinfo: String): Boolean = Regex("(?m)^CPU part\\s*:\\s*0xd(05|0[a-e]|4.|8.)\\s*$").containsMatchIn(cpuinfo)

    /** 1: done; -1: the library is not loaded, -2: not as expected */
    private external fun plain(): Int

    private external fun dotWorks(): Boolean
}
