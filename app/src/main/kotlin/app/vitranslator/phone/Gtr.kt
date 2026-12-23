package app.vitranslator.phone

import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.4.79 (owner 2026-11-24: "always two addresses, if one breaks the second works"): gamefa's server by the first of its
 * addresses that answers; looked at every 10 minutes and whenever a request fails, back to the first as soon as it answers.
 * 0.6.37 (owner 2026-12-22: "two servers, the player can choose the server"): server 1 (Iran; two names, the second through
 * the CDN) and server 2 (Turkey, gtr2: the same translations and voices, all that is new made by server 1). [choice] says
 * which goes first; the other one takes over by itself when it does not answer. «خودکار» measures both.
 * 0.6.51 (owner 2026-12-23: "one more address; if app.diginoy.com or app.gamefa.com has a problem the app goes to it by itself;
 * app.diginoy.com and app2.diginoy.com first, then app2.gamefa.net, the last app.gamefa.com"): [NET] is server 2 under a name
 * of another domain, for the day diginoy.com does not work. Every look begins at the top, so it comes back by itself.
 */
object Gtr {
    const val MAIN = BuildConfig.GTR_URL
    // (owner 2026-12-07: "the app's data from app.diginoy.com, gamefa.com out of it")
    const val BACKUP = "https://app.gamefa.com"
    const val TURKEY = "https://app2.diginoy.com"
    const val NET = "https://app2.gamefa.net"
    val CHOICES = listOf("auto" to "خودکار", "ir" to "ایران", "tr" to "ترکیه")
    private val ALL = listOf(MAIN, TURKEY, NET, BACKUP)

    /** only when neither server answers under its own name, in this order */
    private val SPARE = listOf(NET, BACKUP)

    /** «خودکار», «ایران» or «ترکیه» (0.6.42, owner 2026-12-22: in the main app too) */
    @Volatile
    var choice = "ir"
        private set
    @Volatile
    private var now = MAIN
    /** the last measure of each address in ms, -1 when it did not answer (support reports, the choice's own text) */
    val ms = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile
    private var lastLook = 0L
    @Volatile
    private var started = false

    /** the address to use now */
    val url: String
        get() = test ?: now

    /** G3: testgamefa's «سرور تست» (gtr-test on gamefa.net) while switched on; null otherwise (and always in Gamefa). */
    @Volatile
    var test: String? = null

    fun useTest(on: Boolean) {
        val t = BuildConfig.TEST_GTR
        test = if (on && BuildConfig.TEST_APP && t.startsWith("https://")) t.trimEnd('/') else null
    }

    /** one of gamefa's own addresses as it is now (the APK's mirror, a voice) */
    fun swap(u: String): String {
        val from = ALL.firstOrNull { u.startsWith(it) } ?: return u
        return now + u.substring(from.length)
    }

    /** the player's choice; [then] after both servers were looked at (not on the screen's thread) */
    fun choose(c: String, then: () -> Unit = {}) {
        choice = if (CHOICES.any { it.first == c }) c else "auto"
        Thread {
            look(force = true)
            then()
        }.apply { isDaemon = true }.start()
    }

    /** the server used now, for the player and for support */
    fun nowText(): String {
        val t = now == TURKEY || now == NET
        val m = ms[now] ?: 0
        return (if (t) "ترکیه" else "ایران") + if (m > 0) " ($m میلی‌ثانیه)" else ""
    }

    fun start(saved: String) {
        choice = saved
        if (started) return
        started = true
        Thread {
            while (true) {
                look(force = true)
                Thread.sleep(10 * 60_000L)
            }
        }.apply { isDaemon = true }.start()
    }

    /** A request to gamefa's server failed: look again (at most once a minute). */
    fun failed() {
        Thread { look(force = false) }.apply { isDaemon = true }.start()
    }

    @Synchronized
    private fun look(force: Boolean) {
        val t = System.currentTimeMillis()
        if (!force && t - lastLook < 60_000L) return
        lastLook = t
        now = pick(choice, now) { a -> measure(a).also { ms[a] = it } }
    }

    /**
     * The address to use: [measured] gives an address's ms, -1 for no answer. The first of the choice's order that answers;
     * «خودکار»: server 2 only when it is clearly faster (a quarter and 20 ms), so it does not go back and forth.
     */
    fun pick(choice: String, now: String, measured: (String) -> Int): String {
        val order = (if (choice == "tr") listOf(TURKEY, MAIN) else listOf(MAIN, TURKEY)) + SPARE
        if (choice != "auto") return order.firstOrNull { measured(it) >= 0 } ?: now
        val a = measured(MAIN)
        val b = measured(TURKEY)
        if (a >= 0 && b >= 0) {
            val faster = if (now == TURKEY) b <= a else b * 4 <= a * 3 && a - b >= 20
            return if (faster) TURKEY else MAIN
        }
        return if (a >= 0) MAIN else if (b >= 0) TURKEY else SPARE.firstOrNull { measured(it) >= 0 } ?: now
    }

    /** ms of an answer over an open connection (any answer but the CDN's own 5xx), or -1 */
    private fun measure(base: String): Int = try {
        var best = -1
        for (i in 0..2) {
            val t0 = System.nanoTime()
            val c = URL("$base/dl/min.json").openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.useCaches = false
            val code = c.responseCode
            // (read to its end: the connection stays open for the next one, which is the one that counts)
            (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes() }
            if (code !in 200..499) throw java.io.IOException("http $code")
            val took = ((System.nanoTime() - t0) / 1_000_000).toInt().coerceAtLeast(1)
            if (best < 0 || took < best) best = took
        }
        best
    } catch (e: Exception) {
        -1
    }
}
