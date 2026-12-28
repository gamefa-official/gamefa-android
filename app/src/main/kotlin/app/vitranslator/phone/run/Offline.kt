package app.vitranslator.phone.run

import android.content.Context
import android.util.Log
import app.vitranslator.phone.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * gamefa (owner 2026-11-21: "offline translation, we have a delay"). Every Persian translation gamefa's
 * server knows for the game is kept on the phone (gtr GET /pack, refreshed every 30 minutes, a 304 when
 * nothing changed), and the translation core asks this small server on the phone itself
 * (http://127.0.0.1:8794/translate, the same LibreTranslate shape): a line someone has seen before is
 * answered at once with no internet; only new lines go on to app.gamefa.com, and their answers are kept.
 * Lines are found by the same key the server uses (Dub.key: sha1 of game|lang|norm(English)).
 */
object Offline {
    const val PORT = 8794
    val URL_LOCAL = "http://127.0.0.1:$PORT"
    /**
     * The dub voices (owner 2026-11-21: "use the game server, closer"): play.gamefa.com keeps a copy of
     * every voice (filled from Amsterdam within a minute of its making); app.gamefa.com when it fails.
     */
    // (0.4.79: the second one is gamefa's server as it is now - app.diginoy.com while app.gamefa.com does not answer)
    // (owner 2026-12-07: gamefa.com out of the app): app.diginoy.com first, play.gamefa.com when it fails
    val AUDIO get() = listOf(app.vitranslator.phone.Gtr.url + "/audio/", "https://play.gamefa.com/gtr/audio/")
    private const val TAG = "Offline"
    private val lines = ConcurrentHashMap<String, String>()
    /**
     * gtr 0.17.0 (owner 2026-11-22: "no speaker names: no dub, unless the server knows who says the line"): a
     * sentence's key (no name) -> the voice of the one speaker the server has seen saying it
     */

    /**
     * gtr 0.19.0 (owner 2026-11-22: "the dub and the subtitles clean"): a line whose Persian the server's check
     * corrected has its voice made again; its revision -> the phone drops the voice it kept, and asks for
     * <k>.m4a?r=<rev> (a new address, so no cache on the way hands back the old voice)
     */
    private fun rev(k: String): Int = gtrRow("SELECT r FROM t WHERE h=?", k) { it.getInt(0) } ?: 0

    /** a line's voice at [base] (play.gamefa.com or app.gamefa.com), at its revision */
    fun audioUrl(base: String, k: String): String = base + k + ".m4a" + (rev(k).takeIf { it > 0 }?.let { "?r=$it" }
        // (0.4.71: gtr 0.30.2 cut the voices' silence, same names: a new address, so no cache on the way hands back the old)
        ?: voiceRev.takeIf { it >= 4 }?.let { "?v=$it" } ?: "")

    /** the server's voice_rev (the pack's), for [audioUrl] */
    @Volatile
    var voiceRev = 0

    /** the voice for a line read without its speaker's name, when the server knows who says it */
    fun voiceFor(k: String): String? = gtrRow("SELECT k FROM v WHERE h=?", k) { it.getString(0) }

    /** the lines whose dub /dub said the server has, since the start (the pack's own are in its database) */
    private val audio: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private lateinit var audioDir: File
    @Volatile
    private var version = ""
    @Volatile
    private var started = false
    private val pool = Executors.newCachedThreadPool()
    private lateinit var file: File

    /** how many translations are on the phone (for the screens) */
    val size get() = lines.size + gtrLines + viLines

    /**
     * 0.5.0 (crashes 2026-12-05: OutOfMemory at every start on 256 MB phones, Offline.sync/load): gtr's own pack grew to
     * ~323,000 lines (51 MB of JSON); read whole, as a String and a JSONObject, it took more than the app may have. Its
     * lines now go, read piece by piece, into a database on the phone (each Persian sealed, as the whole pack's); only the
     * small lists (voices) stay in memory, and [lines] keeps just the lines answered since.
     */
    @Volatile
    private var gdb: android.database.sqlite.SQLiteDatabase? = null
    @Volatile
    private var gtrLines = 0

    /**
     * 0.6.16 (gtr 0.48.0 /pack?v=2): the pack once, then only what changed since the version here ([version], <epoch>.<n>),
     * written into this same database with its version in one transaction. t: a line (the first 8 bytes of its key, its
     * Persian sealed, whether it has a voice, the voice's revision); v: a sentence without its speaker -> the voiced line.
     */
    private fun gtrFile(ctx: Context) = File(ctx.noBackupFilesDir, "pack-gtr2-gta6.db")

    private fun h(k: String): Long? = if (k.length < 16) null else k.substring(0, 16).toULongOrNull(16)?.toLong()

    private fun <T> gtrRow(sql: String, k: String, get: (android.database.Cursor) -> T?): T? {
        val d = gdb ?: return null
        val key = h(k) ?: return null
        return try {
            d.rawQuery(sql, arrayOf(key.toString())).use { c -> if (c.moveToFirst()) get(c) else null }
        } catch (e: Exception) {
            null
        }
    }

    /** a pack whose Persian this phone can no longer open (its key renewed: [Vault]) is no pack */
    private fun opens(ctx: Context, d: android.database.sqlite.SQLiteDatabase): Boolean =
        d.rawQuery("SELECT fa FROM t LIMIT 1", null).use { c -> c.moveToFirst() && Vault.openText(ctx, c.getBlob(0)) != null }

    private fun openGtr(ctx: Context) {
        val f = gtrFile(ctx)
        if (!f.exists()) return
        try {
            val d = android.database.sqlite.SQLiteDatabase.openDatabase(f.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE)
            if (!opens(ctx, d)) {
                d.close()
                throw IllegalStateException("cannot be opened")
            }
            gtrLines = d.compileStatement("SELECT COUNT(*) FROM t").simpleQueryForLong().toInt()
            d.rawQuery("SELECT v, vr FROM m LIMIT 1", null).use { c ->
                if (c.moveToFirst()) {
                    version = c.getString(0)
                    voiceRev = c.getInt(1)
                }
            }
            gdb?.takeIf { it !== d }?.close()
            gdb = d
        } catch (e: Exception) {
            Log.w(TAG, "openGtr", e)
            version = ""
            dropDb(f)
        }
    }

    private fun fromGtr(k: String): String? = gtrRow("SELECT fa FROM t WHERE h=?", k) { c -> appCtx?.let { Vault.openText(it, c.getBlob(0)) } }

    /** a line's Persian from gtr: answered since, or in its pack */
    private fun line(k: String): String? = lines[k] ?: fromGtr(k)

    /**
     * 0.4.59 (owner 2026-11-23: VI Translator said yes, "so we have a whole offline version"): VI Translator's Persian
     * for GTA VI (gtr 0.28.0 /pack?fmt=en&part=vi, 77,846 lines), by the loose key its English has (lower case, letters,
     * digits and apostrophes, buttons {n}: [looseKey], as gtr's loose_key and Gamefa PC's key_of). Downloaded once (it
     * hardly changes: an unchanged one is a 304) and kept in pack-vi-gta6-fa.json; asked only when gtr's own has nothing.
     */
    @Volatile
    private var viVersion = ""
    private lateinit var viFile: File

    /**
     * 0.5.6 (owner 2026-12-05, 32-bit Poco C31 and other weak phones: "what keeps it from crashing"): VI Translator's
     * pack was read whole into memory (the file, its text, a JSONObject and a map of 77,846 lines at once), the way
     * gtr's pack crashed 0.4.99. It goes now, piece by piece, into its own database on the phone (each Persian sealed).
     */
    @Volatile
    private var vdb: android.database.sqlite.SQLiteDatabase? = null
    @Volatile
    private var viLines = 0
    private fun viDbFile(ctx: Context) = File(ctx.noBackupFilesDir, "pack-vi-gta6.db")

    private fun openVi(ctx: Context) {
        try {
            val f = viDbFile(ctx)
            if (!f.exists()) return
            val d = android.database.sqlite.SQLiteDatabase.openDatabase(f.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
            if (!opens(ctx, d)) {
                d.close()
                throw IllegalStateException("cannot be opened")
            }
            viLines = d.compileStatement("SELECT COUNT(*) FROM t").simpleQueryForLong().toInt()
            viVersion = d.compileStatement("SELECT v FROM m LIMIT 1").simpleQueryForString() ?: ""
            vdb?.takeIf { it !== d }?.close()
            vdb = d
        } catch (e: Exception) {
            Log.w(TAG, "openVi", e)
            viVersion = ""
            dropDb(viDbFile(ctx))
        }
    }

    private fun fromViDb(k: String): String? {
        val d = vdb ?: return null
        return try {
            d.rawQuery("SELECT fa FROM t WHERE k=?", arrayOf(k)).use { c -> if (c.moveToFirst()) appCtx?.let { Vault.openText(it, c.getBlob(0)) } else null }
        } catch (e: Exception) {
            null
        }
    }

    fun start(ctx: Context) {
        if (started) return
        started = true
        file = File(ctx.filesDir, "pack-gta6-fa.bin")
        appCtx = ctx.applicationContext
        packGame = ctx.getSharedPreferences("gamefa", 0).getString("pack_game", null) ?: "gta6"
        viFile = File(ctx.filesDir, "pack-vi-gta6-fa.bin")
        audioDir = File(ctx.filesDir, "audio").apply { mkdirs() }
        pool.execute {
            try {
                load()
            } finally {
                loaded.countDown()
            }
            serve()
        }
        pool.execute {
            // (0.6.5: the packs here opened first: see loaded)
            loaded.await()
            while (true) {
                try {
                    sync(ctx)
                } catch (e: Exception) {
                    Log.w(TAG, "sync", e)
                }
                // (0.4.81: lines seen offline with no internet, sent when it is back)
                OfflineSeen.flush(ctx)
                Thread.sleep(30 * 60_000L)
            }
        }
    }

    private fun loadVi() {
        // (0.5.6: the whole-file pack of the versions before is not read - that is what crashed - but dropped; the
        // next check fetches it into the database)
        if (viFile.exists()) viFile.delete()
        appCtx?.let { openVi(it) }
    }

    /** what the last checks did, for the support report (0.6.16: the packs were lost for ten days and nothing said so) */
    @Volatile
    var packLog = ""
        private set

    private fun note(what: String) {
        Log.i(TAG, "pack $what")
        packLog = (packLog + " | " + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()) + " " + what).takeLast(600)
    }

    /** true: the pack here is the server's (or is now); null: asked again at the next round (this phone registered anew,
     *  or the server still making the pack) */
    private fun syncVi(token: String): Boolean? {
        // (0.4.66: also ?have=, since Sotoon does not pass If-None-Match on and every check was a whole download; gtr 0.29.11)
        val dev = appCtx?.let { DevKey.param(it, token) } ?: ""
        val c = URL(app.vitranslator.phone.Gtr.url + "/pack?game=gta6&fmt=en&part=vi&av=" + BuildConfig.VERSION_NAME + "&key=" + token + have(viVersion) + dev).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 120000
            if (viVersion.isNotEmpty()) c.setRequestProperty("If-None-Match", "\"$viVersion\"")
            if (c.responseCode == 409) appCtx?.let { DevKey.forget(it) }
            if (c.responseCode != 200) {
                note("vi HTTP ${c.responseCode}")
                if (c.responseCode == 402) appCtx?.let { shut(it) }
                return if (c.responseCode == 409 || c.responseCode == 503) null else c.responseCode == 304 && vdb != null
            }
            // (0.5.6: read piece by piece straight into a new database beside the old, then swapped; never whole in memory)
            val ctx = appCtx ?: return false
            val part = File(viDbFile(ctx).path + ".part")
            dropDb(part)
            val d = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(part, null)
            var newVersion = ""
            var n = 0
            try {
                d.execSQL("CREATE TABLE t (k TEXT PRIMARY KEY, fa BLOB NOT NULL)")
                d.execSQL("CREATE TABLE m (v TEXT NOT NULL)")
                val ins = d.compileStatement("INSERT OR REPLACE INTO t(k, fa) VALUES(?, ?)")
                d.beginTransaction()
                val r = android.util.JsonReader(java.io.InputStreamReader(DevKey.body(c), Charsets.UTF_8))
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "version" -> newVersion = r.nextString()
                        "lines" -> {
                            r.beginArray()
                            while (r.hasNext()) {
                                r.beginArray()
                                val k = r.nextString()
                                val fa = r.nextString()
                                while (r.hasNext()) r.skipValue()
                                r.endArray()
                                ins.bindString(1, k)
                                ins.bindBlob(2, Vault.sealText(ctx, fa) ?: throw IllegalStateException("no key"))
                                ins.executeInsert()
                                n++
                            }
                            r.endArray()
                        }
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                d.execSQL("INSERT INTO m(v) VALUES(?)", arrayOf(newVersion))
                d.setTransactionSuccessful()
            } finally {
                try { d.endTransaction() } catch (_: Exception) {}
                d.close()
            }
            if (n == 0) {
                dropDb(part)
                return false
            }
            val f = viDbFile(ctx)
            vdb?.close()
            vdb = null
            if (!putInPlace(part, f)) {
                note("vi not put in place")
                return false
            }
            openVi(ctx)
            note("vi $n lines, kept ${vdb != null}")
            return vdb != null
        } finally {
            c.disconnect()
        }
    }

    /** The English as VI Translator's keys have it (Gamefa PC's key_of, gtr's loose_key): [1] as {1}, then each word in
     *  lower case with only its letters, digits and apostrophes; a button mark is {n}. */
    fun looseKey(line: String): String {
        val s = Regex("\\[(\\d+)]").replace(line) { "{" + it.groupValues[1] + "}" }
        val out = ArrayList<String>()
        var icon = 0
        for (tok in s.split(Regex("\\s+"))) {
            if (tok.isEmpty()) continue
            val core = tok.trim { !(it.isLetterOrDigit() || it == '\u27e6' || it == '\u27e7') }
            val braced = tok.length > 2 && tok.startsWith("{") && tok.endsWith("}") && tok.substring(1, tok.length - 1).all { it in '0'..'9' }
            if (braced || (core.isNotEmpty() && core.startsWith("\u27e6") && core.endsWith("\u27e7"))) {
                icon++
                out.add("{$icon}")
                continue
            }
            val w = tok.lowercase().filter { it.isLetterOrDigit() || it == '\'' }
            if (w.isNotEmpty()) out.add(w)
        }
        return out.joinToString(" ")
    }

    // ---- 0.4.61 (owner 2026-11-23: "the translation's source a choice, offline or online; offline, the whole offline file
    // downloaded, only the dub from the server, a few lines ahead"): offline, the whole pack (gtr 0.29.0 /pack?fmt=en&part=vi&all=1,
    // ~458,000 lines: VI Translator's Persian and its Arabic made Persian) in a database on the phone, found by the loose
    // key's hash (8 bytes of its SHA-1: ~46 MB, kept apart from the 60 MB budget in noBackupFilesDir, as the player chose
    // it); a line in none of the packs is never sent (it stays English). The dub still from gamefa's server, 150 lines ahead.
    private var appCtx: Context? = null
    private var db: android.database.sqlite.SQLiteDatabase? = null
    @Volatile
    var fullLines = 0
        private set
    @Volatile
    var fullBusy = false
        private set

    /**
     * 0.6.5 (owner 2026-12-11: "the offline pack's download message comes again and again; once, until a new one is
     * out"): opening the whole pack takes seconds, and the first check did not wait for it: it saw no pack and took all
     * of it again at every start of the app. Nothing is asked of the server before the packs here are open.
     */
    private val loaded = java.util.concurrent.CountDownLatch(1)

    // (a lock of its own: [sync] holds this object's while it talks to the server, and a game is chosen on the screen's thread)
    private val packLock = Any()

    /** 0.6.53: the game whose whole pack is the open one ([db], [fullLines]…): the game chosen in the app, each with its own file */
    @Volatile
    var packGame = "gta6"
        private set

    /** a note about the whole pack of [g] (GTA VI's keep the names they had before there were others) */
    private fun pk(name: String, g: String = packGame) = if (g == "gta6") name else name + "_" + g

    fun isOffline(ctx: Context) = Packs.of(ctx, packGame) != null && Packs.choice(ctx, packGame) == true

    /** 0.6.53: another game chosen: its own whole pack opened (when it is here), the other one's closed */
    fun useGame(ctx: Context, g: String) {
        if (g.isEmpty() || g == packGame) return
        val app = ctx.applicationContext
        app.getSharedPreferences("gamefa", 0).edit().putString("pack_game", g).apply()
        synchronized(packLock) {
            if (g == packGame) return
            packGame = g
            val old = db
            db = null
            nearReady = false
            fullLines = 0
            fullRefused = ""
            lowRoom = false
            old?.close()
        }
        pool.execute {
            loaded.await()
            openFull(app)
            try {
                wantFull(app)
            } catch (e: Exception) {
                Log.w(TAG, "wantFull", e)
            }
        }
    }

    /** the switch in «منبع ترجمه» turned on: now, not at the next half hour */
    fun want(ctx: Context) {
        val app = ctx.applicationContext
        pool.execute {
            loaded.await()
            wantFull(app)
        }
    }

    /** the chosen game's pack asked for by itself: see [Packs.wanted]; the player's own choice as before 0.6.53 */
    private fun wantFull(ctx: Context) {
        if (BuildConfig.TV_APP) return
        val g = packGame
        if (!Packs.wanted(ctx, g)) return
        val sp = ctx.getSharedPreferences("gamefa", 0)
        // (0.6.5: a pack that is here is only asked about (a 304), once a day; one that is missing or could not be had is
        // tried again by itself every 6 hours, not every 30 minutes)
        val now = System.currentTimeMillis()
        val tried = now - sp.getLong(pk("near_try", g), 0) in 0..6 * 3600_000L
        val missing = db == null || !nearReady
        if (tried || (!missing && now - sp.getLong(pk("full_checked", g), 0) in 0..24 * 3600_000L)) return
        if (Packs.choice(ctx, g) == null) {
            val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
            if (!Packs.quietly(cm?.isActiveNetworkMetered != false, Live.state in listOf(Live.State.STARTING, Live.State.CONNECTING, Live.State.READING), freeMb(ctx), needMb(ctx))) return
        }
        sp.edit().putLong(pk("near_try", g), now).apply()
        downloadFull(ctx, false, true, {}, {})
    }

    /** F291 (support #1869: BioShock's pack was out, and his phone knew only GTA VI's): the list was asked for twice a day; now also when
     * «منبع ترجمه» is opened or another game chosen, if it is older than a quarter of an hour. [then]: it changed */
    fun freshPacks(ctx: Context, then: () -> Unit = {}) {
        if (BuildConfig.TV_APP) return
        val here = ctx.applicationContext
        val sp = here.getSharedPreferences("gamefa", 0)
        val token = app.vitranslator.phone.ui.Gamefa.token(here)
        if (token.isEmpty() || System.currentTimeMillis() - sp.getLong("pack_at_list", 0) in 0..15 * 60_000L) return
        pool.execute {
            val was = Packs.all(here).mapValues { it.value.version }
            try {
                askPacks(here, token, sp, true)
            } catch (e: Exception) {
                note("list $e")
                checked(sp, "list", false)
            }
            if (Packs.all(here).mapValues { it.value.version } != was) {
                then()
                want(here)
            }
        }
    }

    /** 0.6.53: which games have a whole pack (twice a day) */
    private fun askPacks(ctx: Context, token: String, sp: android.content.SharedPreferences, now: Boolean = false) {
        if (!now && !due(sp, "list", sp.contains("packs"))) return
        val c = URL(app.vitranslator.phone.Gtr.url + "/packs?key=" + token).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 20000
            val ok = c.responseCode == 200 && Packs.keep(ctx, c.inputStream.bufferedReader().use { it.readText() })
            if (!ok) note("list HTTP ${c.responseCode}")
            checked(sp, "list", ok)
        } finally {
            c.disconnect()
        }
    }

    /** 0.4.66: the version this phone has, as ?have= (gtr 0.29.11 answers 304 to it; Sotoon drops If-None-Match) */
    private fun have(v: String) = if (v.isEmpty()) "" else "&have=" + java.net.URLEncoder.encode(v, "UTF-8")

    /**
     * 0.4.66 (owner 2026-11-23: "on Android and Windows alike, the player must understand the pack is downloading"): the
     * lines the server said the whole pack has (X-Pack-Lines, gtr 0.29.11) and those written so far, for a percentage;
     * a message when it starts and when it is done, also when the daily check downloads it in the background
     */
    @Volatile
    var fullTotal = 0
        private set

    /** 0.4.68: the last download stopped for want of room on the phone */
    @Volatile
    var lowRoom = false
        private set

    /** 0.6.26 (owner 2026-12-19): each try of the whole offline pack, for the support report: when, the answer, why it
     *  was refused, the room on the phone, how many lines came */
    @Volatile var fullLog = ""
        private set

    private fun fullNote(what: String) {
        Log.i(TAG, "full $what")
        val sp = appCtx?.getSharedPreferences("gamefa", 0)
        // (0.6.32: kept over the app's restarts, so support sees why a pack was taken again)
        if (fullLog.isEmpty()) fullLog = sp?.getString("full_log", "") ?: ""
        fullLog = (fullLog + " | " + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()) + " " + what).takeLast(700)
        sp?.edit()?.putString("full_log", fullLog)?.apply()
    }
    @Volatile
    var fullGot = 0
        private set
    val fullPercent get() = if (fullTotal > 0) minOf(100, fullGot * 100 / fullTotal) else 0

    private fun say(ctx: Context, text: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try {
                android.widget.Toast.makeText(ctx.applicationContext, text, android.widget.Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
            }
        }
    }

    private fun fullFile(ctx: Context, g: String = packGame) = File(ctx.noBackupFilesDir, "pack-full-$g.v2.db")

    private fun dropDb(f: File) {
        for (x in listOf("", "-journal", "-wal", "-shm", ".part", ".part-journal")) File(f.path + x).delete()
    }

    /**
     * 0.6.16: the new database [part] (beside [f], its name + ".part") in [f]'s place. Until 0.6.15 [dropDb] (f) was called
     * here, which deletes f.part too - the pack just downloaded - so no phone ever kept gtr's pack (since 0.5.0) nor VI's
     * (since 0.5.6), and each asked for all of it again every 30 minutes.
     */
    private fun putInPlace(part: File, f: File): Boolean {
        for (x in listOf("", "-journal", "-wal", "-shm")) File(f.path + x).delete()
        File(part.path + "-journal").delete()
        return part.renameTo(f)
    }

    /** The files of the versions before, made the way this one keeps them; what cannot be is removed (made again). */
    private fun secureOld(ctx: Context) {
        for ((old, now) in listOf(File(ctx.filesDir, "pack-gta6-fa.json") to file, File(ctx.filesDir, "pack-vi-gta6-fa.json") to viFile)) {
            File(old.path + ".part").delete()
            if (!old.exists()) continue
            if (now === file) {
                old.delete()
                continue
            }
            try {
                if (!now.exists()) Vault.sealText(ctx, old.readText())?.let { b -> File(now.path + ".part").apply { writeBytes(b) }.renameTo(now) }
            } catch (e: Exception) {
                Log.w(TAG, "secureOld", e)
            }
            old.delete()
        }
        val legacy = File(ctx.noBackupFilesDir, "pack-full-gta6.db")
        if (!legacy.exists()) {
            dropDb(legacy)
            return
        }
        var ok = fullFile(ctx, "gta6").exists()
        if (!ok && freeMb(ctx) > legacy.length() / 1048576 + 20) {
            val part = File(fullFile(ctx, "gta6").path + ".part")
            try {
                dropDb(part)
                val src = android.database.sqlite.SQLiteDatabase.openDatabase(legacy.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
                val d = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(part, null)
                var n = 0
                try {
                    d.execSQL("CREATE TABLE t (h INTEGER PRIMARY KEY, fa BLOB NOT NULL)")
                    val ins = d.compileStatement("INSERT OR REPLACE INTO t(h, fa) VALUES(?, ?)")
                    d.beginTransaction()
                    src.rawQuery("SELECT h, fa FROM t", null).use { c ->
                        while (c.moveToNext()) {
                            val b = Vault.sealText(ctx, c.getString(1)) ?: throw IllegalStateException("no key")
                            ins.bindLong(1, c.getLong(0))
                            ins.bindBlob(2, b)
                            ins.executeInsert()
                            n++
                        }
                    }
                    d.setTransactionSuccessful()
                } finally {
                    if (d.inTransaction()) d.endTransaction()
                    d.close()
                    src.close()
                }
                ok = n > 1000 && part.renameTo(fullFile(ctx, "gta6"))
            } catch (e: Exception) {
                Log.w(TAG, "secureOld full", e)
                ok = false
            }
            dropDb(part)
        }
        dropDb(legacy)
        if (!ok) ctx.getSharedPreferences("gamefa", 0).edit().remove("full_version").apply()
    }

    /**
     * 0.4.64 (owner 2026-11-23: "the offline translation is finished: write «version kamel» in it"): the whole pack's version
     * as gtr names it (vi-all-v<n>, GTR_OFFLINE_VERSION; 2 is the first complete one, every Arabic line made Persian), "" if none
     */
    fun fullVersion(ctx: Context): String =
        Regex("^(?:vi|own)-all-v(\\d+)$").find(ctx.getSharedPreferences("gamefa", 0).getString(pk("full_version"), "") ?: "")?.groupValues?.get(1) ?: ""

    /** the downloaded whole pack's size in MB (0: none) */
    fun fullMb(ctx: Context): Int = (fullFile(ctx).length() / 1048576).toInt()

    private fun hashKey(lk: String): Long {
        val d = java.security.MessageDigest.getInstance("SHA-1").digest(lk.toByteArray(Charsets.UTF_8))
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (d[i].toLong() and 0xff)
        return v
    }

    private fun openFull(ctx: Context) {
        val g = packGame
        try {
            val f = fullFile(ctx, g)
            if (!f.exists()) return
            val d = android.database.sqlite.SQLiteDatabase.openDatabase(f.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
            val lines = d.compileStatement("SELECT COUNT(*) FROM t").simpleQueryForLong().toInt()
            val near = d.compileStatement("SELECT COUNT(*) FROM sqlite_master WHERE name='n_suf'").simpleQueryForLong() > 0
            // (0.6.32: its version is in the pack itself too: the app closed just after the download lost the note of it)
            val sp = ctx.getSharedPreferences("gamefa", 0)
            if (sp.getString(pk("full_version", g), "").isNullOrEmpty() && d.compileStatement("SELECT COUNT(*) FROM sqlite_master WHERE name='m'").simpleQueryForLong() > 0) {
                sp.edit().putString(pk("full_version", g), d.compileStatement("SELECT v FROM m LIMIT 1").simpleQueryForString()).apply()
            }
            synchronized(packLock) {
                // (0.6.53: another game was chosen while this one opened)
                if (g != packGame) {
                    d.close()
                    return
                }
                fullLines = lines
                nearReady = near
                // (0.4.94: the one before closed, never two open)
                db?.takeIf { it !== d }?.close()
                db = d
            }
        } catch (e: Exception) {
            Log.w(TAG, "openFull", e)
            fullNote("kept pack not opened: " + e.javaClass.simpleName + " " + (e.message ?: "").take(100))
        }
    }

    private fun fromFull(lk: String): String? {
        val d = db ?: return null
        return try {
            d.rawQuery("SELECT fa FROM t WHERE h=?", arrayOf(hashKey(lk).toString())).use { c -> if (c.moveToFirst()) appCtx?.let { Vault.openText(it, c.getBlob(0)) } else null }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 0.4.68 (owner 2026-11-23: "whoever wants the offline translation must have its room; it comes on top of the room we
     * said, apart from the app"): the whole pack is outside the 60 MB the app may take, so the phone must have it free:
     * the database (~50 MB) and, while a newer one is made beside the old, as much again. MB free now in the app's folder.
     */
    fun freeMb(ctx: Context): Int = (ctx.noBackupFilesDir.usableSpace / 1048576).toInt()

    /** MB the download needs free: ~60 for the first, ~120 when one is already there (made beside it, then swapped) */
    // (0.4.95: the near index beside the Persian: ~40 MB more)
    fun needMb(ctx: Context, g: String = packGame): Int = (Packs.of(ctx, g)?.room ?: 100) * (if (fullFile(ctx, g).exists()) 2 else 1)

    /** The whole pack downloaded into the phone's database (again when it changed); [progress] gets the lines so far. */
    /** 0.4.99 (owner 2026-12-04): the reason the last whole-pack download was refused ("" none), for «منبع ترجمه» */
    @Volatile var fullRefused = ""

    /**
     * 0.6.32 (owner 2026-12-22: "the offline pack's message again; it was to be downloaded once, until there is a new
     * version"): may the check by itself say in a message that [version] is coming or is here? Only of a version this phone
     * was not told of yet ([told]: the last one told, or the one it has).
     */
    fun tells(quiet: Boolean, version: String, told: String): Boolean = !quiet || told.isEmpty() || (version.isNotEmpty() && version != told)

    fun downloadFull(ctx: Context, progress: (Int) -> Unit, done: (Boolean) -> Unit) = downloadFull(ctx, false, progress, done)

    /** [again]: 0.4.99 (owner 2026-12-04: "a «دریافت مجدد» for whoever's pack has a problem"): the whole pack once more,
     * whatever this phone has (no ?have=, no If-None-Match); the old one stays until the new one is all here. */
    fun downloadFull(ctx: Context, again: Boolean, progress: (Int) -> Unit, done: (Boolean) -> Unit) = downloadFull(ctx, again, false, progress, done)

    /** [quiet] (0.6.5): the check by itself in the background: what went wrong stands in «منبع ترجمه», no message over the game */
    private fun downloadFull(ctx: Context, again: Boolean, quiet: Boolean, progress: (Int) -> Unit, done: (Boolean) -> Unit) {
        synchronized(packLock) {
            if (fullBusy) return
            fullBusy = true
        }
        fullRefused = ""
        // (0.6.53: this game's from here to the end, whatever game is chosen meanwhile)
        val g = packGame
        val mb = Packs.of(ctx, g)?.mb ?: 15
        pool.execute {
            var ok = false
            val part = File(fullFile(ctx, g).path + ".part")
            try {
                loaded.await()
                val token = app.vitranslator.phone.ui.Gamefa.token(ctx)
                val sp = ctx.getSharedPreferences("gamefa", 0)
                // 0.6.32: the pack is on the phone but did not open this time (the phone busy, no memory): opened again, and by
                // itself downloaded again only when it would not open in three checks, never at the first
                if (!again && g == packGame && db == null && fullFile(ctx, g).exists()) {
                    openFull(ctx)
                    val bad = if (db != null) 0 else sp.getInt(pk("full_bad", g), 0) + 1
                    sp.edit().putInt(pk("full_bad", g), bad).apply()
                    if (quiet && bad in 1..2) throw NoRoom()
                }
                // (0.4.95: a database with no near index is downloaded again, once, to have it)
                val ver0 = if (!again && fullFile(ctx, g).exists() && nearReady) sp.getString(pk("full_version", g), "") ?: "" else ""
                // 0.6.26: no room for a new pack -> not asked at all (the server counts each pack it sends)
                if (ver0.isEmpty() && freeMb(ctx) < needMb(ctx, g)) {
                    lowRoom = true
                    fullRefused = "برای نسخهٔ کامل آفلاین حدود ${needMb(ctx, g)} مگابایت جای خالی لازم است، ولی گوشی فقط ${freeMb(ctx)} مگابایت جا دارد. کمی جا خالی کنید و دوباره «ترجمهٔ آفلاین» را بزنید."
                    fullNote("no room: ${freeMb(ctx)} MB free, ${needMb(ctx, g)} MB needed")
                    if (!quiet) say(ctx, fullRefused)
                    throw NoRoom()
                }
                if (again) DevKey.retryNow(ctx)
                val devParam = DevKey.param(ctx, token)
                val c = URL(app.vitranslator.phone.Gtr.url + "/pack?game=$g&fmt=en&part=vi&all=1&none=404&key=" + token + have(ver0) + devParam).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 15000
                    c.readTimeout = 180000
                    val ver = sp.getString(pk("full_version", g), "") ?: ""
                    if (!again && ver.isNotEmpty() && fullFile(ctx, g).exists() && nearReady) c.setRequestProperty("If-None-Match", "\"$ver\"")
                    fullNote("HTTP ${c.responseCode}" + (if (devParam.isEmpty()) " no device (" + DevKey.problem.ifEmpty { "?" } + ")" else "") + (if (again) " again" else "") + ", ${freeMb(ctx)} MB free")
                    when (c.responseCode) {
                        304 -> ok = true
                        // (0.4.99: the server's own reason, e.g. too many downloads this week, instead of nothing)
                        429, 403, 426 -> {
                            fullRefused = (try {
                                org.json.JSONObject((c.errorStream ?: c.inputStream).bufferedReader().readText()).optString("error")
                            } catch (_: Exception) { "" }).ifEmpty { "سرور گیمفا الان بستهٔ کامل را نداد؛ کمی بعد دوباره امتحان کنید یا به پشتیبانی پیام بدهید." }
                            // (0.5.12: this phone isn't registered yet (the server didn't answer): not "update the app", which it is)
                            // (0.6.5, support #705 #753 #928 #931 #1033: a phone whose own secure storage is broken was told
                            // "in 10 minutes" for ever)
                            if (devParam.isEmpty() && DevKey.problem == "phone") fullRefused = "این گوشی بستهٔ آفلاین را نمی‌گیرد: حافظهٔ امن خود گوشی (برای نگه‌داری بسته) کار نمی‌کند. یک بار گوشی را خاموش و روشن کنید و دوباره امتحان کنید؛ اگر نشد، ترجمهٔ آنلاین بدون مشکل کار می‌کند و فرقی با آن ندارد."
                            else if (devParam.isEmpty() && c.responseCode == 426) fullRefused = "ثبت این گوشی برای بستهٔ آفلاین هنوز انجام نشده (سرور گیمفا جواب نداد). برنامه به‌روز است؛ ۱۰ دقیقهٔ دیگر «دریافت دوبارهٔ بستهٔ ترجمهٔ آفلاین» را بزنید. تا آن موقع ترجمهٔ آنلاین کار می‌کند."
                            fullNote("refused: " + fullRefused.take(120))
                            if (!quiet) say(ctx, fullRefused)
                        }
                        // (0.6.53: this game's pack was taken back)
                        404 -> fullRefused = "برای این بازی الان بستهٔ آفلاین نیست؛ ترجمه آنلاین می‌آید."
                        // (gtr no longer knows this phone's key: registered again at the next try)
                        409 -> DevKey.forget(ctx)
                        // (0.6.43: no subscription yet: it comes by itself once the access opens, see opened)
                        402 -> {
                            shut(ctx)
                            fullRefused = "بستهٔ ترجمهٔ آفلاین با اشتراک باز می‌شود. بعد از فرستادن رسید، خودش دانلود می‌شود."
                            if (!quiet) say(ctx, fullRefused)
                        }
                        200 -> if (freeMb(ctx) < needMb(ctx, g)) {
                            if (!quiet) say(ctx, "برای نسخهٔ کامل آفلاین حدود ${needMb(ctx, g)} مگابایت جای خالی لازم است، ولی گوشی فقط ${freeMb(ctx)} مگابایت جا دارد. کمی جا خالی کنید و دوباره «ترجمهٔ آفلاین» را بزنید.")
                            lowRoom = true
                        } else {
                            lowRoom = false
                            fullTotal = c.getHeaderField("X-Pack-Lines")?.trim()?.toIntOrNull() ?: 0
                            fullGot = 0
                            val told = sp.getString(pk("full_told", g), "").orEmpty().ifEmpty { ver }
                            val coming = c.getHeaderField("ETag").orEmpty().removePrefix("W/").trim('"')
                            val tell = tells(quiet, coming, told)
                            if (tell && (!quiet || coming.isEmpty() || sp.getString(pk("full_coming", g), "") != coming)) say(ctx, "در حال دانلود نسخهٔ کامل ترجمهٔ آفلاین (حدود $mb مگابایت)… درصدش در «منبع ترجمه» است.")
                            sp.edit().putString(pk("full_coming", g), coming).apply()
                            dropDb(part)
                            val d = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(part, null)
                            var n = 0
                            var version = ""
                            try {
                                d.execSQL("CREATE TABLE t (h INTEGER PRIMARY KEY, fa BLOB NOT NULL)")
                                d.execSQL("CREATE TABLE m (v TEXT NOT NULL)")
                                d.execSQL("CREATE TABLE n (pre TEXT, mid TEXT, suf TEXT, letters TEXT, digits TEXT, neg INTEGER, h INTEGER)")
                                val ins = d.compileStatement("INSERT OR REPLACE INTO t(h, fa) VALUES(?, ?)")
                                val insN = d.compileStatement("INSERT INTO n VALUES(?, ?, ?, ?, ?, ?, ?)")
                                d.beginTransaction()
                                val r = android.util.JsonReader(java.io.InputStreamReader(DevKey.body(c), Charsets.UTF_8))
                                r.beginObject()
                                while (r.hasNext()) {
                                    when (r.nextName()) {
                                        "version" -> version = r.nextString()
                                        "lines" -> {
                                            r.beginArray()
                                            while (r.hasNext()) {
                                                r.beginArray()
                                                val lk = r.nextString()
                                                val fa = r.nextString()
                                                while (r.hasNext()) r.skipValue()
                                                r.endArray()
                                                val h = hashKey(lk)
                                                ins.bindLong(1, h)
                                                ins.bindBlob(2, Vault.sealText(ctx, fa) ?: throw IllegalStateException("no key"))
                                                ins.executeInsert()
                                                val x = sig(lk)
                                                if (x.letters.length >= 8) {
                                                    val l = x.letters
                                                    insN.bindString(1, l.take(6))
                                                    insN.bindString(2, l.substring(l.length / 2 - 3, l.length / 2 + 3))
                                                    insN.bindString(3, l.takeLast(6))
                                                    insN.bindString(4, l)
                                                    insN.bindString(5, x.digits)
                                                    insN.bindLong(6, x.neg.toLong())
                                                    insN.bindLong(7, h)
                                                    insN.executeInsert()
                                                }
                                                if (++n % 5000 == 0) {
                                                    fullGot = n
                                                    progress(n)
                                                }
                                            }
                                            r.endArray()
                                        }
                                        else -> r.skipValue()
                                    }
                                }
                                r.endObject()
                                d.execSQL("INSERT INTO m(v) VALUES(?)", arrayOf(version))
                                d.execSQL("CREATE INDEX n_pre ON n(pre)")
                                d.execSQL("CREATE INDEX n_mid ON n(mid)")
                                d.execSQL("CREATE INDEX n_suf ON n(suf)")
                                d.setTransactionSuccessful()
                            } finally {
                                if (d.inTransaction()) d.endTransaction()
                                d.close()
                            }
                            if (n >= 500) {
                                synchronized(packLock) {
                                    if (g == packGame) {
                                        db?.close()
                                        db = null
                                    }
                                }
                                if (!part.renameTo(fullFile(ctx, g))) throw java.io.IOException("the new pack could not be put in its place")
                                sp.edit().putString(pk("full_version", g), version).putLong(pk("full_checked", g), System.currentTimeMillis()).apply()
                                if (g == packGame) openFull(ctx)
                                ok = true
                                fullNote("done: $n lines, version $version")
                                sp.edit().putString(pk("full_told", g), version).putInt(pk("full_bad", g), 0).apply()
                                if (tells(quiet, version, told)) say(ctx, "✓ نسخهٔ کامل ترجمهٔ آفلاین دانلود شد (" + fullVersion(ctx).let { if (it.isEmpty()) "" else "نسخهٔ $it، " } + "$n جمله). ترجمه بدون اینترنت می‌آید.")
                            }
                        }
                    }
                    if (ok) sp.edit().putLong(pk("full_checked", g), System.currentTimeMillis()).apply()
                } finally {
                    c.disconnect()
                }
            } catch (_: NoRoom) {
                // (said above)
            } catch (e: Exception) {
                Log.w(TAG, "downloadFull", e)
                fullNote("cut after $fullGot lines: " + e.javaClass.simpleName + " " + (e.message ?: "").take(120))
                if (fullGot > 0 && !quiet) say(ctx, "دانلود بستهٔ آفلاین نیمه‌کاره ماند؛ اینترنت را بررسی کنید و در «منبع ترجمه» دوباره «ترجمهٔ آفلاین» را بزنید.")
            } finally {
                fullGot = 0
                part.delete()
                fullBusy = false
            }
            done(ok)
        }
    }

    private class NoRoom : Exception()

    /** The whole pack off the phone (back to online). */
    fun dropFull(ctx: Context) {
        db?.close()
        db = null
        nearReady = false
        fullLines = 0
        fullFile(ctx).delete()
        ctx.getSharedPreferences("gamefa", 0).edit().remove(pk("full_version")).apply()
    }

    // ---- 0.4.95 (owner 2026-11-29: "a line 90% like a pack line shows that line's translation, GTA's lines differ, 10% is
    // for the OCR's errors"; offline 100% from the pack): gtr 0.41.2's rule on the phone, in the whole pack's database
    // (table n: each line's letters and digits, found by its first, middle or last 6). Under 25 letters 95%, over 80 88%,
    // (2026-11-30: VI Translator's rule, its numbers and its length check, nothing more)
    @Volatile
    private var nearReady = false
    private val negRe = Regex("n['\u2019i]?t\\b|\\b(?:not|no|never|nothing|none|nobody|nowhere)\\b", RegexOption.IGNORE_CASE)

    private class Sig(val letters: String, val digits: String, val neg: Int)

    private fun sig(s: String): Sig {
        val l = s.lowercase().filter { it.isLetterOrDigit() }
        return Sig(l, l.filter { it in '0'..'9' }, negRe.findAll(s).count())
    }

    // (owner 2026-11-30: "as VI Translator": its memory's numbers, under 12 letters 92%, else 86%, as 1 - Levenshtein
    // distance / the longer length; gtr 0.43.2 the same)
    fun nearMin(n: Int) = if (n < 12) 0.92 else 0.86

    private fun ratio(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            val t = prev; prev = cur; cur = t
        }
        return 1.0 - prev[b.length].toDouble() / maxOf(a.length, b.length)
    }

    private fun nearBody(t: String): String? {
        val d = db ?: return null
        if (!nearReady) return null
        val g = sig(t)
        val l = g.letters
        if (l.length < 8) return null
        val min = nearMin(l.length)
        var best: Pair<Double, Long>? = null
        try {
            d.rawQuery("SELECT letters, digits, neg, h FROM n WHERE pre=? UNION ALL SELECT letters, digits, neg, h FROM n WHERE mid=? " +
                "UNION ALL SELECT letters, digits, neg, h FROM n WHERE suf=? LIMIT 400",
                arrayOf(l.take(6), l.substring(l.length / 2 - 3, l.length / 2 + 3), l.takeLast(6))).use { c ->
                while (c.moveToNext()) {
                    val l2 = c.getString(0)
                    // (owner 2026-11-30: "everything as VI Translator": its rule only, a length within 15% + 2)
                    if (kotlin.math.abs(l2.length - l.length) > l.length * 0.15 + 2) continue
                    val r = if (l2 == l) 1.0 else ratio(l, l2)
                    if (r >= min && (best == null || r > best!!.first)) best = r to c.getLong(3)
                }
            }
            val h = best?.second ?: return null
            return d.rawQuery("SELECT fa FROM t WHERE h=?", arrayOf(h.toString())).use { c -> if (c.moveToFirst()) appCtx?.let { Vault.openText(it, c.getBlob(0)) } else null }
        } catch (e: Exception) {
            Log.w(TAG, "near", e)
            return null
        }
    }

    /** A pack line this one is a misreading of (see above), the speaker's name kept in front; or null. */
    private fun fromNear(t: String, g: String): String? {
        if (g != packGame) return null
        val m = namePrefix.find(t)
        return if (m != null) nearBody(m.groupValues[2])?.let { m.groupValues[1] + " " + it } else nearBody(t)
    }

    private val namePrefix = Regex("^([A-Za-z][A-Za-z.' \\-]{0,30}:)\\s+(.+)$", RegexOption.DOT_MATCHES_ALL)

    /** VI Translator's Persian for a line gtr's pack has not got (a speaker's name kept in front, as gtr does), or null. */
    // (0.6.53: [g]'s own packs only: VI's is GTA VI's, the open whole one is the chosen game's)
    private fun fromVi(t: String, g: String): String? {
        val vi = g == "gta6" && vdb != null
        val full = g == packGame && db != null
        if (!vi && !full) return null
        fun find(k: String) = (if (vi) fromViDb(k) else null) ?: (if (full) fromFull(k) else null)
        find(looseKey(t))?.let { return it }
        val m = namePrefix.find(t) ?: return null
        return find(looseKey(m.groupValues[2]))?.let { m.groupValues[1] + " " + it }
    }

    private fun load() {
        appCtx?.let { secureOld(it) }
        loadVi()
        appCtx?.let { openFull(it) }
        appCtx?.let {
            // (0.6.16: the pack and its small lists of the versions before: never complete, see putInPlace)
            file.delete()
            dropDb(File(it.noBackupFilesDir, "pack-gtr-gta6.db"))
            openGtr(it)
        }
    }

    private const val PUT_LINE = "INSERT OR REPLACE INTO t(h, fa, a, r) VALUES(?, ?, ?, ?)"
    private const val PUT_VOICED = "INSERT OR REPLACE INTO v(h, k) VALUES(?, ?)"
    private const val CHECK_MS = 12 * 3600_000L
    private const val RETRY_MS = 2 * 3600_000L

    /**
     * 0.6.16 (2026-12-16, traffic): a pack that is here is asked about every 12 hours (only what changed comes); one that
     * could not be had, after 2 hours, and whole only a few times a day by gtr's own count. Not at each start of the app.
     */
    private fun due(sp: android.content.SharedPreferences, name: String, here: Boolean): Boolean {
        val past = System.currentTimeMillis() - sp.getLong("pack_at_$name", 0)
        return past < 0 || past > if (here && sp.getBoolean("pack_ok_$name", false)) CHECK_MS else RETRY_MS
    }

    /**
     * 0.6.43 (support #1472: offline translation chosen, and no pack on the phone after the receipt was sent: gtr had refused it
     * before, 402, and it was asked again only hours later): a pack was refused for want of a subscription...
     */
    private fun shut(ctx: Context) {
        ctx.getSharedPreferences("gamefa", 0).edit().putBoolean("pack_shut", true).apply()
        Sub.fresh(ctx, 5000)
    }

    @Volatile
    private var openedAt = 0L

    /** ...and the access is open now ([Sub.heard]): the refused packs asked for at once (at most every 10 minutes). */
    fun opened(ctx: Context) {
        val sp = ctx.getSharedPreferences("gamefa", 0)
        if (!sp.getBoolean("pack_shut", false)) return
        val now = System.currentTimeMillis()
        if (now - openedAt in 0 until 600_000L) return
        openedAt = now
        note("asked again: the access is open")
        sp.edit().putBoolean("pack_shut", false).remove("pack_at_vi").remove("pack_at_gtr").remove(pk("near_try")).apply()
        val app = ctx.applicationContext
        pool.execute {
            try {
                sync(app)
            } catch (e: Exception) {
                Log.w(TAG, "sync, access open", e)
            }
        }
    }

    private fun checked(sp: android.content.SharedPreferences, name: String, ok: Boolean?) {
        if (ok != null) sp.edit().putLong("pack_at_$name", System.currentTimeMillis()).putBoolean("pack_ok_$name", ok).apply()
    }

    @Synchronized
    fun sync(ctx: Context) {
        // (the TV app: online only; a TV has little room and memory for the packs)
        if (BuildConfig.TV_APP) return
        val token = app.vitranslator.phone.ui.Gamefa.token(ctx)
        if (token.isEmpty()) return
        loaded.await()
        val sp = ctx.getSharedPreferences("gamefa", 0)
        if (due(sp, "vi", vdb != null)) {
            var ok: Boolean? = false
            try {
                ok = syncVi(token)
            } catch (e: Exception) {
                Log.w(TAG, "syncVi", e)
                note("vi $e")
            }
            checked(sp, "vi", ok)
        }
        try {
            askPacks(ctx, token, sp)
        } catch (e: Exception) {
            Log.w(TAG, "packs", e)
            note("list $e")
            checked(sp, "list", false)
        }
        // (offline: the whole pack, first time and then at most once a day if it changed)
        wantFull(ctx)
        if (due(sp, "gtr", gdb != null)) {
            var ok: Boolean? = false
            try {
                ok = syncGtr(ctx, token, sp)
            } catch (e: Exception) {
                Log.w(TAG, "syncGtr", e)
                note("gtr $e")
            }
            checked(sp, "gtr", ok)
        }
    }

    /** true: the pack here is the server's (or is now); null: asked again at the next round (this phone registered anew,
     *  or the server still making the pack) */
    private fun syncGtr(ctx: Context, token: String, sp: android.content.SharedPreferences): Boolean? {
        val c = URL(app.vitranslator.phone.Gtr.url + "/pack?game=gta6&v=2&key=" + token + have(version) + DevKey.param(ctx, token)).openConnection() as HttpURLConnection
        val part = File(gtrFile(ctx).path + ".part")
        var d: android.database.sqlite.SQLiteDatabase? = null
        var full = true
        try {
            c.connectTimeout = 15000
            c.readTimeout = 60000
            if (c.responseCode == 409) DevKey.forget(ctx)
            if (c.responseCode != 200) {
                note("gtr HTTP ${c.responseCode}")
                if (c.responseCode == 402) shut(ctx)
                return if (c.responseCode == 409 || c.responseCode == 503) null else c.responseCode == 304 && gdb != null
            }
            // (a server before 0.48.0 sends its whole old pack, without this header: not read)
            if (c.getHeaderField("X-Pack-Lines") == null) {
                note("gtr: not a v2 pack")
                return false
            }
            var rev = 1
            var newVersion = ""
            var n = 0
            // (the voices kept here whose line has a newer one)
            val old = ArrayList<String>()
            val r = android.util.JsonReader(java.io.InputStreamReader(DevKey.body(c), Charsets.UTF_8))
            r.beginObject()
            // (all of it: read piece by piece into a new database beside the old; what changed: read and sealed first, then
            // written into this one in a moment, as the subtitles wait for it. "version", "full", "voice_rev" come first)
            val changes = ArrayList<(android.database.sqlite.SQLiteDatabase) -> Unit>()
            while (r.hasNext()) {
                when (val name = r.nextName()) {
                    "version" -> newVersion = r.nextString()
                    "full" -> full = r.nextBoolean()
                    "voice_rev" -> rev = r.nextInt()
                    "lines", "voiced" -> {
                        if (full && d == null) {
                            dropDb(part)
                            d = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(part, null).also {
                                it.execSQL("CREATE TABLE t (h INTEGER PRIMARY KEY, fa BLOB NOT NULL, a INTEGER NOT NULL, r INTEGER NOT NULL)")
                                it.execSQL("CREATE TABLE v (h INTEGER PRIMARY KEY, k TEXT NOT NULL)")
                                it.execSQL("CREATE TABLE m (v TEXT NOT NULL, vr INTEGER NOT NULL)")
                                it.beginTransaction()
                            }
                        }
                        val ins = d?.compileStatement(if (name == "lines") PUT_LINE else PUT_VOICED)
                        r.beginArray()
                        while (r.hasNext()) {
                            r.beginArray()
                            val h = r.nextLong()
                            if (!r.hasNext()) {
                                if (!full) changes.add { it.execSQL(if (name == "lines") "DELETE FROM t WHERE h=?" else "DELETE FROM v WHERE h=?", arrayOf<Any>(h)) }
                            } else if (name == "lines") {
                                val fa = Vault.sealText(ctx, r.nextString()) ?: throw IllegalStateException("no key")
                                val a = r.nextLong()
                                val rv = r.nextLong()
                                if (ins != null) {
                                    ins.bindLong(1, h)
                                    ins.bindBlob(2, fa)
                                    ins.bindLong(3, a)
                                    ins.bindLong(4, rv)
                                    ins.executeInsert()
                                } else changes.add { it.execSQL(PUT_LINE, arrayOf<Any>(h, fa, a, rv)) }
                                if (rv > 0) old.add(java.lang.Long.toHexString(h).padStart(16, '0') + ":" + rv)
                            } else {
                                val k = r.nextString()
                                if (ins != null) {
                                    ins.bindLong(1, h)
                                    ins.bindString(2, k)
                                    ins.executeInsert()
                                } else changes.add { it.execSQL(PUT_VOICED, arrayOf<Any>(h, k)) }
                            }
                            while (r.hasNext()) r.skipValue()
                            r.endArray()
                            n++
                        }
                        r.endArray()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (newVersion.isEmpty() || (full && n == 0)) return false
            // (a voice made again: the one kept here goes, when its revision here was another)
            val drop = old.mapNotNull { x -> x.substringBefore(':').takeIf { (revOf(it) ?: 0) != x.substringAfter(':').toInt() } }.toHashSet()
            val w = (if (full) d else gdb) ?: return false
            if (!full) w.beginTransaction()
            try {
                for (x in changes) x(w)
                w.execSQL("DELETE FROM m")
                w.execSQL("INSERT INTO m(v, vr) VALUES(?, ?)", arrayOf<Any>(newVersion, rev))
                w.setTransactionSuccessful()
            } finally {
                w.endTransaction()
            }
            if (full) {
                w.close()
                d = null
                gdb?.close()
                gdb = null
                if (!putInPlace(part, gtrFile(ctx))) {
                    note("gtr not put in place")
                    return false
                }
                openGtr(ctx)
            } else {
                version = newVersion
                voiceRev = rev
                gtrLines = w.compileStatement("SELECT COUNT(*) FROM t").simpleQueryForLong().toInt()
            }
            if (drop.isNotEmpty()) audioDir.listFiles()?.forEach { if (it.name.take(16) in drop) it.delete() }
            // gtr 0.13.0 (owner 2026-11-22: Jason's voice changed, "the old ones gone"): when the server remakes
            // voices its voice_rev goes up, and the voices kept on the phone are dropped (fetched again new)
            // (0.6.16: a phone that never had a pack has only voices of now: kept)
            if (sp.getInt("voice_rev", rev) != rev) {
                audioDir.listFiles()?.forEach { it.delete() }
                audio.clear()
            }
            sp.edit().putInt("voice_rev", rev).apply()
            note("gtr ${if (full) "whole" else "changes"} $n rows, $newVersion, kept ${gdb != null}")
            return gdb != null
        } finally {
            d?.let { x ->
                try {
                    if (x.inTransaction()) x.endTransaction()
                } catch (_: Exception) {
                }
                x.close()
            }
            if (part.exists()) dropDb(gtrFile(ctx).let { File(it.path + ".part") })
            c.disconnect()
        }
    }

    private fun revOf(h16: String): Int? = gtrRow("SELECT r FROM t WHERE h=?", h16) { it.getInt(0) }

    /** the server has this line's voice (as the pack said, or as /dub answered) */
    fun hasAudio(k: String) = k in audio || gtrRow("SELECT a FROM t WHERE h=?", k) { it.getInt(0) } == 1

    /**
     * gtr 0.13.0 (owner's Realme 2026-11-22: no dub heard): the core sends a line to translate without its
     * speaker's name, and a line it has seen before (OCR off by a letter) never leaves the phone, so the
     * server had no voice for the named line the dub asks for. It is sent here, the name and all, with its
     * Persian; the server makes the voice (a few seconds) and answers when the file is there.
     */
    fun makeVoice(ctx: Context, k: String, en: String, tr: String, game: String = "gta6", all: Boolean = false, done: (Boolean) -> Unit) {
        val token = app.vitranslator.phone.ui.Gamefa.token(ctx)
        if (token.isEmpty()) return done(false)
        pool.execute {
            var ok = false
            try {
                val c = URL(app.vitranslator.phone.Gtr.url + "/dub").openConnection() as HttpURLConnection
                try {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.connectTimeout = 8000
                    c.readTimeout = 60000
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(JSONObject().put("key", token).put("en", en).put("tr", tr).apply { if (game != "gta6") put("game", game) }.apply { if (all) put("all", 1) }.put("inline", 1).toString().toByteArray()) }
                    if (c.responseCode == 200) {
                        val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                        ok = j.optBoolean("ok") && j.optString("k") == k
                        // (0.6.48, owner 2026-12-23: "the dub late in Evil": the voice comes in the same answer)
                        if (ok) keepVoice(k, j.optString("a"))
                    }
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                Log.w(TAG, "makeVoice", e)
            }
            if (ok) {
                audio.add(k)
                // (0.4.71: on the phone before its turn comes, not streamed when it plays)
                if (::audioDir.isInitialized && audioFile(k) == null) download(k)
            }
            done(ok)
        }
    }

    /** 0.6.48: the voice the server sent in its answer (gtr 0.67.0), kept as a downloaded one is */
    private fun keepVoice(k: String, a: String) {
        if (a.isEmpty() || !::audioDir.isInitialized) return
        val part = File(audioDir, "$k.m4a.${Thread.currentThread().id}.part")
        try {
            val b = android.util.Base64.decode(a, android.util.Base64.DEFAULT)
            if (b.size > 500) {
                part.writeBytes(b)
                part.renameTo(File(audioDir, "$k.m4a"))
            }
        } catch (e: Exception) {
            Log.w(TAG, "keepVoice", e) // (downloaded then, as before)
        } finally {
            part.delete()
        }
    }

    /** A line's dub kept on the phone, or null. */
    fun audioFile(k: String): File? = if (::audioDir.isInitialized) File(audioDir, "$k.m4a").takeIf { it.length() > 0 } else null

    /** Keep a line's dub on the phone (after it was streamed once). */
    fun cacheAudio(k: String) {
        if (!::audioDir.isInitialized || audioFile(k) != null) return
        pool.execute { download(k) }
    }

    /** The line's dub on the phone, fetched if it is not (0.6.51: what the TV is to say is given to it from here). */
    fun fetchAudio(k: String, done: () -> Unit) {
        pool.execute {
            if (::audioDir.isInitialized && audioFile(k) == null) download(k)
            done()
        }
    }

    private fun download(k: String): Boolean = AUDIO.any { download(it, k) }

    private fun download(base: String, k: String): Boolean {
        val c = URL(audioUrl(base, k)).openConnection() as HttpURLConnection
        // (0.4.71: one part file a download - the same voice may be fetched twice at once, for the queue and ahead)
        val part = File(audioDir, "$k.m4a.${Thread.currentThread().id}.part")
        return try {
            c.connectTimeout = 10000
            c.readTimeout = 30000
            if (c.responseCode != 200) return false
            c.inputStream.use { inp -> part.outputStream().use { inp.copyTo(it) } }
            part.renameTo(File(audioDir, "$k.m4a"))
        } catch (e: Exception) {
            false
        } finally {
            part.delete()
            c.disconnect()
        }
    }

    /**
     * The voices just ahead of where the player is (owner 2026-11-21: "not all of them; the next 10
     * minutes"): the server's most likely next lines after [k] (gtr /next, ~150 lines), downloaded one by
     * one; a newer call (the player moved on) stops the older one.
     */
    @Volatile
    private var aheadGen = 0
    private const val TV_SOON = 7

    fun ahead(ctx: Context, k: String) {
        if (!::audioDir.isInitialized) return
        val gen = ++aheadGen
        val token = app.vitranslator.phone.ui.Gamefa.token(ctx)
        pool.execute {
            try {
                val c = URL(app.vitranslator.phone.Gtr.url + "/next?n=150&k=" + k + "&key=" + token + (if (DubMore.on(ctx, DubMore.STREET) || DubMore.on(ctx, DubMore.PLAIN)) "&all=1" else "")).openConnection() as HttpURLConnection
                val keys = try {
                    c.connectTimeout = 8000
                    c.readTimeout = 15000
                    if (c.responseCode != 200) return@execute
                    JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("next") ?: return@execute
                } finally {
                    c.disconnect()
                }
                var got = 0
                // 0.6.78 (owner 2026-12-27): the first of them go on to a TV that says the dub, before their turn; the line itself first
                val tv = Dub.tvOut(ctx) && app.vitranslator.phone.App.core.tvSpeaks()
                val soon = ArrayList<String>()
                if (tv) audioFile(k)?.let { soon += it.path }
                for (i in 0 until keys.length()) {
                    if (gen != aheadGen) break
                    val n = keys.getString(i)
                    if (audioFile(n) == null && download(n) && ++got % 10 == 0) Storage.trim(ctx)
                    if (tv && i < TV_SOON) {
                        audioFile(n)?.let { soon += it.path }
                        if (i == TV_SOON - 1 || i == keys.length() - 1 || got > 0) app.vitranslator.phone.App.core.tvSoon(soon.toList())
                    }
                }
                if (got > 0) Storage.trim(ctx)
            } catch (e: Exception) {
                Log.w(TAG, "ahead", e)
            }
        }
    }

    /** The order the lines were seen in, for the server to learn what comes next (gtr /seq). */
    fun sendSeq(ctx: Context, keys: List<String>) {
        // (any other game: its lines stay on the phone, and are no part of what comes after what in gamefa's games)
        if (keys.size < 2 || packGame == OTHER) return
        val token = app.vitranslator.phone.ui.Gamefa.token(ctx)
        pool.execute {
            try {
                val c = URL(app.vitranslator.phone.Gtr.url + "/seq").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("key", token).put("keys", JSONArray(keys)).toString().toByteArray()) }
                c.responseCode
                c.disconnect()
            } catch (e: Exception) {
                // this stretch not counted
            }
        }
    }

    private fun serve() {
        val ss = try {
            ServerSocket(PORT, 50, InetAddress.getByName("127.0.0.1"))
        } catch (e: Exception) {
            Log.e(TAG, "port $PORT", e)
            return
        }
        while (true) {
            val s = try {
                ss.accept()
            } catch (e: Exception) {
                continue
            }
            // 0.4.44 (a crash in 0.4.22's report: "Broken pipe" in handle): the core gave up waiting and closed the
            // connection, or a read timed out - in a pool thread that closed the whole app. Now only that request ends.
            pool.execute {
                try {
                    handle(s)
                } catch (e: Exception) {
                    Log.w(TAG, "handle", e)
                    try {
                        s.close()
                    } catch (x: Exception) {
                        // already closed
                    }
                }
            }
        }
    }

    private fun handle(s: Socket) {
        s.use { sock ->
            sock.soTimeout = 90_000
            val input = BufferedInputStream(sock.getInputStream())
            // request line and headers
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) {
                val b = input.read()
                if (b < 0 || head.length > 16_000) return
                head.append(b.toChar())
            }
            val len = Regex("(?i)content-length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
            val body = ByteArray(len)
            var got = 0
            while (got < len) {
                val n = input.read(body, got, len - got)
                if (n < 0) break
                got += n
            }
            val t0 = System.currentTimeMillis()
            val (code, out) = try {
                answer(String(body))
            } catch (e: Exception) {
                500 to JSONObject().put("error", e.message ?: "error").toString()
            }
            // (0.4.98: a slow answer in all - this app's own part included - for the support report)
            if (System.currentTimeMillis() - t0 > 3000) noteAsk(t0, "whole answer slow, HTTP $code")
            val bytes = out.toByteArray()
            val w = sock.getOutputStream()
            w.write(("HTTP/1.1 $code OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray())
            w.write(bytes)
            w.flush()
        }
    }

    /** what the server says beside a translation (0.6.53: heard by those who chose the offline pack too) */
    private fun beside(text: String, code: Int) {
        try {
            val said = JSONObject(text)
            said.optString("notice").takeIf { it.isNotEmpty() }?.let { capNotice(it) }
            // 0.6.52 (owner 2026-12-24): another game is being played than the one chosen
            if (code == 200) WrongGame.heard(said.optJSONObject("wrong_game"))?.let { w -> appCtx?.let { notice(it, w, "بازی اشتباه انتخاب شده") } }
        } catch (_: Exception) {
        }
    }

    /** 0.4.62: the lines in no pack from gamefa's server (offline, when the internet is there); throws when it is not. */
    private fun forward(req: JSONObject, single: Boolean, texts: List<String>, out: Array<String?>, miss: List<Int>): Pair<Int, String> {
        val fwd = JSONObject(req.toString()).put("q", JSONArray(miss.map { texts[it] }))
        val c = URL(app.vitranslator.phone.Gtr.url + "/translate").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 5000
            c.readTimeout = 30000
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(fwd.toString().toByteArray()) }
            if (c.responseCode == 402) appCtx?.let { Sub.fresh(it, 5000) }
            if (c.responseCode != 200) throw java.io.IOException("HTTP " + c.responseCode)
            val text = c.inputStream.bufferedReader().use { it.readText() }
            beside(text, 200)
            val arr = JSONObject(text).getJSONArray("translatedText")
            for ((j, i) in miss.withIndex()) {
                val tr = arr.optString(j, texts[i])
                out[i] = tr
                if (tr != texts[i]) lines[Dub.key(texts[i], req.optString("game").ifEmpty { "gta6" })] = tr
            }
        } finally {
            c.disconnect()
        }
        val res = if (single) JSONObject().put("translatedText", out[0] ?: "") else JSONObject().put("translatedText", JSONArray(out.map { it ?: "" }))
        return 200 to res.toString()
    }

    /**
     * 0.4.69 (owner 2026-11-23: "when the day's dollar cap is full and the online translation stops, or a member's cap of
     * lines is full, a message to them that they can use the offline translation"): gtr's notice (Persian, with the way
     * out), once a day for the same text, as a message on the screen and a notification (the screen may be on the game)
     */
    private fun capNotice(text: String) {
        val ctx = appCtx ?: return
        if (isOffline(ctx)) return
        val sp = ctx.getSharedPreferences("gamefa", 0)
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        if (sp.getString("cap_notice", "") == day + "|" + text) return
        sp.edit().putString("cap_notice", day + "|" + text).apply()
        notice(ctx, text)
    }

    private fun notice(ctx: Context, text: String, title: String = "پیام گیمفا دربارهٔ ترجمه") {
        say(ctx, text)
        try {
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            nm.createNotificationChannel(android.app.NotificationChannel("gamefa-notice", "پیام‌های گیمفا", android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                android.app.PendingIntent.getActivity(ctx, 7, it, android.app.PendingIntent.FLAG_IMMUTABLE)
            }
            val b = android.app.Notification.Builder(ctx, "gamefa-notice")
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(android.app.Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
            if (open != null) b.setContentIntent(open)
            nm.notify(7001, b.build())
        } catch (_: Exception) {
        }
    }

    /** 0.4.98 (owner 2026-12-04, his phone: every translation 20 s): the last translations asked of gamefa's server - when, how long, the answer - for the support report */
    val lastAsks: java.util.concurrent.ConcurrentLinkedDeque<String> = java.util.concurrent.ConcurrentLinkedDeque()

    private fun noteAsk(t0: Long, what: String) {
        lastAsks.addLast(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + (System.currentTimeMillis() - t0) + " ms " + app.vitranslator.phone.Gtr.url + " " + what.take(160))
        while (lastAsks.size > 8) lastAsks.pollFirst()
    }

    /** 0.6.36 (owner 2026-12-22, Resident Evil): the game the core translates now; the dub's lines are that game's */
    @Volatile var game = "gta6"

    /** a line kept on the phone: GTA VI's from its packs too; another game's only from its own (0.6.53: its own whole pack too), never GTA VI's */
    private fun kept(t: String, g: String, near: Boolean): String? =
        (if (g == "gta6") line(Dub.key(t)) else lines[Dub.key(t, g)]) ?: fromVi(t, g) ?: (if (near) fromNear(t, g) else null)

    @Volatile
    private var closedAt = 0L

    /** No subscription (any more): said once, and the translation stops. */
    private fun subClosed(ctx: Context): Pair<Int, String> {
        val text = Sub.message(ctx).first
        val now = System.currentTimeMillis()
        if (now - closedAt > 20000) {
            closedAt = now
            android.util.Log.w("gfa-sub", "closed: " + Sub.line(ctx))
            notice(ctx, text)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (!Sub.allowed(ctx)) TranslateService.stop(ctx) }, 1500)
        }
        return 402 to JSONObject().put("error", text).toString()
    }

    /** F246: any other game than gamefa's own (config.rs MORE_GAMES) */
    const val OTHER = "other"

    private val askers = Executors.newCachedThreadPool { r -> Thread(r, "gamefa-ask").apply { isDaemon = true } }

    /** The server's answer for [miss], heard to its end even when it is not waited for: what it gives is kept for the next time. */
    private fun heard(ctx: Context, req: JSONObject, texts: List<String>, miss: List<Int>, g: String): Pair<Int, String> {
        val t0 = System.currentTimeMillis()
        try {
            val c = URL(app.vitranslator.phone.Gtr.url + "/translate").openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 5000
                c.readTimeout = 30000
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject(req.toString()).put("q", JSONArray(miss.map { texts[it] })).toString().toByteArray()) }
                val code = c.responseCode
                if (code == 502 || code == 504 || code >= 520) app.vitranslator.phone.Gtr.failed()
                val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                val took = System.currentTimeMillis() - t0
                noteAsk(t0, "${miss.size} lines HTTP $code")
                if (code >= 500 || took > PhoneTr.PATIENCE_MS) PhoneTr.serverFailed() else PhoneTr.serverAnswered()
                if (code == 402) Sub.ask(ctx)
                if (code == 200) {
                    beside(text, code)
                    val arr = JSONObject(text).getJSONArray("translatedText")
                    for ((j, i) in miss.withIndex()) arr.optString(j, texts[i]).let { if (it != texts[i]) lines[Dub.key(texts[i], g)] = it }
                    if (OfflineSeen.waiting) pool.execute { OfflineSeen.flush(ctx) }
                }
                return code to text
            } finally {
                c.disconnect()
            }
        } catch (e: java.io.IOException) {
            noteAsk(t0, "${miss.size} lines " + e.javaClass.simpleName + ": " + (e.message ?: ""))
            PhoneTr.serverFailed()
            // (0.4.81: no internet: the English kept, sent when it is back)
            OfflineSeen.add(ctx, g, miss.map { texts[it] })
            throw e
        }
    }

    /** [miss] from the server if it answers in time, and what it did not give from the phone itself ("rough": shown, never kept). */
    private fun withPhone(ctx: Context, req: JSONObject, single: Boolean, texts: List<String>, out: Array<String?>, miss: List<Int>, g: String): Pair<Int, String> {
        var left: List<Int> = miss
        if (g != OTHER) {
            val asked = askers.submit(java.util.concurrent.Callable { heard(ctx, req, texts, miss, g) })
            // (F255: the phone's own words are up for it already: they stay, and the server's come with the next reading)
            val wait = if (PhoneTr.isUp(texts[miss[0]], g)) 0L else PhoneTr.patience()
            // (nothing of this kind on the phone: the server's word is waited for as before)
            val said = try {
                asked.get(wait, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (e: java.util.concurrent.TimeoutException) {
                if (wait > 0) {
                    PhoneTr.serverFailed()
                    PhoneTr.why = "server slow"
                }
                null
            } catch (e: java.util.concurrent.ExecutionException) {
                PhoneTr.why = "no answer: " + (e.cause?.javaClass?.simpleName ?: "")
                null
            }
            if (said != null) {
                val (code, text) = said
                if (code == 402 && !Sub.allowed(ctx)) return subClosed(ctx)
                // (429, 408: the server has no time for it now: the phone does it)
                if (code in 400..499 && code != 429 && code != 408) return code to text.ifEmpty { JSONObject().put("error", "HTTP $code").toString() }
                val j = if (code == 200) JSONObject(text) else null
                if (j != null) {
                    val arr = j.getJSONArray("translatedText")
                    for ((n, i) in miss.withIndex()) out[i] = arr.optString(n, texts[i])
                }
                // (a day's cap: its lines come back in English beside the server's word for it; without one, they are not Persian's to have)
                left = when {
                    j == null -> miss
                    j.optString("reason").isNotEmpty() -> miss.filter { out[it] == texts[it] }
                    else -> emptyList()
                }
                if (left.isNotEmpty()) PhoneTr.why = if (j == null) "HTTP $code" else j.optString("reason")
            }
        } else {
            PhoneTr.why = "other game"
            if (!PhoneTr.ready(ctx)) needsTool(ctx)
        }
        val doc = req.optString("page") == "doc"
        val end = System.currentTimeMillis() + (if (doc) 15_000 else 6_000)
        var rough = false
        for ((n, i) in left.withIndex()) {
            // (the coloured words of a line are asked beside it: only the line itself here)
            val part = i > 0 && !doc && texts[0].contains(texts[i].removePrefix("the ").trimEnd('.'), true)
            val fa = if (part || System.currentTimeMillis() > end || !PhoneTr.ready(ctx)) null else PhoneTr.line(ctx, texts[i], g, quick = n > 0, patient = doc)
            if (fa != null) {
                rough = true
                PhoneTr.remember(fa)
            }
            out[i] = fa ?: out[i] ?: texts[i]
        }
        val res = if (single) JSONObject().put("translatedText", out[0] ?: "") else JSONObject().put("translatedText", JSONArray(out.map { it ?: "" }))
        // (what came back in English is not remembered either: the server has not refused it)
        if (rough || left.isNotEmpty()) res.put("rough", true)
        return 200 to res.toString()
    }

    @Volatile
    private var toldAt = 0L

    /** «بازی‌های دیگر» without its tool: said once in a while, with where it is. */
    private fun needsTool(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - toldAt < 600_000) return
        toldAt = now
        notice(ctx, if (PhoneTr.on(ctx)) "مدل «ترجمهٔ خود گوشی» (حدود ۳۰ مگابایت) هنوز دانلود نشده است. اینترنت گوشی را وصل نگه دارید؛ آماده که شد، زیرنویس می‌آید."
            else "برای «بازی‌های دیگر» باید «ترجمهٔ خود گوشی» را در «منبع ترجمه» روشن کنید.")
    }

    /** The LibreTranslate answer: kept lines at once, the others from gamefa's server. */
    private fun answer(body: String): Pair<Int, String> {
        val req = JSONObject(body)
        // (only this app's own core: it sends the member's key; another app on the phone does not know it)
        val token = appCtx?.let { app.vitranslator.phone.ui.Gamefa.token(it) } ?: ""
        if (token.isEmpty() || req.optString("api_key") != token) return 403 to JSONObject().put("error", "forbidden").toString()
        // 0.6.38: no subscription, no translation: not from the packs on the phone either
        appCtx?.let { ctx ->
            Sub.fresh(ctx)
            if (!Sub.allowed(ctx)) return subClosed(ctx)
        }
        val single = req.opt("q") is String
        val texts = if (single) listOf(req.getString("q")) else req.getJSONArray("q").let { a -> (0 until a.length()).map { a.getString(it) } }
        // 0.6.31 (owner 2026-12-22: "less delay"): the core asks, at a line's first reading, whether the packs on the phone have
        // it exactly: then it is no misreading and is not read a second time first (nothing is sent anywhere)
        val g = req.optString("game").ifEmpty { "gta6" }
        game = g
        if (g != packGame) appCtx?.let { useGame(it, g) }
        if (req.optBoolean("local")) {
            return 200 to JSONObject().put("known", texts.isNotEmpty() && texts.all { kept(it, g, near = false) != null }).toString()
        }
        val out = arrayOfNulls<String>(texts.size)
        val miss = ArrayList<Int>()
        for ((i, t) in texts.withIndex()) {
            val tr = if (t.isBlank()) t else kept(t, g, near = true)
            if (tr != null) out[i] = tr else miss.add(i)
        }
        // 0.4.62 (a player 2026-11-23: "offline mostly brings the English"; the packs have about half the lines players see):
        // offline, a line in none of the packs is still asked of gamefa's server when the internet is there; with no internet
        // it stays English (never an error)
        val offline = appCtx?.let { isOffline(it) } == true
        // F246: what no pack has and the server cannot give now, the phone translates itself (any other game: it alone does)
        if (miss.isNotEmpty()) appCtx?.let { PhoneTr.prepare(it) }
        if (miss.isNotEmpty()) appCtx?.let { ctx -> if (g == OTHER || PhoneTr.ready(ctx)) return withPhone(ctx, req, single, texts, out, miss, g) }
        if (miss.isNotEmpty() && offline) {
            try {
                val r = forward(req, single, texts, out, miss)
                // (0.4.81: the internet is there: the lines kept while it was not go to gamefa's server)
                appCtx?.let { ctx -> pool.execute { OfflineSeen.flush(ctx) } }
                return r
            } catch (e: Exception) {
                // 0.4.81 (owner 2026-11-24: "use the games of those who play offline to make our offline pack bigger"): no
                // answer at all (no internet) -> the English kept and sent when the internet is back (OfflineSeen)
                if (e.message?.startsWith("HTTP ") != true) appCtx?.let { ctx -> OfflineSeen.add(ctx, g, miss.map { texts[it] }) }
                for (i in miss) out[i] = texts[i]
                miss.clear()
            }
        }
        if (miss.isNotEmpty()) {
            val fwd = JSONObject(req.toString()).put("q", JSONArray(miss.map { texts[it] }))
            val c = URL(app.vitranslator.phone.Gtr.url + "/translate").openConnection() as HttpURLConnection
            val t0 = System.currentTimeMillis()
            try {
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 10000
                c.readTimeout = 60000
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(fwd.toString().toByteArray()) }
                val code = c.responseCode
                // (0.4.79: the CDN could not reach gamefa's server: look at the backup address)
                if (code == 502 || code == 504 || code >= 520) app.vitranslator.phone.Gtr.failed()
                val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                // 0.4.69 (owner 2026-11-23: a cap full -> "you can use the offline translation"): gtr 0.30.1's notice
                beside(text, code)
                noteAsk(t0, "${miss.size} lines HTTP $code")
                if (code == 402) appCtx?.let { ctx ->
                    Sub.ask(ctx)
                    if (!Sub.allowed(ctx)) return subClosed(ctx)
                }
                if (code != 200) return code to text.ifEmpty { JSONObject().put("error", "HTTP $code").toString() }
                val arr = JSONObject(text).getJSONArray("translatedText")
                for ((j, i) in miss.withIndex()) {
                    val tr = arr.optString(j, texts[i])
                    out[i] = tr
                    if (tr != texts[i]) lines[Dub.key(texts[i], req.optString("game").ifEmpty { "gta6" })] = tr
                }
            } catch (e: Exception) {
                noteAsk(t0, "${miss.size} lines " + e.javaClass.simpleName + ": " + (e.message ?: ""))
                // 0.6.53: the game's whole pack is on the phone and the internet went: as with «ترجمهٔ آفلاین», English, no error
                if (e !is java.io.IOException || g != packGame || db == null) throw e
                appCtx?.let { ctx -> OfflineSeen.add(ctx, g, miss.map { texts[it] }) }
                for (i in miss) out[i] = texts[i]
            } finally {
                c.disconnect()
            }
        }
        val res = if (single) JSONObject().put("translatedText", out[0] ?: "") else JSONObject().put("translatedText", JSONArray(out.map { it ?: "" }))
        return 200 to res.toString()
    }
}
