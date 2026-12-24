package app.vitranslator.phone.ui

import android.widget.TextView
import app.vitranslator.phone.run.Offline

/** The game being played, chosen in «بازی» and (0.6.53, owner 2026-12-24) in «منبع ترجمه» too: one choice for the whole app. */
internal object GamePick {
    const val NOTE = "همان بازی‌ای را انتخاب کنید که الان بازی می‌کنید؛ اگر بازی اشتباه انتخاب شود، ترجمه و دوبله اشتباه می‌آید."

    fun list(cfg: Cfg): List<Pair<String, String>> = cfg.builtins().filter { it.optString("game") in GAMES }.map { it.optString("game") to it.optString("name") }

    fun now(cfg: Cfg): String = cfg.activeProfile()?.optString("game")?.ifEmpty { "gta6" } ?: "gta6"

    /** the drop-down with the game in use on it */
    fun select(h: Host, changed: () -> Unit): TextView {
        val k = h.k
        val list = list(h.cfg)
        val now = now(h.cfg)
        return k.select(list, now, "بازی شما", note = NOTE, unit = "بازی") { if (choose(h, it)) changed() }.apply {
            typeface = k.bold
            textSize = k.base + 1f
            minHeight = k.dp(54)
            background = k.round(k.panel2, 11, Kit.BRAND, 2)
            contentDescription = "بازی شما: " + (list.firstOrNull { it.first == now }?.second ?: "")
        }
    }

    /** A game's own copy (a changed profile) is used again when the player comes back to that game. */
    fun choose(h: Host, id: String): Boolean {
        val prefs = h.act.getSharedPreferences("gamefa", 0)
        h.cfg.activeProfile()?.let { prefs.edit().putString("prof_" + it.optString("game").ifEmpty { "gta6" }, it.optString("id")).apply() }
        val last = prefs.getString("prof_$id", null)
        val own = h.cfg.profiles().any { it.optString("id") == last && it.optString("game") == id }
        val first = h.cfg.builtins().firstOrNull { it.optString("game") == id }?.optString("id") ?: return false
        h.cfg.useProfile(if (own) last!! else first)
        Offline.useGame(h.act, id)
        return true
    }
}
