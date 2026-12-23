package app.vitranslator.phone.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.BuildConfig
import app.vitranslator.phone.Gtr
import app.vitranslator.phone.run.Sub
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.6.30 (owner 2026-12-19/22: "the subscription: card to card, a picture of the receipt, it starts when I approve"): a plan,
 * gamefa's cards, the payer's card (only for the money back) and the receipt, to gtr's /sub (0.55.0). Shown where the server
 * has opened it to this member (0.58.0; [Sub]). The receipt goes with [Attach]'s pieces, apart from support's files.
 */
object SubShop {
    const val ASK = 42

    // (kept here: the phone may close the app's screen while the picture picker is open)
    private var state: JSONObject? = null
    private var plan = "m12"
    private var payTo = 0
    private var card = ""
    private var receipt: Attach.Item? = null
    private var note = ""
    private var busy = false
    private var changed: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    private fun fa(x: Any) = x.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")
    private fun money(n: Long) = fa(String.format(java.util.Locale.US, "%,d", n)).replace(',', '٬') + " تومان"
    private fun hour(t: Long): String =
        android.icu.text.SimpleDateFormat("H:mm (d MMMM)", android.icu.util.ULocale("fa_IR@calendar=persian")).format(java.util.Date(t * 1000))

    private fun day(t: Long): String =
        android.icu.text.SimpleDateFormat("d MMMM yyyy", android.icu.util.ULocale("fa_IR@calendar=persian")).format(java.util.Date(t * 1000))

    /** the 16 digits, typed with Persian or English digits, spaces or dashes */
    fun digits(s: String) = s.mapNotNull { c -> Character.digit(c, 10).takeIf { it >= 0 } }.joinToString("")

