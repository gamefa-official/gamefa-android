package app.vitranslator.phone.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.App
import app.vitranslator.phone.Lang
import app.vitranslator.phone.Prefs
import app.vitranslator.phone.R
import app.vitranslator.phone.Updater
import app.vitranslator.phone.core.CoreListener
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.run.TranslateService
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The app, laid out as the desktop app for a phone: the header (who we are, Setup / Play, what's
 * happening, the quick switches, the app's language and light / dark), then either Play (the
 * picture, what is running, the live translations) or Setup (the desktop's tabs, in a strip).
 */
class MainActivity : Activity(), Live.Watcher, CoreListener, Host {
    override lateinit var k: Kit
    override val cfg = Cfg(App.core)
    override val act: Activity get() = this
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newCachedThreadPool()

    private lateinit var body: FrameLayout
    private lateinit var status: TextView
    private lateinit var statusDot: View
    private lateinit var savedLabel: TextView
    private lateinit var modeSetup: TextView
    private lateinit var modePlay: TextView
    private lateinit var updateBar: LinearLayout
    private var mode = "play"
    private var tab = "source"
    private var panel: Panel? = null
    private var shell: Shell? = null
    private var coreStatus: String? = null
    private var loaded = false

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Lang.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Orient.upright(this, fresh = true)
        // gamefa: nothing but the login screen until a gamefa member has logged in
        if (Gamefa.token(this).isEmpty()) {
            Gamefa.toLogin(this)
            return
        }
        val prefs = Prefs(this)
        mode = savedInstanceState?.getString("mode") ?: prefs.lastMode
        tab = savedInstanceState?.getString("tab") ?: "source"
        T.load(this, prefs.uiLanguage.ifEmpty { "en" })
        k = Kit(this, prefs.dark)
        window.decorView.setBackgroundColor(k.bg)
        setContentView(FrameLayout(this).apply { setBackgroundColor(k.bg) })
        Gamefa.fitInsets(this)
        // gamefa: back goes through the site's history and the messages first (Android 13+ predictive back too)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                if (shell?.back() != true) moveTaskToBack(true)
            }
        }
        // the settings come from the core (its files): a moment off the main thread, then the screen
        io {
            val json = try {
                cfg.loadBlocking()
            } catch (e: Exception) {
                org.json.JSONObject()
            }
            ui {
                cfg.set(json)
                cfg.mapPages()
                // the interface language and the theme are the desktop's settings; the phone's language picks the first
                var lang = "fa"
                if (lang.isEmpty()) {
                    T.load(this, "en")
                    lang = T.fromLocale(Locale.getDefault())
                    cfg.put("ui_lang", lang)
                }
                val dark = cfg.str("theme", "dark") != "light"
                if (lang != prefs.uiLanguage || dark != prefs.dark) {
                    prefs.uiLanguage = lang
                    prefs.dark = dark
                    cfg.flush()
                    recreate()
                    return@ui
                }
                loaded = true
                build()
                debugOptions(intent)
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
    }

    /** AV4: what to do once the camera's permission is given (asked with [ASK_CAMERA_USB]) */
    var afterCamera: (() -> Unit)? = null

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == ASK_MIC) return
        if (requestCode == ASK_CAMERA_USB) {
            val then = afterCamera
            afterCamera = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) then?.invoke()
            else android.widget.Toast.makeText(this, "کارت کپچر به اجازهٔ دوربین نیاز دارد: اندروید کارت کپچر را دوربین می‌داند.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (requestCode != ASK_CAMERA) return
        val camera = permissions.indexOf(Manifest.permission.CAMERA)
        if (camera < 0 || grantResults.getOrNull(camera) == PackageManager.PERMISSION_GRANTED) {
            TranslateService.start(this, TranslateService.Source.CARD)
        } else {
            android.widget.Toast.makeText(this, "کارت کپچر به اجازهٔ دوربین نیاز دارد: اندروید کارت کپچر را دوربین می‌داند.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        /** the status at the top (F210): its writing between these sizes, in dp */
        const val STATUS_MIN_DP = 8
        const val STATUS_MAX_DP = 12

        /** the camera permission, asked for when translating from a capture card starts */
        const val ASK_CAMERA = 3
        const val ASK_MIC = 4

        /** the camera's permission asked before a USB capture card's (Source › Allow USB access) */
        const val ASK_CAMERA_USB = 5
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("mode", mode)
        outState.putString("tab", tab)
    }

    // ---- the frame of the screen

    private fun build() {
        cfg.saved = { ok ->
            savedLabel.text = if (ok) T("Saved ✓") else T("Save failed")
            main.removeCallbacks(clearSaved)
            main.postDelayed(clearSaved, 1500)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(k.bg)
            layoutDirection = if (T.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        root.addView(header())
        updateBar = k.row().apply {
            background = k.round(k.accentSoft, 0)
            setPadding(k.dp(16), k.dp(8), k.dp(16), k.dp(8))
            visibility = View.GONE
        }
        root.addView(updateBar)
        body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // gamefa: the bottom menu (home, profile, messages, translator) around this screen
        val sh = Shell(this, k, root)
        shell = sh
        setContentView(sh.view)
        window.statusBarColor = k.panel
        window.navigationBarColor = k.bg
        @Suppress("DEPRECATION")
        if (!k.dark) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        showMode()
        changed()
        showUpdate()
        // (0.4.94, owner 2026-11-28: "the forced update goes when the app is closed softly and opened again"): onResume
        // ran before this screen was built (the settings load off the main thread), so the forced screen waited for the
        // next return to the app; it is asked now
        if (Gamefa.token(this).isNotEmpty()) sh.forcedNow()
    }

    private val clearSaved = Runnable { savedLabel.text = "" }

    private fun header(): View {
        val logo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            background = k.round(Color.TRANSPARENT, 10)
            layoutParams = LinearLayout.LayoutParams(k.dp(36), k.dp(36))
        }
        val version = k.text("v" + Updater.current(this), k.base - 2.5f, k.muted, k.bold).apply { textDirection = View.TEXT_DIRECTION_LTR }
        val brand = k.column(k.text("Gamefa", k.base + 1.5f, k.text, k.heavy), version)
        savedLabel = k.text("", k.base - 2.5f, k.muted)
        // gamefa: Persian only, no language picker
        val globe = k.iconButton(R.drawable.ic_globe, T("App language")) { pickLanguage() }.apply { visibility = View.GONE }
        // 0.6.52 (owner 2026-12-24: "two themes, black and light"): seen here, and in words in «منو»
        val theme = k.iconButton(if (k.dark) R.drawable.ic_sun else R.drawable.ic_moon, if (k.dark) "ظاهر روشن" else "ظاهر تیره") { useTheme(!k.dark) }.apply {
            background = k.round(k.panel2, 10, k.line)
            layoutParams = LinearLayout.LayoutParams(k.dp(40), k.dp(36))
        }
        val top = k.row(logo, brand, k.grow(View(this)), savedLabel, globe, gap = 10).apply { visibility = View.GONE }

        modeSetup = modeButton(T("Setup"), R.drawable.ic_setup) { setMode("setup") }
        modePlay = modeButton(T("Play"), R.drawable.ic_play) { setMode("play") }
        val modes = k.row(modeSetup, modePlay, gap = 4).apply {
            background = k.round(k.panel2, 11, k.line)
            setPadding(k.dp(3), k.dp(3), k.dp(3), k.dp(3))
        }
        statusDot = View(this).apply {
            background = k.round(k.muted, 999)
            layoutParams = LinearLayout.LayoutParams(k.dp(6), k.dp(6))
        }
        // 0.6.49 (F210, owner 2026-12-23: "this «متوقف» button at the top looks bad, make its writing small"): one line that
        // shrinks to the room left, whatever the phone's own text size (two broken lines made the pill a ball)
        status = k.text(T("Starting…"), STATUS_MAX_DP.toFloat(), k.muted, k.bold).apply {
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setLineSpacing(0f, 1f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setAutoSizeTextTypeUniformWithConfiguration(STATUS_MIN_DP, STATUS_MAX_DP, 1, android.util.TypedValue.COMPLEX_UNIT_DIP)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        val pill = k.row(statusDot, status, gap = 5).apply {
            background = k.round(k.panel2, 10, k.line)
            setPadding(k.dp(10), 0, k.dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, k.dp(36), 1f)
        }
        val second = k.row(modes, pill, theme, gap = 8)

        // the quick switches (the desktop header's chips)
        val chips = k.row(
            chip(T("Overlays"), cfg.bool("overlays_enabled", true)) { cfg.put("overlays_enabled", it) },
            chip(T("Live translations"), cfg.bool("live_translations", true)) {
                cfg.put("live_translations", it)
                panel?.refresh()
            },
            chip(T("Preview"), Prefs(this).preview) {
                Prefs(this).preview = it
                panel?.refresh()
                wirePreview()
            },
            gap = 8,
        )
        val box = k.column(top, second, k.hscroll(chips).apply { visibility = View.GONE }).apply {
            setPadding(k.dp(16), k.dp(12), k.dp(16), k.dp(12))
            setBackgroundColor(k.panel)
        }
        val horizon = View(this).apply {
            setBackgroundColor(k.line)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, k.dp(1))
        }
        return k.column(box, horizon)
    }

    /** the black or the light theme, the whole app at once (the TV's subtitles are not touched) */
    fun useTheme(dark: Boolean) {
        if (dark == k.dark) return
        cfg.put("theme", if (dark) "dark" else "light", now = true)
        Prefs(this).dark = dark
        recreate()
    }

    private fun modeButton(label: String, icon: Int, click: () -> Unit) = k.text(label, k.base, k.muted, k.bold).apply {
        gravity = Gravity.CENTER
        minHeight = k.dp(40)
        maxLines = 1
        setPadding(k.dp(13), k.dp(8), k.dp(14), k.dp(8))
        compoundDrawablePadding = k.dp(6)
        tag = icon
        setOnClickListener { click() }
    }

    private fun chip(label: String, on: Boolean, changed: (Boolean) -> Unit) = k.switch(label, on, small = true, changed = changed).apply {
        background = k.round(k.panel2, 999, k.line)
        setPadding(k.dp(14), k.dp(2), k.dp(9), k.dp(2))
    }

    private fun setMode(m: String) {
        if (m == mode) return
        mode = m
        Prefs(this).lastMode = m
        showMode()
    }

    private fun paintMode(v: TextView, on: Boolean) {
        v.background = if (on) k.brand(8) else null
        v.setTextColor(if (on) Color.WHITE else k.muted)
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(k.tinted(v.tag as Int, if (on) Color.WHITE else k.muted, 15), null, null, null)
    }

    private fun showMode() {
        paintMode(modeSetup, mode == "setup")
        paintMode(modePlay, mode == "play")
        body.removeAllViews()
        panel?.close()
        App.reader?.preview = null
        if (mode == "play") {
            open(PlayPanel(this))
        } else {
            val content = FrameLayout(this)
            body.addView(k.column(tabs()).apply {
                addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
                layoutParams = FrameLayout.LayoutParams(-1, -1)
            })
            openTab(tab, content)
        }
    }

    /** The desktop's rail: Source, Show on, Snapshot, Translator, then the profile and its parts. */
    private val tabList = listOf(
        Triple("source", "Source", R.drawable.ic_source),
        // 0.4.65 (owner 2026-11-23): the translation's source, beside the picture's
        Triple("trsource", "منبع ترجمه", R.drawable.ic_globe),
        Triple("show", "Show on", R.drawable.ic_show),
        Triple("snapshot", "Snapshot", R.drawable.ic_snapshot),
        Triple("translator", "Translator", R.drawable.ic_translator),
        // gamefa (owner 2026-11-22): the black subtitle screen's look, a tab like the others
        Triple("looks", "ظاهر زیرنویس", R.drawable.ic_subtitle),
        Triple("profile", "Game profile", R.drawable.ic_profile),
        Triple("areas", "Read areas", R.drawable.ic_areas),
        // gamefa: Game pages left out
    )

    private fun tabs(): View {
        val strip = k.row(gap = 4).apply { setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8)) }
        for ((id, label, icon) in tabList) {
            val on = id == tab
            val lock = (id == "areas" || id == "pages") && cfg.locked()
            val t = k.text(T(label) + if (lock) " 🔒" else "", k.base - 2f, if (on) Color.WHITE else k.muted, k.bold).apply {
                gravity = Gravity.CENTER
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, k.tinted(icon, if (on) Color.WHITE else k.muted, 22), null, null)
                compoundDrawablePadding = k.dp(4)
                setPadding(k.dp(12), k.dp(9), k.dp(12), k.dp(9))
                minWidth = k.dp(72)
                background = if (on) k.brand(10) else null
                setOnClickListener {
                    if (tab != id) {
                        tab = id
                        showMode()
                    }
                }
            }
            strip.addView(t)
        }
        val sv = k.hscroll(strip).apply { setBackgroundColor(k.panel) }
        // (the chosen tab in view. 0.6.10, owner 2026-12-11: "after the update «زیرنویس» shows Source but the tabs are
        // at the end of the list, Read areas": a right-to-left HorizontalScrollView puts itself at its far end on its
        // first layout, after the post that ran before it; so on every layout until the strip has its size, centred)
        fun showChosen() {
            val c = strip.getChildAt(tabList.indexOfFirst { it.first == tab }) ?: return
            val max = (strip.width - sv.width).coerceAtLeast(0)
            sv.scrollTo((c.left - (sv.width - c.width) / 2).coerceIn(0, max), 0)
        }
        var shown = 0
        sv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (strip.width > 0 && sv.width > 0 && shown < 3) {
                shown++
                sv.post { showChosen() }
            }
        }
        return k.column(sv, View(this).apply {
            setBackgroundColor(k.line)
            layoutParams = LinearLayout.LayoutParams(-1, k.dp(1))
        })
    }

    private fun openTab(id: String, into: FrameLayout) {
        val p = when (id) {
            "trsource" -> TrSourcePanel(this)
            "show" -> ShowPanel(this)
            "snapshot" -> SnapshotPanel(this)
            "translator" -> TranslatorPanel(this)
            "profile" -> ProfilePanel(this)
            "areas" -> AreasPanel(this)
            "looks" -> LooksPanel(this)
            "guide" -> GuidePanel(this)
            "pages" -> PagesPanel(this)
            else -> SourcePanel(this)
        }
        panel = p
        p.view.setPadding(k.dp(16), k.dp(4), k.dp(16), k.dp(12))
        // (owner 2026-12-07: "a button in every part of the settings that puts it back to the default")
        val reset = resetBox(id)
        into.addView(k.scroll(if (reset == null) p.view else k.column(p.view, reset)))
        into.addView(helpButton(id), FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.LEFT))
        p.refresh()
    }

    /**
     * Gamefa (owner 2026-12-07: "a button in every part of the settings, on the phone and Windows, that puts it back to
     * the default: whoever changed something can go back"): under the tab, pressed twice (no dialog). Only that part:
     * the account, the console and the subscription stay. As Windows' gamefa_reset / the core's Config::gamefa_reset.
     */
    private fun resetBox(id: String): View? {
        val what = when (id) {
            "looks" -> "اندازه، فونت، رنگ و جای زیرنویس (گوشی و تلویزیون)"
            "profile", "areas", "pages" -> "چه چیزی ترجمه شود، ناحیه‌های خواندن و صفحه‌های بازی"
            "source", "" -> "کیفیت تصویر، استریم و سرعت خواندن"
            "show" -> "جاهایی که ترجمه نشان داده می‌شود"
            else -> return null
        }
        val note = k.muted("فقط این بخش برمی‌گردد: $what.", small = true)
        var armed = 0L
        lateinit var b: TextView
        b = k.button("بازگشت این بخش به تنظیمات پیش‌فرض") {
            if (System.currentTimeMillis() - armed > 5000) {
                armed = System.currentTimeMillis()
                b.text = "مطمئنید؟ برای برگرداندن دوباره بزنید"
                return@button
            }
            b.isEnabled = false
            val patch = org.json.JSONObject()
            when (id) {
                "looks" -> {
                    val keys = listOf("sub_size", "sub_font", "sub_color", "name_size", "name_color", "show_names", "show_before", "areas_in_place", "sub_stay",
                        "tv_size", "tv_font", "tv_color", "tv_place", "tv_bg", "tv_shift", "tv_look_set")
                    getSharedPreferences("gamefa", 0).edit().apply { keys.forEach { remove(it) } }.apply()
                    patch.put("gamefa_look", org.json.JSONObject.NULL)
                    patch.put("gamefa_stay_s", 0)
                }
                "profile", "areas", "pages" -> {
                    val game = cfg.profileGame()
                    val shown = cfg.obj("shown")?.let { Cfg.clone(it) } ?: org.json.JSONObject()
                    cfg.allProfiles().filter { it.optString("game", it.optString("id")) == game }.forEach { shown.remove(it.optString("id")) }
                    patch.put("shown", shown).put("profile", game).put("profile_opts", org.json.JSONObject().put("more", org.json.JSONObject()))
                        .put("area_fx", org.json.JSONObject())
                    if (game == "gta6") patch.put("gamefa_all_areas", false)
                }
                "show" -> patch.put("overlays_enabled", true).put("device_overlays", false).put("obs_overlays", false).put("live_translations", true)
                else -> patch.put("timing_custom", org.json.JSONObject.NULL).put("stream_decoder", "").put("stream_codec", "h264").put("stream_fps", 0)
                    .put("stream_bitrate_kbps", 0).put("stream_read_fps", 0).put("stream_threaded", false).put("stream_fast_recovery", false)
                    .put("stream_stats", false).put("ps5_resolution", 0).put("xbox_resolution", vi_xbox_auto())
            }
            cfg.flush()
            io {
                val json = try {
                    App.core.updateConfig(patch.toString())
                    cfg.loadBlocking()
                } catch (e: Exception) {
                    null
                }
                ui {
                    if (json != null) cfg.set(json)
                    if (id == "looks") TvLook.apply(this, cfg).let { if (it) cfg.flush() }
                    rerender()
                    android.widget.Toast.makeText(this, if (json != null) "این بخش به تنظیمات پیش‌فرض برگشت." else "برنگشت؛ دوباره امتحان کنید.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        return k.column(View(this).apply {
            setBackgroundColor(k.line)
            layoutParams = LinearLayout.LayoutParams(-1, k.dp(1)).apply { topMargin = k.dp(18); bottomMargin = k.dp(12) }
        }, b, note).apply { setPadding(k.dp(16), 0, k.dp(16), k.dp(48)) }
    }

    /** the core's XBOX_AUTO_RESOLUTION */
    private fun vi_xbox_auto() = 1

    private fun open(p: Panel) {
        panel = p
        body.addView(k.scroll(p.view.apply { setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(40)) }), FrameLayout.LayoutParams(-1, -1))
        body.addView(helpButton("play"), FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.LEFT))
        p.refresh()
        wirePreview()
    }

    /**
     * gamefa (owner 2026-11-21: "a ? in every part, so nobody has to read the whole guide"): the part's own
     * short help, in a dialog.
     */
    private fun helpButton(id: String): View = k.text("؟", k.base + 3f, Color.WHITE, k.heavy).apply {
        gravity = Gravity.CENTER
        background = k.round(Shell.RED, 11)
        layoutParams = FrameLayout.LayoutParams(k.dp(34), k.dp(34))
        // (owner 2026-11-21: at the bottom left, floating over the page)
        elevation = k.dp(6).toFloat()
        setOnClickListener {
            val txt = HELP[id] ?: HELP.getValue("play")
            var dlg: android.app.Dialog? = null
            // owner 2026-11-21: "a button to the full guide, at that part (e.g. the TV)"
            val full = k.button("راهنمای کامل", primary = true) {
                dlg?.dismiss()
                shell?.openGuide(GUIDE_AT[id] ?: "")
            }
            dlg = k.dialog(k.card(18, k.text("راهنمای این بخش", k.base + 1f, k.text, k.heavy), k.text(txt, k.base - 0.5f, k.text).apply {
                setLineSpacing(0f, 1.35f)
                setPadding(0, k.dp(10), 0, k.dp(10))
            }, full)).apply {
                (window?.decorView as? android.view.ViewGroup)?.getChildAt(0)?.setOnClickListener { dismiss() }
            }
            dlg?.show()
        }
    }.let { v -> FrameLayout(this).apply { setPadding(k.dp(14), k.dp(8), k.dp(14), k.dp(14)); addView(v, FrameLayout.LayoutParams(k.dp(40), k.dp(40))) } }

    // ---- Host
    override fun go(tab: String) {
        this.tab = tab
        mode = "setup"
        Prefs(this).lastMode = mode
        showMode()
    }

    override fun rerender() {
        if (mode == "setup") showMode() else panel?.refresh()
    }

    override fun io(block: () -> Unit) {
        pool.execute(block)
    }

    override fun ui(block: () -> Unit) {
        main.post { shownStill(block) }
    }

    override fun pickLanguage() {
        k.pick(T("App language"), T.langs.map { it.code to it.name }, T.code) { code ->
            cfg.put("ui_lang", code, now = true)
            Prefs(this).uiLanguage = code
            recreate()
        }
    }

    // ---- what's happening

    override fun onResume() {
        super.onResume()
        Orient.upright(this)
        if (Gamefa.token(this).isEmpty()) return
        Gamefa.check(this)
        shell?.resumed()
        Live.watch(this)
        App.core.setListener(this)
        main.post(tick)
        Updater.check(this) { main.post { showUpdate() } }
        if (loaded) {
            changed()
            showUpdate()
            wirePreview()
        }
    }

    /** the guide section a «؟» opens at (title start) */
    private val GUIDE_AT = mapOf("show" to "تلویزیون: چطور کار می‌کند")

    private val HELP = mapOf(
        "play" to "۱. حالت نمایش را انتخاب کنید: فقط زیرنویس (صفحهٔ سیاه)، بازی و زیرنویس روی گوشی، فقط دوبله، یا زیرنویس و دوبله. (فقط با پخش‌کنندهٔ وب مایکروسافت: تصویر ایکس‌باکس روی گوشی است و زیرنویس زیر آن؛ برای صفحهٔ سیاه، «زیرنویس تمام‌صفحه» پایین همان پخش‌کننده.)\n۲. «شروع ترجمه» را بزنید. اگر چیزی کم باشد، برنامه می‌گوید کدام مرحله.\n۳. در صفحهٔ سیاه: ✕ می‌بندد. فلش بالا سمت چپ صفحه را می‌چرخاند: ↕ یعنی صفحه با چرخاندن گوشی می‌چرخد، ↔ یعنی صفحه افقی می‌ماند (دوباره بزنید تا برگردد). ☰ (بالا وسط) جمله‌های قبلی را با انگلیسی‌شان نشان می‌دهد؛ ‹ › یا کشیدن انگشت، جملهٔ قبلی و بعدی.\n۴. اگر قطع شد، متن قرمز زیر دکمه دلیل و راه حل را می‌گوید.",
        "source" to "اینجا کنسول را انتخاب می‌کنید: PS5، PS4 یا Xbox.\nبا ایکس‌باکس: «دریافت کد» را بزنید، کد را در microsoft.com/link بنویسید و کنسول خود را انتخاب کنید؛ حساب PSN و مراحل زیر لازم نیست.\nبا PS5، گوشی را یک بار وصل می‌کنید:\n۱. «پیش از شروع»: همهٔ ردیف‌ها باید سبز باشند (وای‌فای، VPN خاموش…).\n۲. حساب PSN: آیدی «حساب دوم» را بنویسید (نه حسابی که با آن بازی می‌کنید).\n۳. پیدا کردن PS5: PS5 روشن و روی همان وای‌فای باشد.\n۴. کد PS5: در PS5، Settings › System › Remote Play › Pair Device و کد ۸ رقمی را بزنید.\nدر همان صفحهٔ Remote Play گزینهٔ Hide Remote Play را روشن کنید تا عنوان «Remote Play» بالای تلویزیون نماند.\n۵. بعد از راه‌اندازی، بالای صفحه «بازی» را بزنید و بعد «شروع ترجمه».",
        "trsource" to "بازی خود را انتخاب کنید. اگر آن بازی بستهٔ آفلاین داشته باشد، «بستهٔ آفلاین» (پیشنهادی) یک بار روی گوشی دانلود می‌شود و ترجمه بدون اینترنت هم می‌آید؛ بهتر است با وای‌فای. «ترجمهٔ آنلاین» کم‌حجم است و جملهٔ تازه از سرور گیمفا می‌آید. دوبله در هر دو حالت از سرور گیمفا است.",
        "looks" to "ظاهر صفحهٔ سیاه زیرنویس: اندازه، فونت و رنگ زیرنویس، نام گوینده (روشن یا خاموش، اندازه و رنگ) و جملهٔ قبلی. نمونهٔ بالای صفحه همان لحظه عوض می‌شود. برای دوبله، «Speaker Names» (اگر بازی آن را دارد) در تنظیمات خود بازی روشن بماند.",
        "show" to "نمایش ترجمه روی خود تلویزیون (به‌جای گوشی). برای Android TV / Google TV (اندروید ۵ به بالا)، ال‌جی (۲۰۱۶ به بعد) و سامسونگ (۲۰۱۸ به بعد)، با کنسول وصل به HDMI خود تلویزیون. تلویزیون اندرویدی: برنامهٔ تلویزیون را با Downloader نصب کنید (نشانی: dl.gamefa.net/gamefatv.apk)؛ بقیه: «گرفتن گیمفا روی تلویزیون» پایین همین صفحه. برنامهٔ تلویزیون یک کد ۶ رقمی نشان می‌دهد؛ «اتصال یک تلویزیون» را بزنید و کد را وارد کنید.",
        "snapshot" to "ترجمهٔ همهٔ نوشته‌های تصویر با یک دکمه: منوها، نقشه، گوشی داخل بازی، مشخصات ماشین. وقتی ترجمه روشن است «Translate the whole picture» را بزنید.",
        "translator" to "ترجمه با سرور گیمفا انجام می‌شود و هر جمله برای همه ذخیره می‌ماند. خروج از حساب گیمفا و حافظهٔ ترجمه هم اینجاست.",
        "profile" to "پروفایل بازی: جای خواندن زیرنویس و ظاهر ترجمه. معمولاً لازم نیست چیزی را عوض کنید.",
        "areas" to "بخش‌هایی از صفحهٔ بازی که برنامه می‌خواند. در GTA VI، روشن و خاموش کردنشان همان دو گزینهٔ «بازی» است («هدف مأموریت و راهنمای بازی» و «پیام‌های گوشی، منوها و اعلان‌ها»)؛ شکل متن در «ظاهر زیرنویس». جابه‌جا کردن جای خواندن فقط وقتی لازم است که ترجمه نمی‌آید (اول در «پروفایل بازی» یک کپی بسازید).",
    )

    /** gamefa: a panel moves the bottom menu (e.g. to «درباره» for the subscription). */
    fun showMenu(id: String) {
        shell?.show(id)
    }

    @Deprecated("Android 12 and older")
    override fun onBackPressed() {
        if (shell?.back() == true) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) panel?.focused()
        // (0.4.94, owner 2026-11-28: the recent-apps key and another app, then back: the forced screen was gone, the
        // activity made again behind it)
        if (hasFocus) shell?.forcedKept()
    }

    override fun onPause() {
        if (!::k.isInitialized) {
            super.onPause()
            return
        }
        Live.unwatch(this)
        App.core.setListener(null)
        main.removeCallbacks(tick)
        App.reader?.preview = null
        cfg.flush()
        super.onPause()
    }

    override fun onDestroy() {
        panel?.close()
        // 0.5.3 (K4, "Exit: reason=5", 31 times: native crashes inside WebView's own threads): the site's and the
        // map's WebViews closed properly with the page, not left running while the activity goes
        shell?.destroyed()
        super.onDestroy()
    }

    /** The preview gets frames while it is on screen and switched on. */
    private fun wirePreview() {
        val p = panel as? PlayPanel
        App.reader?.preview = if (p != null && Prefs(this).preview) { bmp: Bitmap -> main.post { p.picture(bmp) } } else null
    }

    private val tick = object : Runnable {
        override fun run() {
            if (loaded) {
                panel?.tick()
                if (panel is PlayPanel && App.reader != null && App.reader?.preview == null && Prefs(this@MainActivity).preview) wirePreview()
            }
            main.postDelayed(this, 1000)
        }
    }

    override fun changed() {
        if (!loaded) return
        val (txt, color) = if (XboxSay.waits(Prefs(this).console == "xbox")) XboxSay.SHORT to k.warn else when (Live.state) {
            Live.State.IDLE -> (coreStatus ?: T("Ready")) to k.muted
            Live.State.STARTING -> T("Starting…") to k.warn
            Live.State.CONNECTING -> "در حال اتصال" to k.warn
            Live.State.READING -> (coreStatus ?: T("Translating")) to k.ok
            // (0.4.70, owner 2026-11-24: "at the top «خطا در اتصا…» does not fit; one word is enough"): the reason is in the
            // card below «شروع ترجمه»
            Live.State.ENDED -> "متوقف" to k.muted
            Live.State.FAILED -> "خطا" to k.err
        }
        status.text = txt
        status.setTextColor(if (Live.state == Live.State.FAILED) k.err else k.text)
        statusDot.background = k.round(color, 999)
        if (Live.state == Live.State.READING) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        panel?.refresh()
    }

    override fun askPin(incorrect: Boolean) {
        val e = k.input("", "رمز ۴ رقمی", password = true, number = true, ltr = true) {}
        var d: android.app.Dialog? = null
        // 0.6.12 (F151, #1127 #1138 #1165: "what password?"): which passcode it is, where it is set and how to turn it off
        d = k.dialog(
            k.card(
                18,
                k.text(if (incorrect) "رمز درست نبود؛ دوباره بزنید." else "PS5 رمز ورود این حساب را می‌خواهد", k.base + 0.5f),
                k.gap(8),
                k.muted("همان رمز ۴ رقمی که روی خود PS5 برای ورود به همین حساب (حساب دوم) گذاشته شده است؛ رمز حساب سونی یا گیمفا نیست. " +
                    "اگر نمی‌دانید: روی PS5 با همین حساب، Settings › Users and Accounts › Login Settings › Set PS5 Login Passcode را خاموش کنید و دوباره «شروع ترجمه» را بزنید.", small = true)
                    .apply { setLineSpacing(0f, 1.3f) },
                k.gap(12), e, k.gap(12),
                k.button(T("OK"), primary = true) {
                    TranslateService.instance?.pin(e.text.toString())
                    d?.dismiss()
                },
            ),
        )
        d.show()
    }

    override fun linesChanged() {
        main.post { if (loaded) panel?.lines() }
    }

    override fun status(message: String) {
        main.post {
            // (the core's own words, in English: in the app's language where it has them)
            coreStatus = message.ifBlank { null }?.let { T(it) }
            Gamefa.coreStatus = coreStatus
            changed()
        }
    }

    private fun showUpdate() {
        if (!loaded) return
        val r = Updater.available
        updateBar.removeAllViews()
        updateBar.visibility = if (r != null) View.VISIBLE else View.GONE
        if (r == null) return
        val text = when (Updater.state) {
            Updater.State.DOWNLOADING -> T("Downloading the update…")
            Updater.State.INSTALLING -> T("Installing…")
            Updater.State.FAILED -> T("The update failed: try again")
            Updater.State.IDLE -> T("Version {v} is available.", "v" to r.version)
        }
        updateBar.addView(k.grow(k.text(text, k.base - 1f)))
        updateBar.addView(k.button(T("Update now"), primary = true) { Updater.install(this, r) { main.post { showUpdate() } } })
    }

    // ---- debug builds, for emulators: --es advertise 10.0.2.2:8791 (the stand-in core), --es fake_ps5 <address>, --es mode, --es tab
    private fun debugOptions(i: Intent?) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        i?.getStringExtra("advertise")?.let { a -> (App.core as? app.vitranslator.phone.core.StubCore)?.advertise = a }
        i?.getStringExtra("fake_ps5")?.let { host ->
            app.vitranslator.phone.ps.Ps5.save(this, app.vitranslator.phone.ps.PsConsole(host, "fake PS5", ByteArray(6), "0123abcd".toByteArray() + ByteArray(8), ByteArray(16)))
            panel?.refresh()
        }
        if (i?.hasExtra("ps5_steps") == true) Ps5Link.showSteps = i.getBooleanExtra("ps5_steps", false)
        i?.getStringExtra("mode")?.let { setMode(it) }
        i?.getStringExtra("tab")?.let { go(it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (loaded) debugOptions(intent)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == Attach.ASK) {
            Attach.picked(this, resultCode, data)
            return
        }
        if (requestCode == SiteFile.ASK) {
            SiteFile.picked(resultCode, data)
            return
        }
        if (requestCode == PhoneScreen.ASK) {
            PhoneScreen.picked(this, resultCode, data)
            return
        }
        if (requestCode == SubShop.ASK) {
            SubShop.picked(this, resultCode, data)
            return
        }
        if (requestCode == SettingsFile.SAVE || requestCode == SettingsFile.OPEN) {
            SettingsFile.picked(this, cfg, requestCode, resultCode, data) { recreate() }
            return
        }
        panel?.result(requestCode, resultCode, data)
    }
}

