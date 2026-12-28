package app.vitranslator.phone.ui

import android.widget.LinearLayout
import app.vitranslator.phone.run.Packs

/**
 * 0.4.65 (owner 2026-11-23: "«منبع ترجمه» up, beside «منبع تصویر», and its menu like that one"): the translation's source
 * in a tab of its own, as the picture source's: on «بازی» a card under «منبع تصویر» shows the choice and its «تغییر»
 * opens this (before, the choice sat further down the «بازی» page).
 * 0.6.53 (owner 2026-12-24): the games' menu here too, and the whole offline pack of the game chosen: one that has none doesn't
 * show it. A pack comes by itself when there is one (Wi-Fi only) unless the player says no.
 */
class TrSourcePanel(h: Host) : Panel(h) {
    override fun refresh() {
        view.removeAllViews()
        // owner 2026-11-23 ("the translation's source a choice, offline or online; offline, the whole offline file downloaded,
        // only the dub from the server"): online (the packs on the phone, a new line from gamefa's server) or offline (the
        // whole pack downloaded once into the phone; nothing sent for translation)
        add(k.h3("منبع ترجمه"))
        val off = app.vitranslator.phone.run.Offline
        val game = GamePick.now(cfg)
        off.useGame(h.act, game)
        off.freshPacks(h.act) { h.ui { h.rerender() } }   // F291
        val pack = Packs.of(h.act, game)
        add(k.muted("بازی خود را انتخاب کنید؛ منبع ترجمهٔ همان بازی پایین می‌آید."))
        add(GamePick.view(h) { h.rerender() }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } })
        // F246: any other game has the phone's own translation alone: nothing else to choose
        if (game == off.OTHER) {
            add(k.muted("بازی‌هایی که در فهرست نیستند بستهٔ ترجمه و هوش مصنوعی ندارند؛ زیرنویسشان را فقط خود گوشی ترجمه می‌کند.").apply { setPadding(0, k.dp(8), 0, 0) })
            add(PhoneTrCard(h).view)
            return
        }
        val srcRow = k.column()
        val srcMsg = k.muted("", small = true).apply { setPadding(0, k.dp(6), 0, 0) }
        fun srcStatus() {
            srcMsg.text = when {
                pack == null -> "آنلاین: جمله‌هایی که روی گوشی مانده فوری می‌آید و جملهٔ تازه از سرور گیمفا."
                !Packs.wanted(h.act, game) -> "آنلاین: جمله‌های بستهٔ روی گوشی فوری می‌آیند و فقط جملهٔ تازه از سرور گیمفا پرسیده می‌شود." +
                    (if (off.fullLines > 0) " نسخهٔ کامل آفلاین هم روی گوشی مانده (${k.fa(off.fullLines)} جمله)؛ با «بستهٔ آفلاین» دوباره دانلود نمی‌شود." else "")
                off.fullRefused.isNotEmpty() && !off.fullBusy -> "⚠ " + off.fullRefused
                off.lowRoom -> "جای خالی گوشی کم است: نسخهٔ کامل آفلاین حدود ${k.fa(off.needMb(h.act))} مگابایت جا می‌خواهد و گوشی ${k.fa(off.freeMb(h.act))} مگابایت دارد. کمی جا خالی کنید و دوباره «بستهٔ آفلاین» را بزنید؛ تا آن موقع ترجمه آنلاین می‌آید."
                off.fullBusy -> "در حال دریافت بستهٔ کامل… " + (if (off.fullTotal > 0) "${k.fa(off.fullPercent)}٪ " else "") + "(یک بار؛ بهتر است با وای‌فای)"
                // (0.4.64: «نسخهٔ کامل آفلاین» and its version, from 2 the complete one)
                // (0.6.80: a game's own pack: never "the complete one"; it grows with what the players meet, and comes again by itself)
                off.fullLines > 0 && game != "gta6" -> "بستهٔ آفلاین این بازی روی گوشی است ✓ (${k.fa(off.fullLines)} جمله). این بسته هنوز همهٔ جمله‌های بازی را ندارد، ولی با بازی کردن بازیکن‌های گیمفا کامل‌تر می‌شود و نسخهٔ تازه‌اش خودش می‌آید."
                off.fullLines > 0 -> off.fullVersion(h.act).let { v ->
                    (if ((v.toIntOrNull() ?: 0) >= 2) "نسخهٔ کامل آفلاین (نسخهٔ ${k.fa(v.toIntOrNull() ?: 0)}) روی گوشی است ✓" else "بستهٔ آفلاین روی گوشی است ✓" + (if (v.isNotEmpty()) " (نسخهٔ ${k.fa(v.toIntOrNull() ?: 0)}؛ برای نسخهٔ کامل «ترجمهٔ آفلاین» را دوباره بزنید)" else "")) +
                        " (${k.fa(off.fullLines)} جمله، ${k.fa(off.fullMb(h.act))} مگابایت). ترجمه بدون اینترنت؛ دوبله از سرور گیمفا، چند جمله جلوتر."
                }
                Packs.choice(h.act, game) == null -> "بستهٔ این بازی با وای‌فای خودش دانلود می‌شود (حدود ${k.fa(pack.mb)} مگابایت)؛ برای دانلود همین حالا روی «بستهٔ آفلاین» بزنید. تا آن موقع ترجمه آنلاین می‌آید."
                else -> "بستهٔ کامل هنوز دریافت نشده؛ دوباره «بستهٔ آفلاین» را بزنید (اینترنت لازم است)."
            }
        }
        fun startFull(again: Boolean = false) {
            srcStatus()
            off.downloadFull(h.act, again, { n -> h.ui { srcMsg.text = "در حال دریافت نسخهٔ کامل آفلاین… " + (if (off.fullTotal > 0) "${k.fa(off.fullPercent)}٪ (${k.fa(n)} از ${k.fa(off.fullTotal)} جمله)" else "${k.fa(n)} جمله") } }) { ok ->
                h.ui {
                    if (ok || off.lowRoom || off.fullRefused.isNotEmpty()) {
                        srcStatus()
                    } else {
                        srcMsg.text = "دریافت انجام نشد؛ اینترنت را بررسی کنید و دوباره «بستهٔ آفلاین» را بزنید."
                    }
                }
            }
        }
        fun drawSrc() {
            srcRow.removeAllViews()
            val isOff = Packs.wanted(h.act, game)
            val n = pack?.let { k.fa(it.lines / 1000) + " هزار" }.orEmpty()
            for ((choice, name, note) in listOfNotNull(
                if (pack == null) null else Triple(true, "بستهٔ آفلاین (پیشنهادی)", (if (game == "gta6") "کل ترجمه‌های این بازی" else "ترجمه‌های آمادهٔ این بازی") + " (حدود $n جمله) یک بار روی گوشی دانلود می‌شود (حدود ${k.fa(pack.mb)} مگابایت دانلود، حدود ${k.fa(pack.room / 2)} مگابایت جا). بدون اینترنت هم ترجمه می‌آید؛ جمله‌ای که در بسته نباشد، اگر اینترنت باشد از سرور گیمفا می‌آید." + (if (game == "gta6") "" else " این بسته هنوز کامل نیست و کم‌کم کامل‌تر می‌شود.")),
                Triple(false, "ترجمهٔ آنلاین", if (pack == null) "جمله‌ها از سرور گیمفا می‌آید و روی گوشی می‌ماند." else "کم‌حجم: بستهٔ اصلی روی گوشی و جملهٔ تازه از سرور گیمفا."),
            )) {
                val on = isOff == choice
                srcRow.addView(k.column(
                    k.row(k.grow(k.text(name, k.base, k.text, k.bold)), k.badge(if (on) "فعال" else "", on)),
                    k.muted(note, small = true),
                ).apply {
                    background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
                    setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                    setOnClickListener {
                        // (a game without a pack has one way only: nothing to choose, so its pack comes when there is one)
                        if (pack == null) return@setOnClickListener
                        Packs.choose(h.act, game, choice)
                        // 0.4.67 (owner 2026-11-23: "online, then offline again, and the offline pack downloads from the start:
                        // it must not"): back to online the whole pack stays on the phone (online uses it too); offline again
                        // only asks whether it changed (?have=: a 304, nothing downloaded). It goes only with «حذف» below.
                        if (choice) startFull()
                        drawSrc()
                    }
                })
            }
            srcRow.addView(srcMsg)
            // (0.4.67: the room back only when the player asks: the whole pack off the phone, ~50 MB)
            if (!isOff && off.fullMb(h.act) > 0 && !off.fullBusy) {
                srcRow.addView(k.link("حذف نسخهٔ کامل آفلاین از گوشی (آزاد شدن حدود ${k.fa(off.fullMb(h.act))} مگابایت)") {
                    off.dropFull(h.act)
                    drawSrc()
                }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(8) } })
            }
            // 0.4.99 (owner 2026-12-04: "a «دریافت مجدد» for the offline pack, with a yes first, for whoever's pack has a
            // problem or wants it again"): the whole pack downloaded once more (the one here stays until it is all in)
            if (pack != null && !off.fullBusy && off.fullLines > 0) {
                srcRow.addView(k.link("دریافت دوبارهٔ بستهٔ ترجمهٔ آفلاین") {
                    android.app.AlertDialog.Builder(h.act)
                        .setTitle("دریافت دوبارهٔ بستهٔ آفلاین")
                        .setMessage("کل بستهٔ ترجمهٔ آفلاین (حدود ${k.fa(pack.mb)} مگابایت دانلود) دوباره از سرور گیمفا گرفته می‌شود. اگر بسته مشکل دارد یا ترجمهٔ آفلاین درست نمی‌آید، این کار را بکنید. بستهٔ فعلی تا تمام شدن دانلود سر جایش می‌ماند. بهتر است با وای‌فای باشد.\n\nدوباره دریافت شود؟")
                        .setPositiveButton("بله، دوباره بگیر") { _, _ -> startFull(true); drawSrc() }
                        .setNegativeButton("نه", null)
                        .show()
                }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(8) } })
            }
            srcStatus()
        }
        drawSrc()
        add(srcRow)
        add(k.switch("بستهٔ آفلاین هر بازی، وقتی آماده شد خودش بیاید", Packs.auto(h.act)) { on ->
            Packs.setAuto(h.act, on)
            if (on) off.want(h.act)
            drawSrc()
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(14) } })
        add(k.muted("فقط با وای‌فای دانلود می‌شود، نه با اینترنت سیم‌کارت و نه وسط بازی. برای بازی‌ای که خودتان بالا انتخاب کرده‌اید، همان انتخاب شما می‌ماند.", small = true))
        // (not in the TV's app: its lines come from gamefa alone)
        if (!app.vitranslator.phone.BuildConfig.TV_APP) add(PhoneTrCard(h).view)
    }
}
