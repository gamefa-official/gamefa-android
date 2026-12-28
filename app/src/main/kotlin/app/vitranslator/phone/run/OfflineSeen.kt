package app.vitranslator.phone.run

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.4.81 (owner 2026-11-24: "use the games of those who play offline to make our offline pack bigger"): an English line
 * in none of the packs on the phone, seen offline with no internet, is kept here (only the English, nothing about the
 * player) and sent to gtr's /offline-seen when the internet is back. gtr never pays for them: it keeps them for a
 * translation the owner starts later, and then they come to every phone with the pack.
 */
object OfflineSeen {
    private const val TAG = "OfflineSeen"
    /** at most this many kept on the phone (the oldest go first) */
    private const val MAX = 5000
    /** sent this many at a time (gtr takes 500) */
    private const val BATCH = 500
    private val kept = LinkedHashSet<String>()
    private var loaded = false
    private val lock = Any()

    private fun file(ctx: Context) = File(ctx.filesDir, "offline-seen.json")

    private fun loadLocked(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = file(ctx)
            if (f.exists()) {
                val a = JSONArray(f.readText())
                for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotBlank() }?.let { kept.add(it) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "load", e)
        }
    }

    private fun saveLocked(ctx: Context) {
        try {
            val part = File(file(ctx).path + ".part")
            part.writeText(JSONArray(kept.toList()).toString())
            part.renameTo(file(ctx))
        } catch (e: Exception) {
            Log.w(TAG, "save", e)
        }
    }

    /** 0.6.80 (owner 2026-12-27: "the lines players send kept too, our pack more complete day by day"): another game's line, with its game */
    fun mark(game: String, line: String) = if (game == "gta6") line else "$game\t$line"

    /** the first [n] lines that are all of one game: (game, them as they are kept) */
    fun batch(kept: Collection<String>, n: Int): Pair<String, List<String>> {
        fun game(s: String) = if ('\t' in s) s.substringBefore('\t') else "gta6"
        val g = kept.firstOrNull()?.let { game(it) } ?: return "gta6" to emptyList()
        return g to kept.asSequence().filter { game(it) == g }.take(n).toList()
    }

    /** lines the phone could not translate with no internet */
    fun add(ctx: Context, game: String, texts: List<String>) {
        if (game == Offline.OTHER) return
        val t = texts.map { it.trim().replace('\t', ' ') }.filter { it.length in 2..400 }.map { mark(game, it) }
        if (t.isEmpty()) return
        synchronized(lock) {
            loadLocked(ctx)
            var changed = false
            for (s in t) if (kept.add(s)) changed = true
            while (kept.size > MAX) kept.remove(kept.first())
            if (changed) saveLocked(ctx)
        }
    }

    /** is there something to send? */
    val waiting: Boolean get() = synchronized(lock) { !loaded || kept.isNotEmpty() }

    /** sends what is kept (on a background thread); what gtr took is dropped here */
    fun flush(ctx: Context) {
        val token = app.vitranslator.phone.ui.Gamefa.token(ctx)
        if (token.isEmpty() || !busy.compareAndSet(false, true)) return
        try {
            send(ctx, token)
        } finally {
            busy.set(false)
        }
    }

    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun send(ctx: Context, token: String) {
        while (true) {
            val (game, batch) = synchronized(lock) {
                loadLocked(ctx)
                batch(kept, BATCH)
            }
            if (batch.isEmpty()) return
            val code = try {
                val c = URL(app.vitranslator.phone.Gtr.url + "/offline-seen").openConnection() as HttpURLConnection
                try {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.connectTimeout = 8000
                    c.readTimeout = 30000
                    c.setRequestProperty("Content-Type", "application/json")
                    val body = JSONObject().put("key", token).put("p", "android").put("game", game).put("lines", JSONArray(batch.map { it.substringAfter('\t') }))
                    c.outputStream.use { it.write(body.toString().toByteArray()) }
                    c.responseCode
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                0
            }
            if (code != 200) return
            synchronized(lock) {
                kept.removeAll(batch.toSet())
                saveLocked(ctx)
            }
        }
    }
}
