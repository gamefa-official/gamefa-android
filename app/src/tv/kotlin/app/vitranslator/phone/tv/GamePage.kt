package app.vitranslator.phone.tv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import app.vitranslator.phone.App
import app.vitranslator.phone.run.Dub
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.run.Offline
import app.vitranslator.phone.run.WrongGame
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.Setup
import app.vitranslator.phone.ui.showMode

/**
 * The Persian over the game: the core's TV page (the one the phone's app gives a TV), here from this very app on this TV, and a
 * small note in the corner while it connects, when it stops, and when the player has something to put right.
 */
@SuppressLint("ViewConstructor")
class GamePage(ctx: Context, k: Kit) : FrameLayout(ctx), Live.Watcher {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    /** (not «url»: inside the web view that is its own) */
    private var address: String? = null
    private var on = false
    private var died = 0
    private val note: TextView
    private var noteUntil = 0L
    private var told = ""

    /** the page says so at every answer it gets */
    @Volatile private var aliveAt = 0L
    @Volatile private var pinged = false

    private val tick = object : Runnable {
        override fun run() {
            look()
            main.postDelayed(this, 1000)
        }
    }

    init {
        note = k.text("", k.base - 3f, Color.WHITE, k.bold).apply {
            background = k.round(0xd914161c.toInt(), 9, k.line)
            setPadding(k.dp(14), k.dp(7), k.dp(14), k.dp(7))
            maxWidth = k.dp(420)
            visibility = View.GONE
        }
        addView(note, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.RIGHT).apply {
            topMargin = k.dp(27)
            rightMargin = k.dp(40)
        })
    }

    fun start() {
        if (on) return
        on = true
        Live.watch(this)
        load()
        main.post(tick)
        changed()
    }

    fun stop() {
        on = false
        Live.unwatch(this)
        main.removeCallbacksAndMessages(null)
        web?.let { removeView(it); it.destroy() }
        web = null
        address = null
    }

    private fun load() {
        Thread {
            // (null while the page's server is still starting)
            val u = try { App.core.localViewerUrl() } catch (e: Exception) { null }
            main.post {
                if (!on) return@post
                if (u == null) {
                    said = "no address yet"
                    main.postDelayed({ if (on && address == null) load() }, 1000)
                    return@post
                }
                address = u
                val w = web ?: make() ?: return@post
                w.loadUrl(u)
            }
        }.start()
    }

    private fun make(): WebView? {
        val w = try {
            page()
        } catch (e: Throwable) {
            // (no web engine on this TV, or it is being updated)
            Log.w(TAG, "web engine", e)
            said = "no web engine: " + e.javaClass.simpleName
            say("موتور وب این تلویزیون باز نشد. «Android System WebView» را از Google Play به‌روز کنید.", 60_000)
            return null
        }
        web = w
        addView(w, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        return w
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun page() = WebView(context).apply {
        setBackgroundColor(Color.TRANSPARENT)
        isFocusable = false
        isFocusableInTouchMode = false
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            // (at the sizes the page asks for, not the TV's own text size)
            textZoom = 100
            minimumFontSize = 1
            minimumLogicalFontSize = 1
        }
        webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, req: WebResourceRequest, error: WebResourceError) {
                if (!req.isForMainFrame || view !== web) return
                said = "error ${error.errorCode}"
                view.loadUrl("about:blank")
                address = null
                main.postDelayed({ if (on && address == null) load() }, 2000)
            }

            override fun onPageFinished(view: WebView, u: String) {
                if (u.startsWith("http")) said = "open"
            }

            // (a TV low on memory closes the web engine: made again, a little later each time; left alone it takes the app with it)
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                val crashed = detail.didCrash()
                main.post {
                    if (view !== web) return@post
                    died++
                    said = "web engine gone $died, crashed=$crashed"
                    Log.w(TAG, said)
                    removeView(view)
                    view.destroy()
                    web = null
                    address = null
                    main.postDelayed({ if (on && address == null) load() }, minOf(60_000L, 3000L * died))
                }
                return true
            }

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) = req.url.toString() != address
        }
        addJavascriptInterface(object {
            @JavascriptInterface
            fun alive() {
                aliveAt = SystemClock.elapsedRealtime()
                pinged = true
            }
        }, "VITTV")
    }

    private fun look() {
        val now = SystemClock.elapsedRealtime()
        // («فقط دوبله»: the page rests)
        val v = if (showMode(context) == "dub") View.INVISIBLE else View.VISIBLE
        web?.let { if (it.visibility != v) it.visibility = v }
        // (it has gone quiet though the app is well: opened again)
        if (v == View.VISIBLE && pinged && now - aliveAt > QUIET_MS && isShown) {
            pinged = false
            said = "quiet, opened again"
            address = null
            load()
        }
        if (Live.state == Live.State.READING) {
            val wrong = WrongGame.shown(Offline.game)
            if (wrong != null) once("wrong" + wrong.game, "⚠ " + wrong.text + " در برنامهٔ گیمفا «بازی شما» را درست کنید.", 25_000)
            else if (Dub.on && Dub.noNames) once("names", "دوبله صدا ندارد، چون زیرنویس بازی نام گوینده ندارد. در بازی: Settings › Subtitles › «Speaker Names» را روشن کنید.", 25_000)
        }
        if (noteUntil != 0L && now > noteUntil) {
            noteUntil = 0L
            note.visibility = View.GONE
        }
    }

    private fun once(what: String, s: String, ms: Long) {
        if (told == what) return
        told = what
        say(s, ms)
    }

    private fun say(s: String, ms: Long) {
        note.text = app.vitranslator.phone.ps.Ps5.say(s)
        note.visibility = View.VISIBLE
        noteUntil = SystemClock.elapsedRealtime() + ms
    }

    override fun changed() {
        when (Live.state) {
            Live.State.STARTING, Live.State.CONNECTING -> say("گیمفا: در حال وصل شدن به PS5…", 120_000)
            Live.State.READING -> say(if (Live.cantDisplay) "PS5 این صفحه را برای ریموت پلی نشان نمی‌دهد؛ به بازی برگردید." else "✓ گیمفا روشن است", if (Live.cantDisplay) 20_000 else 4000)
            Live.State.FAILED, Live.State.ENDED -> say("ترجمه متوقف شد. " + Setup.explain(Live.detail) + " (برنامهٔ گیمفا را باز کنید.)", STOPPED_MS)
            Live.State.IDLE -> note.visibility = View.GONE
        }
    }

    companion object {
        private const val TAG = "GamePage"
        private const val QUIET_MS = 20_000L
        /** why it stopped stays over the game this long */
        const val STOPPED_MS = 45_000L

        /** for the support's report */
        @Volatile var said = "-"
    }
}
