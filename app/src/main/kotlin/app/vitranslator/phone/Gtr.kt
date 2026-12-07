package app.vitranslator.phone

import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.4.79 (owner 2026-11-24: "if app.gamefa.com is not found, the app checks app.diginoy.com; always two addresses, if one
 * breaks the second works - only when app.gamefa.com does not answer"): gamefa's server under its own name, or its backup
 * name for an hour after the first did not answer (no connection, a timeout, the CDN's 5xx) and the backup did. Looked at
 * every 10 minutes and whenever a request fails; back to the first as soon as it answers again.
 */
object Gtr {
    const val MAIN = BuildConfig.GTR_URL
    // (owner 2026-12-07: "the app's data from app.diginoy.com, gamefa.com out of it"): app.diginoy.com first (MAIN,
    // build.gradle's GTR_URL), app.gamefa.com only when it does not answer
    const val BACKUP = "https://app.gamefa.com"
    private const val HOLD_MS = 60 * 60_000L

    @Volatile
    private var backupUntil = 0L
    @Volatile
    private var lastLook = 0L
    @Volatile
    private var started = false

    /** the address to use now */
    val url: String
        get() = test ?: if (System.currentTimeMillis() < backupUntil) BACKUP else MAIN

    /** G3: testgamefa's «سرور تست» (gtr-test on gamefa.net) while switched on; null otherwise (and always in Gamefa). */
    @Volatile
    var test: String? = null

    fun useTest(on: Boolean) {
        val t = BuildConfig.TEST_GTR
        test = if (on && BuildConfig.TEST_APP && t.startsWith("https://")) t.trimEnd('/') else null
    }

    /** a play.gamefa.com / app.gamefa.com address as it is now (the APK's mirror, a voice) */
    fun swap(u: String): String = if (url == BACKUP) u.replace(MAIN, BACKUP) else u.replace(BACKUP, MAIN)

    fun start() {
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
        val now = System.currentTimeMillis()
        if (!force && now - lastLook < 60_000L) return
        lastLook = now
        if (answers(MAIN)) {
            backupUntil = 0L
        } else if (answers(BACKUP)) {
            backupUntil = System.currentTimeMillis() + HOLD_MS
        }
    }

    /** the server answers (any answer but the CDN's own 5xx) */
    private fun answers(base: String): Boolean = try {
        val c = URL("$base/dl/min.json").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.responseCode in 200..499
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        false
    }
}
