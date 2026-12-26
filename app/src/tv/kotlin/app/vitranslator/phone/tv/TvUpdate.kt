package app.vitranslator.phone.tv

import android.content.Context
import app.vitranslator.phone.BuildConfig
import app.vitranslator.phone.Gtr
import app.vitranslator.phone.Updater
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The TV app's own updates (owner 2026-12-24, public): gamefa's /dl/tvsolo.json, {version, url, mirror, sha256, size}, asked every
 * 12 hours as the other apps do, or at once from the first screen. The APK is carried on where it stopped, from the next address
 * when one fails, and checked before Android's installer gets it (which asks, and takes only an APK signed with the same key).
 */
internal object TvUpdate {
    class New(val version: String, val urls: List<String>, val sha: String, val size: Long)

    enum class State { NONE, LOOKING, LATEST, NO_ANSWER, FOUND, LOADING, READY, BROKEN }

    private const val FILE = "/dl/tvsolo.json"
    private const val BETA_FILE = "/dl/tvsolo-beta.json"
    private const val STEPS_FILE = "/dl/tvsolo-steps.json"
    private const val MIN_FILE = "/dl/min.json"
    private const val EVERY_MS = 12 * 60 * 60 * 1000L

    @Volatile
    var state = State.NONE
        private set

    @Volatile
    var found: New? = null
        private set

    @Volatile
    var percent = 0
        private set

    /** what the server says, when it is newer than [current] (or the way back from a beta) and whole */
    fun read(json: String, current: String): New? {
        val o = JSONObject(json)
        val v = o.optString("version")
        val sha = o.optString("sha256").lowercase()
        val urls = listOf(o.optString("url"), o.optString("mirror"), Gtr.swap(o.optString("mirror"))).filter { it.startsWith("https://") }.distinct()
        if (o.optBoolean("none") || !(o.optBoolean("back") || Updater.newer(v, current)) || urls.isEmpty() || sha.length != 64) return null
        return New(v, urls, sha, o.optLong("size"))
    }

    /** «نسخهٔ آزمایشی (بتا)»: the player's own switch, off from the start, as on the phone (owner 2026-12-25) */
    fun beta(ctx: Context) = !BuildConfig.TEST_APP && ctx.getSharedPreferences("gamefa", 0).getBoolean("beta_updates", false)

    fun setBeta(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("gamefa", 0).edit().putBoolean("beta_updates", on).putBoolean("beta_back", !on).apply()
        // (what was found under the other choice is not offered any more)
        if (state != State.LOADING) {
            found = null
            state = State.NONE
        }
    }

    /** everyone's version, or the beta when there is one and it is newer: which JSON to go by */
    fun pick(all: String, beta: String?): String {
        val b = try { beta?.let { JSONObject(it) } } catch (e: org.json.JSONException) { null } ?: return all
        return if (b.optString("url").isNotEmpty() && Updater.newer(b.optString("version"), JSONObject(all).optString("version"))) beta!! else all
    }

    /** [has] is newer than all that is offered now: a beta taken back */
    fun gone(has: String, offered: String) = Updater.newer(has, JSONObject(offered).optString("version").ifEmpty { has })

