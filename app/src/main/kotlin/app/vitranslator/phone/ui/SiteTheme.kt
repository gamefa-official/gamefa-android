package app.vitranslator.phone.ui

import android.content.Context
import android.webkit.CookieManager

/**
 * 0.6.53 (owner 2026-12-24: "the app's look dark: the site inside the app dark too, and light light; but its own choice
 * apart: whoever makes the site dark inside the light app keeps it so"): the site wears the app's look until its reader
 * picks one on the site itself. The site keeps a reader's pick in a cookie (its scripts.js writes it only at a pick), so a
 * cookie the app didn't write is the reader's own.
 */
object SiteTheme {
    const val COOKIE = "gamefa_theme_mod"
    private const val WROTE = "site_theme_app"

    /**
     * What to do at an opening of the site: the cookie to write (null: none) and what the app counts as its own from now on.
     * [cookie] the site's cookie now ("" = none), [wrote] the look the app gave the site last ("" = never), [app] the app's look.
     */
    fun next(cookie: String, wrote: String, app: String): Pair<String?, String> {
        if (cookie.isNotEmpty() && cookie != wrote) return null to wrote // the reader's own pick: left as it is
        // (light is the site's look without a cookie: nothing to write)
        return (if (cookie == app || (cookie.isEmpty() && app == "light")) null else app) to app
    }

    fun of(cookies: String?): String = cookies.orEmpty().split(';').map { it.trim() }.firstOrNull { it.startsWith("$COOKIE=") }?.substringAfter('=').orEmpty()

    /** before the site is opened (a new look of the app makes the page, and so this, again) */
    fun follow(ctx: Context, dark: Boolean) {
        try {
            val p = ctx.getSharedPreferences("gamefa", 0)
            val m = CookieManager.getInstance()
            val (set, own) = next(of(m.getCookie(Gamefa.SITE)), p.getString(WROTE, "").orEmpty(), if (dark) "dark" else "light")
            if (set != null) m.setCookie(Gamefa.SITE, "$COOKIE=$set; Path=/; Max-Age=31536000; Secure; SameSite=Lax")
            p.edit().putString(WROTE, own).apply()
        } catch (e: Exception) {
            android.util.Log.w("gfa-site", "theme", e) // (the site opens in the look it had)
        }
    }
}
