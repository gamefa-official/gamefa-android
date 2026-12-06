package app.vitranslator.phone.ui

import android.widget.LinearLayout

/**
 * 0.4.65 (owner 2026-11-23: "«منبع ترجمه» up, beside «منبع تصویر», and its menu like that one"): the translation's source
 * in a tab of its own, as the picture source's: on «بازی» a card under «منبع تصویر» shows the choice and its «تغییر»
 * opens this (before, the choice sat further down the «بازی» page).
 */
class TrSourcePanel(h: Host) : Panel(h) {
    override fun refresh() {
        view.removeAllViews()
        // owner 2026-11-23 ("the translation's source a choice, offline or online; offline, the whole offline file downloaded,
        // only the dub from the server"): online (the packs on the phone, a new line from gamefa's server) or offline (the
        // whole pack downloaded once into the phone; nothing sent for translation)
        add(k.h3("منبع ترجمه"))
        add(k.muted("ترجمهٔ زیرنویس از کجا بیاید: آنلاین (کم‌حجم) یا آفلاین (کل بسته روی گوشی، بدون اینترنت)."))
        val srcRow = k.column()
        val srcMsg = k.muted("", small = true).apply { setPadding(0, k.dp(6), 0, 0) }
        val off = app.vitranslator.phone.run.Offline
        fun srcStatus() {
            srcMsg.text = when {
                !off.isOffline(h.act) -> "آنلاین: جمله‌های بستهٔ روی گوشی فوری می‌آیند و فقط جملهٔ تازه از سرور گیمفا پرسیده می‌شود." +
                    (if (off.fullLines > 0) " نسخهٔ کامل آفلاین هم روی گوشی مانده (${off.fullLines} جمله)؛ با «ترجمهٔ آفلاین» دوباره دانلود نمی‌شود." else "")
                off.fullRefused.isNotEmpty() && !off.fullBusy -> "⚠ " + off.fullRefused
                off.isOffline(h.act) && off.lowRoom -> "جای خالی گوشی کم است: نسخهٔ کامل آفلاین حدود ${off.needMb(h.act)} مگابایت جا می‌خواهد و گوشی ${off.freeMb(h.act)} مگابایت دارد. کمی جا خالی کنید و دوباره «ترجمهٔ آفلاین» را بزنید؛ تا آن موقع ترجمه آنلاین می‌آید."
                off.fullBusy -> "در حال دریافت بستهٔ کامل… " + (if (off.fullTotal > 0) "${off.fullPercent}٪ " else "") + "(یک بار؛ بهتر است با وای‌فای)"
                // (0.4.64: «نسخهٔ کامل آفلاین» and its version, from 2 the complete one)
                off.fullLines > 0 -> off.fullVersion(h.act).let { v ->
                    (if ((v.toIntOrNull() ?: 0) >= 2) "نسخهٔ کامل آفلاین (نسخهٔ $v) روی گوشی است ✓" else "بستهٔ آفلاین روی گوشی است ✓" + (if (v.isNotEmpty()) " (نسخهٔ $v؛ برای نسخهٔ کامل «ترجمهٔ آفلاین» را دوباره بزنید)" else "")) +
                        " (${off.fullLines} جمله، ${off.fullMb(h.act)} مگابایت). ترجمه بدون اینترنت؛ دوبله از سرور گیمفا، چند جمله جلوتر."
                }
                else -> "بستهٔ کامل هنوز دریافت نشده؛ دوباره «ترجمهٔ آفلاین» را بزنید (اینترنت لازم است)."
            }
        }
        fun startFull(again: Boolean = false) {
            srcStatus()
            off.downloadFull(h.act, again, { n -> h.ui { srcMsg.text = "در حال دریافت نسخهٔ کامل آفلاین… " + (if (off.fullTotal > 0) "${off.fullPercent}٪ ($n از ${off.fullTotal} جمله)" else "$n جمله") } }) { ok ->
                h.ui {
                    if (ok || off.lowRoom || off.fullRefused.isNotEmpty()) {
                        srcStatus()
                    } else {
                        srcMsg.text = "دریافت انجام نشد؛ اینترنت را بررسی کنید و دوباره «ترجمهٔ آفلاین» را بزنید."
                    }
                }
            }
        }
        fun drawSrc() {
            srcRow.removeAllViews()
            val isOff = off.isOffline(h.act)
            for ((choice, name, note) in listOf(
                Triple(false, "ترجمهٔ آنلاین (پیشنهادی)", "کم‌حجم: بستهٔ اصلی روی گوشی، و جملهٔ تازه از سرور گیمفا. اگر نسخهٔ کامل آفلاین روی گوشی باشد، جمله‌هایش این‌جا هم فوری می‌آیند."),
                Triple(true, "ترجمهٔ آفلاین", "کل بسته (حدود ۴۶۰ هزار جمله، حدود ۵۰ مگابایت جای اضافه روی گوشی، جدا از خود برنامه) یک بار روی گوشی دانلود می‌شود و جمله‌هایش فوری و بدون اینترنت می‌آیند؛ جمله‌ای که در بسته نیست، اگر اینترنت باشد از سرور گیمفا ترجمه می‌شود. دوبله از سرور، چند جمله جلوتر."),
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
                        h.act.getSharedPreferences("gamefa", 0).edit().putBoolean("tr_offline", choice).apply()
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
                srcRow.addView(k.link("حذف نسخهٔ کامل آفلاین از گوشی (آزاد شدن حدود ${off.fullMb(h.act)} مگابایت)") {
                    off.dropFull(h.act)
                    drawSrc()
                }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(8) } })
            }
            // 0.4.99 (owner 2026-12-04: "a «دریافت مجدد» for the offline pack, with a yes first, for whoever's pack has a
            // problem or wants it again"): the whole pack downloaded once more (the one here stays until it is all in)
            if (!off.fullBusy) {
                srcRow.addView(k.link("دریافت دوبارهٔ بستهٔ ترجمهٔ آفلاین") {
                    android.app.AlertDialog.Builder(h.act)
                        .setTitle("دریافت دوبارهٔ بستهٔ آفلاین")
                        .setMessage("کل بستهٔ ترجمهٔ آفلاین (حدود ۱۵ مگابایت دانلود) دوباره از سرور گیمفا گرفته می‌شود. اگر بسته مشکل دارد یا ترجمهٔ آفلاین درست نمی‌آید، این کار را بکنید. بستهٔ فعلی تا تمام شدن دانلود سر جایش می‌ماند. بهتر است با وای‌فای باشد.\n\nدوباره دریافت شود؟")
                        .setPositiveButton("بله، دوباره بگیر") { _, _ -> startFull(true); drawSrc() }
                        .setNegativeButton("نه", null)
                        .show()
                }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(8) } })
            }
            srcStatus()
        }
        drawSrc()
        add(srcRow)
    }
}
