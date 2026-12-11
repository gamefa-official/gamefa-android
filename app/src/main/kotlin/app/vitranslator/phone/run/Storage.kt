package app.vitranslator.phone.run

import android.content.Context
import android.util.Log
import java.io.File

/**
 * gamefa (owner 2026-11-21: "do not fill the players' phones: the app is ~70 MB, at most ~130 MB in
 * all, the site's cache and everything else included"). Everything the app keeps beside its own
 * install stays under [BUDGET] (60 MB): the dub voices under [AUDIO_CAP] (35 MB, the least recently
 * played go first: a played file is touched), and above the budget the site pages' cache (WebView) is
 * emptied, then older voices. Run at start, after downloads, and from «درباره».
 */
object Storage {
    // 0.5.3 (owner 2026-12-05: "the app's cache settable by the players: 100 MB by default, up to 1 GB"): the budget is the
    // player's choice (pref cache_mb); the voices may take 58% of it (35 of the old 60 MB)
    val CHOICES = listOf(100, 200, 300, 500, 1000)
    const val DEFAULT_MB = 100

    fun budgetMb(ctx: Context): Int = ctx.getSharedPreferences("gamefa", 0).getInt("cache_mb", DEFAULT_MB).coerceIn(CHOICES.first(), CHOICES.last())
    fun setBudgetMb(ctx: Context, mb: Int) = ctx.getSharedPreferences("gamefa", 0).edit().putInt("cache_mb", mb.coerceIn(CHOICES.first(), CHOICES.last())).apply()
    fun budget(ctx: Context): Long = budgetMb(ctx) * 1024L * 1024
    fun audioCap(ctx: Context): Long = budget(ctx) * 58 / 100
    private const val TAG = "Storage"

    /** The last lines of a text file, from its last [bytes] only (a log can be many MB). */
    fun tail(f: File, bytes: Int): List<String> = java.io.RandomAccessFile(f, "r").use { r ->
        val from = maxOf(0L, r.length() - bytes)
        r.seek(from)
        val b = ByteArray((r.length() - from).toInt())
        r.readFully(b)
        // (cut in the middle of a line: that piece goes)
        String(b, Charsets.UTF_8).lines().let { if (from > 0) it.drop(1) else it }.dropLastWhile { it.isEmpty() }
    }

    fun size(f: File): Long = when {
        !f.exists() -> 0
        f.isFile -> f.length()
        else -> f.listFiles()?.sumOf { size(it) } ?: 0
    }

    private fun webCaches(ctx: Context): List<File> {
        val data = File(ctx.applicationInfo.dataDir)
        return listOf(
            File(data, "app_webview/Default/HTTP Cache"),
            File(data, "app_webview/Default/Code Cache"),
            File(data, "app_webview/Default/GPUCache"),
            File(data, "app_webview/Default/Service Worker/CacheStorage"),
            ctx.cacheDir,
        )
    }

    /**
     * 0.5.0 (owner 2026-12-05: the whole map downloaded by whoever wants it): a map the player downloaded is outside the
     * 60 MB, as the whole offline pack (its room checked before), and never emptied with the cache; only «حذف» takes it.
     */
    private fun keptMaps(ctx: Context): List<File> {
        val sp = ctx.getSharedPreferences("gamefa", 0)
        return File(ctx.cacheDir, "map/t").listFiles()?.filter { it.isDirectory && sp.getInt("map_dl_got_" + it.name, 0) > 0 } ?: emptyList()
    }

    /** Everything kept, in bytes (files, cache, the WebView's data, a downloaded update); a downloaded map not counted. */
    fun used(ctx: Context): Long =
        size(ctx.filesDir) + size(ctx.cacheDir) - keptMaps(ctx).sumOf { size(it) } + size(File(ctx.applicationInfo.dataDir, "app_webview")) +
            (ctx.getExternalFilesDir(null)?.let { size(it) } ?: 0)

