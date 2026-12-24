package app.vitranslator.phone.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.util.Base64
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.vitranslator.phone.Gtr
import app.vitranslator.phone.run.DevKey
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * gamefa 0.4.91 (owner 2026-11-27, N5): «نقشهٔ بازی‌ها». The page is the app's own (assets/map: the games' boxes, then
 * that game's map with Leaflet); it asks https://gfmap.local/t/<game>/<z>/<x>/<y> and /f/<game>/<file>, and these come
 * from gtr's /map/ for this phone only, opened here with the map key gtr wrapped for this phone's key. Kept on the
 * phone as they came (cacheDir/map), opened again each time; nothing of the map is ever a plain link.
 * (owner 2026-11-27, Gamefa Test b139: "on «نقشه» I don't want the bottom menu to go; the header with the categories
 * button went under the camera and the card under the phone's 3 buttons"): a pane of the app's own screen, as the
 * other tabs (was its own MapActivity, edge to edge), so the bottom menu stays and the page sits between the app's
 * top and that menu.
 */
class MapPane(private val ctx: Activity) {
    /** The pane's view (made once). */
    val web: WebView by lazy { make() }

    @SuppressLint("SetJavaScriptEnabled")
    private fun make(): WebView {
        val w = WebView(ctx).apply {
            setBackgroundColor(Color.parseColor("#0e1116"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                    val u = req.url
                    // (a.gfmap.local … d.gfmap.local: the tiles' four names, for more at once)
                    if (u.host != HOST && u.host?.endsWith(".$HOST") != true) return empty(404)
                    // 0.5.3 (N3): the ticks kept on the server
                    if (u.path == "/done") return done(u.encodedQuery ?: "")
                    return answer(u.path ?: "/")
                }

                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) =
                    req.url.host != HOST && req.url.host?.endsWith(".$HOST") != true
            }
        }
        w.addJavascriptInterface(Dl(), "GfMapApp")
        w.loadUrl("https://$HOST/index.html")
        prefetch("gta6")
        return w
    }

    /** Back inside the map (a game's map -> the games' boxes); [done] gets false when the page had nothing to go back to. */
    fun back(done: (Boolean) -> Unit) {
        web.evaluateJavascript("window.gfBack && window.gfBack()") { r -> done(r == "true") }
    }

    /**
     * 0.5.3 (N3, owner 2026-12-05: "deleting the app must not lose the map's ticks; the trophies and achievements got too,
     * all on the server"): the page's «پیدا کردم» and trophies through gtr's /map/done, with the member's key.
     */
    private fun done(query: String): WebResourceResponse {
        val token = Gamefa.token(ctx)
        if (token.isEmpty() || query.contains("key=")) return empty(403)
        return try {
            val c = URL(Gtr.url + "/map/done?key=" + java.net.URLEncoder.encode(token, "UTF-8") + "&" + query).openConnection() as HttpURLConnection
            c.connectTimeout = 10000
            c.readTimeout = 12000
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            c.disconnect()
            WebResourceResponse("application/json", "utf-8", code, if (code == 200) "OK" else "Error", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(body))
        } catch (e: Exception) {
            empty(503)
        }
    }

    private fun answer(path: String): WebResourceResponse {
        val p = path.trimStart('/')
        if (p.startsWith("t/") || p.startsWith("f/") || p.startsWith("i/")) return remote(p)
        // the page itself, Leaflet and the app's font
        val name = if (p.startsWith("fonts/")) p else "map/" + p.ifEmpty { "index.html" }
        if (name.contains("..")) return empty(404)
        return try {
            WebResourceResponse(mime(name), if (name.endsWith(".html") || name.endsWith(".js") || name.endsWith(".css")) "utf-8" else null, ctx.assets.open(name))
        } catch (e: Exception) {
            empty(404)
        }
    }

    /** when this map's tiles were last repaired on the server (ms), as its data.json said; 0 = never */
    private fun tilesAt(game: String) = ctx.getSharedPreferences("gamefa", Context.MODE_PRIVATE).getLong("map_tiles_$game", 0)

    private fun remote(p: String): WebResourceResponse {
        if (!PATH.matches(p) || p.contains("..")) return empty(404)
        val cache = File(ctx.cacheDir, "map/" + p + ".gfm")
        val none = File(ctx.cacheDir, "map/" + p + ".none")
        // (a tile the server had not, sea: not asked again for 3 days - the server may have it by then)
        if (none.exists() && p.startsWith("t/")) {
            if (System.currentTimeMillis() - none.lastModified() < 3 * 24 * 3600 * 1000L) return empty(404)
            none.delete()
        }
        // (owner 2026-11-27: "not a loading every time the app opens; some of it offline"): what the phone has opens at
        // once, without the internet; the game's data, a day old, is asked again behind it for the next time
        // (0.6.53, F222: tiles repaired on the server - black round some maps - stayed as they were on every phone that had
        // seen them): one kept from before its map's repair comes again when it is looked at, the kept one without internet
        val stale = p.startsWith("t/") && cache.exists() && MapTiles.stale(cache.lastModified(), tilesAt(p.split('/')[1]))
        val body: ByteArray
        // (0.4.94, owner F072: RDR2's icons stayed black - the phone showed its kept data.json and fetched the new one
        // only for the next time): a game's data (f/) comes fresh from the server each time the map opens, the kept
        // copy only without the internet
        val fresh = if (p.startsWith("f/") || stale) fetch(p, quick = true).second else null
        if (fresh != null) {
            body = fresh
        } else if (cache.exists()) {
            body = cache.readBytes()
            val old = !p.startsWith("t/") && !p.startsWith("i/") && System.currentTimeMillis() - cache.lastModified() > 3600 * 1000L /* (0.4.94: a game's data asked again behind it after an hour, not a day: a fix on the server shows the next time) */
            if (old) Thread { fetch(p) }.start()
        } else {
            val (code, got) = fetch(p)
            body = got ?: return empty(code)
        }
        // (0.4.94, F071: a tile kept from before that no longer opens - the map's key asked again - is fetched again
        // at once, not left empty)
        val plain = open(p, body) ?: run {
            cache.delete()
            val (code, again) = fetch(p)
            again?.let { open(p, it) } ?: return empty(if (again == null) code else 409)
        }
        if (fresh != null && p.startsWith("f/") && p.endsWith("/data.json")) MapTiles.at(plain).let { at ->
            val g = p.split('/')[1]
            if (at != tilesAt(g)) ctx.getSharedPreferences("gamefa", Context.MODE_PRIVATE).edit().putLong("map_tiles_$g", at).apply()
        }
        return WebResourceResponse(if (p.startsWith("t/") || p.startsWith("i/")) "image/jpeg" else mime(p), null, ByteArrayInputStream(plain)).apply {
            responseHeaders = mapOf("Cache-Control" to "no-store")
        }
    }

    /** One file from gtr's /map/, kept on the phone as it came (encrypted): (HTTP code, the body or null). */
    private fun fetch(p: String, quick: Boolean = false, tries: Int = 0): Pair<Int, ByteArray?> {
        val cache = File(ctx.cacheDir, "map/" + p + ".gfm")
        val none = File(ctx.cacheDir, "map/" + p + ".none")
        val token = Gamefa.token(ctx)
        val dev = DevKey.idNow(ctx, token) ?: return DevKey.mapCode() to null
        val c = URL(Gtr.url + "/map/" + p).openConnection() as HttpURLConnection
        return try {
            // (quick: the data before the kept copy - a slow internet does not hold the map up long)
            c.connectTimeout = if (quick) 5000 else 15000
            c.readTimeout = if (quick) 10000 else 30000
            c.setRequestProperty("X-Gtr-Key", token)
            c.setRequestProperty("X-Gtr-Dev", dev)
            val code = c.responseCode
            // (owner 2026-12-05: "«امروز بیش از حد از نقشه…» for no one"): 429 is only the server's limit of tiles a
            // second (a fast move, a download): asked again a moment later, never shown
            if (code == 429 && tries < 4) {
                c.errorStream?.close()
                Thread.sleep(600L * (tries + 1))
                return fetch(p, quick, tries + 1)
            }
            if (code == 404 && p.startsWith("t/")) {
                none.parentFile?.mkdirs()
                none.writeBytes(ByteArray(0))
            }
            if (code == 409) {
                // (gtr no longer knows the id: registered again and asked once more at once)
                DevKey.forget(ctx)
                c.errorStream?.close()
                if (tries < 4) return fetch(p, quick, 4)
            }
            if (code != 200) {
                c.errorStream?.close()
                code to null
            } else {
                val b = c.inputStream.use { it.readBytes() }
                cache.parentFile?.mkdirs()
                val tmp = File(cache.path + ".tmp")
                tmp.writeBytes(b)
                tmp.renameTo(cache)
                // (no disconnect after a good answer: the connection is used again for the next tile, no new TLS each time)
                200 to b
            }
        } catch (e: Exception) {
            Log.w(TAG, "map $p", e)
            c.disconnect()
            0 to null
        }
    }

    /**
     * (owner 2026-11-27: "at least the map at a low quality offline"): the first time, the whole map down to zoom
     * [PRE_ZOOM] (GTA VI: 614 tiles, ~10 MB) is kept on the phone behind the page, a few at a time; then only the
     * closer tiles the player looks at come from the internet. Once a game is done, not again.
     */
    private fun prefetch(game: String) {
        val (z0, x0, y0) = ROOTS[game] ?: return
        val sp = ctx.getSharedPreferences("gamefa", 0)
        if (sp.getInt("map_pre_$game", 0) >= PRE_VERSION) return
        Thread {
            Thread.sleep(3000)
            val todo = ArrayList<String>()
            for (z in z0..PRE_ZOOM) {
                val n = 1 shl (z - z0)
                for (x in x0 * n until (x0 + 1) * n) for (y in y0 * n until (y0 + 1) * n) todo.add("t/$game/$z/$x/$y")
            }
            val left = todo.filter { !File(ctx.cacheDir, "map/$it.gfm").exists() && !File(ctx.cacheDir, "map/$it.none").exists() }
            val failed = java.util.concurrent.atomic.AtomicInteger()
            val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
            for (p in left) pool.execute {
                if (failed.get() < 20) {
                    val (code, _) = fetch(p)
                    if (code != 200 && code != 404) failed.incrementAndGet()
                    Thread.sleep(80)
                }
            }
            pool.shutdown()
            pool.awaitTermination(30, java.util.concurrent.TimeUnit.MINUTES)
            // (no internet or a refusal: tried again the next time the map opens)
            if (failed.get() == 0) sp.edit().putInt("map_pre_$game", PRE_VERSION).apply()
        }.apply { isDaemon = true }.start()
    }

    /**
     * (owner 2026-12-05: "whoever wants can download the whole map, for speed"): the page gives a map's tiles (each zoom
     * [z, x0, x1, y0, y1]); they are fetched a few at a time into the same place the map keeps the ones it saw (sealed
     * as they came), so they open at once and without the internet. One download at a time; on after the map is left.
     */
    private inner class Dl {
        @android.webkit.JavascriptInterface
        fun state(game: String): String = synchronized(MapPane) {
            val o = org.json.JSONObject()
            val mine = dlGame == game
            o.put("running", mine && dlRunning)
            o.put("got", if (mine) dlGot.get() else ctx.getSharedPreferences("gamefa", 0).getInt("map_dl_got_$game", 0))
            o.put("total", if (mine) dlTotal else ctx.getSharedPreferences("gamefa", 0).getInt("map_dl_total_$game", 0))
            o.put("done", ctx.getSharedPreferences("gamefa", 0).getBoolean("map_dl_done_$game", false))
            o.put("error", if (mine) dlError else "")
            o.put("free", ctx.cacheDir.usableSpace / 1048576)
            o.toString()
        }

        @android.webkit.JavascriptInterface
        fun stop() {
            dlStop = true
        }

        @android.webkit.JavascriptInterface
        fun drop(game: String) {
            if (!Regex("[a-z0-9]{2,12}").matches(game) || (dlRunning && dlGame == game)) return
            Thread {
                File(ctx.cacheDir, "map/t/$game").deleteRecursively()
                ctx.getSharedPreferences("gamefa", 0).edit().remove("map_dl_got_$game").remove("map_dl_done_$game")
                    .remove("map_pre_$game").apply()
            }.start()
        }

        @android.webkit.JavascriptInterface
        fun start(game: String, zooms: String, total: Int, mb: Int) {
            if (!Regex("[a-z0-9]{2,12}").matches(game)) return
            synchronized(MapPane) {
                if (dlRunning) return
                dlRunning = true
                dlStop = false
                dlGame = game
                dlTotal = total
                dlError = ""
                dlGot.set(0)
            }
            Thread {
                val sp = ctx.getSharedPreferences("gamefa", 0)
                // (marked at once: the app's cache cleaning leaves this map alone from now on)
                sp.edit().putInt("map_dl_got_$game", maxOf(1, sp.getInt("map_dl_got_$game", 0))).apply()
                try {
                    // (room: what is left of it, and 100 MB the phone keeps for itself)
                    if (ctx.cacheDir.usableSpace / 1048576 < mb + 100L) {
                        dlError = "جای خالی گوشی کافی نیست (حدود ${mb + 100} مگابایت لازم است)."
                        return@Thread
                    }
                    val todo = ArrayList<String>()
                    val a = org.json.JSONArray(zooms)
                    for (i in 0 until a.length()) {
                        val zz = a.getJSONArray(i)
                        val z = zz.getInt(0)
                        if (z !in 0..20) continue
                        for (x in zz.getInt(1)..zz.getInt(2)) for (y in zz.getInt(3)..zz.getInt(4)) {
                            val t = "t/$game/$z/$x/$y"
                            if (File(ctx.cacheDir, "map/$t.gfm").exists() || File(ctx.cacheDir, "map/$t.none").exists()) dlGot.incrementAndGet() else todo.add(t)
                        }
                    }
                    val failed = java.util.concurrent.atomic.AtomicInteger()
                    val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
                    for (t in todo) pool.execute {
                        if (dlStop || failed.get() >= 30) return@execute
                        val (code, _) = fetch(t)
                        if (code == 200 || code == 404) {
                            dlGot.incrementAndGet()
                            failed.set(0)
                        } else {
                            failed.incrementAndGet()
                            Thread.sleep(1000)
                        }
                    }
                    pool.shutdown()
                    pool.awaitTermination(6, java.util.concurrent.TimeUnit.HOURS)
                    val got = dlGot.get()
                    sp.edit().putInt("map_dl_got_$game", got).putInt("map_dl_total_$game", total)
                        .putBoolean("map_dl_done_$game", got >= total).apply()
                    if (failed.get() >= 30) dlError = "دانلود قطع شد (اینترنت یا سرور). دوباره «ادامهٔ دانلود» را بزنید."
                } catch (e: Exception) {
                    Log.w(TAG, "map dl", e)
                    dlError = "دانلود قطع شد. دوباره امتحان کنید."
                } finally {
                    sp.edit().putInt("map_dl_got_$game", dlGot.get()).putInt("map_dl_total_$game", total).apply()
                    dlRunning = false
                }
            }.apply { isDaemon = true }.start()
        }
    }

    /** "GFM1", a 12-byte nonce, then AES-GCM of the file with the path (after /map/) as its additional data. */
    private fun open(p: String, b: ByteArray): ByteArray? {
        if (b.size < 32 || String(b, 0, 4) != "GFM1") return null
        val k = key() ?: return null
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, b, 4, 12))
            c.updateAAD(p.toByteArray())
            c.doFinal(b, 16, b.size - 16)
        } catch (e: Exception) {
            // (a key gtr no longer gives: asked again once)
            synchronized(MapPane) { mapKey = null }
            ctx.getSharedPreferences("gamefa", 0).edit().remove("map_key_w").apply()
            null
        }
    }

    private fun key(): ByteArray? = synchronized(MapPane) {
        mapKey?.let { return it }
        // (2026-11-27: kept on the phone wrapped for this phone's own key, so the map opens without the internet; only
        // this phone's key store opens it)
        val sp = ctx.getSharedPreferences("gamefa", 0)
        sp.getString("map_key_w", null)?.let { w ->
            try {
                return DevKey.unwrap(Base64.decode(w, Base64.DEFAULT)).also { mapKey = it }
            } catch (e: Exception) {
                sp.edit().remove("map_key_w").apply()
            }
        }
        val token = Gamefa.token(ctx)
        val dev = DevKey.idNow(ctx, token) ?: return null
        val c = URL(Gtr.url + "/map/key").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(org.json.JSONObject().put("key", token).put("dev", dev).toString().toByteArray()) }
            if (c.responseCode == 409) DevKey.forget(ctx)
            if (c.responseCode != 200) return null
            val k = org.json.JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optString("k")
            DevKey.unwrap(Base64.decode(k, Base64.DEFAULT)).also {
                mapKey = it
                sp.edit().putString("map_key_w", k).apply()
            }
        } catch (e: Exception) {
            Log.w(TAG, "map key", e)
            null
        } finally {
            c.disconnect()
        }
    }

    private fun mime(n: String) = when {
        n.endsWith(".html") -> "text/html"
        n.endsWith(".js") -> "application/javascript"
        n.endsWith(".css") -> "text/css"
        n.endsWith(".json") -> "application/json"
        n.endsWith(".png") -> "image/png"
        n.endsWith(".ttf") -> "font/ttf"
        else -> "application/octet-stream"
    }

    private fun empty(code: Int) = WebResourceResponse("text/plain", null, ByteArrayInputStream(ByteArray(0))).apply {
        val c = if (code in 200..599) code else 502
        setStatusCodeAndReasonPhrase(c, if (c == 200) "OK" else "Error")
    }

    companion object {
        private const val TAG = "Map"
        private const val HOST = "gfmap.local"
        /** the map key, in memory only */
        @Volatile private var mapKey: ByteArray? = null
        // (the whole map's download: one at a time, for the whole app)
        @Volatile private var dlRunning = false
        @Volatile private var dlStop = false
        @Volatile private var dlGame = ""
        @Volatile private var dlTotal = 0
        @Volatile private var dlError = ""
        private val dlGot = java.util.concurrent.atomic.AtomicInteger()
        private val PATH = Regex("""[tfi]/[a-z0-9]{2,12}/[a-z0-9./-]{1,48}""")
        /** each game's whole-map tile (zoom, x, y): every tile of the map is under it */
        private val ROOTS = mapOf("gta6" to Triple(8, 127, 127))
        private const val PRE_ZOOM = 13
        private const val PRE_VERSION = 1
    }
}
