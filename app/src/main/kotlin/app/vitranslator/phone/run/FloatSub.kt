package app.vitranslator.phone.run

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import app.vitranslator.phone.App
import app.vitranslator.phone.ui.SubStyle

/**
 * The Persian subtitle over another app ([ScreenSource]), in the look of «ظاهر زیرنویس». Touches go through it to the game; Android 12
 * and later allow that only for a window that is a little transparent.
 */
class FloatSub(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var text: TextView? = null

    /** where it stands on the screen (the screen's pixels), and the screen's size then; null: nothing shown */
    @Volatile
    private var box: Pair<Rect, Pair<Int, Int>>? = null
    private var said = ""
    private val loop = object : Runnable {
        override fun run() {
            val v = text ?: return
            look(v)
            main.postDelayed(this, 120)
        }
    }

    fun start() = main.post {
        if (text != null || !ScreenSource.canFloat(ctx)) return@post
        val v = TextView(ctx).apply {
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            setLineSpacing(0f, 1.1f)
            setShadowLayer(6f, 0f, 0f, Color.BLACK)
            setBackgroundColor(Color.argb(140, 0, 0, 0))
            val d = resources.displayMetrics.density
            setPadding((14 * d).toInt(), (4 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            visibility = View.GONE
        }
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val p = WindowManager.LayoutParams(
            -2, -2, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        if (Build.VERSION.SDK_INT >= 31) p.alpha = ctx.getSystemService(android.hardware.input.InputManager::class.java).maximumObscuringOpacityForTouch
        place(p)
        try {
            wm.addView(v, p)
        } catch (e: RuntimeException) {
            android.util.Log.w("FloatSub", "not allowed over other apps", e)
            return@post
        }
        text = v
        main.post(loop)
    }

    fun stop() = main.post {
        main.removeCallbacks(loop)
        text?.let {
            try {
                wm.removeView(it)
            } catch (e: RuntimeException) {
                android.util.Log.w("FloatSub", "remove", e)
            }
        }
        text = null
        box = null
    }

    /** Where it stands, in a picture of the screen this large (a little more: the picture may be a moment older); null: nothing shown. */
    fun where(w: Int, h: Int): Rect? {
        val (r, s) = box ?: return null
        return if (s.first <= 0 || s.second <= 0) null else scaled(r, s, w, h)
    }

    private fun place(p: WindowManager.LayoutParams) {
        val (_, h) = screen()
        val (g, y) = at(get(ctx), h)
        p.gravity = g or Gravity.CENTER_HORIZONTAL
        p.y = y
    }

    private fun screen(): Pair<Int, Int> {
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(m)
        return Pair(m.widthPixels, m.heightPixels)
    }

    private fun look(v: TextView) {
        // (our own pages are not a game: nothing over them)
        val fa = if (App.inFront) "" else App.core.onScreen()["subtitles"].orEmpty().replace("🎮", "").trim()
        if (fa.isEmpty()) {
            if (v.visibility != View.GONE) v.visibility = View.GONE
            said = ""
            box = null
            return
        }
        if (fa != said) {
            said = fa
            val en = App.core.lines(8).lastOrNull { it.translated.replace("🎮", "").trim() == fa }?.original.orEmpty()
            v.text = SubStyle.styled(ctx, en, fa)
            v.textSize = SubStyle.size(ctx) * 0.7f
            v.typeface = SubStyle.face(ctx)
            v.setTextColor(SubStyle.color(ctx))
            val (w, _) = screen()
            v.maxWidth = (w * 0.8).toInt()
            val p = v.layoutParams as WindowManager.LayoutParams
            val was = Pair(p.gravity, p.y)
            place(p)
            if (was != Pair(p.gravity, p.y)) wm.updateViewLayout(v, p)
            v.visibility = View.VISIBLE
        }
        if (v.width > 0) {
            val xy = IntArray(2)
            v.getLocationOnScreen(xy)
            box = Pair(Rect(xy[0], xy[1], xy[0] + v.width, xy[1] + v.height), screen())
        }
    }

    companion object {
        /** where it stands: over the game's own line or at the top; never under it: two lines there would cover the English, which is then not read */
        val PLACES = listOf("above" to "بالای متن بازی", "top" to "بالای صفحه")

        fun get(ctx: Context): String = ctx.getSharedPreferences("gamefa", 0).getString("float_place", "above") ?: "above"
        fun set(ctx: Context, id: String) = ctx.getSharedPreferences("gamefa", 0).edit().putString("float_place", id).apply()

        /** From which edge, and how far from it. (the games' lines lie from 0.70 of the picture down) */
        fun at(place: String, h: Int): Pair<Int, Int> = when (place) {
            "top" -> Pair(Gravity.TOP, h * 4 / 100)
            else -> Pair(Gravity.BOTTOM, h * 30 / 100)
        }

        fun scaled(r: Rect, of: Pair<Int, Int>, w: Int, h: Int): Rect {
            val more = h / 100
            return Rect(
                r.left * w / of.first - more, r.top * h / of.second - more,
                r.right * w / of.first + more, r.bottom * h / of.second + more,
            )
        }
    }
}
