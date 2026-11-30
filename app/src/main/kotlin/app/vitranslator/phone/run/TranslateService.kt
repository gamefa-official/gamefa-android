package app.vitranslator.phone.run

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import app.vitranslator.phone.App
import app.vitranslator.phone.Lang
import app.vitranslator.phone.Prefs
import app.vitranslator.phone.R
import app.vitranslator.phone.read.BitmapFrame
import app.vitranslator.phone.read.Reader
import app.vitranslator.phone.ps.Ps5
import app.vitranslator.phone.ps.PsStream
import app.vitranslator.phone.ps.chiaki.Chiaki
import app.vitranslator.phone.ps.chiaki.VideoResolutionPreset
import app.vitranslator.phone.ui.MainActivity
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Translating: keeps the phone at it while its screen is off (PS5) or on another app: the core's
 * TV page served on the home network, the reading of the game, and the PS5 stream. A notification
 * says so, with Stop.
 */
class TranslateService : Service(), PsStream.Listener {
    enum class Source { PS5, XBOX }

    private val main = Handler(Looper.getMainLooper())
    private var dub: Dub? = null

    /**
     * gamefa (owner 2026-11-21: "how many hours were played"): every minute while reading the game, the
     * translation server is told one more minute (POST /beat), for the stats page.
     */
    private val beat = object : Runnable {
        override fun run() {
            if (Live.state == Live.State.READING) {
                val ctx = applicationContext
                Thread {
                    try {
                        val body = org.json.JSONObject().put("key", app.vitranslator.phone.ui.Gamefa.token(ctx)).put("seconds", 60)
                            .put("v", app.vitranslator.phone.BuildConfig.VERSION_NAME).put("device", Build.MANUFACTURER + " " + Build.MODEL)
                            .put("dub", Dub.status())
                        val c = java.net.URL(app.vitranslator.phone.Gtr.url + "/beat").openConnection() as java.net.HttpURLConnection
                        c.requestMethod = "POST"
                        c.doOutput = true
                        c.connectTimeout = 8000
                        c.readTimeout = 8000
                        c.setRequestProperty("Content-Type", "application/json")
                        c.outputStream.use { it.write(body.toString().toByteArray()) }
                        c.responseCode
                        c.disconnect()
                    } catch (e: Exception) {
                        // a minute not counted
                    }
                }.start()
            }
            main.postDelayed(this, 60_000)
        }
    }
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var stream: PsStream? = null
    private var source: Source? = null

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var projected: ImageReader? = null
    private var projectThread: HandlerThread? = null

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Lang.wrap(base))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PROJECT -> {
                foreground(true)
                val code = intent.getIntExtra(EXTRA_CODE, 0)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
                @Suppress("DEPRECATION")
                val rect = intent.getParcelableExtra<Rect>(EXTRA_RECT)
                if (data != null && rect != null) startProjection(code, data, rect)
                return START_NOT_STICKY
            }
        }
        foreground(false)
        val s = Source.valueOf(intent?.getStringExtra(EXTRA_SOURCE) ?: Source.PS5.name)
        if (source == null) begin(s)
        return START_NOT_STICKY
    }

    private fun foreground(projecting: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notify_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, TranslateService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notify_text))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            var type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            if (projecting) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            startForeground(NOTIFICATION, n, type)
        } else {
            startForeground(NOTIFICATION, n)
        }
    }

    private fun begin(s: Source) {
        source = s
        Live.set(Live.State.STARTING, null)
        val pm = getSystemService(PowerManager::class.java)
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vit:translate").apply { acquire(6 * 60 * 60 * 1000L) }
        val wm = applicationContext.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi = wm.createWifiLock(mode, "vit:translate").apply { acquire() }

        val prefs = Prefs(this)
        Thread {
            val core = App.core
            try {
                // the language and the game: the settings' (the desktop's target_lang, and the game of the profile in use)
                val c = org.json.JSONObject(core.configJson())
                val profile = (0 until (c.optJSONArray("builtins")?.length() ?: 0)).map { c.getJSONArray("builtins").getJSONObject(it) } +
                    (0 until (c.optJSONArray("profiles")?.length() ?: 0)).map { c.getJSONArray("profiles").getJSONObject(it) }
                val game = profile.firstOrNull { it.optString("id") == c.optString("profile") }?.optString("game")?.ifEmpty { null } ?: "gta6"
                core.prepare(game, c.optString("target_lang").ifEmpty { "ar" })
                // gamefa (owner 2026-11-21: "Address already in use (os error 98)"): the TV page's server
                // is only for showing on a TV; its port taken (by VI Translator still installed, or our own
                // server already up) must not stop the translating
                try {
                    core.startServer()
                } catch (e: Exception) {
                    Log.w(TAG, "TV page server", e)
                }
            } catch (e: Exception) {
                Log.e(TAG, "core", e)
                main.post {
                    Live.set(Live.State.FAILED, e.message)
                    stopSelf()
                }
                return@Thread
            }
            val reader = Reader(core)
            App.reader = reader
            main.post {
                if (source == null) return@post
                if (s == Source.PS5) startPs(prefs) else Live.set(Live.State.READING, null)
            }
        }.start()
    }

    private fun startPs(prefs: Prefs) {
        val console = Ps5.saved(this)
        val reader = App.reader
        if (!Chiaki.available || console == null || reader == null) {
            Live.set(Live.State.FAILED, getString(if (!Chiaki.available) R.string.ps_not_in_build else R.string.ps_not_registered))
            stopSelf()
            return
        }
        val res = if (prefs.psResolution == 720) VideoResolutionPreset.RES_720P else VideoResolutionPreset.RES_1080P
        stream = PsStream(console, reader, this, File(cacheDir, "chiaki.log").path).also { it.start(res) }
    }

    override fun onState(state: PsStream.State, detail: String?) {
        main.post {
            when (state) {
                PsStream.State.CONNECTING -> Live.set(Live.State.CONNECTING, null)
                PsStream.State.STREAMING -> Live.set(Live.State.READING, null)
                PsStream.State.ENDED, PsStream.State.FAILED -> {
                    // gamefa 0.4.87: the PS5's own reason code (in chiaki.log, not in chiaki's words) added, e.g.
                    // "Unknown Session Request Error [0x80108b12]" (Remote Play off for that account), for Setup.explain
                    Live.set(if (state == PsStream.State.FAILED) Live.State.FAILED else Live.State.ENDED, withReason(detail))
                    stopSelf()
                }
            }
        }
    }

    override fun onLoginPin(incorrect: Boolean) {
        main.post { Live.askPin(incorrect) }
    }

    /** The passcode the user typed, for the PS5. */
    fun pin(p: String) {
        stream?.setLoginPin(p)
    }

    // ---- Xbox, when PixelCopy sees no video: this app's screen, by MediaProjection

    private fun startProjection(code: Int, data: Intent, rect: Rect) {
        stopProjection()
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(code, data) ?: return
        projection = mp
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val t = HandlerThread("projection").apply { start() }
        projectThread = t
        val handler = Handler(t.looper)
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                main.post { stopProjection() }
            }
        }, handler)
        val ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        var bmp: android.graphics.Bitmap? = null
        ir.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val reader = App.reader ?: return@setOnImageAvailableListener
                val plane = img.planes[0]
                val rowPx = plane.rowStride / plane.pixelStride
                val b = bmp?.takeIf { it.width == rowPx && it.height == img.height }
                    ?: android.graphics.Bitmap.createBitmap(rowPx, img.height, android.graphics.Bitmap.Config.ARGB_8888).also { bmp = it }
                b.copyPixelsFromBuffer(plane.buffer)
                val r2 = Rect(rect).apply { intersect(0, 0, img.width, img.height) }
                if (!r2.isEmpty) {
                    val player = android.graphics.Bitmap.createBitmap(b, r2.left, r2.top, r2.width(), r2.height())
                    reader.offer(BitmapFrame(player))
                    player.recycle()
                }
            } finally {
                img.close()
            }
        }, handler)
        projected = ir
        display = mp.createVirtualDisplay("vit-xbox", w, h, metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, handler)
        projecting = true
    }

    private fun stopProjection() {
        projecting = false
        display?.release()
        display = null
        projected?.close()
        projected = null
        projection?.stop()
        projection = null
        projectThread?.quitSafely()
        projectThread = null
    }

    private fun withReason(detail: String?): String? {
        if (detail == null || "0x" in detail) return detail
        return try {
            val f = java.io.File(cacheDir, "chiaki.log")
            val code = f.readLines().takeLast(80).reversed().firstNotNullOfOrNull {
                Regex("Application Reason: (0x[0-9a-fA-F]+)").find(it)?.groupValues?.get(1)?.lowercase()
            }
            if (code == null) detail else "$detail [$code]"
        } catch (e: Exception) {
            detail
        }
    }

    override fun onDestroy() {
        main.removeCallbacks(beat)
        dub?.stop()
        dub = null
        instance = null
        stopProjection()
        stream?.stop()
        stream = null
        source = null
        App.reader?.close()
        App.reader = null
        wake?.takeIf { it.isHeld }?.release()
        wifi?.takeIf { it.isHeld }?.release()
        if (Live.state != Live.State.FAILED && Live.state != Live.State.ENDED) Live.set(Live.State.IDLE, null)
        super.onDestroy()
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        main.postDelayed(beat, 60_000)
        // gamefa: the Persian dub (plays only in the dub / both display modes)
        dub = Dub(applicationContext).also { it.start() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "TranslateService"
        private const val CHANNEL = "translating"
        private const val NOTIFICATION = 1
        private const val ACTION_STOP = "app.vitranslator.phone.STOP"
        private const val ACTION_PROJECT = "app.vitranslator.phone.PROJECT"
        private const val EXTRA_SOURCE = "source"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val EXTRA_RECT = "rect"

        @Volatile
        var instance: TranslateService? = null
            private set

        /** MediaProjection gives the Xbox frames (not PixelCopy). */
        @Volatile
        var projecting = false
            private set

        fun start(c: Context, source: Source) {
            c.startForegroundService(Intent(c, TranslateService::class.java).putExtra(EXTRA_SOURCE, source.name))
        }

        fun project(c: Context, code: Int, data: Intent, rect: Rect) {
            c.startForegroundService(
                Intent(c, TranslateService::class.java).setAction(ACTION_PROJECT)
                    .putExtra(EXTRA_CODE, code).putExtra(EXTRA_DATA, data).putExtra(EXTRA_RECT, rect),
            )
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, TranslateService::class.java))
        }
    }
}

/** What translating is doing, for the screens (main thread). */
object Live {
    enum class State { IDLE, STARTING, CONNECTING, READING, ENDED, FAILED }

    interface Watcher {
        fun changed()
        fun askPin(incorrect: Boolean) {}
    }

    var state = State.IDLE
        private set
    var detail: String? = null
        private set
    private val watchers = CopyOnWriteArrayList<Watcher>()

    fun set(s: State, d: String?) {
        state = s
        detail = d
        watchers.forEach { it.changed() }
    }

    fun askPin(incorrect: Boolean) {
        watchers.forEach { it.askPin(incorrect) }
    }

    fun watch(w: Watcher) {
        watchers.addIfAbsent(w)
    }

    fun unwatch(w: Watcher) {
        watchers.remove(w)
    }
}
