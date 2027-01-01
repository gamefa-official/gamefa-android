package app.vitranslator.phone.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import app.vitranslator.phone.BuildConfig
import app.vitranslator.phone.R
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * gamefa (owner 2026-11-21): the app's bottom menu - home (gamefa.com), the member's profile,
 * private messages and the translator. Home and profile are the site itself in a WebView;
 * messages are drawn here from gft-app-login's msg routes (the member's key, POST, no cache);
 * the translator is the original screen, shown when its item is picked. Also the update banner.
 */
class Shell(private val act: Activity, private val k: Kit, private val translator: View) {
    val view: LinearLayout
    private val panes = FrameLayout(act)
    private val nav = LinearLayout(act)
    private val banner = LinearLayout(act)
    /** gamefa (owner 2026-11-21): a message from gamefa to the players of some versions (gtr /notices) */
    private val notice = LinearLayout(act)
    private val badge = TextView(act)
    private val items = LinkedHashMap<String, LinearLayout>()
    private val prefs = act.getSharedPreferences("gamefa", Activity.MODE_PRIVATE)
    private var web: WebView? = null
    private var progress: ProgressBar? = null
    private var messages: Messages? = null
    private var groups: Groups? = null
    private var guide: ScrollView? = null
    private var guidePanel: GuidePanel? = null
    private var map: MapPane? = null
    private var beforeMap = "translator"

    /** owner 2026-11-23: the guide tab: its four buttons (درباره, PS5, ایکس‌باکس, تلویزیون) over the part shown */
    private var guideBox: LinearLayout? = null

    /** The guide tab, at the section whose title starts with [prefix], in its part (the PS5's top when none). */
    fun openGuide(prefix: String) {
        show("guide")
        val g = guide ?: return
        val p = guidePanel ?: return
        val found = p.find(prefix)
        p.show(found?.first ?: "ps5")
        p.open(prefix)
        g.postDelayed({
            val v = found?.second
            var y = 0
            var c: View? = v
            while (c != null && c !== p.view) {
                y += c.top
                c = c.parent as? View
            }
            g.smoothScrollTo(0, if (v != null) maxOf(0, y - k.dp(8)) else 0)
        }, 150)
    }
    private var about: About? = null
    private var cur = ""
    /** while the screen is built: a tab with a web engine is opened after the first frame */
    private var building = false
    /** owner 2026-11-21: the profile's own menu, drawn by the app (not the site's); the tab before it */
    private var profileMenu: ScrollView? = null
    private var menuOpen = false
    private var beforeProfile = "home"
    /** the address a menu item opened (back there = the menu again) */
    private var menuPage = ""
    private var loaded = ""
    private var updateAsked = false
    private val main = Handler(Looper.getMainLooper())

