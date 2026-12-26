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
    const val FETCH_AGAIN_MS = 600_000L

    private fun sp(ctx: Context) = ctx.getSharedPreferences("gamefa", 0)

    /** F251 (owner 2026-12-26: "the 30 MB one on for everyone: no line may be left out when the AI does not answer or the internet
     *  is cut"): on unless the player switched it off */
    fun on(ctx: Context) = sp(ctx).getBoolean("phone_tr", true)
    fun setOn(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("phone_tr", on).apply()

    /** the player wants the strong model where it can be had */
    fun strong(ctx: Context) = sp(ctx).getBoolean("phone_tr_strong", false)
    fun setStrong(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("phone_tr_strong", on).apply()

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

    /** [en] in Persian by the phone itself, or null when it has nothing fit to show. Blocking. */
    fun line(ctx: Context, en: String, game: String, quick: Boolean = false): String? {
        // (only marks, numbers or a scrap: nothing to translate)
        if (en.count { it.isLetter() } < 2) return null
        val list = namesOf(ctx, game)
        val of = { w: String -> list[w] }
        // (what a button or an address stands for is put back by the core: "[1]")
        val kept = Regex("\\[\\d+]").findAll(en).map { it.value }.toList()
        fun whole(fa: String?) = fa?.takeIf { f -> kept.all { it in f } }
        if (!quick && strongReady(ctx)) {
            val got = Gemma.translate(ctx, named(en, list), STRONG_MS)?.let { whole(PhoneWords.answer(en, it, of)) }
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
        "load=${Gemma.loadMs}ms line=${Gemma.ms}ms lines light=${light.get()} strong=${strongN.get()} last because=${why.ifEmpty { "-" }}" +
        (if (Gemma.stopped.isNotEmpty()) " download: ${Gemma.stopped}" else "") + (if (Gemma.problem.isNotEmpty()) " strong problem: ${Gemma.problem}" else "") + (if (problem.isNotEmpty()) " light problem: $problem" else "")
}
