package app.vitranslator.phone.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.vitranslator.phone.App
import app.vitranslator.phone.BuildConfig
import app.vitranslator.phone.Lang
import app.vitranslator.phone.Prefs
import app.vitranslator.phone.R
import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.ps.chiaki.Chiaki
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.run.Offline
import app.vitranslator.phone.run.Sub
import app.vitranslator.phone.run.TranslateService
import app.vitranslator.phone.run.WrongGame
import app.vitranslator.phone.ui.Api
import app.vitranslator.phone.ui.Cfg
import app.vitranslator.phone.ui.GameOwn
import app.vitranslator.phone.ui.GamePick
import app.vitranslator.phone.ui.Gamefa
import app.vitranslator.phone.ui.Host
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.Ps5Link
import app.vitranslator.phone.ui.Remote
import app.vitranslator.phone.ui.Reports
import app.vitranslator.phone.ui.Setup
import app.vitranslator.phone.ui.SubShop
import app.vitranslator.phone.ui.SubStyle
import app.vitranslator.phone.ui.T
import app.vitranslator.phone.ui.TvLook
import app.vitranslator.phone.ui.gameAudioOn
import app.vitranslator.phone.ui.showMode
import java.util.concurrent.Executors

/**
 * The TV app's screens (owner 2026-12-24: "the player logs in with their number and needs no phone and nothing else"), all with
 * the remote: the first one has «شروع ترجمه» and every choice; the PS5's link, the subtitle's look, the guide and the support
 * are one step in, Back comes out.
 */
