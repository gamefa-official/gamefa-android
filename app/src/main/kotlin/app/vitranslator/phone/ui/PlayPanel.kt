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
import app.vitranslator.phone.run.Clip
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.run.TranslateService
import app.vitranslator.phone.xbox.XboxActivity
import org.json.JSONObject

/**
 * Play, as on the desktop: start (the phone's own step: it connects to the console), the picture with
 * the read areas and their translations, what is running at a glance (picture source, language,
 * read areas, each with Change), and the live translations.
 */
/** gamefa: "sub" (Persian subtitles full screen), later "dub" and "both" */
fun showMode(ctx: android.content.Context): String =
    (ctx.getSharedPreferences("gamefa", 0).getString("show_mode", "sub") ?: "sub").let { if (phoneOnly(ctx) && (it == "dub" || it == "both")) "sub" else it }

/** 0.6.70, F249 (owner 2026-12-26: "when the phone's own subtitles are chosen, the dub's menus and the extra things are hidden"):
 *  «بازی‌های دیگر» is the game: subtitles by the phone alone, no dub. The player's own choices are kept for the other games. */
fun phoneOnly(ctx: android.content.Context): Boolean =
    ctx.getSharedPreferences("gamefa", 0).getString("pack_game", "gta6") == app.vitranslator.phone.run.Offline.OTHER

/** owner 2026-11-23: the game's menus translated (the game pages). 0.4.97 (owner 2026-12-04: "by default only the
 *  subtitles and the mission under them; an option to translate the phone and the game's menus"): one switch for the
 *  phone's messages and the menus, off unless turned on (a new key: the old «pages_on» was on while 0.4.95 had turned
 *  the pages off) */
fun pagesOn(ctx: android.content.Context): Boolean = ctx.getSharedPreferences("gamefa", 0).getBoolean("more_on", false)
/** 0.5.3: the game's sound on the phone while connected to the PS5 (on by default). */
fun gameAudioOn(ctx: android.content.Context): Boolean = ctx.getSharedPreferences("gamefa", 0).getBoolean("game_audio", true)

/** 0.5.9: the Xbox player's sound on the phone (off by default: the Xbox keeps its sound on the TV). */
fun xboxAudioOn(ctx: android.content.Context): Boolean = ctx.getSharedPreferences("gamefa", 0).getBoolean("xbox_audio", false)

/** 0.5.13: the read areas of «هدف مأموریت و راهنمای بازی» and of «پیام‌های گوشی، منوها و اعلان‌ها» */
private val INFO_IDS = listOf("instructions", "mission_card", "help")

/**
 * Gamefa (owner 2026-12-20: "on the map, in the phone app, the missions full screen: no dialogue goes on while I'm on the
 * map"): the translated text of GTA VI's pause menu up now (the map's mission and place boxes, its list, the Brief), as
 * blocks for the black screen: (text, kind) with kind 0 a heading over a box, 1 a box's name, 2 its sentence and lines,
 * 3 a list's heading, 4 a list's line, 5 a gap. Null: no such page up, or nothing of it translated yet.
 */
internal fun pageBlocks(screenJson: String?): List<Pair<String, Int>>? {
    val layout = try {
        org.json.JSONObject(screenJson ?: return null).optJSONObject("layout")
    } catch (e: Exception) {
        null
    } ?: return null
    if (layout.optString("id") != "gta6_pause") return null
    val out = ArrayList<Pair<String, Int>>()
    fun add(t: String, kind: Int) {
        val x = t.replace("🎮", "⌨").trim()
        if (x.isNotEmpty()) out.add(x to kind)
    }
    val cards = layout.optJSONArray("cards")
    for (i in 0 until (cards?.length() ?: 0)) {
        val c = cards!!.optJSONObject(i) ?: continue
        if (out.isNotEmpty()) out.add("" to 5)
        add(c.optString("head_ar"), 0)
        add(if (c.optBoolean("title_fixed")) c.optString("title_en") else c.optString("title_ar").ifBlank { c.optString("title_en") }, 1)
        add(c.optString("text_ar"), 2)
        val sub = c.optJSONArray("sub")
        for (j in 0 until (sub?.length() ?: 0)) sub!!.optJSONObject(j)?.let { add("• " + it.optString("ar").ifBlank { it.optString("en") }, 2) }
        val rows = c.optJSONArray("rows")
        for (j in 0 until (rows?.length() ?: 0)) rows!!.optJSONObject(j)?.let { r ->
            val v = r.optString("value_ar").ifBlank { r.optString("value_en") }
            add(r.optString("ar").ifBlank { r.optString("en") } + if (v.isNotBlank()) ": $v" else "", 2)
        }
    }
    val menu = layout.optJSONArray("menu")
    var gap = out.isNotEmpty()
    for (i in 0 until (menu?.length() ?: 0)) {
        val m = menu!!.optJSONObject(i) ?: continue
        val ar = m.optString("ar")
        if (ar.isBlank()) continue
        if (gap) { out.add("" to 5); gap = false }
        add(ar, if (m.optBoolean("heading")) 3 else 4)
    }
    return out.takeIf { it.any { b -> b.second != 5 } }
}
/**
 * F284 (0.6.80, support #1847: "the answers to choose from are not translated on the full screen"): what the core reads outside
 * the subtitles and draws on the TV (The Witcher 3's answers, books and notes, Resident Evil's files: the overlay's "help" with a
 * "doc"), for the black screen: is it a whole page (else a few lines by the subtitle), and its texts in Persian.
 */
internal fun overlayDocument(overlay: org.json.JSONObject): Pair<Boolean, List<Pair<String, Int>>>? {
    val h = overlay.optJSONObject("help") ?: return null
    val doc = h.optJSONArray("doc") ?: return null
    val rows = (0 until doc.length()).mapNotNull { doc.optJSONObject(it) }.mapNotNull { b ->
        val cells = b.optJSONArray("t")
        val t = (0 until (cells?.length() ?: 0)).joinToString(" ") { cells!!.optString(it) }.replace("🎮", "⌨").trim()
        // (one still in English is not here yet)
        if (t.any { it in 'آ'..'ی' }) t to (if (b.optBoolean("title")) 1 else 2) else null
    }
    val look = h.optString("look")
    if (rows.isEmpty()) return null
    return (look == "page" || look == "cover") to if (look == "answers") rows.map { "• ${it.first}" to 2 } else rows
}

private val MORE_AREAS = listOf("phone", "notices", "car_card")

/** GTA VI's pages' switches (core/pages/gta6.js), if the core does not say */
private val PAGE_IDS = listOf("wasted", "pause_menu", "game_notices", "weapon_wheel")

/**
 * gamefa (owner 2026-11-21, "why do I not hear the dub?" - he played in «بازی و زیرنویس روی گوشی», which had
 * no dub): the dub plays in «دوبله» and «زیرنویس و دوبله», and with the other modes when its switch is on.
 */
/**
 * owner 2026-11-22: the speaker's name in front of the phone's subtitle («جیسون: …») can be hidden. The core
 * puts it first ("name:" then the sentence); it goes when the English has a name. The dub reads the name
 * from the game's English, so it still needs the game's speaker names on.
 */
fun namesOn(ctx: android.content.Context): Boolean = ctx.getSharedPreferences("gamefa", 0).getBoolean("show_names", true)

private val NAME_FA = Regex("^\\s*[^:\n]{1,40}:\\s*")

/** the game's information areas (the tip box, the mission's line) - the rest is dialogue */
private val INFO_AREAS = app.vitranslator.phone.core.GameAreas.INFO

/** the information box: the tips, then the game's cards and the phone's messages */
private val BOX_AREAS = INFO_AREAS + app.vitranslator.phone.core.GameAreas.GAME

fun shownText(ctx: android.content.Context, en: String, fa: String): String =
    if (!namesOn(ctx) && app.vitranslator.phone.run.Dub.named(en)) NAME_FA.replaceFirst(fa, "").ifBlank { fa } else fa

/**
 * owner 2026-11-22 ("far too much space from the top; only as much as the camera"): a button that lies over
 * the phone's camera (a hole in the screen) moves just clear of it, by the camera's own size; the others
 * stay at the edge. [baseX]/[baseY]: where the view is moved anyway.
 */
fun clearOfCamera(root: View, v: View, baseX: Float, baseY: Float, gap: Int) {
    v.translationX = baseX
    v.translationY = baseY
    if (android.os.Build.VERSION.SDK_INT < 28) return
    val holes = root.rootWindowInsets?.displayCutout?.boundingRects ?: return
    val r = android.graphics.Rect(v.left + baseX.toInt(), v.top + baseY.toInt(), v.right + baseX.toInt(), v.bottom + baseY.toInt())
    for (c in holes) {
        if (!android.graphics.Rect.intersects(r, c)) continue
        when {
            // at the top (upright): down, just below it
            c.top <= 0 -> v.translationY = baseY + (c.bottom - r.top + gap)
            // at a side (sideways): inwards, just past it
            c.left <= 0 -> v.translationX = baseX + (c.right - r.left + gap)
            c.right >= root.width -> v.translationX = baseX - (r.right - c.left + gap)
            else -> v.translationY = baseY + (c.bottom - r.top + gap)
        }
    }
}

/**
 * gamefa 0.4.86 (owner 2026-11-25, F032, then "players on a TV can use the full-screen subtitles too, show both"):
 * a TV is connected (paired, and not known to be off). The phone's black subtitle screen still opens as before; the
 * Play panel says the TV shows them too, and a failure on the black screen says the TV is fine but the PS5 is not.
 */
@Volatile var tvShowing = false

fun dubOn(ctx: android.content.Context): Boolean {
    if (phoneOnly(ctx)) return false
    val m = showMode(ctx)
    return m == "dub" || m == "both" || ctx.getSharedPreferences("gamefa", 0).getBoolean("dub_extra", false)
}