    private fun get(file: String): String {
        val c = URL(Gtr.url + file + "?t=" + System.currentTimeMillis() / 1000).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
        return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun offered(ctx: Context): String {
        val all = get(FILE)
        Updater.heard(ctx, JSONObject(all).optString("version"))
        val want = if (beta(ctx)) pick(all, try { get(BETA_FILE) } catch (e: IOException) { null }) else all
        val back = !beta(ctx) && ctx.getSharedPreferences("gamefa", 0).getBoolean("beta_back", false)
        return fitting(want, back, BuildConfig.VERSION_NAME, Updater.code(ctx)) { get(STEPS_FILE) }
    }

    /** [want] as this app can take it: itself, the same under a higher number, or "none"; [back]: the beta was switched off, so
     *  everyone's version is wanted even when it is older than [name] */
    internal fun fitting(want: String, back: Boolean, name: String, code: Long, steps: () -> String): String {
        val w = JSONObject(want)
        val older = Updater.newer(name, w.optString("version"))
        if (!(back && older) && !Updater.newer(w.optString("version"), name)) return want
        val j = if (Updater.fits(w, name, code)) w else Updater.step(w, JSONObject(steps()), code)
        return j.put("back", older).toString()
    }

    // ---- 0.6.64 (owner 2026-12-25: "the forced update's lock for the iPhone and the TV without a phone too"): min.json's "tvsolo", as the
    // phone's "android": a version below it is not used. The last answer is kept, so no internet does not get round it.

    /** (a test puts its own answer here) */
    @Volatile
    internal var minJson: () -> String = { get(MIN_FILE) }

    private fun kept(ctx: Context) = ctx.applicationContext.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** {the lowest version that may be used, what to say} of min.json; nothing forced when it does not say */
    internal fun least(json: String): Pair<String, String> = JSONObject(json).let { it.optString("tvsolo").ifEmpty { "0.0.0" } to it.optString("msg") }

    fun tooOld(ctx: Context) = !BuildConfig.TEST_APP && Updater.newer(kept(ctx).getString("force_min", "0.0.0") ?: "0.0.0", BuildConfig.VERSION_NAME)

    /** Is this version not to be used? Never when the server has just said that there is nothing newer. */
    fun locked(ctx: Context) = state != State.LATEST && tooOld(ctx)

    fun lockedWhy(ctx: Context) = (kept(ctx).getString("force_msg", "") ?: "").ifBlank { "این نسخهٔ برنامه دیگر کار نمی‌کند. برای ادامه، همین‌جا «به‌روزرسانی» را بزنید." }

    /** min.json asked now; [changed] on another thread, only when there was an answer */
    fun askLeast(ctx: Context, changed: () -> Unit) {
        if (BuildConfig.TEST_APP) return
        Thread {
            try {
                val (min, msg) = least(minJson())
                kept(ctx).edit().putString("force_min", min).putString("force_msg", msg).apply()
                changed()
            } catch (e: Exception) {
                // (no answer: the last one stands)
                android.util.Log.w("TvUpdate", "least", e)
            }
        }.start()
    }

    /** Asks the server: every 12 hours, or now ([asked]: from the button). [changed] on another thread. */
    fun look(ctx: Context, asked: Boolean = false, changed: () -> Unit) {
        if (BuildConfig.TEST_APP || state == State.LOOKING || state == State.LOADING) return
        val p = ctx.applicationContext.getSharedPreferences("updates", Context.MODE_PRIVATE)
        if (!asked && Updater.hasHeard(ctx) && (found != null || System.currentTimeMillis() - p.getLong("tv_looked", 0) < EVERY_MS)) return
        state = State.LOOKING
        if (asked) changed()
        Thread {
            state = try {
                found = read(offered(ctx.applicationContext), BuildConfig.VERSION_NAME)
                p.edit().putLong("tv_looked", System.currentTimeMillis()).apply()
                if (found != null) State.FOUND else State.LATEST
            } catch (e: Exception) {
                android.util.Log.w("TvUpdate", "look", e)
                State.NO_ANSWER
            }
            changed()
        }.start()
    }

    /** Downloads it and hands it to Android's installer. [changed] on another thread. */
    fun install(ctx: Context, changed: () -> Unit) {
        val n = found ?: return
        if (state == State.LOADING) return
        val app = ctx.applicationContext
        state = State.LOADING
        percent = 0
        changed()
        Thread {
            state = try {
                val f = File(app.cacheDir, "tv-${n.version}.apk")
                app.cacheDir.listFiles { x -> x.name.startsWith("tv-") && x.name.endsWith(".apk") && x != f }?.forEach { it.delete() }
                load(n, f) { if (it != percent) { percent = it; changed() } }
                // (a beta found bad is taken back at once: asked right before it is installed; no answer: installed)
                val now = if (beta(app)) try { offered(app) } catch (e: IOException) { null } else null
                if (now != null && gone(n.version, now)) {
                    f.delete()
                    found = read(now, BuildConfig.VERSION_NAME)
                    if (found != null) State.FOUND else State.LATEST
                } else {
                    Updater.hand(app, f)
                    State.READY
                }
            } catch (e: Exception) {
                android.util.Log.w("TvUpdate", "install", e)
                State.BROKEN
            }
            changed()
        }.start()
    }

    /** [n]'s APK whole in [to], its sha256 right; what is there already is kept and carried on */
    internal fun load(n: New, to: File, waitMs: Long = 2000, progress: (Int) -> Unit) {
        var last: Exception? = null
        repeat(3) {
            for (u in n.urls) {
                try {
                    if (n.size <= 0 || to.length() != n.size) more(u, to, n.size, progress)
                    if (sha(to) == n.sha) return
                    // (not this file: from the start, from the next address)
                    to.delete()
                    last = IOException("sha256")
                } catch (e: IOException) {
                    last = e
                    Thread.sleep(waitMs)
                }
            }
        }
        throw last ?: IOException("no address")
    }

    private fun more(url: String, to: File, size: Long, progress: (Int) -> Unit) {
        if (size > 0 && to.length() > size) to.delete()
        val have = to.length()
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10000
            c.readTimeout = 30000
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            val on = c.responseCode == 206
            if (!on && c.responseCode != 200) {
                if (c.responseCode == 416) to.delete()
                throw IOException("HTTP ${c.responseCode}")
            }
            var got = if (on) have else 0L
            c.inputStream.use { i ->
                FileOutputStream(to, on).use { o ->
                    val b = ByteArray(64 * 1024)
                    while (true) {
                        val r = i.read(b)
                        if (r < 0) break
                        o.write(b, 0, r)
                        got += r
                        if (size > 0) progress((100 * got / size).toInt().coerceAtMost(100))
                    }
                }
            }
            if (size > 0 && got < size) throw IOException("$got of $size")
        } finally {
            c.disconnect()
        }
    }

    private fun sha(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val b = ByteArray(64 * 1024)
            while (true) {
                val r = i.read(b)
                if (r < 0) break
                md.update(b, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