class TvActivity : Activity(), Host, Live.Watcher {
    override lateinit var k: Kit
    override val cfg = Cfg(App.core)
    override val act: Activity get() = this
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newCachedThreadPool()
    private lateinit var root: FrameLayout
    private var screen = HOME
    private var loaded = false
    private var link: Ps5Link? = null
    /** «شروع ترجمه» pressed: to the game once the PS5 is connected */
    private var going = false
    /** the look of the screen now, drawn again only when it changed (the remote's place would jump) */
    private var drawn = ""

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Lang.wrap(base))
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (Gamefa.token(this).isEmpty()) return Gamefa.toLogin(this)
        Remote.report = { Way.report(it) }
        T.load(this, "fa")
        Prefs(this).dark = true
        k = Kit(this, true)
        root = FrameLayout(this).apply {
            setBackgroundColor(k.bg)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        setContentView(root)
        Remote.watch(root)
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        io {
            val json = try {
                cfg.loadBlocking()
            } catch (e: Exception) {
                org.json.JSONObject()
            }
            ui {
                cfg.set(json)
                loaded = true
                draw()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::k.isInitialized) return
        Overlay.covered = true
        Live.watch(this)
        Gamefa.check(this)
        Sub.fresh(this, 60_000)
        TvUpdate.look(this, asked = TvUpdate.tooOld(this) && TvUpdate.found == null) { ui { updated() } }
        TvUpdate.askLeast(this) { ui { updated() } }
        if (loaded) draw()
    }

    override fun onPause() {
        if (::k.isInitialized) {
            Live.unwatch(this)
            cfg.flush()
            Overlay.covered = false
        }
        super.onPause()
    }

    override fun onDestroy() {
        link?.close()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    @Deprecated("Android 12 and older")
    override fun onBackPressed() = back()

    private fun back() {
        if (!::k.isInitialized || screen == HOME || locked()) {
            moveTaskToBack(true)
            return
        }
        go(HOME)
    }

    // ---- Host
    override fun go(tab: String) {
        // (its search and its pairing end with it)
        link?.close()
        link = null
        screen = tab
        draw(fresh = true)
    }

    override fun rerender() = draw()
    override fun io(block: () -> Unit) = pool.execute(block)
    override fun ui(block: () -> Unit) {
        main.post { if (!isFinishing && !isDestroyed) block() }
    }
    override fun pickLanguage() = Unit

    // ---- the translation's state
    private val running get() = Live.state in listOf(Live.State.STARTING, Live.State.CONNECTING, Live.State.READING)

    override fun changed() {
        if (!loaded) return
        if (running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!running) going = false
        if (screen == HOME) draw()
        if (Live.state == Live.State.READING && going) {
            going = false
            toGame()
        }
    }

    /** The console's own login passcode for the second account. */
    override fun askPin(incorrect: Boolean) {
        val e = k.input("", "رمز ۴ رقمی", password = true, number = true, ltr = true) {}
        var d: android.app.Dialog? = null
        d = k.dialog(k.card(18,
            k.text(if (incorrect) "رمز درست نبود؛ دوباره بزنید." else "PS5 رمز ورود این حساب را می‌خواهد", k.base + 1f, k.text, k.bold),
            k.gap(8),
            k.muted("همان رمز ۴ رقمی که روی خود PS5 برای ورود به همین حساب (حساب دوم) گذاشته شده است؛ رمز حساب سونی یا گیمفا نیست.", small = true),
            k.gap(12), e, k.gap(12),
            k.button("تأیید", primary = true) {
                TranslateService.instance?.pin(e.text.toString())
                d?.dismiss()
            },
        ))
        d.show()
    }

    // ---- drawing

    private fun draw(fresh: Boolean = false) {
        if (!loaded) return
        val lock = locked()
        val now = when (if (lock) LOCK else screen) {
            LOCK -> listOf(LOCK, TvUpdate.state, TvUpdate.percent, TvUpdate.found?.version).joinToString("|")
            HOME -> homeKey()
            // (drawn when something in them changes)
            else -> screen + System.nanoTime()
        }
        if (!fresh && now == drawn) return
        drawn = now
        val at = if (fresh) null else currentFocus?.tag
        root.removeAllViews()
        val v = when (if (lock) LOCK else screen) {
            LOCK -> lockScreen()
            LINK -> linkScreen()
            LOOK -> page("ظاهر زیرنویس", lookRows())
            HELP -> page("راهنما", guide())
            SUPPORT -> page("پشتیبانی گیمفا", support())
            ALLOW -> page("اجازهٔ نمایش روی HDMI", allow())
            else -> home()
        }
        Ps5Link.named(v)
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        root.post {
            // (linking: always to what the open step asks for)
            val to = if (screen == LINK && !lock) link?.first?.takeIf { it.isAttachedToWindow } else at?.let { root.findViewWithTag<View>(it) }
            if (to?.requestFocus() != true && root.findViewWithTag<View>(FIRST)?.requestFocus() != true) root.findViewWithTag<View>(BACK)?.requestFocus()
        }
    }

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(top) }

    /** a screen inside the edges a TV may cut off */
    private fun safe(v: View) = v.apply { setPadding(k.dp(44), k.dp(24), k.dp(44), k.dp(20)) }

    private fun homeKey(): String = listOf(Live.state, Live.detail, GamePick.now(cfg), Ps5.saved(this)?.let { it.nickname + it.host }, Way.now(this), Way.tookOver(this), Way.input(this)?.id,
        showMode(this), gameAudioOn(this), soft(), Gamefa.name(this), app.vitranslator.phone.run.Sub.number(this), WrongGame.shown(GamePick.now(cfg))?.game, Settings.canDrawOverlays(this), Overlay.refused, TvUpdate.state, TvUpdate.percent, app.vitranslator.phone.Updater.isBeta(this)).joinToString("|")

    private fun home(): View {
        val name = Gamefa.name(this)
        val head = k.row(
            ImageView(this).apply {
                setImageResource(R.mipmap.ic_launcher)
                layoutParams = LinearLayout.LayoutParams(k.dp(40), k.dp(40))
            },
            k.text("گیمفا", k.base + 6f, k.text, k.heavy),
            k.muted("نسخهٔ تلویزیون " + BuildConfig.VERSION_NAME + app.vitranslator.phone.Updater.betaWord(this), small = true),
            k.grow(View(this)),
            // (owner 2026-12-29: the subscription number beside the account)
            k.muted(if (name.isEmpty()) "" else "وارد شده: $name" + app.vitranslator.phone.run.Sub.number(this).let { if (it.isEmpty()) "" else " · شمارهٔ اشتراک: \u2066$it\u2069" }, small = true),
            gap = 12,
        )
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            // (a long reason goes on below the screen: the remote on its button brings it up)
            addView(k.scroll(k.column(startCard())), LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = k.dp(18) })
            addView(k.scroll(rows()), LinearLayout.LayoutParams(0, -1, 1.15f))
        }
        return safe(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(head)
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = k.dp(16) })
        })
    }

    private fun startCard(): View {
        val way = Way.now(this)
        val (word, color) = when (Live.state) {
            Live.State.IDLE -> "آماده" to k.muted
            Live.State.STARTING, Live.State.CONNECTING -> "در حال وصل شدن به PS5…" to k.warn
            Live.State.READING -> "وصل است ✓" to k.ok
            Live.State.ENDED -> "متوقف شد" to k.muted
            Live.State.FAILED -> "خطا" to k.err
        }
        val c = k.card(18, k.text(word, k.base + 2f, color, k.heavy))
        if (running) {
            if (Live.state == Live.State.READING) c.addView(k.button("رفتن به بازی", primary = true) { toGame() }.apply { tag = FIRST; layoutParams = lp(14) })
            c.addView(k.button("توقف ترجمه") {
                going = false
                Overlay.hide()
                TranslateService.stop(this)
            }.apply { tag = if (Live.state == Live.State.READING) "stop" else FIRST; layoutParams = lp(10) })
        } else {
            c.addView(k.button("شروع ترجمه", primary = true, icon = R.drawable.ic_play) { startIt() }.apply {
                tag = FIRST
                textSize = k.base + 3f
                minHeight = k.dp(60)
                layoutParams = lp(14)
            })
        }
        val note = when {
            Live.state == Live.State.FAILED -> "⚠ " + Setup.explain(Live.detail)
            Live.state == Live.State.ENDED && Live.detail != null -> Setup.explain(Live.detail)
            Live.state == Live.State.READING -> "وارد یک گفتگو در بازی شوید. در تنظیمات خود بازی: " + GameOwn.setup(GamePick.now(cfg))
            running -> "اگر بیش از یک دقیقه طول کشید: PS5 روشن باشد، تلویزیون و PS5 به یک مودم وصل باشند و VPN خاموش باشد."
            Ps5.saved(this) == null -> "یک بار «اتصال به PS5» را انجام دهید؛ بعد هر بار فقط همین دکمه را می‌زنید."
            way == Way.STREAM -> "اول در PS5 وارد بازی شوید، بعد این دکمه را بزنید. بازی همین‌جا داخل برنامه پخش می‌شود."
            else -> "اول در PS5 وارد بازی شوید، بعد این دکمه را بزنید. بعد از وصل شدن، برنامه خودش به بازی می‌رود."
        }
        c.addView(k.text(note, k.base - 1.5f, if (Live.state == Live.State.FAILED) k.err else k.muted).apply { setLineSpacing(0f, 1.3f); setPadding(0, k.dp(12), 0, 0) })
        if (Live.state == Live.State.FAILED || (Live.state == Live.State.ENDED && Live.detail != null))
            c.addView(k.button("راهنمای رفع خطا") { tell(Setup.fixSteps(Live.detail, "ps5")) }.apply { tag = "fix"; layoutParams = lp(12) })
        if (Way.tookOver(this)) {
            c.addView(k.warnBox("این تلویزیون نگذاشت تصویر HDMI داخل برنامه بماند و صفحهٔ خودش را باز کرد. راه بهتر «روی ورودی HDMI» است: یک بار اجازه می‌خواهد و تصویر همان تصویر همیشگی PS5 است. اگر اجازه هم نداد، «ریموت پلی» را انتخاب کنید."), lp(12))
            c.addView(k.button("روی ورودی HDMI", primary = true) { Way.choose(this, Way.HDMI); if (Settings.canDrawOverlays(this)) draw() else go(ALLOW) }.apply { tag = "taken"; layoutParams = lp(8) })
            c.addView(k.button("با ریموت پلی") { Way.choose(this, Way.STREAM); draw() }.apply { tag = "taken2"; layoutParams = lp(8) })
        }
        WrongGame.shown(GamePick.now(cfg))?.takeIf { w -> GamePick.list(cfg).any { it.first == w.game } }?.let { w ->
            c.addView(k.warnBox(w.text), lp(12))
            c.addView(k.button("انتخاب " + w.name, primary = true) { playGame(w.game) }.apply { tag = "wrong"; layoutParams = lp(8) })
        }
        return c
    }

    /** one choice of the first screen: its name, what it is now, and a press */
    private fun line(tag: String, icon: Int, label: String, value: String, tone: Int = k.accentUi, click: () -> Unit): View =
        k.row(k.icon(icon, k.muted, 22), k.text(label, k.base, k.text, k.bold), k.grow(k.text(value, k.base - 1f, tone).apply {
            gravity = Gravity.LEFT
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }), gap = 12).apply {
            this.tag = tag
            background = k.round(k.panel, 11, k.line)
            setPadding(k.dp(16), k.dp(11), k.dp(16), k.dp(11))
            setOnClickListener { click() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = k.dp(8); marginEnd = k.dp(4); marginStart = k.dp(10) }
        }

    /** the chosen game's own menu */
    private fun tellOwn(game: String) = tell(GameOwn.rows(game).joinToString("\n\n") { it.first + ":\n" + it.second })

    private fun rows(): View {
        val games = GamePick.list(cfg)
        val game = GamePick.now(cfg)
        val console = Ps5.saved(this)
        val way = Way.now(this)
        val col = k.column()
        if (TvUpdate.found != null) col.addView(updateLine())
        col.addView(line("game", R.drawable.ic_play, "بازی شما", games.firstOrNull { it.first == game }?.second ?: game) {
            k.pick("بازی شما", GamePick.menu(cfg, this), game, note = GamePick.NOTE, unit = "بازی", oneLine = true) { playGame(it) }
        })
        // 0.6.59 (owner 2026-12-25: "each game its own menu, opened when it is chosen"): what this game has
        col.addView(line("own", R.drawable.ic_info, "تنظیمات این بازی", "دیدن") { tellOwn(game) })
        col.addView(line("link", R.drawable.ic_source, "اتصال به PS5", console?.let { "✓ " + it.nickname.ifEmpty { "PS5" } } ?: "هنوز انجام نشده", if (console != null) k.ok else k.warn) { go(LINK) })
        col.addView(line("way", R.drawable.ic_show, "بازی را کجا می‌بینید؟", when (way) {
            Way.HDMI -> "روی HDMI" + (Way.input(this)?.let { " (" + it.label + ")" } ?: "")
            Way.HDMI_INSIDE -> "داخل برنامه از HDMI"
            else -> "داخل برنامه"
        }) { pickWay() })
        val shows = listOf("sub" to "فقط زیرنویس", "both" to "زیرنویس و دوبله", "dub" to "فقط دوبله")
        val show = showMode(this)
        col.addView(line("show", R.drawable.ic_subtitle, "نمایش", shows.firstOrNull { it.first == show }?.second ?: shows[0].second) {
            k.pick("نمایش", shows, show, note = "دوبله از بلندگوی همین تلویزیون پخش می‌شود. در این بازی: " + GameOwn.voice(game)) {
                prefs().edit().putString("show_mode", it).apply()
                draw()
            }
        })
        val sound = gameAudioOn(this)
        col.addView(line("sound", R.drawable.ic_message, "صدای بازی", if (sound) "روشن" else "خاموش") {
            k.pick("صدای بازی", listOf("1" to "روشن: برنامه صدای بازی را پخش کند (پیشنهادی)", "0" to "خاموش"), if (sound) "1" else "0",
                note = "وقتی برنامه به PS5 وصل است، خود PS5 صدای HDMI را قطع می‌کند و صدا را برای برنامه می‌فرستد. اگر روی تلویزیون شما صدا دو بار شنیده می‌شود، خاموشش کنید.") {
                prefs().edit().putBoolean("game_audio", it == "1").apply()
                Chiaki.gameAudio(it == "1")
                draw()
            }
        })
        col.addView(line("look", R.drawable.ic_eye, "ظاهر زیرنویس", "اندازه، رنگ و جا") { go(LOOK) })
        col.addView(line("soft", R.drawable.ic_setup, "حالت سازگاری", if (soft()) "روشن" else "خاموش") {
            k.pick("حالت سازگاری", listOf("0" to "خاموش (پیشنهادی، سریع‌تر)", "1" to "روشن"), if (soft()) "1" else "0",
                note = "فقط اگر با «شروع ترجمه» تصویر HDMI سیاه یا قطع می‌شود روشنش کنید. بعد از تغییر، ترجمه را یک بار متوقف و دوباره شروع کنید.") {
                cfg.put("stream_decoder", if (it == "1") "software" else "", now = true)
                draw()
            }
        })
        col.addView(line("help", R.drawable.ic_help, "راهنما", "") { go(HELP) })
        col.addView(line("support", R.drawable.ic_info, "پشتیبانی", "پیام و جواب‌ها") { go(SUPPORT) })
        if (TvUpdate.found == null) col.addView(updateLine())
        col.addView(line("beta", R.drawable.ic_refresh, "نسخهٔ آزمایشی (بتا)", if (TvUpdate.beta(this)) "روشن" else "خاموش") {
            k.pick("نسخهٔ آزمایشی (بتا)", listOf("0" to "خاموش", "1" to "روشن: کارهای تازه زودتر از بقیه"), if (TvUpdate.beta(this)) "1" else "0",
                note = "نسخهٔ آزمایشی شاید هنوز ایراد داشته باشد. اگر چیزی درست نبود، از «پشتیبانی» بنویسید. هر وقت خاموشش کنید، آخرین نسخهٔ اصلی (همان که همه دارند) می‌آید و با «نصب» به آن برمی‌گردید؛ حساب و تنظیمات می‌ماند.") {
                TvUpdate.setBeta(this, it == "1")
                draw()
                TvUpdate.look(this, asked = true) { ui { updated() } }
            }
        })
        col.addView(line("out", R.drawable.ic_profile, "خروج از حساب", Gamefa.name(this), k.muted) {
            k.ask("از حساب گیمفا روی این تلویزیون خارج می‌شوید؟", "خروج") {
                Overlay.hide()
                TranslateService.stop(this)
                Gamefa.logout(this)
            }
        })
        return col
    }

    /** the app's own updates: at the top when there is a newer one */
    private fun updateLine(): View {
        val n = TvUpdate.found
        val say = when (TvUpdate.state) {
            TvUpdate.State.LOOKING -> "در حال بررسی…"
            TvUpdate.State.LOADING -> "در حال دریافت… ٪" + TvUpdate.percent
            TvUpdate.State.BROKEN -> "دریافت نشد؛ دوباره بزنید"
            TvUpdate.State.NO_ANSWER -> "بررسی نشد؛ دوباره بزنید"
            TvUpdate.State.LATEST -> "آخرین نسخه را دارید ✓"
            else -> if (n != null) (if (app.vitranslator.phone.Updater.newer(BuildConfig.VERSION_NAME, n.version)) "برگشت به نسخهٔ اصلی " else "نسخهٔ ") + n.version + "؛ نصب" else "بررسی نسخهٔ تازه"
        }
        return line("update", R.drawable.ic_refresh, "به‌روزرسانی", say, if (TvUpdate.state in listOf(TvUpdate.State.BROKEN, TvUpdate.State.NO_ANSWER)) k.err else k.accentUi) {
            if (n != null) TvUpdate.install(this) { ui { updated() } } else TvUpdate.look(this, asked = true) { ui { updated() } }
        }
    }

    private fun updated() {
        if (loaded && (screen == HOME || locked())) draw()
    }

    /** a version too old to be used (never in the middle of a game: at the next opening, or when it is stopped) */
    private fun locked() = !running && TvUpdate.locked(this)

    /** 0.6.64: nothing but the update, as on the phone; Back leaves the app */
    private fun lockScreen(): View {
        val loading = TvUpdate.state == TvUpdate.State.LOADING
        val say = when (TvUpdate.state) {
            TvUpdate.State.LOOKING -> "در حال بررسی…"
            TvUpdate.State.LOADING -> "در حال دریافت… ٪" + TvUpdate.percent
            TvUpdate.State.READY -> "دریافت شد. «نصب» را در پنجرهٔ اندروید بزنید؛ اگر پنجره بسته شد، دوباره «به‌روزرسانی» را بزنید."
            TvUpdate.State.BROKEN -> "دریافت نشد؛ اینترنت تلویزیون را بررسی کنید و دوباره بزنید."
            TvUpdate.State.NO_ANSWER -> "به اینترنت وصل نشد؛ اینترنت تلویزیون را بررسی کنید و دوباره بزنید."
            else -> "نسخهٔ شما " + BuildConfig.VERSION_NAME + (TvUpdate.found?.let { "، نسخهٔ تازه " + it.version } ?: "")
        }
        fun mid(v: android.widget.TextView, top: Int) = v.apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.35f); layoutParams = lp(top) }
        val col = k.column(
            mid(k.text("به‌روزرسانی لازم است", k.base + 8f, k.text, k.heavy), 0),
            mid(k.text(TvUpdate.lockedWhy(this), k.base + 1f, k.text), 14),
            k.button("به‌روزرسانی", primary = true, icon = R.drawable.ic_refresh) { updateNow() }.apply {
                tag = FIRST
                textSize = k.base + 3f
                minHeight = k.dp(60)
                alpha = if (loading) 0.6f else 1f
                layoutParams = lp(24)
            },
            mid(k.text(say, k.base, if (TvUpdate.state in listOf(TvUpdate.State.BROKEN, TvUpdate.State.NO_ANSWER)) k.err else k.muted), 14),
        )
        return safe(FrameLayout(this).apply { addView(k.scroll(col), FrameLayout.LayoutParams(k.dp(560), -2, Gravity.CENTER)) })
    }

    private fun updateNow() {
        if (TvUpdate.found != null) return TvUpdate.install(this) { ui { updated() } }
        TvUpdate.look(this, asked = true) {
            ui {
                updated()
                if (TvUpdate.state == TvUpdate.State.FOUND) TvUpdate.install(this) { ui { updated() } }
            }
        }
    }

    private fun prefs() = getSharedPreferences("gamefa", 0)
    private fun soft() = cfg.str("stream_decoder") == "software"

    private fun playGame(id: String) {
        if (!GamePick.choose(this, id)) return
        TvLook.apply(this, cfg)
        cfg.flush()
        draw()
        tellOwn(id)
    }

    private fun pickWay() {
        val n = Inputs.passthrough(this).size
        val can = Way.possible(n)
        k.pick("بازی را کجا می‌بینید؟", Way.NAMES.filter { it.first in can }, Way.now(this), unit = "راه",
            note = if (n == 0) "این دستگاه ورودی HDMI خودش را ندارد (باکس یا دانگل)، پس بازی داخل برنامه پخش می‌شود." else "") {
            Way.choose(this, it)
            if (it != Way.STREAM && n > 1) pickInput {}
            draw()
        }
    }

    private fun pickInput(then: () -> Unit) {
        val all = Inputs.passthrough(this)
        k.pick("PS5 به کدام ورودی وصل است؟", all.map { it.id to it.label }, "", unit = "ورودی") {
            Way.setInput(this, it)
            draw()
            then()
        }
    }

    // ---- start, and to the game

    private fun startIt() {
        if (Ps5.saved(this) == null) {
            Toast.makeText(this, "اول PS5 را یک بار وصل کنید.", Toast.LENGTH_LONG).show()
            return go(LINK)
        }
        SubShop.gate(this, k, {
            tell("اشتراک در این نسخه خریده نمی‌شود. برنامهٔ گیمفا را روی گوشی یا کامپیوتر باز کنید، با همین حساب" + Gamefa.name(this).let { if (it.isEmpty()) "" else " ($it)" } +
                " وارد شوید و به «اشتراک» بروید. بعد همین‌جا دوباره «شروع ترجمه» را بزنید؛ اشتراک برای تلویزیون هم حساب می‌شود.")
        }) { startNow() }
    }

    private fun startNow() {
        val c = Setup.blocker(this)
        if (c != null) return tell(c.fix)
        val way = Way.now(this)
        if (way == Way.HDMI && !Settings.canDrawOverlays(this)) return go(ALLOW)
        if (way != Way.STREAM && Way.input(this) == null) return pickInput { startNow() }
        cfg.flush()
        going = true
        TranslateService.start(this, TranslateService.Source.PS5)
    }

    private fun toGame() {
        val way = Way.now(this)
        if (way != Way.HDMI) return PlayActivity.open(this, way)
        if (!Overlay.show(this)) {
            // (allowed, and the TV refuses the window: the way that needs none)
            Toast.makeText(this, "این تلویزیون نمایش روی HDMI را قبول نکرد؛ بازی داخل برنامه باز می‌شود.", Toast.LENGTH_LONG).show()
            Way.choose(this, Way.HDMI_INSIDE)
            return PlayActivity.open(this, Way.HDMI_INSIDE)
        }
        if (Way.input(this)?.let { Way.open(this, it) } == true) return
        Toast.makeText(this, "وصل شد ✓ حالا با دکمهٔ Source / Input ریموت به ورودی HDMI که PS5 به آن وصل است بروید.", Toast.LENGTH_LONG).show()
        moveTaskToBack(true)
    }

    // ---- the other screens

    private fun page(title: String, content: View): View = safe(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(k.row(
            k.button("بازگشت") { go(HOME) }.apply { tag = BACK },
            k.text(title, k.base + 5f, k.text, k.heavy),
            gap = 16,
        ))
        addView(k.scroll(k.column(content).apply { setPadding(k.dp(12), k.dp(4), k.dp(12), k.dp(24)) }), LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = k.dp(12) })
    })

    private fun linkScreen(): View {
        val into = k.column()
        val l = link ?: Ps5Link(this) { draw() }.also { link = it }
        l.build(into)
        if (Ps5.saved(this) != null) into.addView(k.button("تمام؛ برو به صفحهٔ اول", primary = true) { go(HOME) }.apply { tag = FIRST; layoutParams = lp(16) }, 1)
        return page("اتصال به PS5", into)
    }

    private fun lookRows(): View {
        val col = k.column(k.muted("تغییرها همان لحظه روی زیرنویس بازی دیده می‌شود.", small = true).apply { setPadding(0, 0, 0, k.dp(10)) })
        fun <V> choice(key: String, title: String, list: List<Triple<String, String, V>>, def: String) {
            val now = SubStyle.get(this, key, def)
            col.addView(line(if (col.childCount == 1) FIRST else key, R.drawable.ic_eye, title, list.firstOrNull { it.first == now }?.second ?: "") {
                k.pick(title, list.map { it.first to it.second }, now) { v ->
                    SubStyle.put(this, key, v)
                    TvLook.mark(this)
                    if (TvLook.apply(this, cfg)) cfg.flush()
                    draw()
                }
            })
        }
        choice("tv_size", "اندازه", TvLook.SIZES, "m")
        choice("tv_color", "رنگ", SubStyle.COLORS, "white")
        choice("tv_font", "فونت", TvLook.FONTS, "noto")
        choice("tv_bg", "پس‌زمینه", TvLook.BGS, "")
        choice("tv_place", "جا", TvLook.PLACES, "game")
        choice("tv_shift", "بالاتر یا پایین‌تر", TvLook.SHIFTS, "0")
        return col
    }

    private fun guide(): View {
        val col = k.column()
        for ((i, p) in GUIDE.withIndex()) col.addView(k.card(16, k.text(p.first, k.base + 1f, k.text, k.bold), k.text(p.second, k.base - 1f, k.muted).apply { setLineSpacing(0f, 1.35f); setPadding(0, k.dp(6), 0, 0) }).apply {
            // (each a stop for the remote, so the page can be read to its end)
            isFocusable = true
            tag = if (i == 0) FIRST else "g$i"
            layoutParams = lp(10)
        })
        return col
    }

    private fun support(): View {
        val said = k.text("", k.base - 1f, k.muted)
        val box = k.input("", "چه کردید و چه پیامی آمد؟") {}.apply { tag = FIRST }
        var sending = false
        val col = k.column(
            k.muted("مشکل یا پیشنهادتان را بنویسید. گزارش کامل برنامه و این تلویزیون هم همراهش فرستاده می‌شود؛ جواب‌ها را در «تاریخچهٔ جواب‌های پشتیبانی» (همین پایین) می‌توانید ببینید.", small = true),
            box.apply { layoutParams = lp(10) },
            k.button("ارسال به پشتیبانی", primary = true) {
                val m = box.text.toString().trim()
                if (sending) return@button
                if (m.length < 3) {
                    said.text = "اول مشکلتان را بنویسید (چند کلمه)."
                    return@button
                }
                sending = true
                said.text = "در حال ارسال…"
                Reports.manual(this, "support (TV app)", m) { id ->
                    ui {
                        sending = false
                        if (id != null) box.setText("")
                        said.text = if (id != null) "پیام شما رسید ✓ کد پیگیری: $id" else "ارسال نشد؛ اینترنت را بررسی کنید و دوباره بزنید."
                    }
                }
            }.apply { tag = "send"; layoutParams = lp(12) },
            said.apply { setPadding(0, k.dp(8), 0, k.dp(8)) },
        )
        col.addView(k.h3("تاریخچهٔ جواب‌های پشتیبانی"))
        val wait = k.muted("در حال گرفتن جواب‌ها…", small = true)
        col.addView(wait)
        Api.get(app.vitranslator.phone.Gtr.url + "/replies?all=1&key=" + Gamefa.token(this)) { j ->
            val list = j?.optJSONArray("replies")
            wait.text = if (list == null) "جواب‌ها گرفته نشد؛ اینترنت را بررسی کنید." else if (list.length() == 0) "هنوز جوابی از پشتیبانی نیامده." else "جواب‌های پشتیبانی"
            for (i in 0 until minOf(list?.length() ?: 0, 10)) {
                val r = list!!.getJSONObject(i)
                col.addView(k.card(14,
                    k.muted("پیام شما: " + r.optString("question"), small = true),
                    k.text("پشتیبانی گیمفا: " + r.optString("text"), k.base - 1f).apply { setLineSpacing(0f, 1.3f); setPadding(0, k.dp(6), 0, 0) },
                ).apply { isFocusable = true; layoutParams = lp(8) })
            }
        }
        return col
    }

    // ---- «نمایش روی برنامه‌های دیگر», which the subtitles over the HDMI input need, once

    private fun allow(): View {
        if (Settings.canDrawOverlays(this)) return k.column(
            k.text("✓ اجازه داده شده است.", k.base + 1f, k.ok, k.bold),
            k.button("شروع ترجمه", primary = true) {
                go(HOME)
                startIt()
            }.apply { tag = FIRST; layoutParams = lp(14) },
        )
        val inside = if (Inputs.passthrough(this).isEmpty()) Way.STREAM else Way.HDMI_INSIDE
        return k.column(
            k.text("برای اینکه زیرنویس روی تصویر HDMI بیاید، تلویزیون یک بار اجازهٔ «نمایش روی برنامه‌های دیگر» می‌خواهد. «اجازه دادن» را بزنید و در صفحه‌ای که باز می‌شود " + getString(R.string.app_name) + " را روشن کنید؛ بعد با «بازگشت» برگردید.", k.base, k.text).apply { setLineSpacing(0f, 1.35f) },
            k.button("اجازه دادن", primary = true) { askTv() }.apply { tag = FIRST; layoutParams = lp(16) },
            k.muted("اگر آن صفحه روی تلویزیون شما نیست، برنامه با تنظیمات خود تلویزیون اجازه می‌گیرد (قدم‌ها را می‌گوید).", small = true).apply { setPadding(0, k.dp(6), 0, 0) },
            k.button("بدون اجازه: بازی داخل برنامه") {
                Way.choose(this, inside)
                go(HOME)
                startIt()
            }.apply { tag = "inside"; layoutParams = lp(18) },
            k.muted("هیچ تنظیمی نمی‌خواهد؛ بازی داخل همین برنامه پخش می‌شود.", small = true).apply { setPadding(0, k.dp(6), 0, 0) },
        )
    }

    private fun askTv() {
        for (i in listOf(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))) try {
            if (i.resolveActivity(packageManager) != null) return startActivity(i)
        } catch (e: RuntimeException) {
            android.util.Log.w("TvActivity", "overlay page", e)
        }
        selfAllow()
    }

    /** No page for it on this TV: the app allows itself through the TV's own adb, which asks once (Gamefa TV 1.0.10, F121). */
    private fun selfAllow() {
        if (!SelfAdb.on(this)) return tell(
            (if (SelfAdb.devOptions(this)) "۱) «Developer options» از قبل باز است (تنظیمات › Device Preferences یا System)."
            else "۱) تنظیمات تلویزیون › Device Preferences (یا System) › About › روی «Build» هفت بار پشت سر هم OK بزنید تا پیام «You are now a developer» بیاید.") +
                "\n۲) در «Developer options» گزینهٔ «USB debugging» را روشن کنید. اگر «Network debugging» هم هست، آن را هم روشن کنید.\n۳) به گیمفا برگردید و دوباره «اجازه دادن» را بزنید.\n\nسخت است؟ «بازی داخل برنامه» هیچ تنظیمی نمی‌خواهد.",
            "باز کردن تنظیمات") { devSettings() }
        val wait = tellBox("در حال گرفتن اجازه…\n\nاگر روی تلویزیون پیام «Allow USB debugging?» آمد: «Always allow» را تیک بزنید و «OK» را بزنید.")
        io {
            val (r, why) = SelfAdb.grant(applicationContext)
            ui {
                try { wait.dismiss() } catch (e: RuntimeException) { }
                when (r) {
                    SelfAdb.Result.OK -> draw(fresh = true)
                    SelfAdb.Result.DENIED -> tell("اجازه داده نشد: پیام «Allow USB debugging?» رد شد یا وقتش تمام شد. «دوباره» را بزنید و این بار روی تلویزیون «OK» را بزنید.", "دوباره") { selfAllow() }
                    else -> tell("اجازه گرفته نشد. «بازی داخل برنامه» را بزنید؛ هیچ تنظیمی نمی‌خواهد." + (if (why.isEmpty()) "" else "\n\n($why)"))
                }
            }
        }
    }

    private fun devSettings() {
        for (w in listOf(if (SelfAdb.devOptions(this)) Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS else Settings.ACTION_DEVICE_INFO_SETTINGS, Settings.ACTION_SETTINGS)) try {
            return startActivity(Intent(w))
        } catch (e: RuntimeException) {
            // (not on this TV: the next)
        }
    }

    // ---- words in the middle of the screen

    private fun tellBox(s: String, action: String? = null, run: (() -> Unit)? = null): android.app.Dialog {
        var d: android.app.Dialog? = null
        val close = k.button(if (action == null) "باشه" else "بستن", primary = action == null) { d?.dismiss() }
        val buttons = if (action == null) k.row(close) else k.row(k.button(action, primary = true) { d?.dismiss(); run?.invoke() }, close, gap = 12)
        val words = ScrollView(this).apply {
            k.seenBar(this)
            // (long steps are read with the remote's up and down)
            isFocusable = true
            addView(k.text(s, k.base, k.text).apply { setLineSpacing(0f, 1.35f); setPadding(k.dp(6), 0, k.dp(6), 0) })
        }
        val most = (resources.displayMetrics.heightPixels * 0.62).toInt()
        val box = k.card(20, object : FrameLayout(this) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.AT_MOST))
        }.apply { addView(words, FrameLayout.LayoutParams(-1, -2)) }, k.gap(14), buttons).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        d = k.dialog(box)
        d.show()
        buttons.getChildAt(0).requestFocus()
        return d
    }

    private fun tell(s: String, action: String? = null, run: (() -> Unit)? = null) {
        tellBox(s, action, run)
    }

    private companion object {
        const val HOME = "home"
        const val LINK = "link"
        const val LOOK = "look"
        const val HELP = "help"
        const val SUPPORT = "support"
        const val ALLOW = "allow"
        const val LOCK = "lock"
        /** where the remote is when a screen opens */
        const val FIRST = "first"
        const val BACK = "back"

        val GUIDE = listOf(
            "کدام بازی‌ها؟" to "همهٔ بازی‌های فهرست «بازی شما» روی PS5، از GTA VI و Red Dead Redemption 2 تا The Witcher 3 و Elden Ring، با زیرنویس و دوبلهٔ فارسی. هر بازی را که انتخاب کنید، زیر آن نوشته شده چه چیزی فارسی می‌شود و چه چیزی باید در خود بازی روشن باشد.",
            "۱) یک حساب دوم PSN" to "یک حساب رایگان جدا روی PS5 بسازید (Add User) و با آن وارد PSN شوید. این حساب فقط برای وصل شدن برنامه است؛ بازی را با حساب خودتان ادامه می‌دهید. اگر برنامه با حساب بازی‌تان وصل شود، دستهٔ PS5 قطع می‌شود.",
            "۲) روشن کردن ریموت پلی" to "در PS5: Settings › System › Remote Play › Enable Remote Play را روشن کنید و کلید کنار «حساب دوم» را هم روشن کنید.",
            "۳) اتصال به PS5 (یک بار)" to "در صفحهٔ اول «اتصال به PS5» را بزنید: آیدی حساب دوم، پیدا کردن PS5، و کد ۸ رقمی‌ای که PS5 در Pair Device نشان می‌دهد. تلویزیون و PS5 باید به یک مودم وصل باشند. بهتر است هر دو با کابل شبکه وصل باشند.",
            "۴) هر بار بازی کردن" to "در PS5 با حساب خودتان وارد بازی شوید، زیرنویس انگلیسی و «Speaker Names» (اگر بازی آن را دارد) را در بازی روشن کنید، بعد برنامهٔ گیمفا را روی تلویزیون باز کنید، بازی‌تان را انتخاب کنید و «شروع ترجمه» را بزنید.",
            "بازی را کجا ببینم؟" to "«روی HDMI» بهترین است: همان تصویر همیشگی PS5، با زیرنویس فارسی رویش. اگر تلویزیون شما اجازه‌اش را نداد، «داخل برنامه از HDMI» را امتحان کنید. «داخل برنامه با ریموت پلی» روی همه کار می‌کند، ولی تصویر کمی دیرتر می‌آید.",
            "صدای بازی" to "وقتی برنامه وصل است، PS5 صدای HDMI را قطع می‌کند؛ برنامه خودش صدای بازی را از بلندگوی تلویزیون پخش می‌کند. ممکن است صدا کمی دیرتر از تصویر باشد.",
            "تصویر HDMI سیاه شد" to "در صفحهٔ اول «حالت سازگاری» را روشن کنید و ترجمه را دوباره شروع کنید. اگر درست نشد، «بازی را کجا می‌بینید؟» را عوض کنید.",
            "زیرنویس نمی‌آید" to "بازی درست را انتخاب کرده باشید، زیرنویس داخل بازی روشن و انگلیسی باشد و تلویزیون به اینترنت وصل باشد. اگر باز نیامد، از «پشتیبانی» پیام بدهید.",
            "پایان بازی" to "برنامه را دوباره باز کنید و «توقف ترجمه» را بزنید تا صدای HDMI برگردد.",
        )
    }
}
