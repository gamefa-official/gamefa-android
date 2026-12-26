package app.vitranslator.phone.ui

import android.app.Dialog
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.App
import app.vitranslator.phone.Prefs
import app.vitranslator.phone.R
import app.vitranslator.phone.core.Line
import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.ps.chiaki.Chiaki
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.run.TranslateService
import app.vitranslator.phone.xbox.XboxActivity

/**
 * gamefa (owner 2026-11-22: "«تغییر» of «ظاهر زیرنویس» hid the translator's top menus; they must stay, as with
 * the language"): «ظاهر زیرنویس» is a tab of the translator's top menu - the black screen's sample and, under
 * it, the choices (SubStyle). The «بازی» at-a-glance row opens it with «تغییر».
 */
class LooksPanel(h: Host) : Panel(h) {
    override fun refresh() {
        view.removeAllViews()
        view.addView(k.h3("ظاهر زیرنویس"))
        build(view)
    }

    private fun build(col: LinearLayout) {
        val ctx = h.act
        fun add(v: View) = col.addView(v)
        add(k.muted("بالا: صفحهٔ سیاه زیرنویس گوشی (هر تغییر همین‌جا در نمونه دیده می‌شود). پایین‌تر: «زیرنویس روی تلویزیون».", small = true))
        val sBefore = TextView(ctx).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_RTL }
        val sNow = TextView(ctx).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_RTL; setLineSpacing(0f, 1.2f) }
        val sTip = TextView(ctx).apply {
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            setTextColor(Color.WHITE)
            background = k.round(Color.argb(150, 30, 30, 30), 10)
            setPadding(k.dp(12), k.dp(6), k.dp(12), k.dp(6))
            text = "با ⌨ L1 نقشه را باز کنید."
        }
        val sample = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = k.round(Color.BLACK, 14)
            setPadding(k.dp(14), k.dp(18), k.dp(14), k.dp(12))
            addView(sBefore, LinearLayout.LayoutParams(-1, -2))
            addView(sNow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(6) })
            addView(sTip, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(16) })
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
        }
        fun drawSample() {
            val size = SubStyle.size(ctx)
            for (t in listOf(sBefore, sNow)) t.typeface = SubStyle.face(ctx)
            sNow.textSize = size * 0.8f
            sNow.setTextColor(SubStyle.color(ctx))
            sNow.text = if (GameOwn.switches(GamePick.now(cfg))) SubStyle.styled(ctx, "Jason: We should check the marina before the storm.", "جیسون: باید قبل از طوفان یه سر به اسکله بزنیم.")
                else SubStyle.styled(ctx, "Stranger: We should leave before the storm.", "غریبه: باید قبل از طوفان راه بیفتیم.")
            sBefore.textSize = size * 0.5f
            sBefore.setTextColor(Color.argb(110, 255, 255, 255))
            sBefore.text = if (GameOwn.switches(GamePick.now(cfg))) SubStyle.styled(ctx, "Lucia: You coming or not?", "لوسیا: میای یا نه؟")
                else SubStyle.styled(ctx, "Traveler: You coming or not?", "مسافر: میای یا نه؟")
            sBefore.visibility = if (SubStyle.before(ctx)) View.VISIBLE else View.GONE
            sTip.visibility = if (SubStyle.tips(ctx)) View.VISIBLE else View.GONE
        }
        add(sample)
        val rows = k.column()
        fun draw() {
            drawSample()
            rows.removeAllViews()
            fun toggle2(title: String, note: String, key: String, def: Boolean) {
                val on = SubStyle.on(ctx, key, def)
                rows.addView(k.column(
                    k.row(k.grow(k.text(title, k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
                    k.muted(note, small = true),
                ).apply {
                    background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
                    setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                    setOnClickListener {
                        SubStyle.flip(ctx, key, def)
                        draw()
                    }
                })
            }
            fun toggle(title: String, note: String, key: String) {
                val on = SubStyle.on(ctx, key)
                rows.addView(k.column(
                    k.row(k.grow(k.text(title, k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
                    k.muted(note, small = true),
                ).apply {
                    background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
                    setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                    setOnClickListener {
                        SubStyle.flip(ctx, key)
                        draw()
                    }
                })
            }
            fun <T> choice(title: String, key: String, def: String, list: List<Triple<String, String, T>>) {
                val now = SubStyle.get(ctx, key, def)
                val chips = android.widget.HorizontalScrollView(ctx).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutDirection = View.LAYOUT_DIRECTION_RTL
                        for ((id, name, v) in list) {
                            val on = id == now
                            addView(TextView(ctx).apply {
                                text = name
                                textSize = k.base - 1f
                                // (a colour choice is written in its colour)
                                setTextColor(if (on) Color.WHITE else if (v is Int && key.endsWith("_color")) v else k.text)
                                typeface = if (key == "sub_font") android.graphics.Typeface.createFromAsset(ctx.assets, "fonts/" + v) else k.bold
                                // (its colour is read on black, as in the game: cream on the light theme's grey was not)
                                background = k.round(if (on) Kit.BRAND else if (key.endsWith("_color")) k.stage else k.panel2, 9, if (on) Kit.BRAND else k.line, 1)
                                setPadding(k.dp(14), k.dp(7), k.dp(14), k.dp(7))
                                setOnClickListener {
                                    SubStyle.put(ctx, key, id)
                                    // (a TV choice: written into the game's subtitle area, seen on the TV at once)
                                    if (key.startsWith("tv_")) {
                                        TvLook.mark(ctx)
                                        TvLook.apply(ctx, cfg)
                                    }
                                    if (key == "sub_stay") cfg.put("gamefa_stay_s", SubStyle.stay(ctx))
                                    draw()
                                }
                            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = k.dp(6) })
                        }
                    })
                }
                rows.addView(k.column(k.text(title, k.base, k.text, k.bold), k.gap(6), chips).apply {
                    background = k.round(k.panel, 12, k.line, 1)
                    setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                })
            }
            choice("اندازهٔ زیرنویس", "sub_size", "m", SubStyle.SIZES)
            choice("فونت", "sub_font", "byekan", SubStyle.FONTS)
            choice("رنگ زیرنویس", "sub_color", "white", SubStyle.COLORS)
            // 0.6.46 (owner 2026-12-23): the TV's too
            choice("ماندن زیرنویس روی صفحه", "sub_stay", "0", SubStyle.STAYS)
            rows.addView(k.muted("گوشی و تلویزیون: هر زیرنویس چند ثانیه بیشتر می‌ماند تا وقت خواندن داشته باشید. اگر جملهٔ بعدی زودتر برسد، جای آن را می‌گیرد.", small = true).apply { setPadding(k.dp(4), k.dp(4), k.dp(4), 0) })
            toggle("نام گوینده", if (phoneOnly(ctx)) "اسم کسی که حرف می‌زند، اول زیرنویس؛ اگر خود بازی آن را بنویسد." else "اسم کسی که حرف می‌زند (مثلاً «جیسون:») اول زیرنویس. برای دوبله، «Speaker Names» (نام گوینده) در تنظیمات زیرنویس خود بازی همیشه باید روشن باشد، حتی اگر اینجا خاموشش کنید.", "show_names")
            if (namesOn(ctx)) {
                choice("اندازهٔ نام گوینده", "name_size", "m", SubStyle.NAME_SIZES)
                choice("رنگ نام گوینده", "name_color", "each", SubStyle.NAME_COLORS)
            }
            // 0.5.13 (F129/F130, a player: "these menus are alike, confusing"): the game's tips are switched in «بازی»
            // («هدف مأموریت و راهنمای بازی»), one switch for reading and showing them; none here any more
            toggle("جملهٔ قبلی", "جملهٔ قبلی، کم‌رنگ و کوچک، بالای جملهٔ تازه.", "show_before")
            // 0.4.72 (owner 2026-11-24: "customisable, nothing forced"): off unless the player turns it on
            // 0.4.90 (owner 2026-11-25): the TV's (and the phone's picture's) subtitle, written into the game's subtitle area
            rows.addView(k.h3("زیرنویس روی تلویزیون").apply { setPadding(0, k.dp(18), 0, 0) })
            rows.addView(k.muted("برای زیرنویس روی تلویزیون (و حالت «بازی و زیرنویس روی گوشی»). هر تغییر همان لحظه روی تلویزیون دیده می‌شود.", small = true))
            choice("اندازه روی تلویزیون", "tv_size", "m", TvLook.SIZES)
            choice("فونت روی تلویزیون", "tv_font", "noto", TvLook.FONTS)
            choice("رنگ روی تلویزیون", "tv_color", "white", SubStyle.COLORS)
            choice("جای زیرنویس روی تلویزیون", "tv_place", "game", TvLook.PLACES)
            choice("بالا / پایین روی تلویزیون", "tv_shift", "0", TvLook.SHIFTS)
            choice("پس‌زمینهٔ زیرنویس روی تلویزیون", "tv_bg", "", TvLook.BGS)
            rows.addView(k.h3("صفحهٔ سیاه گوشی").apply { setPadding(0, k.dp(18), 0, 0) })
            toggle2("بخش‌های دیگر سر جای خودشان", "ترجمهٔ بخش‌هایی که در «بخش‌ها» ساخته شده‌اند (مثلاً اعلان‌ها یا پیام‌های گوشی بازی) در همان گوشهٔ صفحهٔ سیاه می‌آید و دیالوگ وسط می‌ماند. خاموش: همه وسط صفحه.", "areas_in_place", false)
        }
        draw()
        add(rows)
    }
}
