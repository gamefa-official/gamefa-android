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
 * gamefa's places to pay to, the payer's card (only for the money back) and the receipt, to gtr's /sub (0.55.0). Shown where the server
 * has opened it to this member (0.58.0; [Sub]). The receipt goes with [Attach]'s pieces, apart from support's files.
 */
object SubShop {
    const val ASK = 42
    private const val PICKED = "عکس رسید انتخاب شد ✓ حالا «پرداخت کردم، ارسال رسید» را بزنید."

    // (kept here: the phone may close the app's screen while the picture picker is open)
    private var state: JSONObject? = null
    private var plan = "m12"
    private var payTo = 0
    private var way = ""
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
            // (pay=1: the logos of the banks too; pp=1: this app knows PayPal)
            val c = URL(Sub.url(if (pay == null) key else "") + "&pay=1&pp=1").openConnection() as HttpURLConnection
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

    /** one number of a place to pay to: a card, a sheba or an account, its words as gtr writes them */
    /** [copy] false (gtr 0.82.2, PayPal's «با پشتیبانی تماس بگیرید»): words, nothing to copy */
    class PayNumber(val label: String, val number: String, val show: String, val note: String, val copy: Boolean = true) {
        /** the support's Telegram (owner 2026-12-29, PayPal: "no copy button there, only a button that opens the support's Telegram"); null = a number. A TV has no Telegram: the id to read */
        val opens: String? get() = number.takeIf { it matches TELEGRAM }
    }

    /**
     * a place to pay to: the owner's own title, the bank and the owner, its numbers, the bank's logo (a data: picture). 0.6.78 (owner
     * 2026-12-27: "PayPal too, 5 dollars, for a year only"): [plan] = it is for that plan only, [amount] = its own money in place of the
     * toman, [way] = the payment's kind, not asked then.
     */
    class Place(val title: String, val who: String, val logo: String, val numbers: List<PayNumber>, val plan: String = "", val way: String = "", val amount: String = "")

    /** a kind of payment, asked with the receipt */
    class Way(val id: String, val name: String, val note: String)

    class Pay(val how: String, val ask: String, val ways: List<Way>, val places: List<Place>) {
        /** the kinds asked for at the place [at]: none where the place itself says it */
        fun waysAt(at: Int): List<Way> =
            if (places.getOrNull(at)?.way.isNullOrEmpty()) ways.filter { w -> places.none { it.way == w.id } } else emptyList()

        /** the place to go to when the plan [plan] is chosen at [at]: PayPal is for its own plan only */
        fun placeFor(plan: String, at: Int): Int =
            if (places.getOrNull(at)?.plan.orEmpty().let { it.isEmpty() || it == plan }) at else places.indexOfFirst { it.plan.isEmpty() }.coerceAtLeast(0)
    }

    private fun list(a: org.json.JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }

    /**
     * 0.6.45 (owner 2026-12-23: "sheba or account to account too, 4 of them, and I write the title myself, not card 1 or card 2"; the
     * bank's logo; "with the receipt they say card to card, sheba or account to account"): gtr 0.65.0's `pay`; the cards alone from
     * a server before it. No place = nothing to pay to now.
     */
    fun pay(j: JSONObject): Pay {
        j.optJSONObject("pay")?.let { p ->
            return Pay(p.optString("how"), p.optString("ask"),
                list(p.optJSONArray("ways")).map { Way(it.optString("id"), it.optString("name"), it.optString("note")) },
                list(p.optJSONArray("places")).map { c ->
                    Place(c.optString("title"), c.optString("who"), c.optString("logo"), list(c.optJSONArray("numbers")).map {
                        PayNumber(it.optString("label"), it.optString("number"), it.optString("show"), it.optString("note"), it.optBoolean("copy", true))
                    }, c.optString("plan"), c.optString("way"), c.optString("amount"))
                }.filter { it.numbers.isNotEmpty() })
        }
        val cards = if (j.has("cards")) list(j.optJSONArray("cards")) else listOfNotNull(j.optJSONObject("card"))
        return Pay("مبلغ را کارت‌به‌کارت کنید:", "", emptyList(), cards.map { c ->
            val n = c.optString("number")
            Place("بانک ${c.optString("bank")}", "بانک ${c.optString("bank")} · به نام ${c.optString("owner")}", "", listOf(PayNumber("شمارهٔ کارت", n, n.chunked(4).joinToString(" "), "")))
        })
    }