    init {
        banner.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(RED)
            setPadding(k.dp(14), k.dp(8), k.dp(14), k.dp(8))
            visibility = View.GONE
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        nav.apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(k.panel)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(k.dp(4), k.dp(5), k.dp(4), k.dp(5))
        }
        // owner 2026-11-22: «منو» first from the right, then «سایت» (was «خانه»: the last page seen there), and
        // «درباره» with «راهنما» in one tab («درباره» on top)
        // owner 2026-12-05: «پیام‌ها» into «منو» (its unread count there, and a dot on «منو»), five fixed tabs
        // with «زیرنویس» in the middle
        add("profile", "منو", R.drawable.ic_menu)
        add("home", "سایت", R.drawable.ic_home)
        add("translator", "زیرنویس", R.drawable.ic_translator)
        // gamefa 0.4.91 (owner 2026-11-27: "the map in the fixed bar, between «زیرنویس» and «راهنما»"): a pane as the
        // others (the last game chosen opens by itself), the bottom menu staying under it
        add("map", "نقشه", R.drawable.ic_globe)
        // 0.5.14 (owner 2026-12-05): the tab is called «پشتیبانی» (the guides, the questions and the support message)
        add("guide", "پشتیبانی", R.drawable.ic_help)
        panes.addView(translator, FrameLayout.LayoutParams(-1, -1))
        view = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(k.bg)
            addView(banner, LinearLayout.LayoutParams(-1, -2))
            addView(notice, LinearLayout.LayoutParams(-1, -2))
            addView(panes, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(View(act).apply { setBackgroundColor(k.line) }, LinearLayout.LayoutParams(-1, k.dp(1)))
            addView(nav, LinearLayout.LayoutParams(-1, -2))
        }
        // 0.6.25 (crash reports: "Main thread stuck 5 s" in WebView's own start, Shell.webView <- Shell.<init>, on weak
        // phones and TVs): the bar and the tab come first; the site's or the map's web engine, slow to start the first
        // time, only after the first frame is drawn
        building = true
        show((prefs.getString("nav", "home") ?: "home").let { if (it == "about") "guide" else it })
        building = false
    }

    private fun add(id: String, label: String, icon: Int) {
        val ic = k.icon(icon, k.muted, 24)
        val tx = k.text(label, k.base - 2.5f, k.muted, k.bold).apply { gravity = Gravity.CENTER }
        val box = FrameLayout(act).apply { addView(ic, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }
        if (id == "profile") {
            badge.apply {
                textSize = 10f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(RED); cornerRadius = k.dp(9).toFloat(); setStroke(k.dp(1), Color.WHITE) }
                setPadding(k.dp(5), 0, k.dp(5), 0)
                visibility = View.GONE
            }
            box.addView(badge, FrameLayout.LayoutParams(-2, k.dp(17), Gravity.TOP or Gravity.END).apply { marginEnd = k.dp(18) })
        }
        val item = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, k.dp(6), 0, k.dp(6))
            addView(box, LinearLayout.LayoutParams(-1, k.dp(26)))
            addView(tx)
            setOnClickListener { show(id) }
            tag = Pair(ic, tx)
        }
        items[id] = item
        nav.addView(item, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = k.dp(2); marginEnd = k.dp(2) })
    }

    fun show(id: String) {
        // 0.6.31: «پشتیبانی» › «اشتراک» (from the message that a subscription is needed)
        if (id == "sub") {
            show("guide")
            guidePanel?.show("sub")
            guide?.post { guide?.scrollTo(0, 0) }
            return
        }
        // «درباره» is the top of the «راهنما» tab now
        if (id == "about") {
            show("guide")
            guidePanel?.show("about")
            guide?.post { guide?.smoothScrollTo(0, 0) }
            return
        }
        if (id == cur && id != "profile") return
        // owner 2026-11-21: «پروفایل» again closes its menu (back to where the player was); on a page
        // opened from the menu, it brings the menu back
        if (id == "profile" && cur == "profile") {
            if (menuOpen) show(beforeProfile.takeIf { it != "profile" } ?: "home") else profile()
            return
        }
        // owner 2026-11-21: the translator (GTA VI's own words, swearing included) only after the player
        // says they are 18 or older; asked once, kept on the phone
        if (id == "translator" && !prefs.getBoolean("age18", false)) {
            android.app.AlertDialog.Builder(act)
                .setTitle("تأیید سن")
                .setMessage("GTA VI بازی مخصوص بزرگسالان (۱۸+) است و زیرنویس و دوبلهٔ آن حرف‌های بی‌ادبانه و صحنه‌های خشن دارد.\n\nآیا ۱۸ سال یا بیشتر دارید؟")
                .setPositiveButton("بله، ۱۸ سال یا بیشتر دارم") { _, _ ->
                    prefs.edit().putBoolean("age18", true).apply()
                    show("translator")
                }
                // (at start, with «زیرنویس» last open: the home page instead of an empty screen)
                .setNegativeButton("نه") { _, _ -> if (cur.isEmpty() || cur == "translator") show("home") }
                .setCancelable(false)
                .show()
            return
        }
        // (messages are a page of the menu: the tab before them stays the one to go back to)
        if (id == "profile" && cur != "messages" && cur != "groups") beforeProfile = cur.ifEmpty { "home" }
        if (id == "map" && cur != "map") beforeMap = cur.ifEmpty { "translator" }
        if (id != "profile") menuOpen = false
        profileMenu?.visibility = View.GONE
        cur = id
        prefs.edit().putString("nav", id).apply()
        for ((key, item) in items) {
            @Suppress("UNCHECKED_CAST")
            val pair = item.tag as Pair<ImageView, TextView>
            val (ic, tx) = pair
            val color = if (key == id || (key == "profile" && (id == "messages" || id == "groups"))) Color.WHITE else k.muted
            ic.setImageDrawable(k.tinted(iconOf(key), color, 24))
            tx.setTextColor(color)
            item.background = if (color == Color.WHITE) k.brand(12) else null
        }
        translator.visibility = if (id == "translator") View.VISIBLE else View.GONE
        web?.parent?.let { (it as View).visibility = if (id == "home") View.VISIBLE else View.GONE }
        messages?.view?.visibility = if (id == "messages") View.VISIBLE else View.GONE
        groups?.view?.visibility = if (id == "groups") View.VISIBLE else View.GONE
        guideBox?.visibility = if (id == "guide") View.VISIBLE else View.GONE
        map?.web?.visibility = if (id == "map") View.VISIBLE else View.GONE
        when (id) {
            "map" -> {
                if (building) {
                    panes.post { if (cur == "map" && map == null) show("map") }
                } else {
                    if (map == null) map = MapPane(act).also { panes.addView(it.web, FrameLayout.LayoutParams(-1, -1)) }
                    map?.web?.visibility = View.VISIBLE
                }
            }
            "home" -> if (building) panes.post { if (cur == "home") openSite() } else openSite()
            "profile" -> profile()
            "guide" -> {
                if (guide == null) {
                    val a = aboutPanel()
                    val g = GuidePanel(act as Host)
                    guidePanel = g
                    // owner 2026-11-23: four parts, one at a time («درباره» first: the version and the update)
                    g.aboutView = a.content()
                    g.supportView = a.supportCol
                    g.moreView = a.moreCol
                    g.newsView = a.newsCol
                    g.subView = a.subCol
                    g.onShow = { id ->
                        if (id == "news") a.loadNews()
                        if (id == "sub") SubShop.load(act)
                    }
                    g.refresh()
                    val sv = k.seenBar(ScrollView(act)).apply {
                        setBackgroundColor(k.bg)
                        addView(g.view, FrameLayout.LayoutParams(-1, -2))
                    }
                    guide = sv
                    guideBox = LinearLayout(act).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundColor(k.bg)
                        addView(g.strip { sv.scrollTo(0, 0) }, LinearLayout.LayoutParams(-1, -2))
                        addView(View(act).apply { setBackgroundColor(k.line) }, LinearLayout.LayoutParams(-1, k.dp(1)))
                        addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
                    }
                    panes.addView(guideBox, FrameLayout.LayoutParams(-1, -1))
                }
                guideBox?.visibility = View.VISIBLE
                // 0.5.16 (owner 2026-12-06): «پشتیبانی» opens on «درباره برنامه» › «اطلاعات» (a guide link then opens its own part)
                guidePanel?.show("about")
                guide?.scrollTo(0, 0)
                me()
            }
            "messages" -> {
                if (messages == null) messages = Messages(act, k) { Gamefa.logout(act) }.also { panes.addView(it.view, FrameLayout.LayoutParams(-1, -1)) }
                messages?.view?.visibility = View.VISIBLE
                messages?.list()
            }
            // 0.5.2 (owner 2026-12-05): the site's groups drawn here, like the messages
            "groups" -> {
                if (groups == null) groups = Groups(act, k) { Gamefa.logout(act) }.also { panes.addView(it.view, FrameLayout.LayoutParams(-1, -1)) }
                groups?.view?.visibility = View.VISIBLE
                groups?.list()
            }
        }
    }

    private fun iconOf(id: String) = when (id) {
        "home" -> R.drawable.ic_home
        "profile" -> R.drawable.ic_menu
        "messages" -> R.drawable.ic_message
        "guide" -> R.drawable.ic_help
        "map" -> R.drawable.ic_globe
        else -> R.drawable.ic_translator
    }

    // ---- the site (home, profile)

    @SuppressLint("SetJavaScriptEnabled")
    private fun webView(): WebView {
        web?.let { return it }
        val w = WebView(act).apply {
            setBackgroundColor(k.bg)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString + " " + Gamefa.AGENT
            // gamefa (owner 2026-11-21: "things spill out of the frame in posts, e.g. «گیمفا را در گوگل دنبال کنید»"):
            // Android's WebView enlarges every font by the phone's own font size (130% on many phones) and
            // the site is laid out in pixels, so text spilled out of its buttons. The site at its own size,
            // with its viewport tag honoured, as in the phone's browser.
            settings.textZoom = 100
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(false)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            SiteTheme.follow(act, k.dark)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    // owner 2026-11-22: the last page seen (in «سایت» or from the menu), for the next start
                    if (url.startsWith(Gamefa.SITE)) prefs.edit().putString("site_last", url).apply()
                    // nothing wider than the screen (a wide embed or table scrolls inside itself instead)
                    view.evaluateJavascript("(function(){var s=document.createElement('style');s.textContent='html,body{max-width:100%;overflow-x:clip}';document.head&&document.head.appendChild(s)})()", null)
                    // F245: a guest's page while the app is logged in: the site is asked for the login, and the page read again
                    if (SiteLogin.ours(url)) view.evaluateJavascript(SiteLogin.MEMBER_JS) { r ->
                        if (web !== view || view.url != url || (r != "true" && r != "false")) return@evaluateJavascript
                        when (site.page(r == "true", Gamefa.token(act), now())) {
                            SiteLogin.Step.RELOAD -> view.reload()
                            SiteLogin.Step.ASK -> siteLogin { if (it && view.url == url) view.reload() }
                            SiteLogin.Step.NOTHING -> {}
                        }
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    val host = u.host ?: ""
                    // F245: the site's login page, asked for by a link or a page: the app's own login instead (its form only when refused)
                    if (request.isForMainFrame && SiteLogin.isLogin(u.toString()) && site.mayAsk(Gamefa.token(act), now())) {
                        val to = SiteLogin.target(u.toString()).ifEmpty { view.url?.takeIf { SiteLogin.ours(it) && !SiteLogin.isLogin(it) } ?: (Gamefa.SITE + "/") }
                        siteLogin { ok -> if (!ok) view.loadUrl(u.toString()) else if (to == view.url) view.reload() else view.loadUrl(to) }
                        return true
                    }
                    if ((u.scheme == "https" || u.scheme == "http") && (host == "gamefa.com" || host.endsWith(".gamefa.com"))) return false
                    try {
                        act.startActivity(Intent(Intent.ACTION_VIEW, u))
                    } catch (e: Exception) {
                        // nothing opens it
                    }
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, p: Int) {
                    // (inside apply, a bare "progress" is the WebView's own)
                    this@Shell.progress?.progress = p
                    this@Shell.progress?.visibility = if (p in 1..99) View.VISIBLE else View.GONE
                }

                // 0.4.38 (owner 2026-11-22: "the app is always upright; only the full-screen subtitle, or a
                // video of the site made full screen, turns sideways"): a video's full-screen button shows
                // it over the whole app, sideways; back (or its own button) returns upright
                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    if (videoView != null) {
                        callback.onCustomViewHidden()
                        return
                    }
                    videoView = view
                    videoDone = callback
                    view.setBackgroundColor(Color.BLACK)
                    (act.window.decorView as ViewGroup).addView(view, FrameLayout.LayoutParams(-1, -1))
                    if (android.os.Build.VERSION.SDK_INT >= 30) act.window.insetsController?.let {
                        it.hide(android.view.WindowInsets.Type.systemBars())
                        it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    }
                    Orient.held++
                    act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }

                override fun onHideCustomView() {
                    endVideo()
                }

                // F300: the profile's picture, a comment's: the phone's own chooser
                override fun onShowFileChooser(view: WebView, back: android.webkit.ValueCallback<Array<android.net.Uri>>, params: FileChooserParams): Boolean =
                    SiteFile.ask(act, back, params)
            }
        }
        val bar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(RED)
            visibility = View.GONE
        }
        progress = bar
        val frame = FrameLayout(act).apply {
            addView(w, FrameLayout.LayoutParams(-1, -1))
            addView(bar, FrameLayout.LayoutParams(-1, k.dp(3), Gravity.TOP))
        }
        panes.addView(frame, FrameLayout.LayoutParams(-1, -1))
        web = w
        return w
    }

    /** F245: the app's login on the site inside it */
    private val site = SiteLogin()
    private fun now() = android.os.SystemClock.elapsedRealtime()

    /** the site asked for the login by the app's key; [then] on the main thread, true when the web view is logged in now */
    private fun siteLogin(then: (Boolean) -> Unit) {
        val token = Gamefa.token(act)
        site.asked(now())
        progress?.let { it.progress = 8; it.visibility = View.VISIBLE }
        Thread {
            val r = SiteLogin.ask(token)
            main.post {
                if (web == null || act.isFinishing || Gamefa.token(act) != token) return@post
                progress?.visibility = View.GONE
                site.answered(r)
                if (r != null) SiteLogin.wanted(act, false)
                then(r == true)
            }
        }.start()
    }

    /**
     * owner 2026-11-22 ("«سایت» only opens the app's browser"): the browser as it is - the page the menu or
     * the site itself last went to; only when it has shown nothing yet (a fresh start), the last page seen.
     */
    private fun openSite() {
        val w = web
        if (w == null || w.url.isNullOrEmpty()) open(siteLast()) else (w.parent as View).visibility = View.VISIBLE
    }

    /** the last page seen in the app's browser, or the home page */
    private fun siteLast() = (prefs.getString("site_last", "") ?: "").takeIf { it.startsWith(Gamefa.SITE) } ?: (Gamefa.SITE + "/")

    private fun open(url: String) {
        val w = webView()
        (w.parent as View).visibility = View.VISIBLE
        // (already there: the page as it is, scrolled where it was)
        if (w.url?.trimEnd('/') == url.trimEnd('/')) {
            loaded = url
            return
        }
        if (loaded != url) {
            loaded = url
            // gamefa (gft-app-login 1.2.0): not logged in on the site yet -> the app's key logs a plain member in, then on to the page
            // (F245: also after a new login in the app, for the same member on the site)
            if ((!SiteLogin.hasCookie() || SiteLogin.isWanted(act)) && site.mayAsk(Gamefa.token(act), now())) {
                siteLogin { if (loaded == url) w.loadUrl(url) else if (it) w.reload() }
            } else {
                w.loadUrl(url)
            }
        }
    }

    /**
     * gamefa (owner 2026-11-21: "the profile menu as the app's own, not a new menu like the site's; its items
     * are known"): the site's account menu (theme gft_display_account_menu) drawn by the app; an item opens
     * its page of the site, «پیام‌ها» the app's own messages. «پروفایل» again closes it.
     */
    private fun profile() {
        menuOpen = true
        web?.parent?.let { (it as View).visibility = View.GONE }
        val m = profileMenu ?: k.seenBar(ScrollView(act)).apply { setBackgroundColor(k.bg) }.also {
            profileMenu = it
            panes.addView(it, FrameLayout.LayoutParams(-1, -1))
        }
        m.removeAllViews()
        val base = (prefs.getString("profile", "") ?: "").ifEmpty { Gamefa.SITE + "/" }.let { if (it.endsWith("/")) it else "$it/" }
        val list = k.column().apply { setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(40)) }
        val name = Gamefa.name(act)
        // owner 2026-11-22: the member's own picture beside the name (the figure only until it is known)
        val pic = ImageView(act).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(k.line) }
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(k.dp(52), k.dp(52))
            setImageDrawable(k.tinted(R.drawable.ic_user, RED, 34))
            scaleType = ImageView.ScaleType.CENTER
        }
        menuPic = pic
        (prefs.getString("avatar", "") ?: "").takeIf { it.isNotEmpty() }?.let { showPic(it) }
        list.addView(k.row(
            pic,
            k.grow(k.column(
                k.text(k.person(name.ifEmpty { "حساب گیمفا" }, prefs.getBoolean("gold", false), k.base + 2f), k.base + 2f, k.text, k.bold),
                k.muted(app.vitranslator.phone.run.Sub.number(act).let { if (it.isEmpty()) "حساب کاربری شما در گیمفا" else "شمارهٔ اشتراک: \u2066$it\u2069" }, small = true),
            )),
            gap = 12,
        ).apply { setPadding(k.dp(4), k.dp(6), k.dp(4), k.dp(14)) })
        // 0.6.52 (owner 2026-12-24: "two themes, black and light"; until now no place in the app to choose)
        list.addView(k.card(12, k.row(
            k.icon(if (k.dark) R.drawable.ic_moon else R.drawable.ic_sun, k.accentUi, 22),
            k.grow(k.text("ظاهر برنامه", k.base, k.text, k.bold)),
            k.segmented(listOf("dark" to "تیره", "light" to "روشن"), if (k.dark) "dark" else "light") { (act as? MainActivity)?.useTheme(it == "dark") }
                .apply { layoutParams = LinearLayout.LayoutParams(k.dp(168), -2) },
            gap = 12,
        )), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = k.dp(12) })
        val card = k.card(4)
        fun item(icon: Int, label: String, last: Boolean = false, count: TextView? = null, click: () -> Unit) {
            card.addView(k.row(
                *listOfNotNull(
                    k.icon(icon, k.muted, 22),
                    k.grow(k.text(label, k.base, k.text, k.bold)),
                    count,
                    k.icon(R.drawable.ic_chevron, k.muted, 18).apply { rotation = 180f },
                ).toTypedArray(),
                gap = 14,
            ).apply {
                setPadding(k.dp(12), k.dp(14), k.dp(12), k.dp(14))
                isClickable = true
                setOnClickListener { click() }
            })
            if (!last) card.addView(View(act).apply { setBackgroundColor(k.line) }, LinearLayout.LayoutParams(-1, k.dp(1)))
        }
        fun at(url: String) {
            menuOpen = false
            profileMenu?.visibility = View.GONE
            menuPage = url
            // (always loaded afresh: the WebView may have moved on from it since)
            loaded = ""
            open(menuPage)
        }
        fun page(path: String) = at(base + path)
        // owner 2026-11-22: the menu's first item, the site's home page
        item(R.drawable.ic_home, "صفحهٔ اصلی گیمفا") { at(Gamefa.SITE + "/") }
        item(R.drawable.ic_profile, "پروفایل من") { page("") }
        item(R.drawable.ic_notify, "اعلانات") { page("notifications/") }
        val count = TextView(act).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minWidth = k.dp(24)
            background = GradientDrawable().apply { setColor(RED); cornerRadius = k.dp(12).toFloat() }
            setPadding(k.dp(7), k.dp(2), k.dp(7), k.dp(2))
        }
        menuCount = count
        showUnread()
        item(R.drawable.ic_message, "پیام‌ها", count = count) { show("messages") }
        item(R.drawable.ic_user, "دوستان") { page("friends/") }
        item(R.drawable.ic_pages, "گروه‌ها") { show("groups") }
        item(R.drawable.ic_play, "لیست بازی‌ها") { page("game-lists/") }
        item(R.drawable.ic_tv, "لیست فیلم‌ها") { page("film-lists/") }
        item(R.drawable.ic_setup, "تنظیمات حساب", last = true) { page("settings/") }
        list.addView(card)
        list.addView(k.button("خروج از حساب", danger = true) {
            k.ask("از حساب گیمفا خارج شوید؟ برای استفاده دوباره باید وارد شوید.", "خروج") { Gamefa.logout(act) }
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(16) } })
        m.addView(list)
        m.visibility = View.VISIBLE
        m.scrollTo(0, 0)
        me()
    }

    private var menuPic: ImageView? = null

    private fun showPic(url: String) {
        val v = menuPic ?: return
        v.scaleType = ImageView.ScaleType.CENTER_CROP
        Api.picture(url, v)
    }

    /** The member's name, picture address, profile address and unread count (msg/me). */
    private fun me() {
        Api.post(act, "me", JSONObject()) { code, j ->
            if (code == 401) return@post Gamefa.logout(act)
            if (j == null) return@post
            val av = j.optString("avatar").let { if (it.startsWith("//")) "https:$it" else it }
            if (av.startsWith("http") && av != prefs.getString("avatar", "")) {
                prefs.edit().putString("avatar", av).apply()
                showPic(av)
            }
            val url = j.optString("profile")
            if (url.isNotEmpty() && url != prefs.getString("profile", "")) {
                prefs.edit().putString("profile", url).apply()
            }
            setUnread(j.optInt("unread"))
            prefs.edit().putBoolean("gold", j.optBoolean("gold")).apply()
            app.vitranslator.phone.run.Sub.fresh(act)
        }
    }

    private var unread = 0
    private var menuCount: TextView? = null

    private fun setUnread(n: Int) {
        unread = n
        showUnread()
    }

    private fun showUnread() {
        val t = if (unread > 99) "99+" else unread.toString()
        val v = if (unread > 0) View.VISIBLE else View.GONE
        badge.text = t
        badge.visibility = v
        menuCount?.text = t
        menuCount?.visibility = v
    }

    private var videoView: View? = null
    private var videoDone: WebChromeClient.CustomViewCallback? = null

    /** the site's full-screen video closed: the app upright again */
    private fun endVideo() {
        val v = videoView ?: return
        videoView = null
        (act.window.decorView as ViewGroup).removeView(v)
        if (android.os.Build.VERSION.SDK_INT >= 30) act.window.insetsController?.show(android.view.WindowInsets.Type.systemBars())
        Orient.release(act)
        videoDone?.onCustomViewHidden()
        videoDone = null
    }

    /** Back: the site's full-screen video, the site's own history, then a thread back to the list; true when used. */
    fun back(): Boolean {
        if (videoView != null) {
            endVideo()
            return true
        }
        // (the map: a game's map back to the games' boxes, then to the tab before the map)
        if (cur == "map") {
            map?.back { used -> if (!used) show(beforeMap.takeIf { it != "map" } ?: "translator") } ?: show(beforeMap)
            return true
        }
        if (cur == "profile") {
            // the menu: back to the tab before; a page from the menu: on back through it, then the menu
            if (menuOpen) {
                show(beforeProfile.takeIf { it != "profile" } ?: "home")
                return true
            }
            val w = web
            if (w != null && w.canGoBack() && w.url?.trimEnd('/') != menuPage.trimEnd('/')) {
                w.goBack()
                return true
            }
            profile()
            return true
        }
        if (cur == "home" && web?.canGoBack() == true) {
            web?.goBack()
            return true
        }
        if (cur == "messages" || cur == "groups") {
            if (cur == "messages" && messages?.back() == true) return true
            if (cur == "groups" && groups?.back() == true) return true
            // (messages open from «منو»: back there)
            val before = beforeProfile
            show("profile")
            beforeProfile = before
            return true
        }
        return false
    }

    /** 0.5.3 (K4): the activity is going: its WebViews stopped and destroyed (not left to the process's end). */
    fun destroyed() {
        main.removeCallbacks(repliesAgain)
        for (w in listOfNotNull(web, map?.web)) {
            try {
                w.stopLoading()
                (w.parent as? ViewGroup)?.removeView(w)
                w.destroy()
            } catch (e: Exception) {
            }
        }
        web = null
        map = null
    }

    fun resumed() {
        main.removeCallbacks(repliesAgain)
        main.postDelayed(repliesAgain, REPLIES_EVERY)
        me()
        checkForced()
        checkUpdate()
        checkNotices()
        checkReplies()
        if (cur == "messages") messages?.refresh()
        if (cur == "groups") groups?.refresh()
    }

    // ---- 0.4.47 (owner 2026-11-22: "message him yourself"): gamefa's answer to this member's «پیام به پشتیبانی»,
    // written under the message on the stats page; shown here once (gtr /replies), then marked seen (/reply-seen)

    private var repliesAt = 0L

    /** support #1980 ("I have to send a message to see the answer to the last one"): asked again while the app stays open too, not
     * only when it is come back to; one answer on the screen at a time */
    private var replyShown = false
    private val repliesAgain = object : Runnable {
        override fun run() {
            if (act.isFinishing || act.isDestroyed) return
            // (never over the subtitles of a running game)
            if (act.hasWindowFocus() && app.vitranslator.phone.run.Live.state !in PLAYING && System.currentTimeMillis() - repliesAt >= REPLIES_EVERY) {
                repliesAt = 0L
                checkReplies()
            }
            main.removeCallbacks(this)
            main.postDelayed(this, REPLIES_EVERY)
        }
    }

    private fun checkReplies() {
        val now = System.currentTimeMillis()
        if (replyShown || now - repliesAt < 5 * 60_000L) return
        repliesAt = now
        val token = Gamefa.token(act)
        if (token.isEmpty()) return
        Api.get(app.vitranslator.phone.Gtr.url + "/replies?key=" + token) { j ->
            val list = j?.optJSONArray("replies") ?: return@get
            if (list.length() == 0 || act.isFinishing || replyShown) return@get
            replyShown = true
            val r = list.getJSONObject(0)
            val asked = r.optString("question").trim()
            android.app.AlertDialog.Builder(act)
                .setTitle("📩 جواب پشتیبانی گیمفا")
                .setMessage((if (asked.isNotEmpty()) "پیام شما: «$asked»\n\n" else "") + r.optString("text"))
                .setPositiveButton("باشه") { _, _ ->
                    replyShown = false
                    replySeen(token, r.optInt("id"))
                    // (the next answer, if there is one)
                    if (list.length() > 1) {
                        repliesAt = 0L
                        main.postDelayed({ checkReplies() }, 1500L)
                    }
                }
                .setCancelable(false)
                .show()
        }
    }

    private fun replySeen(token: String, id: Int) {
        Thread {
            try {
                val c = URL(app.vitranslator.phone.Gtr.url + "/reply-seen").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 10000
                c.readTimeout = 10000
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("key", token).put("id", id).toString().toByteArray()) }
                c.responseCode
                c.disconnect()
            } catch (e: Exception) {
                // seen again next time
            }
        }.start()
    }

    // ---- updates: the newest APK, downloaded by the browser (no install permission in the app)

    /** «درباره» (the top of «راهنما»), made once: also the update's downloader. */
    private fun aboutPanel(): About = about ?: About(act, k).also { a ->
        about = a
        a.draw()
        a.ready = { _ -> installBanner() }
        a.gone = { banner.visibility = View.GONE }
        a.progress = { p -> bannerText?.text = "نسخهٔ تازه در حال دریافت… $p٪" }
    }

    /** the banner's words while the new version downloads (its percentage) */
    private var bannerText: TextView? = null

    /** owner 2026-11-22: «دریافت» downloads at once; the banner shows how far, then «نصب» */
    private fun downloadingBanner(v: String) {
        banner.removeAllViews()
        bannerText = k.text("نسخهٔ تازه ($v) در حال دریافت…", k.base - 1f, Color.WHITE, k.bold)
        banner.addView(withNews(bannerText!!, v), LinearLayout.LayoutParams(0, -2, 1f))
        showBanner()
    }

    /** owner 2026-11-23 ("the red bar at the top must have a ✕ to close it"): closed, it stays hidden until the app is opened again */
    private var bannerClosed = false

    /** the banner's ✕ (its last item: on the left), then shown unless the player closed it */
    private fun showBanner() {
        banner.addView(k.text("✕", k.base + 3f, Color.WHITE, k.bold).apply {
            setPadding(k.dp(14), k.dp(6), k.dp(4), k.dp(6))
            contentDescription = "بستن"
            setOnClickListener {
                bannerClosed = true
                banner.visibility = View.GONE
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = k.dp(6) })
        if (!bannerClosed) banner.visibility = View.VISIBLE
    }

    /** F266: under the banner's words, what [v] adds, when the server says it (kept with the last answer: About.ask) */
    private fun withNews(words: TextView, v: String): View {
        val now = v.ifEmpty { prefs.getString("update_v", "") ?: "" }
        val kept = try { org.json.JSONObject(prefs.getString("update_news", "") ?: "") } catch (e: Exception) { null }
        val news = app.vitranslator.phone.Updater.news(kept, BuildConfig.VERSION_NAME, now)
        return newsUnder(act, k, words, news)
    }

    private fun bannerButton(label: String, click: () -> Unit) = TextView(act).apply {
        text = label
        textSize = 14f
        setTextColor(RED)
        paint.isFakeBoldText = true
        background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = k.dp(10).toFloat() }
        setPadding(k.dp(14), k.dp(6), k.dp(14), k.dp(6))
        setOnClickListener { click() }
    }

    /** owner 2026-11-22: the new version is downloaded; the player only presses «نصب». */
    private fun installBanner() {
        banner.removeAllViews()
        val v = about?.readyVersion() ?: ""
        banner.addView(withNews(k.text(if (v.isNotEmpty() && About.goingBack(v)) "نسخهٔ اصلی ($v) دریافت شد" else "نسخهٔ تازهٔ برنامه دریافت شد", k.base - 1f, Color.WHITE, k.bold), v), LinearLayout.LayoutParams(0, -2, 1f))
        banner.addView(bannerButton("نصب") { about?.installReady() })
        // (0.4.94, owner: the install said "There was a problem parsing the package": downloaded again from the start)
        banner.addView(bannerButton("دانلود دوباره") {
            val a = aboutPanel()
            downloadingBanner(a.readyVersion())
            a.redownload()
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = k.dp(6) })
        showBanner()
    }

    /**
     * owner 2026-11-22 ("the new-version message for everyone as soon as it is out, and it can't be closed"):
     * asked at every start and return to the app, and every hour while it is open (owner: 5 minutes too often).
     * owner 2026-11-23: the banner has a ✕ now (closed until the app is opened again; «نصب» also in «درباره»).
     * owner 2026-11-23 ("the apps have come far and updates get fewer: check every 12 hours"): the server is asked at
     * most every 12 hours (a start, a return or the timer); between, its last answer is used, and a version already
     * downloaded shows its «نصب» at once, every time.
     */
    // ---- 0.4.75 (owner 2026-11-24: "a forced update in the apps: one day we may want it; until updated, the app does
    // not open"): gtr's /dl/min.json {"android": "0.0.0", "msg": ""}: a version below "android" cannot be used; the last
    // answer is kept, so turning the internet off does not get round it. Nothing forced while it is 0.0.0.
    private var forcedDialog: android.app.Dialog? = null

    fun forcedNow() = checkForced()

    /** the forced screen again from the answer kept (no network): on every return of the window's focus */
    fun forcedKept() = enforce()

    private fun checkForced() {
        enforce()
        Api.get(app.vitranslator.phone.Gtr.url + "/dl/min.json") { j ->
            if (j == null) return@get
            prefs.edit().putString("force_min", j.optString("android", "0.0.0")).putString("force_msg", j.optString("msg")).apply()
            enforce()
        }
    }

    private fun enforce() {
        val min = prefs.getString("force_min", "0.0.0") ?: "0.0.0"
        if (!newer(min, BuildConfig.VERSION_NAME)) {
            forcedDialog?.dismiss()
            forcedDialog = null
            return
        }
        if (forcedDialog?.isShowing == true) return
        val msg = (prefs.getString("force_msg", "") ?: "").ifBlank { "این نسخهٔ برنامه دیگر کار نمی‌کند. برای ادامه، همین‌جا «به‌روزرسانی» را بزنید." }
        val state = k.muted("", small = true).apply { gravity = Gravity.CENTER }
        val go = k.button("به‌روزرسانی", primary = true) {}
        var tries = 0
        fun step() {
            val a = aboutPanel()
            when {
                a.isReady() -> {
                    state.text = "دانلود شد. «نصب» را در پنجرهٔ اندروید بزنید."
                    a.installReady()
                }
                a.isDownloading() -> {
                    state.text = "در حال دانلود نسخهٔ تازه… ${a.percent()}٪"
                    main.postDelayed({ if (forcedDialog?.isShowing == true) step() }, 1000)
                }
                tries >= 4 -> {
                    tries = 0
                    state.text = "دانلود شروع نشد؛ اینترنت را بررسی کنید و دوباره «به‌روزرسانی» را بزنید."
                }
                else -> {
                    tries++
                    state.text = "در حال دانلود نسخهٔ تازه…"
                    a.downloadNow()
                    main.postDelayed({ if (forcedDialog?.isShowing == true) step() }, 2000)
                }
            }
        }
        go.setOnClickListener { tries = 0; step() }
        // (0.4.94, owner: when the install gives an error, the update downloaded again from the start)
        val again = k.button("دانلود دوباره", primary = false) {
            val a = aboutPanel()
            if (a.isDownloading()) return@button
            a.redownload()
            tries = 0
            step()
        }
        val col = k.column(
            k.text("به‌روزرسانی لازم است", k.base + 3f, k.text, k.heavy).apply { gravity = Gravity.CENTER },
            k.text(msg, k.base, k.text).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.35f); setPadding(0, k.dp(12), 0, k.dp(16)) },
            go,
            state.apply { setPadding(0, k.dp(10), 0, 0) },
            k.muted("اگر نصب خطا داد (مثلاً «مشکل در تجزیهٔ بسته»)، «دانلود دوباره» را بزنید.", small = true).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(12), 0, k.dp(6)) },
            again,
            // (0.4.80, owner 2026-11-24: "on the forced screen: no need to go and download again; the app updates itself here")
            k.muted("لازم نیست از سایت دانلود کنید؛ به‌روزرسانی همین‌جا از داخل برنامه انجام می‌شود و ورود و تنظیمات شما می‌ماند.", small = true).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(14), 0, 0) },
        ).apply { setPadding(k.dp(24), k.dp(24), k.dp(24), k.dp(24)) }
        val d = android.app.Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        d.setContentView(k.seenBar(android.widget.ScrollView(act)).apply {
            setBackgroundColor(k.bg)
            isFillViewport = true
            addView(LinearLayout(act).apply {
                gravity = Gravity.CENTER
                addView(col, LinearLayout.LayoutParams(-1, -2))
            }, android.widget.FrameLayout.LayoutParams(-1, -1))
        })
        d.setCancelable(false)
        // (Back leaves the app: it cannot be used past this screen)
        d.setOnKeyListener { _, code, e ->
            if (code == android.view.KeyEvent.KEYCODE_BACK && e.action == android.view.KeyEvent.ACTION_UP) act.finishAffinity()
            code == android.view.KeyEvent.KEYCODE_BACK
        }
        forcedDialog = d
        d.show()
        // (a download already done: «به‌روزرسانی» installs at once)
        if (About.autoOn(act)) step()
    }

    private fun checkUpdate() {
        if (!updateAsked) {
            updateAsked = true
            main.postDelayed(object : Runnable {
                override fun run() {
                    checkUpdate()
                    main.postDelayed(this, UPDATE_EVERY_MS)
                }
            }, UPDATE_EVERY_MS)
        }
        if (About.autoOn(act) && aboutPanel().isReady()) return installBanner()
        // (0.4.94, owner F075: "the app is up to date but the message is up"): the kept answer is for the version that
        // asked; installed since, it is asked again
        val me = BuildConfig.VERSION_NAME + "/0"
        if (prefs.getString("update_for", "") != me) prefs.edit().remove("update_checked").putString("update_for", me).apply()
        if (System.currentTimeMillis() - prefs.getLong("update_checked", 0) < UPDATE_EVERY_MS) {
            val v = prefs.getString("update_v", "") ?: ""
            if (v.isNotEmpty() && prefs.getBoolean("update_newer", false)) offerUpdate(v)
            return
        }
        // (the test app: its own dl/test/test.json, see About.isNewer)
        About.ask(act) { j ->
            if (j == null) return@ask
            val v = About.version(j)
            val url = j.optString("url")
            val ok = url.isNotEmpty() && v.isNotEmpty() && About.isNewer(j)
            prefs.edit().putLong("update_checked", System.currentTimeMillis()).putString("update_v", if (url.isEmpty()) "" else v)
                .putBoolean("update_newer", ok).apply()
            if (!ok) return@ask
            offerUpdate(v)
        }
    }

    /** A newer version [v] on the server: it downloads by itself then «نصب» (automatic updates), or «دریافت». */
    private fun offerUpdate(v: String) {
        run {
            // owner 2026-11-22 (on by default): it downloads by itself, then «نصب» in the banner
            if (About.autoOn(act)) {
                if (aboutPanel().isReady()) return installBanner()
                if (!aboutPanel().isDownloading()) downloadingBanner(v)
                aboutPanel().autoUpdate()
                return
            }
            banner.removeAllViews()
            banner.addView(withNews(k.text(if (About.goingBack(v)) "برگشت به نسخهٔ اصلی: $v" else "نسخهٔ تازهٔ برنامه آمده: $v", k.base - 1f, Color.WHITE, k.bold), v), LinearLayout.LayoutParams(0, -2, 1f))
            banner.addView(TextView(act).apply {
                text = "دریافت"
                textSize = 14f
                setTextColor(RED)
                paint.isFakeBoldText = true
                background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = k.dp(10).toFloat() }
                setPadding(k.dp(14), k.dp(6), k.dp(14), k.dp(6))
                // owner 2026-11-22: the download starts here, at once
                setOnClickListener {
                    downloadingBanner(v)
                    aboutPanel().downloadNow()
                }
            })
            showBanner()
        }
    }

    private var noticesAsked = false

    private fun checkNotices() {
        if (noticesAsked) return
        noticesAsked = true
        Api.get(app.vitranslator.phone.Gtr.url + "/notices?v=" + BuildConfig.VERSION_NAME) { j ->
            val list = j?.optJSONArray("notices") ?: return@get
            val seen = prefs.getStringSet("notices_seen", emptySet()) ?: emptySet()
            // (gtr's own "a new version is out" notice is for the versions before 0.4.29: this one has its banner)
            val n = (0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { it.optInt("id").toString() !in seen && !it.optBoolean("update") } ?: return@get
            val id = n.optInt("id").toString()
            val link = n.optString("link")
            notice.removeAllViews()
            notice.orientation = LinearLayout.HORIZONTAL
            notice.gravity = Gravity.CENTER_VERTICAL
            notice.layoutDirection = View.LAYOUT_DIRECTION_RTL
            notice.background = k.round(k.accentSoft, 0)
            notice.setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
            notice.addView(k.text("📣 " + n.optString("text"), k.base - 1f, k.text, k.bold).apply { setLineSpacing(0f, 1.3f) }, LinearLayout.LayoutParams(0, -2, 1f))
            if (link.isNotEmpty()) notice.addView(TextView(act).apply {
                text = "باز کردن"
                textSize = 13f
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply { setColor(RED); cornerRadius = k.dp(10).toFloat() }
                setPadding(k.dp(12), k.dp(6), k.dp(12), k.dp(6))
                setOnClickListener {
                    try {
                        act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                    } catch (e: Exception) {
                        // no browser
                    }
                }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = k.dp(8) })
            notice.addView(k.text("✕", k.base + 2f, k.muted, k.bold).apply {
                setPadding(k.dp(12), k.dp(4), k.dp(4), k.dp(4))
                setOnClickListener {
                    prefs.edit().putStringSet("notices_seen", seen + id).apply()
                    notice.visibility = View.GONE
                }
            })
            notice.visibility = View.VISIBLE
        }
    }

    companion object {
        val RED = Color.rgb(236, 32, 75)

        /** owner 2026-11-23: the server asked for a new version at most this often */
        const val UPDATE_EVERY_MS = 12 * 60 * 60_000L

        /** support's answers, while the app is open in front */
        const val REPLIES_EVERY = 2 * 60_000L
        private val PLAYING = app.vitranslator.phone.run.Live.State.values().filter { it.name in listOf("STARTING", "CONNECTING", "READING") }

        /** a > b for versions like 0.3.1 */
        fun newer(a: String, b: String): Boolean {
            val x = a.split(".").map { it.toIntOrNull() ?: 0 }
            val y = b.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
                if (d != 0) return d > 0
            }
            return false
        }
    }
}

