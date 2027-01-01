package app.vitranslator.phone.ui

import android.content.SharedPreferences
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.R
import app.vitranslator.phone.run.Offline

/** The game being played, chosen in «بازی» and (0.6.53, owner 2026-12-24) in «منبع ترجمه» too: one choice for the whole app. */
internal object GamePick {
    const val NOTE = "همان بازی‌ای را انتخاب کنید که الان بازی می‌کنید؛ اگر بازی اشتباه انتخاب شود، ترجمه و دوبله اشتباه می‌آید."

    const val OTHER_NAME = "بازی‌های دیگر"
    const val OTHER_NOTE = "بازی شما در فهرست نیست؟ خود گوشی زیرنویسش را ترجمه می‌کند."

    /** gamefa's own games. F248 (owner 2026-12-26): «بازی‌های دیگر» is not one of them, it stands by itself under the list ([view]) */
    fun list(cfg: Cfg): List<Pair<String, String>> =
        cfg.builtins().filter { it.optString("game") in GAMES && it.optString("game") != Offline.OTHER }.map { it.optString("game") to it.optString("name") }

    fun name(cfg: Cfg, game: String): String = if (game == Offline.OTHER) OTHER_NAME else list(cfg).firstOrNull { it.first == game }?.second ?: cfg.gameName(game)

    /** 0.6.88 (130 games in the list): the games played last, newest first, kept as they are chosen; before that, the ones that were left
     *  once (each keeps the profile it was left with) */
    private const val LAST = "games_last"

    fun last(prefs: SharedPreferences): List<String> = prefs.getString(LAST, null)?.split(",")?.filter { it.isNotEmpty() }
        ?: prefs.all.keys.filter { it.startsWith("prof_") }.map { it.removePrefix("prof_") }.sorted().take(5)

    /** the list with the games played last at its head; as it was for who has played one game only */
    fun lastFirst(list: List<Pair<String, String>>, last: List<String>): List<Pair<String, String>> {
        val top = last.mapNotNull { id -> list.firstOrNull { it.first == id } }.distinct().take(5)
        if (top.size < 2) return list
        return listOf((Kit.GROUP + "last") to "آخرین بازی‌های شما") + top + listOf((Kit.GROUP + "all") to "همهٔ بازی‌ها") + list.filter { it !in top }
    }

    /** the list as it opens: the game in use and the ones played last first */
    fun menu(cfg: Cfg, ctx: android.content.Context): List<Pair<String, String>> =
        lastFirst(list(cfg), listOf(now(cfg)) + last(ctx.getSharedPreferences("gamefa", 0)))

    fun now(cfg: Cfg): String = cfg.activeProfile()?.optString("game")?.ifEmpty { "gta6" } ?: "gta6"

    /** the drop-down with the games, [hint] under it, and «بازی‌های دیگر» by itself at the end */
    fun view(h: Host, hint: String = "", other: Boolean = Offline.OTHER in GAMES, changed: () -> Unit): View {
        val k = h.k
        val box = k.column(select(h, changed))
        if (hint.isNotEmpty()) box.addView(k.muted(hint, small = true).apply { setPadding(0, k.dp(6), 0, 0) })
        if (other) box.addView(other(h, changed), LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) })
        return box
    }

    private fun other(h: Host, changed: () -> Unit): View {
        val k = h.k
        val on = now(h.cfg) == Offline.OTHER
        return k.row(
            k.icon(R.drawable.ic_check, if (on) Color.WHITE else Color.TRANSPARENT, 18).apply {
                background = if (on) k.brand(999) else k.round(Color.TRANSPARENT, 999, k.muted, 1.5)
                setPadding(k.dp(3), k.dp(3), k.dp(3), k.dp(3))
                layoutParams = LinearLayout.LayoutParams(k.dp(22), k.dp(22))
            },
            k.grow(k.column(k.line(OTHER_NAME, k.base + 0.5f, k.text, k.bold), k.muted(OTHER_NOTE, small = true))),
            gap = 12,
        ).apply {
            background = if (on) k.round(k.accentSoft, 11, Kit.BRAND, 2) else k.round(k.panel2, 11, k.line)
            setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
            minimumHeight = k.dp(54)
            isSelected = on
            setOnClickListener { if (!on && choose(h, Offline.OTHER)) changed() }
        }
    }

    /** the drop-down with the game in use on it */
    private fun select(h: Host, changed: () -> Unit): TextView {
        val k = h.k
        val list = list(h.cfg)
        val now = now(h.cfg)
        return k.select(menu(h.cfg, h.act), now, "بازی شما", note = NOTE, unit = "بازی", oneLine = true) { if (choose(h, it)) changed() }.apply {
            typeface = k.bold
            textSize = k.base + 1f
            minHeight = k.dp(54)
            // (one of the two is the choice: the list, or «بازی‌های دیگر» under it)
            val inList = list.any { it.first == now }
            if (!inList) text = "انتخاب از فهرست بازی‌ها"
            background = if (inList) k.round(k.panel2, 11, Kit.BRAND, 2) else k.round(k.panel2, 11, k.line)
            contentDescription = "بازی شما: " + name(h.cfg, now)
        }
    }

    /** A game's own copy (a changed profile) is used again when the player comes back to that game. */
    fun choose(h: Host, id: String): Boolean {
        val prefs = h.act.getSharedPreferences("gamefa", 0)
        val before = last(prefs)
        h.cfg.activeProfile()?.let { prefs.edit().putString("prof_" + it.optString("game").ifEmpty { "gta6" }, it.optString("id")).apply() }
        val now = now(h.cfg)
        val last = prefs.getString("prof_$id", null)
        val own = h.cfg.profiles().any { it.optString("id") == last && it.optString("game") == id }
        val first = h.cfg.builtins().firstOrNull { it.optString("game") == id }?.optString("id") ?: return false
        h.cfg.useProfile(if (own) last!! else first)
        prefs.edit().putString(LAST, (listOf(id, now) + before).distinct().take(6).joinToString(",")).apply()
        Offline.useGame(h.act, id)
        return true
    }
}
