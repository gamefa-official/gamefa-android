package app.vitranslator.phone.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan

/**
 * gamefa (owner 2026-11-22: "under the preview, change the speaker name's font size, the font, the colour,
 * whether the tips show, and whatever else makes it better"): how the phone's black subtitle screen draws
 * a line. Kept in the "gamefa" preferences; read each time a line is drawn, so a change shows at once.
 */
object SubStyle {
    /** (id, name shown, value) */
    val SIZES = listOf(Triple("s", "کوچک", 24f), Triple("m", "متوسط", 30f), Triple("l", "بزرگ", 36f), Triple("xl", "خیلی بزرگ", 44f),
        // 0.4.91 (a player, support #27: "even the largest is small from afar, with the phone beside the TV")
        Triple("xxl", "بسیار بزرگ", 54f), Triple("max", "بزرگ‌ترین", 66f))
    // owner 2026-11-22: well-known Iranian fonts, B Yekan first (the default); IRANSans when its files come
    val FONTS = listOf(
        Triple("byekan", "بی یکان", "BYekan.ttf"), Triple("bnazanin", "بی نازنین", "BNazanin.ttf"), Triple("noto", "نوتو", "NotoSansArabic.ttf"),
        // 2027-01-01: two thicker ones, as games write (in the app already, for the TV)
        Triple("lalezar", "لاله‌زار (مثل تیتر بازی)", "Lalezar-Regular.ttf"), Triple("changa", "چانگا", "Changa.ttf"),
    )
    val COLORS = listOf(Triple("white", "سفید", Color.WHITE), Triple("cream", "کرم", 0xFFFFF3C4.toInt()), Triple("yellow", "زرد", 0xFFFFD25A.toInt()), Triple("blue", "آبی", 0xFF8FD3FF.toInt()))
    // 0.4.49 (owner 2026-11-22: "each character's name in its own colour, as in the game: Jason yellow, Brian pink,
    // Lucia red, and other different colours"): «هر شخصیت یک رنگ» first and the default; one colour for all still there
    val NAME_COLORS = listOf(
        Triple("each", "هر شخصیت یک رنگ", Color.WHITE),
        Triple("yellow", "زرد", 0xFFFFD25A.toInt()), Triple("orange", "نارنجی", 0xFFFFA94D.toInt()), Triple("blue", "آبی", 0xFF6FC3FF.toInt()),
        Triple("green", "سبز", 0xFF7CE38B.toInt()), Triple("pink", "صورتی", 0xFFFF6FAE.toInt()), Triple("white", "سفید", Color.WHITE),
    )
    val NAME_SIZES = listOf(Triple("s", "کوچک", 0.7f), Triple("m", "متوسط", 0.85f), Triple("l", "هم‌اندازه", 1f))

    private fun sp(ctx: Context) = ctx.getSharedPreferences("gamefa", 0)
    fun get(ctx: Context, key: String, def: String) = sp(ctx).getString(key, def) ?: def
    fun put(ctx: Context, key: String, v: String) = sp(ctx).edit().putString(key, v).apply()
    fun on(ctx: Context, key: String, def: Boolean = true) = sp(ctx).getBoolean(key, def)
    fun flip(ctx: Context, key: String, def: Boolean = true) = sp(ctx).edit().putBoolean(key, !on(ctx, key, def)).apply()

    private fun <T> pick(list: List<Triple<String, String, T>>, id: String) = (list.firstOrNull { it.first == id } ?: list.first()).third

    fun size(ctx: Context): Float = pick(SIZES, get(ctx, "sub_size", "m"))
    fun color(ctx: Context): Int = pick(COLORS, get(ctx, "sub_color", "white"))
    fun nameColor(ctx: Context): Int = pick(NAME_COLORS, get(ctx, "name_color", "each"))

    /** the main characters' own colours (the owner's) */
    private val MAIN_COLORS = mapOf(
        "JASON" to 0xFFFFD25A.toInt(), // yellow
        "LUCIA" to 0xFFFF5C5C.toInt(), // red
        "BRIAN" to 0xFFFF7EB6.toInt(), // pink
        "CAL" to 0xFF7CE38B.toInt(), // green
    )
    /** everyone else: one of these, always the same for the same name (none of them close to the main four) */
    private val OTHER_COLORS = listOf(
        0xFFFFA94D, 0xFF6FC3FF, 0xFFC792EA, 0xFF4DD0E1, 0xFFD4E157, 0xFFFFB38A, 0xFFB39DDB, 0xFF4DB6AC,
    ).map { it.toInt() }

    /** a speaker's own colour: the main ones' (a letter off from the OCR still theirs), else one picked by the name */
    fun speakerColor(raw: String): Int {
        val fa = NAMES_FA.entries.firstOrNull { it.value == raw }?.key
        val n = (fa ?: raw).uppercase().trim()
        MAIN_COLORS[n]?.let { return it }
        if (n.length >= 4) MAIN_COLORS.entries.firstOrNull { (m, _) -> kotlin.math.abs(m.length - n.length) <= 1 && near1(m, n) }?.let { return it.value }
        return OTHER_COLORS[Math.floorMod(n.hashCode(), OTHER_COLORS.size)]
    }

