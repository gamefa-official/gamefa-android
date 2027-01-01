package app.vitranslator.phone.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import app.vitranslator.phone.BuildConfig
import app.vitranslator.phone.R
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * gamefa (owner 2026-11-21): «درباره» in the bottom menu - the app, its version, the member, and
 * the update inside the app: the server's app.json is checked, the new APK downloads with a
 * progress bar (Android's DownloadManager, into Downloads), and «نصب» hands it to Android's own
 * installer screen. The app holds no install permission (Play Protect warns about apps that do).
 */
class About(private val act: Activity, private val k: Kit) {
    val view = k.seenBar(ScrollView(act)).apply { setBackgroundColor(k.bg) }
    private val main = Handler(Looper.getMainLooper())
    private val body = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(k.dp(20), k.dp(28), k.dp(20), k.dp(40))
    }
    // 0.5.15 (owner 2026-12-06: "«درباره برنامه» in three tabs: the information, the support with its history, the rest"):
    // [body] the first (version, subscription, update), these two the others; GuidePanel shows one at a time
    private fun col() = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(k.dp(20), k.dp(20), k.dp(20), k.dp(40))
    }
    val supportCol = col()
    /** 0.6.86 (owner 2026-12-29): «پشتیبانی» has two tabs, the message and the games asked for */
    private val wish = Wish.Tab(act, k)
    val moreCol = col()
    /** 0.6.31 (owner 2026-12-22): «اشتراک», a part of its own in «پشتیبانی»; the test app only for now */
    val subCol = col()
    /** 0.6.36 (owner 2026-12-22: "news in place of the poll"): «اخبار», from the server (gtr /news), the newest first */
    val newsCol = col()

    fun loadNews() {
        newsCol.removeAllViews()
        newsCol.addView(k.h3("اخبار"))
        val wait = k.muted("در حال گرفتن…", small = true).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(10), 0, k.dp(10)) }
        newsCol.addView(wait)
        Api.get(app.vitranslator.phone.Gtr.url + "/news?key=" + Gamefa.token(act) + "&v=" + BuildConfig.VERSION_NAME) { j ->
            val items = j?.optJSONArray("items")
            if (items == null) wait.text = "گرفته نشد؛ اینترنت را بررسی کنید و دوباره همین زبانه را بزنید."
            else {
                newsCol.removeView(wait)
                for (i in 0 until items.length()) newsCol.addView(newsItem(items.getJSONObject(i)))
            }
        }
    }

    private fun newsItem(n: org.json.JSONObject): View {
        val points = n.optJSONArray("points") ?: org.json.JSONArray()
        val rows = arrayListOf<View>(
            k.text(n.optString("title"), k.base + 0.5f, k.text, k.bold),
            k.muted(n.optString("day"), small = true),
            k.text(n.optString("text"), k.base - 0.5f, k.text).apply { setLineSpacing(0f, 1.35f) },
        )
        for (i in 0 until points.length()) rows += k.text("•  " + points.optString(i), k.base - 0.5f, k.text).apply { setLineSpacing(0f, 1.35f) }
        return k.card(12, *rows.toTypedArray()).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) } }
    }
    private val status = k.text("", k.base - 0.5f, k.text).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) }
    private val bar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        progressTintList = android.content.res.ColorStateList.valueOf(Shell.RED)
        visibility = View.GONE
    }
    private val action = button("بررسی نسخهٔ تازه") { check() }
    /** owner 2026-11-22: "a download that sticks needs a button that carries it on" */
    private val checkBtn = TextView(act).apply {
        text = "بررسی دانلود"
        textSize = 15f
        setTextColor(k.text)
        gravity = Gravity.CENTER
        background = k.round(k.panel, 14, k.line, 1)
        setPadding(k.dp(16), k.dp(12), k.dp(16), k.dp(12))
        visibility = View.GONE
        setOnClickListener { checkDownload() }
    }
    /** owner 2026-11-27: "if the install gave an error, the player can download again" (Android does not tell the app) */
    private val again = TextView(act).apply {
        text = "دانلود دوباره"
        textSize = 15f
        setTextColor(k.text)
        gravity = Gravity.CENTER
        background = k.round(k.panel, 14, k.line, 1)
        setPadding(k.dp(16), k.dp(12), k.dp(16), k.dp(12))
        visibility = View.GONE
        setOnClickListener { downloadAgain() }
    }
    private val autoRow = k.column()
    private val betaRow = k.column()

    /** owner 2026-11-22: a new version downloads by itself (on by default); the player only presses «نصب» */
    var ready: ((String) -> Unit)? = null
    /** owner 2026-11-22: the banner shows the download's percentage (it no longer sends you to «راهنما») */
    var progress: ((Int) -> Unit)? = null
    /** a beta taken back (or switched off) before it was installed: the banner's «نصب» goes */
    var gone: (() -> Unit)? = null
    // (0.4.94, owner 2026-11-28: "the update goes to half and starts again, and it is very slow"; nginx: three requests
    // for the APK from one phone in the same second): the download's state is the app's, not this screen's - a screen
    // made again (another app, back) started a second and third download of the same .part, slower and, at the end,
    // broken (sha), so from the start again
    private var downloading: Boolean
        get() = Dl.downloading
        set(v) { Dl.downloading = v }
    private var dlRun: Int
        get() = Dl.run
        set(v) { Dl.run = v }
    private var dlGot: Long
        get() = Dl.got
        set(v) { Dl.got = v }
    private var dlAll: Long
        get() = Dl.all
        set(v) { Dl.all = v }
    private var dlLastByte: Long
        get() = Dl.lastByte
        set(v) { Dl.lastByte = v }
    private var dlConn: HttpURLConnection?
        get() = Dl.conn
        set(v) { Dl.conn = v }
    private var dlArgs: Triple<List<String>, String, Pair<String, Long>>? = null
    private var readyName: String
        get() = Dl.ready
        set(v) { Dl.ready = v }

    init {
        view.addView(body)
    }

    /** owner 2026-11-22 («درباره» and «راهنما» in one tab, «درباره» on top): the page without its own scroller. */
    fun content(): View {
        view.removeView(body)
        return body
    }

    private fun button(s: String, click: () -> Unit) = TextView(act).apply {
        text = s
        textSize = 16f
        setTextColor(Color.WHITE)
        paint.isFakeBoldText = true
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(Shell.RED); cornerRadius = k.dp(14).toFloat() }
        setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(14))
        setOnClickListener { click() }
    }

    /** «نسخهٔ 0.6.59 (بتا)»; the server may name everyone's version after the page was first drawn */
    private val versionLine = k.text("", k.base - 1f, k.muted).apply { gravity = Gravity.CENTER }
    private fun versionText() = "نسخهٔ " + BuildConfig.VERSION_NAME +
        app.vitranslator.phone.Updater.betaWord(act)

    fun draw() {
        app.vitranslator.phone.Updater.versionLine(versionLine, ::versionText)
        if (body.childCount > 0) return
        body.addView(ImageView(act).apply { setImageResource(R.mipmap.ic_launcher) }, LinearLayout.LayoutParams(k.dp(88), k.dp(88)))
        body.addView(k.text("Gamefa", k.base + 8f, k.text, k.heavy).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(12), 0, 0) })
        body.addView(versionLine)
        body.addView(k.text(
            "برنامهٔ رسمی گیمفا برای گیمرهای فارسی‌زبان: زیرنویس و دوبلهٔ فارسی بازی‌ها، خبرها و مطالب سایت، پروفایل و پیام‌های خصوصی شما.",
            k.base - 0.5f, k.text,
        ).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.35f); setPadding(0, k.dp(16), 0, k.dp(8)) })

        card(
            "حساب" to Gamefa.name(act).ifEmpty { "حساب گیمفا" },
            // 0.6.88 (owner 2026-12-29: "in the information, under the account, the subscription number")
            "شمارهٔ اشتراک" to app.vitranslator.phone.run.Sub.number(act).ifEmpty { "…" },
            "سایت" to "gamefa.com",
            "ترجمه" to "هر جمله یک بار با هوش مصنوعی ترجمه و برای همه ذخیره می‌شود",
            "روی گوشی" to "${app.vitranslator.phone.run.Offline.size} جملهٔ ترجمه‌شده (بدون اینترنت و فوری)",
            "حافظه" to "… از ${app.vitranslator.phone.run.Storage.budgetMb(act)} مگابایت (جدا از خود برنامه)",
        )

        // 0.6.30/0.6.31 (owner 2026-12-22): the subscription (card to card) in its own part
        subCol.addView(SubShop.view(act, k), LinearLayout.LayoutParams(-1, -2))

        body.addView(k.h3("به‌روزرسانی"))
        body.addView(status, LinearLayout.LayoutParams(-1, -2))
        body.addView(bar, LinearLayout.LayoutParams(-1, k.dp(10)).apply { topMargin = k.dp(8) })
        body.addView(action, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) })
        body.addView(checkBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) })
        body.addView(again, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) })
        body.addView(autoRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) })
        drawAuto()
        body.addView(betaRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) })
        drawBeta()
        body.addView(k.muted("نصب را خود اندروید انجام می‌دهد؛ اگر اولین بار اجازهٔ «نصب برنامه‌های ناشناس» را برای برنامهٔ فایل‌ها یا دانلودها خواست، اجازه دهید. اطلاعات و ورود شما بعد از به‌روزرسانی می‌ماند.", small = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, k.dp(10), 0, 0)
        })

        // owner 2026-11-21: players write their problem to support (it reaches the owner on Telegram too);
        // 2026-11-23 (owner: "support under the update, above what's new")
        val message = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        wish.view.visibility = View.GONE
        supportCol.addView(k.segmented(listOf("message" to "پیام به پشتیبانی", "wish" to "بازی پیشنهادی"), "message") { t ->
            message.visibility = if (t == "message") View.VISIBLE else View.GONE
            wish.view.visibility = if (t == "wish") View.VISIBLE else View.GONE
            if (t == "wish") wish.load()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = k.dp(14) })
        supportCol.addView(message, LinearLayout.LayoutParams(-1, -2))
        supportCol.addView(wish.view, LinearLayout.LayoutParams(-1, -2))
        message.addView(k.h3("پیام به پشتیبانی"))
        message.addView(k.muted("مشکل، خطا یا پیشنهادتان را دقیق بنویسید (چه کردید و چه پیامی آمد). جواب‌ها را در «تاریخچهٔ جواب‌های پشتیبانی» (همین پایین) می‌توانید ببینید.", small = true).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
        })
        val supportText = android.widget.EditText(act).apply {
            hint = "مثلاً: تلویزیون وصل نمی‌شود و این پیام را می‌دهد…"
            setTextColor(k.text)
            setHintTextColor(k.muted)
            textSize = 15f
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(k.dp(14), k.dp(12), k.dp(14), k.dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
            // 0.6.18: what was written stays when the phone closed this screen behind the picture picker
            setText(Attach.draft)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    Attach.draft = s?.toString() ?: ""
                }
            })
        }
        message.addView(supportText)
        // 0.6.18 (owner 2026-12-17): a picture or a video of the problem with the message
        message.addView(Attach.view(act, k))
        val supportMsg = k.text("", k.base - 1f, k.text, k.bold).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(8), 0, 0) }
        var supportSending = false
        message.addView(k.button("ارسال به پشتیبانی", primary = true) {
            // 0.6.12 (#1176-#1180: 5 taps while it was sending = 5 copies of one message): one send at a time
            if (supportSending || Attach.busy) return@button
            val m = supportText.text.toString().trim()
            if (m.length < 5) {
                supportMsg.text = "اول مشکلتان را بنویسید (چند کلمه)."
                return@button
            }
            supportMsg.text = "در حال ارسال…"
            supportSending = true
            val send = {
                supportMsg.text = "در حال ارسال…"
                Reports.manual(act, "support", m) { id ->
                    supportSending = false
                    Attach.busy = false
                    if (id != null) {
                        supportText.setText("")
                        Attach.clear()
                        supportMsg.text = "پیام شما رسید ✓ کد پیگیری: $id"
                    } else {
                        Attach.changed?.invoke()
                        supportMsg.text = "ارسال نشد؛ اینترنت را بررسی کنید و دوباره بزنید."
                    }
                    Reports.sentDialog(act, id)
                }
            }
            // (the pictures and videos first, then the message that names them; nothing is lost when one does not go)
            if (Attach.items.isEmpty()) send() else {
                Attach.busy = true
                val key = Gamefa.token(act) ?: ""
                Thread {
                    val err = Attach.sendAll(key) { t -> main.post { if (supportSending) supportMsg.text = t } }
                    main.post {
                        if (err == null) send() else {
                            supportSending = false
                            Attach.busy = false
                            Attach.changed?.invoke()
                            supportMsg.text = err
                        }
                    }
                }.start()
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) } })
        message.addView(supportMsg)
        // owner 2026-11-23 ("under «send to support» the history of the answers gamefa gave them"): every answer in a window
        // (0.6.59, owner 2026-12-25: "the history, send and the Telegram group: the buttons of one size")
        message.addView(k.button("تاریخچهٔ جواب‌های پشتیبانی") { answers() }
            .apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } })
        // 0.6.20 (owner 2026-12-17: "the app's Telegram group, always there, under the history of support's messages")
        message.addView(k.button("گروه تلگرامی برنامه") { telegram() }.apply {
            setTextColor(android.graphics.Color.WHITE)
            background = k.round(android.graphics.Color.rgb(34, 139, 204), 10)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
        })


        // 0.6.37 (owner 2026-12-22): «سرور»: by itself, Iran or Turkey (0.6.42: in the main app too)
        moreCol.addView(TextView(act).apply {
            val g = app.vitranslator.phone.Gtr
            fun label() = "سرور: " + (g.CHOICES.firstOrNull { it.first == g.choice }?.second ?: "") + " · الان " + g.nowText() + " ›"
            text = label()
            textSize = 14f
            setTextColor(k.text)
            gravity = Gravity.CENTER
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(k.dp(16), k.dp(10), k.dp(16), k.dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { text = label() }
                override fun onViewDetachedFromWindow(v: View) {}
            })
            setOnClickListener {
                val btn = this
                android.app.AlertDialog.Builder(act)
                    .setTitle("سرور ترجمه")
                    .setSingleChoiceItems(g.CHOICES.map { it.second }.toTypedArray(), g.CHOICES.indexOfFirst { it.first == g.choice }) { d, i ->
                        d.dismiss()
                        val c = g.CHOICES[i].first
                        act.getSharedPreferences("gamefa", 0).edit().putString("server", c).apply()
                        btn.text = "سرور: " + g.CHOICES[i].second + " · در حال بررسی…"
                        g.choose(c) {
                            act.runOnUiThread {
                                btn.text = label()
                                if (c == "tr" && g.url != g.TURKEY || c == "ir" && g.url == g.TURKEY)
                                    android.widget.Toast.makeText(act, "این سرور الان جواب نمی‌دهد؛ تا برگشتنش سرور دیگر استفاده می‌شود.", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    .setNegativeButton("بستن", null)
                    .show()
            }
        })
        // 0.6.89 (F318): the settings in a file, and back from it (a new phone, or after the app was removed)
        moreCol.addView(TextView(act).apply {
            text = "پشتیبان تنظیمات ›"
            textSize = 14f
            setTextColor(k.text)
            gravity = Gravity.CENTER
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(k.dp(16), k.dp(10), k.dp(16), k.dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
            setOnClickListener {
                android.app.AlertDialog.Builder(act)
                    .setTitle("پشتیبان تنظیمات")
                    .setItems(arrayOf("ذخیره در فایل", "برگرداندن از فایل")) { _, i -> if (i == 0) SettingsFile.save(act) else SettingsFile.restore(act) }
                    .setNegativeButton("بستن", null)
                    .show()
            }
        })
        moreCol.addView(k.muted("ظاهر زیرنویس، دوبله، تصویر و پروفایل‌هایی که ساخته‌اید در یک فایل می‌ماند. حساب گیمفا و اتصال PS5 و ایکس‌باکس در فایل نیست؛ روی گوشی تازه دوباره وصل شوید.", small = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, k.dp(6), 0, 0)
        })
        // 0.5.3 (owner 2026-12-05): how much the app may keep (site pages, dub voices), 100 MB to 1 GB
        moreCol.addView(TextView(act).apply {
            fun label() = "اندازهٔ حافظهٔ موقت: " + mbText(app.vitranslator.phone.run.Storage.budgetMb(act)) + " ›"
            text = label()
            textSize = 14f
            setTextColor(k.text)
            gravity = Gravity.CENTER
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(k.dp(16), k.dp(10), k.dp(16), k.dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
            setOnClickListener {
                val btn = this
                val list = app.vitranslator.phone.run.Storage.CHOICES
                val now = list.indexOf(app.vitranslator.phone.run.Storage.budgetMb(act))
                android.app.AlertDialog.Builder(act)
                    .setTitle("اندازهٔ حافظهٔ موقت")
                    .setSingleChoiceItems(list.map { mbText(it) + if (it == app.vitranslator.phone.run.Storage.DEFAULT_MB) " (پیش‌فرض)" else "" }.toTypedArray(), now) { d, w ->
                        app.vitranslator.phone.run.Storage.setBudgetMb(act, list[w])
                        btn.text = label()
                        d.dismiss()
                        // (smaller: emptied down to it now)
                        Thread { app.vitranslator.phone.run.Storage.trim(act.applicationContext) }.start()
                    }
                    .setMessage(null)
                    .setNegativeButton("انصراف", null)
                    .show()
            }
        })
        moreCol.addView(k.muted("صفحه‌های ذخیره‌شدهٔ سایت و صداهای دوبله تا این اندازه روی گوشی می‌مانند (بیشتر: دوبله و صفحه‌ها سریع‌تر و اینترنت کمتر). بستهٔ ترجمهٔ آفلاین و نقشه‌های دانلودشده جدا حساب می‌شوند.", small = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, k.dp(6), 0, 0)
        })

        moreCol.addView(TextView(act).apply {
            text = "پاک کردن حافظهٔ موقت"
            textSize = 14f
            setTextColor(k.text)
            gravity = Gravity.CENTER
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(k.dp(16), k.dp(10), k.dp(16), k.dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
            setOnClickListener {
                val btn = this
                android.app.AlertDialog.Builder(act)
                    .setTitle("پاک کردن حافظهٔ موقت؟")
                    .setMessage(
                        "این‌ها پاک می‌شوند: صفحه‌های ذخیره‌شدهٔ سایت، صداهای دوبلهٔ ذخیره‌شده و فایل نسخه‌های دانلودشدهٔ برنامه.\n\n" +
                            "بعد از پاک کردن، صفحه‌ها و صداها دوباره از اینترنت دانلود می‌شوند (اینترنت مصرف می‌شود و دوبله تا دانلود دوباره کمی دیرتر پخش می‌شود).\n\n" +
                            "ورود شما، تنظیمات و ترجمه‌های ذخیره‌شده پاک نمی‌شوند.",
                    )
                    .setNegativeButton("نه", null)
                    .setPositiveButton("پاک کن") { _, _ -> clearNow(btn) }
                    .show()
            }
        })


        // owner 2026-11-25: the report-only button is gone; a support message carries the same report with the player's words
        // owner 2026-11-21: an exit button (and the account's log-out, here too)
        moreCol.addView(k.button("خروج از برنامه") {
            android.app.AlertDialog.Builder(act)
                .setTitle("خروج از برنامه؟")
                .setMessage("ترجمه و دوبله (اگر روشن است) قطع می‌شود و برنامه کامل بسته می‌شود. حساب شما وارد می‌ماند.")
                .setNegativeButton("نه", null)
                .setPositiveButton("خروج") { _, _ ->
                    app.vitranslator.phone.run.TranslateService.stop(act)
                    act.finishAndRemoveTask()
                    // (0.5.3, K4: after the WebViews closed with the activity, not 0.6 s in, while they were still running)
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 2500)
                }
                .show()
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(24) } })
        moreCol.addView(k.button("خروج از حساب گیمفا", danger = true) {
            android.app.AlertDialog.Builder(act)
                .setTitle("خروج از حساب؟")
                .setMessage("از حساب گیمفا در این گوشی خارج می‌شوید و برای استفاده دوباره باید وارد شوید.")
                .setNegativeButton("نه", null)
                .setPositiveButton("خروج از حساب") { _, _ ->
                    app.vitranslator.phone.run.TranslateService.stop(act)
                    Gamefa.logout(act)
                }
                .show()
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) } })

        moreCol.addView(k.text("وبسایت گیمفا", k.base, Shell.RED, k.bold).apply {
            gravity = Gravity.CENTER
            setPadding(0, k.dp(24), 0, k.dp(4))
            setOnClickListener { open(Gamefa.SITE) }
        })
        // owner 2026-12-28: "our packs under Gamefa's licence, copying them forbidden" (the same words in each app, on the site and in each pack)
        moreCol.addView(k.muted("© گیمفا. ترجمه‌ها، دوبله‌ها و بسته‌های آفلاین فارسی گیمفا با هزینه و زمان زیاد ساخته شده‌اند و همهٔ حقوق آن‌ها محفوظ است. کپی، بازنشر، فروش یا استفاده از آن‌ها در برنامه، سایت یا بستهٔ دیگر بدون اجازهٔ کتبی گیمفا ممنوع است. نام بازی‌ها و متن اصلی آن‌ها متعلق به سازندگان بازی‌هاست و بخش‌هایی که از دیگران است مجوز خودش را دارد.", small = true).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
            setPadding(0, k.dp(16), 0, 0)
        })
        // owner 2026-11-24: "no VI Translator name anywhere, Gamefa's own app": the open-source credits (the licence's notice)
        // only behind «مجوزهای متن‌باز»
        moreCol.addView(k.muted("PlayStation و PS Remote Play نشان‌های سونی هستند؛ این برنامه ساختهٔ سونی یا راک‌استار نیست. مجوزهای متن‌باز", small = true).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
            setPadding(0, k.dp(10), 0, 0)
            setOnClickListener {
                android.app.AlertDialog.Builder(act)
                    .setTitle("مجوزهای متن‌باز")
                    .setMessage("این برنامه بر پایهٔ نرم‌افزارهای متن‌باز ساخته شده و با همان مجوز منتشر می‌شود (GNU AGPL-3.0؛ بدون هیچ ضمانتی):\n\n• VI Translator (AGPL-3.0؛ بخشی از ترجمهٔ فارسی GTA VI هم از آن است: CC BY-SA 4.0)\n• chiaki-ng (AGPL-3.0)\n• LiteRT-LM (Apache-2.0)\n• مدل Gemma 4 گوگل (Apache-2.0: apache.org/licenses/LICENSE-2.0)\n\nکد این برنامه: github.com/gamefa-official/gamefa-android")
                    .setPositiveButton("باشه", null)
                    .show()
            }
        })
        check()
    }

    private fun card(vararg rows: Pair<String, String>) {
        val c = k.column()
        for ((a, b) in rows) c.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, k.dp(6), 0, k.dp(6))
            addView(k.text(a, k.base - 1f, k.muted, k.bold), LinearLayout.LayoutParams(k.dp(70), -2))
            val value = k.text(b, k.base - 1f, k.text)
            addView(value, LinearLayout.LayoutParams(0, -2, 1f))
            // gamefa 0.6.6 ("Hang: Storage.size", 3 phones): every file kept is counted (a downloaded map: tens of thousands),
            // so not on the main thread; the number comes when it is known
            if (a == "حافظه") Thread {
                val mb = app.vitranslator.phone.run.Storage.used(act) / 1048576
                act.runOnUiThread { value.text = b.replace("…", mb.toString()) }
            }.start()
        })
        body.addView(k.card(14, c), LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) })
    }

    /** The app's Telegram group: in the Telegram app (any of them), or its page in the browser when there is none. */
    private fun telegram() {
        try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=app_gamefa")))
        } catch (e: Exception) {
            open("https://t.me/app_gamefa")
        }
    }

    private fun open(url: String) {
        try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            // no browser
        }
    }

    private fun clearNow(btn: TextView) {
        btn.text = "در حال پاک کردن…"
        Thread {
            app.vitranslator.phone.run.Storage.trim(act, webToo = true)
            val mb = app.vitranslator.phone.run.Storage.used(act) / 1048576
            act.runOnUiThread { btn.text = "پاک شد ✓ حافظهٔ استفاده‌شده: $mb مگابایت" }
        }.start()
    }

    private fun drawAuto() {
        autoRow.removeAllViews()
        val on = autoOn(act)
        autoRow.addView(k.column(
            k.row(k.grow(k.text("به‌روزرسانی خودکار", k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
            k.muted("نسخهٔ تازه خودش دانلود می‌شود؛ فقط «نصب» را بزنید.", small = true),
        ).apply {
            background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
            setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
            setOnClickListener {
                act.getSharedPreferences("gamefa", 0).edit().putBoolean("auto_update", !on).apply()
                drawAuto()
                if (!on) autoUpdate()
            }
        })
    }

    /**
     * owner 2026-12-25 ("can the player switch beta updates on; a beta first, and if the players are happy with it, for
     * everyone"): off from the start. The same app and login; the file tested is the very one that goes to everyone.
     */
    private fun drawBeta() {
        betaRow.removeAllViews()
        val on = betaOn(act)
        betaRow.addView(k.column(
            k.row(k.grow(k.text("نسخهٔ آزمایشی (بتا)", k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
            k.muted("کارهای تازه را زودتر از بقیه می‌گیرید و امتحان می‌کنید؛ ممکن است هنوز ایراد داشته باشند. اگر چیزی درست کار نکرد، از «پیام به پشتیبانی» بگویید. هر وقت خاموشش کنید، آخرین نسخهٔ اصلی (همان که همه دارند) دریافت می‌شود و با «نصب» به آن برمی‌گردید؛ حساب و تنظیمات شما می‌ماند.", small = true),
        ).apply {
            background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
            setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
            setOnClickListener {
                act.getSharedPreferences("gamefa", 0).edit().putBoolean("beta_updates", !on).putBoolean("beta_back", on).remove("update_checked").apply()
                drawBeta()
                ask(act) { j ->
                    dropWithdrawn(j)
                    // (switched off: everyone's version is fetched at once, the switch being the player's yes)
                    if (!downloading && readyName.isEmpty()) check(auto = autoOn(act) || j?.optBoolean("back") == true)
                }
            }
        })
    }

    /** What is downloading, or waiting for «نصب», is no longer offered (a beta taken back, or betas switched off): it goes. */
    private fun dropWithdrawn(j: org.json.JSONObject?): Boolean {
        val has = if (downloading) Dl.version else readyVersion()
        if (j == null || !withdrawn(has, version(j), BuildConfig.VERSION_NAME)) return false
        if (downloading) {
            dlRun++
            kick()
            downloading = false
        }
        readyName = ""
        dlArgs = null
        act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.listFiles()?.forEach { if (it.name.startsWith(FILE)) it.delete() }
        act.getSharedPreferences("gamefa", 0).edit().remove("update_checked").putBoolean("update_newer", false).apply()
        bar.visibility = View.GONE
        checkBtn.visibility = View.GONE
        again.visibility = View.GONE
        action.visibility = View.VISIBLE
        action.text = "دوباره بررسی کن"
        action.setOnClickListener { check() }
        gone?.invoke()
        return true
    }

    /** Shell, at start: with the switch on, a newer version is fetched quietly. */
    fun autoUpdate() {
        if (autoOn(act)) check(auto = true)
    }

    /** owner 2026-11-23: every answer gamefa's support gave this member (gtr 0.29.4 /replies?all=1), the newest first. */
    private fun answers() {
        val col = k.column()
        col.addView(k.text("تاریخچهٔ جواب‌های پشتیبانی", k.base + 1f, k.text, k.heavy).apply { gravity = Gravity.CENTER })
        val wait = k.muted("در حال گرفتن…", small = true).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(10), 0, k.dp(10)) }
        col.addView(wait)
        var d: android.app.Dialog? = null
        col.addView(k.button("بستن", primary = true) { d?.dismiss() }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) } })
        d = k.dialog(k.seenBar(android.widget.ScrollView(act)).apply { addView(k.card(18, col)) })
        d?.window?.setLayout((act.resources.displayMetrics.widthPixels * 0.92).toInt(), (act.resources.displayMetrics.heightPixels * 0.8).toInt())
        d?.show()
        Api.get(app.vitranslator.phone.Gtr.url + "/replies?all=1&key=" + Gamefa.token(act)) { j ->
            val list = j?.optJSONArray("replies")
            if (list == null) {
                wait.text = "گرفته نشد؛ اینترنت را بررسی کنید."
                return@get
            }
            if (list.length() == 0) {
                wait.text = "هنوز جوابی از پشتیبانی نیامده. پیامتان را بالا بنویسید؛ جواب همین‌جا می‌آید."
                return@get
            }
            col.removeView(wait)
            for (i in 0 until list.length()) {
                val r = list.getJSONObject(i)
                val at = java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US).format(java.util.Date(r.optLong("at") * 1000))
                col.addView(k.card(14,
                    k.muted("پیام شما: " + r.optString("question"), small = true).apply { setLineSpacing(0f, 1.3f) },
                    k.text("پشتیبانی گیمفا (" + at + "): " + r.optString("text"), k.base - 0.5f, k.text).apply { setLineSpacing(0f, 1.35f); setPadding(0, k.dp(6), 0, 0) },
                ).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } }, col.childCount - 1)
            }
        }
    }

    /** The banner's «دریافت»: the download starts at once (no stop in «راهنما»). */
    fun downloadNow() {
        if (readyName.isNotEmpty()) return installReady()
        check(auto = true)
    }

    fun isDownloading() = downloading
    /** 0.4.75: how far the download is, for the forced update's screen */
    fun percent() = pct()

    private fun check(auto: Boolean = false) {
        // (0.4.94, owner 2026-11-28: "from the start only when a new update came out and the last one was not at 100%"):
        // while one downloads, only a newer version than it stops it, and the new one starts
        if (downloading) {
            watch()
            ask(act) { j ->
                val v = j?.let { version(it) } ?: return@ask
                if (!downloading || v == Dl.version || !isNewer(j)) return@ask
                val urls = listOf(j.optString("url"), j.optString("mirror"), app.vitranslator.phone.Gtr.swap(j.optString("mirror"))).filter { it.isNotEmpty() }.distinct()
                if (urls.isNotEmpty()) newer(urls, v, j.optString("sha256"), j.optLong("size"))
            }
            return
        }
        // (downloaded already: the quiet check leaves it to the banner's «نصب»)
        if (readyName.isNotEmpty()) return if (auto) Unit else installReady()
        status.text = "در حال بررسی…"
        action.visibility = View.GONE
        // (owner 2026-11-27: the test app updates itself too, from its own dl/test/test.json: never Gamefa's app.json,
        // so neither app ever installs the other; a test build is newer by its build number)
        ask(act) { j ->
            val v = j?.let { version(it) } ?: ""
            // (0.4.79: and the mirror under the backup address while app.gamefa.com does not answer)
            val urls = listOf(j?.optString("url") ?: "", j?.optString("mirror") ?: "", app.vitranslator.phone.Gtr.swap(j?.optString("mirror") ?: ""))
                .filter { it.isNotEmpty() }.distinct()
            action.visibility = View.VISIBLE
            when {
                j == null -> {
                    status.text = "بررسی نشد؛ اینترنت را بررسی کنید."
                    action.text = "دوباره بررسی کن"
                    action.setOnClickListener { check() }
                }
                v.isEmpty() || urls.isEmpty() || !isNewer(j) -> {
                    status.text = if (j.optBoolean("none")) "فعلاً همین نسخه می‌ماند؛ نسخهٔ بعدی خودش می‌آید." else "شما آخرین نسخه را دارید ✓"
                    action.text = "دوباره بررسی کن"
                    action.setOnClickListener { check() }
                }
                else -> {
                    val sha = j.optString("sha256")
                    val size = j.optLong("size")
                    if (auto) {
                        download(urls, v, sha, size)
                    } else {
                        status.text = if (goingBack(v)) "نسخهٔ اصلی آماده است: $v" else "نسخهٔ تازه آماده است: $v"
                        action.text = "دریافت نسخهٔ $v"
                        action.setOnClickListener { download(urls, v, sha, size) }
                    }
                }
            }
        }
    }

    private fun hex(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = inp.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun pct() = if (dlAll > 0) (100 * dlGot / dlAll).toInt() else 0

    /**
     * The update downloaded by the app itself (2026-11-22: Android's DownloadManager, once stuck, could not
     * be made to go on): into the app's own Downloads folder as .part, carried on from where it stopped
     * (Range) - after 20 s with nothing, on the other server (play.gamefa.com, app.gamefa.com) - and
     * checked (sha256 of app.json) before it becomes Gamefa-<version>.apk.
     */
    private fun download(urls: List<String>, v: String, sha: String, size: Long) {
        // (0.4.94: the forced screen asked again every 2 s while app.json was on its way; each answer started its own
        // download into the same .part while the one before was still writing: broken at the end, so from 0% again)
        if (downloading) return watch()
        start(urls, v, sha, size)
    }

    /** a newer version than the one downloading: that one stopped (its half file goes), this one from the start */
    private fun newer(urls: List<String>, v: String, sha: String, size: Long) {
        dlRun++
        kick()
        downloading = false
        start(urls, v, sha, size)
    }

    private fun start(urls: List<String>, v: String, sha: String, size: Long) {
        val dir = act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return open(urls.first())
        val name = "$FILE$v.apk"
        dlArgs = Triple(urls, v, sha to size)
        // only this version on the phone (its half download is kept, to go on with)
        dir.listFiles()?.forEach { if (!it.name.startsWith(name)) it.delete() }
        val part = File(dir, "$name.part")
        val apk = File(dir, name)
        if (apk.isFile && (sha.isEmpty() || hex(apk) == sha)) return done(name)
        downloading = true
        Dl.version = v
        again.visibility = View.GONE
        val gen = ++dlRun
        dlGot = part.length()
        dlAll = size
        dlLastByte = System.currentTimeMillis()
        action.visibility = View.GONE
        checkBtn.visibility = View.VISIBLE
        bar.visibility = View.VISIBLE
        status.text = "در حال دریافت…"
        Thread {
            var tries = 0
            while (gen == dlRun) {
                val url = urls[tries % urls.size]
                try {
                    // (0.4.94, owner 2026-11-28: "once a download starts nothing may stop it or start it again: to the end,
                    // or on from where it was cut"): more on the phone than the file is a broken .part, the only case
                    // (with a wrong sha256 at the end) that starts from 0
                    if (size > 0 && part.length() > size) part.delete()
                    val have = part.length()
                    // (all of it on the phone already - the app was closed before it was checked: checked now)
                    if (size > 0 && have == size) {
                        finish(part, apk, sha, name)?.let { return@Thread }
                        continue
                    }
                    val c = URL(url).openConnection() as HttpURLConnection
                    dlConn = c
                    c.connectTimeout = 15000
                    c.readTimeout = 20000
                    if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
                    val code = c.responseCode
                    if (code == 416) {
                        c.disconnect()
                        // (the server has no more after what is here: all of it, if the size is right)
                        if (finish(part, apk, sha, name) != null) return@Thread
                        throw java.io.IOException("416")
                    }
                    if (code != 200 && code != 206) throw java.io.IOException("HTTP $code")
                    // (0.4.94: a server that sends the whole file to a Range: what is on the phone already is
                    // skipped in it, not downloaded from 0% again)
                    val skip = if (code == 200 && have > 0) have else 0L
                    val append = code == 206 || skip > 0
                    val len = c.contentLengthLong
                    if (len > 0) dlAll = if (code == 206) have + len else len
                    var got = if (append) have else 0L
                    FileOutputStream(part, append).use { out ->
                        c.inputStream.use { inp ->
                            val buf = ByteArray(64 * 1024)
                            var left = skip
                            while (left > 0 && gen == dlRun) {
                                val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                                if (n < 0) break
                                left -= n
                                dlLastByte = System.currentTimeMillis()
                            }
                            if (left > 0) throw java.io.IOException("short")
                            while (gen == dlRun) {
                                val n = inp.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                got += n
                                dlGot = got
                                dlLastByte = System.currentTimeMillis()
                                tries = 0
                            }
                        }
                    }
                    c.disconnect()
                    if (gen != dlRun) return@Thread
                    if (dlAll > 0 && part.length() < dlAll) throw java.io.IOException("short")
                    if (finish(part, apk, sha, name) != null) return@Thread
                    throw java.io.IOException("sha")
                } catch (e: Exception) {
                    if (gen != dlRun) return@Thread
                    tries++
                    // (0.4.94: it never gives up - without internet it waits and goes on by itself, from where it was)
                    main.post { status.text = if (tries < 10) "اتصال قطع شد؛ ادامهٔ دانلود از همان‌جا… (${pct()}٪)" else "اینترنت وصل نیست؛ وقتی وصل شد دانلود خودش از همان‌جا (${pct()}٪) ادامه می‌دهد." }
                    try {
                        Thread.sleep(if (tries < 10) 2000L else 15000L)
                    } catch (e2: InterruptedException) {
                        return@Thread
                    }
                }
            }
        }.start()
        val tick = object : Runnable {
            override fun run() {
                if (gen != dlRun || !downloading) return
                bar.progress = pct()
                progress?.invoke(pct())
                val mb = { b: Long -> "%.1f".format(b / 1048576.0) }
                if (System.currentTimeMillis() - dlLastByte < 5000) status.text = "در حال دریافت… ${pct()}٪ (${mb(dlGot)} از ${mb(dlAll)} مگابایت)"
                // 20 s with nothing: the connection is dropped and the download goes on (the other server)
                if (System.currentTimeMillis() - dlLastByte > 20_000) kick()
                main.postDelayed(this, 1000)
            }
        }
        main.post(tick)
    }

    /** the whole file on the phone: checked (sha256 of app.json) and made the APK; null when it is broken (then from 0) */
    private fun finish(part: File, apk: File, sha: String, name: String): Unit? {
        if (sha.isNotEmpty() && hex(part) != sha) {
            part.delete()
            dlGot = 0
            return null
        }
        apk.delete()
        // (named before the rename: the cleaning in [Storage] never sees it without an owner)
        readyName = name
        part.renameTo(apk)
        downloading = false
        main.post { done(name) }
        return Unit
    }

    /** a download started from another screen: its progress shown here too */
    private var watching = false
    private fun watch() {
        if (watching) return
        watching = true
        action.visibility = View.GONE
        bar.visibility = View.VISIBLE
        val tick = object : Runnable {
            override fun run() {
                if (!downloading) {
                    watching = false
                    bar.visibility = View.GONE
                    if (readyName.isNotEmpty()) done(readyName)
                    return
                }
                bar.progress = pct()
                progress?.invoke(pct())
                status.text = "در حال دریافت… ${pct()}٪"
                main.postDelayed(this, 1000)
            }
        }
        main.post(tick)
    }

    private fun kick() {
        dlLastByte = System.currentTimeMillis()
        val c = dlConn
        Thread { try { c?.disconnect() } catch (e: Exception) { } }.start()
    }

    /** «دانلود دوباره»: the downloaded file away, and the update downloaded from the start. */
    private fun downloadAgain() = redownload()

    /** (0.4.94, owner: "a «دانلود دوباره» button: when the install says it cannot parse the package, from the start")
     *  also on the banner and the forced screen; the download starts at once */
    fun redownload() {
        if (downloading) return
        again.visibility = View.GONE
        readyName = ""
        act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.listFiles()?.forEach { if (it.name.startsWith("Gamefa-")) it.delete() }
        dlArgs?.let { (u, v, sp) -> download(u, v, sp.first, sp.second) } ?: check(auto = true)
    }

    /** the version downloaded and waiting for «نصب» ("0.4.94", or "0.4.94-b154" for a test build) */
    fun readyVersion() = readyName.removePrefix(FILE).removeSuffix(".apk")

    /** «بررسی دانلود»: going on, or stuck - then carried on from where it stopped. */
    private fun checkDownload() {
        if (!downloading) {
            dlArgs?.let { (u, v, sp) -> download(u, v, sp.first, sp.second) } ?: check()
            return
        }
        if (System.currentTimeMillis() - dlLastByte < 4000) {
            status.text = "دانلود درست جلو می‌رود: ${pct()}٪"
        } else {
            status.text = "دانلود گیر کرده بود؛ از همان‌جا (${pct()}٪) دوباره وصل شد…"
            kick()
        }
    }

    private fun done(name: String) {
        downloading = false
        readyName = name
        bar.progress = 100
        bar.visibility = View.GONE
        checkBtn.visibility = View.GONE
        status.text = (if (goingBack(readyVersion())) "نسخهٔ اصلی (${readyVersion()}) دریافت شد" else "نسخهٔ تازه دریافت شد") + ". «نصب» را بزنید و در صفحهٔ اندروید «به‌روزرسانی» یا «نصب» را تأیید کنید. اگر نصب خطا داد، «دانلود دوباره» را بزنید."
        action.visibility = View.VISIBLE
        action.text = "نصب"
        action.setOnClickListener { installReady() }
        again.visibility = View.VISIBLE
        ready?.invoke(name)
    }

    /** downloaded, waiting for «نصب» */
    fun isReady() = readyName.isNotEmpty()

    /** The downloaded version, to the installer (the banner's «نصب»). */
    fun installReady() {
        if (readyName.isEmpty()) return
        if (!betaOn(act)) return install(readyName)
        // (a beta found bad is taken back at once: asked right before it is installed; no answer: installed)
        ask(act) { j ->
            if (dropWithdrawn(j)) status.text = "این نسخهٔ آزمایشی پس گرفته شد؛ نسخهٔ بعدی خودش می‌آید."
            else if (readyName.isNotEmpty()) install(readyName)
        }
    }

    /**
     * Android's own installer for the downloaded APK. The first time Android asks to allow installing
     * from Gamefa: that settings page is opened, and «نصب» again installs.
     */
    private fun install(name: String) {
        // (0.4.94: the file gone from the phone - the installer would only say "There was a problem parsing the package":
        // downloaded again, by itself)
        val f = act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, name) }
        if (f == null || !f.isFile) {
            readyName = ""
            status.text = "فایل نسخهٔ تازه روی گوشی نبود؛ دوباره دریافت می‌شود…"
            dlArgs?.let { (u, v, sp) -> download(u, v, sp.first, sp.second) } ?: check(auto = true)
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) {
            status.text = "یک بار: در صفحه‌ای که باز می‌شود «اجازه از این منبع» (Allow from this source) را روشن کنید و برگردید، بعد «نصب» را بزنید."
            try {
                act.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
            } catch (e: Exception) {
                // no such screen on this phone
            }
            return
        }
        try {
            act.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(app.vitranslator.phone.run.ApkProvider.uri(act.packageName, name), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            status.text = "صفحهٔ نصب باز نشد؛ برنامه را یک بار ببندید و باز کنید و دوباره «نصب» را بزنید."
        }
    }

    /** the one download of the app (see [downloading]) */
    private object Dl {
        @Volatile var downloading = false
        @Volatile var run = 0
        @Volatile var got = 0L
        @Volatile var all = 0L
        @Volatile var lastByte = 0L
        @Volatile var conn: HttpURLConnection? = null
        @Volatile var ready = ""
        @Volatile var version = ""
    }

    companion object {
        /** the downloaded update's name on the phone: Gamefa-0.4.94.apk */
        const val FILE = "Gamefa-"
        fun version(j: org.json.JSONObject): String = j.optString("version")
        fun isNewer(j: org.json.JSONObject?): Boolean {
            if (j == null) return false
            return !j.optBoolean("none") && (j.optBoolean("back") || Shell.newer(j.optString("version"), BuildConfig.VERSION_NAME))
        }

        /** the update being downloaded (its .part) or downloaded and waiting for «نصب»: never cleaned away */
        fun inUse(file: String): Boolean {
            val v = Dl.version
            if (v.isEmpty() || !(Dl.downloading || Dl.ready.isNotEmpty())) return false
            return file == "$FILE$v.apk" || file == "$FILE$v.apk.part"
        }

        /** «نسخهٔ آزمایشی (بتا)»: the player's own switch, off from the start */
        fun betaOn(ctx: android.content.Context) = ctx.getSharedPreferences("gamefa", 0).getBoolean("beta_updates", false)

        /** is the beta file's version the one to offer? only when newer than everyone's (a finished beta is the same version) */
        fun takeBeta(all: String, beta: String) = beta.isNotEmpty() && Shell.newer(beta, all)

        /** [has], downloaded or downloading, is newer than all that is offered now: it was taken back; or it was everyone's
         *  version to go back to from a beta, [installed], which is wanted again */
        fun withdrawn(has: String, offered: String, installed: String) =
            has.isNotEmpty() && offered.isNotEmpty() && (Shell.newer(has, offered) || (has != offered && !Shell.newer(has, installed)))

        /** [v], waiting for «نصب», is everyone's version for a player leaving a beta */
        fun goingBack(v: String) = Shell.newer(BuildConfig.VERSION_NAME, v)

        /** The version offered to this phone: everyone's, or with the switch on the beta when that is newer; null: no answer.
         *  "back": everyone's, older than this beta, after the switch was turned off; "none": nothing Android would take. */
        fun ask(ctx: android.content.Context, done: (org.json.JSONObject?) -> Unit) {
            val url = app.vitranslator.phone.Gtr.url
            Api.get("$url/dl/app.json") { all ->
                if (all == null) return@get done(null)
                app.vitranslator.phone.Updater.heard(ctx, version(all))
                if (!betaOn(ctx)) return@get fitting(ctx, all, done)
                Api.get("$url/dl/app-beta.json") { b ->
                    fitting(ctx, if (b != null && b.optString("url").isNotEmpty() && takeBeta(version(all), version(b))) b else all, done)
                }
            }
        }

        private fun fitting(ctx: android.content.Context, want: org.json.JSONObject, done: (org.json.JSONObject?) -> Unit) {
            val p = ctx.getSharedPreferences("gamefa", 0)
            val me = BuildConfig.VERSION_NAME
            p.edit().putString("update_news", want.optJSONObject("news")?.toString() ?: "").apply()
            val back = goingBack(version(want)) && !betaOn(ctx) && p.getBoolean("beta_back", false)
            // (back on everyone's version, or past it)
            if (!goingBack(version(want)) && p.contains("beta_back")) p.edit().remove("beta_back").apply()
            if (!back && !Shell.newer(version(want), me)) return done(want)
            val code = app.vitranslator.phone.Updater.code(ctx)
            if (app.vitranslator.phone.Updater.fits(want, me, code)) return done(want.put("back", back))
            Api.get(app.vitranslator.phone.Gtr.url + "/dl/app-steps.json") { s ->
                done(s?.let { app.vitranslator.phone.Updater.step(want, it, code).put("back", back) })
            }
        }

        /** for the support report: "beta updates on, everyone has 0.6.56" */
        fun betaLine(ctx: android.content.Context) =
            (if (betaOn(ctx)) "on" else "off") + ", everyone's version " + (ctx.getSharedPreferences("gamefa", 0).getString("public_v", "") ?: "").ifEmpty { "not asked yet" }

        fun autoOn(ctx: android.content.Context) = ctx.getSharedPreferences("gamefa", 0).getBoolean("auto_update", true)
    }

    private fun mbText(mb: Int) = if (mb >= 1000) "۱ گیگابایت" else String.format(java.util.Locale("fa"), "%d مگابایت", mb)
}
