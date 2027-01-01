package app.vitranslator.phone.run

import android.content.Context
import app.vitranslator.phone.BuildConfig
import app.vitranslator.phone.Gtr
import app.vitranslator.phone.ui.Gamefa
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.6.38 (owner 2026-12-23: "nobody may use it for free, all must buy a subscription"): may this member translate? The
 * server's word (gtr 0.58.0 /sub), the same on every device of the member, kept on the phone: without the internet the last
 * answer holds for some days, and a subscription ends by itself. While the owner's switch is not on, it is free for all.
 */
object Sub {
    data class State(
        val free: Boolean = true, val until: Long = 0, val trial: Long = 0, val waiting: Boolean = false,
        val open: Boolean = false, val days: Long = 14, val checked: Long = 0,
        /** the server has answered for this member since the login */
        val said: Boolean = false,
        /** the member's subscription number (gtr 0.84.0), shown under the account; 0: not told yet */
        val number: Long = 0,
    ) {
        /** nothing heard from the server for too long (or the phone's clock put back): the internet is needed once */
        fun stale(now: Long) = now - checked > (if (free) FREE_DAYS else days.coerceIn(1, 60)) * 86400 || checked - now > 86400

        fun active(now: Long) = !stale(now) && (free || until > now)
    }

    /** how long the last «free for all» is believed without a word from the server */
    private const val FREE_DAYS = 30L

    /** The server's answer; null when it said nothing about the subscription (no answer, the network's own error page). */
    fun of(code: Int, j: JSONObject?, now: Long): State? = when {
        code == 200 && j?.optBoolean("ok") == true -> State(
            !j.optBoolean("required"), j.optLong("until"), j.optLong("trial"), j.optBoolean("waiting"), true, j.optLong("offline_days", 14), now, true, j.optLong("number"),
        )
        // (not open to this member yet: the translation is free for all)
        code == 404 && j != null -> State(checked = now, said = true)
        else -> null
    }

    @Volatile
    private var state: State? = null
    @Volatile
    private var askedAt = 0L

    /** 0.6.55 (F219): this phone's login has ended (another one took its place): what to tell the member; null: it has not */
    @Volatile
    var gone: String? = null
        private set

    /** The server's word that this login has ended (gtr 0.74.0 says why); null: it said nothing of the kind. */
    fun goneOf(code: Int, j: JSONObject?): String? = if (code != 403 || j == null) null
        else j.optJSONObject("gone")?.optString("text")?.takeIf { it.isNotEmpty() } ?: "ورود شما روی این دستگاه تمام شده است. دوباره با همان حساب گیمفا وارد شوید."

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("gamefa", 0)
    private fun now() = System.currentTimeMillis() / 1000

    fun get(ctx: Context): State = state ?: run {
        val s = prefs(ctx).getString("gsub", null)?.let { t ->
            runCatching {
                val j = JSONObject(t)
                State(j.getBoolean("free"), j.getLong("until"), j.getLong("trial"), j.getBoolean("waiting"), j.getBoolean("open"), j.getLong("days"), j.getLong("checked"), j.optBoolean("said"), j.optLong("number"))
            }.getOrNull()
        }
        // (never answered: counted from now)
        (s ?: State(checked = now()).also { keep(ctx, it) }).also { state = it }
    }

    private fun keep(ctx: Context, s: State) {
        state = s
        prefs(ctx).edit().putString("gsub", JSONObject().put("free", s.free).put("until", s.until).put("trial", s.trial).put("waiting", s.waiting)
            .put("open", s.open).put("days", s.days).put("checked", s.checked).put("said", s.said).put("number", s.number).toString()).apply()
    }

    fun forget(ctx: Context) {
        prefs(ctx).edit().remove("gsub").apply()
        state = null
        askedAt = 0
        gone = null
    }

    fun allowed(ctx: Context): Boolean = get(ctx).active(now())

    /** a subscription that runs; not the free hours, nor the time everything is free */
    fun paid(ctx: Context): Boolean = get(ctx).let { it.trial == 0L && it.until > now() }

    /** what to tell a member who may not translate now, and what the button to the subscription's page says */
    fun message(ctx: Context): Pair<String, String> = get(ctx).let { s ->
        when {
            s.stale(now()) -> "مدتی است برنامه به اینترنت وصل نشده است؛ یک بار وصل شوید تا اشتراک شما بررسی شود." to "دیدن وضعیت"
            s.waiting -> "مهلت موقت شما تمام شد و رسیدتان هنوز در انتظار تأیید گیمفاست. بعد از تأیید، ترجمه باز می‌شود." to "دیدن وضعیت"
            else -> "برای استفاده از زیرنویس و دوبلهٔ فارسی باید اشتراک بخرید. اگر با کامپیوتر خریده‌اید، این‌جا هم با همان حساب وارد شوید." to "خرید اشتراک"
        }
    }

    /** what the server answered to /sub, whoever asked it */
    fun heard(ctx: Context, code: Int, j: JSONObject?) {
        goneOf(code, j)?.let { gone = it }
        val s = of(code, j, now()) ?: return
        gone = null
        keep(ctx, s)
        if (s.active(now())) {
            Offline.opened(ctx)
            // (F251: the phone's own light translator for everyone; asked away from the main thread)
            Thread { PhoneTr.prepare(ctx.applicationContext) }.start()
        }
    }

    /** the subscription number, or "" while the server has not told it */
    fun number(ctx: Context): String = get(ctx).number.let { if (it > 0) it.toString() else "" }

    fun url(key: String) = Gtr.url + "/sub?tg=1&num=1&t=0" + (if (key.isEmpty()) "" else "&key=$key")

    /** Asks the server now (not on the main thread). */
    fun ask(ctx: Context, wait: Int = 15000) {
        val key = Gamefa.token(ctx)
        if (key.isEmpty()) return
        askedAt = System.currentTimeMillis()
        try {
            val c = URL(url(key)).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = minOf(wait, 10000)
                c.readTimeout = wait
                val code = c.responseCode
                heard(ctx, code, runCatching { JSONObject((if (code < 400) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }) }.getOrNull())
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            Gtr.failed()
        }
    }

    /** Asked again in the background when the last word is old: 10 minutes, 30 while it is free, 1 while it is closed. */
    fun fresh(ctx: Context, after: Long = get(ctx).let { if (!it.active(now())) 60000L else if (it.free) 1800000L else 600000L }) {
        if (System.currentTimeMillis() - askedAt < after) return
        askedAt = System.currentTimeMillis()
        val app = ctx.applicationContext
        Thread { ask(app) }.start()
    }

    /** for a support report */
    fun line(ctx: Context): String = get(ctx).let { s ->
        "free=${s.free} active=${s.active(now())} until=${s.until} trial=${s.trial} waiting=${s.waiting} open=${s.open} checked=${(now() - s.checked) / 60}min ago${if (gone == null) "" else " login ended"}"
    }
}
