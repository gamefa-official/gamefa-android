package app.vitranslator.phone.ui

import android.view.View
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

/**
 * F310 (support #2024, #2025: "no subtitle comes"): the player had moved the place the subtitles are read from (a copy of the game's profile),
 * and that copy read the middle of the picture from then on. When their own place leaves out half of where this game writes its subtitles,
 * the play page says so and gives the game's own place back with one touch; their copy stays among the profiles.
 */
internal object OwnPlace {
    private fun subtitles(a: JSONArray): JSONObject? = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optString("id") == "subtitles" }

    /** how much of the line from..from+size the other one holds, 0..1 */
    private fun held(from: Double, size: Double, other: Double, otherSize: Double): Double =
        if (size <= 0) 1.0 else ((minOf(from + size, other + otherSize) - maxOf(from, other)) / size).coerceIn(0.0, 1.0)

    /** [mine] misses half of the height, or of the width, the [game]'s own subtitles are in (or they are not read at all) */
    fun lost(mine: JSONArray, game: JSONArray): Boolean {
        val g = subtitles(game) ?: return false
        val m = subtitles(mine) ?: return true
        if (!m.optBoolean("enabled", true)) return true
        return held(g.optDouble("y"), g.optDouble("h"), m.optDouble("y"), m.optDouble("h")) < 0.5 ||
            held(g.optDouble("x"), g.optDouble("w"), m.optDouble("x"), m.optDouble("w")) < 0.5
    }

    private fun own(cfg: Cfg): JSONObject? = cfg.builtins().firstOrNull { it.optString("game").ifEmpty { it.optString("id") } == cfg.profileGame() }

    fun lost(cfg: Cfg): Boolean = !cfg.locked() && own(cfg)?.optJSONArray("areas")?.let { lost(cfg.areas(), it) } == true

    private fun meant(h: Host) = "place_meant_" + h.cfg.str("profile")

    /** the copy the notice is for; "" when there is nothing to tell, or the player said it is meant so */
    fun told(h: Host): String =
        if (lost(h.cfg) && !h.act.getSharedPreferences("gamefa", 0).getBoolean(meant(h), false)) h.cfg.str("profile") else ""

    fun note(h: Host, changed: () -> Unit): View? {
        if (told(h).isEmpty()) return null
        val cfg = h.cfg
        val k = h.k
        return k.card(
            12,
            k.text("جای خواندن زیرنویس عوض شده", k.base, k.text, k.bold),
            k.muted("در نسخهٔ خودتان از تنظیمات این بازی، برنامه جایی غیر از جای معمول زیرنویس را می‌خواند؛ برای همین شاید هیچ جمله‌ای نیاید.", small = true).apply { setPadding(0, k.dp(4), 0, k.dp(8)) },
            k.button("برگشت به جای پیشنهادی", primary = true) {
                own(cfg)?.let { cfg.useProfile(it.optString("id")) }
                changed()
            },
            k.button("همین‌طور خوب است", primary = false) {
                h.act.getSharedPreferences("gamefa", 0).edit().putBoolean(meant(h), true).apply()
                changed()
            }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } },
        ).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) } }
    }
}
