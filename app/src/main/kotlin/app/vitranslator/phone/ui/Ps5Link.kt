package app.vitranslator.phone.ui

import android.app.Activity
import android.graphics.Color
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.Prefs
import app.vitranslator.phone.R
import app.vitranslator.phone.ps.Consoles
import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.ps.Psn
import app.vitranslator.phone.ps.chiaki.Chiaki
import app.vitranslator.phone.ps.chiaki.DiscoveryHost
import app.vitranslator.phone.ps.chiaki.DiscoveryService
import app.vitranslator.phone.ps.chiaki.Regist

/** The last search for a PSN account: when, how long, and what was answered (the support's report, #1566). */
internal var psnLog = "not asked since the start"

/**
 * Linking a PS5, once, in three steps, each done before the next opens: sign in to PSN with a second
 * account (in the app, or in a browser when Sony's check refuses the app), find it on the home network
 * (searched at once; or its address typed), then the PIN the PS5 shows, and Link. Linked: the
 * console, with Wake, the stream's quality and Unlink.
 */
class Ps5Link(private val h: Host, private val redraw: () -> Unit) {
    private val k get() = h.k
    private var discovery: List<DiscoveryService> = emptyList()
    private var regist: Regist? = null
    private var searched = false
    private var hosts: List<DiscoveryHost> = emptyList()
    private var searching = false

    /** the address chosen (a console found, or typed) */
    private var address: String
        get() = h.act.getSharedPreferences("ps5", Activity.MODE_PRIVATE).getString(Ps5.own("address"), "") ?: ""
        set(v) = h.act.getSharedPreferences("ps5", Activity.MODE_PRIVATE).edit().putString(Ps5.own("address"), v.trim()).apply()

    /** the console's name, when it was found */
    private var name: String
        get() = h.act.getSharedPreferences("ps5", Activity.MODE_PRIVATE).getString(Ps5.own("name"), "") ?: ""
        set(v) = h.act.getSharedPreferences("ps5", Activity.MODE_PRIVATE).edit().putString(Ps5.own("name"), v).apply()

    private var editingAddress = false
    private var editingAccount = false
    private var linkMsg: TextView? = null
    private var pinInput: EditText? = null
    private var linking = false

