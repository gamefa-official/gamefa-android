package app.vitranslator.phone.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.ps.VideoOut
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.run.TranslateService
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.Remote
import app.vitranslator.phone.ui.Setup

/**
 * The game inside this app, the Persian over it: Remote Play's own picture, or the TV's HDMI input played here. Back or OK shows
 * the buttons; Back again leaves, and the translation stops with it.
 */
class PlayActivity : Activity(), Live.Watcher {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var k: Kit
    private lateinit var page: GamePage
    private lateinit var panel: LinearLayout
    private lateinit var resume: TextView
    private lateinit var middle: TextView
    private var tv: TvView? = null
    private var way = Way.STREAM
    /** when the input was opened, and whether the player pressed Home since (Way.taken) */
    private var tunedAt = 0L
    private var home = false
    private val hidePanel = Runnable { panel(false) }
    /** Home pressed and not back for a minute: nobody is watching */
    private val left = Runnable { TranslateService.stop(applicationContext) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        way = intent.getStringExtra(WAY) ?: Way.STREAM
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        k = Kit(this, true)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val full = { FrameLayout.LayoutParams(-1, -1) }
        if (way == Way.HDMI_INSIDE) {
            tv = TvView(this).apply {
                isFocusable = false
                isFocusableInTouchMode = false
                setCallback(picture)
            }
            root.addView(tv, full())
        } else {
            root.addView(SurfaceView(this).apply {
                isFocusable = false
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) = Unit
                    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) {
                        said = "stream ${w}x$hh"
                        VideoOut.set(h.surface)
                    }
                    override fun surfaceDestroyed(h: SurfaceHolder) = VideoOut.clear(h.surface)
                })
            }, full())
        }
        page = GamePage(this, k)
        root.addView(page, full())
        middle = k.text("", k.base + 1f, k.text, k.bold).apply {
            gravity = Gravity.CENTER
            background = k.round(0xe614161c.toInt(), 14, k.line)
            setPadding(k.dp(28), k.dp(18), k.dp(28), k.dp(18))
            visibility = View.GONE
        }
        root.addView(middle, FrameLayout.LayoutParams(k.dp(620), -2, Gravity.CENTER).apply { bottomMargin = k.dp(60) })

        resume = k.button("بازگشت به بازی", primary = true) { panel(false) }
        val buttons = arrayListOf<View>(resume)
        if (way == Way.HDMI_INSIDE && Inputs.passthrough(this).size > 1) buttons += k.button("ورودی دیگر") { pickInput() }
        buttons += k.button("توقف و خروج") { leave() }
        panel = k.column(
            k.row(*buttons.toTypedArray(), gap = 12),
            k.muted("برای خروج دوباره «بازگشت» را بزنید", small = true).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(8), 0, 0) },
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = k.round(0xe614161c.toInt(), 14, k.line)
            setPadding(k.dp(22), k.dp(16), k.dp(22), k.dp(12))
            visibility = View.GONE
        }
        root.addView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = k.dp(30) })
        setContentView(root)
        Remote.watch(root)
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
    }

    override fun onStart() {
        super.onStart()
        main.removeCallbacks(left)
        home = false
        Overlay.covered = true
        page.start()
        Live.watch(this)
        changed()
        if (way == Way.HDMI_INSIDE) Way.input(this)?.let { tune(it) } ?: pickInput()
    }

    override fun onUserLeaveHint() {
        home = true
        super.onUserLeaveHint()
    }

    override fun onStop() {
        val since = if (tunedAt == 0L) -1 else android.os.SystemClock.elapsedRealtime() - tunedAt
        if (Way.taken(way, isFinishing, home, since)) {
            said = "left the screen by itself ${since} ms after the input was opened"
            Way.setTaken(this, true)
        }
        Live.unwatch(this)
        page.stop()
        // (only the app in front may play an input)
        tv?.reset()
        Overlay.covered = false
        if (!isFinishing) main.postDelayed(left, 60_000)
        super.onStop()
    }

    override fun onDestroy() {
        main.removeCallbacks(hidePanel)
        super.onDestroy()
    }

    override fun changed() {
        when (Live.state) {
            Live.State.READING -> if (way == Way.STREAM) middle.visibility = View.GONE
            // (stopped from elsewhere: nothing to see here)
            Live.State.IDLE -> if (!isFinishing) finish()
            Live.State.FAILED, Live.State.ENDED -> {
                middle.text = Setup.explain(Live.detail)
                middle.visibility = View.VISIBLE
                panel(true)
            }
            else -> if (way == Way.STREAM) {
                middle.text = "در حال وصل شدن به PS5…"
                middle.visibility = View.VISIBLE
            }
        }
    }

    private fun tune(h: Inputs.Hdmi) {
        Way.setInput(this, h.id)
        middle.visibility = View.GONE
        try {
            tv?.tune(h.id, TvContract.buildChannelUriForPassthroughInput(h.id))
            tunedAt = android.os.SystemClock.elapsedRealtime()
            said = "tuned ${h.label}"
        } catch (e: RuntimeException) {
            noPicture("refused " + e.javaClass.simpleName)
        }
    }

    private val picture = object : TvView.TvInputCallback() {
        override fun onConnectionFailed(inputId: String) = noPicture("connection failed")
        override fun onDisconnected(inputId: String) = noPicture("disconnected")
        override fun onVideoAvailable(inputId: String) {
            said = "picture"
            // (F274, #1809 "the picture is there, the sound is not": some TVs leave the input's sound off until told)
            try {
                tv?.setStreamVolume(1f)
            } catch (e: RuntimeException) {
                android.util.Log.w("Play", "volume", e)
            }
            middle.visibility = View.GONE
        }

        override fun onVideoUnavailable(inputId: String, reason: Int) {
            // (tuning and buffering pass by themselves; sound only is still the game)
            if (reason != TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING && reason != TvInputManager.VIDEO_UNAVAILABLE_REASON_BUFFERING &&
                reason != TvInputManager.VIDEO_UNAVAILABLE_REASON_AUDIO_ONLY) noPicture("no video $reason")
        }
    }

    private fun noPicture(why: String) {
        said = why
        middle.text = "تصویری از این ورودی نمی‌آید. PS5 روشن و به همین HDMI وصل باشد؛ اگر باز نیامد، در برنامه «بازی را کجا می‌بینید؟» را روی «داخل برنامه با ریموت پلی» بگذارید."
        middle.visibility = View.VISIBLE
        panel(true)
    }

    private fun pickInput() {
        val all = Inputs.passthrough(this)
        if (all.isEmpty()) return noPicture("no input")
        k.pick("PS5 به کدام ورودی وصل است؟", all.map { it.id to it.label }, Way.input(this)?.id ?: "", unit = "ورودی") { id -> all.firstOrNull { it.id == id }?.let { tune(it) } }
    }

    private fun panel(show: Boolean) {
        main.removeCallbacks(hidePanel)
        panel.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        resume.requestFocus()
        if (Live.state == Live.State.READING) main.postDelayed(hidePanel, PANEL_MS)
    }

    private fun back() {
        if (panel.visibility == View.VISIBLE) leave() else panel(true)
    }

    private fun leave() {
        TranslateService.stop(applicationContext)
        finish()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (panel.visibility == View.VISIBLE && Live.state == Live.State.READING) {
            main.removeCallbacks(hidePanel)
            main.postDelayed(hidePanel, PANEL_MS)
        }
        return super.dispatchKeyEvent(event)
    }

    @SuppressLint("GestureBackNavigation") // (Back as a key: Android 12 and older)
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.repeatCount == 0) back()
            return true
        }
        if (panel.visibility != View.VISIBLE && keyCode in KEYS) {
            panel(true)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        private const val WAY = "way"
        private const val PANEL_MS = 10_000L
        private val KEYS = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)

        /** for the support's report */
        @Volatile var said = "-"

        fun open(ctx: Context, way: String) = ctx.startActivity(Intent(ctx, PlayActivity::class.java).putExtra(WAY, way))
    }
}
