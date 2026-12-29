package app.vitranslator.phone.run

import android.content.Context
import app.vitranslator.phone.BuildConfig
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * F246 (owner 2026-12-26: "put the phone's own simple translation in, on for all the games, its tool complete, with the best
 * quality ... only to be shown to the players ... and say in full that it is not as good as the AI"):
 * a line that is in no pack on the phone and that gamefa's server cannot give now (no internet, the server down or slow, the
 * day's cap full) is translated by the phone itself. It is shown and kept nowhere: not in the phone's lines, not in the core's
 * memory ("rough" in the answer), not on the server, and it is given no voice; the next time gamefa's own translation comes.
 * Two models of Google's: a light one for every phone ([MlTranslate], ~30 MB) and a strong one ([Gemma], ~2.5 GB, 8 GB phones).
 */
object PhoneTr {
    /** how long the server is waited for before the phone's own translation is shown (its lines take 0.9 s, one in ten 1.4) */
    const val PATIENCE_MS = 2500L
    /** once it did not answer: for so long the phone translates at once, and the server is asked beside it */
    const val DOWN_MS = 20_000L
    private const val STRONG_MS = 5000L
    /** F255 (#1740 "30 to 40% of the lines, the quick ones missed"): a line that is said is gone in a second or two: for so long the
     *  strong model is waited for, then the light one's words go up */
    const val SAID_MS = 1300L
    const val FETCH_AGAIN_MS = 600_000L

    private fun sp(ctx: Context) = ctx.getSharedPreferences("gamefa", 0)

    /** F251 (owner 2026-12-26: "the 30 MB one on for everyone: no line may be left out when the AI does not answer or the internet
     *  is cut"): on unless the player switched it off */
    fun on(ctx: Context) = sp(ctx).getBoolean("phone_tr", true)
    fun setOn(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("phone_tr", on).apply()

    /** the player wants the strong model where it can be had */
    fun strong(ctx: Context) = sp(ctx).getBoolean("phone_tr_strong", false)
    fun setStrong(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("phone_tr_strong", on).apply().also { forget() }

    /**
     * Open exactly while the app itself is (owner 2026-12-26: "in the free hours they have all of the app; when it is over nothing
     * may be open, not even the phone's own translation": the subtitles are never free): the free hours or a subscription.
     */
    fun mine(ctx: Context): Boolean = Sub.allowed(ctx)

    fun lightReady() = MlTranslate.state("fa") == MlTranslate.State.READY
    fun strongReady(ctx: Context) = strong(ctx) && Gemma.here(ctx) && Gemma.cannot(ctx) == null

    @Volatile private var fetchedAt = 0L

    /** is it time to fetch the light model? (once, and again ten minutes after a try that brought nothing) */
    fun fetchNow(on: Boolean, mine: Boolean, here: Boolean, last: Long, now: Long) = on && mine && !here && (last == 0L || now - last >= FETCH_AGAIN_MS)

    /**
     * F251: the light model (~30 MB, once) comes by itself for whoever may use the app: when the subscription's answer is here,
     * when a game begins, and at a line the server could not give. Not on the main thread (Google's own store is asked).
     */
    fun prepare(ctx: Context) {
        if (BuildConfig.TV_APP) return
        val now = System.currentTimeMillis()
        if (!fetchNow(on(ctx), mine(ctx), false, fetchedAt, now) || lightReady()) return
        fetchedAt = now
        MlTranslate.startDownload("fa")
    }

    /** may the phone translate a line now? */
    fun ready(ctx: Context): Boolean = !BuildConfig.TV_APP && on(ctx) && mine(ctx) && (lightReady() || strongReady(ctx))

    // ---------------------------------------------------------------- when

    @Volatile private var downUntil = 0L
    fun serverFailed(now: Long = System.currentTimeMillis()) { downUntil = now + DOWN_MS }
    fun serverAnswered() { downUntil = 0 }
    fun patience(now: Long = System.currentTimeMillis()): Long = if (now < downUntil) 0L else PATIENCE_MS

    // ---------------------------------------------------------------- the translation

    private var names: Map<String, Map<String, String>>? = null
    private fun namesOf(ctx: Context, game: String): Map<String, String> = synchronized(this) {
        names ?: (try {
            val j = JSONObject(ctx.assets.open("phone-names.json").bufferedReader().use { it.readText() })
            j.keys().asSequence().associateWith { g -> j.getJSONObject(g).let { o -> o.keys().asSequence().associateWith { k -> o.getString(k) } } }
        } catch (e: Exception) {
            emptyMap()
        }).also { names = it }
    }[game] ?: emptyMap()

    /** The game's names in the line in Persian already, the longest first: the strong model keeps them as they are. */
    fun named(en: String, names: Map<String, String>): String = names.entries.filter { it.key.first().isUpperCase() }.sortedByDescending { it.key.length }
        .fold(en) { s, (a, b) -> if (a in s) Regex("(?<![\\w])" + Regex.escape(a) + "(?![\\w])").replace(s, Regex.escapeReplacement(b)) else s }

    /**
     * F255: may this line wait for the strong model? Not while it is still at the line before, nor on a phone where its lines take
     * longer than they stay up ([avg] ms; every tenth one tries it again, for a phone that was only busy).
     */
    fun strongNow(busy: Boolean, avg: Long, turn: Int) = !busy && (avg <= SAID_MS || turn % 10 == 0)
    private val turn = AtomicInteger()

    /**
     * [en] in Persian by the phone itself, or null when it has nothing fit to show. Blocking.
     * [quick]: the light model; [patient]: a page to read, or the settings' own try: the strong one has its time.
     */
    fun line(ctx: Context, en: String, game: String, quick: Boolean = false, patient: Boolean = false): String? {
        // (only marks, numbers or a scrap: nothing to translate)
        if (en.count { it.isLetter() } < 2) return null
        return shown.of(game, en) ?: make(ctx, en, game, quick, patient)?.let { shown.put(game, en, it) }
    }

    private fun make(ctx: Context, en: String, game: String, quick: Boolean, patient: Boolean): String? {
        val list = namesOf(ctx, game)
        val of = { w: String -> list[w] }
        // (what a button or an address stands for is put back by the core: "[1]")
        val kept = Regex("\\[\\d+]").findAll(en).map { it.value }.toList()
        fun whole(fa: String?) = fa?.takeIf { f -> kept.all { it in f } }
        // (no light one on the phone: there is nothing else to wait less for)
        val long = patient || !lightReady()
        if (!quick && strongReady(ctx) && (long || strongNow(Gemma.busy, Gemma.ms, turn.incrementAndGet()))) {
            val got = Gemma.translate(ctx, named(en, list), if (long) STRONG_MS else SAID_MS)?.let { whole(PhoneWords.answer(en, it, of)) }
            if (got != null) return got.also { note("strong") }
        }
        if (!lightReady()) return null
        val parts = PhoneWords.sentences(PhoneWords.plain(en))
        val fa = try {
            parts.map { MlTranslate.translate("fa", it).trim().ifEmpty { return null } }
        } catch (e: Exception) {
            problem = ((e.cause ?: e).message ?: e.javaClass.simpleName).take(160)
            return null
        }
        // (its full stop is lost now and then: the sentences would run into one another)
        val joined = fa.mapIndexed { i, s -> if (i < fa.size - 1 && s.last().let { it.isLetter() }) "$s." else s }.joinToString(" ")
        return whole(PhoneWords.shown(en, joined, of))?.also { note("light") }
    }

    // ---------------------------------------------------------------- what is up

    /**
     * F255 (#1740 "a line that stands still blinks"): what the phone made a moment ago, for the same line read again, a letter off
     * perhaps: the same words at once, and not another model's. In the memory only, for some minutes: gamefa's own translation is
     * still asked for first, and is never kept from coming.
     */
    class Shown(private val now: () -> Long = System::currentTimeMillis) {
        private class One(val game: String, val key: String, val words: List<String>, val fa: String, val at: Long, var seen: Long)
        private val last = ArrayDeque<One>()

        fun of(game: String, en: String): String? = synchronized(last) {
            val t = now()
            while (last.isNotEmpty() && t - last.first().at > KEEP_MS) last.removeFirst()
            val ws = words(en)
            val k = ws.joinToString("") + "?".repeat(en.count { it == '?' })
            // (a letter read otherwise: only of the line that is up now)
            val one = last.lastOrNull { it.game == game && it.key == k } ?: last.lastOrNull { it.game == game && t - it.seen < UP_MS && near(it.words, ws) && it.key.count { c -> c == '?' } == k.count { c -> c == '?' } }
            one?.let {
                it.seen = t
                it.fa
            }
        }

        /** what is up for [en] from now on: the first one made stays */
        fun put(game: String, en: String, fa: String): String = synchronized(last) {
            of(game, en) ?: fa.also {
                val ws = words(en)
                last.addLast(One(game, ws.joinToString("") + "?".repeat(en.count { it == '?' }), ws, fa, now(), now()))
                if (last.size > 60) last.removeFirst()
            }
        }

        fun clear() = synchronized(last) { last.clear() }

        companion object {
            const val KEEP_MS = 180_000L
            const val UP_MS = 6_000L

            /** a line's words, the letters one is read for another written one way ("lalways" is "I always", "rn" is "m") */
            fun words(en: String): List<String> = en.split(Regex("\\s+")).map { w ->
                val s = w.lowercase().filter { it.isLetterOrDigit() || it == '|' }
                if (s.any { it in '2'..'9' }) s else s.replace(Regex("[i1|j]"), "l").replace('0', 'o').replace("rn", "m").replace("vv", "w")
            }.filter { it.isNotEmpty() }

            /** the same words, one letter of a longer one read otherwise ("now" and "not", "he" and "she" are other words) */
            fun near(a: List<String>, b: List<String>): Boolean {
                if (a.size != b.size || a.size < 3) return false
                val other = a.indices.filter { a[it] != b[it] }
                return other.size == 1 && other[0].let { i -> a[i].length >= 5 && a[i].length == b[i].length && a[i].none { it.isDigit() } && a[i].indices.count { a[i][it] != b[i][it] } == 1 }
            }
        }
    }

    private val shown = Shown()

    /** is this line's Persian of a moment ago up already? (then nothing is waited for) */
    fun isUp(en: String, game: String) = shown.of(game, en) != null

    /** another model chosen, or tried: made anew */
    fun forget() = shown.clear()

    // ---------------------------------------------------------------- what it made

    /** the last lines the phone made itself, letters only: they get no voice, and nothing of them is sent anywhere */
    private val made = ConcurrentHashMap<String, Long>()
    private fun bare(fa: String) = fa.filter { it.isLetter() }

    fun remember(fa: String) {
        val now = System.currentTimeMillis()
        // (and without the speaker's name, which the core writes its own way)
        for (s in listOf(fa, fa.substringAfter(':'))) bare(s).takeIf { it.length > 1 }?.let { made[it] = now }
        if (made.size > 400) made.entries.removeIf { now - it.value > 600_000 }
    }

    /** Is this line on the screen (the speaker's name perhaps before it) one the phone made? */
    fun made(fa: String): Boolean {
        if (made.isEmpty()) return false
        return fa.split('\n').any { row -> made.containsKey(bare(row)) || row.contains(':') && made.containsKey(bare(row.substringAfter(':'))) }
    }

    private val light = AtomicInteger()
    private val strongN = AtomicInteger()
    @Volatile var problem = ""
        private set
    @Volatile var why = ""

    /** was the last line the strong model's? */
    @Volatile var lastStrong = false
        private set

    private fun note(which: String) {
        lastStrong = which == "strong"
        (if (which == "strong") strongN else light).incrementAndGet()
    }

    /** a game begins: with nothing but the phone to translate it, the strong model is ready before the first line */
    fun begin(ctx: Context) {
        prepare(ctx)
        if (Offline.game == Offline.OTHER || Offline.packGame == Offline.OTHER) if (on(ctx) && mine(ctx) && strongReady(ctx)) Gemma.warm(ctx)
    }

    /** for a support report */
    fun report(ctx: Context): String = "on=${on(ctx)} fetched=${if (fetchedAt == 0L) "-" else "${(System.currentTimeMillis() - fetchedAt) / 1000}s ago"} subscriber=${mine(ctx)} light=${MlTranslate.state("fa")}${MlTranslate.failure("fa")?.let { " ($it)" } ?: ""} " +
        "strong=${if (strong(ctx)) "wanted" else "no"}/${if (Gemma.here(ctx)) "here" else if (Gemma.begun(ctx)) "${Gemma.percent(ctx)}%" else "none"}${if (Gemma.loaded) "/loaded" else ""} " +
        Gemma.report(ctx) + " load=${Gemma.loadMs}ms line=${Gemma.ms}ms lines light=${light.get()} strong=${strongN.get()} last because=${why.ifEmpty { "-" }}" +
        (if (Gemma.stopped.isNotEmpty()) " download: ${Gemma.stopped}" else "") + (if (Gemma.problem.isNotEmpty()) " strong problem: ${Gemma.problem}" else "") + (if (problem.isNotEmpty()) " light problem: $problem" else "")
}