    private fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(top) }

    /** what the open step asks for: the TV's remote goes there */
    var first: View? = null
        private set

    fun build(into: LinearLayout) {
        first = null
        closed = false
        if (!Chiaki.available) {
            into.addView(k.callout(T("PS Remote Play isn't in this build of the app."), k.err).apply { layoutParams = lp(12) })
            return
        }
        into.addView(k.segmented(listOf("ps5" to "PS5", "ps4" to "PS4"), if (Ps5.ps4) "ps4" else "ps5") { kind(it == "ps4") }.apply { layoutParams = lp(12); tag = KINDS })
        val from = into.childCount
        steps(into)
        // (the words are written for the PS5: on a PS4 its name and its own menus)
        if (Ps5.ps4) for (i in from until into.childCount) named(into.getChildAt(i))
    }

    /** PS5 or PS4: each with its own link; the search starts again for the one chosen */
    private fun kind(four: Boolean) = changed { Ps5.choose(h.act, four) }

    /** another console than before: nothing of the one before stays on the screen */
    private fun changed(what: () -> Unit) {
        // (a stream that drops connects again to the console kept: not another one under it)
        if (app.vitranslator.phone.run.Live.state in listOf(app.vitranslator.phone.run.Live.State.STARTING, app.vitranslator.phone.run.Live.State.CONNECTING, app.vitranslator.phone.run.Live.State.READING)) {
            android.widget.Toast.makeText(h.act, "اول ترجمه را متوقف کنید، بعد کنسول را عوض کنید.", android.widget.Toast.LENGTH_LONG).show()
            return redraw()
        }
        what()
        stop()
        searched = false
        searching = false
        hosts = emptyList()
        editingAddress = false
        editingAccount = false
        linking = false
        regist?.let { r -> h.io { r.dispose() } }
        regist = null
        redraw()
    }

    private fun steps(into: LinearLayout) {
        val saved = Ps5.saved(h.act)
        if (saved != null && !showSteps) {
            linked(into, saved)
            return
        }
        if (!searched) search()
        val addressOk = validAddress(address)
        val accountOk = validAccount(Ps5.accountId(h.act))
        // (PSN first, as Sony's own app: the step that may take a few tries; finding the PS5 next, then
        // its PIN at once, which lasts only about 5 minutes)
        into.addView(step(1, "حساب PSN", accountOk && !editingAccount, true, signInStep(accountOk)))
        into.addView(step(2, "پیدا کردن PS5", addressOk && !editingAddress, accountOk && !editingAccount, findStep(addressOk)))
        into.addView(step(3, "کد PS5 (Pair Device)", false, addressOk && accountOk && !editingAddress && !editingAccount, pinStep()))
        others(into, false)
    }

    // ---- the frame of a step: its number (or ✓), its title, then what it asks

    private fun step(n: Int, title: String, done: Boolean, open: Boolean, content: View): View {
        val badge = k.text(if (done) "✓" else n.toString(), k.base, if (done || open) Color.WHITE else k.muted, k.bold).apply {
            gravity = Gravity.CENTER
            background = when {
                done -> k.round(k.ok, 999)
                open -> k.brand(8)
                else -> k.round(k.panel3, 999)
            }
            layoutParams = LinearLayout.LayoutParams(k.dp(30), k.dp(30))
        }
        val head = k.row(badge, k.grow(k.text(title, k.base + 1f, if (open || done) k.text else k.muted, k.bold)), gap = 12)
        val card = k.card(14, head)
        card.layoutParams = lp(12)
        if (!open && !done) {
            card.alpha = 0.6f
            return card
        }
        card.addView(content, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) })
        if (open && !done) card.background = k.round(k.panel, 14, k.accentUi, 1.5)
        return card
    }

    // ---- 1. find it

    private fun findStep(addressOk: Boolean): View {
        val c = k.column()
        if (addressOk && !editingAddress) {
            c.addView(k.row(
                k.icon(R.drawable.ic_source, k.ok, 20),
                k.grow(k.column(
                    k.text(name.ifEmpty { "PS5" }, k.base, k.text, k.bold),
                    k.muted(address, small = true).apply { textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START },
                )),
                k.link(T("Change")) {
                    editingAddress = true
                    redraw()
                },
                gap = 10,
            ))
            return c
        }
        c.addView(k.muted(T("The PS5 must be on (or in rest mode) and on the same network as this phone."), small = true))
        // the consoles found
        if (searching) c.addView(k.row(
            android.widget.ProgressBar(h.act).apply { layoutParams = LinearLayout.LayoutParams(k.dp(20), k.dp(20)) },
            k.muted(T("Looking for PlayStation consoles…"), small = true),
            gap = 10,
        ).apply { layoutParams = lp(10) })
        for (x in hosts) {
            val addr = x.hostAddr ?: continue
            val standby = x.state == DiscoveryHost.State.STANDBY
            c.addView(k.row(
                k.icon(R.drawable.ic_source, k.accentUi, 22),
                k.grow(k.column(
                    k.text(x.hostName ?: "PS5", k.base, k.text, k.bold),
                    k.muted("$addr · " + T(if (standby) "rest mode" else "on"), small = true).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START },
                )),
                k.button(T("Choose"), primary = true) {
                    address = addr
                    version = x.systemVersion
                    name = x.hostName ?: Ps5.word
                    editingAddress = false
                    redraw()
                }.also { if (first == null) first = it },
                gap = 10,
            ).apply {
                background = k.round(k.panel2, 12, k.line)
                setPadding(k.dp(12), k.dp(8), k.dp(8), k.dp(8))
                layoutParams = lp(8)
            })
        }
        if (!searching && hosts.isEmpty()) c.addView(k.callout(T("No PS5 found yet. Is it on, with Remote Play allowed (Settings › System › Remote Play)? You can also type its address below.")).apply { layoutParams = lp(10) })
        if (!searching) c.addView(k.link(T("Search again")) { search() })
        // or typed
        val typed = k.input(address, "192.168.1.20", ltr = true) {}
        // (a TV: not while it is searched, or the remote would sit in the box when the PS5 is found)
        if (first == null && !(Remote.TV && searching)) first = typed
        c.addView(k.field(T("Or type its address"), typed, T("On the PS5: Settings › Network › Connection Status › View Connection Status, IPv4 address.")))
        c.addView(k.button(T("Use this address")) {
            val a = typed.text.toString().trim()
            if (!validAddress(a)) {
                android.widget.Toast.makeText(h.act, T("That isn't an address like 192.168.1.20."), android.widget.Toast.LENGTH_LONG).show()
                return@button
            }
            address = a
            name = hosts.firstOrNull { it.hostAddr == a }?.hostName ?: ""
            editingAddress = false
            redraw()
        }.apply { layoutParams = lp(10) })
        return c
    }

    private fun search() {
        searched = true
        stop()
        searching = true
        hosts = emptyList()
        discovery = Ps5.discover { found -> h.ui { hosts = found; if (found.isNotEmpty()) { searching = false; stop() }; looked() } }
        h.act.window.decorView.postDelayed({
            if (searching) {
                searching = false
                stop()
                looked()
            }
        }, 8000)
    }

    /** the search said something: drawn when its step is on the screen (else the PSN ID being typed would be lost) */
    private fun looked() {
        if (closed || !validAccount(Ps5.accountId(h.act)) || editingAccount) return
        // (a TV: nor the address or the code being typed)
        if (Remote.TV && (h.act.currentFocus as? EditText)?.text?.isNotEmpty() == true) {
            h.act.window.decorView.postDelayed({ looked() }, 1500)
            return
        }
        redraw()
    }

    /** the software of the console chosen in the list ("11508001"), which says how a PS4 is linked to */
    private var version: String? = null

    private var closed = false

    // ---- 2. PSN

    private fun signInStep(accountOk: Boolean): View {
        val c = k.column()
        if (accountOk && !editingAccount) {
            c.addView(k.row(
                k.icon(R.drawable.ic_check, k.ok, 20),
                k.grow(k.column(
                    k.text(T("Signed in: the account ID is ready"), k.base, k.text, k.bold),
                    k.muted(Ps5.accountId(h.act), small = true).apply { textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START },
                )),
                k.link(T("Change")) {
                    editingAccount = true
                    redraw()
                },
                gap = 10,
            ))
            return c
        }
        // gamefa (owner 2026-11-21: Sony's sign-in nearly locked the account; no password after the gamefa
        // login): the player types the PSN ID, gamefa.com finds its account ID (gft-app-login 1.4.0).
        // 0.4.16 (owner: "the sign-in to Sony is not needed at all, only a guide to find the ID"): the
        // alternative sign-in (Chrome, pasted address, in-app login) is gone.
        c.addView(k.callout("آیدی PSN «حساب دوم» را بنویسید: یک حساب رایگان جدا که فقط برای این برنامه روی PS5 ساخته‌اید (راهنما › قدم ۱). با حسابی که با آن بازی می‌کنید وصل نشوید، وگرنه دستهٔ PS5 قطع می‌شود. رمز لازم نیست و VPN هم نمی‌خواهد.", k.warn))
        val psnId = k.input("", "مثلاً Ali_Gamer98", ltr = true) {}
        first = psnId
        val psnMsg = k.muted("", small = true)
        // gamefa (owner 2026-11-21: "can't this come from gamefa?"): the PSN account the member linked on
        // their gamefa profile, offered with one tap (gft-app-login 1.5.0)
        // (the PSN account linked on the gamefa profile is not offered: it is usually the one played with,
        // and Remote Play with it takes the PS5 from the controller - owner 2026-11-21: second account only)
        c.addView(k.field("آیدی PSN", psnId))
        c.addView(k.button("پیدا کردن حساب", primary = true) {
            val v = psnId.text.toString().trim()
            if (v.length < 3) {
                psnMsg.text = "آیدی PSN را بنویسید."
                return@button
            }
            if (psnBusy) return@button
            psnBusy = true
            psnMsg.text = "در حال جستجو در PSN… (گاهی تا یک دقیقه طول می‌کشد؛ صبر کنید)"
            // (F138: the site asks Sony through its relay, up to 30 s a call (60 with a new Sony token): wait 75 s, not 15)
            val began = System.currentTimeMillis()
            Api.post(h.act, "psn", org.json.JSONObject().put("online_id", v), readMs = 75000) { code, j ->
                psnBusy = false
                // (#1566: "the account is not found": what was answered, for the support's report; never the name itself)
                val said = if (code == 200 && !j?.optString("account_id").isNullOrEmpty()) "found" else j?.optString("message").orEmpty().replace(v, "…", ignoreCase = true).take(160)
                psnLog = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(began)) + ", " + (System.currentTimeMillis() - began) / 1000 + " s, code $code, $said"
                if (code == 401) return@post Gamefa.logout(h.act)
                val id = j?.optString("account_id") ?: ""
                if (code == 200 && id.isNotEmpty()) {
                    try {
                        Ps5.saveAccountId(h.act, Psn.accountIdOf(id))
                        // (0.5.8, F124: the second account's name in the "PS5 refused" message)
                        h.act.getSharedPreferences("ps5", android.content.Context.MODE_PRIVATE).edit()
                            .putString("online_id", j?.optString("online_id")?.ifEmpty { null } ?: v).apply()
                        editingAccount = false
                        android.widget.Toast.makeText(h.act, "حساب " + (j?.optString("online_id")?.ifEmpty { null } ?: v) + " پیدا شد ✓", android.widget.Toast.LENGTH_LONG).show()
                        redraw()
                    } catch (e: Exception) {
                        psnMsg.text = "شمارهٔ حساب درست نبود: " + (e.message ?: "")
                    }
                } else {
                    psnMsg.text = j?.optString("message")?.ifEmpty { null } ?: when (code) {
                        Api.LATE -> "جواب سونی دیر آمد (اینترنت شما وصل است). یک دقیقه بعد دوباره «پیدا کردن حساب» را بزنید."
                        Api.NO_NET -> Api.failText(code)
                        else -> "پیدا نشد (کد $code)."
                    }
                }
            }
        }.apply { layoutParams = lp(8) })
        c.addView(psnMsg.apply { setPadding(0, k.dp(6), 0, 0) })
        return c
    }

    /** 0.5.20 (F138): one search at a time (each counts in the site's 10 an hour) */
    private var psnBusy = false

    // ---- 3. the PIN, and Link

    private fun pinStep(): View {
        val c = k.column()
        c.addView(k.muted("در PS5: Settings › System › Remote Play › Pair Device. یک کد ۸ رقمی نشان می‌دهد که حدود ۵ دقیقه کار می‌کند." +
            (if (Remote.TV) " کد را یادداشت کنید (یا با موبایل عکس بگیرید)، صفحهٔ کد را روی PS5 باز بگذارید و با دکمهٔ Home ریموت به همین برنامه برگردید." else ""), small = true))
        val p = k.input("", "0000 0000", number = true, ltr = true) {}.apply {
            textSize = k.base + 12f
            letterSpacing = 0.3f
            gravity = Gravity.CENTER
            typeface = k.bold
            filters = arrayOf(InputFilter.LengthFilter(8))
        }
        pinInput = p
        if (first == null) first = p
        c.addView(p, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) })
        val msg = k.text("", k.base - 0.5f, k.muted).apply { setPadding(0, k.dp(8), 0, 0) }
        linkMsg = msg
        c.addView(msg)
        c.addView(k.button(T("Link"), primary = true) { link() }.apply { layoutParams = lp(8) })
        return c
    }

    /**
     * 0.5.8 (F124/F125, a player on a phone hotspot: "PS5 refused" here, CE-110032-7 on the TV): the two real
     * causes in order, the account's name included; the network is fine (the PS5 was found).
     */
    private fun refusedText(r: Ps5.LinkResult = Ps5.LinkResult.FAILED): String = Remote.say(Ps5.say(refused(r)))

    private fun refused(r: Ps5.LinkResult): String {
        // 0.6.5 (support 2026-12-08..11: 31 pairings failed with "Regist search failed": the PS5 had not answered, and
        // the app said it had refused the code): the reason chiaki's log gives
        when (r) {
            Ps5.LinkResult.NOT_FOUND, Ps5.LinkResult.SCREEN_CLOSED -> return "PS5 جواب نداد. این‌ها را بررسی کنید:\n" +
                "۱) صفحهٔ کد (Pair Device) روی PS5 باز بماند تا وصل شود؛ اگر بسته شد یا ۵ دقیقه گذشت، دوباره بازش کنید و عدد تازه را بنویسید.\n" +
                "۲) PS5 روشن باشد و گوشی و PS5 به یک مودم وصل باشند (نه «شبکهٔ مهمان») و VPN گوشی خاموش باشد.\n" +
                "۳) با هات‌اسپات گوشی: هات‌اسپات روشن باشد و PS5 به همان وصل باشد (با هر بار خاموش و روشن کردن هات‌اسپات، آدرس PS5 عوض می‌شود). در «پیدا کردن PS5» کنار آدرس «تغییر» و بعد «جستجوی دوباره» را بزنید.\n" +
                "۴) اگر باز نشد، مودم (یا هات‌اسپات) و PS5 را یک بار خاموش و روشن کنید."
            else -> Unit
        }
        val who = h.act.getSharedPreferences("ps5", android.content.Context.MODE_PRIVATE).getString("online_id", "")?.ifEmpty { null }
        val acc = if (who != null) "حساب دوم (\u2066$who\u2069)" else "حساب دوم"
        // 0.6.14 (support #1275 #1269: CE-110032-7 on the TV, the PS5 said 0x80108b02 "Invalid PSN ID" and the player kept
        // typing new codes): the PS5's own reason, so only the one real cause is said
        when (r) {
            Ps5.LinkResult.ACCOUNT -> return "PS5 این حساب را قبول نکرد: حساب‌ها یکی نیستند.\n" +
                "در PS5 صفحهٔ Pair Device با حساب دیگری باز شده؛ باید با همان حسابی باز شود که آیدی‌اش را در برنامه نوشته‌اید" + (if (who != null) ": \u2066$who\u2069" else "") + "\n" +
                "۱) در PS5: عکس پروفایل › Switch User › $acc. اگر این حساب در PS5 نیست، Add User را بزنید و با آن وارد PSN شوید.\n" +
                "۲) با همان حساب: Settings › System › Remote Play › Pair Device را بزنید و عدد تازه را اینجا بنویسید.\n" +
                "اگر آیدی بالا حساب شما نیست، در همین صفحه آیدی را درست کنید."
            Ps5.LinkResult.WRONG_PIN -> return "PS5 کد را قبول نکرد. هر بار که صفحهٔ Pair Device باز شود عدد عوض می‌شود.\n" +
                "در PS5 (با $acc) دوباره Pair Device را بزنید، صفحه را باز نگه دارید و عدد تازه را فوری بنویسید."
            else -> Unit
        }
        return "PS5 قبول نکرد. یکی از این دو است:\n" +
            "۱) کد عوض شده: در PS5 دوباره Pair Device را بزنید و عدد تازه را فوری بنویسید.\n" +
            "۲) اگر روی تلویزیون CE-110032-7 یا Something went wrong آمد: Pair Device را باید با $acc در PS5 بزنید، نه حسابی که با آن بازی می‌کنید. در PS5: عکس پروفایل › Switch User › $acc؛ برای همین حساب Settings › System › Remote Play را روشن کنید؛ بعد Pair Device.\n" +
            "اتصال (وای‌فای یا هات‌اسپات) مشکلی ندارد: PS5 پیدا شده است."
    }

    private fun link() {
        if (linking) return
        val p = pinInput?.text?.toString()?.filter { it.isDigit() } ?: ""
        val msg = linkMsg ?: return
        if (p.length != 8) {
            msg.text = T("The PIN has 8 digits.")
            msg.setTextColor(k.err)
            return
        }
        linking = true
        msg.text = T("Linking…")
        msg.setTextColor(k.muted)
        register(p.toInt(), msg, true)
    }

    /** [again]: a PS5 that didn't answer is looked for once, and linked to at its new address with the same code */
    private fun register(pin: Int, msg: TextView, again: Boolean) {
        regist?.dispose()
        regist = Ps5.register(address, Ps5.accountId(h.act), pin, hosts.firstOrNull { it.hostAddr == address }?.systemVersion ?: version, { line -> android.util.Log.i("Regist", line) }) { result, console ->
            h.ui {
                if (console == null && again && (result == Ps5.LinkResult.NOT_FOUND || result == Ps5.LinkResult.SCREEN_CLOSED)) {
                    msg.text = Ps5.say("PS5 در آدرس قبلی جواب نداد؛ دارم دوباره دنبالش می‌گردم…")
                    return@ui lookAgain(pin, msg, result)
                }
                linking = false
                if (console != null) {
                    Ps5.save(h.act, console)
                    redraw()
                } else {
                    // (a refusal with no plain word, but the PS5's code for the wrong account)
                    msg.text = refusedText(if (result == Ps5.LinkResult.FAILED && "0x80108b02" in (Ps5.linkLog.lastOrNull() ?: "")) Ps5.LinkResult.ACCOUNT else result)
                    msg.setTextColor(k.err)
                }
            }
        }
        if (regist == null) {
            linking = false
            msg.text = refusedText()
            msg.setTextColor(k.err)
        }
    }

    /**
     * 0.6.43 (support #1473, on the phone's hotspot; a modem does it too): the PS5 gets a new address when the hotspot or the
     * modem is turned off and on, and the one kept here was tried for ever. Looked for on the network: at another address, that
     * one is kept and the same code tried there at once; else what is really wrong is said.
     */
    private fun lookAgain(pin: Int, msg: TextView, was: Ps5.LinkResult) {
        val kept = address
        val called = name
        h.io {
            val found = try {
                Ps5.look()
            } catch (e: Exception) {
                android.util.Log.w("Ps5Link", "look again", e)
                emptyList()
            }
            val to = Ps5.movedTo(found.map { (it.hostAddr ?: "") to (it.hostName ?: "") }, kept, called)
            Ps5.noteLook(if (to != null) "found, address changed" else if (found.isEmpty()) "not found" else if (found.any { it.hostAddr == kept }) "found, same address" else "${found.size} found")
            h.ui {
                if (to != null) {
                    address = to
                    found.firstOrNull { it.hostAddr == to }?.hostName?.let { name = it }
                    msg.text = Ps5.say("PS5 با آدرس تازه‌اش پیدا شد؛ در حال وصل شدن…")
                    return@ui register(pin, msg, false)
                }
                linking = false
                msg.text = Ps5.say(if (found.isEmpty()) refusedText(was) else if (found.any { it.hostAddr == kept })
                    "PS5 روشن است و پیدا شد، ولی صفحهٔ کد جواب نداد. در PS5 دوباره Pair Device را بزنید، صفحه را باز نگه دارید و عدد تازه را بنویسید (هر عدد حدود ۵ دقیقه کار می‌کند)."
                else "آدرس PS5 عوض شده و چند PS5 در شبکه هست. در «پیدا کردن PS5» کنار آدرس «تغییر» و بعد «جستجوی دوباره» را بزنید و PS5 خودتان را انتخاب کنید.")
                msg.setTextColor(k.err)
            }
        }
    }

    // ---- the others (2027-01-01)

    /** the consoles and accounts linked before; [linked]: one is in use, another can be added */
    private fun others(into: LinearLayout, linked: Boolean) {
        val kept = Consoles.list(h.act)
        if (kept.isEmpty() && !linked) return
        val card = k.card(14, k.text("کنسول یا حساب دیگر", k.base + 0.5f, k.text, k.bold))
        card.tag = KINDS // (each has its own word: PS5 or PS4)
        kept.forEachIndexed { i, c ->
            card.addView(k.row(
                k.grow(k.column(
                    k.text(c.name, k.base, k.text, k.bold),
                    k.muted(listOf(if (c.four) "PS4" else "PS5", c.account.ifEmpty { c.host }).filter { it.isNotEmpty() }.joinToString(" · "), small = true).apply {
                        textDirection = View.TEXT_DIRECTION_LTR
                        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                    },
                )),
                k.button("استفاده") { changed { Consoles.use(h.act, i) } },
                k.link("حذف") { k.ask("«${c.name}» از این فهرست پاک شود؟ برای استفادهٔ دوباره باید از نو Pair کنید.", "حذف") { Consoles.drop(h.act, i); redraw() } },
                gap = 10,
            ).apply { layoutParams = lp(10) })
        }
        if (linked) {
            card.addView(k.muted("برای یک PS5 یا PS4 دیگر، یا یک حساب دیگر روی همین کنسول. اتصال فعلی پاک نمی‌شود و هر وقت بخواهید با یک لمس برمی‌گردد.", small = true).apply { setPadding(0, k.dp(8), 0, 0) })
            card.addView(k.button("اضافه کردن کنسول یا حساب") { changed { Consoles.another(h.act) } }.apply { layoutParams = lp(10) })
        }
        card.layoutParams = lp(12)
        into.addView(card)
    }

    // ---- linked

    private fun linked(into: LinearLayout, c: app.vitranslator.phone.ps.PsConsole) {
        val icon = k.icon(R.drawable.ic_source, k.ok, 26).apply {
            background = k.round(0x2228c08a, 12)
            setPadding(k.dp(10), k.dp(10), k.dp(10), k.dp(10))
            layoutParams = LinearLayout.LayoutParams(k.dp(48), k.dp(48))
            scaleType = android.widget.ImageView.ScaleType.CENTER
        }
        val card = k.card(14,
            k.row(icon, k.grow(k.column(
                k.text(c.nickname.ifEmpty { "PS5" }, k.base + 1.5f, k.text, k.bold),
                k.text("✓ " + T("Linked") + " · " + c.host, k.base - 1f, k.ok, k.bold).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START },
            )), gap = 12),
            k.muted(T("Start translating connects to it with Remote Play. If it is in rest mode, Wake turns it on."), small = true).apply { setPadding(0, k.dp(10), 0, 0) },
            k.row(
                k.grow(k.button(T("Wake the PS5")) {
                    Ps5.wakeup(c)
                    android.widget.Toast.makeText(h.act, T("Waking {name}…", "name" to c.nickname.ifEmpty { "PS5" }), android.widget.Toast.LENGTH_SHORT).show()
                }),
                k.grow(k.button(T("Unlink"), danger = true) {
                    k.ask(T("Unlink {name}? To use it again, link it with a new PIN.", "name" to c.nickname.ifEmpty { "PS5" }), T("Unlink")) {
                        Ps5.save(h.act, null)
                        searched = false
                        redraw()
                    }
                }),
            ).apply { layoutParams = lp(12) },
        )
        card.layoutParams = lp(12)
        into.addView(card)
        if (Ps5.ps4) {
            into.addView(k.field(T("Stream quality"), k.select(listOf("720" to "720p", "1080" to "1080p (فقط PS4 Pro)"), Ps5.resolution(h.act, 720).toString()) {
                h.act.getSharedPreferences("ps5", Activity.MODE_PRIVATE).edit().putInt("resolution_ps4", it.toInt()).apply()
            }, "PS4 معمولی و Slim فقط 720p می‌فرستند. 1080p برای PS4 Pro است و نوشته‌های ریز را بهتر می‌خواند."))
            others(into, true)
            return
        }
        into.addView(k.field(T("Stream quality"), k.select(listOf("1080" to "1080p", "720" to "720p"), if (h.cfg.num("ps5_resolution").toInt() == 720) "720" else "1080") { h.cfg.put("ps5_resolution", it.toInt()) },
            T("1080p reads small text best; 720p for a slower home network.")))
        others(into, true)
    }

    private fun stop() {
        discovery.forEach { it.dispose() }
        discovery = emptyList()
    }

    fun close() {
        closed = true
        stop()
        regist?.dispose()
    }

    companion object {
        /** debug builds: the linking steps shown even with a PS5 linked (to look at them) */
        @Volatile
        var showSteps = false

        /** the choice of the two itself, its words left as they are */
        private const val KINDS = "kinds"

        /** A page's words, written for the PS5, for the console chosen; what is typed stays */
        fun named(v: View) {
            if (!Ps5.ps4 || v.tag == KINDS) return
            if (v is TextView && v !is EditText && v.text is String) Ps5.say(v.text.toString()).let { if (it != v.text.toString()) v.text = it }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) named(v.getChildAt(i))
        }

        fun validAddress(a: String) = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matchEntire(a.trim())?.groupValues?.drop(1)?.all { it.toInt() <= 255 } == true

        /** a PSN account ID: 8 bytes in base64 (12 characters) */
        fun validAccount(a: String) = try {
            java.util.Base64.getDecoder().decode(a.trim()).size == 8
        } catch (e: IllegalArgumentException) {
            false
        }
    }
}
