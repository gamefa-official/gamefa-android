package app.vitranslator.phone.run

/**
 * F299 (#1918, #1934, #1938, The Last of Us Part II): this game writes the speaker's name on the first line of a turn and leaves it out on
 * the ones after it ("Ellie: Exactly." / "These guys were just ..."). A line without a name went to the server as nobody's, and what the
 * script does not have (the talks on the way, the songs) was said in the steady man's voice. Here it is given to whoever spoke last, a few
 * seconds before. Only the games of [GAMES], where the players' reports show it is so.
 */
class WhoSaid {
    private var name = ""
    private var at = 0L

    /** [en] with its speaker's name in front, when the line has none and somebody has just been speaking */
    fun named(game: String, en: String, now: Long): String {
        if (game !in GAMES) return en
        val m = NAME.find(en)
        if (m != null) {
            name = m.groupValues[1]
            at = now
            return en
        }
        if (name.isEmpty() || now - at > NEAR || now < at - NEAR || en.count { it.isLetter() } < 2) return en
        at = maxOf(at, now)
        return "$name: ${en.replace(ARROW, "")}"
    }

    companion object {
        val GAMES = setOf("tlou2")
        const val NEAR = 12_000L
        /** "Ellie: ...", with up to six signs of noise in front ("a Dina: ...", "> Dina: ...") */
        private val NAME = Regex("^(?:[^A-Z:]{0,6})([A-Z][A-Za-z.'\\-]{1,14}(?: [A-Z][A-Za-z.'\\-]{1,14}){0,2}):\\s")
        /** (the game's arrow to a speaker out of the picture) */
        private val ARROW = Regex("^[<>«»‹›\\s]+")
    }
}
