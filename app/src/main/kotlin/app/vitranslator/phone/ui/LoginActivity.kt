package app.vitranslator.phone.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.EditText
import android.widget.ScrollView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.R
import java.security.SecureRandom

/**
 * gamefa: the app's first screen until a gamefa member has logged in. The button opens
 * gamefa.com/?gfapp_login=1&state=… in the browser (the site's own SMS login, then a confirm
 * button); the site answers with intent://login?token=&state=&name=…, package com.gamefa.translator,
 * which lands here (singleTask). The state must be the one this phone sent.
 *
 * (0.4.95, owner 2026-11-29: "everyone logs in or signs up with their phone number and an SMS code, inside the app,
 * exactly like the site - choosing a username too, because the site is a social network"): the same page now opens
 * inside the app, not in the browser, so joining and logging in are the site's own (gft-sms-login: number, code,
 * username, name, password, its limits and bans) and stay so whenever the site changes. The confirm page is pressed
 * by the app itself (only in this WebView, never by a link) and its intent:// answer is caught here.
 * The key has no end date: the member stays in until they log out themselves.
 *
 * (0.4.95, owner 2026-11-29: "make the phone login a part of the app itself, not a site page loading"): the screens
 * are the app's own (number, password, code, sign-up with username / name / email / password, a new password after
 * «فراموشی رمز»); each step goes to POST gamefa.com/wp-json/gfapp/v1/native (gft-app-login 1.9.8), which runs the
 * site's own step (gft-sms-login gfsl/v1/<step>: its limits, bans and words) and gives the key with step "done".
 * A step the app does not draw (addphone, confirmphone, mainphone), or a site without 1.9.8 (404), opens the site's
 * page in the WebView as before. A member already logged in is never asked again: the saved key is kept by updates.
 */