    private fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /**
     * gamefa (owner 2026-11-21: "not several versions on the phone; once the new one is installed the old
     * file goes; no extra files"): every update APK this app downloaded that is not newer than the
     * version now installed (the download list holds only this app's own downloads, so their files go
     * too, even the ones older versions put in Download). [all]: every finished one, newer included.
     */
    fun cleanApks(ctx: Context, all: Boolean = false) {
        try {
            val now = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
            val dm = ctx.getSystemService(android.app.DownloadManager::class.java) ?: return
            val gone = ArrayList<Long>()
            dm.query(android.app.DownloadManager.Query())?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_ID))
                    val title = c.getString(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TITLE)) ?: ""
                    val st = c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS))
                    val v = Regex("^Gamefa-([0-9.]+)\\.apk$").find(title)?.groupValues?.get(1) ?: continue
                    val finished = st == android.app.DownloadManager.STATUS_SUCCESSFUL || st == android.app.DownloadManager.STATUS_FAILED
                    if (finished && (all || !newer(v, now))) gone += id
                }
            }
            if (gone.isNotEmpty()) dm.remove(*gone.toLongArray())
            // (and anything left in the app's own download folder that is not newer)
            ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)?.listFiles()?.forEach { f ->
                // (a half download of a newer version, ".part", stays: it is carried on from where it stopped)
                // (0.4.94: and never the update being downloaded or waiting for «نصب» - this runs while voices download
                // too; Gamefa Test's "Gamefa-0.4.94-b154.apk" was not known here and went away under the download or
                // the installer: from 0% again, or "There was a problem parsing the package")
                if (app.vitranslator.phone.ui.About.inUse(f.name)) return@forEach
                val m = Regex("^(?:Gamefa|testgamefa)-([0-9.]+)(-b([0-9]+))?\\.apk(\\.part)?$").find(f.name)
                val v = m?.groupValues?.get(1)
                val build = m?.groupValues?.get(3)?.toIntOrNull()
                val newerOne = when {
                    v == null -> false
                    build != null -> app.vitranslator.phone.BuildConfig.TEST_APP && build > app.vitranslator.phone.BuildConfig.TEST_BUILD
                    else -> newer(v, now)
                }
                if (all || !newerOne) f.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "apks", e)
        }
    }

    private fun audioFiles(ctx: Context): List<File> =
        File(ctx.filesDir, "audio").listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: emptyList()

    private fun clear(f: File) {
        if (!f.exists()) return
        f.listFiles()?.forEach { c -> if (c.isDirectory) c.deleteRecursively() else c.delete() }
    }

    /** [f] emptied, but the folders in [keep] (and the folders on the way to them) stay. */
    private fun clearBut(f: File, keep: Set<String>) {
        f.listFiles()?.forEach { c ->
            val p = c.canonicalPath
            when {
                p in keep -> {}
                c.isDirectory && keep.any { it.startsWith("$p/") } -> clearBut(c, keep)
                c.isDirectory -> c.deleteRecursively()
                else -> c.delete()
            }
        }
    }

    /** Under the caps. [webToo]: empty the site's cache even when under the budget (the «درباره» button). */
    @Synchronized
    fun trim(ctx: Context, webToo: Boolean = false) {
        cleanApks(ctx, all = webToo)
        try {
            // the voices: oldest played first
            var audio = audioFiles(ctx)
            var total = audio.sumOf { it.length() }
            for (f in audio) {
                if (total <= audioCap(ctx)) break
                total -= f.length()
                f.delete()
            }
            if (webToo || used(ctx) > budget(ctx)) {
                val keep = keptMaps(ctx).map { it.canonicalPath }.toSet()
                webCaches(ctx).forEach { if (it == ctx.cacheDir && keep.isNotEmpty()) clearBut(it, keep) else clear(it) }
            }
            var all = used(ctx)
            if (all > budget(ctx)) {
                audio = audioFiles(ctx)
                for (f in audio) {
                    if (all <= budget(ctx)) break
                    all -= f.length()
                    f.delete()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "trim", e)
        }
    }
}