/** F266: [words] with «چه چیزهایی تازه است؟» under them, which opens [news]; [words] alone when there is none */
internal fun newsUnder(act: Activity, k: Kit, words: TextView, news: String): View {
    if (news.isEmpty()) return words
    return LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(words)
        addView(k.text("چه چیزهایی تازه است؟", k.base - 2f, Color.WHITE).apply {
            paint.isUnderlineText = true
            setPadding(0, k.dp(4), 0, k.dp(4))
            setOnClickListener {
                if (act.isFinishing) return@setOnClickListener
                val d = android.app.AlertDialog.Builder(act).setTitle("تازه‌های این نسخه").setMessage(news).setPositiveButton("بستن", null).show()
                d.window?.decorView?.layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
        })
    }
}

/** The site's app routes (gft-app-login): POST with the member's key, answers on the main thread. */
object Api {
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private const val BASE = Gamefa.SITE + "/wp-json/gfapp/v1/msg/"

    /** 0.5.20 (F138): no answer at all (no connection to gamefa.com) */
    const val NO_NET = 0
    /** 0.5.20 (F138): connected, but the answer didn't come in time (the site still busy, e.g. asking Sony) */
    const val LATE = -1

    /** What to tell when [code] is [NO_NET] or [LATE] (F138: «اینترنت در دسترس نیست» while the site opened was wrong). */
    fun failText(code: Int): String = if (code == LATE)
        "سایت گیمفا دیر جواب داد (اینترنت شما وصل است). چند ثانیه بعد دوباره امتحان کنید."
    else "به سایت گیمفا وصل نشد. اینترنت را بررسی کنید؛ اگر VPN یا پراکسی روشن است، یک بار خاموشش کنید و دوباره امتحان کنید."

