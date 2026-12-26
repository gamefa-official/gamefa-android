package app.vitranslator.phone.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.view.WindowInsets
import app.vitranslator.phone.App
import app.vitranslator.phone.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * gamefa (owner 2026-11-21): only gamefa members use the app. The member logs in on gamefa.com
 * in the browser (plugin gft-app-login), which sends back a personal key; the translation server
 * (gtr) checks that key with the site. Without one the app shows only LoginActivity.
 */
object Gamefa {
    const val SITE = "https://gamefa.com"

    /** the core's last status line (a translator error, a download), for the subtitle screen */
    @Volatile
    var coreStatus: String? = null
    private const val PREFS = "gamefa"

    /**
     * What this app calls itself to the site and the server. 0.6.55 (F219): the TV app says it is a TV: a kind of device of its
     * own, so a login on the TV does not take the member's phone out (plugin gft-app-login 1.9.18, gtr 0.74.0).
     */
    val AGENT = "GamefaApp/" + BuildConfig.VERSION_NAME + (if (BuildConfig.TV_APP) " TV" else "")
    val PLATFORM = if (BuildConfig.TV_APP) "tv" else "android"

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun token(ctx: Context): String = p(ctx).getString("token", "") ?: ""
    fun name(ctx: Context): String = p(ctx).getString("name", "") ?: ""

    /** [siteIn] the site inside the app is logged in as this member already (F245); else it is asked for at its next opening */
    fun save(ctx: Context, token: String, name: String, siteIn: Boolean = false) {
        SiteLogin.wanted(ctx, !siteIn)
        p(ctx).edit().putString("token", token).putString("name", name).apply()
        applyKey(token)
        // (another member's subscription is not this one's)
        app.vitranslator.phone.run.Sub.forget(ctx)
        SubShop.forget()
        Thread {
            app.vitranslator.phone.run.Sub.ask(ctx.applicationContext)
            try {
                app.vitranslator.phone.run.Offline.sync(ctx.applicationContext)
            } catch (e: Exception) {
                // next sync
            }
        }.start()
    }

    /** The core's translator: gamefa's server, Persian, this member's key. */
    fun applyKey(token: String) {
        try {
            App.core.updateConfig(
                JSONObject().put("engine", "libre").put("libre_url", app.vitranslator.phone.run.Offline.URL_LOCAL)
                    .put("libre_key", token).put("target_lang", "fa").toString()
            )
        } catch (e: Exception) {
            android.util.Log.w("Gamefa", "key", e)
        }
    }

    /** Forget the key here and on the site (best effort), then back to the login screen. */
    fun logout(act: Activity) {
        val t = token(act)
        p(act).edit().remove("token").remove("name").remove("profile").remove("gold").apply()
        app.vitranslator.phone.run.Sub.forget(act)
        SubShop.forget()
        applyKey("")
        try {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
        } catch (e: Exception) {
            // no WebView on this phone
        }
        Thread {
            try {
                post("$SITE/wp-json/gfapp/v1/logout", JSONObject().put("token", t).toString())
            } catch (e: Exception) {
                // the key dies with the site's next check anyway
            }
        }.start()
        toLogin(act)
    }

    fun toLogin(act: Activity, why: String = "") {
        act.startActivity(Intent(act, LoginActivity::class.java).putExtra(LoginActivity.WHY, why).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        act.finish()
    }

    /** This login ended on the site (F219: another phone took its place): its key is forgotten, and the login screen says [why]. */
    fun ended(act: Activity, why: String) {
        p(act).edit().remove("token").remove("name").apply()
        app.vitranslator.phone.run.Sub.forget(act)
        SubShop.forget()
        applyKey("")
        toLogin(act, why)
    }

    /**
     * Once a run: ask the server whether the key still works (a member banned, logged out from
     * the site, or a sixth device). A clear "no" logs out; no answer changes nothing.
     */
    @Volatile
    private var checked = false

    fun check(act: Activity) {
        if (checked) return
        checked = true
        val t = token(act)
        if (t.isEmpty()) return
        Thread {
            val why = try {
                val dev = java.net.URLEncoder.encode(Build.MANUFACTURER + " " + Build.MODEL, "UTF-8")
                val c = URL(app.vitranslator.phone.Gtr.url + "/me?key=" + t + "&v=" + BuildConfig.VERSION_NAME + "&p=" + PLATFORM + "&d=" + dev).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                val r = c.responseCode
                // (the server's own answer only: a page of the network's or the CDN's is no word on the login)
                val j = if (r == 403) runCatching { JSONObject(c.errorStream.bufferedReader().use { it.readText() }) }.getOrNull() else null
                c.disconnect()
                app.vitranslator.phone.run.Sub.goneOf(r, j)
            } catch (e: Exception) {
                null
            }
            if (why != null) act.runOnUiThread { if (token(act) == t && !act.isFinishing) ended(act, why) }
        }.start()
    }

    private fun post(url: String, json: String): Int {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(json.toByteArray()) }
        val r = c.responseCode
        c.disconnect()
        return r
    }

    /**
     * Android 15+ draws apps under the status and navigation bars (targetSdk 36 can't opt out):
     * the content is kept inside them, so nothing sits under the clock or the antenna.
     */
    fun fitInsets(act: Activity) {
        if (Build.VERSION.SDK_INT < 30) return
        val content = act.findViewById<View>(android.R.id.content) ?: return
        content.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        content.requestApplyInsets()
    }
}
