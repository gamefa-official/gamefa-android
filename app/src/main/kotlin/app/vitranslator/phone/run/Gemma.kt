package app.vitranslator.phone.run

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * F246 (owner 2026-12-26: "the best and newest tool Google has; its size does not matter"): Google's newest open model for
 * phones, Gemma 4 E2B (Apache 2.0), run on the phone by Google's LiteRT-LM. ~2.5 GB once; 64-bit phones with 8 GB of memory.
 * 0.6.87 (owner 2026-12-29: "a phone that can should not be held back"): on the phone's graphics chip where that works, with the
 * model's own drafts (MTP): Google measured about twice the processor's speed. A phone where it fails, answers wrongly, closes the app or
 * is slower goes back to the processor by itself ([way], [strikes]); a new version of the app tries again.
 * It is loaded when first needed and let go some minutes after the last line, so a game that never needs it pays nothing.
 */
object Gemma {
    private const val TAG = "gfa-gemma"
    const val FILE = "gemma-4-E2B-it.litertlm"
    const val SIZE = 2481831936L
    const val SHA = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415"
    private val URLS = listOf(
        "https://dl.gamefa.com/user4/gamefa-app/$FILE",
        "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/$FILE",
    )
    const val MB = 2367
    /** let go when no line has needed it for this long */
    private const val IDLE_MS = 180_000L

    private const val ASK = "You translate video-game subtitles from English into natural, short, spoken Iranian Persian (Farsi). " +
        "The text was read from a screen and may have small reading mistakes: understand what was meant. Write names in Persian letters. " +
        "Use no obscene or sexual words. Reply with the Persian translation only."
    private val SHOTS = listOf(
        "Jason: Come on, we gotta go. Now!" to "جیسون: بیا، باید بریم. همین الان!",
        "I don't know what you're talkin' about." to "نمی‌دونم داری از چی حرف می‌زنی.",
        "What the hell was that?" to "این دیگه چی بود؟",
        "Go to the penthouse" to "به پنت‌هاوس بروید",
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences("gamefa", 0)
    private fun dir(ctx: Context) = File(ctx.noBackupFilesDir, "gemma")
    private fun file(ctx: Context) = File(dir(ctx), FILE)
    private fun part(ctx: Context) = File(dir(ctx), "$FILE.part")

    /** why this phone cannot run it (Persian), null when it can */
    fun cannot(sixtyFour: Boolean, ramMb: Long, crashed: Boolean): String? = when {
        !sixtyFour -> "این مدل فقط روی گوشی‌های ۶۴ بیتی کار می‌کند. «مدل سبک» روی گوشی شما کار می‌کند."
        ramMb < 6900 -> "این مدل گوشی با حداقل ۸ گیگابایت رم می‌خواهد. «مدل سبک» روی گوشی شما کار می‌کند."
        crashed -> "این مدل روی گوشی شما برنامه را بست، برای همین خاموش شد. «مدل سبک» کار می‌کند."
        else -> null
    }

    fun cannot(ctx: Context): String? = cannot("arm64-v8a" in Build.SUPPORTED_ABIS, ramMb(ctx), sp(ctx).getInt("gemma_crash", 0) >= 2)

    private fun ramMb(ctx: Context): Long = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem / 1048576

    fun here(ctx: Context): Boolean = file(ctx).length() == SIZE

    // ---------------------------------------------------------------- the download

    @Volatile var downloading = false
        private set
    @Volatile var got = 0L
        private set
    /** why it stopped (Persian), "" when it did not */
    @Volatile var stopped = ""
        private set
    @Volatile private var run = 0

    fun begun(ctx: Context) = part(ctx).length() > 0
    fun percent(ctx: Context): Int = ((if (downloading) got else part(ctx).length()) * 100 / SIZE).toInt().coerceIn(0, 100)
    /** MB it needs free now (what is left of it, what it writes the first time it is loaded, and some to spare) */
    fun needMb(ctx: Context): Int = ((SIZE - part(ctx).length()) / 1048576).toInt() + 1100

    /** Downloads it, on from where it was cut, and checks it. [done] on the download's thread. */
    fun download(ctx: Context, done: (Boolean) -> Unit) {
        if (downloading || here(ctx)) return done(here(ctx))
        if (Offline.freeMb(ctx) < needMb(ctx)) {
            stopped = "جای خالی گوشی کم است: حدود ${needMb(ctx)} مگابایت لازم است و گوشی ${Offline.freeMb(ctx)} مگابایت دارد. کمی جا خالی کنید و دوباره بزنید."
            return done(false)
        }
        downloading = true
        stopped = ""
        val mine = ++run
        val app = ctx.applicationContext
        Thread({
            var ok = false
            try {
                ok = fetch(app, mine)
            } catch (e: Exception) {
                Log.w(TAG, "download", e)
                if (stopped.isEmpty()) stopped = "دانلود قطع شد؛ اینترنت را بررسی کنید و «ادامهٔ دانلود» را بزنید. از همان‌جا ادامه می‌دهد."
            }
            if (mine == run) downloading = false
            done(ok)
        }, "gemma-download").start()
    }

    fun pause() {
        run++
        downloading = false
    }

    private fun fetch(ctx: Context, mine: Int): Boolean {
        dir(ctx).mkdirs()
        val p = part(ctx)
        var tries = 0
        while (mine == run) {
            if (p.length() > SIZE) p.delete()
            got = p.length()
            if (got == SIZE) {
                if (sha256(p) == SHA) return p.renameTo(file(ctx))
                p.delete()
                stopped = "فایل درست دانلود نشده بود؛ دوباره «دانلود» را بزنید."
                return false
            }
            try {
                val c = URL(URLS[tries % URLS.size]).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 15000
                    c.readTimeout = 30000
                    if (got > 0) c.setRequestProperty("Range", "bytes=$got-")
                    val code = c.responseCode
                    if (code != 206 && !(code == 200 && got == 0L)) throw java.io.IOException("HTTP $code")
                    FileOutputStream(p, got > 0).use { out ->
                        c.inputStream.use { inp ->
                            val buf = ByteArray(256 * 1024)
                            while (mine == run) {
                                val n = inp.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                got += n
                                tries = 0
                            }
                        }
                    }
                } finally {
                    c.disconnect()
                }
            } catch (e: java.io.IOException) {
                if (++tries >= 12) throw e
                Log.w(TAG, "download again: " + e.message)
                Thread.sleep(minOf(2000L * tries, 15000L))
            }
        }
        return false
    }

