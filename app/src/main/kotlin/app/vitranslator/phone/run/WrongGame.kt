package app.vitranslator.phone.run

import org.json.JSONObject

/**
 * gamefa 0.6.52 (owner 2026-12-24: "a player who has the wrong game chosen gets a wrong translation"): the server hears from the
 * player's own lines which game it really is and says so beside the translation (`wrong_game`: game, name, asked, text). Kept
 * while it goes on, gone with the first answer without it; «بازی شما» shows it with the button that puts it right.
 */
object WrongGame {
    /** [game]: the one played, [asked]: the one chosen */
    data class Seen(val game: String, val name: String, val asked: String, val text: String)

    @Volatile var now: Seen? = null
        private set
    private val closed = java.util.Collections.synchronizedSet(HashSet<String>())
    private val told = java.util.Collections.synchronizedSet(HashSet<String>())

    /** What an answer said. The words for a notification the first time for this pair of games, else null. */
    fun heard(o: JSONObject?): String? {
        val game = o?.optString("game").orEmpty()
        val asked = o?.optString("asked").orEmpty()
        if (o == null || game.isEmpty() || asked.isEmpty() || game == asked) {
            now = null
            return null
        }
        val s = Seen(game, o.optString("name").ifEmpty { game }, asked, o.optString("text"))
        now = s
        return if (told.add("$asked>$game")) s.text + " برای درست شدن ترجمه و دوبله، برنامه را باز کنید و در «بازی شما» همان بازی را انتخاب کنید." else null
    }

    /** what «بازی شما» shows while [chosen] is chosen: nothing when it was put right or closed */
    fun shown(chosen: String): Seen? = now?.takeIf { it.asked == chosen && "${it.asked}>${it.game}" !in closed }

    fun close(s: Seen) {
        closed.add("${s.asked}>${s.game}")
    }
}