    /** [done] gets the HTTP status ([NO_NET] = no answer, [LATE] = too late) and the JSON (null when none).
     *  [readMs]: how long to wait for the answer (the PSN search waits for Sony through the site: up to a minute). */
    fun post(act: Activity, route: String, body: JSONObject, readMs: Int = 15000, done: (Int, JSONObject?) -> Unit) {
        val token = Gamefa.token(act)
        pool.execute {
            var code = 0
            var json: JSONObject? = null
            try {
                val c = URL(BASE + route).openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 10000
                c.readTimeout = readMs
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("X-Gfapp-Token", token)
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                code = c.responseCode
                val s = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                json = try { JSONObject(s) } catch (e: Exception) { null }
                c.disconnect()
            } catch (e: java.net.SocketTimeoutException) {
                // (connected, or the connect itself was slow: "late" only when the request had gone out)
                code = if (code == 0 && e.message?.contains("connect", true) == true) NO_NET else LATE
            } catch (e: Exception) {
                code = NO_NET
            }
            main.post { if (!act.isFinishing) done(code, json) }
        }
    }

    fun get(url: String, done: (JSONObject?) -> Unit) {
        pool.execute {
            val j = try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                val code = c.responseCode
                // (0.4.79: gamefa's server not answering - the CDN's 5xx: look at the backup address)
                if (code >= 500 && url.startsWith(app.vitranslator.phone.Gtr.url)) app.vitranslator.phone.Gtr.failed()
                val s = if (code == 200) c.inputStream.bufferedReader().use { it.readText() } else ""
                c.disconnect()
                if (s.isEmpty()) null else JSONObject(s)
            } catch (e: Exception) {
                if (url.startsWith(app.vitranslator.phone.Gtr.url)) app.vitranslator.phone.Gtr.failed()
                null
            }
            main.post { done(j) }
        }
    }

    private val pics = LruCache<String, Bitmap>(60)

    /** A member's picture into [into] (kept in memory). */
    fun picture(url: String, into: ImageView) {
        if (url.isEmpty()) return
        into.tag = url
        pics.get(url)?.let { return into.setImageBitmap(it) }
        pool.execute {
            val b = try {
                URL(url).openStream().use { BitmapFactory.decodeStream(it) }
            } catch (e: Exception) {
                null
            }
            if (b != null) {
                pics.put(url, b)
                main.post { if (into.tag == url) into.setImageBitmap(b) }
            }
        }
    }
}

