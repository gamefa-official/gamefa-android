package app.vitranslator.phone.ui

import android.content.Context

/**
 * gamefa 0.4.90 (owner 2026-11-25, F036/F037: "the TV says it has settings but they change nothing"; "the subtitle's
 * place and font in every app"): «ظاهر زیرنویس» had the phone's black screen only; the TV (and the phone's own
 * picture) draw the core's read areas, each with its own style. These choices are written into the "subtitles" area:
 * its size (font_scale), font, colour (its style's text_color) and place (the game's own, or a region of the screen).
 * Only once the player chose one (tv_look_set): until then the game profile stays as it came. Applied again when the
 * game profile is loaded (PlayPanel), as the menus' switch is.
 */
object TvLook {
    val SIZES = listOf(Triple("s", "کوچک", 0.85), Triple("m", "متوسط", 1.0), Triple("l", "بزرگ", 1.2), Triple("xl", "خیلی بزرگ", 1.45), Triple("xxl", "بسیار بزرگ", 1.75))
    // (the TV page has the core's own fonts only: these two write Persian well)
    val FONTS = listOf(Triple("noto", "نوتو (مثل بازی)", "Noto Sans Arabic Medium"), Triple("lalezar", "لاله‌زار", "Lalezar"))
    // gamefa 0.4.91 (owner 2026-11-27): a box behind the Persian on the TV ("" = as the game profile has it)
    val BGS = listOf(Triple("", "مثل حالت اول", -1.0), Triple("none", "بدون پس‌زمینه", 0.0), Triple("soft", "کم‌رنگ", 0.35), Triple("dark", "تیره", 0.65), Triple("solid", "خیلی تیره", 0.9))
    // 0.5.3 (#207: "on the TV a little lower"): up / down from the place chosen, hundredths of the picture (core gamefa_look.shift)
    val SHIFTS = listOf(Triple("0", "سر جای خودش", 0), Triple("-3", "کمی پایین‌تر", -3), Triple("-6", "پایین‌تر", -6),
        Triple("-10", "خیلی پایین‌تر", -10), Triple("-15", "پایین‌ترین", -15), Triple("3", "کمی بالاتر", 3), Triple("6", "بالاتر", 6))
    val PLACES = listOf(Triple("game", "جای زیرنویس بازی", ""), Triple("top", "بالای صفحه", ""), Triple("middle", "وسط صفحه", ""))

    private fun sp(ctx: Context) = ctx.getSharedPreferences("gamefa", 0)
    fun chosen(ctx: Context) = sp(ctx).getBoolean("tv_look_set", false)
    fun mark(ctx: Context) = sp(ctx).edit().putBoolean("tv_look_set", true).apply()

    private fun <T> pick(list: List<Triple<String, String, T>>, id: String) = (list.firstOrNull { it.first == id } ?: list.first()).third

    /** Writes the choices into the subtitles area; true when something changed (and was saved). */
    fun apply(ctx: Context, cfg: Cfg): Boolean {
        if (!chosen(ctx)) return false
        val scale = pick(SIZES, SubStyle.get(ctx, "tv_size", "m"))
        val font = pick(FONTS, SubStyle.get(ctx, "tv_font", "noto"))
        val color = String.format("#%06x", pick(SubStyle.COLORS, SubStyle.get(ctx, "tv_color", "white")) and 0xFFFFFF)
        val place = SubStyle.get(ctx, "tv_place", "game")
        var changed = false
        // 0.4.91 (the Gamefa core, the same as Windows 0.1.50): the choices also as the core's gamefa_look, which it puts
        // on GTA VI's subtitles in whatever profile is in use (a built-in one's areas are the app's, not the settings')
        val look = org.json.JSONObject().put("size", SubStyle.get(ctx, "tv_size", "m")).put("font", SubStyle.get(ctx, "tv_font", "noto"))
            .put("color", color).put("place", place).put("bg", SubStyle.get(ctx, "tv_bg", ""))
            .put("shift", pick(SHIFTS, SubStyle.get(ctx, "tv_shift", "0")))
        if (cfg.obj("gamefa_look")?.toString() != look.toString()) {
            cfg.put("gamefa_look", look)
            changed = true
        }
        val areas = cfg.areas()
        for (i in 0 until areas.length()) {
            val a = areas.optJSONObject(i) ?: continue
            if (a.optString("id") != "subtitles") continue
            fun set(k: String, v: Any) {
                if (a.opt(k)?.toString() != v.toString()) {
                    a.put(k, v)
                    changed = true
                }
            }
            set("font_scale", scale)
            set("font_family", font)
            val st = a.optJSONObject("style") ?: Cfg.clone(cfg.style()).also {
                a.put("style", it)
                changed = true
            }
            if (st.optString("text_color") != color) {
                st.put("text_color", color)
                changed = true
            }
            val bg = pick(BGS, SubStyle.get(ctx, "tv_bg", ""))
            if (bg >= 0) {
                if (st.optString("bg_color") != "#000000") {
                    st.put("bg_color", "#000000")
                    changed = true
                }
                if (st.optDouble("bg_opacity", -1.0) != bg) {
                    st.put("bg_opacity", bg)
                    changed = true
                }
                if (bg > 0 && st.optDouble("padding", 0.0) < 6.0) {
                    st.put("padding", 6.0)
                    changed = true
                }
            }
            // (the game's own place kept, to go back to it)
            if (!a.has("gf_placement")) {
                a.put("gf_placement", a.optString("placement", "over"))
                changed = true
            }
            when (place) {
                "top", "middle" -> {
                    set("placement", "custom")
                    set("out_x", 0.08)
                    set("out_w", 0.84)
                    set("out_y", if (place == "top") 0.04 else 0.38)
                    set("out_h", 0.22)
                    set("out_valign", if (place == "top") "top" else "middle")
                    set("out_halign", "center")
                }
                else -> set("placement", a.optString("gf_placement", "over"))
            }
        }
        if (changed) cfg.touched("areas")
        return changed
    }
}
