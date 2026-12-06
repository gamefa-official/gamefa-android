package app.vitranslator.phone.ui

import android.app.Activity
import android.content.pm.ActivityInfo

/**
 * gamefa (owner 2026-12-04: "back from the full-screen translation the app turned sideways; the app must always be
 * upright, unlike the full-screen translation, which is the player's choice"): the app is always portrait. Only the
 * full-screen views (translation, picture, a site's video) turn it, each counted in [held]; when the last one closes,
 * or the app comes back with none open (a view lost with its activity), it is upright again.
 */
object Orient {
    @JvmStatic var held = 0

    fun release(act: Activity) {
        held = (held - 1).coerceAtLeast(0)
        if (held == 0) act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    /** MainActivity.onCreate (a new activity has no full-screen view) and onResume */
    fun upright(act: Activity, fresh: Boolean = false) {
        if (fresh) held = 0
        if (held == 0 && act.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }
}