    private fun sha256(f: File): String {
        val d = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val b = ByteArray(1 shl 20)
            while (true) {
                val n = i.read(b)
                if (n < 0) break
                d.update(b, 0, n)
            }
        }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    fun delete(ctx: Context, done: () -> Unit = {}) {
        pause()
        val app = ctx.applicationContext
        hand.execute {
            letGo()
            dir(app).deleteRecursively()
            done()
        }
        sp(ctx).edit().remove("gemma_crash").remove("gemma_try").apply()
    }

    // ---------------------------------------------------------------- the graphics chip or the processor

    /** a line this quick needs no comparing with the processor */
    private const val FAST_MS = 900L
    /** the graphics chip is left alone from this many on */
    const val OFF = 2

    /** the graphics chip for the next load? [gpuMs], [cpuMs]: what a line took on each so far, 0: not known */
    fun way(strikes: Int, gpuMs: Long, cpuMs: Long): Boolean = when {
        strikes >= OFF -> false
        gpuMs <= FAST_MS -> true
        cpuMs == 0L -> false // (slow there: the processor is tried once, then the quicker of the two)
        else -> gpuMs <= cpuMs
    }

    /**
     * The app ended while the model was on the graphics chip: how far that counts against it. [reason]: ApplicationExitInfo's,
     * 0 when Android does not say; [loading]: it was being loaded, for [ms] (0: not known): minutes of it is a chip that hangs.
     * (Closed by the player, or by an update: nothing.)
     */
    fun strikes(before: Int, reason: Int, loading: Boolean, ms: Long = 0): Int = when {
        reason == 5 -> OFF // (a crash in native code)
        loading && (reason == 2 || reason == 6 || ms > 240_000) -> OFF // (killed by a signal, or no answer)
        loading && (reason == 0 || reason == 3) -> before + 1 // (not known, or short of memory)
        else -> before
    }

    /** is this the answer to "What is this?"; a chip that counts wrongly gives scraps */
    fun sane(fa: String): Boolean = fa.trim().length in 4..40 && "چی" in fa && fa.none { it in 'a'..'z' || it in 'A'..'Z' }

    /** what the model runs on now: "gpu+mtp", "gpu", "cpu", "" while it is not loaded */
    @Volatile var on = ""
        private set
    val gpu get() = on.startsWith("gpu")

    fun report(ctx: Context): String = "way=${on.ifEmpty { "-" }} gpu=${sp(ctx).getLong("gemma_ms_gpu", 0)}ms cpu=${sp(ctx).getLong("gemma_ms_cpu", 0)}ms strikes=${sp(ctx).getInt("gemma_gpu_strikes", 0)}" +
        sp(ctx).getString("gemma_gpu_why", "").orEmpty().let { if (it.isEmpty()) "" else " gpu problem: $it" }

