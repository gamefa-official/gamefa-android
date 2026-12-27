package app.vitranslator.phone.core

import android.content.Context
import android.os.Build
import android.provider.Settings
import app.vitranslator.core.Engine
import app.vitranslator.core.EngineListener
import app.vitranslator.core.OcrWord
import app.vitranslator.core.PairException
import app.vitranslator.core.TextRecognizer
import app.vitranslator.core.TranslatedLine
import app.vitranslator.core.coreVersion
import org.json.JSONObject
import app.vitranslator.core.CoreException as FfiCoreException
import app.vitranslator.core.languages as coreLanguages

/**
 * The shared Rust core (libvi_translator_ffi.so, through its UniFFI bindings in
 * app.vitranslator.core): the same reading, translating and TV page as the desktop app.
 * Its settings, translation memory and connected TVs live in the app's files.
 */
class RustCore(context: Context, recognizer: Recognizer) : Core {
    private val ctx = context.applicationContext

    @Volatile
    private var listener: CoreListener? = null

    /** each area's translation on screen now: set by each one, removed by the core's empty one when the text goes */
    private val shown = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val engine = Engine(
        ctx.filesDir.resolve("vit").path,
        ctx.filesDir.resolve("vit-db").path,
        object : TextRecognizer {
            override fun recognize(bgra: ByteArray, width: UInt, height: UInt): List<OcrWord> =
                recognizer.recognize(bgra, width.toInt(), height.toInt()).map {
                    OcrWord(it.line.toUInt(), it.text, it.left.toDouble(), it.top.toDouble(), (it.right - it.left).toDouble(), (it.bottom - it.top).toDouble())
                }

            // (0: the core's default, 2600 px)
            override fun maxDimension(): UInt = 0u
        },
        object : EngineListener {
            override fun onTranslation(line: TranslatedLine) {
                if (line.area.isNotEmpty()) {
                    // (an empty one: the area's text left the screen; an error keeps what was shown)
                    if (line.en.isEmpty() && line.text.isEmpty()) shown.remove(line.area)
                    else if (line.text.isNotEmpty()) shown[line.area] = line.text
                }
                listener?.linesChanged()
            }

            override fun onScreen(layoutJson: String?) {}

            override fun onStatus(message: String) {
                listener?.status(message)
            }

            override fun onEvent(name: String, json: String) {}
        },
    )

    init {
        // the free local translator ("local"): Google's on-device translation
        app.vitranslator.core.setDeviceTranslator(app.vitranslator.phone.run.MlTranslate.device)
    }

    override val name: String = "vi-translator-core ${coreVersion()}"

    override fun games(): List<Game> = engine.games().map { Game(it.id, it.name) }

    override fun languages(): List<Language> = coreLanguages().map { Language(it.code, it.native.ifEmpty { it.name }, it.rtl, it.name) }

    override fun prepare(game: String, language: String) {
        shown.clear()
        try {
            engine.prepare(game, language)
        } catch (e: FfiCoreException) {
            throw CoreException((e as? FfiCoreException.Failed)?.reason ?: e.message ?: e.toString())
        }
    }

    /** the frame handed to the core from here: native memory, kept and reused (frames are read one at a time) */
    private var frameBuf: java.nio.ByteBuffer? = null

    override fun processFrame(rgba: ByteArray, width: Int, height: Int): Long {
        // (handed as a ByteArray the bridge copied the 8 MB of a 1080p frame a byte at a time, ~50 ms: in native memory
        // the core takes it in one copy)
        val buf = frameBuf?.takeIf { it.capacity() >= rgba.size } ?: java.nio.ByteBuffer.allocateDirect(rgba.size).also { frameBuf = it }
        buf.clear()
        buf.put(rgba, 0, rgba.size)
        val address = com.sun.jna.Pointer.nativeValue(com.sun.jna.Native.getDirectBufferPointer(buf))
        return engine.processFrameAt(address.toULong(), rgba.size.toULong(), width.toUInt(), height.toUInt()).toLong()
    }

    override fun noPicture() {
        engine.noPicture()
    }

    override fun onScreen(): Map<String, String> = HashMap(shown)

    override fun lines(max: Int): List<Line> =
        engine.recentLines(max.toUInt()).map { Line(it.id.toLong(), it.area, it.en, it.text, it.atMs.toLong()) }

    override fun setListener(listener: CoreListener?) {
        this.listener = listener
    }

    override fun service(): Pair<Service, String> {
        val cfg = JSONObject(engine.configJson())
        val s = Service.entries.firstOrNull { it.engine == cfg.optString("engine") } ?: Service.MEMORY
        return s to (s.keyName?.let { cfg.optString(it) } ?: "")
    }

    override fun setService(service: Service, key: String) {
        val patch = JSONObject().put("engine", service.engine)
        if (service.keyName != null) patch.put(service.keyName, key.trim())
        engine.updateConfig(patch.toString())
    }

    override fun configJson(): String = engine.configJson()

    override fun adoptStreamResolutions(ps5: Int, xbox: Int) {
        engine.adoptStreamResolutions(ps5.coerceAtLeast(0).toUInt(), xbox.coerceAtLeast(0).toUInt())
    }

