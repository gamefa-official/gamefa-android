package app.vitranslator.phone.run

import android.content.Context
import app.vitranslator.phone.core.GameAreas

/**
 * gamefa 0.6.44 (owner 2026-12-23: "a player asks for the voices of the people of the street and of everything in GTA; the
 * default is good as it is, but whoever wants it can turn it on"): what the dub says besides the story's characters, each
 * under its own switch, all off until the player turns them on. gtr 0.63.0 makes such a voice only when asked with "all".
 * The story comes first: these wait for it, and never hold it up.
 */
object DubMore {
    /** a character of the story (or another game's line): always; the others only when chosen */
    const val STORY = 0
    /** "Locals:", "Tourist:", "Driver:", "Vagrant:" */
    const val STREET = 1
    /** a subtitle of GTA VI without its speaker's name */
    const val PLAIN = 2
    /** the phone's messages, the mission's goal, the tips */
    const val TEXTS = 3

    val KEYS = mapOf(STREET to "dub_street", PLAIN to "dub_plain", TEXTS to "dub_texts")

    /** the areas read out with TEXTS (not the message notices: they are the phone's messages again) */
    val TEXT_AREAS = setOf("phone", "instructions", "mission_card", "help")

    fun on(ctx: Context, kind: Int): Boolean = kind == STORY || ctx.getSharedPreferences("gamefa", 0).getBoolean(KEYS[kind], false)

    fun set(ctx: Context, kind: Int, on: Boolean) = ctx.getSharedPreferences("gamefa", 0).edit().putBoolean(KEYS[kind], on).apply()

    /** 0.6.84: how fast the player likes the voice; what it does to catch up comes on top of it (at most 1.7 in all, Dub.wanted) */
    val SPEEDS = listOf("0.9" to "آرام", "1.0" to "عادی", "1.15" to "تند", "1.3" to "تندتر")

    fun speedKey(ctx: Context): String = ctx.getSharedPreferences("gamefa", 0).getString("dub_speed", null)?.takeIf { v -> SPEEDS.any { it.first == v } } ?: "1.0"

    fun speed(ctx: Context): Float = speedKey(ctx).toFloat()

    fun setSpeed(ctx: Context, key: String) = ctx.getSharedPreferences("gamefa", 0).edit().putString("dub_speed", key).apply()

    fun any(ctx: Context): Boolean = KEYS.keys.any { on(ctx, it) }

    /** What a line is, or null: never said (a card, a notice; a language tag alone is not a name). */
    fun kind(area: String, en: String, game: String): Int? = when {
        // (F265: Red Dead 2's goal is read too, and its menu has no such switch)
        area in TEXT_AREAS -> if (game == "gta6") TEXTS else null
        area in GameAreas.INFO || area in GameAreas.GAME -> null
        street(en) -> STREET
        game == "gta6" && (!Dub.named(en) || Dub.languageTag(en)) -> PLAIN
        else -> STORY
    }

    /**
     * May a line of [kind] join the queue ([waiting]: the kinds already in it)? The story's always; the others not while a
     * line of the story waits, and the game's texts only when nothing does.
     */
    fun joins(kind: Int, waiting: List<Int>): Boolean = when (kind) {
        STORY -> true
        TEXTS -> waiting.isEmpty()
        else -> STORY !in waiting && waiting.size < 2
    }

    /** how long after its line a voice is still said, ms */
    fun late(kind: Int): Long = when (kind) {
        STORY -> 15_000L
        TEXTS -> 20_000L
        else -> 8_000L
    }

    /**
     * F226 (support #1547: "when the characters talk one after the other the dub is left behind and some lines are missed";
     * 55 of 609 left out): far behind, the oldest line waiting is not said; but only when it is really late, not because two
     * more came while a long one was playing. The voices go faster meanwhile (Dub.wanted). [waiting]: the lines in the
     * queue, this one too; [behind]: ms since its subtitle.
     */
    fun leaveOut(waiting: Int, behind: Long, kind: Int): Boolean = behind > late(kind) || (waiting > 2 && behind > 6_000L) || waiting > 6

    /** a goal or a tip is on the screen for minutes: read once in this long, ms */
    const val AGAIN_TEXTS = 15 * 60_000L

    private val PEOPLE = listOf("LOCAL", "LOCALS", "TOURIST", "TOURISTS", "VAGRANT", "VAGRANTS")
    /** (the whole name: "Taxi Driver" and the like are people of the missions) */
    private val ALONE = listOf("DRIVER", "DRIVERS")
    private val IN_LANGUAGE = Regex("\\s+[Ii][Nn]\\s+\\S+$")
    private val BRACKETS = Regex("[(\\[][^)\\]]*[)\\]]")

    /** A line said by the people of the street, their name read a letter or two off too ("Loca:", "Tourtsts:"): gtr's no_dub. */
    fun street(en: String): Boolean {
        val c = Regex(":\\s").find(en.take(48))?.range?.first ?: return false
        val ws = en.substring(0, c).replace(BRACKETS, " ").trim().replace(IN_LANGUAGE, "").split(Regex("\\s+")).filter { it.isNotEmpty() }
        return ws.any { oneOf(it, PEOPLE) } || (ws.size == 1 && oneOf(ws[0], ALONE))
    }

    private fun oneOf(word: String, names: List<String>): Boolean {
        val w = word.uppercase(java.util.Locale.US).replace('0', 'O').replace('1', 'L').filter { it in 'A'..'Z' }
        if (w.length < 4 || w in setOf("RIVER", "RIVERS", "DIVER", "DIVERS")) return false
        return names.any { kotlin.math.abs(w.length - it.length) <= 2 && off(w, it) <= (if (it.length >= 7 && w.length >= 6) 2 else 1) }
    }

    private fun off(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(row[j] + 1, cur[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = cur
        }
        return row[b.length]
    }
}
