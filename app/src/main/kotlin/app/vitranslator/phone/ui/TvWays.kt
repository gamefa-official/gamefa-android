package app.vitranslator.phone.ui

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import app.vitranslator.core.TvInstall
import app.vitranslator.core.tvInstallFind
import app.vitranslator.core.tvInstallWays
import app.vitranslator.phone.R
import app.vitranslator.phone.core.RustCore
import org.json.JSONArray
import org.json.JSONObject

/**
 * Gamefa on the television, every way of it (owner 2026-12-25: "we support all the ways, with full explanations, and the player
 * picks"): in an LG TV's own browser, or its app installed from this phone, no computer needed. The ways, their steps and every
 * text come from the shared code (gamefa-tvinstall), the same in all the apps; this only shows them.
 */
class TvWays(private val h: Host, private val connect: () -> Unit) {
    private val k = h.k
    val view: LinearLayout = k.column()
    private val body = k.column()
    private val work = k.column()
    private var ways = JSONArray()
    private var turn = 0
    private var way: JSONObject? = null

    init {
        // (back on this page while a TV is being installed: how it goes is shown again)
        work.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {
                work.post { if (job != null) way?.let { ready(it) } }
            }

            override fun onViewDetachedFromWindow(v: android.view.View) {}
        })
        h.io {
            val all = try { JSONArray(tvInstallWays(RustCore.port(h.act).toUShort())) } catch (e: Throwable) { JSONArray() }
            h.ui {
                ways = all
                draw()
            }
        }
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(top) }

    private fun draw() {
        view.removeAllViews()
        if (ways.length() == 0) return
        view.addView(k.section("گرفتن گیمفا روی تلویزیون"))
        view.addView(k.muted("گیمفا هنوز روی تلویزیون شما نیست؟ نوع تلویزیون را انتخاب کنید؛ همهٔ راه‌ها این‌جاست، هر کدام را دوست داشتید انتخاب کنید. کامپیوتر لازم نیست."))
        val names = (0 until ways.length()).map { it.toString() to ways.getJSONObject(it).optString("name") }
        if (brand >= names.size) brand = 0
        view.addView(k.segmented(names, brand.toString()) {
            brand = it.toInt()
            open = ""
            brandWays()
        }.apply { layoutParams = lp(12) })
        (body.parent as? ViewGroup)?.removeView(body)
        view.addView(body)
        brandWays()
    }

    private fun brandWays() {
        body.removeAllViews()
        val list = ways.getJSONObject(brand).getJSONArray("ways")
        // (one way only: open at once)
        if (list.length() == 1) open = list.getJSONObject(0).optString("kind")
        for (i in 0 until list.length()) {
            val w = list.getJSONObject(i)
            val on = open == w.optString("kind")
            body.addView(k.box(16,
                k.row(
                    k.grow(k.column(k.text(w.optString("title"), k.base + 1f, k.text, k.bold), k.muted(w.optString("who"), small = true).apply { setPadding(0, k.dp(4), 0, 0) })),
                    k.badge("آزمایشی"),
                    gap = 10,
                ),
            ).apply {
                layoutParams = lp(10)
                if (on) background = k.round(k.panel, 14, k.accentUi, 1.5)
                if (list.length() > 1) getChildAt(0).setOnClickListener {
                    open = if (on) "" else w.optString("kind")
                    brandWays()
                }
                if (on) steps(this, w)
            })
        }
    }

    private fun steps(to: LinearLayout, w: JSONObject) {
        val steps = w.getJSONArray("steps")
        for (i in 0 until steps.length()) to.addView(k.row(
            k.badge(k.fa(i + 1), true),
            k.grow(k.text(steps.getString(i), k.base, k.text).apply {
                setLineSpacing(0f, 1.3f)
                setTextIsSelectable(true)
            }),
            gap = 10,
        ).apply {
            gravity = android.view.Gravity.TOP
            layoutParams = lp(12)
        })
        val notes = w.getJSONArray("notes")
        for (i in 0 until notes.length()) to.addView(k.muted("• " + notes.getString(i), small = true).apply {
            setPadding(0, k.dp(if (i == 0) 14 else 6), 0, 0)
            setTextIsSelectable(true)
        })
        to.addView(k.callout(w.optString("trial")).apply { layoutParams = lp(12) })
        if (!w.optBoolean("install")) {
            to.addView(k.button("وصل کردن تلویزیون", primary = true) { connect() }.apply { layoutParams = lp(12) })
            return
        }
        val apps = w.getJSONArray("apps")
        if (apps.length() > 0) {
            if (app.isEmpty()) app = apps.getJSONArray(0).getString(0)
            to.addView(k.segmented((0 until apps.length()).map { apps.getJSONArray(it).let { a -> a.getString(0) to a.getString(1) } }, app) { app = it }.apply { layoutParams = lp(14) })
            to.addView(k.muted(w.optString("apps_note"), small = true).apply { setPadding(0, k.dp(6), 0, 0) })
        }
        (work.parent as? ViewGroup)?.removeView(work)
        to.addView(work.apply { layoutParams = lp(6) })
        ready(w)
    }

    /** the TV's address (found or typed), LG's code, and the button; or the installation going on */
    private fun ready(w: JSONObject) {
        val kind = w.optString("kind")
        way = w
        val now = job
        if (now != null && jobKind == kind) return follow(w, now)
        work.removeAllViews()
        val at = k.input(address[kind] ?: "", "192.168.1.30", ltr = true) { address[kind] = it.trim() }
        val found = k.column()
        work.addView(k.button("پیدا کردن تلویزیون", icon = R.drawable.ic_tv) {
            found.removeAllViews()
            found.addView(k.muted("در حال گشتن در وای‌فای خانه… (چند ثانیه)", small = true))
            h.io {
                val tvs = try { JSONArray(tvInstallFind(kind)) } catch (e: Throwable) { JSONArray() }
                h.ui {
                    found.removeAllViews()
                    if (tvs.length() == 0) found.addView(k.muted("پیدا نشد. تلویزیون روشن و روی همین وای‌فای باشد و فیلترشکن خاموش؛ یا آدرسش را خودتان بنویسید.", small = true))
                    for (i in 0 until tvs.length()) {
                        val t = tvs.getJSONObject(i)
                        found.addView(k.row(
                            k.icon(R.drawable.ic_tv, k.muted, 20),
                            k.grow(k.column(
                                k.text(t.optString("name"), k.base, k.text, k.bold),
                                k.muted(t.optString("address") + if (t.optBoolean("ready")) " · آمادهٔ نصب" else " · مرحله‌های بالا را هنوز کامل نکرده", small = true),
                            )),
                            k.button("انتخاب") { at.setText(t.optString("address")) },
                            gap = 10,
                        ).apply { layoutParams = lp(8) })
                    }
                    if (tvs.length() == 1) at.setText(tvs.getJSONObject(0).optString("address"))
                }
            }
        }.apply { layoutParams = lp(8) })
        work.addView(found.apply { layoutParams = lp(6) })
        work.addView(k.field("آدرس تلویزیون", at))
        val code = if (w.optString("code").isEmpty()) null else k.input("", "AB12CD", ltr = true) {}
        code?.let { work.addView(k.field(w.optString("code"), it)) }
        work.addView(k.button("نصب روی تلویزیون", primary = true) { start(w, kind, at.text.toString(), code?.text?.toString() ?: "") }.apply { layoutParams = lp(12) })
        if (w.optString("renew").isNotEmpty()) work.addView(k.button(w.optString("renew")) { start(w, "lg_renew", at.text.toString(), "") }.apply { layoutParams = lp(8) })
    }

    private fun start(w: JSONObject, ask: String, at: String, code: String) {
        val dir = h.act.filesDir.resolve("tvinstall").path
        val o = JSONObject().put("kind", ask).put("address", at.trim()).put("passphrase", code.trim()).put("app", app)
        jobKind = w.optString("kind")
        job = TvInstall.start(dir, o.toString())
        ready(w)
    }

    private fun follow(w: JSONObject, j: TvInstall) {
        val mine = ++turn
        work.keepScreenOn = true
        work.removeAllViews()
        val say = k.text("", k.base, k.text, k.bold).apply { setLineSpacing(0f, 1.3f) }
        val bar = ProgressBar(h.act, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val page = k.column()
        val stop = k.button("توقف") { j.stop() }
        work.addView(k.divider().apply { (layoutParams as? LinearLayout.LayoutParams)?.topMargin = k.dp(12) })
        work.addView(say.apply { layoutParams = lp(12) })
        work.addView(bar.apply { layoutParams = lp(8) })
        work.addView(page)
        work.addView(stop.apply { layoutParams = lp(10) })
        var opened = ""
        val tick = object : Runnable {
            override fun run() {
                if (job !== j || turn != mine || !work.isAttachedToWindow) return
                val s = JSONObject(j.state())
                log = s.optJSONArray("log")?.let { l -> (0 until l.length()).map { l.optString(it) } } ?: emptyList()
                if (s.optBoolean("done")) return done(w, s)
                say.text = s.optString("say")
                bar.isIndeterminate = s.isNull("percent")
                if (!s.isNull("percent")) bar.progress = s.optInt("percent")
                val url = s.optString("open")
                if (url != opened) {
                    opened = url
                    page.removeAllViews()
                    sign?.dismiss()
                    sign = null
                    if (url.isNotEmpty()) {
                        page.addView(k.button("باز کردن صفحهٔ سامسونگ", primary = true) { signIn(url) }.apply { layoutParams = lp(10) })
                        page.addView(k.link("باز نشد؟ در مرورگر گوشی باز کنید") {
                            try { h.act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { say.text = "مرورگری روی گوشی پیدا نشد." }
                        })
                    }
                }
                // (gone from the screen: the installation goes on, and is shown again when the page is)
                work.postDelayed(this, 400)
            }
        }
        work.post(tick)
    }

    private var sign: android.app.Dialog? = null

    /**
     * Samsung's own sign-in, shown inside the app: its answer comes back to this phone, and Android puts an app to sleep soon
     * after another one (the browser) covers it. Nothing typed there is seen by Gamefa. Closed when the answer is here.
     */
    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun signIn(url: String) {
        val web = android.webkit.WebView(h.act).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : android.webkit.WebViewClient() {}
            loadUrl(url)
        }
        val box = k.column(
            k.row(k.grow(k.text("ورود به حساب سامسونگ", k.base, k.text, k.bold).apply { setPadding(k.dp(14), 0, k.dp(14), 0) }), k.button("بستن") { sign?.dismiss() }).apply { setPadding(0, k.dp(6), k.dp(6), k.dp(6)) },
            web.apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) },
        ).apply {
            setBackgroundColor(k.panel)
            fitsSystemWindows = true
        }
        sign = android.app.Dialog(h.act, android.R.style.Theme_DeviceDefault_NoActionBar).apply {
            setContentView(box, ViewGroup.LayoutParams(-1, -1))
            window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setOnDismissListener { web.destroy() }
            show()
        }
    }

    private fun done(w: JSONObject, s: JSONObject) {
        sign?.dismiss()
        sign = null
        work.keepScreenOn = false
        val ok = s.optBoolean("ok")
        job = null
        work.removeAllViews()
        work.addView(k.callout(if (ok) s.optString("say") + (if (jobAsk(s) == "lg_renew") "" else "\n" + w.optString("after")) else s.optString("error"), if (ok) k.ok else k.err).apply {
            layoutParams = lp(12)
            setTextIsSelectable(true)
        })
        if (ok) work.addView(k.button("وصل کردن تلویزیون", primary = true) { connect() }.apply { layoutParams = lp(10) })
        work.addView(k.button(if (ok) "برگشت" else "دوباره") { ready(w) }.apply { layoutParams = lp(8) })
    }

    private fun jobAsk(s: JSONObject) = s.optJSONArray("log")?.optString(0)?.trim() ?: ""

    companion object {
        // (kept while the app runs: another tab and back shows the same place, and an installation goes on)
        private var brand = 0
        private var open = ""
        private var app = ""
        private val address = HashMap<String, String>()
        private var job: TvInstall? = null
        private var jobKind = ""

        /** the last installation's steps and what the TV said, for the support report (never a password or a key) */
        @Volatile
        var log: List<String> = emptyList()
            private set
    }
}
