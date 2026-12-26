package app.vitranslator.phone.run

import android.content.Context
import android.util.Log
import app.vitranslator.phone.core.Line
import org.json.JSONArray
import java.io.File

/**
 * 0.6.71 (F254, owner 2026-12-26: «کجا بودم؟»): the last lines of dialogue this player has seen in each game, kept on the phone
 * only (English, Persian, when), so that days later what was going on can be told from them, and the English words looked up.
 */
object Story {
    private const val TAG = "Story"
    private const val MAX = 400
    private const val SAVE_MS = 30_000L

    class Seen(val en: String, val fa: String, val at: Long)

    private val lock = Any()
    private val games = HashMap<String, ArrayList<Seen>>()
    private var lastId = -1L
    private var savedAt = 0L
    private val dirty = HashSet<String>()

    private fun file(ctx: Context, game: String) = File(File(ctx.filesDir, "story").apply { mkdirs() }, game.filter { it.isLetterOrDigit() }.ifEmpty { "other" } + ".json")

    private fun load(ctx: Context, game: String): ArrayList<Seen> = games.getOrPut(game) {
        val l = ArrayList<Seen>()
        try {
            val f = file(ctx, game)
            if (f.exists()) {
                val a = JSONArray(f.readText())
                for (i in 0 until a.length()) a.optJSONArray(i)?.let { l.add(Seen(it.optString(0), it.optString(1), it.optLong(2))) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "load", e)
        }
        l
    }

    /** the newest lines of the core (the same ones come again and again): the dialogue not kept yet */
    fun add(ctx: Context, game: String, lines: List<Line>) {
        val new = lines.filter { it.id > lastId && it.dialogue && it.original.isNotBlank() && it.translated.isNotBlank() }
        lastId = maxOf(lastId, lines.lastOrNull()?.id ?: -1L)
        if (new.isEmpty()) return
        synchronized(lock) {
            val l = load(ctx, game)
            for (x in new) put(l, Seen(x.original.trim(), x.translated.replace("🎮", "").trim(), System.currentTimeMillis()))
            dirty.add(game)
        }
        if (System.currentTimeMillis() - savedAt > SAVE_MS) save(ctx)
    }

    /** One line kept once: read again a moment later (a word more, its name late), the fuller one stays. */
    internal fun put(l: ArrayList<Seen>, x: Seen) {
        for (i in l.indices.reversed().take(4)) {
            if (x.at - l[i].at > 60_000L || !SaidOnce.same(l[i].en, l[i].fa, x.en, x.fa)) continue
            if (x.en.length > l[i].en.length) l[i] = x
            return
        }
        l.add(x)
        while (l.size > MAX) l.removeAt(0)
    }

    fun save(ctx: Context) {
        savedAt = System.currentTimeMillis()
        synchronized(lock) {
            for (g in dirty) try {
                val a = JSONArray()
                for (x in load(ctx, g)) a.put(JSONArray().put(x.en).put(x.fa).put(x.at))
                val part = File(file(ctx, g).path + ".part")
                part.writeText(a.toString())
                part.renameTo(file(ctx, g))
            } catch (e: Exception) {
                Log.w(TAG, "save", e)
            }
            dirty.clear()
        }
    }

    /** the last [n] lines seen in [game], the newest last */
    fun last(ctx: Context, game: String, n: Int): List<Seen> = synchronized(lock) { load(ctx, game).takeLast(n) }

    /** (tests) */
    internal fun forget() = synchronized(lock) { games.clear(); dirty.clear(); lastId = -1L; savedAt = 0L }
}
