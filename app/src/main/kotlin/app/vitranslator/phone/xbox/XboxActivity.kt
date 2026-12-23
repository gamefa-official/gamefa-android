package app.vitranslator.phone.xbox

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.window.OnBackInvokedDispatcher
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.App
import app.vitranslator.phone.Lang
import app.vitranslator.phone.R
import app.vitranslator.phone.read.BitmapFrame
import app.vitranslator.phone.run.TranslateService
import app.vitranslator.phone.ui.clearOfSystemBars

/**
 * Xbox: Microsoft's own Remote Play web player, in the app, signed in by the user there. While it
 * plays, the app copies the page's picture about 4 times a second (PixelCopy of this window) for
 * text recognition. If the copies come out black (the video drawn where a copy of the window
 * can't see it), it offers to capture this app's screen instead (MediaProjection), which Android
 * asks the user to allow.
 */
class XboxActivity : Activity() {
    private lateinit var web: WebView

    /**
     * gamefa (owner 2026-11-22: the Xbox in the app): the Persian subtitle in a black strip under the player -
     * not over it, the player's picture is what is read - in the look chosen under «ظاهر زیرنویس»
     */
    private lateinit var sub: TextView
    private val subThread = HandlerThread("xbox-sub").apply { start() }
    private val subH = Handler(subThread.looper)
    private var subId = -1L
    private var subAt = 0L
    private var subSize = 0f
    private val subPoll = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            val all = try {
                app.vitranslator.phone.App.core.lines(8)
            } catch (e: Exception) {
                emptyList()
            }
            val l = all.lastOrNull { it.translated.isNotBlank() && it.dialogue }
            main.post {
                if (isDestroyed) return@post
                val t = System.currentTimeMillis()
                val me = this@XboxActivity
                if (l != null && l.id != subId) {
                    subId = l.id
                    subAt = t
                    val styled = app.vitranslator.phone.ui.SubStyle.styled(me, l.original, l.translated.replace("🎮", ""))
                    if (big != null && sub.text.isNotEmpty() && app.vitranslator.phone.ui.SubStyle.before(me)) bigBefore?.text = sub.text
                    sub.text = styled
                }
                if (t - subAt > 12_000 + 1000L * app.vitranslator.phone.ui.SubStyle.stay(me)) sub.text = ""
                big?.let { b ->
                    b.text = sub.text
                    b.textSize = app.vitranslator.phone.ui.SubStyle.size(me)
                    b.typeface = app.vitranslator.phone.ui.SubStyle.face(me)
                    b.setTextColor(app.vitranslator.phone.ui.SubStyle.color(me))
                    if (sub.text.isEmpty()) bigBefore?.text = ""
                    bigHint?.visibility = if (subId < 0) View.VISIBLE else View.GONE
                }
                val sz = app.vitranslator.phone.ui.SubStyle.size(me) * 0.7f
                if (sz != subSize) {
                    subSize = sz
                    sub.textSize = sz
                }
                sub.typeface = app.vitranslator.phone.ui.SubStyle.face(me)
                sub.setTextColor(app.vitranslator.phone.ui.SubStyle.color(me))
            }
            subH.postDelayed(this, 300)
        }
    }
    private lateinit var status: TextView
    private lateinit var fallback: Button
    /** 0.4.74: the black full-screen subtitle over the player (null when closed) */
    private var big: TextView? = null
    private var bigBefore: TextView? = null
    private var bigHint: TextView? = null
    private var bigDialog: android.app.Dialog? = null
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("xbox-capture").apply { start() }
    private val capture = Handler(thread.looper)
    private var bitmap: Bitmap? = null
    private var running = false
    private var black = 0
    private var setupOnly = false

    @Volatile
    private var loaded = false

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Lang.wrap(base))
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // (the stream stops with the screen: it stays on while the player is open)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        web = WebView(this)
        web.setBackgroundColor(Color.BLACK)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            // Microsoft's player is made for desktop browsers: a phone's is sent to the Xbox app
            userAgentString = DESKTOP_UA
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                loaded = true
                // gamefa 0.4.89 (owner 2026-11-25: "for less delay the Xbox video quality lower"): the stream asked as a
                // phone's (720p, not the desktop's 1080p): less to send and to decode. The player's page asks for the
                // stream in a POST to …/sessions/{home,cloud}/play with settings.osName; it is set to "android".
                view.evaluateJavascript(LOW_RES_JS, null)
                applySound()
            }

            // sign-in and the player stay in here; anything else is opened by the phone's browser
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host ?: return true
                if (ALLOWED.any { host == it || host.endsWith(".$it") }) return false
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, request.url))
                } catch (ignored: Exception) {
                    // (no browser)
                }
                return true
            }
        }

        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(0x99000000.toInt())
            setPadding(16, 8, 16, 8)
            textSize = 12f
        }
        fallback = Button(this).apply {
            text = getString(R.string.xbox_capture_screen)
            visibility = View.GONE
            setOnClickListener { askProjection() }
        }
        // 0.4.74 (owner 2026-11-24: "the full-screen subtitle with a black background on the Xbox too; if there is a
        // problem the players report it"): a black screen with the Persian, as the PS5's, over the player; the player
        // keeps playing under it and its own window is still what is copied (PixelCopy reads this window's surface,
        // not the screen). Not with «ضبط صفحه»: that copies the screen, which would be black.
        val fullBtn = Button(this).apply {
            text = "زیرنویس تمام‌صفحه"
            setOnClickListener { openBig() }
        }
        // gamefa 0.4.89 (owner 2026-11-25: "Xbox with the TV: the phone sends the subtitle to the TV with its screen off"):
        // Android stops Microsoft's player when the screen really goes off, so the screen goes black and as dark as it
        // can, while the player keeps playing under it and is still read (as with «زیرنویس تمام‌صفحه»). A touch wakes it.
        val darkBtn = Button(this).apply {
            text = "صفحهٔ تاریک (تلویزیون)"
            setOnClickListener { openDark() }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(status)
            addView(fallback)
            addView(fullBtn)
            addView(darkBtn)
        }
        // (the bar is under the player, not over it: the copies are of the player alone, so the app
        // never reads its own words)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        sub = TextView(this).apply {
            setBackgroundColor(Color.BLACK)
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            setPadding(24, 8, 24, 8)
            minLines = 2
            setLineSpacing(0f, 1.15f)
        }
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(sub, LinearLayout.LayoutParams(-1, -2))
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        root.clearOfSystemBars()
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
        if (savedInstanceState == null) web.loadUrl(URL) else web.restoreState(savedInstanceState)
        // (opened from Setup only to sign in and choose the console: nothing is read or translated)
        setupOnly = intent.getBooleanExtra(EXTRA_SETUP, false)
        if (setupOnly) status.text = getString(R.string.xbox_setup_status) else TranslateService.start(this, TranslateService.Source.XBOX)
        if (setupOnly) sub.visibility = View.GONE else subH.post(subPoll)
        if (setupOnly) fullBtn.visibility = View.GONE
        if (setupOnly) darkBtn.visibility = View.GONE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        // (changed in «بازی» meanwhile: applied when the player is back)
        if (loaded) applySound()
        running = true
        if (!setupOnly) capture.post(tick)
    }

    override fun onPause() {
        running = false
        capture.removeCallbacks(tick)
        web.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        bigDialog?.dismiss()
        running = false
        thread.quitSafely()
        subH.removeCallbacksAndMessages(null)
        subThread.quitSafely()
        web.destroy()
        super.onDestroy()
    }

    /** 0.4.74: the black full-screen subtitle; ✕ or Back closes it. */
    private fun openBig() {
        if (TranslateService.projecting) {
            android.widget.Toast.makeText(this, "روی این گوشی تصویر ایکس‌باکس با «ضبط صفحه» خوانده می‌شود و زیرنویس تمام‌صفحه ممکن نیست؛ زیرنویس همین زیر تصویر می‌ماند.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val d = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        fun tv(size: Float, alpha: Int) = TextView(this).apply {
            textSize = size
            setTextColor(Color.argb(alpha, 255, 255, 255))
            gravity = android.view.Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            setLineSpacing(0f, 1.25f)
            setPadding(48, 8, 48, 8)
        }
        val before = tv(18f, 110)
        val now = tv(30f, 255)
        val hint = tv(18f, 200).apply {
            text = "زیرنویس فارسی بازی این‌جا، وسط صفحه، می‌آید. تصویر ایکس‌باکس پشت این صفحه پخش می‌شود و خوانده می‌شود.\nاگر چند ثانیه بعد از حرف زدن شخصیت‌ها چیزی نیامد، ✕ را بزنید و از «پشتیبانی» › «درباره برنامه» › «پشتیبانی» خبر بدهید."
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            addView(hint)
            addView(before)
            addView(now)
        }
        val close = TextView(this).apply {
            text = "✕"
            textSize = 22f
            setTextColor(Color.argb(110, 255, 255, 255))
            setPadding(36, 24, 36, 24)
            setOnClickListener { d.dismiss() }
        }
        d.setContentView(android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(col, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(close, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.RIGHT))
        })
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        d.setOnDismissListener {
            big = null
            bigBefore = null
            bigHint = null
            bigDialog = null
        }
        big = now
        bigBefore = before
        bigHint = hint
        bigDialog = d
        now.text = sub.text
        d.show()
    }

    /** «صفحهٔ تاریک»: a black window at the lowest brightness over the player (still read); a touch or Back closes it. */
    private fun openDark() {
        if (TranslateService.projecting) {
            android.widget.Toast.makeText(this, "روی این گوشی تصویر ایکس‌باکس با «ضبط صفحه» خوانده می‌شود و صفحهٔ تاریک ممکن نیست؛ روشنایی گوشی را کم کنید.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val d = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val hint = TextView(this).apply {
            text = "صفحهٔ گوشی تاریک است؛ زیرنویس روی تلویزیون می‌آید.\nبرای برگشتن، صفحه را لمس کنید."
            setTextColor(Color.argb(70, 255, 255, 255))
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
        }
        d.setContentView(android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(hint, android.widget.FrameLayout.LayoutParams(-1, -2, android.view.Gravity.CENTER))
            setOnClickListener { d.dismiss() }
        })
        d.window?.let { w ->
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            w.attributes = w.attributes.apply { screenBrightness = 0.01f }
        }
        // (the hint fades away after a few seconds: the screen all black)
        main.postDelayed({ hint.visibility = View.INVISIBLE }, 6000)
        d.show()
    }

    /** Back: the player's page back, else leave. */
    private fun back() {
        if (web.canGoBack()) web.goBack() else finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && Build.VERSION.SDK_INT < 33) {
            back()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /** One copy of the page's picture, then the next a quarter of a second later. */
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            if (TranslateService.projecting) {
                // (MediaProjection gives the frames now)
                capture.postDelayed(this, 1000)
                return
            }
            val loc = IntArray(2)
            web.getLocationInWindow(loc)
            val w = web.width
            val h = web.height
            if (w <= 0 || h <= 0) {
                capture.postDelayed(this, PERIOD_MS)
                return
            }
            val b = bitmap?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap = it }
            try {
                PixelCopy.request(window, Rect(loc[0], loc[1], loc[0] + w, loc[1] + h), b, { result ->
                    if (result == PixelCopy.SUCCESS) {
                        noteBlack(isBlack(b))
                        App.reader?.offer(BitmapFrame(b))
                        val r = App.reader
                        if (r != null) main.post { status.text = getString(R.string.xbox_status, r.read, r.frameSize) }
                    }
                    if (running) capture.postDelayed(this, PERIOD_MS)
                }, capture)
            } catch (e: IllegalArgumentException) {
                // (the window isn't drawn yet)
                capture.postDelayed(this, PERIOD_MS)
            }
        }
    }

    /**
     * After ~10 s of black copies of a loaded page, offer to capture the screen instead (the video
     * is drawn where PixelCopy can't see it); a picture again takes the offer back.
     */
    private fun noteBlack(isBlack: Boolean) {
        if (!loaded) return
        if (!isBlack) {
            if (black >= BLACK_FRAMES) main.post { fallback.visibility = View.GONE }
            black = 0
            return
        }
        if (++black == BLACK_FRAMES) main.post { fallback.visibility = View.VISIBLE }
    }

    private fun askProjection() {
        val pm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(pm.createScreenCaptureIntent(), REQ_PROJECTION)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PROJECTION && resultCode == RESULT_OK && data != null) {
            val loc = IntArray(2)
            web.getLocationOnScreen(loc)
            TranslateService.project(this, resultCode, data, Rect(loc[0], loc[1], loc[0] + web.width, loc[1] + web.height))
            fallback.visibility = View.GONE
        }
    }

    /**
     * 0.5.9 (a player: "with Xbox the game's sound comes from the phone"): the Xbox keeps its own sound on the TV, so
     * the player's copy on the phone is muted unless «صدای بازی روی گوشی (Xbox)» is on (off by default).
     */
    private fun applySound() {
        val on = app.vitranslator.phone.ui.xboxAudioOn(this)
        web.evaluateJavascript("window.__gfMute=" + (if (on) "false" else "true") + ";" + MUTE_JS, null)
    }

    companion object {
        const val URL = "https://play.xbox.com/remoteplay"
        private const val PERIOD_MS = 250L
        private const val REQ_PROJECTION = 1
        private const val BLACK_FRAMES = 40
        private val ALLOWED = listOf(
            "xbox.com", "live.com", "microsoft.com", "microsoftonline.com", "msftauth.net", "msauth.net",
            "live.net", "xboxlive.com", "gssv-play-prod.xboxlive.com", "akamaized.net", "msecnd.net",
        )

        /** Every audio and video element of the player muted (or not) by window.__gfMute, checked every half second (the stream's are made later). */
        const val MUTE_JS = """(function(){
  function apply(){ try { document.querySelectorAll('audio,video').forEach(function(e){ var m = !!window.__gfMute; if (e.muted !== m) e.muted = m; }); } catch (e) {} }
  apply();
  if (window.__gfMuteTimer) return;
  window.__gfMuteTimer = setInterval(apply, 500);
})();"""

        /** A current desktop Edge, which the player supports. */
        /** The stream asked as a phone's (720p): settings.osName of the play request set to "android", once per page. */
        const val LOW_RES_JS = """(function(){
  if (window.__gfLowRes) return; window.__gfLowRes = true;
  var f = window.fetch;
  window.fetch = function(input, init) {
    try {
      var url = typeof input === 'string' ? input : (input && input.url) || '';
      if (/\/sessions\/(home|cloud)\/play/.test(url) && init && typeof init.body === 'string') {
        var b = JSON.parse(init.body);
        if (b && b.settings) { b.settings.osName = 'android'; init.body = JSON.stringify(b); }
      }
    } catch (e) {}
    return f.apply(this, arguments);
  };
})();"""

        const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/142.0.0.0 Safari/537.36 Edg/142.0.0.0"

        /** Every 64th pixel dark: a copy with no video in it. */
        fun isBlack(b: Bitmap): Boolean {
            val w = b.width
            val h = b.height
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val p = b.getPixel(x, y)
                    if ((p shr 16 and 255) + (p shr 8 and 255) + (p and 255) > 48) return false
                    x += 64
                }
                y += 64
            }
            return true
        }

        private const val EXTRA_SETUP = "setup"

        /** The player, to play and translate. */
        fun open(c: Context) {
            c.startActivity(Intent(c, XboxActivity::class.java))
        }

        /** The player only to sign in and choose the console (Setup): nothing is read. */
        fun openForSetup(c: Context) {
            c.startActivity(Intent(c, XboxActivity::class.java).putExtra(EXTRA_SETUP, true))
        }

        /**
         * Signed in to Microsoft in the player, as far as the app can tell: Microsoft's sign-in keeps
         * its "stay signed in" cookies on login.live.com (the player itself keeps its session in its
         * own storage, which the app can't read).
         */
        fun signedIn(): Boolean {
            val c = android.webkit.CookieManager.getInstance().getCookie("https://login.live.com") ?: return false
            return listOf("MSPAuth", "WLSSC", "ESTSAUTHPERSISTENT").any { c.contains("$it=") }
        }

        /** Forget the Microsoft sign-in and the player's saved session (cookies and its storage). */
        fun signOut() {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.CookieManager.getInstance().flush()
            android.webkit.WebStorage.getInstance().deleteAllData()
        }
    }
}