    private fun leaveGpu(ctx: Context, why: String) {
        sp(ctx).edit().putInt("gemma_gpu_strikes", OFF).putString("gemma_gpu_why", why.take(200)).apply()
    }

    /** after a run that did not end by letting the model go: was it the graphics chip's fault? */
    private fun afterGpu(ctx: Context) {
        val s = sp(ctx)
        // (a new version of the app: from the beginning)
        val v = app.vitranslator.phone.BuildConfig.VERSION_NAME
        if (s.getString("gemma_gpu_v", "") != v) {
            s.edit().putString("gemma_gpu_v", v).remove("gemma_gpu_strikes").remove("gemma_gpu_plain").remove("gemma_gpu_why").remove("gemma_gpu_run").remove("gemma_gpu_loading").remove("gemma_ms_gpu").remove("gemma_ms_cpu").apply()
            return
        }
        val since = s.getLong("gemma_gpu_run", 0)
        if (since == 0L) return
        val loading = s.getBoolean("gemma_gpu_loading", false)
        val end = if (Build.VERSION.SDK_INT < 30) null else try {
            ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(ctx.packageName, 0, 10)
                .firstOrNull { it.processName == ctx.packageName && it.timestamp >= since }
        } catch (e: Exception) {
            null
        }
        val reason = if (Build.VERSION.SDK_INT < 30) 0 else end?.reason ?: 0
        val was = s.getInt("gemma_gpu_strikes", 0)
        val now = strikes(was, reason, loading, if (Build.VERSION.SDK_INT < 30 || end == null) 0 else end.timestamp - since)
        val e = s.edit().remove("gemma_gpu_run").remove("gemma_gpu_loading")
        if (now != was) e.putInt("gemma_gpu_strikes", now).putString("gemma_gpu_why", "closed the app, reason $reason${if (loading) ", loading" else ""}")
        e.apply()
    }

    // ---------------------------------------------------------------- the translation