class PlayPanel(h: Host) : Panel(h) {
    private val start: TextView
    private val startNote: TextView
    private val fixBtn: TextView
    private val tvNote = k.card(12).apply { visibility = View.GONE; layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } }
    private var tvName: String? = null
    private val fullBtn = k.button("باز کردن زیرنویس تمام‌صفحه", primary = false) { subtitleScreen() }.apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
    }
    private var dubTest: View? = null

    private fun fullShown() {
        fullBtn.visibility = if (showMode(h.act) == "sub" || showMode(h.act) == "both") View.VISIBLE else View.GONE
    }

    private var tvAskedAt = 0L
    private val preview = PreviewView(k, cfg)
    private val stageMsg: LinearLayout
    /** 0.6.70, F250 (owner 2026-12-26, F228: two of the buttons lay on "turn on preview"): the preview's title and its buttons in one
     *  line above the picture, never on it; the picture's place is there only while it is on */
    private val stageHead = k.column()
    private val stage: FrameLayout
    private val stats: TextView

    /**
     * The translations over the picture as the TVs draw them: the core's own TV page, loaded from
     * this phone, transparent (game pages included). Touches go through to the picture.
     */
    // 0.6.25 (crash reports: "Main thread stuck 5 s" in PlayPanel.<init> - the web engine's first start - and in
    // refresh, tvPage.visibility asking the web engine for its accessibility tree): made only when the game's picture
    // is on the phone (the preview: the only place it is seen), once its address is known; never in the accessibility tree
    private var tvPage: android.webkit.WebView? = null
    private val tvHolder = FrameLayout(h.act).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun tvPageNow(): android.webkit.WebView? {
        tvPage?.let { return it }
        if (!Prefs(h.act).preview) return null
        val w = try {
            android.webkit.WebView(h.act).apply {
                setBackgroundColor(Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        } catch (e: RuntimeException) {
            // (no web engine on this phone, or it is being updated: the preview draws the text itself)
            return null
        }
        tvHolder.addView(w, FrameLayout.LayoutParams(-1, -1))
        tvPage = w
        return w
    }
    private var overlayUrl: String? = null
    /** the game being played, chosen right above «شروع ترجمه» (owner 2026-12-22: "no need to go to the profile for it") */
    private val games = k.column()
    /** 0.6.59: the chosen game's own menu, under the start button: GTA VI's switches only with GTA VI (GameOwn) */
    private val own = k.column()
    /** F310: the player's own copy reads somewhere else than where this game writes its subtitles */
    private val place = k.column()
    private var drawOwn: () -> Unit = {}
    private val glance = k.column()
    private val log = k.column()
    private val paused: TextView
    private var langs = App.core.languages()

    /** lines older than this were cleared from the list (clear) */
    private var clearedAt = 0L

    init {
        // ---- start / stop
        start = k.button(T("Start translating"), primary = true, icon = R.drawable.ic_play) { startOrStop() }
        startNote = k.muted("", small = true).apply { setPadding(0, k.dp(6), 0, 0) }
        // gamefa 0.4.85 (owner 2026-11-25): the steps to fix a failure, right under it
        fixBtn = k.button("راهنمای رفع خطا") { fixGuide() }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
        }
        add(k.card(14, games, start, startNote, fixBtn))
        add(place)
        // 0.6.71 (F254): «کجا بودم؟», «گیر کردم» and the words
        if (!Remote.TV) add(GameHelp.buttons(h).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) } })
        add(own)

        // ---- gamefa: what the phone does while translating (owner 2026-11-21)
        add(k.h3("حالت نمایش"))
        add(tvNote)
        val modes = k.column()
        var dubChanged = {}
        fun drawModes() {
            modes.removeAllViews()
            val now = showMode(h.act)
            for ((id, name, soon) in listOf(
                Triple("sub", "فقط زیرنویس فارسی (تمام‌صفحه)", false),
                Triple("game", "بازی و زیرنویس روی گوشی", false),
                Triple("dub", "فقط دوبله فارسی (صدا از گوشی)", false),
                Triple("both", "زیرنویس و دوبله", false),
            ).filter { !phoneOnly(h.act) || (it.first != "dub" && it.first != "both") }) {
                val on = now == id
                modes.addView(k.column(
                    k.row(k.grow(k.text(name, k.base, k.text, k.bold)), k.badge(if (soon) "به‌زودی" else if (on) "فعال" else "", on)),
                ).apply {
                    background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
                    setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                    alpha = if (soon) 0.5f else 1f
                    setOnClickListener {
                        if (soon) {
                            android.widget.Toast.makeText(h.act, "دوبله در نسخهٔ بعدی می‌آید", android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            val was = showMode(h.act)
                            h.act.getSharedPreferences("gamefa", 0).edit().putString("show_mode", id).apply()
                            // the game's picture on the phone only in "game"
                            Prefs(h.act).preview = id == "game"
                            if ((was == "game") != (id == "game")) h.act.recreate() else {
                                drawModes()
                                dubChanged()
                                fullShown()
                            }
                        }
                    }
                })
            }
        }
        drawModes()
        add(modes)
        val dubRow = k.column()
        val dubMore = k.column()
        val dubOwn = k.column()
        // 0.6.44 (owner 2026-12-23: "a player asks for the voices of the people of the street and of everything in GTA; the
        // default is good, but let whoever wants it turn it on"): seen while the dub is on, all off until chosen
        fun drawMore() {
            dubMore.removeAllViews()
            dubOwn.removeAllViews()
            if (!dubOn(h.act)) return
            // 0.6.51 (owner 2026-12-23): the voice from the TV's own speakers, off until chosen
            val tvCard = k.card(12)
            tvCard.addView(k.switch("دوبله از بلندگوی تلویزیون", app.vitranslator.phone.run.Dub.tvOut(h.act)) { app.vitranslator.phone.run.Dub.setTvOut(h.act, it); drawMore() })
            tvCard.addView(k.muted("برنامهٔ گیمفا روی تلویزیون (اندرویدی، سامسونگ یا ال‌جی) وصل باشد. جملهٔ اول شاید از گوشی بیاید. خاموش: صدا از گوشی. اگر تلویزیون جواب ندهد یا نتواند صدا را پخش کند، صدا خودش از گوشی می‌آید.", small = true))
            if (app.vitranslator.phone.run.Dub.tvOut(h.act)) {
                tvCard.addView(k.switch("فقط از تلویزیون", app.vitranslator.phone.run.Dub.tvOnly(h.act)) { app.vitranslator.phone.run.Dub.setTvOnly(h.act, it) })
                tvCard.addView(k.muted("اگر تلویزیون یک لحظه جواب ندهد، گوشی چیزی نمی‌گوید و آن جمله فقط زیرنویس می‌آید. اگر تلویزیون بیشتر از یک دقیقه و نیم جواب ندهد، صدا باز از گوشی می‌آید.", small = true))
            }
            dubMore.addView(tvCard.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } })
            val paceCard = k.card(12)
            paceCard.addView(k.text("سرعت صدای دوبله", k.base, k.text, k.bold))
            paceCard.addView(k.segmented(app.vitranslator.phone.run.DubMore.SPEEDS, app.vitranslator.phone.run.DubMore.speedKey(h.act)) { app.vitranslator.phone.run.DubMore.setSpeed(h.act, it) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } })
            paceCard.addView(k.muted("از جملهٔ بعدی. اگر دوبله از زیرنویس عقب بماند، خودش کمی تندتر هم می‌شود.", small = true).apply { setPadding(0, k.dp(6), 0, 0) })
            dubMore.addView(paceCard.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } })
            val card = k.card(12)
            card.addView(k.text("دوبلهٔ بیشتر (سلیقه‌ای)", k.base, k.text, k.bold))
            card.addView(k.muted("پیش‌فرض: فقط شخصیت‌های داستان. اگر دوست دارید، این‌ها را هم روشن کنید؛ هر وقت شخصیتی از داستان حرف بزند، نوبت با اوست.", small = true).apply { setPadding(0, k.dp(4), 0, k.dp(4)) })
            for ((kind, name, about) in listOf(
                Triple(app.vitranslator.phone.run.DubMore.STREET, "مردم خیابان", "محلی‌ها، توریست‌ها، راننده‌ها و بی‌خانمان‌ها، با چند صدای مختلف. بازی نمی‌گوید گوینده زن است یا مرد، پس صدا گاهی با او جور نیست."),
                Triple(app.vitranslator.phone.run.DubMore.PLAIN, "جمله‌های بدون نام گوینده", "با یک صدای ثابت؛ اگر سرور گوینده را بشناسد، با صدای خودش."),
                Triple(app.vitranslator.phone.run.DubMore.TEXTS, "پیامک‌ها، هدف مأموریت و راهنمای بازی", "با همان صدای ثابت خوانده می‌شوند؛ فقط آن‌هایی که ترجمه‌شان روشن است (همین بالا)."),
            )) {
                card.addView(k.switch(name, app.vitranslator.phone.run.DubMore.on(h.act, kind)) { app.vitranslator.phone.run.DubMore.set(h.act, kind, it) })
                card.addView(k.muted(about, small = true))
            }
            dubOwn.addView(card.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } })
        }
        fun drawDub() {
            drawMore()
            dubRow.removeAllViews()
            val m = showMode(h.act)
            if (m == "dub" || m == "both" || phoneOnly(h.act)) return
            val on = h.act.getSharedPreferences("gamefa", 0).getBoolean("dub_extra", false)
            dubRow.addView(k.column(
                k.row(k.grow(k.text("دوبلهٔ فارسی هم پخش شود", k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
                k.muted("صدای فارسی جمله‌ها از گوشی، همراه همین حالت. تنظیم لازم برای هر بازی، بالا در «تنظیمات» همان بازی است.", small = true),
            ).apply {
                background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
                setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                setOnClickListener {
                    h.act.getSharedPreferences("gamefa", 0).edit().putBoolean("dub_extra", !on).apply()
                    drawDub()
                }
            })
        }
        drawDub()
        dubChanged = { drawDub() }
        add(dubRow)
        add(dubMore)
        // owner 2026-11-23 ("VI Translator turned the menus and the rest Persian too, the Persian over the same English
        // title; we must have it, with an on/off, on by default"): the game's own pages (the pause menu, the weapon wheel,
        // the game's notices, «wasted»), drawn by the core in the game's look; one switch for all of them
        // 0.5.13 (F129/F130 + F132/F133, a player: "these menus are alike, confusing"): what is translated besides the
        // subtitles, in two switches here only; each one switches the same read areas «ناحیه‌های خواندن» lists (one
        // state, shown the same in both places); «ظاهر زیرنویس» has no tips switch any more
        val infoRow = k.column()
        fun drawInfo() {
            infoRow.removeAllViews()
            val on = areasOn(INFO_IDS)
            infoRow.addView(k.column(
                k.row(k.grow(k.text("هدف مأموریت و راهنمای بازی", k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
                k.muted("کاری که باید انجام دهید (روی تصویر بازی، بالای صفحه)، کارت مأموریت و کادر راهنمای بازی («با L1 نقشه را باز کنید»). پیش‌فرض روشن.", small = true),
            ).apply {
                background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
                setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                setOnClickListener {
                    setAreas(INFO_IDS, !on)
                    drawInfo()
                }
            })
        }
        val pagesRow = k.column()
        fun drawPages() {
            pagesRow.removeAllViews()
            val on = pagesOn(h.act) || areasOn(MORE_AREAS)
            pagesRow.addView(k.column(
                k.row(k.grow(k.text("پیام‌های گوشی، منوها و اعلان‌ها", k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
                k.muted("پیام‌های گوشی (پیامک)، خبر پیام‌های تازه، کارت ماشین، منوی توقف، اعلان‌های بازی و «Wasted». پیش‌فرض خاموش (ممکن است زیرنویس کمی دیرتر برسد).", small = true),
            ).apply {
                background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
                setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                setOnClickListener {
                    h.act.getSharedPreferences("gamefa", 0).edit().putBoolean("more_on", !on).apply()
                    applyPages(!on)
                    drawPages()
                }
            })
        }
        drawOwn = {
            val game = GamePick.now(cfg)
            if (own.tag != game) {
                own.tag = game
                // (F249: with «بازی‌های دیگر» nothing of the dub; back with the other games)
                drawModes()
                dubChanged()
                fullShown()
                dubTest?.visibility = if (phoneOnly(h.act)) View.GONE else View.VISIBLE
                own.removeAllViews()
                listOf(infoRow, pagesRow, dubOwn).forEach { (it.parent as? android.view.ViewGroup)?.removeView(it) }
                val name = GamePick.name(cfg, game)
                own.addView(k.h3("تنظیمات \u2068$name\u2069"))
                val facts = k.card(12)
                for ((title, text) in GameOwn.rows(game)) {
                    facts.addView(k.text(title, k.base, k.text, k.bold).apply { if (facts.childCount > 0) setPadding(0, k.dp(8), 0, 0) })
                    facts.addView(k.muted(text, small = true))
                }
                own.addView(facts, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) })
                if (GameOwn.switches(game)) {
                    drawInfo()
                    drawPages()
                    for (v in listOf(infoRow, pagesRow, dubOwn)) own.addView(v)
                }
            }
        }
        // 0.5.3 (#180 #183 #194 #203 #250: "the game's sound goes off on the TV once Remote Play connects"): the PS5 sends
        // its sound to the Remote Play device and mutes the TV; so the phone plays it (on by default)
        val soundRow = k.column()
        fun drawSound() {
            soundRow.removeAllViews()
            val on = gameAudioOn(h.act)
            soundRow.addView(k.column(
                k.row(k.grow(k.text("صدای بازی روی گوشی (${Ps5.word})", k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
                k.muted(if (Ps5.ps4) "صدای بازی از گوشی هم پخش می‌شود. اگر تلویزیون خودش صدا دارد، این را خاموش کنید." else "وقتی برنامه به PS5 وصل است، خود PS5 صدای تلویزیون را قطع می‌کند و صدا را برای برنامه می‌فرستد. با این گزینه صدای بازی از گوشی پخش می‌شود؛ هدفون یا اسپیکر بلوتوثی را به گوشی وصل کنید. خاموش: بی‌صدا.", small = true),
            ).apply {
                background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
                setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                setOnClickListener {
                    h.act.getSharedPreferences("gamefa", 0).edit().putBoolean("game_audio", !on).apply()
                    app.vitranslator.phone.ps.chiaki.Chiaki.gameAudio(!on)
                    drawSound()
                }
            })
        }
        drawSound()
        add(soundRow)
        // 0.5.9 (a player: "with Xbox the sound comes from the phone"): the Xbox's own sound stays on the TV; the phone's copy off by default
        val xboxSoundRow = k.column()
        fun drawXboxSound() {
            xboxSoundRow.removeAllViews()
            val on = xboxAudioOn(h.act)
            xboxSoundRow.addView(k.column(
                k.row(k.grow(k.text("صدای بازی روی گوشی (Xbox)", k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
                k.muted("Xbox صدای بازی را روی تلویزیون نگه می‌دارد، پس گوشی بی‌صدا است. اگر می‌خواهید صدا از گوشی (یا هدفون وصل به گوشی) هم بیاید، روشنش کنید.", small = true),
            ).apply {
                background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
                setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
                setOnClickListener {
                    h.act.getSharedPreferences("gamefa", 0).edit().putBoolean("xbox_audio", !on).apply()
                    drawXboxSound()
                }
            })
        }
        drawXboxSound()
        add(xboxSoundRow)
        // 0.6.78 (owner 2026-12-27): the last thirty seconds as a film
        // (not on the TV app: its game page has no button for it, and a TV has no strength to spare)
        if (Clip.possible && !Remote.TV) add(ClipCard(h).view)
        // (turned off: kept off, also after the game profile was loaded again)
        if (!pagesOn(h.act)) applyPages(false, phone = false) // (the phone area as the player left it in «ناحیه‌های خواندن»)
        // (0.4.90: the TV look chosen in «ظاهر زیرنویس», kept after the game profile was loaded again)
        TvLook.apply(h.act, cfg)
        // owner 2026-11-21: the dub can be checked without the PlayStation (three sample lines from the server)
        add(k.button("امتحان دوبله (بدون پلی‌استیشن)", primary = false) {
            android.widget.Toast.makeText(h.act, "سه جملهٔ نمونه (از GTA VI) پخش می‌شود…", android.widget.Toast.LENGTH_SHORT).show()
            app.vitranslator.phone.run.Dub.selfTest { ok, msg ->
                if (!h.act.isFinishing) android.app.AlertDialog.Builder(h.act)
                    .setTitle(if (ok) "دوبله سالم است" else "دوبله کار نکرد")
                    .setMessage(msg)
                    .setPositiveButton("باشه", null)
                    .show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
            dubTest = this
        })
        add(fullBtn)
        fullShown()

        // ---- the picture
        stageMsg = k.column().apply { gravity = Gravity.CENTER }
        stats = k.text("", k.base - 2f, Color.WHITE, k.bold).apply {
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
            setPadding(k.dp(8), k.dp(6), k.dp(8), k.dp(6))
        }
        stage = FrameLayout(h.act).apply {
            background = k.round(k.stage, 14, k.line)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            (preview.parent as? ViewGroup)?.removeView(preview)
            addView(preview, FrameLayout.LayoutParams(-1, -2))
            addView(tvHolder, FrameLayout.LayoutParams(-1, -1))
            addView(stageMsg, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            addView(stats, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
        }
        preview.tapped = { id -> preview.selected = id }
        preview.showAreas = false
        add(k.card(12, stageHead, stage).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) } })

        // ---- at a glance
        add(glance.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(4) } })

        // ---- live translations
        paused = k.badge(T("Paused"))
        val head = k.row(
            View(h.act).apply {
                background = k.round(k.live, 999)
                layoutParams = LinearLayout.LayoutParams(k.dp(7), k.dp(7))
            },
            k.label(T("Live translations")),
            paused,
            k.grow(View(h.act)),
            k.link(T("clear")) {
                clearedAt = App.core.lines(1).lastOrNull()?.id ?: 0L
                lines()
            },
        )
        add(k.card(14, head, k.gap(6), log).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) } })
    }

    /** The game pages' switches in the profile in use, all [on] or all off (their ids from the game's pages script). */
    private fun applyPages(on: Boolean, phone: Boolean = true) {
        val game = cfg.profileGame()
        h.io {
            val fromCore: List<String> = try {
                val a = App.core.pageOptions(game)?.let { JSONObject(it).optJSONArray("options") }
                if (a == null) emptyList() else (0 until a.length()).map { i -> a.getJSONObject(i).optString("id") }.filter { id -> id.isNotEmpty() }
            } catch (e: Exception) {
                emptyList()
            }
            // (the weapon wheel never: owner 2026-11-24, as Windows)
            val ids = (if (fromCore.isEmpty()) PAGE_IDS else fromCore).filter { it != "weapon_wheel" }
            h.ui {
                // 0.4.97: the phone's messages (Gamefa's phone area) go with the menus
                // (0.5.13: with the message notices and the car card: the switch's three read areas)
                if (phone) setAreas(MORE_AREAS, on)
                val o = cfg.profileOpts()
                val more = o.optJSONObject("more") ?: JSONObject().also { o.put("more", it) }
                for (id in ids) {
                    more.put(id, on)
                    cfg.setShown("page", id, on)
                }
                cfg.touched("profile_opts")
            }
        }
    }

    /** 0.5.13: any of [ids] read now (the current profile's areas) */
    private fun areasOn(ids: List<String>): Boolean {
        val a = cfg.areas()
        return (0 until a.length()).any { i -> a.optJSONObject(i)?.let { it.optString("id") in ids && it.optBoolean("enabled", true) } == true }
    }

    /** 0.5.13: [ids] read or not, as their switches in «ناحیه‌های خواندن» do */
    private fun setAreas(ids: List<String>, on: Boolean) {
        val a = cfg.areas()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("id") in ids) {
                o.put("enabled", on)
                cfg.setShown("area", o.optString("id"), on)
            }
        }
        cfg.touched("areas")
    }

    /** 0.6.42: the game being played, chosen right here. A game's own copy (a changed profile) is used again when the player
     *  comes back to that game. 0.6.50 (owner 2026-12-23: "a drop-down, not so crowded"): one line that opens the list, in
     *  place of nine buttons. */
    private fun drawGames() {
        val list = GamePick.list(cfg)
        val now = GamePick.now(cfg)
        app.vitranslator.phone.run.Offline.useGame(h.act, now)
        drawOwn()
        OwnPlace.told(h).let { t ->
            if (place.tag != t) {
                place.tag = t
                place.removeAllViews()
                OwnPlace.note(h) { h.rerender() }?.let { place.addView(it) }
            }
        }
        // (refresh() comes with every change of state: the same choice is not built again under the player's finger)
        val wrong = app.vitranslator.phone.run.WrongGame.shown(now)?.takeIf { w -> list.any { it.first == w.game } }
        if (games.tag == Triple(now, list, wrong)) return
        games.tag = Triple(now, list, wrong)
        games.removeAllViews()
        val pick = GamePick.view(h, "برای دیدن همهٔ بازی‌ها روی نام بازی بزنید و فهرست را پایین بکشید.") { h.rerender() }
        games.addView(k.row(k.grow(k.text("بازی شما", k.base + 2f, k.text, k.heavy)), k.badge("${k.fa(list.size)} بازی"), gap = 8))
        // (owner 2026-12-24: "a warning above the translation: the wrong game chosen, and the translation comes incomplete")
        if (!phoneOnly(h.act)) games.addView(k.warnBox(GamePick.NOTE), LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) })
        games.addView(pick, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) })
        if (wrong != null) games.addView(k.column(
            k.text("⚠ " + wrong.text, k.base, k.warn, k.bold),
            k.button("انتخاب " + wrong.name, primary = true) { playGame(wrong.game) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) } },
            k.link("نه، بازی درست انتخاب شده") {
                app.vitranslator.phone.run.WrongGame.close(wrong)
                drawGames()
            },
        ).apply {
            background = k.round(k.panel2, 11, k.warn, 1.5)
            setPadding(k.dp(12), k.dp(12), k.dp(12), k.dp(4))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) })
        games.setPadding(0, 0, 0, k.dp(12))
    }

    private fun playGame(id: String) {
        if (GamePick.choose(h, id)) h.rerender()
    }

    override fun refresh() {
        drawGames()
        langs = App.core.languages()
        val running = Live.state in listOf(Live.State.STARTING, Live.State.CONNECTING, Live.State.READING)
        // (0.6.43, crash #2113, "Main thread stuck 5 s" on a phone of 3 GB: the web engine started with the app, for a picture
        // that comes only with the translation)
        if (running && overlayUrl == null && Prefs(h.act).preview) h.io {
            val url = App.core.localViewerUrl()
            if (url != null) h.ui {
                val w = if (overlayUrl == null) tvPageNow() else null
                if (w != null) {
                    overlayUrl = url
                    w.loadUrl(url)
                    // (the TV page draws the translations: the preview's own drawing of them stops)
                    preview.drawText = false
                }
            }
        }
        start.text = if (running) T("Stop") else T("Start translating")
        start.background = if (running) k.round(k.panel2, 9, k.line) else k.brand(9)
        start.setTextColor(if (running) k.text else Color.WHITE)
        start.setCompoundDrawablesRelativeWithIntrinsicBounds(if (running) null else k.tinted(R.drawable.ic_play, Color.WHITE, 16), null, null, null)
        val console = Prefs(h.act).console
        // gamefa: what happened, whole and plain, right under the button (the top line is short)
        startNote.textSize = k.base - 1f
        startNote.setTextColor(if (Live.state == Live.State.FAILED) k.err else k.muted)
        startNote.text = when {
            Live.state == Live.State.FAILED -> "⚠ " + Setup.explain(Live.detail)
            Live.state == Live.State.ENDED && Live.detail != null -> "متوقف شد: " + Setup.explain(Live.detail)
            XboxSay.waits(console == "xbox") -> XboxSay.TITLE + ". " + XboxSay.WHY
            // (owner 2026-11-23: the Xbox's own words, not the PS5's)
            Live.state == Live.State.CONNECTING && console == "xbox" -> "در حال وصل شدن به ایکس‌باکس… (اگر وصل نشد: ایکس‌باکس روشن یا در حالت Sleep باشد و Remote features روشن باشد؛ راهنما › «ایکس‌باکس»)"
            Live.state == Live.State.CONNECTING -> Ps5.say("در حال وصل شدن به PS5… (اگر بیش از یک دقیقه طول کشید: PS5 روشن باشد، روی همان مودم باشد و VPN خاموش باشد)")
            // 0.6.5: the dub is on but the game's lines have no speakers' names
            Live.state == Live.State.READING && app.vitranslator.phone.run.Dub.on && app.vitranslator.phone.run.Dub.noNames ->
                "وصل است ✓ ولی دوبله صدا ندارد، چون زیرنویس بازی نام گوینده ندارد. در بازی: Settings › Subtitles › «Speaker Names» را روشن کنید."
            Live.state == Live.State.READING && console == "phone" -> "گیمفا صفحهٔ گوشی را می‌خواند ✓ حالا بازی را باز کنید و گوشی را افقی بگیرید."
            Live.state == Live.State.READING && console == "xbox" -> "وصل است ✓ " + (if (phoneOnly(h.act) || GameOwn.nameless(GamePick.now(cfg))) "زیرنویس بازی" else "زیرنویس و Speaker Names بازی") + " را روشن کنید و وارد یک گفتگو در بازی شوید. صفحهٔ گوشی روشن بماند."
            Live.state == Live.State.READING -> Ps5.say("وصل است ✓ زیرنویس بازی را روشن کنید و وارد یک گفتگو در بازی شوید. (اگر دستهٔ PS5 قطع شد، یعنی برنامه با حساب بازی‌تان وصل شده: راهنما › «حساب PSN دوم»)")
            console == "phone" -> "بعد از «شروع ترجمه» به بازی بروید؛ زیرنویس فارسی روی خود بازی می‌آید."
            console == "xbox" -> T("Xbox: Microsoft's Remote Play player opens; keep the phone's screen on while playing.")
            console == "ps5" -> Ps5.say(T("Keep VI Translator open while playing (with a PS5 the screen can be off)."))
            else -> T("Choose your console in Source first.")
        }
        askTv()
        fixBtn.visibility = if (Live.state == Live.State.FAILED || (Live.state == Live.State.ENDED && Live.detail != null)) View.VISIBLE else View.GONE
        val rtl = langs.firstOrNull { it.code == cfg.str("target_lang", "ar") }?.rtl ?: true
        preview.rtl = rtl
        stageMessage()
        glance()
        paused.visibility = if (cfg.bool("live_translations", true)) View.GONE else View.VISIBLE
        lines()
    }

    /** Is a TV showing the translations? (off the main thread, at most every 4 s), then the note and the full-screen button. */
    private fun askTv() {
        val t = System.currentTimeMillis()
        if (t - tvAskedAt < 4000) return drawTv()
        tvAskedAt = t
        h.io {
            val tvs = try { App.core.pairedTvs() } catch (e: Exception) { emptyList() }
            val on = tvs.filter { it.online != false }
            tvShowing = on.isNotEmpty()
            tvName = on.firstOrNull()?.name
            h.ui { drawTv() }
        }
    }

    private fun drawTv() {
        val name = tvName
        tvNote.visibility = if (tvShowing) View.VISIBLE else View.GONE
        if (tvShowing) {
            tvNote.removeAllViews()
            tvNote.addView(k.text("📺 تلویزیون وصل است" + (if (name.isNullOrBlank()) "" else " ($name)"), k.base, k.text, k.bold))
            tvNote.addView(k.muted("زیرنویس فارسی هم روی تصویر بازی در تلویزیون می‌آید و هم (در حالت «فقط زیرنویس فارسی (تمام‌صفحه)» یا «زیرنویس و دوبله») روی صفحهٔ سیاه گوشی. «شروع ترجمه» را بزنید و روی تلویزیون ورودی HDMI که PS5 به آن وصل است را انتخاب کنید.", small = true))
        }
    }

    /** «راهنمای رفع خطا»: the steps for this failure; «هنوز درست نشد» sends the player's words with this failure's report. */
    private fun fixGuide() {
        val detail = Live.detail
        val console = Prefs(h.act).console
        android.app.AlertDialog.Builder(h.act)
            .setTitle("راهنمای رفع خطا")
            .setMessage(Setup.fixSteps(detail, console))
            .setPositiveButton("بستن", null)
            .setNeutralButton("هنوز درست نشد") { _, _ -> stillBroken(detail) }
            .show()
    }

    private fun stillBroken(detail: String?) {
        val input = android.widget.EditText(h.act).apply {
            hint = "کدام مرحله‌ها را انجام دادید و چه شد؟"
            minLines = 3
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val box = LinearLayout(h.act).apply {
            setPadding(k.dp(20), k.dp(8), k.dp(20), 0)
            addView(input, LinearLayout.LayoutParams(-1, -2))
        }
        android.app.AlertDialog.Builder(h.act)
            .setTitle("ارسال به پشتیبانی")
            .setMessage("مشکل را دقیق بنویسید. جواب را در «پیام‌ها» می‌گیرید.")
            .setView(box)
            .setNegativeButton("نه", null)
            .setPositiveButton("ارسال") { _, _ ->
                val m = "خطای اتصال: " + (detail ?: "-") + "\n" + input.text.toString().trim()
                android.widget.Toast.makeText(h.act, "در حال ارسال…", android.widget.Toast.LENGTH_SHORT).show()
                Reports.manual(h.act, "support (fix guide)", m) { id -> Reports.sentDialog(h.act, id) }
            }
            .show()
    }

    /** the one switch of the preview: the eye. Off: no picture is asked for any more, and its page goes too (the phone stays cool). */
    private fun setPreview(on: Boolean) {
        Prefs(h.act).preview = on
        if (!on) {
            App.reader?.preview = null
            tvHolder.removeAllViews()
            tvPage?.destroy()
            tvPage = null
            overlayUrl = null
            preview.drawText = true
            preview.picture = null
        }
        refresh()
    }

    private fun drawHead(on: Boolean) {
        if (stageHead.tag == on) return
        stageHead.tag = on
        stageHead.removeAllViews()
        val eye = k.iconButton(if (on) R.drawable.ic_eye else R.drawable.ic_eye_off, if (on) "خاموش کردن پیش‌نمایش" else "روشن کردن پیش‌نمایش") { setPreview(!on) }
        if (on) eye.apply {
            background = k.round(k.accentSoft, 10, k.accentUi, 1.5)
            setImageDrawable(k.tinted(R.drawable.ic_eye, k.accentUi, 21))
        }
        val row = k.row(
            k.grow(k.column(k.line("پیش‌نمایش بازی", k.base, k.text, k.bold), k.muted(if (on) "روشن" else "خاموش", small = true))),
            k.iconButton(R.drawable.ic_camera, T("Translate the whole picture")) { snapshot() },
            gap = 8,
        )
        for (b in listOfNotNull(if (on) k.iconButton(R.drawable.ic_fullscreen, T("Full screen")) { fullScreen() } else null, eye))
            row.addView(b, LinearLayout.LayoutParams(k.dp(k.touch), k.dp(k.touch)).apply { marginStart = k.dp(8) })
        stageHead.addView(row)
    }

    private fun stageMessage() {
        stageMsg.removeAllViews()
        val on = Prefs(h.act).preview
        drawHead(on)
        stage.visibility = if (on) View.VISIBLE else View.GONE
        stageMsg.visibility = View.VISIBLE
        when {
            !on -> stageMsg.visibility = View.GONE
            preview.picture == null -> {
                stageMsg.addView(k.text(T("No picture yet"), k.base + 1f, Color.WHITE, k.bold).apply { gravity = Gravity.CENTER })
                val msg = if (Live.state == Live.State.IDLE || Live.state == Live.State.ENDED || Live.state == Live.State.FAILED)
                    T("Press Start translating: the picture shows here once the console is connected.")
                else T("Waiting for the console's picture…")
                stageMsg.addView(k.text(msg, k.base - 1.5f, 0xffa0a7b5.toInt()).apply { gravity = Gravity.CENTER; setPadding(k.dp(20), k.dp(4), k.dp(20), 0) })
                stageMsg.background = null
            }
            else -> stageMsg.visibility = View.GONE
        }
    }

    fun picture(b: Bitmap) {
        val had = preview.picture != null
        preview.picture = b
        if (!had) stageMessage()
    }

    override fun tick() {
        val r = App.reader
        stats.text = if (r != null && Live.state == Live.State.READING) T("{n} read · {ms} ms", "n" to r.read, "ms" to r.lastMs) else ""
        stats.visibility = if (stats.text.isEmpty() || !cfg.bool("fps_badge", false)) View.GONE else View.VISIBLE
        // (0.4.66: while the whole offline pack downloads, its card shows how far, and once more when it is done)
        val busy = app.vitranslator.phone.run.Offline.fullBusy
        if (busy || packWasBusy) {
            packWasBusy = busy
            glance()
        }
    }

    private var packWasBusy = false

    // ---- what is running, at a glance (the desktop's .glance cards)
    private fun glance() {
        glance.removeAllViews()
        val console = Prefs(h.act).console
        val ps = Ps5.saved(h.act)
        val source = when (console) {
            "ps5" -> if (ps != null) "${Ps5.word} · ${ps.nickname.ifEmpty { ps.host }}" else Ps5.say(T("PlayStation 5 (not linked yet)"))
            "xbox" -> "Xbox"
            "phone" -> "این گوشی"
            "card" -> T("Capture card")
            else -> T("Not chosen yet")
        }
        val sourceNote = when {
            console == "ps5" && !Chiaki.available -> T("PS Remote Play isn't in this build of the app.")
            Live.state == Live.State.READING -> T("Reading the game")
            else -> ""
        }
        glance.addView(glanceCard(R.drawable.ic_source, T("Picture source"), source, sourceNote) { h.go("source") })
        // 0.4.65 (owner 2026-11-23: "«منبع ترجمه» up, beside «منبع تصویر», and its menu like that one"): a card like the
        // picture source's, its «تغییر» opening the «منبع ترجمه» tab (online or offline, the whole pack's state there)
        val off = app.vitranslator.phone.run.Offline
        // (0.6.53: the chosen game's own pack; a game that has none shows only the online translation)
        val isOff = app.vitranslator.phone.run.Packs.wanted(h.act, off.packGame) && (off.isOffline(h.act) || off.fullLines > 0 || off.fullBusy)
        val fullV = off.fullVersion(h.act).toIntOrNull() ?: 0
        val trNote = when {
            !isOff -> "بستهٔ روی گوشی فوری؛ جملهٔ تازه از سرور گیمفا"
            off.fullBusy -> "در حال دانلود نسخهٔ کامل آفلاین… " + (if (off.fullTotal > 0) "${off.fullPercent}٪" else "")
            off.fullLines > 0 && fullV >= 2 -> "نسخهٔ کامل آفلاین (نسخهٔ $fullV) ✓ · ${off.fullLines} جمله"
            off.fullLines > 0 -> "بستهٔ آفلاین روی گوشی (${off.fullLines} جمله)؛ برای نسخهٔ کامل «تغییر» را بزنید"
            else -> "بستهٔ کامل هنوز دریافت نشده؛ «تغییر» را بزنید"
        }
        // F246: any other game: the phone's own translation, and whether it can yet
        val other = off.packGame == off.OTHER
        val own = app.vitranslator.phone.run.PhoneTr
        if (other) glance.addView(glanceCard(R.drawable.ic_globe, "منبع ترجمه", "ترجمهٔ خود گوشی", when {
            !own.mine(h.act) -> "زمان استفاده تمام شده؛ اشتراک لازم است"
            !own.on(h.act) -> "خاموش است؛ «تغییر» را بزنید و روشنش کنید"
            else -> "کیفیتش از هوش مصنوعی گیمفا پایین‌تر است"
        }) { h.go("trsource") })
        else glance.addView(glanceCard(R.drawable.ic_globe, "منبع ترجمه", if (isOff) "بستهٔ آفلاین" else "ترجمهٔ آنلاین", trNote) { h.go("trsource") })
        val lang = langs.firstOrNull { it.code == cfg.str("target_lang", "ar") }
        val engine = TranslatorPanel.engineName(cfg.str("engine", "local"))
        glance.addView(glanceCard(R.drawable.ic_translator, T("Language"), lang?.name ?: cfg.str("target_lang"), engine) { h.go("translator") })
        val areas = cfg.areas()
        val names = (0 until areas.length()).map { areas.getJSONObject(it) }.filter { it.optBoolean("enabled", true) }.joinToString("، ") { AREA_FA[it.optString("id")] ?: T(it.optString("name")) }
        if (showMode(h.act) != "dub") glance.addView(glanceCard(R.drawable.ic_subtitle, "ظاهر زیرنویس", SubStyle.summary(h.act), "صفحهٔ سیاه زیرنویس") { h.go("looks") })
        glance.addView(glanceCard(R.drawable.ic_areas, T("Read areas"), names.ifEmpty { "—" }, cfg.activeProfile()?.optString("name") ?: "") { h.go("areas") })
    }

    private fun glanceCard(icon: Int, key: String, value: String, note: String, change: () -> Unit): View {
        val ic = k.icon(icon, k.accentUi, 20).apply {
            background = k.round(k.accentSoft, 10)
            setPadding(k.dp(8), k.dp(8), k.dp(8), k.dp(8))
            layoutParams = LinearLayout.LayoutParams(k.dp(38), k.dp(38))
            scaleType = android.widget.ImageView.ScaleType.CENTER
        }
        val bodyCol = k.column(k.label(key), k.text(value, k.base, k.text, k.bold).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        })
        if (note.isNotEmpty()) bodyCol.addView(k.muted(note, small = true))
        return k.row(ic, k.grow(bodyCol), k.link(T("Change"), change), gap = 12).apply {
            background = k.round(k.panel, 14, k.line)
            setPadding(k.dp(12), k.dp(12), k.dp(8), k.dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
            setOnClickListener { change() }
        }
    }

    // ---- the live translations: newest first, the English small above its translation
    override fun lines() {
        val all = App.core.lines(40)
        val ls = all.filter { it.id > clearedAt }.asReversed()
        val rtl = langs.firstOrNull { it.code == cfg.str("target_lang", "ar") }?.rtl ?: true
        // the latest of each area, drawn on the preview
        preview.shown = all.groupBy { it.areaId }.mapValues { (_, v) -> shownText(h.act, v.last().original, v.last().translated) }.filterValues { it.isNotEmpty() }
        log.removeAllViews()
        if (ls.isEmpty()) {
            log.addView(k.muted(T("Translations appear here as the game shows text."), small = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, k.dp(14), 0, k.dp(14))
            })
            return
        }
        for (l in ls.take(30)) log.addView(lineView(l, rtl))
    }

    private fun lineView(l: Line, rtl: Boolean) = k.column(
        k.text(l.original, k.base - 1f, k.muted).apply { textDirection = View.TEXT_DIRECTION_LTR },
        k.text(l.translated.ifEmpty { "…" }, k.base + 2.5f, k.text, if (rtl) k.font("Tajawal-Bold.ttf") else k.bold).apply {
            textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        },
    ).apply {
        setPadding(0, k.dp(8), 0, k.dp(8))
        background = k.round(Color.TRANSPARENT, 0)
    }

    private fun snapshot() {
        Snaps.take(h) { snap, err ->
            if (snap != null) Snaps.got(h, snap)
            else android.widget.Toast.makeText(h.act, T("Could not translate the picture: {e}", "e" to (err ?: "")), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    override fun close() {
        tvPage?.destroy()
        tvPage = null
    }

    // ---- start / stop (the phone connects to the console; the desktop reads a window)
    private fun startOrStop(paid: Boolean = false) {
        val running = Live.state in listOf(Live.State.STARTING, Live.State.CONNECTING, Live.State.READING)
        if (running) {
            TranslateService.stop(h.act)
            return
        }
        // 0.6.31 (owner 2026-12-22: "who has no subscription gets a message to buy one, and its button goes there by itself")
        if (!paid) {
            SubShop.gate(h.act, k, { (h.act as? MainActivity)?.showMenu("sub") }) { startOrStop(paid = true) }
            return
        }
        if (Prefs(h.act).console == "ps5") {
            Setup.blocker(h.act)?.let { b ->
                k.ask(b.fix, if (b.open != null && b.action != null) b.action else "رفتن به راه‌اندازی") {
                    if (b.open != null) b.open.invoke(h.act) else h.go("source")
                }
                return
            }
        }
        when (Prefs(h.act).console) {
            "ps5" -> {
                TranslateService.start(h.act, TranslateService.Source.PS5)
                if (showMode(h.act) == "sub" || showMode(h.act) == "both") subtitleScreen()
            }
            // AV3: VI's own Xbox player (sign-in with a code) or Microsoft's web player, as chosen in «منبع»
            "xbox" -> if (Prefs(h.act).xboxWebPlayer) XboxActivity.open(h.act) else TranslateService.start(h.act, TranslateService.Source.XBOX)
            // AV4: a USB capture card (the card is a camera to Android: its permission first, then MainActivity starts it;
            // the microphone's for its sound asked once with it: without it, the picture alone)
            "card" -> {
                val ask = listOfNotNull(
                    android.Manifest.permission.CAMERA.takeIf { h.act.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED },
                    android.Manifest.permission.RECORD_AUDIO.takeIf {
                        Prefs(h.act).cardSound && !Prefs(h.act).cardSoundAsked && h.act.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    },
                )
                if (ask.isEmpty()) TranslateService.start(h.act, TranslateService.Source.CARD)
                else {
                    if (android.Manifest.permission.RECORD_AUDIO in ask) Prefs(h.act).cardSoundAsked = true
                    h.act.requestPermissions(ask.toTypedArray(), MainActivity.ASK_CAMERA)
                }
            }
            // 0.6.91: this phone's own screen: the two things Android asks, then the service
            "phone" -> PhoneScreen.start(h.act, k)
            else -> h.go("source")
        }
    }

    /**
     * gamefa: the phone as a subtitle screen next to the TV (owner 2026-11-21): all black, Android's own
     * bars hidden, nothing but the game's words. The newest dialogue line large in the middle, the one
     * before it dim above; a line stays until the next one (at most 12 s and a little more for long ones).
     * The game's help and instructions ("press L1...") sit fixed at the bottom, as in the game. ‹ › and
     * a swipe go back through the lines; 6 s untouched comes back to the live line. Only icons to close
     * and to lock it sideways; the status in tiny dim letters at the very bottom.
     */
    private fun subtitleScreen() {
        // (F250, owner 2026-12-26: "with the full-screen subtitles open the preview must go off by itself: no sense in showing it
        // there too, and the phone gets hot")
        if (Prefs(h.act).preview) setPreview(false)
        val d = Dialog(h.act, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val face = try {
            android.graphics.Typeface.createFromAsset(h.act.assets, "fonts/NotoSansArabic.ttf")
        } catch (e: Exception) {
            null
        }
        fun line(size: Float, color: Int) = TextView(h.act).apply {
            textSize = size
            setTextColor(color)
            typeface = face
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            setLineSpacing(0f, 1.25f)
            setPadding(k.dp(56), k.dp(6), k.dp(56), k.dp(6))
        }
        val before = line(19f, Color.argb(110, 255, 255, 255))
        val now = line(30f, Color.WHITE)
        val browsing = line(11f, Color.argb(120, 255, 255, 255))
        val hintBox = line(17f, Color.WHITE).apply {
            background = k.round(Color.argb(150, 30, 30, 30), 10)
            setPadding(k.dp(16), k.dp(8), k.dp(16), k.dp(8))
            visibility = View.GONE
        }
        val diag = line(9.5f, Color.argb(80, 255, 255, 255)).apply { setPadding(k.dp(12), 0, k.dp(12), k.dp(6)) }
        // Gamefa (owner 2026-12-07: "when the game's phone opens or a message is read, the screen in two: the subtitles
        // and the dub on top, the messages below; sideways left and right. Now the messages fall on the subtitles"): the
        // phone's messages in their own half while the game's phone is up (and 3 s after), the subtitles in the other
        // (they scroll: see PhoneMessages)
        val phoneHalf = PhoneMessages(h.act)
        // (owner 2026-12-20: the map's missions, its list and the Brief on the whole black screen while the game's map is up)
        val pageCol = LinearLayout(h.act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(k.dp(24), k.dp(56), k.dp(24), k.dp(40))
        }
        val pagePanel = android.widget.ScrollView(h.act).apply {
            setBackgroundColor(Color.BLACK)
            isFillViewport = true
            addView(pageCol, FrameLayout.LayoutParams(-1, -2))
            visibility = View.GONE
        }
        var pageDrawn: List<Pair<String, Int>>? = null
        var pageSeenAt = 0L
        // owner 2026-11-22: until the translation runs, never a black screen with nothing on it: what is
        // happening and what to do, large, in the middle; a start button when it is not running
        val noticeTitle = line(28f, Color.WHITE)
        val noticeText = line(20f, Color.argb(220, 255, 255, 255)).apply { setPadding(k.dp(40), k.dp(10), k.dp(40), k.dp(6)) }
        val noticeStart = k.button("شروع ترجمه", primary = true) {
            d.dismiss()
            startOrStop()
        }.apply { textSize = 22f; setPadding(k.dp(36), k.dp(14), k.dp(36), k.dp(14)) }
        val noticeFix = k.button("راهنمای رفع خطا") {
            d.dismiss()
            fixGuide()
        }.apply { textSize = 18f; visibility = View.GONE }
        val notice = LinearLayout(h.act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(noticeTitle, LinearLayout.LayoutParams(-1, -2))
            addView(noticeText, LinearLayout.LayoutParams(-1, -2))
            addView(noticeStart, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(18); gravity = Gravity.CENTER_HORIZONTAL })
            addView(noticeFix, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(10); gravity = Gravity.CENTER_HORIZONTAL })
            visibility = View.GONE
        }
        // owner 2026-11-21: the subtitle itself in the middle of the black screen; the one before above it
        // (owner 2026-12-18: "the bottom is better, only not over the phone's messages": the tips, the mission's line, the
        // cards and the notices at the bottom of the subtitles' part - the whole screen, or its half when the phone's
        // messages have the other half - above the state line; the subtitle itself stays where it was, in the middle)
        val upper = LinearLayout(h.act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            addView(browsing)
            addView(before)
        }
        val lower = LinearLayout(h.act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            addView(hintBox, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = k.dp(8); gravity = Gravity.CENTER_HORIZONTAL })
        }
        val center = LinearLayout(h.act).apply {
            orientation = LinearLayout.VERTICAL
            addView(upper, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(now, LinearLayout.LayoutParams(-1, -2))
            addView(lower, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val bottom = LinearLayout(h.act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(diag)
        }
        fun icon(t: String, click: () -> Unit) = TextView(h.act).apply {
            text = t
            textSize = 20f
            setTextColor(Color.argb(90, 255, 255, 255))
            gravity = Gravity.CENTER
            setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
            setOnClickListener { click() }
        }
        // history: the dialogue lines seen on this screen, newest last
        val history = ArrayList<CharSequence>()
        val historyEn = ArrayList<String>()
        var pos = -1 // -1 = live
        var touched = 0L
        fun showAt(i: Int) {
            pos = i
            touched = System.currentTimeMillis()
            if (i in history.indices) {
                now.text = history[i]
                before.text = if (i > 0 && SubStyle.before(h.act)) history[i - 1] else ""
                browsing.text = "جملهٔ ${i + 1} از ${history.size} · برای برگشت به زنده صبر کنید"
            }
        }
        fun older() {
            if (history.isEmpty()) return
            showAt(if (pos < 0) maxOf(0, history.size - 2) else maxOf(0, pos - 1))
        }
        fun newer() {
            if (pos < 0) return
            if (pos + 1 >= history.size) {
                pos = -1
                browsing.text = ""
            } else {
                showAt(pos + 1)
            }
        }
        // (owner 2026-12-04: back from the full-screen translation the app stayed sideways): the app itself is always
        // upright; only these full-screen views turn it, and they give it back upright (Orient)
        Orient.held++
        h.act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        // owner 2026-11-21: larger, no red; the arrow itself says the way: ↕ upright (turns with the phone), ↔ sideways
        val rotate = icon("↕") {}.apply {
            textSize = 30f
            // owner 2026-11-22: the same colour as the other buttons (it was brighter)
            setTextColor(Color.argb(90, 255, 255, 255))
            setPadding(k.dp(18), k.dp(8), k.dp(18), k.dp(8))
        }
        rotate.setOnClickListener {
            val locked = h.act.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            h.act.requestedOrientation = if (locked) ActivityInfo.SCREEN_ORIENTATION_FULL_USER else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            rotate.text = if (locked) "↕" else "↔"
        }
        val root = FrameLayout(h.act).apply {
            setBackgroundColor(Color.BLACK)
            addView(center, FrameLayout.LayoutParams(-1, -1))
            addView(phoneHalf, FrameLayout.LayoutParams(-1, -1))
            addView(pagePanel, FrameLayout.LayoutParams(-1, -1))
            addView(notice, FrameLayout.LayoutParams(-1, -1))
            addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            addView(icon("✕") { d.dismiss() }.apply { tag = "top" }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.RIGHT))
            addView(rotate.apply { tag = "top" }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT))
            // ☰ (owner 2026-11-21: a missed line must be readable at once; 2026-11-22 back, "the 3 lines, the
            // subtitles' history"): the recent lines, newest at the bottom, each with its English
            addView(icon("☰") {
                val col = LinearLayout(h.act).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(k.dp(18), k.dp(18), k.dp(18), k.dp(18))
                }
                if (history.isEmpty()) col.addView(line(15f, Color.argb(150, 255, 255, 255)).apply { text = "هنوز جمله‌ای نیامده." })
                for (i in history.indices.toList().takeLast(30)) {
                    col.addView(line(18f, Color.WHITE).apply { text = history[i]; gravity = Gravity.RIGHT; setPadding(0, k.dp(10), 0, 0) })
                    col.addView(line(12f, Color.argb(110, 255, 255, 255)).apply {
                        // (F254: a word tapped tells its meaning)
                        GameHelp.tappable(h, this, historyEn.getOrNull(i) ?: "", history[i].toString())
                        gravity = Gravity.LEFT
                        setPadding(0, 0, 0, k.dp(4))
                    })
                }
                val sc = android.widget.ScrollView(h.act).apply { setBackgroundColor(Color.argb(240, 10, 10, 12)); addView(col) }
                val ld = Dialog(h.act, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
                val shut = icon("✕") { ld.dismiss() }
                ld.setContentView(FrameLayout(h.act).apply {
                    addView(sc, FrameLayout.LayoutParams(-1, -1))
                    addView(shut, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.RIGHT))
                    val box = this
                    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> clearOfCamera(box, shut, 0f, 0f, k.dp(4)) }
                })
                // 0.4.46 (owner 2026-11-22: "the ☰ lines: Android's 3 buttons come over them, a part can't be seen"):
                // Android's bars hidden here too, as on the black screen itself, and the lines kept clear of where
                // the bars and the camera are, so the newest line (at the bottom) is never under the buttons
                sc.clipToPadding = false
                sc.setOnApplyWindowInsetsListener { v, ins ->
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        val b = ins.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                        v.setPadding(b.left, b.top, b.right, b.bottom)
                    } else {
                        @Suppress("DEPRECATION")
                        v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
                    }
                    ins
                }
                ld.show()
                ld.window?.let { w ->
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        w.setDecorFitsSystemWindows(false)
                        w.insetsController?.let { c ->
                            c.hide(android.view.WindowInsets.Type.systemBars())
                            c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        w.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    }
                }
                sc.post { sc.fullScroll(View.FOCUS_DOWN) }
            }.apply { tag = "top" }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            // F254: stuck in the game, or what was going on: beside ☰, without leaving the subtitles
            addView(icon("؟") { GameHelp(h, GameHelp.STUCK).open() }.apply { tag = "top"; contentDescription = "کمک بازی" },
                FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { leftMargin = k.dp(56) })
            if (Clip.on(h.act)) addView(icon("●") { ClipCard.save(h) }.apply { tag = "top"; contentDescription = "ذخیرهٔ ۳۰ ثانیهٔ آخر" },
                FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { rightMargin = k.dp(56) })
            // ‹ on the left goes back (older), › on the right forward: in Persian reading, as a book
            // (owner 2026-11-21: pointing outwards; in a Persian (right-to-left) text ‹ › are drawn mirrored)
            addView(icon("›") { newer() }.apply { textSize = 34f; textDirection = View.TEXT_DIRECTION_LTR; tag = "arrow" }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.RIGHT))
            addView(icon("‹") { older() }.apply { textSize = 34f; textDirection = View.TEXT_DIRECTION_LTR; tag = "arrow" }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.LEFT))
        }
        // 0.4.72 (Iman's support message, owner 2026-11-24: "the app customisable, each player sets it as he likes, nothing
        // forced"): with «بخش‌های دیگر سر جای خودشان» (off unless turned on) an area of the profile other than the
        // subtitles (a corner of notifications, the game's phone messages) is drawn in its own place on the black screen,
        // not in the middle among the dialogue; its lines kept as they come
        val placed = FrameLayout(h.act)
        root.addView(placed, 1, FrameLayout.LayoutParams(-1, -1))
        val placedViews = HashMap<String, TextView>()
        val rects = HashMap<String, FloatArray>()
        h.io {
            val got = HashMap<String, FloatArray>()
            try {
                val a = org.json.JSONObject(App.core.configJson()).optJSONArray("areas")
                for (i in 0 until (a?.length() ?: 0)) {
                    val o = a!!.getJSONObject(i)
                    val id = o.optString("id")
                    if (id.isEmpty() || id == "subtitles" || id in INFO_AREAS || !o.optBoolean("enabled", true)) continue
                    got[id] = floatArrayOf(o.optDouble("x").toFloat(), o.optDouble("y").toFloat(), o.optDouble("w").toFloat(), o.optDouble("h").toFloat())
                }
            } catch (e: Exception) {
                // (no areas: everything in the middle, as before)
            }
            h.ui { rects.putAll(got) }
        }
        fun placeAreas(all: List<app.vitranslator.phone.core.Line>, shown: Set<String>?, t: Long) {
            val on = SubStyle.on(h.act, "areas_in_place", false)
            placed.visibility = if (on) View.VISIBLE else View.GONE
            if (!on) return
            val W = placed.width.toFloat()
            val H = placed.height.toFloat()
            if (W <= 0f || H <= 0f) return
            val keep = HashSet<String>()
            for ((id, r) in rects) {
                val la = all.lastOrNull { it.areaId == id && it.translated.isNotBlank() } ?: continue
                if (!(shown?.contains(id) ?: (t - la.timeMs < 15000))) continue
                keep.add(id)
                val tv = placedViews.getOrPut(id) {
                    TextView(h.act).apply {
                        setTextColor(Color.WHITE)
                        textDirection = View.TEXT_DIRECTION_RTL
                        gravity = Gravity.RIGHT
                        setLineSpacing(0f, 1.2f)
                        background = k.round(Color.argb(150, 40, 40, 44), 10)
                        setPadding(k.dp(10), k.dp(6), k.dp(10), k.dp(6))
                        placed.addView(this)
                    }
                }
                tv.text = la.translated.replace("🎮", "")
                tv.textSize = SubStyle.size(h.act) * 0.6f
                tv.typeface = SubStyle.face(h.act)
                // (as wide as the area, at least a third of the screen; kept inside the screen)
                val w = (r[2] * W).coerceIn(W / 3f, W * 0.9f)
                val x = (r[0] * W).coerceIn(0f, W - w)
                val y = (r[1] * H).coerceIn(0f, H * 0.85f)
                tv.layoutParams = FrameLayout.LayoutParams(w.toInt(), -2, Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = x.toInt()
                    // 0.6.5: all of it on the screen: a card low in the game moved up by its own height
                    tv.measure(
                        View.MeasureSpec.makeMeasureSpec(w.toInt(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    )
                    topMargin = minOf(y, H - tv.measuredHeight - k.dp(8)).coerceAtLeast(0f).toInt()
                }
            }
            for ((id, v) in placedViews) v.visibility = if (id in keep) View.VISIBLE else View.GONE
        }
        // owner 2026-11-22: sideways, ‹ › sit lower - in the middle of the screen's lower half (upright: the middle);
        // a button over the camera moves just clear of it
        fun arrange() {
            val down = if (root.width > root.height) root.height / 4f else 0f
            for (i in 0 until root.childCount) {
                val c = root.getChildAt(i)
                when (c.tag) {
                    "arrow" -> clearOfCamera(root, c, 0f, down, k.dp(4))
                    "top" -> clearOfCamera(root, c, 0f, 0f, k.dp(4))
                }
            }
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> arrange() }
        // owner 2026-12-25 (F220: "the ✕ and the others, two hours in one place, leave a shadow on the screen; let them be
        // hidden"): a touch of the page puts its buttons and the line at the bottom away, another brings them back (kept)
        val own = h.act.getSharedPreferences("gamefa", 0)
        var bare = own.getBoolean("subs_bare", false)
        fun say(t: String) = android.widget.Toast.makeText(h.act, t, android.widget.Toast.LENGTH_LONG).show()
        fun dress() {
            for (i in 0 until root.childCount) root.getChildAt(i).let { if (it.tag == "top" || it.tag == "arrow") it.visibility = if (bare) View.INVISIBLE else View.VISIBLE }
        }
        dress()
        if (bare) say("برای برگشتن دکمه‌ها، یک بار روی صفحه بزنید") else if (own.getInt("subs_bare_told", 0) < 2) {
            own.edit().putInt("subs_bare_told", own.getInt("subs_bare_told", 0) + 1).apply()
            say("یک بار لمس صفحه، دکمه‌ها را پنهان می‌کند و لمس دوباره برمی‌گرداند")
        }
        // a swipe: right-to-left = older, left-to-right = newer
        var downX = 0f
        var downY = 0f
        root.setOnTouchListener { _, e ->
            when (e.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.x
                    downY = e.y
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val dx = e.x - downX
                    if (dx < -k.dp(60)) older() else if (dx > k.dp(60)) newer()
                    else if (kotlin.math.abs(dx) < k.dp(12) && kotlin.math.abs(e.y - downY) < k.dp(12) && e.eventTime - e.downTime < 500) {
                        bare = !bare
                        own.edit().putBoolean("subs_bare", bare).apply()
                        dress()
                    }
                }
            }
            true
        }
        // (the camera's place is known with the window's insets)
        root.setOnApplyWindowInsetsListener { v, ins ->
            v.post { arrange() }
            ins
        }
        d.setContentView(root)
        d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        d.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (android.os.Build.VERSION.SDK_INT >= 28) d.window?.let { w ->
            w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        // Android's bars (back, home, recent) hidden: a swipe from the edge shows them for a moment
        d.window?.let { w ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false)
                w.insetsController?.let { c ->
                    c.hide(android.view.WindowInsets.Type.systemBars())
                    c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                w.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
        }
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var open = true
        var lastSubId = -1L
        var lastSubAt = 0L
        var lastSubLen = 0
        // the information areas (the game's tip box, the mission's line): what each shows, when it was last on the
        // game's screen, and when new information last came
        val infoSeen = HashMap<String, Pair<Long, String>>()
        val infoLast = HashMap<String, Long>()
        var infoNewAt = 0L
        // (the split: when the phone was last up, since when, and the layout drawn: 0 none, 1 top/bottom, 2 side by side)
        var phoneLastAt = 0L
        var phoneSince = 0L
        var phonePage: List<PhoneMessages.Msg>? = null
        var phonePageAt = 0L
        // (the chat on the game's phone: received messages on the right with the sender's name in its colour, the
        // player's own (the game's blue bubbles) on the left in blue, under «شما»; replies to pick marked; at most
        // the last 30 (they scroll). Null when nothing on it is translated.)
        // (owner 2026-12-18: "sent and received can't be told apart": each its own bubble, see PhoneMessages)
        fun phoneChat(items: org.json.JSONArray): List<PhoneMessages.Msg>? {
            val blue = Color.rgb(120, 190, 255)
            val rows = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
                .filter { it.optString("k") in setOf("msg", "me", "choice") && it.optString("text").isNotBlank() && !it.optBoolean("failed") }
                .distinctBy { it.optString("k") + "|" + it.optString("from") + "|" + it.optString("text").filter { ch -> ch.isLetterOrDigit() } }
                .takeLast(30)
            if (rows.isEmpty()) return null
            return rows.mapIndexed { i, it ->
                val k = it.optString("k")
                val who = when (k) {
                    "me" -> "شما"
                    "choice" -> "پاسخ برای انتخاب"
                    else -> it.optString("from")
                }
                val prev = rows.getOrNull(i - 1)
                val same = prev != null && prev.optString("k") == k && (k != "msg" || prev.optString("from") == it.optString("from"))
                val c = when (k) {
                    "me", "choice" -> blue
                    else -> try { Color.parseColor(it.optString("color")) } catch (e: Exception) { Color.rgb(255, 210, 120) }
                }
                PhoneMessages.Msg(k, if (same) "" else who, c, it.optString("text").replace("🎮", "⌨").trim())
            }
        }
        var splitDrawn = 0
        var splitW = 0
        var lookSz = -1f
        var lookFace: android.graphics.Typeface? = null
        var shownAt = 0L
        var shownAreas: Set<String>? = null
        var hintDrawn = ""
        var hintMost = 0
        var hintSize = 0f
        var docWords = ""
        val poll = object : Runnable {
            override fun run() {
                if (!open) return
                h.io {
                    val all = try {
                        App.core.lines(30)
                    } catch (e: Exception) {
                        emptyList()
                    }
                    val ovAsked = System.currentTimeMillis() - shownAt > 500
                    // (support #1247, 2026-12-13: the phone read whole by the core - its "phone" page - tells the player's
                    // own messages (blue, "me") from those received ("msg"): shown apart in the messages' half)
                    var ovPhone: org.json.JSONArray? = null
                    var ovDoc: Pair<Boolean, List<Pair<String, Int>>>? = null
                    val mapPage = if (!ovAsked) null else try {
                        pageBlocks(App.core.screenJson())
                    } catch (e: Exception) {
                        null
                    }
                    val ovAreas = if (!ovAsked) null else try {
                        shownAt = System.currentTimeMillis()
                        App.core.overlayJson()?.let { j ->
                            val o = org.json.JSONObject(j)
                            ovPhone = o.optJSONObject("phone")?.optJSONArray("items")
                            ovDoc = overlayDocument(o)
                            o.optJSONObject("shown")?.keys()?.asSequence()?.toSet()
                        }
                    } catch (e: Exception) {
                        null
                    }
                    val pageNow = mapPage ?: ovDoc?.takeIf { it.first }?.second
                    h.ui {
                        val t = System.currentTimeMillis()
                        val inPlace = SubStyle.on(h.act, "areas_in_place", false)
                        val subs = all.filter { it.translated.isNotBlank() && it.dialogue && !(inPlace && rects.containsKey(it.areaId)) }
                        subs.lastOrNull()?.let { l ->
                            if (l.id != lastSubId) {
                                lastSubId = l.id
                                lastSubAt = t
                                val text = SubStyle.styled(h.act, l.original, l.translated.replace("🎮", ""))
                                lastSubLen = text.length
                                if (history.lastOrNull()?.toString() != text.toString()) {
                                    history.add(text)
                                    historyEn.add(l.original)
                                }
                                while (history.size > 60) {
                                    history.removeAt(0)
                                    historyEn.removeAt(0)
                                }
                                if (pos >= 0) pos = maxOf(-1, pos - if (history.size >= 60) 1 else 0)
                            }
                        }
                        if (pos >= 0 && t - touched > 6000) {
                            pos = -1
                            browsing.text = ""
                        }
                        if (pos < 0) {
                            // a line stays until the next one, at most 12 s (+ a little for long ones)
                            val alive = lastSubId >= 0 && t - lastSubAt < 12000 + 1000L * SubStyle.stay(h.act) + 50L * lastSubLen
                            now.text = if (alive && history.isNotEmpty()) history.last() else ""
                            before.text = if (alive && history.size >= 2 && SubStyle.before(h.act)) history[history.size - 2] else ""
                            // (the look chosen under «ظاهر زیرنویس گوشی», read each time: a change shows at once)
                            val sz = SubStyle.size(h.act)
                            if (sz != lookSz) {
                                lookSz = sz
                                now.textSize = sz
                                before.textSize = sz * 0.63f
                            }
                            val fc = SubStyle.face(h.act)
                            if (fc !== lookFace) {
                                lookFace = fc
                                now.typeface = fc
                                before.typeface = fc
                            }
                            now.setTextColor(SubStyle.color(h.act))
                        }
                        // owner 2026-11-21: the mission line leaves this screen when it leaves the game's: the
                        // core's overlay says which areas show something now (the log keeps old lines)
                        // (asked off the main thread, below: the core may be busy reading a frame - a likely cause
                        // of the "isn't responding" closes in the stats)
                        if (ovAsked) {
                            shownAreas = ovAreas
                            docWords = ovDoc?.takeIf { !it.first }?.second?.joinToString("\n") { it.first } ?: ""
                            phonePage = ovPhone?.let { phoneChat(it) }
                            if (phonePage != null) phonePageAt = t
                        }
                        placeAreas(all, shownAreas, t)
                        // 0.4.48 (owner 2026-11-22: "some information comes and is not translated; the 30 s only if no new
                        // information comes on the screen - new information subtitled at once"): every information area
                        // the game shows now (the tip and the mission's line together, before only the newest one of
                        // them), and one that left the game's screen kept 30 s - unless new information came after it left
                        // (0.4.91: the game's cards and the phone's messages too, unless shown in their places)
                        val tips = SubStyle.tips(h.act)
                        // (the phone's messages: their own half, not the box under the subtitles)
                        val phoneOn = all.lastOrNull { it.areaId == "phone" && it.translated.isNotBlank() }
                            ?.let { la -> shownAreas?.contains("phone") ?: (System.currentTimeMillis() - la.timeMs < 15000) } == true
                        val pageOn = phonePage != null && t - phonePageAt < 3000
                        if (phoneOn || pageOn) {
                            if (t - phoneLastAt > 3000) phoneSince = t - 1000
                            phoneLastAt = t
                        }
                        // (and while the player scrolls the messages: 10 s after the last touch, the game's phone put away or not)
                        val split = !(inPlace && rects.containsKey("phone")) && (t - phoneLastAt < 3000 || (splitDrawn != 0 && phoneHalf.reading(t)))
                        val mode = if (!split) 0 else if (root.width > root.height) 2 else 1
                        if (mode != splitDrawn || (mode != 0 && root.width != splitW)) {
                            splitDrawn = mode
                            splitW = root.width
                            val W = root.width
                            val Hh = root.height
                            center.layoutParams = when (mode) {
                                1 -> FrameLayout.LayoutParams(-1, Hh / 2, Gravity.TOP)
                                2 -> FrameLayout.LayoutParams(W / 2, -1, Gravity.LEFT)
                                else -> FrameLayout.LayoutParams(-1, -1)
                            }
                            phoneHalf.layoutParams = when (mode) {
                                1 -> FrameLayout.LayoutParams(-1, Hh / 2, Gravity.BOTTOM)
                                else -> FrameLayout.LayoutParams(W / 2, -1, Gravity.RIGHT)
                            }
                            phoneHalf.visibility = if (mode == 0) View.GONE else View.VISIBLE
                            if (mode != 0 && !phoneHalf.reading(t)) phoneHalf.toNewest()
                        }
                        if (mode != 0) {
                            // (the messages read since the phone came up, each once, the newest last: at most 15)
                            // (owner 2026-12-18, F192: "all in one box", "messages twice": each bubble its own - the core
                            // gives one per line, the player's own marked - and one read again in a later reading once;
                            // at most the last 30)
                            val msgs = all.filter { it.areaId == "phone" && it.translated.isNotBlank() && it.timeMs >= phoneSince - 60000 }
                                .flatMap { it.translated.replace("🎮", "⌨").split("\n") }
                                .map { it.trim() }.filter { it.trim('\u2063').isNotBlank() }
                                .distinctBy { it.trim('\u2063').filter { ch -> ch.isLetterOrDigit() } }.takeLast(30)
                            val page = phonePage.takeIf { pageOn }
                            // (clear of ✕ ☰ ↕ at the top when the half reaches there, and of the line at the bottom)
                            phoneHalf.clear(if (mode == 2) k.dp(48) else k.dp(8), maxOf(k.dp(12), diag.height + k.dp(4)))
                            phoneHalf.show(page ?: msgs.mapIndexed { i, m ->
                                val mine = m.startsWith('\u2063')
                                val first = i == 0 || msgs[i - 1].startsWith('\u2063') != mine
                                PhoneMessages.Msg(if (mine) "me" else "msg", if (!first) "" else if (mine) "شما" else "", Color.rgb(120, 190, 255), m.trim('\u2063').trim())
                            }, page == null && !phoneOn, SubStyle.size(h.act) * 0.7f, SubStyle.face(h.act))
                        }
                        val boxAreas = BOX_AREAS.filter { a -> if (a in INFO_AREAS) tips else !(inPlace && rects.containsKey(a)) && a != "phone" } +
                            // F259: the read areas the player added, in the same box: never in the subtitles' place, never dubbed
                            (0 until cfg.areas().length()).mapNotNull { i -> cfg.areas().optJSONObject(i)?.takeIf { it.optBoolean("enabled", true) }?.optString("id") }
                                .filter { app.vitranslator.phone.core.GameAreas.own(it) && !(inPlace && rects.containsKey(it)) }
                        for (a in boxAreas) {
                            val la = all.lastOrNull { it.areaId == a && it.translated.isNotBlank() } ?: continue
                            val on = shownAreas?.contains(a) ?: (System.currentTimeMillis() - la.timeMs < 15000)
                            if (!on) continue
                            val prev = infoSeen[a]
                            if (prev == null || prev.first != la.id) {
                                // (the same words read again are not new information)
                                if (prev == null || prev.second != la.translated) infoNewAt = t
                                infoSeen[a] = la.id to la.translated
                            }
                            infoLast[a] = t
                        }
                        val info = listOf(docWords).filter { it.isNotEmpty() } + boxAreas.mapNotNull { a ->
                            val seen = infoSeen[a] ?: return@mapNotNull null
                            val last = infoLast[a] ?: 0L
                            if (last == t || (t - last < 30000 && infoNewAt <= last)) seen.second.replace("🎮", "⌨") else null
                        }
                        if (info.isNotEmpty()) {
                            val words = info.joinToString("\n\n")
                            hintBox.text = words
                            // 0.6.5 (support #1018 #1058: "the mission card, half of it outside the phone"): never more than
                            // the lower half of the screen, the letters smaller until all of it fits
                            // (in the subtitles' part, above the state line when that part reaches the bottom)
                            val foot = if (splitDrawn == 1) 0 else diag.height + k.dp(4)
                            (hintBox.layoutParams as LinearLayout.LayoutParams).let { lp ->
                                if (lp.bottomMargin != k.dp(8) + foot) { lp.bottomMargin = k.dp(8) + foot; hintBox.layoutParams = lp }
                            }
                            val room = lower.height - k.dp(16) - foot
                            val most = minOf((root.height * 0.48f).toInt(), if (lower.height > 0) maxOf(k.dp(60), room) else Int.MAX_VALUE)
                            // (F320, support #2117: the subtitle at its largest and these still small: they grow with it)
                            val largest = maxOf(17f, SubStyle.size(h.act) * 0.6f)
                            if (most > 0 && (words != hintDrawn || most != hintMost || largest != hintSize)) {
                                hintDrawn = words
                                hintMost = most
                                hintSize = largest
                                val wide = (if (center.width > 0) center.width else root.width) - k.dp(40)
                                var sp = largest
                                while (sp > 10f) {
                                    hintBox.textSize = sp
                                    hintBox.measure(
                                        View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.AT_MOST),
                                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                                    )
                                    if (hintBox.measuredHeight <= most) break
                                    sp -= 1f
                                }
                                hintBox.maxWidth = wide
                                hintBox.maxHeight = most
                            }
                            hintBox.visibility = View.VISIBLE
                        } else {
                            hintBox.visibility = View.GONE
                        }
                        val xbox = Prefs(h.act).console == "xbox"
                        val waits = XboxSay.waits(xbox)
                        val msg: Triple<String, String, Boolean>? = if (waits) Triple(XboxSay.TITLE, XboxSay.WHY, false) else when (Live.state) {
                            Live.State.IDLE -> Triple("ترجمه هنوز شروع نشده", "دکمهٔ «شروع ترجمه» را بزنید. زیرنویس فارسی بازی همین‌جا، وسط صفحه، می‌آید.", true)
                            Live.State.STARTING -> Triple("در حال شروع ترجمه…", "چند لحظه صبر کنید.", false)
                            Live.State.CONNECTING -> if (xbox) Triple(XboxSay.CONNECTING, XboxSay.CHECK, false) else Triple(Ps5.say("در حال وصل شدن به PS5…"), Ps5.say("PS5 روشن باشد و گوشی و PS5 به یک مودم وصل باشند. ممکن است تا یک دقیقه طول بکشد."), false)
                            Live.State.READING -> if (history.isEmpty()) Triple(
                                "وصل شد ✓",
                                "بازی را روی تلویزیون ادامه دهید. هر وقت شخصیت‌ها حرف بزنند، زیرنویس فارسی همین‌جا می‌آید. زیرنویس (Subtitles) بازی باید روشن باشد.",
                                false,
                            ) else null
                            Live.State.ENDED -> Triple("ترجمه متوقف شد", Live.detail?.let { Setup.explain(it) } ?: "برای ادامه، «شروع ترجمه» را بزنید.", true)
                            Live.State.FAILED -> Triple("وصل نشد", (if (tvShowing) Ps5.say("تلویزیون وصل است؛ ولی گوشی به PS5 وصل نشد.\n") else "") + Setup.explain(Live.detail), true)
                        }
                        if (msg != null) {
                            noticeTitle.text = msg.first
                            noticeTitle.setTextColor(if (Live.state == Live.State.FAILED) Color.rgb(255, 130, 130) else Color.WHITE)
                            noticeText.text = msg.second
                            noticeStart.visibility = if (msg.third) View.VISIBLE else View.GONE
                            noticeFix.visibility = if (Live.state == Live.State.FAILED || (Live.state == Live.State.ENDED && Live.detail != null)) View.VISIBLE else View.GONE
                            notice.visibility = View.VISIBLE
                            center.visibility = View.INVISIBLE
                            // the same words are not repeated tiny at the bottom
                            diag.visibility = if (Live.state == Live.State.READING) View.VISIBLE else View.GONE
                        } else {
                            notice.visibility = View.GONE
                            center.visibility = View.VISIBLE
                            // (put away with the buttons, but for what the player has to do)
                            val quiet = Live.state == Live.State.READING && !(app.vitranslator.phone.run.Dub.on && app.vitranslator.phone.run.Dub.noNames)
                            diag.visibility = if (bare && quiet) View.GONE else View.VISIBLE
                        }
                        // the game's map up: its translation on the whole screen (kept 1.5 s over a frame it was missed in);
                        // the subtitles come back with the game
                        if (ovAsked && pageNow != null) {
                            pageSeenAt = t
                            if (pageNow != pageDrawn) {
                                pageDrawn = pageNow
                                pageCol.removeAllViews()
                                val sz = SubStyle.size(h.act)
                                val fc = SubStyle.face(h.act)
                                for ((text, kind) in pageNow) {
                                    if (kind == 5) {
                                        pageCol.addView(View(h.act).apply { setBackgroundColor(Color.argb(60, 255, 255, 255)) }, LinearLayout.LayoutParams(-1, k.dp(1)).apply { topMargin = k.dp(14); bottomMargin = k.dp(14) })
                                        continue
                                    }
                                    pageCol.addView(TextView(h.act).apply {
                                        this.text = text
                                        typeface = fc
                                        textDirection = View.TEXT_DIRECTION_RTL
                                        gravity = Gravity.RIGHT
                                        setLineSpacing(0f, 1.25f)
                                        when (kind) {
                                            0 -> { textSize = sz * 0.55f; setTextColor(Color.rgb(255, 200, 120)) }
                                            1 -> { textSize = sz * 0.85f; setTextColor(Color.WHITE); setTypeface(fc, android.graphics.Typeface.BOLD) }
                                            2 -> { textSize = sz * 0.7f; setTextColor(Color.argb(235, 255, 255, 255)) }
                                            3 -> { textSize = sz * 0.7f; setTextColor(Color.WHITE); setTypeface(fc, android.graphics.Typeface.BOLD) }
                                            else -> { textSize = sz * 0.6f; setTextColor(Color.argb(220, 255, 255, 255)) }
                                        }
                                        setPadding(0, k.dp(4), 0, k.dp(4))
                                    }, LinearLayout.LayoutParams(-1, -2))
                                }
                            }
                        }
                        val pageUp = pageDrawn != null && t - pageSeenAt < 1500
                        if (pageUp) {
                            pagePanel.visibility = View.VISIBLE
                            notice.visibility = View.GONE
                            center.visibility = View.INVISIBLE
                        } else if (pagePanel.visibility != View.GONE) {
                            pagePanel.visibility = View.GONE
                            pageDrawn = null
                        }
                        diag.text = if (waits) XboxSay.TITLE else when (Live.state) {
                            Live.State.IDLE -> "ترجمه روشن نیست"
                            Live.State.STARTING -> "در حال شروع…"
                            Live.State.CONNECTING -> if (xbox) XboxSay.CONNECTING else Ps5.say("در حال وصل شدن به PS5…")
                            Live.State.READING -> if (app.vitranslator.phone.run.Dub.on && app.vitranslator.phone.run.Dub.noNames)
                                "دوبله صدا ندارد: در تنظیمات زیرنویس بازی «Speaker Names» را روشن کنید"
                            else "وصل است · در حال خواندن" +
                                if (app.vitranslator.phone.run.Dub.on) " · دوبله: ${app.vitranslator.phone.run.Dub.played} صدا پخش شد، ${app.vitranslator.phone.run.Dub.named} جمله با نام گوینده" else ""
                            Live.State.ENDED -> "متوقف شد" + (Live.detail?.let { ": " + Setup.explain(it) } ?: "")
                            Live.State.FAILED -> Setup.explain(Live.detail)
                        }
                        diag.setTextColor(if (Live.state == Live.State.FAILED) Color.argb(200, 255, 120, 120) else Color.argb(80, 255, 255, 255))
                    }
                }
                main.postDelayed(this, 250)
            }
        }
        d.setOnDismissListener {
            open = false
            Orient.release(h.act)
        }
        d.show()
        main.post(poll)
    }

    /** The picture full screen, sideways (the desktop's full-screen preview). */
    private fun fullScreen() {
        val d = Dialog(h.act, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val big = PreviewView(k, cfg).apply {
            picture = preview.picture
            shown = preview.shown
            rtl = preview.rtl
        }
        val keep = App.reader?.preview
        App.reader?.preview = { b -> h.ui { big.picture = b; picture(b) } }
        // owner 2026-11-22: a button to close the preview (a tap anywhere still closes it too)
        val close = TextView(h.act).apply {
            text = "✕"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = k.round(Color.argb(150, 0, 0, 0), 999)
            setOnClickListener { d.dismiss() }
        }
        d.setContentView(FrameLayout(h.act).apply {
            setBackgroundColor(Color.BLACK)
            addView(big, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            addView(close, FrameLayout.LayoutParams(k.dp(48), k.dp(48), Gravity.TOP or Gravity.RIGHT).apply { setMargins(k.dp(12), k.dp(12), k.dp(12), k.dp(12)) })
            setOnClickListener { d.dismiss() }
            // (clear of a camera in the screen, by its own size)
            val box = this
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> clearOfCamera(box, close, 0f, 0f, k.dp(4)) }
            setOnApplyWindowInsetsListener { v, ins ->
                v.post { clearOfCamera(box, close, 0f, 0f, k.dp(4)) }
                ins
            }
        })
        Orient.held++
        h.act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        d.setOnDismissListener {
            Orient.release(h.act)
            App.reader?.preview = keep
        }
        d.show()
    }
}