    /** GET (or, with [pay], POST) /sub: the answer, or what to tell the player */
    private fun ask(ctx: Context, pay: JSONObject?, wait: Int = 30000): Pair<JSONObject?, String> {
        val key = Gamefa.token(ctx)
        if (key.isEmpty()) return null to "اول با حساب گیمفا وارد شوید."
        return try {
            val c = URL(Sub.url(if (pay == null) key else "")).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = minOf(wait, 15000)
                c.readTimeout = wait
                if (pay != null) {
                    pay.put("key", key).put("v", BuildConfig.VERSION_NAME).put("platform", "android")
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(pay.toString().toByteArray()) }
                }
                val code = c.responseCode
                val j = runCatching { JSONObject((if (code < 400) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }) }.getOrNull()
                Sub.heard(ctx, code, j)
                val said = j?.optString("error").orEmpty()
                when {
                    code == 404 && j != null -> JSONObject().put("closed", true) to ""
                    code == 200 && j?.optBoolean("ok") == true -> j to ""
                    said.any { it in 'آ'..'ی' } -> null to said
                    else -> null to "جواب نیامد (کد ${fa(code)})؛ دوباره امتحان کنید."
                }
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            Gtr.failed()
            null to "به سرور گیمفا وصل نشد؛ اینترنت را بررسی کنید."
        }
    }

    /** the cards to pay to (two places from gtr 0.58.1; one before) */
    private fun cards(j: JSONObject): List<JSONObject> =
        j.optJSONArray("cards")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: listOfNotNull(j.optJSONObject("card"))

    /** the running subscription, line by line: what is known of it (one given without a payment has only its end) */
    fun mine(j: JSONObject, now: Long, on: (Long) -> String = ::day): List<Pair<String, String>> {
        val m = j.optJSONObject("mine") ?: JSONObject()
        val until = j.optLong("until")
        return listOfNotNull(
            m.optString("plan").takeIf { it.isNotEmpty() }?.let { "مدت" to it },
            m.optLong("price").takeIf { it > 0 }?.let { "مبلغ" to money(it) },
            m.optLong("paid_at").takeIf { it > 0 }?.let { "تاریخ واریز" to on(it) },
            m.optLong("start").takeIf { it > 0 }?.let { "شروع اشتراک" to on(it) },
            "پایان اشتراک" to on(until),
            "باقی‌مانده" to fa(maxOf(1, (until - now + 86399) / 86400)) + " روز",
        )
    }

    /** 0.6.43: a newcomer's free hours (gtr 0.61.0), what the page says of them; null: none */
    fun newcomer(j: JSONObject, now: Long, at: (Long) -> String = ::hour): String? {
        val n = j.optJSONObject("newcomer") ?: return null
        val until = n.optLong("until")
        if (until <= now) return null
        return if (n.optLong("start") > 0) "آزمایش رایگان شما تا ساعت ${at(until)} باز است ✓ زیرنویس و دوبله کار می‌کند. برای بعد از آن، همین‌جا اشتراک بخرید."
        else "${fa((until - now + 1800) / 3600)} ساعت آزمایش رایگان دارید ✓ زمانش از اولین ترجمه شروع می‌شود، نه از حالا. برای بعد از آن، همین‌جا اشتراک بخرید."
    }

    /** gamefa's Telegram for questions about the subscription (the owner writes it in the panel); null: none */
    fun telegram(j: JSONObject): String? = j.optJSONObject("support")?.optString("url")?.takeIf { Regex("https://t\\.me/\\w{4,40}").matches(it) }

    fun forget() {
        state = null
        note = ""
    }

    private var asking = false

    /**
     * 0.6.31: before the translation starts: [go] with a subscription; without one the message, whose button is [buy].
     * 0.6.38: by [Sub]: known to be open, it starts at once (and is asked again behind it); closed, the server is asked first:
     * it may have been bought or approved since.
     */
    fun gate(act: Activity, k: Kit, buy: () -> Unit, go: () -> Unit) {
        if (Sub.allowed(act) && Sub.get(act).said) {
            Sub.fresh(act, 60000)
            return go()
        }
        if (asking) return
        asking = true
        val app = act.applicationContext
        Thread {
            Sub.ask(app, 6000)
            main.post {
                asking = false
                if (act.isFinishing || act.isDestroyed) return@post
                if (Sub.allowed(app)) return@post go()
                val (text, button) = Sub.message(app)
                k.ask(text, button) { buy() }
            }
        }.start()
    }

    fun load(ctx: Context) {
        if (busy) return
        busy = true
        note = "در حال گرفتن…"
        changed?.invoke()
        val app = ctx.applicationContext
        Thread {
            val (j, err) = ask(app, null)
            main.post {
                if (j != null) state = j
                busy = false
                note = err
                changed?.invoke()
            }
        }.start()
    }

    private fun pick(act: Activity) {
        try {
            @Suppress("DEPRECATION")
            act.startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), ASK)
        } catch (e: Exception) {
            note = "برنامه‌ای برای انتخاب عکس روی این دستگاه پیدا نشد."
            changed?.invoke()
        }
    }

    fun picked(ctx: Context, resultCode: Int, data: Intent?) {
        val u: Uri = data?.data?.takeIf { resultCode == Activity.RESULT_OK } ?: return
        busy = true
        note = "در حال آماده کردن عکس…"
        changed?.invoke()
        val app = ctx.applicationContext
        Thread {
            var said = ""
            val got = try {
                Attach.take(app, u).let { i -> if (i.video) { i.file.delete(); said = "فقط عکس رسید را انتخاب کنید."; null } else i }
            } catch (e: Attach.Refused) {
                said = e.message ?: ""
                null
            } catch (e: Throwable) {
                android.util.Log.w("gfa-sub", "pick", e)
                said = "این عکس باز نشد؛ از رسید اسکرین‌شات بگیرید و همان را انتخاب کنید."
                null
            }
            main.post {
                if (got != null) {
                    receipt?.file?.delete()
                    receipt = got
                }
                busy = false
                note = said
                changed?.invoke()
            }
        }.start()
    }

    /** 0.6.33 (owner 2026-12-22: "the money back and the card you paid with out for now"): gtr's word; 0 = neither shown */
    private fun backDays() = state?.optInt("back_days") ?: 0

    private fun send(ctx: Context) {
        if (busy) return
        val num = digits(card)
        val r = receipt
        note = when {
            backDays() > 0 && num.length != 16 -> "۱۶ رقم کارتی را که با آن پرداخت کردید بنویسید."
            r == null -> "عکس رسید را انتخاب کنید."
            else -> ""
        }
        if (note.isNotEmpty() || r == null) {
            changed?.invoke()
            return
        }
        busy = true
        note = "در حال فرستادن رسید…"
        changed?.invoke()
        val app = ctx.applicationContext
        val chosen = plan
        Thread {
            var err: String?
            var j: JSONObject? = null
            try {
                r.id = null
                err = Attach.send(r, Gamefa.token(app)) { }
                if (err == null) {
                    val (a, e) = ask(app, JSONObject().put("plan", chosen).put("attach", r.id).apply { if (backDays() > 0) put("card", num) })
                    j = a
                    err = e.ifEmpty { null }
                }
            } catch (e: java.io.IOException) {
                err = "عکس رسید دیگر روی گوشی پیدا نشد؛ دوباره انتخابش کنید."
            }
            main.post {
                busy = false
                if (j != null) {
                    state = j
                    r.file.delete()
                    receipt = null
                    card = ""
                    note = "رسید شما ثبت شد ✓"
                } else note = err ?: "ثبت نشد؛ دوباره امتحان کنید."
                changed?.invoke()
            }
        }.start()
    }

    fun view(act: Activity, k: Kit): View {
        val col = k.column().apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        fun wide(top: Int = 8) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(top) }
        fun outline(t: String, click: () -> Unit) = TextView(act).apply {
            text = t
            textSize = 14f
            setTextColor(k.text)
            gravity = Gravity.CENTER
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
            setOnClickListener { click() }
        }
        fun draw() {
            // (a card number being typed is not drawn over: only taps and answers come here)
            col.removeAllViews()
            col.addView(k.text("اشتراک", k.base + 1f, k.text, k.bold).apply { setPadding(0, k.dp(12), 0, k.dp(4)) })
            val j = state
            if (j?.optBoolean("closed") == true) {
                col.addView(k.text("ترجمه فعلاً برای همه رایگان است 🎉", k.base, k.text, k.bold))
                col.addView(k.muted("ترجمه بعداً برای مشترک‌ها خواهد بود. تا آن موقع بدون اشتراک از همهٔ امکانات استفاده کنید."), wide())
            } else if (j != null) {
                val trial = j.optLong("trial")
                val active = j.optBoolean("active") && trial == 0L
                val new = newcomer(j, System.currentTimeMillis() / 1000)
                // 0.6.43 (owner 2026-12-23: "write in red at the top: send the receipt's picture right here, so it is activated")
                if (!active && !j.optBoolean("waiting")) col.addView(k.text("لطفاً عکس رسید واریزی را در همین قسمت ارسال کنید تا اشتراک شما فعال شود.", k.base + 0.5f, k.err, k.bold), wide(0).apply { bottomMargin = k.dp(10) })
                if (active) {
                    // 0.6.39 (owner 2026-12-23: "once it is active: no card numbers and no receipt until it ends; only the dates")
                    col.addView(k.text("اشتراک شما فعال است ✓", k.base + 1f, k.text, k.bold))
                    col.addView(k.card(14, *mine(j, System.currentTimeMillis() / 1000).map { (what, said) ->
                        k.row(k.grow(k.muted(what)), k.text(said, k.base, k.text, k.bold)).apply { setPadding(0, k.dp(5), 0, k.dp(5)) }
                    }.toTypedArray()), wide())
                    col.addView(k.muted("با همین حساب روی یک موبایل و یک کامپیوتر کار می‌کند. بعد از پایان اشتراک، خرید دوباره همین‌جا باز می‌شود.", small = true), wide())
                } else if (new != null) col.addView(k.text(new, k.base, k.ok, k.bold))
                else if (!j.optBoolean("waiting")) col.addView(k.text(if (Sub.get(act).free) "ترجمه فعلاً برای همه رایگان است؛ از حالا می‌توانید اشتراک بخرید." else "اشتراک ندارید. زیرنویس و دوبلهٔ فارسی با اشتراک باز می‌شود؛ سایت، پیام‌ها و نقشه رایگان است."))
                val to = cards(j)
                if (active) Unit
                else if (j.optBoolean("waiting")) col.addView(k.text(
                    if (trial > 0) "رسید شما رسید ✓ تا ساعت ${hour(trial)} می‌توانید از همه چیز استفاده کنید تا گیمفا رسید را بررسی کند. بعد از تأیید، اشتراک خودش شروع می‌شود."
                    else "رسید شما رسید و در انتظار تأیید گیمفاست. بعد از تأیید، اشتراک خودش شروع می‌شود."))
                else if (to.isEmpty()) {
                    // (no card to pay to yet: the plans and prices still shown)
                    val plans = j.optJSONArray("plans")
                    for (n in 0 until (plans?.length() ?: 0)) plans!!.getJSONObject(n).let { p ->
                        col.addView(k.card(14, k.row(k.grow(k.text(p.optString("name"), k.base + 1f, k.text, k.bold)), k.text(money(p.optLong("price"))))), wide(6))
                    }
                    col.addView(k.muted("شمارهٔ کارت گیمفا هنوز ثبت نشده است (پیشخوان: «تنظیمات» › «اشتراک»)."), wide())
                }
                else form(act, k, col, j, to, ::wide, ::outline)
                if (note.isNotEmpty()) col.addView(k.text(note, k.base - 0.5f, k.text, k.bold).apply { gravity = Gravity.CENTER }, wide())
                if (!active) col.addView(k.muted("اشتراک بعد از بررسی رسید شروع می‌شود." + (if (j.optInt("back_days") > 0) " تا ${fa(j.optInt("back_days"))} روز بعد از تأیید، با پیام به پشتیبانی کل پول به همان کارت برمی‌گردد. شمارهٔ کارت و عکس رسید بعد از این مهلت پاک می‌شوند." else ""), small = true), wide(10))
                // (a newcomer's free hours are said above, not as a payment)
                val pays = j.optJSONArray("pays")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("state") != "new" } }.orEmpty()
                if (!active && pays.isNotEmpty()) {
                    col.addView(k.text("پرداخت‌های من", k.base - 0.5f, k.text, k.bold), wide(10))
                    for (p in pays) {
                        val why = p.optString("why")
                        col.addView(k.muted("${day(p.optLong("at"))} · ${p.optString("plan")} · ${money(p.optLong("price"))} · ${p.optString("text")}${if (why.isEmpty()) "" else ": $why"}", small = true), wide(4))
                    }
                }
            } else col.addView(k.muted(note.ifEmpty { "در حال گرفتن…" }))
            j?.let { telegram(it) }?.let { url ->
                col.addView(outline("پشتیبانی تلگرامی (فقط اشتراک)") {
                    try {
                        act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (e: Exception) {
                        android.widget.Toast.makeText(act, "برنامه‌ای برای باز کردن تلگرام پیدا نشد: \u2066${url.removePrefix("https://")}\u2069", android.widget.Toast.LENGTH_LONG).show()
                    }
                }, wide(10))
            }
            col.addView(outline("تازه کردن") { load(act) }.apply { alpha = if (busy) 0.5f else 1f }, wide(10))
        }
        changed = { draw() }
        draw()
        load(act)
        return col
    }

    private fun form(
        act: Activity, k: Kit, col: LinearLayout, j: JSONObject, to: List<JSONObject>,
        wide: (Int) -> LinearLayout.LayoutParams, outline: (String, () -> Unit) -> TextView,
    ) {
        val plans = j.optJSONArray("plans") ?: return
        col.addView(k.text("۱. مدت اشتراک را انتخاب کنید:"), wide(8))
        var price = 0L
        for (n in 0 until plans.length()) {
            val p = plans.getJSONObject(n)
            val on = p.optString("id") == plan
            if (on) price = p.optLong("price")
            col.addView(k.row(
                k.grow(k.text((if (on) "◉  " else "○  ") + p.optString("name"), k.base + 1f, k.text, k.bold)),
                k.text(money(p.optLong("price")), k.base, k.text),
            ).apply {
                background = if (on) k.round(k.panel2, 14, k.accentUi, 2) else k.round(k.panel, 14, k.line, 1)
                setPadding(k.dp(14), k.dp(13), k.dp(14), k.dp(13))
                setOnClickListener {
                    if (!busy) {
                        plan = p.optString("id")
                        changed?.invoke()
                    }
                }
            }, wide(6))
        }
        fun copy(what: String, text: String, said: String) {
            act.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText(what, text))
            android.widget.Toast.makeText(act, said, android.widget.Toast.LENGTH_SHORT).show()
        }
        // 0.6.38 (owner 2026-12-23: "the amount in toman and in rial, copied in rial"; "two cards, to whichever they can")
        col.addView(k.text("۲. مبلغ را کارت‌به‌کارت کنید" + (if (to.size > 1) " (فقط به یکی از دو کارت؛ اگر یکی نشد، کارت دیگر را بزنید):" else ":")), wide(14))
        col.addView(k.card(14,
            k.text("مبلغ: " + money(price), k.base + 1f, k.text, k.bold).apply { gravity = Gravity.CENTER },
            k.text(fa(String.format(java.util.Locale.US, "%,d", price * 10)).replace(',', '٬') + " ریال").apply { gravity = Gravity.CENTER },
            outline("کپی مبلغ به ریال") { copy("amount", (price * 10).toString(), "مبلغ به ریال کپی شد") }.apply { layoutParams = wide(8) },
        ), wide(6))
        // 0.6.40 (owner 2026-12-23: "the cards as two tabs, not both at once: card number 1 and card number 2")
        val at = payTo.coerceIn(to.indices)
        if (to.size > 1) col.addView(LinearLayout(act).apply {
            to.indices.forEach { n ->
                addView(k.text("کارت شمارهٔ ${fa(n + 1)}", k.base, k.text, k.bold).apply {
                    gravity = Gravity.CENTER
                    isSelected = n == at
                    background = if (n == at) k.round(k.panel2, 14, k.accentUi, 2) else k.round(k.panel, 14, k.line, 1)
                    setPadding(k.dp(8), k.dp(12), k.dp(8), k.dp(12))
                    setOnClickListener {
                        if (!busy) {
                            payTo = n
                            changed?.invoke()
                        }
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (n > 0) marginStart = k.dp(8) })
            }
        }, wide(8))
        to[at].let { c ->
            val number = c.optString("number")
            col.addView(k.card(14,
                k.text(number.chunked(4).joinToString(" "), k.base + 5f, k.text, k.bold).apply {
                    textDirection = View.TEXT_DIRECTION_LTR
                    gravity = Gravity.CENTER
                },
                k.text("بانک ${c.optString("bank")} · به نام ${c.optString("owner")}").apply { gravity = Gravity.CENTER },
                outline("کپی شمارهٔ کارت") { copy("card", number, "شمارهٔ کارت کپی شد") }.apply { layoutParams = wide(8) },
            ), wide(6))
        }
        val back = j.optInt("back_days") > 0
        if (back) col.addView(k.text("۳. شمارهٔ کارتی که با آن پرداخت کردید (فقط برای برگرداندن پول):"), wide(14))
        if (back) col.addView(k.input(card, "۱۶ رقم روی کارت خودتان", ltr = true) { card = it }.apply { inputType = android.text.InputType.TYPE_CLASS_PHONE }, wide(6))
        col.addView(k.text(if (back) "۴. عکس رسید:" else "۳. عکس رسید:"), wide(14))
        receipt?.thumb?.let { t ->
            col.addView(ImageView(act).apply {
                setImageBitmap(t)
                adjustViewBounds = true
                contentDescription = "عکس رسید"
            }, LinearLayout.LayoutParams(-1, k.dp(160)).apply { topMargin = k.dp(6) })
        }
        col.addView(outline(if (receipt == null) "📎 انتخاب عکس رسید" else "عوض کردن عکس") { if (!busy) pick(act) }, wide(6))
        col.addView(k.button("پرداخت کردم، ارسال رسید", primary = true) { send(act) }.apply { alpha = if (busy) 0.5f else 1f }, wide(14))
    }
}
