package app.vitranslator.phone.tv

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.util.Log

/**
 * Gamefa TV 1.0.17 (F216, support #1515, an Android 5 TV: "when I go to the HDMI input the TV's Wi-Fi turns off and the
 * connection is lost"): while the translations are over the game, the Wi-Fi is asked to stay on; and where the TV turns it
 * off all the same, with no cable in, it is turned on again. Android lets an app do that up to Android 9. Only a Wi-Fi that
 * was on, and not again and again: [TRIES] in a row at most (someone may have turned it off on purpose).
 */
class KeepWifi(ctx: Context) {
    private val app = ctx.applicationContext
    private val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var lock: WifiManager.WifiLock? = null
    private var wasOn = false
    private var tries = 0
    private var onSince = 0L
    private var lastLook = 0L

    fun start() {
        if (lock != null) return
        try {
            @Suppress("DEPRECATION")
            lock = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "gamefa-tv")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: RuntimeException) {
            Log.w("KeepWifi", "lock", e)
        }
    }

    fun stop() {
        try {
            lock?.release()
        } catch (ignored: RuntimeException) {
            // (never held)
        }
        lock = null
    }

    /** Called often by the overlay; looks every [EVERY_MS]. */
    fun look() {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastLook < EVERY_MS) return
        lastLook = now
        val w = wifi ?: return
        try {
            val on = w.isWifiEnabled
            if (on && onSince == 0L) onSince = now
            if (!on) onSince = 0L
            if (on) wasOn = true
            if (next(on, w.wifiState == WifiManager.WIFI_STATE_DISABLED, if (on) now - onSince else 0L, online())) {
                @Suppress("DEPRECATION")
                w.isWifiEnabled = true
            }
        } catch (e: RuntimeException) {
            Log.w("KeepWifi", "look", e)
            wasOn = false
        }
    }

    /** Turn it on now? ([onFor]: how long it has been on, ms) */
    private fun next(on: Boolean, off: Boolean, onFor: Long, online: Boolean): Boolean {
        if (on && onFor >= STEADY_MS) tries = 0
        if (!off || !wasOn || online || tries >= TRIES) return false
        tries++
        return true
    }

    @Suppress("DEPRECATION")
    private fun online(): Boolean = (app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.activeNetworkInfo?.isConnected == true

    private companion object {
        const val EVERY_MS = 3000L
        const val STEADY_MS = 60_000L
        const val TRIES = 4
    }
}
