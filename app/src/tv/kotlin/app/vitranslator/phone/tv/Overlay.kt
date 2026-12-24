package app.vitranslator.phone.tv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.WindowManager
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.ui.Kit

/**
 * The Persian over the TV's HDMI input: a see-through window over everything, which the remote's keys go past. There while the
 * game is being translated (TranslateService keeps the app going), a little longer when it stopped, to say why.
 */
@SuppressLint("StaticFieldLeak") // (the application's own context)
object Overlay : Live.Watcher {
    private val main = Handler(Looper.getMainLooper())
    private var page: GamePage? = null
    private var windows: WindowManager? = null
    private var wifi: KeepWifi? = null
    private var app: Context? = null
    private var stoppedAt = 0L

    /** this app's own screens are in front: nothing over them */
    var covered = false
        set(v) {
            field = v
            look()
        }

    val shown get() = page != null
    /** the TV said it is allowed and refused the window all the same */
    var refused = "no"
        private set

    private val tick = object : Runnable {
        override fun run() {
            look()
            if (page != null) main.postDelayed(this, 500)
        }
    }

    /** false: this TV refused the window */
    fun show(ctx: Context): Boolean {
        if (page != null) return true
        val c = ctx.applicationContext
        if (!Settings.canDrawOverlays(c)) return false
        val wm = c.getSystemService(WindowManager::class.java)
        val p = GamePage(c, Kit(c, true))
        // From Android 12 a window that lets touches through may not be more than 80% solid (the game would be seen through the
        // letters): there it takes them. A TV has none; the remote's keys go to the input under it (not focusable).
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            (if (Build.VERSION.SDK_INT < 31) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0)
        try {
            wm.addView(p, WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT))
        } catch (e: RuntimeException) {
            Log.w("Overlay", "refused", e)
            refused = e.javaClass.simpleName + " " + (e.message ?: "").take(80)
            return false
        }
        app = c
        windows = wm
        page = p
        stoppedAt = 0L
        wifi = KeepWifi(c).also { it.start() }
        Live.watch(this)
        p.start()
        main.removeCallbacks(tick)
        main.post(tick)
        return true
    }

    fun hide() {
        main.removeCallbacks(tick)
        Live.unwatch(this)
        wifi?.stop()
        wifi = null
        val p = page ?: return
        page = null
        p.stop()
        try {
            windows?.removeView(p)
        } catch (e: IllegalArgumentException) {
            // (gone already)
        }
    }

    override fun changed() {
        when (Live.state) {
            Live.State.IDLE -> hide()
            Live.State.FAILED, Live.State.ENDED -> if (stoppedAt == 0L) stoppedAt = SystemClock.elapsedRealtime()
            else -> stoppedAt = 0L
        }
    }

    private fun look() {
        val p = page ?: return
        if (stoppedAt != 0L && SystemClock.elapsedRealtime() - stoppedAt > GamePage.STOPPED_MS) return hide()
        // (a TV that tells which input is on the screen: not over its home screen and the other apps)
        val v = if (covered || app?.let { Inputs.current(it.contentResolver) } == "") View.INVISIBLE else View.VISIBLE
        if (p.visibility != v) p.visibility = v
        wifi?.look()
    }
}