    override fun updateConfig(patch: String) {
        try {
            engine.updateConfig(patch)
        } catch (e: FfiCoreException) {
            throw CoreException((e as? FfiCoreException.Failed)?.reason ?: e.message ?: e.toString())
        }
    }

    override fun memoryStatsJson(): String = engine.memoryStatsJson()

    override fun memoryClear(): Boolean {
        engine.memoryClear()
        return true
    }

    override fun pageOptions(game: String): String = engine.pageOptions(game)

    override fun screenJson(): String = engine.screenJson()

    override fun overlayJson(): String = engine.overlayStateJson()

    override fun takeSnapshot(rgba: ByteArray, width: Int, height: Int): String = try {
        engine.takeSnapshot(rgba, width.toUInt(), height.toUInt())
    } catch (e: FfiCoreException) {
        throw CoreException((e as? FfiCoreException.Failed)?.reason ?: e.message ?: e.toString())
    }

    override fun lanInfo(): String = engine.lanInfo()

    override fun localViewerUrl(): String? = engine.localViewerUrl()

    override fun fontList(): List<String> = engine.fontList()

    override fun perfJson(): String = engine.perfJson()

    override val coreVersion: String = coreVersion()

    /**
     * 0.6.42 (support #1448, #1452: "Address already in use (os error 98)", then "this phone isn't on a home network" for the
     * TV's right code): another app on the phone may hold the usual port (VI Translator, Gamefa's test app, or this app's last
     * process still closing). Then the next free one, kept for the next starts too: the TV remembers it with the phone's address.
     */
    override fun startServer(): Int {
        val p = ctx.getSharedPreferences("gamefa", Context.MODE_PRIVATE)
        var why: Exception? = null
        val tvs = try {
            engine.listTvs().isNotEmpty()
        } catch (e: Exception) {
            true
        }
        for ((i, port) in ports(p.getInt("tv_port", PORT), tvs).withIndex()) {
            for (again in 0 until if (i == 0) 3 else 1) {
                try {
                    val got = engine.startTvServer(port.toUShort()).toInt()
                    if (got != p.getInt("tv_port", PORT)) p.edit().putInt("tv_port", got).apply()
                    if (got != PORT) android.util.Log.i("App", "TV page on port $got")
                    return got
                } catch (e: Exception) {
                    why = e
                    if (i == 0 && again < 2) Thread.sleep(400)
                }
            }
        }
        throw why ?: IllegalStateException("no port")
    }

    override fun stopServer() {
        engine.stopTvServer()
    }

    override fun findTvs(): List<Tv> = engine.findTvs().filter { !it.connected }.map { Tv(it.id, it.name, it.address) }

    override fun pairTv(address: String, code: String): PairResult = try {
        // (the TV page not up yet: once more before the TV is told where it is)
        try {
            startServer()
        } catch (e: Exception) {
            android.util.Log.w("App", "the TV page before pairing", e)
        }
        engine.pairTv(address.trim(), code.trim(), deviceName())
        PairResult.OK
    } catch (e: PairException.WrongCode) {
        PairResult.WRONG_CODE
    } catch (e: PairException.TooMany) {
        PairResult.NEW_CODE
    } catch (e: PairException.NotSharing) {
        PairResult.NOT_SHARING
    } catch (e: PairException) {
        PairResult.UNREACHABLE
    }

    override fun pairedTvs(): List<Tv> = engine.listTvs().map { Tv(it.id, it.name, "", it.online, it.on) }

    override fun setTvOn(id: String, on: Boolean): Boolean = engine.setTvOn(id, on)

    override fun tvSpeaks(): Boolean = engine.tvVoiceReady()

    override fun tvSoon(files: List<String>) = engine.tvVoicesSoon(files)

    override fun sayOnTv(file: String, speed: Float): Long = engine.sayOnTv(file, speed).toLong()

    override fun tvTook(n: Long): Boolean = engine.tvVoiceTaken(n.toULong())

    override fun forgetTv(id: String) {
        engine.removeTv(id)
    }

    private fun deviceName(): String {
        val n = try {
            Settings.Global.getString(ctx.contentResolver, Settings.Global.DEVICE_NAME)
        } catch (e: RuntimeException) {
            null
        }
        return (n?.trim()?.takeIf { it.isNotEmpty() } ?: Build.MODEL).take(60)
    }

    companion object {
        /** the TV page's port, as the desktop app's */
        const val PORT = 8791

        /** the port the TV page was last served at (its usual one until then) */
        fun port(ctx: Context): Int = ctx.getSharedPreferences("gamefa", Context.MODE_PRIVATE).getInt("tv_port", PORT)

        /**
         * the ports to try for the TV page. With a TV connected the one used last time goes first: the TV remembers it.
         * With none (#1595) the usual one: a Samsung TV looks for the phone at that port only, so a phone that once had
         * to take another (VI Translator open at the time) was never found by it again.
         */
        internal fun ports(last: Int, tvs: Boolean): List<Int> =
            (if (tvs) listOf(last, PORT, 8795, 8796, 8797) else listOf(PORT, last, 8795, 8796, 8797)).distinct()
    }

    /** Debug builds: the game's pages script on every frame in [dir], with ML Kit or PaddleOCR for the pages' text (the core's read_pages_folder). */
    fun readPagesFolder(dir: String, paddle: Boolean, fresh: Boolean): String = engine.readPagesFolder(dir, paddle, fresh)
}