    // (one thread for all of it: the model does one line at a time)
    private val hand = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "gemma").apply { isDaemon = true } }
    private var engine: Engine? = null
    private var base: Conversation? = null
    private var lastUse = 0L
    @Volatile var loaded = false
        private set
    @Volatile var loading = false
        private set
    /** the last lines' time, ms (0: none yet), and what went wrong last, for the report */
    @Volatile var ms = 0L
        private set
    @Volatile var lines = 0
        private set
    @Volatile var loadMs = 0L
        private set
    @Volatile var problem = ""
        private set
    /** a line is being translated now (F255: the next one is not kept waiting behind it) */
    @Volatile var busy = false
        private set
    @Volatile private var retryAt = 0L

    /** A last run that ended while the model was being loaded or used: the app was closed by it. Called once, at the app's start. */
    fun started(ctx: Context) {
        val s = sp(ctx)
        afterGpu(ctx)
        if (s.getBoolean("gemma_try", false)) s.edit().remove("gemma_try").putInt("gemma_crash", s.getInt("gemma_crash", 0) + 1).apply()
    }

    /** Loads it (some seconds), if it is here and may be. */
    fun warm(ctx: Context) {
        val app = ctx.applicationContext
        if (loaded || loading || System.currentTimeMillis() < retryAt || !here(app) || cannot(app) != null) return
        loading = true
        hand.execute {
            try {
                load(app)
            } finally {
                loading = false
            }
        }
    }

    private fun load(ctx: Context) {
        if (engine != null) return
        val m = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        // (a phone already short of memory closes the game's picture for it: the light one instead)
        if (m.lowMemory || m.availMem < 1800L * 1048576) {
            problem = "low memory: ${m.availMem / 1048576} MB free"
            retryAt = System.currentTimeMillis() + 60_000
            return
        }
        val t0 = System.currentTimeMillis()
        home = ctx
        val ways = if (way(sp(ctx).getInt("gemma_gpu_strikes", 0), sp(ctx).getLong("gemma_ms_gpu", 0), sp(ctx).getLong("gemma_ms_cpu", 0))) (if (sp(ctx).getBoolean("gemma_gpu_plain", false)) emptyList() else listOf("gpu+mtp")) + listOf("gpu", "cpu") else listOf("cpu")
        for (w in ways) try {
            open(ctx, w)
            val first = say("What is this?")
            check(w == "cpu" || sane(first)) { "answered: $first" }
            on = w
            loaded = true
            problem = ""
            ms = 0L
            since = 0
            loadMs = System.currentTimeMillis() - t0
            lastUse = System.currentTimeMillis()
            hand.schedule({ idle(ctx) }, IDLE_MS, TimeUnit.MILLISECONDS)
            break
        } catch (t: Throwable) {
            Log.w(TAG, "load $w", t)
            val why = (t.message ?: t.javaClass.simpleName).take(200)
            letGo()
            if (w == "gpu+mtp") sp(ctx).edit().putBoolean("gemma_gpu_plain", true).putString("gemma_gpu_why", "drafts: " + why).apply()
            if (w == "gpu") leaveGpu(ctx, why)
            if (w == "cpu") {
                problem = why
                retryAt = System.currentTimeMillis() + 600_000
            }
        } finally {
            sp(ctx).edit().remove("gemma_try").remove("gemma_gpu_loading").commit()
        }
    }

    /** the app's context while the model is loaded */
    @Volatile private var home: Context? = null
    /** the lines since it was loaded */
    private var since = 0

    @OptIn(ExperimentalApi::class)
    private fun open(ctx: Context, w: String) {
        val chip = w != "cpu"
        // (written before it is touched: a crash inside it takes the app along, and the next start must know)
        if (chip) sp(ctx).edit().putLong("gemma_gpu_run", System.currentTimeMillis()).putBoolean("gemma_gpu_loading", true).commit()
        else sp(ctx).edit().putBoolean("gemma_try", true).commit()
        Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
        ExperimentalFlags.enableSpeculativeDecoding = w == "gpu+mtp"
        // (~790 MB the processor's way writes the first time and reads after: not in the app's cache, which is kept small (Storage))
        val cache = File(dir(ctx), if (chip) "cache-gpu" else "cache").apply { mkdirs() }
        val e = Engine(EngineConfig(modelPath = file(ctx).path, backend = if (chip) Backend.GPU() else Backend.CPU(), maxNumTokens = 768, cacheDir = cache.path))
        engine = e
        e.initialize()
        // (what it is told, read once here; every line starts from a copy of it)
        base = e.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(ASK),
                initialMessages = SHOTS.flatMap { (en, fa) -> listOf(Message.user(en), Message.model(fa)) },
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0, seed = 0),
                prefillPrefaceOnInit = true, maxOutputToken = 120,
            ),
        )
    }

    /** a line took [ms] on average: kept for the next load, once there are enough of them */
    private fun timed(ctx: Context) {
        if (++since < 5 || since % 5 != 0) return
        sp(ctx).edit().putLong(if (gpu) "gemma_ms_gpu" else "gemma_ms_cpu", ms).apply()
        // (the graphics chip does it here: the processor's ~790 MB back to the phone)
        if (gpu && since == 20 && way(0, ms, 0)) File(dir(ctx), "cache").deleteRecursively()
    }

    private fun idle(ctx: Context) {
        if (engine == null) return
        val left = lastUse + IDLE_MS - System.currentTimeMillis()
        if (left <= 0) letGo() else hand.schedule({ idle(ctx) }, left + 500, TimeUnit.MILLISECONDS)
    }

    /** the game is over: its memory back to the phone */
    fun release() {
        if (loaded || loading) hand.execute { letGo() }
    }

    private fun letGo() {
        loaded = false
        for (c in listOf<AutoCloseable?>(base, engine)) try {
            c?.close()
        } catch (t: Throwable) {
            Log.w(TAG, "close", t)
        }
        base = null
        engine = null
        on = ""
        // (let go in peace: nothing for the next start to look into)
        home?.let { sp(it).edit().remove("gemma_gpu_run").apply() }
    }

    private fun say(en: String): String = base!!.clone().use { it.sendMessage(en).toString() }

    /** [en] in Persian as the model gave it, or null: not loaded (it is being loaded now), too late, or failed. */
    fun translate(ctx: Context, en: String, waitMs: Long): String? {
        if (!loaded) {
            warm(ctx)
            return null
        }
        val app = ctx.applicationContext
        val asked = System.currentTimeMillis()
        val f = hand.submit(Callable {
            // (its turn came too late: the next line's)
            if (base == null || System.currentTimeMillis() - asked > waitMs) return@Callable null
            val t0 = System.currentTimeMillis()
            // (a crash inside the model takes the app with it: seen at the next start)
            val first = ms == 0L && !gpu
            busy = true
            if (first) sp(app).edit().putBoolean("gemma_try", true).commit()
            try {
                say(en)
            } finally {
                busy = false
                if (first) sp(app).edit().remove("gemma_try").commit()
                lastUse = System.currentTimeMillis()
                val took = lastUse - t0
                ms = if (ms == 0L) took else (ms * 3 + took) / 4
                timed(app)
                if (++lines == 20) sp(app).edit().remove("gemma_crash").apply()
            }
        })
        return try {
            f.get(waitMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            null
        } catch (e: Exception) {
            problem = ((e.cause ?: e).message ?: e.javaClass.simpleName).take(200)
            null
        }
    }
}
