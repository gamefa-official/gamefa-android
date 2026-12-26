package app.vitranslator.phone.run

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 0.6.71 (F254, owner 2026-12-26: "a book of English words too"): the words the player kept from the games' lines, on the phone
 * only: the word, its meaning, the line it was in, and how often it was known in the practice.
 */
object Words {
    private const val TAG = "Words"
    const val MAX = 1000

    data class Word(val w: String, val base: String, val kind: String, val fa: String, val en: String, val tr: String, val known: Int = 0)

    private val lock = Any()
    private var kept: ArrayList<Word>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "words.json")

    private fun load(ctx: Context): ArrayList<Word> = kept ?: ArrayList<Word>().also { l ->
        try {
            if (file(ctx).exists()) {
                val a = JSONArray(file(ctx).readText())
                for (i in 0 until a.length()) a.optJSONObject(i)?.let {
                    l.add(Word(it.optString("w"), it.optString("base"), it.optString("kind"), it.optString("fa"), it.optString("en"), it.optString("tr"), it.optInt("known")))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "load", e)
        }
        kept = l
    }

    private fun save(ctx: Context) {
        try {
            val a = JSONArray()
            for (x in load(ctx)) a.put(JSONObject().put("w", x.w).put("base", x.base).put("kind", x.kind).put("fa", x.fa).put("en", x.en).put("tr", x.tr).put("known", x.known))
            val part = File(file(ctx).path + ".part")
            part.writeText(a.toString())
            part.renameTo(file(ctx))
        } catch (e: Exception) {
            Log.w(TAG, "save", e)
        }
    }

    /** newest first */
    fun all(ctx: Context): List<Word> = synchronized(lock) { load(ctx).reversed() }

    fun has(ctx: Context, base: String): Boolean = synchronized(lock) { load(ctx).any { it.base == base } }

    /** false: the book is full */
    fun add(ctx: Context, x: Word): Boolean = synchronized(lock) {
        val l = load(ctx)
        l.removeAll { it.base == x.base }
        if (l.size >= MAX) return false
        l.add(x)
        save(ctx)
        true
    }

    fun remove(ctx: Context, base: String) = synchronized(lock) {
        load(ctx).removeAll { it.base == base }
        save(ctx)
    }

    /** the practice's answer: known goes up, not known starts again */
    fun answered(ctx: Context, base: String, knew: Boolean) = synchronized(lock) {
        val l = load(ctx)
        val i = l.indexOfFirst { it.base == base }
        if (i >= 0) l[i] = l[i].copy(known = if (knew) l[i].known + 1 else 0)
        save(ctx)
    }

    /** the words of one practice: the least known first */
    fun practice(all: List<Word>, n: Int = 10): List<Word> = all.shuffled().sortedBy { it.known }.take(n)

    /** the places of the English words in a line, the speaker's name before ": " left out */
    fun places(en: String): List<IntRange> {
        val from = en.take(48).indexOf(": ").let { if (it >= 0) it + 2 else 0 }
        return WORD.findAll(en, from).map { it.range }.toList()
    }

    private val WORD = Regex("[A-Za-z]+(?:['’\\-][A-Za-z]+)*")

    /** (tests) */
    internal fun forget() = synchronized(lock) { kept = null }
}
