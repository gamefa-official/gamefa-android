package app.vitranslator.phone.ui

import android.content.Context
import android.webkit.CookieManager
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * F245, 0.6.67 (owner 2026-12-26: "whoever is logged in in the app must be logged in on the site inside the app too; logging in
 * again makes no sense"). Two ways, both giving the app's web view the site's own login cookie:
 *
 * 1. The app's login itself (LoginActivity): the site sets its login cookie on that answer, as on its own form; it is kept
 *    ([keep]). So for every member, those who write on or run the site too.
 * 2. The app's key (gft-app-login's gfapp_web, plain members only): asked when the web view has no login, and again when a page
 *    of the site comes as a guest's one - an old cookie the site no longer takes looked like a login until now, and a try that
 *    failed was the run's last.
 *
 * Asked by the app, not by the web view: the key is in no page, no address and no history.
 */
class SiteLogin {
    enum class Step { NOTHING, RELOAD, ASK }

    private var at = 0L
    /** the site said no (someone who writes on or runs it: they log in by its own form): not asked again */
    private var refused = false
    /** logged in just now: a guest's page after it is the browser's old copy, read again once */
    private var fresh = false

    fun mayAsk(token: String, now: Long) = token.isNotEmpty() && !refused && (at == 0L || now - at >= GAP)

    fun asked(now: Long) { at = now }

    /** [ok] true: logged in, false: the site refused, null: no answer (asked again later) */
    fun answered(ok: Boolean?) {
        if (ok == true) fresh = true
        if (ok == false) refused = true
    }

    /** a page of the site is there: a member's ([member]) or a guest's */
    fun page(member: Boolean, token: String, now: Long): Step {
        if (member) {
            fresh = false
            return Step.NOTHING
        }
        if (fresh) {
            fresh = false
            return Step.RELOAD
        }
        return if (mayAsk(token, now)) Step.ASK else Step.NOTHING
    }

    companion object {
        const val GAP = 60_000L
        /** the last word on it, for the support report (never the key) */
        @Volatile
        var last = "not asked since the start"
        private const val HOST = "gamefa.com"
        private const val COOKIE = "wordpress_logged_in_"
        /** "true" on a member's page (WordPress's own class on every page's body) */
        const val MEMBER_JS = "(function(){return !!(document.body&&document.body.classList.contains('logged-in'))})()"

        fun ours(url: String?) = url != null && Regex("^https://(www\\.)?gamefa\\.com([/?#].*)?$").matches(url)

        /** the site's login page (/?login=true, wp-login.php), not its logout, lost password or "log in again for the dashboard" */
        fun isLogin(url: String): Boolean {
            if (!ours(url)) return false
            val path = url.substringAfter(HOST).substringBefore('#')
            val q = path.substringAfter('?', "").split('&')
            if (q.any { it.startsWith("action=") || it == "reauth=1" }) return false
            return "login=true" in q || path.substringBefore('?') == "/wp-login.php"
        }

        /** where that login was to go on to; "" = nowhere said */
        fun target(url: String): String {
            val v = url.substringBefore('#').substringAfter('?', "").split('&').firstOrNull { it.startsWith("redirect_to=") }?.substringAfter('=') ?: return ""
            val to = try { java.net.URLDecoder.decode(v, "UTF-8") } catch (e: Exception) { "" }
            return if (ours(to) && !isLogin(to)) to else ""
        }

        /** is the login among these cookies (one emptied by a logout is none) */
        fun loggedIn(cookies: Collection<String>) = cookies.any {
            val c = it.trim()
            c.startsWith(COOKIE) && c.substringAfter('=', "").substringBefore(';').trim().let { v -> v.length > 8 && v != "deleted" }
        }

        fun hasCookie(): Boolean = try {
            loggedIn(CookieManager.getInstance().getCookie(Gamefa.SITE).orEmpty().split(';'))
        } catch (e: Exception) { false }

        /** An answer's login cookies into the web view's own; true when a login was among them. */
        fun keep(c: HttpURLConnection): Boolean = try {
            val set = c.headerFields.filterKeys { "Set-Cookie".equals(it, true) }.values.flatten()
            if (!loggedIn(set)) false else {
                val m = CookieManager.getInstance()
                set.forEach { m.setCookie(Gamefa.SITE, it) }
                m.flush()
                true
            }
        } catch (e: Exception) {
            android.util.Log.w("gfa-site", "cookie", e) // (no WebView on this phone)
            false
        }

        /** a new login in the app: the site is asked for the same member, whoever its cookie was for */
        fun wanted(ctx: Context, yes: Boolean) = ctx.getSharedPreferences("gamefa", 0).edit().putBoolean("site_ask", yes).apply()
        fun isWanted(ctx: Context) = ctx.getSharedPreferences("gamefa", 0).getBoolean("site_ask", false)

        /** The app's key for the site's login (blocking): true logged in, false refused, null no answer. */
        fun ask(token: String, site: String = Gamefa.SITE): Boolean? {
            var c: HttpURLConnection? = null
            return try {
                c = URL("$site/?gfapp_web=1").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.useCaches = false
                c.instanceFollowRedirects = false
                c.connectTimeout = 6000
                c.readTimeout = 8000
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.setRequestProperty("User-Agent", Gamefa.AGENT)
                val body = "token=" + URLEncoder.encode(token, "UTF-8") + "&to=" + URLEncoder.encode(Gamefa.SITE + "/", "UTF-8")
                c.outputStream.use { it.write(body.toByteArray()) }
                val code = c.responseCode
                val ok = keep(c)
                last = "HTTP $code ${if (ok) "logged in" else if (code == 303) "refused" else "no answer"}"
                // (only the site's own answer, its 303, is a word on the login; a CDN's page is not)
                if (ok) true else if (code == 303) false else null
            } catch (e: Exception) {
                last = "failed: ${e.javaClass.simpleName}"
                null
            } finally {
                c?.disconnect()
            }
        }
    }
}
