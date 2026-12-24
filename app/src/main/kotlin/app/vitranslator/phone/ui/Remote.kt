package app.vitranslator.phone.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.ScrollView
import app.vitranslator.phone.BuildConfig

/**
 * The TV app (owner 2026-12-24: "a version only for the TV ... needs no phone"; src/tv): what the screens it shares with the
 * phone's app do otherwise there. In the phone's app nothing here does anything ([TV] is false).
 */
object Remote {
    const val TV = BuildConfig.TV_APP

    /** the app's first screen: the TV's own, or the phone's */
    val home: Class<*> = if (TV) Class.forName("app.vitranslator.phone.tv.TvActivity") else MainActivity::class.java

    /** what the support's report says besides, about this TV (set by the TV app) */
    @Volatile
    var report: ((Context) -> String)? = null

    /** The remote's place on [root], seen: a white frame around what is chosen. */
    fun watch(root: View) {
        if (!TV) return
        var last: View? = null
        var kept: Drawable? = null
        fun mark(v: View?) {
            last?.let { if (it is EditText) back(it, kept) else it.foreground = kept }
            last = null
            if (v == null || v is ScrollView || !v.isFocusable) return
            kept = if (v is EditText) v.background else v.foreground
            last = v
            val d = v.resources.displayMetrics.density
            val frame = GradientDrawable().apply {
                cornerRadius = 11 * d
                setStroke((3 * d).toInt(), Color.WHITE)
                setColor(0x1fffffff)
            }
            // (a box to type in: Android draws a foreground scrolled away with right-to-left or centred words, a background not)
            if (v is EditText) back(v, LayerDrawable(listOfNotNull(kept, frame).toTypedArray())) else v.foreground = frame
        }
        root.viewTreeObserver.addOnGlobalFocusChangeListener(ViewTreeObserver.OnGlobalFocusChangeListener { _, now -> mark(now) })
        root.post { mark(root.findFocus()) }
    }

    /** a background without the padding it brings */
    private fun back(v: View, d: Drawable?) {
        val p = listOf(v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom)
        v.background = d
        v.setPadding(p[0], p[1], p[2], p[3])
    }

    /** The app's words are written for a phone: here they are about this TV and this app's own screens. */
    fun say(s: String): String = if (TV) onTv(s) else s

    /** (pure, for tests) */
    fun onTv(s: String): String {
        if (s.none { it in '\u0600'..'\u06FF' }) return s
        var t = s
        for ((a, b) in WORDS) t = t.replace(a, b)
        // («گوشی دیگری», «یک گوشی دیگر», «گوشی‌ها», «(روی گوشی، تبلت یا کامپیوتر)» and a phone's hotspot are phones here too)
        return PHONE.replace(t, "تلویزیون")
    }

    private val PHONE = Regex("(?<!یک )(?<!هات‌اسپات )(?<!\\(روی )(?<!با )گوشی(?! دیگر)(?!‌ها)(?! یا کامپیوتر)(?!، تبلت)")
    private val WORDS = listOf(
        "در «راه‌اندازی» › «منبع» «قطع اتصال»" to "در «اتصال به PS5» «قطع اتصال»",
        "«راه‌اندازی» › «منبع» › «قطع اتصال»" to "«اتصال به PS5» › «قطع اتصال»",
        "در برنامه «منبع» ›" to "در برنامه «اتصال به PS5» ›",
        "در بخش «منبع»" to "در «اتصال به PS5»",
        "در «منبع»" to "در «اتصال به PS5»",
        " (راهنما › قدم ۱)" to "",
        "گوشی را روی وای‌فای ۵ گیگاهرتز و نزدیک مودم بگذارید" to "تلویزیون را با کابل شبکه یا وای‌فای ۵ گیگاهرتز به مودم وصل کنید",
    )

    /** A login or a form is not as wide as the TV. */
    fun width(act: Activity, dp: Int): Int = if (TV) (dp * act.resources.displayMetrics.density).toInt() else -1
}