/** Private messages: the list of conversations, then one conversation with a reply box. */
class Messages(private val act: Activity, private val k: Kit, private val loggedOut: () -> Unit) {
    val view = FrameLayout(act).apply { setBackgroundColor(k.bg) }
    private var threadId = 0
    private var page = 1

    private fun dp(v: Int) = k.dp(v)

    private fun circle(url: String, size: Int) = ImageView(act).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(k.line) }
        clipToOutline = true
        scaleType = ImageView.ScaleType.CENTER_CROP
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        Api.picture(url, this)
    }

    private fun screen(title: String, backTo: (() -> Unit)?, action: Pair<String, () -> Unit>? = null): Pair<LinearLayout, LinearLayout> {
        view.removeAllViews()
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(k.panel)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        if (backTo != null) head.addView(k.text("→", k.base + 4f, k.text, k.bold).apply {
            setPadding(0, 0, dp(14), 0)
            setOnClickListener { backTo() }
        })
        head.addView(k.text(title, k.base + 1.5f, k.text, k.heavy).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null) head.addView(TextView(act).apply {
            text = action.first
            textSize = 14f
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            background = GradientDrawable().apply { setColor(Shell.RED); cornerRadius = dp(14).toFloat() }
            setPadding(dp(14), dp(7), dp(14), dp(7))
            setOnClickListener { action.second() }
        })
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(12), dp(8), dp(12), dp(16))
        }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(head, LinearLayout.LayoutParams(-1, -2))
        }
        view.addView(col, FrameLayout.LayoutParams(-1, -1))
        return col to body
    }

    private fun note(body: LinearLayout, s: String) {
        body.addView(k.muted(s).apply { gravity = Gravity.CENTER; setPadding(0, dp(40), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
    }

    fun refresh() = if (threadId > 0) thread(threadId, lastTitle) else list()

    fun back(): Boolean {
        if (threadId == 0) return false
        // (threadId -1: the blocked members' list)
        list()
        return true
    }

    fun list() {
        threadId = 0
        page = 1
        val (col, body) = screen("پیام‌ها", null, "+ پیام جدید" to { friends() })
        col.addView(k.seenBar(ScrollView(act)).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        // (0.4.95, owner 2026-11-28: the site's blocking in the app too): the members I blocked
        col.addView(k.text("کاربران مسدود‌شده ›", k.base - 1.5f, k.muted).apply {
            gravity = Gravity.START
            setPadding(dp(16), dp(8), dp(16), dp(4))
            setOnClickListener { blocked() }
        }, 1, LinearLayout.LayoutParams(-1, -2))
        note(body, "در حال دریافت…")
        load(body, true)
    }

    /** 0.4.95: the members blocked (the site's own list, gft-bp-profile), each with «رفع مسدودی». */
    private fun blocked() {
        threadId = -1
        val (col, body) = screen("کاربران مسدود‌شده", { list() })
        col.addView(k.seenBar(ScrollView(act)).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        note(body, "در حال دریافت…")
        Api.post(act, "blocked", JSONObject()) { code, j ->
            if (code == 401) return@post loggedOut()
            body.removeAllViews()
            body.addView(k.muted("کسی را که مسدود کنید نه به شما پیام می‌دهد و نه شما به او؛ همین فهرست در سایت (تنظیمات › مسدودها) هم هست.", small = true).apply {
                setPadding(dp(4), dp(4), dp(4), dp(10))
            })
            val ps = j?.optJSONArray("people") ?: JSONArray()
            if (code != 200) return@post note(body, j?.optString("message")?.ifEmpty { null } ?: "فهرست باز نشد.")
            if (ps.length() == 0) return@post note(body, "کسی را مسدود نکرده‌اید.")
            for (i in 0 until ps.length()) {
                val p = ps.getJSONObject(i)
                body.addView(LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    addView(circle(p.optString("avatar"), 40))
                    addView(k.text(k.person(p), k.base, k.text, k.bold).apply { setPadding(dp(10), 0, dp(10), 0) }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(k.button("رفع مسدودی") { setBlock(p.optInt("id"), p.optString("name"), false) { blocked() } })
                }, LinearLayout.LayoutParams(-1, -2))
            }
        }
    }

    /** 0.4.95: block (true) or unblock a member, after a question; [done] when the site agreed. */
    private fun setBlock(id: Int, name: String, block: Boolean, done: () -> Unit) {
        val q = if (block) "«$name» مسدود شود؟ دیگر نه او می‌تواند به شما پیام بدهد و نه شما به او، تا وقتی مسدودی را بردارید."
        else "«$name» از فهرست مسدودها برداشته شود؟"
        android.app.AlertDialog.Builder(act)
            .setMessage(q)
            .setPositiveButton(if (block) "مسدود کن" else "بردار") { _, _ ->
                Api.post(act, "block", JSONObject().put("user_id", id).put("block", if (block) 1 else 0)) { code, j ->
                    if (code == 401) return@post loggedOut()
                    android.widget.Toast.makeText(act, j?.optString("message")?.ifEmpty { null } ?: "انجام نشد.", android.widget.Toast.LENGTH_LONG).show()
                    if (code == 200) done()
                }
            }
            .setNegativeButton("نه", null)
            .show()
    }

    private fun load(body: LinearLayout, first: Boolean) {
        Api.post(act, "list", JSONObject().put("page", page)) { code, j ->
            if (code == 401) return@post loggedOut()
            if (first) body.removeAllViews()
            if (j == null) return@post note(body, if (code <= 0) Api.failText(code) else "پیام‌ها باز نشد (کد $code).")
            val threads = j.optJSONArray("threads") ?: JSONArray()
            if (first && threads.length() == 0) return@post note(body, "هنوز پیامی ندارید.")
            for (i in 0 until threads.length()) body.addView(row(threads.getJSONObject(i)))
            if (page * 20 < j.optInt("total")) {
                body.addView(k.button("بیشتر") {
                    body.removeViewAt(body.childCount - 1)
                    page++
                    load(body, false)
                }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) } })
            }
        }
    }

    private var lastTitle = ""

    /** gamefa (owner 2026-11-21: send to friends, not only reply): the member's friends, with a search box. */
    private fun friends() {
        threadId = 0
        val (col, body) = screen("پیام جدید به…", { list() })
        val search = EditText(act).apply {
            hint = "جستجوی دوستان"
            setTextColor(k.text)
            setHintTextColor(k.muted)
            textSize = 15f
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        col.addView(search, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(10), dp(12), 0) })
        col.addView(k.seenBar(ScrollView(act)).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        note(body, "در حال دریافت…")
        Api.post(act, "friends", JSONObject()) { code, j ->
            if (code == 401) return@post loggedOut()
            body.removeAllViews()
            val arr = j?.optJSONArray("friends") ?: JSONArray()
            if (arr.length() == 0) return@post note(body, if (j == null) "دوستان باز نشد؛ اینترنت را بررسی کنید." else "هنوز دوستی در گیمفا ندارید. از پروفایل کاربرها درخواست دوستی بفرستید.")
            val rows = ArrayList<Pair<String, View>>()
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                val r = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    background = k.round(k.panel, 14)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
                    addView(circle(f.optString("avatar"), 40))
                    addView(k.text(k.person(f), k.base, k.text, k.bold).apply { setPadding(dp(12), 0, dp(12), 0) }, LinearLayout.LayoutParams(0, -2, 1f))
                    setOnClickListener { compose(f.optInt("id"), f.optString("name")) }
                }
                rows += f.optString("name").lowercase() to r
                body.addView(r)
            }
            search.addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(e: android.text.Editable?) {
                    val q = e?.toString()?.trim()?.lowercase() ?: ""
                    for ((name, v) in rows) v.visibility = if (q.isEmpty() || name.contains(q)) View.VISIBLE else View.GONE
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
    }

    /** The first message to a friend; then the new conversation opens. */
    private fun compose(to: Int, name: String) {
        val (col, body) = screen("پیام به $name", { friends() })
        col.addView(k.seenBar(ScrollView(act)).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val input = EditText(act).apply {
            hint = "پیام…"
            setTextColor(k.text)
            setHintTextColor(k.muted)
            textSize = 15f
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        body.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        body.addView(k.button("ارسال", primary = true) {
            val text = input.text.toString().trim()
            if (text.isEmpty()) return@button
            Api.post(act, "new", JSONObject().put("to", to).put("text", text)) { code, j ->
                if (code == 401) return@post loggedOut()
                val t = j?.optInt("thread") ?: 0
                if (code == 200 && t > 0) {
                    thread(t, name)
                } else {
                    android.widget.Toast.makeText(act, j?.optString("message")?.ifEmpty { null } ?: "پیام فرستاده نشد.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) } })
    }

    private fun row(t: JSONObject): View {
        val with = t.optJSONArray("with") ?: JSONArray()
        val names = (0 until with.length()).joinToString("، ") { with.getJSONObject(it).optString("name") } +
            (if (t.optInt("others") > 0) " و ${t.optInt("others")} نفر" else "")
        val unread = t.optInt("unread")
        val pic = circle(if (with.length() > 0) with.getJSONObject(0).optString("avatar") else "", 46)
        val texts = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(k.text(k.person(names.ifEmpty { "گفتگو" }, with.length() == 1 && t.optInt("others") == 0 && with.getJSONObject(0).optBoolean("gold")), k.base, k.text, if (unread > 0) k.heavy else k.bold).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(k.text(when_(t.optLong("date")), k.base - 3f, k.muted))
            })
            addView(k.text(t.optString("excerpt"), k.base - 1.5f, if (unread > 0) k.text else k.muted).apply { maxLines = 2 })
        }
        val r = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(12), dp(10), dp(12))
            background = k.round(if (unread > 0) k.accentSoft else k.panel, 14)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            addView(pic)
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            if (unread > 0) addView(TextView(act).apply {
                text = unread.toString()
                textSize = 11f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(Shell.RED); cornerRadius = dp(11).toFloat() }
                setPadding(dp(7), dp(1), dp(7), dp(1))
            })
            setOnClickListener { thread(t.optInt("id"), names) }
        }
        return r
    }

    fun thread(id: Int, title: String) {
        threadId = id
        lastTitle = title
        val (col, body) = screen(title.ifEmpty { "گفتگو" }, { list() })
        val scroll = k.seenBar(ScrollView(act)).apply { addView(body) }
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val input = EditText(act).apply {
            hint = "پیام…"
            setTextColor(k.text)
            setHintTextColor(k.muted)
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 5
            background = k.round(k.bg, 18, k.line, 1)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val send = TextView(act).apply {
            text = "ارسال"
            textSize = 15f
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(Shell.RED); cornerRadius = dp(18).toFloat() }
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(k.panel)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(send, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        }
        col.addView(bar, LinearLayout.LayoutParams(-1, -2))
        // (0.4.95) in place of the box while a block stands between the two; and the header's «مسدود کردن»
        val blockNote = k.muted("", small = true).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            setBackgroundColor(k.panel)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        col.addView(blockNote, LinearLayout.LayoutParams(-1, -2))
        val blockBtn = TextView(act).apply {
            textSize = 13f
            setTextColor(k.text)
            visibility = View.GONE
            background = k.round(k.bg, 14, k.line, 1)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        (col.getChildAt(0) as? LinearLayout)?.addView(blockBtn)
        note(body, "در حال دریافت…")
        fun draw() {
            Api.post(act, "thread", JSONObject().put("id", id)) { code, j ->
                if (code == 401) return@post loggedOut()
                body.removeAllViews()
                if (j == null || code != 200) return@post note(body, j?.optString("message")?.ifEmpty { null } ?: "گفتگو باز نشد.")
                val people = HashMap<Int, JSONObject>()
                j.optJSONArray("people")?.let { for (i in 0 until it.length()) it.getJSONObject(i).let { p -> people[p.optInt("id")] = p } }
                val msgs = j.optJSONArray("messages") ?: JSONArray()
                for (i in 0 until msgs.length()) body.addView(bubble(msgs.getJSONObject(i), people, people.size > 2))
                // (0.4.95: the site's blocking) «مسدود کردن» of each other member, and the box off while a block stands
                val me = j.optInt("me")
                val others = people.values.filter { it.optInt("id") != me && it.optBoolean("can_block") }
                if (j.optBoolean("can_block") && others.isNotEmpty()) blockBtn.apply {
                    visibility = View.VISIBLE
                    val one = others.singleOrNull()
                    text = if (one != null && one.optBoolean("blocked")) "رفع مسدودی" else "مسدود کردن"
                    setOnClickListener {
                        if (one != null) return@setOnClickListener setBlock(one.optInt("id"), one.optString("name"), !one.optBoolean("blocked")) { draw() }
                        val names = others.map { (if (it.optBoolean("blocked")) "رفع مسدودی «" else "مسدود کردن «") + it.optString("name") + "»" }.toTypedArray()
                        android.app.AlertDialog.Builder(act).setItems(names) { _, w -> val o = others[w]; setBlock(o.optInt("id"), o.optString("name"), !o.optBoolean("blocked")) { draw() } }.show()
                    }
                }
                val stop = j.optString("send_note")
                blockNote.text = stop
                blockNote.visibility = if (stop.isEmpty()) View.GONE else View.VISIBLE
                bar.visibility = if (stop.isEmpty()) View.VISIBLE else View.GONE
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
        send.setOnClickListener {
            val text = input.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            send.isEnabled = false
            send.alpha = 0.5f
            Api.post(act, "reply", JSONObject().put("id", id).put("text", text)) { code, j ->
                send.isEnabled = true
                send.alpha = 1f
                if (code == 401) return@post loggedOut()
                if (code == 200) {
                    input.setText("")
                    draw()
                } else {
                    android.widget.Toast.makeText(act, j?.optString("message")?.ifEmpty { null } ?: "پیام فرستاده نشد.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        draw()
    }

    private fun bubble(m: JSONObject, people: Map<Int, JSONObject>, group: Boolean): View {
        val mine = m.optBoolean("mine")
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = k.round(if (mine) Shell.RED else k.panel, 16)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            if (group && !mine) addView(k.text(k.person(people[m.optInt("sender")], k.base - 2.5f), k.base - 2.5f, Shell.RED, k.bold))
            addView(k.text(m.optString("text"), k.base, if (mine) Color.WHITE else k.text).apply { setTextIsSelectable(true) })
            addView(k.text(when_(m.optLong("date")), k.base - 4f, if (mine) Color.argb(200, 255, 255, 255) else k.muted).apply { gravity = Gravity.END })
        }
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            // the member's own messages on the right (the start, in right-to-left)
            gravity = if (mine) Gravity.START else Gravity.END
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
            addView(box, LinearLayout.LayoutParams(-2, -2).apply {
                if (mine) marginEnd = dp(48) else marginStart = dp(48)
            })
        }
    }

    /** Today: the hour; otherwise the Persian (Jalali) date. */
    private fun when_(unix: Long): String {
        if (unix <= 0) return ""
        val ms = unix * 1000
        val loc = android.icu.util.ULocale("fa_IR@calendar=persian")
        val today = android.text.format.DateUtils.isToday(ms)
        val f = if (today) android.icu.text.SimpleDateFormat("HH:mm", loc) else android.icu.text.SimpleDateFormat("d MMMM", loc)
        return f.format(java.util.Date(ms))
    }

    @Suppress("unused")
    private fun ViewGroup.clear() = removeAllViews()
}
