package app.vitranslator.phone

import android.app.Application
import app.vitranslator.phone.core.Core
import app.vitranslator.phone.core.Cores
import app.vitranslator.phone.read.MlKitRecognizer
import app.vitranslator.phone.read.Reader

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(Front)
        app.vitranslator.phone.ps.Ps5.load(this)
        // 0.6.6: Android 8 and 9: TLS 1.3, before anything asks the internet
        Tls.start()
        // 0.4.79: gamefa's server, or its backup address when the first does not answer
        Gtr.start(getSharedPreferences("gamefa", 0).getString("server", "auto") ?: "auto")
        // 0.5.3: the game's sound on the phone while connected to the PS5 («صدای بازی روی گوشی»)
        app.vitranslator.phone.ps.chiaki.Chiaki.soundOn = app.vitranslator.phone.ui.gameAudioOn(this)
        // gamefa: crash and problem reports (next start sends what went wrong)
        app.vitranslator.phone.ui.Reports.install(this)
        // 0.6.53 (F223): when the phone's own network came and went, for the support report
        app.vitranslator.phone.run.NetLog.start(this)
        // 0.6.68 (F246): did the phone's own strong model close the app the last time?
        app.vitranslator.phone.run.Gemma.started(this)
        core = Cores.create(this, MlKitRecognizer(this))
        // (the stream resolutions this app kept itself before the core had them: moved in, once)
        try {
            val prefs = Prefs(this)
            core.adoptStreamResolutions(prefs.savedPsResolution, prefs.savedXboxResolution)
        } catch (e: Exception) {
            android.util.Log.w("App", "stream resolutions", e)
        }
        gamefaDefaults()
        app.vitranslator.phone.ui.Reports.onStart(this)
        Thread { app.vitranslator.phone.ui.Attach.tidy(this) }.start()
        // gamefa: translations kept on the phone; the core asks this phone's own server first
        app.vitranslator.phone.run.Offline.start(this)
        // gamefa: the phone's space kept under the cap (owner: ~130 MB in all)
        Thread { app.vitranslator.phone.run.Storage.trim(this) }.start()
        // The TV page is served while the app runs (as the PC app does while open): a connected TV
        // finds the phone at once, and shows the translations when translating starts.
        Thread {
            try {
                core.startServer()
            } catch (e: Exception) {
                android.util.Log.w("App", "the TV page couldn't start", e)
            }
        }.start()
    }

    /**
     * gamefa (owner 2026-11-21: "app sade, faghat farsi va api-e khodemoon"): every start translates
     * into Persian with gamefa's server; there is no other language or service in this app. The
     * app's own language is Persian from the first run (the header can still change it).
     */
    private fun gamefaDefaults() {
        val p = getSharedPreferences("gamefa", MODE_PRIVATE)
        try {
            val patch = org.json.JSONObject()
                .put("engine", "libre")
                .put("libre_url", app.vitranslator.phone.run.Offline.URL_LOCAL)
                .put("target_lang", "fa")
            // the member's own key (LoginActivity); none = nothing is translated until login
            patch.put("libre_key", app.vitranslator.phone.ui.Gamefa.token(this))
            // the app is Persian only (owner 2026-11-21): every start, not only the first
            patch.put("ui_lang", "fa")
            Prefs(this).uiLanguage = "fa"
            if (p.getInt("defaults", 0) < 1) {
                Prefs(this).preview = false
            }
            core.updateConfig(patch.toString())
            Prefs(this).language = "fa"
            p.edit().putInt("defaults", 1).apply()
            // (0.4.95, owner 2026-11-29: "from now on only the game's subtitles": once more for everyone, every area but
            // the subtitles off, also those a player turned on after 0.4.93)
            // (b196, owner 2026-12-06: "by default everything translated ticked": no more; the core turns every area on once)
            if (!p.getBoolean("lite_areas2", false)) {
                p.edit().putBoolean("lite_areas", true).putBoolean("lite_areas2", true).apply()
            }
            // 0.4.97 (owner 2026-12-04: "the subtitles and the mission written under them", as Windows 0.1.61): once,
            // GTA VI's objective line (bottom instructions) and the mission card on; off again stays the player's
            if (!p.getBoolean("objectives_on", false)) {
                areasOn(setOf("instructions", "mission_card"))
                p.edit().putBoolean("objectives_on", true).apply()
            }
        } catch (e: Exception) {
            android.util.Log.w("App", "gamefa defaults", e)
        }
    }

    /**
     * 0.4.93 (owner 2026-11-28: "by default only the game's subtitles; SMS is a side thing, whoever wants it turns it
     * on"; dubstat: each read of the 7 areas ~1.2 s on a phone, the subtitles 1.5-6 s late): once, the phone's
     * messages, the notices, the car card and the mission card are switched off in every GTA VI profile.
     */
    private fun subtitlesOnly() {
        val c = org.json.JSONObject(core.configJson())
        fun objs(a: org.json.JSONArray?) = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        // (0.4.95: every area but the subtitles, not only GameAreas.GAME: the help and instructions too)
        val extra = (objs(c.optJSONArray("builtins")) + objs(c.optJSONArray("profiles"))).flatMap { p -> objs(p.optJSONArray("areas")).map { it.optString("id") } }
            .plus(app.vitranslator.phone.core.GameAreas.GAME).plus(objs(c.optJSONArray("areas")).map { it.optString("id") })
            .filter { it.isNotEmpty() && it != "subtitles" }.toSet()
        fun off(a: org.json.JSONArray?) = objs(a).forEach { if (it.optString("id") in extra) it.put("enabled", false) }
        val shown = c.optJSONObject("shown") ?: org.json.JSONObject()
        for (p in objs(c.optJSONArray("builtins")) + objs(c.optJSONArray("profiles"))) {
            if (p.optString("id") != "gta6" && p.optString("game") != "gta6") continue
            val s = shown.optJSONObject(p.optString("id")) ?: org.json.JSONObject().also { shown.put(p.optString("id"), it) }
            val areas = s.optJSONObject("areas") ?: org.json.JSONObject().also { s.put("areas", it) }
            for (id in extra) areas.put(id, false)
        }
        val profiles = c.optJSONArray("profiles") ?: org.json.JSONArray()
        objs(profiles).forEach { off(it.optJSONArray("areas")) }
        val cur = c.optJSONArray("areas") ?: org.json.JSONArray()
        off(cur)
        core.updateConfig(org.json.JSONObject().put("shown", shown).put("profiles", profiles).put("areas", cur).toString())
    }

    /** Turns [ids] on in every GTA VI profile (the player's show/hide and their own profiles), as [subtitlesOnly] turns off. */
    private fun areasOn(ids: Set<String>) {
        val c = org.json.JSONObject(core.configJson())
        fun objs(a: org.json.JSONArray?) = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        fun on(a: org.json.JSONArray?) = objs(a).forEach { if (it.optString("id") in ids) it.put("enabled", true) }
        val shown = c.optJSONObject("shown") ?: org.json.JSONObject()
        for (p in objs(c.optJSONArray("builtins")) + objs(c.optJSONArray("profiles"))) {
            if (p.optString("id") != "gta6" && p.optString("game") != "gta6") continue
            val s = shown.optJSONObject(p.optString("id")) ?: org.json.JSONObject().also { shown.put(p.optString("id"), it) }
            val areas = s.optJSONObject("areas") ?: org.json.JSONObject().also { s.put("areas", it) }
            for (id in ids) areas.put(id, true)
        }
        val profiles = c.optJSONArray("profiles") ?: org.json.JSONArray()
        objs(profiles).filter { it.optString("game") == "gta6" }.forEach { on(it.optJSONArray("areas")) }
        val cur = c.optJSONArray("areas") ?: org.json.JSONArray()
        if (c.optString("profile") == "gta6" || allGta(c)) on(cur)
        core.updateConfig(org.json.JSONObject().put("shown", shown).put("profiles", profiles).put("areas", cur).toString())
    }

    private fun allGta(c: org.json.JSONObject): Boolean {
        val id = c.optString("profile")
        val a = c.optJSONArray("profiles") ?: return false
        return (0 until a.length()).any { a.optJSONObject(it)?.let { p -> p.optString("id") == id && p.optString("game") == "gta6" } == true }
    }

    /** Is one of our own pages in front? (0.6.91: the phone's own screen is read only while another app is) */
    private object Front : ActivityLifecycleCallbacks {
        private var n = 0
        override fun onActivityStarted(a: android.app.Activity) {
            n++
            inFront = true
        }

        override fun onActivityStopped(a: android.app.Activity) {
            n = (n - 1).coerceAtLeast(0)
            inFront = n > 0
        }

        override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
        override fun onActivityResumed(a: android.app.Activity) {}
        override fun onActivityPaused(a: android.app.Activity) {}
        override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
        override fun onActivityDestroyed(a: android.app.Activity) {}
    }

    companion object {
        @Volatile
        var inFront = false
            private set

        /** The translation core (the real one when this build has it, else the stand-in). */
        lateinit var core: Core
            private set

        /** Reading the game, while translating (TranslateService sets it). */
        @Volatile
        var reader: Reader? = null

        /** The Remote Play stream's numbers, while it runs with the stream line on (stream_stats). */
        @Volatile
        var streamStats: app.vitranslator.phone.read.StreamStats? = null
    }
}
