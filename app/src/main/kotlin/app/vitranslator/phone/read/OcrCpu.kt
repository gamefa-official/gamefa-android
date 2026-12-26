package app.vitranslator.phone.read

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Log
import java.io.File

/**
 * F235 (2026-12-24, a MiTV-AFMU0 on Android 12, 32-bit): the app closed as soon as a game started. Google's text library picks
 * its code by the processor's name, and gives every Cortex-A55 and later the dot product instructions, which are optional
 * there; this TV has none (SIGILL in libmlkit_google_ocr_pipeline.so). Where the name promises them and the processor does not
 * have them, the library is made to take it for a Cortex-A53 (native/jni/ocr-cpu.c): ordinary code, the same words read.
 * 0.6.65 (a TCL TV): the instruction is tried on every core, and an app that was once closed by it keeps to the plain code.
 * Every other device: one look at /proc/cpuinfo, nothing more.
 */
internal object OcrCpu {
    /** for the support report */
    @Volatile
    var state = "not looked at"
        private set

    fun start(ctx: Context) {
        state = try {
            when {
                Process.is64Bit() -> "64-bit, as it is"
                !named(File("/proc/cpuinfo").readText()) -> "32-bit, as it is"
                else -> {
                    System.loadLibrary("gf-ocr")
                    val closed = closedByIt(ctx)
                    if (!closed && dotWorks()) {
                        "32-bit, as it is (dot product tried on every core: works)"
                    } else {
                        System.loadLibrary("mlkit_google_ocr_pipeline")
                        val r = plain()
                        if (r == 1) "32-bit, read as a Cortex-A53 (" + (if (closed) "closed by it once" else "no dot product") + ")" else "32-bit, no dot product, NOT changed ($r)"
                    }
                }
            }
        } catch (e: Throwable) {
            Log.w("OcrCpu", "start", e)
            "failed: $e"
        }
        Log.i("OcrCpu", state)
    }

    /** was the app ever closed by an instruction this processor does not have? (kept: Android forgets old exits) */
    private fun closedByIt(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences("ocr_cpu", Context.MODE_PRIVATE)
        if (p.getBoolean("closed", false)) return true
        if (Build.VERSION.SDK_INT < 30) return false
        val exits = ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(ctx.packageName, 0, 10)
        return exits.any { illegal(it.reason, it.status) }.also { if (it) p.edit().putBoolean("closed", true).apply() }
    }

    /** a crash of native code (ApplicationExitInfo.REASON_CRASH_NATIVE) by signal 4, SIGILL */
    fun illegal(reason: Int, status: Int) = reason == 5 && status == 4

    /** the processor's name is one the library gives the optional instructions to: Cortex-A55, and A75 and later */
    fun named(cpuinfo: String): Boolean = Regex("(?m)^CPU part\\s*:\\s*0xd(05|0[a-e]|4.|8.)\\s*$").containsMatchIn(cpuinfo)

    /** 1: done; -1: the library is not loaded, -2: not as expected */
    private external fun plain(): Int

    private external fun dotWorks(): Boolean
}