    /** the logo's picture; null = none, or not one */
    private fun logo(data: String) = try {
        if (!data.startsWith("data:image/")) null
        else android.util.Base64.decode(data.substringAfter(','), android.util.Base64.DEFAULT).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
    } catch (e: IllegalArgumentException) {
        null
    }

    /** what was paid, in words: PayPal's dollars as gtr writes them, or the toman */
    fun amount(p: JSONObject): String = p.optString("amount").ifEmpty { money(p.optLong("price")) }

    /** the running subscription, line by line: what is known of it (one given without a payment has only its end) */
    fun mine(j: JSONObject, now: Long, on: (Long) -> String = ::day): List<Pair<String, String>> {
        val m = j.optJSONObject("mine") ?: JSONObject()
        val until = j.optLong("until")
        return listOfNotNull(
            m.optString("plan").takeIf { it.isNotEmpty() }?.let { "مدت" to it },
            amount(m).takeIf { m.optLong("price") > 0 || m.optString("amount").isNotEmpty() }?.let { "مبلغ" to it },
            m.optLong("paid_at").takeIf { it > 0 }?.let { "تاریخ واریز" to on(it) },
            m.optLong("start").takeIf { it > 0 }?.let { "شروع اشتراک" to on(it) },
            "پایان اشتراک" to on(until),
            "باقی‌مانده" to fa(maxOf(1, (until - now + 86399) / 86400)) + " روز",
            j.optLong("number").takeIf { it > 0 }?.let { "شمارهٔ اشتراک" to it.toString() },
        )
    }

    /** 0.6.43: a newcomer's free hours (gtr 0.61.0), what the page says of them; null: none */
    fun newcomer(j: JSONObject, now: Long, at: (Long) -> String = ::hour): String? {
        val n = j.optJSONObject("newcomer") ?: return null
        val until = n.optLong("until")
        if (until <= now) return null
        return if (n.optLong("start") > 0) "آزمایش رایگان شما تا ساعت ${at(until)} باز است ✓ زیرنویس و دوبله کار می‌کند. برای بعد از آن، همین‌جا اشتراک بخرید."
        else "${fa((until - now + 1800) / 3600)} ساعت آزمایش رایگان دارید ✓ زمانش از اولین ورود شما بعد از نصب حساب می‌شود، چه بازی کنید چه نکنید. برای بعد از آن، همین‌جا اشتراک بخرید."
    }

    private val TELEGRAM = Regex("https://t\\.me/\\w{4,40}")

    /** gamefa's Telegram for questions about the subscription (the owner writes it in the panel); null: none */
    fun telegram(j: JSONObject): String? = j.optJSONObject("support")?.optString("url")?.takeIf { it matches TELEGRAM }

