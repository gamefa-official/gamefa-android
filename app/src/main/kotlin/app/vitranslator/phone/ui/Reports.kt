package app.vitranslator.phone.ui

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.Application
import android.content.Context
import android.os.Build
import app.vitranslator.phone.App
import app.vitranslator.phone.BuildConfig
import app.vitranslator.phone.run.Live
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * gamefa (owner 2026-11-21: "the app closes itself"): problem reports to gamefa's server
 * (gtr POST /report, kept as files on the server for diagnosis). Sent by itself on the next start after
 * a crash - a Java crash written by the uncaught-exception handler, or a native crash / ANR / kill
 * that Android 11+ records (ApplicationExitInfo, with the native tombstone's trace when it has one) -
 * and with every «پیام به پشتیبانی» (the report-only button went in 0.4.84). Each carries the app's version, the phone, the last lines of
 * this app's own log and of Remote Play's (chiaki.log). No passwords or messages are read.
 */
object Reports {
    private fun crashFile(ctx: Context) = File(ctx.filesDir, "crash.txt")

    /**
     * owner 2026-11-22 ("what are the crashes?"): 21 closes were "isn't responding" (exit reason 6) and Android
     * kept no trace of them. A watchdog: the main thread is asked to answer every second; stuck 4 s, its stack
     * goes into the crash file and is sent with the next start's report.
     */
    private fun watchdog(app: Application) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        // 0.4.44 (owner 2026-11-22: "look at the crashes"): the reports said "stuck 505 s" with the main thread idle -
        // Android had frozen the whole app in the background (or the phone slept): no thread ran, and on waking the
        // watchdog saw a long gap. Now each second it asks the main thread to answer; a second in which the watchdog
        // itself slept far too long is a freeze, not a hang, and starts the count again. Stuck = the seconds, all
        // awake, in which the main thread did not answer.
        val answered = java.util.concurrent.atomic.AtomicInteger(0)
        Thread {
            var told = false
            var seq = 0
            var stuck = 0L
            while (true) {
                seq++
                val mine = seq
                main.post { answered.set(mine) }
                val t0 = android.os.SystemClock.uptimeMillis()
                try {
                    Thread.sleep(1000)
                } catch (e: InterruptedException) {
                    return@Thread
                }
                val dt = android.os.SystemClock.uptimeMillis() - t0
                if (dt > 3000) {
                    stuck = 0
                    told = false
                    continue
                }
                if (answered.get() >= mine) {
                    stuck = 0
                    told = false
                    continue
                }
                stuck += dt
                if (stuck > 5000 && !told) {
                    told = true
                    // 0.6.25 (reports "stuck" with the main thread idle in nativePollOnce, or in HardwareRenderer.setStopped):
                    // with the screen off (no vsync: the drawing waits, so does the queue behind it) or the app in the
                    // background, nobody waited on it - not a hang the player saw. A real "isn't responding" still comes
                    // through Android's own exit record (REASON_ANR) with its trace.
                    if (!seen(app)) continue
                    try {
                        val st = android.os.Looper.getMainLooper().thread.stackTrace.take(40).joinToString("\n\tat ")
                        crashFile(app).appendText("Main thread stuck ${stuck / 1000} s at ${java.util.Date()} (v${BuildConfig.VERSION_NAME}):\n\tat $st\n\n")
                    } catch (e: Exception) {
                        // nothing to write with
                    }
                }
            }
        }.apply {
            isDaemon = true
            name = "gfa-watchdog"
        }.start()
    }

    /** the screen on and this app in front of the player */
    private fun seen(app: Application): Boolean = try {
        val pm = app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val me = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(me)
        pm.isInteractive && me.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    } catch (e: Exception) {
        true
    }

    /**
     * 0.4.44: the processes that ran this app's own start (their pids), so an "isn't responding" exit of a process that
     * never did - Samsung's SPEG starts apps ahead of time and kills them, logged as an ANR "user request after error"
     * within a second, no dialog seen - is not reported as a crash
     */
    private fun markStarted(app: Application) {
        val p = app.getSharedPreferences("gamefa", Context.MODE_PRIVATE)
        val pids = (p.getString("pids", "") ?: "").split(',').filter { it.isNotBlank() }.takeLast(19) + android.os.Process.myPid().toString()
        p.edit().putString("pids", pids.joinToString(",")).apply()
    }

    fun install(app: Application) {
        markStarted(app)
        watchdog(app)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                crashFile(app).writeText("Java crash in thread ${t.name} at ${java.util.Date()} (v${BuildConfig.VERSION_NAME})\n" + android.util.Log.getStackTraceString(e))
            } catch (x: Exception) {
                // nothing more can be done here
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** On start: anything that went wrong last time goes to the server, once. */
    fun onStart(ctx: Context) {
        Thread {
            try {
                pending(ctx)
            } catch (e: Exception) {
                android.util.Log.w("Reports", "pending", e)
            }
        }.start()
    }

    private fun pending(ctx: Context) {
        val out = StringBuilder()
        val f = crashFile(ctx)
        // 0.4.50 (owner 2026-11-22: "crashes only for the last version; who hasn't updated, we don't follow"): what this
        // very version wrote - a crash an older version wrote before the update is not sent
        if (f.exists()) {
            val mine = "(v${BuildConfig.VERSION_NAME})"
            val blocks = Regex("(?m)^(?=Main thread stuck |Java crash in thread )").split(f.readText()).filter { it.isNotBlank() }
            val keep = blocks.filter { b -> b.lineSequence().first().contains(mine) }
            if (keep.isNotEmpty()) out.append(keep.joinToString("").take(40_000)).append("\n\n")
        }
        val updated = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime
        } catch (e: Exception) {
            0L
        }
        val p = ctx.getSharedPreferences("gamefa", Context.MODE_PRIVATE)
        var seen = p.getLong("exit_seen", 0)
        if (Build.VERSION.SDK_INT >= 30) {
            val am = ctx.getSystemService(ActivityManager::class.java)
            val bad = setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
            val list = am?.getHistoricalProcessExitReasons(ctx.packageName, 0, 5) ?: emptyList()
            val started = (p.getString("pids", "") ?: "").split(',').toSet()
            for (x in list.sortedBy { it.timestamp }) {
                if (x.timestamp <= seen) continue
                seen = maxOf(seen, x.timestamp)
                if (x.reason !in bad) continue
                // (an exit before this version was installed was an older version's)
                if (x.timestamp < updated) continue
                // (an ANR of a process this app never started in: Samsung's start-ahead, nothing the player saw)
                if (x.reason == ApplicationExitInfo.REASON_ANR && x.pid.toString() !in started) continue
                out.append("Exit: reason=${x.reason} status=${x.status} at ${java.util.Date(x.timestamp)} process=${x.processName}\n${x.description ?: ""}\n")
                if (Build.VERSION.SDK_INT >= 31) {
                    try {
                        x.traceInputStream?.use { s -> out.append(String(s.readBytes().let { b -> b.copyOf(minOf(b.size, 40_000)) })).append("\n") }
                    } catch (e: Exception) {
                        // no trace kept
                    }
                }
            }
            p.edit().putLong("exit_seen", seen).apply()
        }
        if (out.isEmpty()) {
            f.delete()
            return
        }
        if (send(ctx, "crash", out.toString()) != null) f.delete()
    }

    /** 0.6.66: how the app's last runs ended, a memory kill too: Android's reason, status, importance and memory (MB) */
    private fun exits(ctx: Context): String = if (Build.VERSION.SDK_INT < 30) "not told before Android 11" else try {
        ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(ctx.packageName, 0, 5).joinToString(" | ") { x ->
            "${java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(x.timestamp))} reason=${x.reason} status=${x.status} importance=${x.importance} pss=${x.pss / 1024} ${(x.description ?: "").take(60)}".trim()
        }.ifEmpty { "none" }
    } catch (e: Exception) {
        "? " + e.javaClass.simpleName
    }

    /** 0.4.97 (owner 2026-12-04: "when the support message is sent, a message on the screen: sent successfully"): a window in the middle of the screen */
    fun sentDialog(ctx: Context, id: String?) {
        try {
            android.app.AlertDialog.Builder(ctx)
                .setTitle(if (id != null) "✓ ارسال شد" else "ارسال نشد")
                .setMessage(if (id != null) "پیام شما با موفقیت به پشتیبانی گیمفا ارسال شد.\nجواب در «پیام به پشتیبانی» › «تاریخچهٔ جواب‌های پشتیبانی» می‌آید.\n\nکد پیگیری: $id"
                            else "پیام ارسال نشد. اینترنت را بررسی کنید و دوباره «ارسال به پشتیبانی» را بزنید.")
                .setPositiveButton("باشه", null)
                .show()
        } catch (_: Exception) {
            // (the screen closed meanwhile)
        }
    }

    /** A support message (and, before 0.4.84, the report-only button): the state now and the recent logs. [done] gets the report's id or null. */
    fun manual(ctx: Context, note: String, message: String = "", done: (String?) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            val s = StringBuilder()
            s.append("Note: ").append(note).append('\n')
            s.append("Live: ${Live.state} ${Live.detail ?: ""}\n")
            s.append("Core status: ${Gamefa.coreStatus ?: ""}\n")
            Remote.report?.let { r -> s.append("TV app: ").append(r(ctx)).append('\n') }
            for (c in Setup.checks(ctx)) s.append(if (c.ok) "OK   " else "FAIL ").append(c.title).append('\n')
            app.vitranslator.phone.run.Offline.packGame.let { g ->
                s.append("Offline mode: ").append(app.vitranslator.phone.run.Offline.isOffline(ctx)).append(", game ").append(g).append(", chosen ").append(app.vitranslator.phone.run.Packs.choice(ctx, g).toString())
                    .append(", by itself ").append(app.vitranslator.phone.run.Packs.auto(ctx)).append(", packs of ").append(app.vitranslator.phone.run.Packs.all(ctx).keys.joinToString(",")).append('\n')
            }
            // 0.6.0 b190 (#416, owner 2026-12-06: testgamefa connected, no subtitles, nothing in the live list): what the core
            // read last in each area, its game, language, service and the areas on (no keys)
            try {
                s.append("Core perf: ").append(App.core.perfJson().take(3000)).append('\n')
                val c = org.json.JSONObject(App.core.configJson())
                s.append("Core: profile=").append(c.optString("profile")).append(" lang=").append(c.optString("target_lang"))
                    .append(" engine=").append(c.optString("engine")).append(" url=").append(c.optString("libre_url"))
                    .append(" key=").append(if (c.optString("libre_key").isNotEmpty()) "set" else "none").append('\n')
                val arr = c.optJSONArray("areas")
                val areas = (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it) }
                    .joinToString(" ") { a -> "${a.optString("id")}${if (a.optBoolean("enabled")) "+" else "-"}@${a.optDouble("x")},${a.optDouble("y")},${a.optDouble("w")},${a.optDouble("h")}" }
                s.append("Areas: ").append(areas).append('\n')
            } catch (e: Exception) {
                s.append("Core: ? ").append(e.javaClass.simpleName).append(' ').append(e.message?.take(200)).append('\n')
            }
            // 0.6.5: what support had to guess before: this phone's registration, the Xbox player used, the dub
            s.append("Phone key: ").append(app.vitranslator.phone.run.DevKey.problem.ifEmpty { "ok/none" }).append('\n')
            // 0.6.26 (owner 2026-12-19: a Samsung A70's offline pack): the registration and every whole-pack try in detail
            s.append("Subscription: ").append(app.vitranslator.phone.run.Sub.line(ctx)).append('\n')
            s.append("DNS: ").append(GamefaDns.line()).append('\n')
            s.append("Server: ").append(app.vitranslator.phone.Gtr.choice).append(" now=").append(app.vitranslator.phone.Gtr.url).append(" ms=").append(app.vitranslator.phone.Gtr.ms.toString()).append('\n')
            s.append("Phone key detail: ").append(app.vitranslator.phone.run.DevKey.detail.ifEmpty { "-" }).append('\n')
            app.vitranslator.phone.run.Offline.let { o ->
                s.append("Offline full: ").append(if (o.fullRefused.isNotEmpty()) "refused (" + o.fullRefused.take(160) + ")" else "ok/none")
                    .append(if (o.lowRoom) ", low room" else "").append(o.fullLog.ifEmpty { ctx.getSharedPreferences("gamefa", 0).getString("full_log", "").orEmpty().ifEmpty { " | not tried yet" } }).append('\n')
            }
            s.append("Console: ").append(app.vitranslator.phone.Prefs(ctx).console).append(if (app.vitranslator.phone.Prefs(ctx).xboxWebPlayer) " (xbox web)" else " (xbox own)").append('\n')
            s.append("Phone screen: ").append(app.vitranslator.phone.run.TranslateService.screenState).append(", over other apps ").append(if (app.vitranslator.phone.run.ScreenSource.canFloat(ctx)) "allowed" else "NOT allowed").append(", place ").append(app.vitranslator.phone.run.FloatSub.get(ctx)).append('\n')
            // 0.6.52 (#1545): how far the Microsoft sign-in came
            s.append("Xbox sign-in: ").append(if (app.vitranslator.phone.xbox.XboxAuth.signedIn(ctx)) "yes" else "no").append(", ").append(app.vitranslator.phone.xbox.XboxAuth.log.ifEmpty { "not tried since the start" }).append('\n')
            s.append("Beta updates: ").append(About.betaLine(ctx)).append('\n')
            s.append("Last exits: ").append(exits(ctx)).append('\n')
            s.append("Phone translation: ").append(app.vitranslator.phone.run.PhoneTr.report(ctx)).append('\n')
            s.append("Game help: ").append(GameHelp.last).append('\n')
            s.append("Snapshot: ").append(Snaps.last).append('\n')
            s.append("Clip: ").append(app.vitranslator.phone.run.Clip.report(ctx)).append('\n')
            s.append("Text reader: ").append(app.vitranslator.phone.read.OcrCpu.state).append('\n')
            s.append("Xbox way: ").append(app.vitranslator.phone.xbox.XboxAuth.way()).append('\n')
            s.append("Xbox stream: ").append(app.vitranslator.phone.xbox.XboxStream.log.ifEmpty { "not tried since the start" })
                .append(" | in front: ").append(app.vitranslator.phone.run.Live.xboxCheck ?: "not asked").append(if (app.vitranslator.phone.run.Live.xboxHome) ", waits for a game" else "").append('\n')
            s.append("Site login: ").append(SiteLogin.last).append(if (SiteLogin.hasCookie()) ", cookie kept" else ", no cookie").append('\n')
            s.append("Phone network: ").append(app.vitranslator.phone.run.NetLog.text()).append('\n')
            s.append("TLS: ").append(app.vitranslator.phone.Tls.state).append('\n')
            s.append("PlayStation: ").append(app.vitranslator.phone.ps.Ps5.word).append('\n')
            s.append("PS5 search: ").append(app.vitranslator.phone.run.TranslateService.searchLog).append('\n')
            for (l in app.vitranslator.phone.ps.Ps5.linkLog) s.append("PS5 link: ").append(l).append('\n')
            s.append("PSN ID: ").append(if (ctx.getSharedPreferences("ps5", Context.MODE_PRIVATE).getString("online_id", "").isNullOrEmpty()) "none" else "set").append(", search: ").append(psnLog).append('\n')
            s.append("Dub: ").append(app.vitranslator.phone.run.Dub.status()).append('\n')
            s.append("Voices: ").append(app.vitranslator.phone.run.Dub.lastVoices()).append('\n')
            s.append("Packs: ").append(app.vitranslator.phone.run.Offline.packLog.ifEmpty { "not asked since the start" }).append(" (").append(app.vitranslator.phone.run.Offline.size).append(" lines)\n")
            for (a in app.vitranslator.phone.run.Offline.lastAsks) s.append("Ask: ").append(a).append('\n')
            // 0.5.16 (#357 #364 #368): the TVs paired with this phone and whether they show the translation, for TV questions
            try {
                val tvs = App.core.pairedTvs()
                // F234 (#1595): not 8791 = another app on the phone held it, and a Samsung TV finds the phone there only
                s.append("TV page port: ").append(app.vitranslator.phone.core.RustCore.port(ctx)).append('\n')
                s.append("TVs: ").append(tvs.size).append(if (tvShowing) " (showing)" else "").append('\n')
                for (t in tvs) s.append("TV: ").append(t.name).append(when (t.online) { true -> " online"; false -> " offline"; null -> "" }).append('\n')
            } catch (e: Exception) {
                s.append("TVs: ? ").append(e.javaClass.simpleName).append('\n')
            }
            for (l in TvWays.log.takeLast(60)) s.append("TV install: ").append(l).append('\n')
            val id = try {
                send(ctx, if (message.isNotEmpty()) "support" else "manual", s.toString(), message)
            } catch (e: Exception) {
                null
            }
            main.post { done(id) }
        }.start()
    }

    private fun logcat(): String = try {
        val p = Runtime.getRuntime().exec(// (0.6.6: without the phones' own window chatter, which left a few seconds of our own lines; a later "*:V" keeps the rest)
            arrayOf("logcat", "-d", "-t", "1500", "-v", "time", "InsetsSource:S", "InsetsController:S", "MIUIInput:S", "ViewRootImplStubImpl:S",
                "VRI[MainActivity]:S", "ViewRootImpl:S", "DecorViewImmersiveImpl:S", "ForceDarkHelperStubImpl:S", "BLASTBufferQueue:S",
                "BufferQueueConsumer:S", "SpannableStringBuilder:S", "OpenGLRenderer:S", "MiResource:S", "FilePhenotypeFlags:S", "*:V"))
        p.inputStream.bufferedReader().use { it.readText() }.takeLast(90_000)
    } catch (e: Exception) {
        "(logcat: ${e.message})"
    }

    private fun chiakiLog(ctx: Context): String = try {
        val f = File(ctx.cacheDir, "chiaki.log")
        if (f.exists()) app.vitranslator.phone.run.Storage.tail(f, 60_000).takeLast(250).joinToString("\n") else "(no chiaki.log)"
    } catch (e: Exception) {
        "(chiaki.log: ${e.message})"
    }

    /**
     * 0.5.6 (owner 2026-12-05, 32-bit phones): " · 32 بیتی · 3.7 GB" after the model, so the crashes of weak phones
     * show as such on the stats page.
     */
    fun phoneKind(ctx: Context): String {
        val bits = if (Build.SUPPORTED_64_BIT_ABIS.isEmpty()) " · 32 بیتی" else ""
        val mem = try {
            val mi = android.app.ActivityManager.MemoryInfo()
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mi)
            " · %.1f GB".format(java.util.Locale.US, mi.totalMem / 1073741824.0)
        } catch (e: Exception) {
            ""
        }
        return bits + mem
    }

    /** POST the report; its id, or null when it did not go. Blocking. */
    private fun send(ctx: Context, kind: String, text: String, message: String = ""): String? {
        val body = JSONObject()
            .put("kind", kind)
            .put("v", BuildConfig.VERSION_NAME)
            .put("device", Build.MANUFACTURER + " " + Build.MODEL + phoneKind(ctx))
            .put("android", Build.VERSION.SDK_INT)
            .put("key", Gamefa.token(ctx))
            .put("text", text)
            .put("message", message)
            .put("logcat", logcat())
            .put("chiaki", chiakiLog(ctx))
        // 0.6.18: the pictures and videos already on the server that go with this message
        if (message.isNotEmpty()) body.put("attach", org.json.JSONArray(Attach.items.mapNotNull { it.id }))
        val c = URL(app.vitranslator.phone.Gtr.url + "/report").openConnection() as HttpURLConnection
        return try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode == 200) JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optString("id") else null
        } finally {
            c.disconnect()
        }
    }
}
