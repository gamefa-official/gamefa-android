package app.vitranslator.phone.run

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Display
import app.vitranslator.phone.read.BitmapFrame
import app.vitranslator.phone.read.Frame
import app.vitranslator.phone.read.Reader
import app.vitranslator.phone.read.Snapshot

/**
 * 0.6.91 (owner 2027-01-01: "add what GlossaSub has"): this phone's own screen as the picture that is read: a game on the phone
 * itself, or the console in Sony's, Microsoft's or Steam's own app. Android asks the player first, each time (MediaProjection).
 * The translation floats over the other app ([FloatSub]); where it stands is painted out of the picture, so it is never read.
 */
class ScreenSource(private val ctx: Context, private val reader: Reader, private val float: FloatSub, private val ended: () -> Unit) {
    private val thread = HandlerThread("screen").apply { start() }
    private val handler = Handler(thread.looper)
    private val displays = ctx.getSystemService(DisplayManager::class.java)
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var images: ImageReader? = null
    private var size = Pair(0, 0)
    private var whole: Bitmap? = null
    private var at = 0L

    /** for the support report */
    @Volatile
    var state = "starting"
        private set

    private val turned = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) {
            if (id == Display.DEFAULT_DISPLAY && projection != null) fit()
        }
    }

    /** False when Android gives no picture of the screen. */
    fun start(code: Int, data: Intent): Boolean {
        val mp = ctx.getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data) ?: return false
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            // (stopped from Android's own notification, or another app records now)
            override fun onStop() {
                state = "ended by Android"
                ended()
            }
        }, handler)
        handler.post { fit() }
        displays.registerDisplayListener(turned, handler)
        return true
    }

    /** The screen's size as the game has it now; the phone turned: the picture follows. */
    private fun fit() {
        val mp = projection ?: return
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        displays.getDisplay(Display.DEFAULT_DISPLAY)?.getRealMetrics(m)
        if (m.widthPixels <= 0 || m.heightPixels <= 0) return
        val s = scaled(m.widthPixels, m.heightPixels)
        if (s == size) return
        size = s
        val ir = ImageReader.newInstance(s.first, s.second, PixelFormat.RGBA_8888, 2)
        ir.setOnImageAvailableListener({ take(it) }, handler)
        val d = display
        if (d == null) {
            display = try {
                mp.createVirtualDisplay("gamefa-screen", s.first, s.second, m.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, handler)
            } catch (e: RuntimeException) {
                Log.w("ScreenSource", "no display", e)
                ir.close()
                state = "refused: ${e.message}"
                ended()
                return
            }
        } else {
            d.resize(s.first, s.second, m.densityDpi)
            d.surface = ir.surface
        }
        images?.close()
        images = ir
        state = "${s.first}x${s.second}"
    }

    private fun take(r: ImageReader) {
        val img = try {
            r.acquireLatestImage()
        } catch (e: IllegalStateException) {
            null
        } ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - at < EVERY_MS || r !== images) return
            // (our own pages are not a game)
            if (app.vitranslator.phone.App.inFront) {
                state = "waiting for the game"
                return
            }
            val part = part(img.width, img.height)
            if (part == null) {
                state = "upright: nothing read"
                return
            }
            at = now
            // (copied only when the reader is free to take it)
            reader.offer(object : Frame {
                override fun snapshot(): Snapshot {
                    val pic = picture(img, part)
                    return BitmapFrame(pic).snapshot().also { pic.recycle() }
                }
            })
            state = "${img.width}x${img.height}, read ${part.width()}x${part.height()}"
        } catch (e: RuntimeException) {
            Log.w("ScreenSource", "a picture", e)
        } finally {
            img.close()
        }
    }

    /** The game's part of [img], our own words over it painted out. */
    private fun picture(img: android.media.Image, part: Rect): Bitmap {
        val p = img.planes[0]
        val rowPx = p.rowStride / p.pixelStride
        val b = whole?.takeIf { it.width == rowPx && it.height == img.height }
            ?: Bitmap.createBitmap(rowPx, img.height, Bitmap.Config.ARGB_8888).also { whole = it }
        b.copyPixelsFromBuffer(p.buffer)
        float.where(img.width, img.height)?.let { own ->
            android.graphics.Canvas(b).drawRect(own, android.graphics.Paint().apply { color = android.graphics.Color.BLACK })
        }
        // (a changeable bitmap: always a new one)
        return Bitmap.createBitmap(b, part.left, part.top, part.width(), part.height())
    }

    fun stop() {
        displays.unregisterDisplayListener(turned)
        val mp = projection
        projection = null
        handler.post {
            display?.release()
            display = null
            images?.close()
            images = null
            mp?.stop()
            thread.quitSafely()
        }
    }

    companion object {
        /** the reader takes 3 to 10 a second; a game's 60 would only warm the phone */
        private const val EVERY_MS = 90L

        /** The picture asked of Android: 1080 lines at the most (a 1440p phone: less to copy, the letters as large as a console's). */
        fun scaled(w: Int, h: Int): Pair<Int, Int> {
            val short = minOf(w, h)
            if (short <= 1080) return Pair(w, h)
            // (even numbers)
            return Pair((w * 1080L / short).toInt() / 2 * 2, (h * 1080L / short).toInt() / 2 * 2)
        }

        /**
         * The part a game fills: 16:9 in the middle of a wider screen (a console's picture in its app, black at the sides; a phone's
         * game keeps its subtitles there too), the whole of a squarer one. A phone held upright shows no game: null.
         */
        fun part(w: Int, h: Int): Rect? = when {
            w <= h -> null
            w * 9 > h * 16 -> (h * 16 / 9).let { pw -> Rect((w - pw) / 2, 0, (w - pw) / 2 + pw, h) }
            // (a tablet, a foldable: the console's picture in the middle, black above and under it)
            else -> (w * 9 / 16).let { ph -> Rect(0, (h - ph) / 2, w, (h - ph) / 2 + ph) }
        }

        fun canFloat(ctx: Context): Boolean = Build.VERSION.SDK_INT < 23 || android.provider.Settings.canDrawOverlays(ctx)
    }
}