    private fun open(act: Activity, url: String) {
        try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            android.widget.Toast.makeText(act, "برنامه‌ای برای باز کردن تلگرام پیدا نشد: \u2066${url.removePrefix("https://")}\u2069", android.widget.Toast.LENGTH_LONG).show()
        }
    }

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
        if (Sub.gone == null && Sub.allowed(act) && Sub.get(act).said) {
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
                // (F219: "buy a subscription" was said to a member whose login had ended)
                Sub.gone?.let { why -> return@post k.ask(why, "ورود دوباره") { Gamefa.ended(act, "") } }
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
                // (F219: a login that ended: not the plan and the card of before, beside a «log in» nobody could follow)
                if (j != null || Sub.gone != null) state = j
                busy = false
                note = if (Sub.gone != null) "" else err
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
                    said = PICKED
                }
                busy = false
                note = said
                changed?.invoke()
            }
        }.start()
    }

    const val SEE = "دیدن رسید"

    /** the payment whose receipt an active member is shown: the newest one with a picture; null: none (a server before gtr 0.76.9 too) */
    fun seen(j: JSONObject): Long? = list(j.optJSONArray("pays")).firstOrNull { it.optBoolean("pic") }?.optLong("id")

    private var seeing = false

    /** 0.6.63 (owner 2026-12-25: "the member must be able to see their own receipt, with a button on the subscription page") */
    private fun see(act: Activity, k: Kit, id: Long) {
        if (seeing) return
        seeing = true
        android.widget.Toast.makeText(act, "در حال گرفتن عکس رسید…", android.widget.Toast.LENGTH_SHORT).show()
        val app = act.applicationContext
        Thread {
            var why = "عکس رسید نیامد؛ اینترنت را بررسی کنید و دوباره بزنید."
            val pic = try {
                val c = URL(Sub.url(Gamefa.token(app)) + "&pic=$id").openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 10000
                    c.readTimeout = 40000
                    if (c.responseCode == 200) {
                        val b = c.inputStream.use { it.readBytes() }
                        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
                        // (a phone's whole photo is far larger than the screen)
                        var n = 1
                        while (maxOf(o.outWidth, o.outHeight) / n > 2600) n *= 2
                        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = n })
                            ?: null.also { why = "عکس این رسید روی این دستگاه باز نمی‌شود." }
                    } else null.also { if (c.responseCode == 404) why = "عکس این رسید پیدا نشد." }
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                android.util.Log.w("gfa-sub", "receipt", e)
                Gtr.failed()
                null
            }
            main.post {
                seeing = false
                if (act.isFinishing || act.isDestroyed) return@post
                if (pic == null) return@post android.widget.Toast.makeText(act, why, android.widget.Toast.LENGTH_LONG).show()
                val m = act.resources.displayMetrics
                lateinit var d: android.app.Dialog
                val close = k.button("بستن", primary = true) { d.dismiss() }
                d = k.dialog(k.card(16, ImageView(act).apply {
                    setImageBitmap(pic)
                    adjustViewBounds = true
                    maxHeight = (m.heightPixels * 0.72).toInt()
                    contentDescription = "رسید"
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                }, k.gap(12), close))
                d.show()
                close.requestFocus()
            }
        }.start()
    }

    /** 0.6.33 (owner 2026-12-22: "the money back and the card you paid with out for now"): gtr's word; 0 = neither shown */
    private fun backDays() = state?.optInt("back_days") ?: 0

    private fun send(act: Activity) {
        val ctx: Context = act
        if (busy) return
        val num = digits(card)
        val r = receipt
        val to = state?.let { pay(it) }
        val at = payTo.coerceIn(0, maxOf(0, (to?.places?.size ?: 0) - 1))
        val place = to?.places?.getOrNull(at)
        val ways = to?.waysAt(at).orEmpty()
        val sent = place?.way.orEmpty().ifEmpty { ways.singleOrNull()?.id ?: way.takeIf { w -> ways.any { it.id == w } }.orEmpty() }
        note = when {
            backDays() > 0 && num.length != 16 -> "۱۶ رقم کارتی را که با آن پرداخت کردید بنویسید."
            ways.isNotEmpty() && sent.isEmpty() -> "نوع واریز را انتخاب کنید: " + ways.joinToString("، ") { it.name } + "."
            r == null -> "عکس رسید را انتخاب کنید."
            else -> ""
        }
        if (note.isNotEmpty() || r == null) {
            changed?.invoke()
            // 0.6.53 (owner 2026-12-24: "«ارسال رسید» with no picture chosen: the gallery opens by itself")
            if (r == null) pick(act)
            return
        }
        busy = true
        note = "در حال فرستادن رسید…"
        changed?.invoke()
        val app = ctx.applicationContext
        val chosen = place?.plan.orEmpty().ifEmpty { plan }
        Thread {
            var err: String?
            var j: JSONObject? = null
            try {
                r.id = null
                err = Attach.send(r, Gamefa.token(app)) { }
                if (err == null) {
                    val (a, e) = ask(app, JSONObject().put("plan", chosen).put("attach", r.id).put("way", sent).apply { if (backDays() > 0) put("card", num) })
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
                    way = ""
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
            val gone = Sub.gone
            if (gone != null) {
                col.addView(k.text(gone, k.base + 0.5f, k.text, k.bold), wide(0))
                col.addView(k.button("ورود دوباره", primary = true) { Gamefa.ended(act, "") }, wide(14))
                return
            }
            if (j?.optBoolean("closed") == true) {
                col.addView(k.text("ترجمه فعلاً برای همه رایگان است 🎉", k.base, k.text, k.bold))
                col.addView(k.muted("ترجمه بعداً برای مشترک‌ها خواهد بود. تا آن موقع بدون اشتراک از همهٔ امکانات استفاده کنید."), wide())
            } else if (j != null) {
                val trial = j.optLong("trial")
                val active = j.optBoolean("active") && trial == 0L
                val new = newcomer(j, System.currentTimeMillis() / 1000)
                // 0.6.43 (owner 2026-12-23: "write in red at the top: send the receipt's picture right here, so it is activated")
                if (!active && !j.optBoolean("waiting")) col.addView(k.text("لطفاً عکس رسید واریزی را در همین قسمت ارسال کنید تا اشتراک شما فعال شود.", k.base + 0.5f, k.err, k.bold), wide(0).apply { bottomMargin = k.dp(10) })
                // 0.6.46 (owner 2026-12-23: "under the red title write: as far as possible by sheba or inside the bank"): gtr's words
                val ask = pay(j).ask
                if (!active && !j.optBoolean("waiting") && ask.isNotEmpty()) col.addView(k.text(ask, k.base + 0.5f, k.err, k.bold), wide(0).apply { bottomMargin = k.dp(10) })
                if (active) {
                    // 0.6.39 (owner 2026-12-23: "once it is active: no card numbers and no receipt until it ends; only the dates")
                    col.addView(k.text("اشتراک شما فعال است ✓", k.base + 1f, k.text, k.bold))
                    col.addView(k.card(14, *mine(j, System.currentTimeMillis() / 1000).map { (what, said) ->
                        k.row(k.grow(k.muted(what)), k.text(said, k.base, k.text, k.bold)).apply { setPadding(0, k.dp(5), 0, k.dp(5)) }
                    }.toTypedArray()), wide())
                    seen(j)?.let { id -> col.addView(outline(SEE) { see(act, k, id) }, wide()) }
                    col.addView(k.muted("با همین حساب روی یک موبایل، یک کامپیوتر و یک تلویزیون (برنامهٔ گیمفا بدون گوشی) کار می‌کند. بعد از پایان اشتراک، خرید دوباره همین‌جا باز می‌شود.", small = true), wide())
                } else if (new != null) col.addView(k.text(new, k.base, k.ok, k.bold))
                else if (!j.optBoolean("waiting")) col.addView(k.text(if (Sub.get(act).free) "ترجمه فعلاً برای همه رایگان است؛ از حالا می‌توانید اشتراک بخرید." else "اشتراک ندارید. زیرنویس و دوبلهٔ فارسی با اشتراک باز می‌شود؛ سایت، پیام‌ها و نقشه رایگان است."))
                val to = pay(j)
                if (active) Unit
                else if (j.optBoolean("waiting")) col.addView(k.text(
                    if (trial > 0) "رسید شما رسید ✓ تا ساعت ${hour(trial)} می‌توانید از همه چیز استفاده کنید تا گیمفا رسید را بررسی کند. بعد از تأیید، اشتراک خودش شروع می‌شود."
                    else "رسید شما رسید و در انتظار تأیید گیمفاست. بعد از تأیید، اشتراک خودش شروع می‌شود."))
                else if (to.places.isEmpty()) {
                    // (no card to pay to yet: the plans and prices still shown)
                    val plans = j.optJSONArray("plans")
                    for (n in 0 until (plans?.length() ?: 0)) plans!!.getJSONObject(n).let { p ->
                        col.addView(k.card(14, k.row(k.grow(k.text(p.optString("name"), k.base + 1f, k.text, k.bold)), k.text(money(p.optLong("price"))))), wide(6))
                    }
                    col.addView(k.muted("جای واریز گیمفا هنوز ثبت نشده است (پیشخوان: «اشتراک» › «کارت‌ها و تنظیمات»)."), wide())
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
                        col.addView(k.muted("${day(p.optLong("at"))}، ${p.optString("plan")} (${amount(p)}) · ${p.optString("text")}${if (why.isEmpty()) "" else ": $why"}", small = true), wide(4))
                        if (p.optBoolean("pic")) col.addView(outline(SEE) { see(act, k, p.optLong("id")) }, wide(4))
                    }
                }
            } else col.addView(k.muted(note.ifEmpty { "در حال گرفتن…" }))
            j?.let { telegram(it) }?.let { url ->
                col.addView(outline("پشتیبانی تلگرامی (فقط اشتراک)") { open(act, url) }, wide(10))
            }
            col.addView(outline("تازه کردن") { load(act) }.apply { alpha = if (busy) 0.5f else 1f }, wide(10))
        }
        changed = { draw() }
        draw()
        load(act)
        return col
    }

    private fun form(
        act: Activity, k: Kit, col: LinearLayout, j: JSONObject, to: Pay,
        wide: (Int) -> LinearLayout.LayoutParams, outline: (String, () -> Unit) -> TextView,
    ) {
        val plans = j.optJSONArray("plans") ?: return
        col.addView(k.text("۱. مدت اشتراک را انتخاب کنید:"), wide(8))
        var price = 0L
        val at = payTo.coerceIn(to.places.indices)
        val dollars = to.places[at].amount
        if (to.places[at].plan.isNotEmpty()) plan = to.places[at].plan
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
                        payTo = to.placeFor(plan, at)
                        changed?.invoke()
                    }
                }
            }, wide(6))
        }
        fun copy(what: String, text: String, said: String) {
            act.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText(what, text))
            android.widget.Toast.makeText(act, said, android.widget.Toast.LENGTH_SHORT).show()
        }
        // 0.6.38 (owner 2026-12-23: "the amount in toman and in rial, copied in rial")
        col.addView(k.text("۲. " + to.how), wide(14))
        if (dollars.isNotEmpty()) col.addView(k.card(14, k.text("مبلغ: $dollars", k.base + 1f, k.text, k.bold).apply { gravity = Gravity.CENTER }), wide(6))
        else col.addView(k.card(14,
            k.text("مبلغ: " + money(price), k.base + 1f, k.text, k.bold).apply { gravity = Gravity.CENTER },
            k.text(fa(String.format(java.util.Locale.US, "%,d", price * 10)).replace(',', '٬') + " ریال").apply { gravity = Gravity.CENTER },
            outline("کپی مبلغ به ریال") { copy("amount", (price * 10).toString(), "مبلغ به ریال کپی شد") }.apply { layoutParams = wide(8) },
        ), wide(6))
        // 0.6.40 (owner 2026-12-23: "the cards as tabs, not all at once"); 0.6.45: his own titles, the bank's logo, two in a row
        fun badge(p: Place, size: Int) = logo(p.logo)?.let { b ->
            ImageView(act).apply {
                setImageBitmap(b)
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = k.round(0xffffffff.toInt(), 10)
                setPadding(k.dp(3), k.dp(3), k.dp(3), k.dp(3))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = LinearLayout.LayoutParams(k.dp(size), k.dp(size)).apply { gravity = Gravity.CENTER }
            }
        }
        if (to.places.size > 1) to.places.indices.chunked(2).forEach { two ->
            col.addView(LinearLayout(act).apply {
                // (F240: an odd one stands in half the row by the row's own sum: an empty view of one pixel beside it made the whole row one pixel high)
                weightSum = 2f
                two.forEach { n ->
                    addView(LinearLayout(act).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        badge(to.places[n], 30)?.let { addView(it.apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = k.dp(8) }) }
                        addView(k.text(to.places[n].title, k.base, k.text, k.bold).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-2, -2, 0f))
                        isSelected = n == at
                        contentDescription = to.places[n].title
                        background = if (n == at) k.round(k.panel2, 14, k.accentUi, 2) else k.round(k.panel, 14, k.line, 1)
                        setPadding(k.dp(8), k.dp(10), k.dp(8), k.dp(10))
                        minimumHeight = k.dp(50)
                        setOnClickListener {
                            if (!busy) {
                                payTo = n
                                changed?.invoke()
                            }
                        }
                    }, LinearLayout.LayoutParams(0, -1, 1f).apply { if (n != two.first()) marginStart = k.dp(8) else if (two.size == 1) marginEnd = k.dp(8) })
                }
            }, wide(8))
        }
        to.places[at].let { c ->
            val said = mutableListOf<View>()
            badge(c, 52)?.let { said += it }
            said += k.text(c.who, k.base, k.text, k.bold).apply { gravity = Gravity.CENTER }
            // 0.6.46 (owner 2026-12-23: "an icon before the card's, the sheba's and the account's number, not the copy button; and
            // write: to copy, press the icon")
            // (owner 2026-12-29: not over PayPal's: "contact the support" and the id, nothing more)
            if (c.way.isEmpty() && c.numbers.any { it.copy && it.opens == null }) said += k.muted("برای کپی، روی آیکن کنار شماره بزنید.", small = true).apply { gravity = Gravity.CENTER }
            for (n in c.numbers) {
                said += k.muted(if (n.opens == null) n.label else n.label.removeSuffix("؛ آیدی")).apply {
                    gravity = Gravity.CENTER
                    layoutParams = wide(10)
                }
                val tg = n.opens
                if (tg != null && !app.vitranslator.phone.BuildConfig.TV_APP) said += k.button("باز کردن تلگرام پشتیبانی", primary = true, icon = app.vitranslator.phone.R.drawable.ic_message) { open(act, tg) }.apply { layoutParams = wide(6) }
                else if (!n.copy || tg != null) said += k.text(n.show, k.base + 3f, k.text, k.bold).apply { gravity = Gravity.CENTER; layoutParams = wide(4) }
                else said += LinearLayout(act).apply {
                    val row = this
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    val sign = k.iconButton(app.vitranslator.phone.R.drawable.ic_copy, "کپی " + n.label) {}
                    sign.setImageDrawable(k.tinted(app.vitranslator.phone.R.drawable.ic_copy, k.accentUi, 21))
                    val tap = {
                        copy("pay", n.number, n.label + " کپی شد")
                        sign.setImageDrawable(k.tinted(app.vitranslator.phone.R.drawable.ic_check, k.ok, 21))
                        sign.postDelayed({ sign.setImageDrawable(k.tinted(app.vitranslator.phone.R.drawable.ic_copy, k.accentUi, 21)) }, 2000)
                        Unit
                    }
                    sign.setOnClickListener { tap() }
                    addView(sign)
                    // (owner 2026-12-23: "the sheba small, without spaces, on one line"): as small as this phone needs
                    addView(k.text(n.show, if (n.show.length > 22) k.base else k.base + 5f, k.text, k.bold).apply {
                        textDirection = View.TEXT_DIRECTION_LTR
                        gravity = Gravity.CENTER
                        setSingleLine()
                        row.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
                            val room = r - l - sign.width - k.dp(8)
                            val need = paint.measureText(n.show)
                            if (sign.width > 0 && room > 0 && need > room) {
                                val px = textSize * room / need * 0.98f
                                post { setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px) }
                            }
                        }
                        setOnClickListener { tap() }
                    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = k.dp(8) })
                }
                if (n.note.isNotEmpty()) said += k.muted(n.note, small = true).apply { gravity = Gravity.CENTER }
            }
            col.addView(k.card(14, *said.toTypedArray()), wide(6))
        }
        val back = j.optInt("back_days") > 0
        var step = 3
        if (back) col.addView(k.text("${fa(step++)}. شمارهٔ کارتی که با آن پرداخت کردید (فقط برای برگرداندن پول):"), wide(14))
        if (back) col.addView(k.input(card, "۱۶ رقم روی کارت خودتان", ltr = true) { card = it }.apply { inputType = android.text.InputType.TYPE_CLASS_PHONE }, wide(6))
        // 0.6.45 (owner 2026-12-23: "each kind of payment apart: with the receipt they say which"; a sheba keeps the app open longer)
        val ways = to.waysAt(at)
        if (ways.size > 1) {
            col.addView(k.text("${fa(step++)}. واریز را با کدام روش انجام دادید؟"), wide(14))
            for (w in ways) {
                val on = w.id == way
                col.addView(k.column().apply {
                    addView(k.text((if (on) "◉  " else "○  ") + w.name, k.base, k.text, k.bold))
                    if (w.note.isNotEmpty()) addView(k.muted(w.note, small = true))
                    isSelected = on
                    background = if (on) k.round(k.panel2, 14, k.accentUi, 2) else k.round(k.panel, 14, k.line, 1)
                    setPadding(k.dp(14), k.dp(11), k.dp(14), k.dp(11))
                    setOnClickListener {
                        if (!busy) {
                            way = w.id
                            note = ""
                            changed?.invoke()
                        }
                    }
                }, wide(6))
            }
        }
        col.addView(k.text("${fa(step)}. عکس رسید:"), wide(14))
        receipt?.thumb?.let { t ->
            col.addView(ImageView(act).apply {
                setImageBitmap(t)
                adjustViewBounds = true
                contentDescription = "عکس رسید"
            }, LinearLayout.LayoutParams(-1, k.dp(160)).apply { topMargin = k.dp(6) })
        }
        // 0.6.53 (owner 2026-12-24: "the choosing button bigger, someone may not see it: about as big as the sending one")
        if (receipt == null) col.addView(k.button("انتخاب عکس رسید", icon = app.vitranslator.phone.R.drawable.ic_image) { if (!busy) pick(act) }.apply {
            background = k.round(k.accentSoft, 10, k.accentUi, 2)
        }, wide(6)) else col.addView(outline("عوض کردن عکس") { if (!busy) pick(act) }, wide(6))
        col.addView(k.button("پرداخت کردم، ارسال رسید", primary = true) { send(act) }.apply { alpha = if (busy) 0.5f else 1f }, wide(14))
    }
}
