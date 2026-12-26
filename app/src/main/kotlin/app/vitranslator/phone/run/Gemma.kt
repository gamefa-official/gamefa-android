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
        sp(ctx).edit().putBoolean("gemma_try", true).commit()
        try {
            Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
            // (~790 MB it writes the first time and reads after: not in the app's cache, which is kept small (Storage))
            val cache = File(dir(ctx), "cache").apply { mkdirs() }
            val e = Engine(EngineConfig(modelPath = file(ctx).path, backend = Backend.CPU(), maxNumTokens = 768, cacheDir = cache.path))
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
            say("What is this?")
            loaded = true
            problem = ""
            loadMs = System.currentTimeMillis() - t0
            lastUse = System.currentTimeMillis()
            hand.schedule({ idle(ctx) }, IDLE_MS, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            Log.w(TAG, "load", t)
            problem = (t.message ?: t.javaClass.simpleName).take(200)
            retryAt = System.currentTimeMillis() + 600_000
            letGo()
        } finally {
            sp(ctx).edit().remove("gemma_try").commit()
        }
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
            val first = ms == 0L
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