    /** a and b differ by one letter at most (one changed, added or left out) */
    private fun near1(a: String, b: String): Boolean {
        if (a == b) return true
        var i = 0
        var j = 0
        var d = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++
                j++
                continue
            }
            if (++d > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> {
                    i++
                    j++
                }
            }
        }
        return d + (a.length - i) + (b.length - j) <= 1
    }

    private fun nameColorFor(ctx: Context, raw: String): Int =
        if (get(ctx, "name_color", "each") == "each") speakerColor(raw) else nameColor(ctx)
    fun nameScale(ctx: Context): Float = pick(NAME_SIZES, get(ctx, "name_size", "m"))
    /** 0.5.13: always: a tip read (its area on, in «بازی») is shown; the old «راهنماهای بازی» switch here is gone */
    @Suppress("UNUSED_PARAMETER") fun tips(ctx: Context) = true
    fun before(ctx: Context) = on(ctx, "show_before")

    /**
     * 0.6.46 (owner 2026-12-23: "let the player set how long the subtitles stay; who wants them longer on the screen, can"): so many
     * seconds more, or until the next line; the TV's (the core's gamefa_stay_s, LooksPanel) and the phone's own screens.
     */
    val STAYS = listOf(Triple("0", "مثل حالت اول", 0), Triple("1", "۱ ثانیه بیشتر", 1), Triple("2", "۲ ثانیه بیشتر", 2), Triple("3", "۳ ثانیه بیشتر", 3),
        Triple("5", "۵ ثانیه بیشتر", 5), Triple("8", "۸ ثانیه بیشتر", 8), Triple("12", "۱۲ ثانیه بیشتر", 12))
    fun stay(ctx: Context): Int = get(ctx, "sub_stay", "0").let { id -> STAYS.firstOrNull { it.first == id }?.third ?: 0 }

    private val faces = HashMap<String, Typeface?>()
    fun face(ctx: Context): Typeface? {
        val file = pick(FONTS, get(ctx, "sub_font", "byekan"))
        return faces.getOrPut(file) {
            try {
                Typeface.createFromAsset(ctx.assets, "fonts/$file")
            } catch (e: Exception) {
                null
            }
        }
    }

    private fun <T> nameOf(list: List<Triple<String, String, T>>, id: String) = (list.firstOrNull { it.first == id } ?: list.first()).second

    /** one line for the at-a-glance card: «متوسط · نوتو · سفید · نام گوینده روشن» */
    fun summary(ctx: Context) = listOf(
        nameOf(SIZES, get(ctx, "sub_size", "m")), nameOf(FONTS, get(ctx, "sub_font", "byekan")), nameOf(COLORS, get(ctx, "sub_color", "white")),
        "نام گوینده " + if (namesOn(ctx)) "روشن" else "خاموش",
    ).joinToString(" · ")

    private val NAME_FA = Regex("^\\s*([^:\n]{1,40}):\\s*")
    // (the name itself in what comes before the colon: OCR leaves bits of the picture in front of it -
    // "00000 Lucia", "0000n Jason", "R Mandy" - so the last run of words of two letters or more)
    private val NAME_IN = Regex("(?<![A-Za-z0-9])([A-Za-z][A-Za-z.'\\-]+(?:\\s+&?\\s*[A-Za-z][A-Za-z.'\\-]+){0,2}|[\\u0600-\\u06FF][\\u0600-\\u06FF\\u200C ]*)\\s*$")
    /** not a speaker: the game's own labels ("Tip: …") */
    private val NOT_NAMES = setOf("tip", "hint", "note", "objective", "نکته", "راهنما", "هدف")
    /** the main characters in Persian (others stay as the game writes them) */
    private val NAMES_FA = mapOf("jason" to "جیسون", "lucia" to "لوسیا", "cal" to "کال", "mandy" to "مندی", "brian" to "برایان")

    private fun nice(raw: String): String {
        NAMES_FA[raw.lowercase()]?.let { return it }
        // "cal", "LUCIA" -> "Cal", "Lucia" (a name written the game's way, "DreQuan", stays)
        if (raw != raw.lowercase() && raw != raw.uppercase()) return raw
        return raw.lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    }

    /**
     * The line as the black screen shows it: the speaker's name (when the English has one) in its own colour
     * and size, in bold, or left out. 0.4.37 (owner 2026-11-22: "in the full-screen subtitle, the character's
     * name in another colour"): the name is taken clean out of the OCR's leftovers ("00000 Lucia: …" ->
     * «لوسیا: …»), the main characters in Persian.
     */
    fun styled(ctx: Context, en: String, fa: String): CharSequence {
        if (!app.vitranslator.phone.run.Dub.named(en)) return fa
        val m = NAME_FA.find(fa) ?: return fa
        val rest = fa.substring(m.range.last + 1)
        if (rest.isBlank()) return fa
        val raw = NAME_IN.find(m.groupValues[1].trim())?.groupValues?.get(1)?.trim()
        if (raw != null && raw.lowercase() in NOT_NAMES) return fa
        if (!namesOn(ctx)) return rest
        if (raw == null) return fa
        val name = nice(raw) + ":"
        val s = SpannableString("$name $rest")
        for (span in listOf(ForegroundColorSpan(nameColorFor(ctx, raw)), RelativeSizeSpan(nameScale(ctx)), StyleSpan(Typeface.BOLD))) {
            s.setSpan(span, 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return s
    }
}
