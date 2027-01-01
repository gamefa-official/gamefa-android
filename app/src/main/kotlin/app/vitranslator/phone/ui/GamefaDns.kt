package app.vitranslator.phone.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.vitranslator.phone.Gtr
import app.vitranslator.phone.run.Sub
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Gamefa's own DNS for the console (owner 2027-01-01: for the subscribers only, only for the network troubles of Xbox and PlayStation;
 * "whoever connects with the app, their address is accepted for 72 hours"). Asking gtr's /dns from the home's Wi-Fi is what registers
 * that home. Nothing of it is seen until the server says it is open.
 */
internal object GamefaDns {
    class State(val open: Boolean, val first: String, val second: String, val ip: String, val until: Long, val hours: Int, val about: String)

    @Volatile var last: State? = null
    @Volatile private var askedAt = 0L

    fun of(code: Int, j: JSONObject?): State? {
        if (code != 200 || j == null || !j.optBoolean("ok")) return null
        return State(j.optBoolean("open"), j.optString("first"), j.optString("second"), j.optString("ip"), j.optLong("until"), j.optInt("hours", 72), j.optString("about"))
    }

    /** asked again when the last word is a minute old (not on the main thread); [then] on the main thread when something changed */
    fun fresh(h: Host, then: () -> Unit) {
        val now = System.currentTimeMillis()
        if (now - askedAt < 60000) return
        val key = Gamefa.token(h.act)
        if (key.isEmpty() || !Sub.paid(h.act)) return
        askedAt = now
        Thread {
            val s = try {
                val c = URL(Gtr.url + "/dns?key=" + key).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 10000
                    c.readTimeout = 15000
                    val code = c.responseCode
                    of(code, runCatching { JSONObject((if (code < 400) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }) }.getOrNull())
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                null
            }
            if (s != null) {
                val was = last
                last = s
                if (s.open && (was == null || !was.open || was.ip != s.ip || (was.until > 0) != (s.until > 0))) h.ui(then)
            }
        }.start()
    }

    /** for a support report */
    fun line(): String = last?.let { "open=${it.open} home=${it.ip.ifEmpty { "?" }} until=${it.until}" } ?: "not asked"

    fun shown(ctx: Context): Boolean = last?.open == true && Sub.paid(ctx)

    /** where the console asks for it, in its own words */
    fun steps(console: String): List<Pair<String, List<String>>> = if (console == "xbox") listOf(
        "Xbox" to listOf(
            "Settings › General › Network settings › Advanced settings › DNS settings",
            "«Manual» را انتخاب کنید و دو عدد بالا را به ترتیب وارد کنید (Primary و Secondary).",
            "با B برگردید تا ذخیره شود، بعد «Test network connection» را بزنید.",
        ),
    ) else listOf(
        "PS5" to listOf(
            "Settings › Network › Settings › Set Up Internet Connection",
            "روی شبکهٔ خودتان دکمهٔ Options را بزنید و «Advanced Settings» را باز کنید.",
            "«DNS Settings» را Manual کنید و دو عدد بالا را به ترتیب وارد کنید (Primary و Secondary)، بعد OK.",
        ),
        "PS4" to listOf(
            "Settings › Network › Set Up Internet Connection › Wi-Fi یا LAN › Custom",
            "«DNS Settings» را Manual کنید و دو عدد بالا را وارد کنید؛ بقیه را روی Automatic یا «Do Not Use» بگذارید.",
        ),
    )

    /** the card's inside: the addresses, whether this home is registered, the steps */
    fun build(h: Host, console: String): View? {
        val s = last ?: return null
        val k = h.k
        val col = k.column()
        col.addView(k.muted(s.about.ifEmpty { "برای مشترک‌های گیمفا: اگر کنسول در ورود یا اتصال به شبکهٔ " + (if (console == "xbox") "Xbox" else "PlayStation") + " خطا می‌دهد، این DNS را در خود کنسول بگذارید." }, small = true))
        for ((name, ip) in listOf("DNS اول (Primary)" to s.first, "DNS دوم (Secondary)" to s.second)) col.addView(
            k.row(
                k.grow(k.text(name, k.base - 0.5f, k.muted)),
                k.text(ip, k.base + 3f, k.text, k.heavy).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.END; setTextIsSelectable(true) },
                gap = 10,
            ).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) } },
        )
        col.addView(
            k.text(
                if (s.until > 0) "✓ اینترنت خانهٔ شما ثبت شد." else "اینترنت خانهٔ شما هنوز ثبت نشده است.",
                k.base - 0.5f, if (s.until > 0) k.ok else k.warn, k.bold,
            ).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) } },
        )
        col.addView(k.muted("گوشی باید به وای‌فای همان خانه‌ای وصل باشد که کنسول هست، بدون فیلترشکن. با هر بار استفاده از برنامه، خانهٔ شما تا ${k.fa(s.hours)} ساعت دوباره ثبت می‌شود.", small = true))
        for ((name, rows) in steps(console)) {
            col.addView(k.text(name, k.base, k.text, k.bold).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(14) } })
            rows.forEachIndexed { i, t ->
                col.addView(k.muted(k.fa(i + 1) + ". " + t, small = true).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(4) } })
            }
        }
        col.addView(k.muted("اگر مدتی از برنامه استفاده نکنید، اینترنت کنسول قطع نمی‌شود. برای برگشت به حالت قبل، DNS کنسول را Automatic کنید.", small = true).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(14) }
        })
        return col
    }
}