class LoginActivity : Activity() {
    private lateinit var msg: TextView
    private lateinit var root: FrameLayout
    private var web: WebView? = null
    private var form: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Gamefa.token(this).isNotEmpty() && intent?.data == null) {
            toMain()
            return
        }
        window.decorView.setBackgroundColor(BG)
        @Suppress("DEPRECATION")
        window.statusBarColor = BG
        @Suppress("DEPRECATION")
        window.navigationBarColor = BG
        root = FrameLayout(this).apply { addView(build(), FrameLayout.LayoutParams(-1, -1)) }
        setContentView(root)
        Remote.watch(root)
        Gamefa.fitInsets(this)
        // (0.6.55, F219: the login ended: why)
        intent?.getStringExtra(WHY)?.takeIf { it.isNotEmpty() }?.let { show(it) }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun build(): View {
        val logo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96)).apply { bottomMargin = dp(18) }
        }
        val title = TextView(this).apply {
            text = "Gamefa"
            textSize = 24f
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
        }
        val sub = TextView(this).apply {
            text = "زیرنویس و ترجمهٔ فارسی بازی‌ها\nبرای استفاده با حساب کاربری گیمفا وارد شوید."
            textSize = 15f
            setTextColor(MUTED)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.35f)
            setPadding(0, dp(10), 0, dp(28))
        }
        val button = TextView(this).apply {
            text = "ورود با حساب گیمفا"
            textSize = 17f
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(RED)
                cornerRadius = dp(14).toFloat()
            }
            setPadding(dp(16), dp(15), dp(16), dp(15))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            setOnClickListener { phoneScreen() }
        }
        val note = TextView(this).apply {
            text = "با شمارهٔ موبایل وارد شوید؛ حساب ندارید؟ همان‌جا مثل سایت ثبت‌نام کنید.\nتا خودتان «خروج» را نزنید، در برنامه می‌مانید."
            textSize = 12.5f
            setTextColor(MUTED)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.35f)
            setPadding(0, dp(16), 0, 0)
        }
        cardMsg = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(255, 150, 150))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
            visibility = View.GONE
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(28), dp(28), dp(28))
            addView(logo)
            addView(title)
            addView(sub)
            addView(button)
            addView(note)
            addView(cardMsg)
        }
        msg = cardMsg
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BG)
            addView(card, LinearLayout.LayoutParams(Remote.width(this@LoginActivity, 520), -2).apply { setMargins(dp(8), 0, dp(8), 0) })
        }
    }

    private fun open() {
        form?.let { root.removeView(it) }
        form = null
        current = null
        stack.clear()
        msg = cardMsg
        val b = ByteArray(18).also { SecureRandom().nextBytes(it) }
        val state = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        getSharedPreferences("gamefa", MODE_PRIVATE).edit().putString("login_state", state).apply()
        msg.visibility = View.GONE
        web?.let { root.removeView(it); it.destroy() }
        val w = WebView(this).apply {
            setBackgroundColor(BG)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.textZoom = 100
            settings.userAgentString = settings.userAgentString + " " + Gamefa.AGENT
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    // the site's answer: intent://login?token=&state=&name=#Intent;scheme=gamefatranslator;...
                    if (u.scheme == "intent" || u.scheme == "gamefatranslator") {
                        val q = Uri.parse("gamefatranslator://login?" + (u.encodedQuery ?: ""))
                        close()
                        handle(Intent(Intent.ACTION_VIEW, q))
                        return true
                    }
                    val host = u.host ?: ""
                    if (u.scheme == "https" && (host == "gamefa.com" || host.endsWith(".gamefa.com"))) return false
                    // (anything else: the browser, not this login page)
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e: Exception) {}
                    return true
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (!request.isForMainFrame || web !== view) return
                    val message = when (error.errorCode) {
                        ERROR_HOST_LOOKUP -> LoginErrors.dns
                        ERROR_CONNECT -> LoginErrors.connect
                        ERROR_TIMEOUT -> LoginErrors.timeout
                        ERROR_FAILED_SSL_HANDSHAKE -> LoginErrors.tls
                        else -> "صفحهٔ ورود باز نشد (کد مرورگر ${error.errorCode})."
                    }
                    close()
                    show(if (noActiveNetwork()) LoginErrors.offline else message)
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (!request.isForMainFrame || web !== view) return
                    close()
                    show(LoginErrors.http(response.statusCode))
                }

                override fun onPageFinished(view: WebView, url: String) {
                    // logged in: the site's «ورود و بازگشت به برنامه» page; this WebView presses it (once a page)
                    if (url.contains("gfapp_login=1")) {
                        view.evaluateJavascript(
                            "(function(){if(window.__gf)return;var f=document.querySelector('form[action*=\"gfapp_login\"]');" +
                                "if(f){window.__gf=1;f.submit();}})()", null)
                    }
                }
            }
        }
        web = w
        root.addView(w, FrameLayout.LayoutParams(-1, -1))
        w.loadUrl("${Gamefa.SITE}/?gfapp_login=1&state=$state")
    }

    // ---- the app's own login screens (0.4.95) ----

    private val ui = Handler(Looper.getMainLooper())
    private var busy = false
    private var phone = ""
    private var local = ""

    /** the number in a sentence, whole and left to right (owner 2026-12-23: its groups, with spaces between, came in reverse) */
    private val shown get() = LoginErrors.ltr(local)
    private var ticket = ""
    private var purpose = ""
    private var waitUntil = 0L
    private val stack = ArrayList<Pair<String, () -> Unit>>()
    private var current: Pair<String, () -> Unit>? = null
    private lateinit var cardMsg: TextView

    /** a screen: title, words, the boxes and buttons, and an error line under them */
    private fun screen(key: String, again: () -> Unit, title: String, words: String?, body: LinearLayout.() -> Unit) {
        current?.let { if (it.first != key) stack.add(it) }
        current = key to again
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(26), dp(30), dp(26), dp(30))
            setBackgroundColor(BG)
            addView(ImageView(this@LoginActivity).apply {
                setImageResource(R.mipmap.ic_launcher)
                layoutParams = LinearLayout.LayoutParams(dp(64), dp(64)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(14) }
            })
            addView(TextView(this@LoginActivity).apply {
                text = title
                textSize = 21f
                setTextColor(Color.WHITE)
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
            })
            if (words != null) addView(TextView(this@LoginActivity).apply {
                text = words
                textSize = 14f
                setTextColor(MUTED)
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.35f)
                setPadding(0, dp(8), 0, dp(6))
            })
            body()
            msg = TextView(this@LoginActivity).apply {
                textSize = 14f
                setTextColor(Color.rgb(255, 150, 150))
                gravity = Gravity.CENTER
                setPadding(0, dp(14), 0, 0)
                visibility = View.GONE
            }
            addView(msg)
        }
        val sv = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(BG)
            addView(LinearLayout(this@LoginActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(col, LinearLayout.LayoutParams(Remote.width(this@LoginActivity, 520), -2))
            }, FrameLayout.LayoutParams(-1, -1))
        }
        form?.let { root.removeView(it) }
        form = sv
        root.addView(sv, FrameLayout.LayoutParams(-1, -1))
        // (the remote goes to the first box, not to the button of the screen under this one)
        if (Remote.TV) sv.post { sv.requestFocus(View.FOCUS_DOWN) }
    }

    private fun back() {
        if (busy) return
        if (stack.isEmpty()) {
            form?.let { root.removeView(it) }
            form = null
            current = null
            msg = cardMsg
            return
        }
        current = null
        stack.removeAt(stack.size - 1).second.invoke()
    }

    private fun LinearLayout.box(hint: String, type: Int, ltr: Boolean = true, err: MutableMap<String, TextView>? = null, key: String = ""): EditText {
        val e = EditText(this@LoginActivity).apply {
            this.hint = hint
            inputType = type
            textSize = 16f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(110, 118, 132))
            isSingleLine = true
            if (ltr) { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.CENTER } else gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.rgb(24, 27, 34))
                setStroke(dp(1), Color.rgb(48, 54, 66))
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(14), dp(13), dp(14), dp(13))
        }
        addView(e, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        if (err != null) {
            val t = TextView(this@LoginActivity).apply {
                textSize = 12.5f
                setTextColor(Color.rgb(255, 150, 150))
                setPadding(dp(4), dp(4), dp(4), 0)
                visibility = View.GONE
            }
            addView(t)
            err[key] = t
        }
        return e
    }

    private fun LinearLayout.main(label: String, go: () -> Unit): TextView {
        val b = TextView(this@LoginActivity).apply {
            text = label
            textSize = 17f
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(RED); cornerRadius = dp(14).toFloat() }
            setPadding(dp(16), dp(15), dp(16), dp(15))
            setOnClickListener { if (!busy) go() }
        }
        addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        return b
    }

    private fun LinearLayout.link(label: String, go: () -> Unit): TextView {
        val t = TextView(this@LoginActivity).apply {
            text = label
            textSize = 14.5f
            setTextColor(Color.rgb(120, 170, 255))
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(4))
            setOnClickListener { if (!busy) go() }
        }
        addView(t, LinearLayout.LayoutParams(-1, -2))
        return t
    }

    private fun phoneScreen() {
        ticket = ""
        purpose = ""
        lateinit var num: EditText
        screen("phone", ::phoneScreen, "ورود یا ثبت‌نام", "شمارهٔ موبایلتان را بنویسید. اگر عضو گیمفا نیستید، بعد از کد پیامکی همین‌جا ثبت‌نام می‌کنید.") {
            num = box("۰۹۱۲۳۴۵۶۷۸۹", InputType.TYPE_CLASS_PHONE)
            if (phone.isNotEmpty()) num.setText(local.ifEmpty { phone })
            main("ادامه") { step("phone", mapOf("phone" to num.text.toString())) }
            link("ورود با نام کاربری یا ایمیل") { passScreen(byName = true) }
            // (a TV has no browser)
            if (!Remote.TV) link("ورود از طریق سایت (اگر در سایت گیمفا وارد شده‌اید)") { siteLogin() }
        }
    }

    // ---- 0.4.97 (owner 2026-12-04: "a login through the site too: whoever is logged in on the site gets into the app
    // without typing the number and password"): the site's own page in the phone's browser, where the member is already
    // logged in (gft-app-login: gfapp_login=1&state=&port=); its «ورود و بازگشت به برنامه» sends the key to this app's
    // 127.0.0.1 page, which hands it back to this very app (its own package: Gamefa or testgamefa) by an intent; the
    // site's /claim is asked as well (every 2 s, 10 minutes), for a browser that does not open 127.0.0.1.
    private var siteGen = 0
    private var siteServer: java.net.ServerSocket? = null
    private var siteToken: Pair<String, String>? = null

    private fun siteLogin() {
        val b = ByteArray(18).also { SecureRandom().nextBytes(it) }
        val state = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        getSharedPreferences("gamefa", MODE_PRIVATE).edit().putString("login_state", state).apply()
        val gen = ++siteGen
        try { siteServer?.close() } catch (e: Exception) {}
        val srv = try {
            java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).also { it.soTimeout = 2000 }
        } catch (e: Exception) { null }
        siteServer = srv
        val until = System.currentTimeMillis() + 10 * 60_000L
        val pkg = packageName
        if (srv != null) Thread {
            while (gen == siteGen && System.currentTimeMillis() < until) {
                val c = try { srv.accept() } catch (e: java.net.SocketTimeoutException) { continue } catch (e: Exception) { break }
                try {
                    c.soTimeout = 5000
                    val line = c.getInputStream().bufferedReader().readLine() ?: ""
                    val path = line.split(" ").getOrNull(1) ?: ""
                    val q = if (path.startsWith("/gfapp-login?")) path.substringAfter("?") else ""
                    val back = "intent://login?$q#Intent;scheme=gamefatranslator;package=$pkg;end"
                    val html = if (q.isEmpty()) "<!DOCTYPE html><meta charset=utf-8>" else
                        "<!DOCTYPE html><html dir=rtl><head><meta charset=utf-8><meta name=viewport content='width=device-width'></head>" +
                        "<body style='background:#0f1115;color:#e9ecf1;font-family:sans-serif;text-align:center;padding:40px 18px'>" +
                        "<p>ورود انجام شد. اگر برنامه خودش باز نشد، روی دکمه بزنید.</p>" +
                        "<a href='" + back.replace("'", "%27") + "' style='display:block;background:#e4002b;color:#fff;padding:14px;border-radius:12px;text-decoration:none'>بازگشت به برنامه</a>" +
                        "<script>setTimeout(function(){location.href=document.querySelector('a').href},300)</script></body></html>"
                    val body = html.toByteArray()
                    c.getOutputStream().apply {
                        write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray())
                        write(body)
                        flush()
                    }
                } catch (e: Exception) {
                } finally {
                    try { c.close() } catch (e: Exception) {}
                }
            }
            try { srv.close() } catch (e: Exception) {}
        }.start()
        Thread {
            Thread.sleep(3000)
            while (gen == siteGen && System.currentTimeMillis() < until) {
                try {
                    val k = URL("${Gamefa.SITE}/wp-json/gfapp/v1/claim").openConnection() as HttpURLConnection
                    k.connectTimeout = 15000; k.readTimeout = 15000
                    k.requestMethod = "POST"; k.doOutput = true
                    k.setRequestProperty("Content-Type", "application/json")
                    k.outputStream.use { it.write(JSONObject().put("state", state).toString().toByteArray()) }
                    if (k.responseCode == 200) {
                        val j = JSONObject(k.inputStream.bufferedReader().readText())
                        val t = j.optString("token")
                        if (Regex("gfa_[0-9a-f]{48}").matches(t)) {
                            ui.post { if (gen == siteGen) siteDone(t, j.optString("name")) }
                            return@Thread
                        }
                    }
                } catch (e: Exception) {}
                Thread.sleep(2000)
            }
        }.start()
        val port = srv?.localPort ?: 0
        val url = "${Gamefa.SITE}/?gfapp_login=1&state=$state" + (if (port > 0) "&port=$port" else "")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
            show("در مرورگر، اگر در سایت گیمفا وارد شده‌اید «ورود و بازگشت به برنامه» را بزنید؛ اگر نه، اول در سایت وارد شوید. بعد به برنامه برگردید.", error = false)
        } catch (e: Exception) {
            siteGen++
            show("مرورگری برای باز کردن سایت پیدا نشد؛ با شماره یا نام کاربری وارد شوید.")
        }
    }

    /** the key from /claim: kept, and the app goes on (now, or when it comes back from the browser) */
    private fun siteDone(token: String, name: String) {
        siteGen++
        try { siteServer?.close() } catch (e: Exception) {}
        if (Gamefa.token(this).isNotEmpty()) return
        getSharedPreferences("gamefa", MODE_PRIVATE).edit().remove("login_state").apply()
        Gamefa.save(this, token, name.take(80))
        siteToken = token to name
        if (resumed) toMain()
    }

    private var resumed = false

    override fun onResume() {
        super.onResume()
        resumed = true
        if (siteToken != null && !isFinishing) toMain()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
    }

    override fun onDestroy() {
        siteGen++
        try { siteServer?.close() } catch (e: Exception) {}
        super.onDestroy()
    }

    private fun passScreen(byName: Boolean = false) {
        lateinit var who: EditText
        lateinit var pass: EditText
        screen("pass$byName", { passScreen(byName) }, "ورود با رمز", if (byName) null else "رمز حساب گیمفای $shown را بنویسید.") {
            if (byName) who = box("نام کاربری، ایمیل یا شمارهٔ موبایل", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            pass = box("رمز", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            main("ورود") {
                step("password", mapOf("login" to (if (byName) who.text.toString() else phone), "password" to pass.text.toString()))
            }
            if (!byName) {
                link("ورود با کد پیامکی") { step("code", mapOf("phone" to phone, "otp" to "1")) }
                link("رمز را فراموش کرده‌ام") { step("code", mapOf("phone" to phone, "forgot" to "1")) }
            } else {
                link("رمز را فراموش کرده‌ام") { phoneScreen(); show("شمارهٔ موبایل حسابتان را بنویسید، بعد «ادامه» و «رمز را فراموش کرده‌ام» را بزنید.") }
            }
        }
    }

    private fun codeScreen() {
        lateinit var code: EditText
        lateinit var again: TextView
        val words = when (purpose) {
            "register" -> "کد پیامک‌شده به $shown را بنویسید؛ بعد حساب گیمفایتان را می‌سازید."
            "forgot" -> "کد پیامک‌شده به $shown را بنویسید؛ بعد رمز تازه می‌گذارید."
            else -> "کد پیامک‌شده به $shown را بنویسید."
        }
        screen("code", ::codeScreen, "کد پیامکی", words) {
            code = box("کد", InputType.TYPE_CLASS_NUMBER)
            main("تأیید") {
                val f = mutableMapOf("phone" to phone, "code" to code.text.toString())
                if (ticket.isNotEmpty()) f["ticket"] = ticket
                if (purpose == "forgot") f["forgot"] = "1"
                step("verify", f)
            }
            again = link("") {
                if (System.currentTimeMillis() < waitUntil) return@link
                val f = mutableMapOf("phone" to phone)
                if (ticket.isNotEmpty()) f["ticket"] = ticket
                if (purpose == "forgot") f["forgot"] = "1"
                if (purpose == "otp") f["otp"] = "1"
                step("code", f)
            }
            link("شمارهٔ دیگر") { stack.clear(); current = null; phoneScreen() }
        }
        val mine = form
        val tick = object : Runnable {
            override fun run() {
                if (form !== mine) return
                val left = ((waitUntil - System.currentTimeMillis()) / 1000).toInt()
                again.text = if (left > 0) "ارسال دوبارهٔ کد تا $left ثانیهٔ دیگر" else "ارسال دوبارهٔ کد"
                again.alpha = if (left > 0) 0.5f else 1f
                if (left > 0) ui.postDelayed(this, 1000)
            }
        }
        tick.run()
    }

    private fun registerScreen() {
        val err = HashMap<String, TextView>()
        lateinit var user: EditText
        lateinit var name: EditText
        lateinit var mail: EditText
        lateinit var pass: EditText
        screen("register", ::registerScreen, "ساخت حساب گیمفا", "مثل ثبت‌نام در سایت: نام کاربری (حرف و عدد انگلیسی و «_»)، نامی که بقیه می‌بینند، ایمیل و رمز.") {
            user = box("نام کاربری (انگلیسی)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, true, err, "username")
            name = box("نام نمایشی", InputType.TYPE_CLASS_TEXT, false, err, "name")
            mail = box("ایمیل", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, true, err, "email")
            pass = box("رمز (دست‌کم ۸ نویسه)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, true, err, "password")
            main("ساخت حساب و ورود") {
                err.values.forEach { it.visibility = View.GONE }
                step("register", mapOf("ticket" to ticket, "username" to user.text.toString().trim(), "name" to name.text.toString().trim(),
                    "email" to mail.text.toString().trim(), "password" to pass.text.toString()), err)
            }
        }
    }

    private fun setpassScreen() {
        val err = HashMap<String, TextView>()
        lateinit var pass: EditText
        screen("setpass", ::setpassScreen, "رمز تازه", "یک رمز تازه برای حسابتان بگذارید (دست‌کم ۸ نویسه).") {
            pass = box("رمز تازه", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, true, err, "password")
            main("ذخیره و ورود") { step("setpass", mapOf("ticket" to ticket, "password" to pass.text.toString()), err) }
        }
    }

    /** F245: this login is on the site inside the app as well */
    @Volatile
    private var siteIn = false

    /** one step on the site; the answer picks the next screen */
    private fun step(name: String, fields: Map<String, String>, err: Map<String, TextView>? = null) {
        busy = true
        show("…", error = false)
        Thread {
            var code = 0
            var failure: String? = null
            var connection: HttpURLConnection? = null
            var j = JSONObject()
            try {
                val body = JSONObject().put("step", name)
                fields.forEach { (k, v) -> body.put(k, v) }
                val c = URL("${Gamefa.SITE}/wp-json/gfapp/v1/native").openConnection() as HttpURLConnection
                connection = c
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.useCaches = false
                c.instanceFollowRedirects = false
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("User-Agent", Gamefa.AGENT)
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                code = c.responseCode
                val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                j = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
                // F245: the login the site gives with this answer is the web view's too (the site inside the app)
                siteIn = code == 200 && j.optString("step") == "done" && SiteLogin.keep(c)
            } catch (e: java.io.IOException) {
                failure = if (code >= 300) LoginErrors.http(code) else LoginErrors.transport(e, noActiveNetwork())
            } catch (e: Exception) {
                failure = "برنامه نتوانست درخواست ورود را کامل کند. دوباره امتحان کنید."
            } finally {
                connection?.disconnect()
            }
            ui.post {
                busy = false
                if (isFinishing) return@post
                val message = failure
                if (message != null) show(message) else answer(code, j, err)
            }
        }.start()
    }

    private fun noActiveNetwork(): Boolean =
        getSystemService(ConnectivityManager::class.java)?.let { it.activeNetwork == null } == true

    private fun answer(code: Int, j: JSONObject, err: Map<String, TextView>?) {
        if (code < 100) {
            show(LoginErrors.invalid)
            return
        }
        // a site without gft-app-login 1.9.8 yet: the site's own page, as before
        if (code == 404 && j.optString("code") == "rest_no_route") {
            open()
            return
        }
        if (code != 200) {
            val f = j.optJSONObject("fields")
            if (f != null && err != null) {
                f.keys().forEach { k -> err[k]?.let { it.text = f.optString(k); it.visibility = View.VISIBLE } }
            }
            val w = j.optInt("wait", 0)
            if (w > 0) waitUntil = System.currentTimeMillis() + w * 1000L
            show(LoginErrors.http(code, j.optString("message")))
            return
        }
        j.optString("phone").takeIf { it.isNotEmpty() }?.let { phone = it }
        j.optString("local").takeIf { it.isNotEmpty() }?.let { local = it.replace(" ", "") }
        if (j.has("ticket")) ticket = j.optString("ticket")
        when (j.optString("step")) {
            "password" -> passScreen()
            "code" -> {
                purpose = j.optString("purpose")
                waitUntil = System.currentTimeMillis() + j.optInt("wait", 60) * 1000L
                codeScreen()
            }
            "register" -> registerScreen()
            "setpass" -> setpassScreen()
            "emailsent" -> {
                stack.clear(); current = null
                phoneScreen()
                show("ایمیل تأیید به ${j.optString("email")} فرستاده شد. روی لینک آن بزنید، بعد همین‌جا وارد شوید.", error = false)
            }
            "done" -> {
                val token = j.optString("token")
                if (!Regex("gfa_[0-9a-f]{48}").matches(token)) {
                    show("ورود کامل نشد؛ دوباره امتحان کنید.")
                    return
                }
                Gamefa.save(this, token, j.optString("name").take(80), siteIn)
                toMain()
            }
            "" -> show(LoginErrors.invalid)
            // addphone, confirmphone, mainphone: the site's page does these
            else -> open()
        }
    }

    private fun close() {
        web?.let { root.removeView(it); it.stopLoading(); it.destroy() }
        web = null
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val w = web
        when {
            w == null && form != null -> back()
            w == null -> @Suppress("DEPRECATION") super.onBackPressed()
            w.canGoBack() -> w.goBack()
            else -> close()
        }
    }

    private fun handle(i: Intent?) {
        val u = i?.data ?: return
        if (u.scheme != "gamefatranslator" || u.host != "login") return
        // (0.4.97: the site's login already came by /claim; the browser's answer is the same login)
        if (Gamefa.token(this).isNotEmpty()) { toMain(); return }
        val p = getSharedPreferences("gamefa", MODE_PRIVATE)
        val want = p.getString("login_state", "") ?: ""
        val token = u.getQueryParameter("token") ?: ""
        val state = u.getQueryParameter("state") ?: ""
        if (want.isEmpty() || state != want) {
            show("این ورود از این گوشی شروع نشده بود؛ دوباره روی «ورود با حساب گیمفا» بزنید.")
            return
        }
        if (!Regex("gfa_[0-9a-f]{48}").matches(token)) {
            show("ورود کامل نشد؛ دوباره امتحان کنید.")
            return
        }
        p.edit().remove("login_state").apply()
        Gamefa.save(this, token, (u.getQueryParameter("name") ?: "").take(80))
        toMain()
    }

    private fun show(s: String, error: Boolean = true) {
        msg.setTextColor(if (error) Color.rgb(255, 150, 150) else MUTED)
        msg.text = s
        msg.visibility = View.VISIBLE
    }

    private fun toMain() {
        startActivity(Intent(this, Remote.home).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    companion object {
        const val WHY = "why"
        private val BG = Color.rgb(15, 17, 21)
        private val MUTED = Color.rgb(167, 175, 189)
        private val RED = Color.rgb(236, 32, 75)
    }
}