/** What the panels get from the screen around them. */
interface Host {
    val k: Kit
    val cfg: Cfg
    val act: Activity

    /** to a Setup tab */
    fun go(tab: String)

    /** draw the panel (or the whole Setup) again */
    fun rerender()

    /** the light or dark look (the app starts again in it) */
    fun setDark(dark: Boolean) {}

    /** the Preview switch changed */
    fun previewChanged() {
        rerender()
    }

    fun io(block: () -> Unit)
    fun ui(block: () -> Unit)
    fun pickLanguage()
}

/** A screen's content: its view, drawn again on [refresh]. */
abstract class Panel(val h: Host) {
    val k get() = h.k
    val cfg get() = h.cfg
    val view: LinearLayout = LinearLayout(h.act).apply { orientation = LinearLayout.VERTICAL }

    /** the settings or the state changed: show them */
    open fun refresh() {}

    /** every second while on screen */
    open fun tick() {}

    /** the lines read and translated changed */
    open fun lines() {}

    open fun result(requestCode: Int, resultCode: Int, data: Intent?) {}
    open fun close() {}

    /** gamefa: the app's window has focus again (back from the browser) */
    open fun focused() {}

    fun add(v: View) = view.addView(v)

    /** a locked built-in profile's note, with "Make a copy" (the desktop's .lock-note) */
    fun lockNote(): View? {
        if (!cfg.locked()) return null
        val p = cfg.activeProfile() ?: return null
        return k.row(
            k.icon(R.drawable.ic_lock, k.accentUi, 18),
            k.grow(k.text(T("“{name}” is built in and can't be changed.", "name" to p.optString("name")), k.base - 1f, k.text, k.bold)),
            k.button(T("Make a copy"), primary = true) {
                cfg.copyProfile(cfg.activeProfile()!!)
                h.rerender()
            },
            gap = 10,
        ).apply {
            background = k.round(k.accentSoft, 12, k.accentUi)
            setPadding(k.dp(12), k.dp(10), k.dp(10), k.dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) }
        }
    }
}
