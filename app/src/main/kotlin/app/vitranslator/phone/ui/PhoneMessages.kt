package app.vitranslator.phone.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Gamefa: the game's phone messages in their own half of the black screen (owner 2026-12-07). Owner 2026-12-16: "long
 * messages on the phone can't be scrolled, half a screen has no room for all of them": they scroll, with «▼ ادامهٔ پیام‌ها»
 * while there is more below; the newest one in view unless the player is reading.
 */
class PhoneMessages(act: Activity) : FrameLayout(act) {
    private val d = act.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private fun round(c: Int, r: Int) = android.graphics.drawable.GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat() }

    private var touchedAt = 0L
    private var drawn = ""
    private var newest = 0

    /** the player scrolled or touched the messages less than 10 s ago: they stay as they are, the half stays open */
    fun reading(now: Long = System.currentTimeMillis()) = now - touchedAt < 10_000

    val words = TextView(act).apply {
        setTextColor(Color.WHITE)
        textDirection = View.TEXT_DIRECTION_RTL
        gravity = Gravity.RIGHT
        setLineSpacing(0f, 1.25f)
        background = round(Color.argb(170, 28, 28, 34), 14)
        setPadding(dp(18), dp(12), dp(18), dp(12))
    }
    val scroll = object : ScrollView(act) {
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            touchedAt = System.currentTimeMillis()
            return super.dispatchTouchEvent(e)
        }
    }.apply {
        isScrollbarFadingEnabled = false
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(20))
        addView(words, LayoutParams(-1, -2))
        visibility = View.GONE
    }
    val more = TextView(act).apply {
        text = "▼ ادامهٔ پیام‌ها"
        textSize = 13f
        setTextColor(Color.WHITE)
        background = round(Color.argb(235, 60, 60, 72), 12)
        setPadding(dp(12), dp(5), dp(12), dp(5))
        visibility = View.GONE
        setOnClickListener {
            touchedAt = System.currentTimeMillis()
            scroll.smoothScrollBy(0, (scroll.height * 0.8f).toInt())
        }
    }

    init {
        addView(scroll, LayoutParams(-1, -2, Gravity.CENTER))
        addView(more, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        visibility = View.GONE
        scroll.viewTreeObserver.addOnScrollChangedListener { showMore() }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { showMore() } }
    }

    private fun showMore() {
        more.visibility = if (drawn.isNotBlank() && scroll.canScrollVertically(1)) View.VISIBLE else View.GONE
    }

    /** the half's free space: below the buttons at the top, above the state line at the bottom */
    fun clear(top: Int, bottom: Int) {
        if (paddingTop != top || paddingBottom != bottom) setPadding(dp(12), top, dp(12), bottom)
    }

    /**
     * [t]: the messages, an empty line between two, the newest last; set only when they changed (set again each time, the
     * place scrolled to was lost). [away]: the game's phone is put away: what the player is reading stays.
     */
    fun show(t: CharSequence, away: Boolean, size: Float, face: Typeface?) {
        val busy = reading()
        if (t.toString() != drawn && !(busy && (away || t.isBlank()))) {
            drawn = t.toString()
            words.text = t
            newest = drawn.lastIndexOf("\n\n").let { if (it < 0) 0 else it + 2 }
            scroll.visibility = if (drawn.isBlank()) View.GONE else View.VISIBLE
            if (!busy) toNewest()
        }
        if (words.typeface !== face) words.typeface = face
        val px = size * resources.displayMetrics.scaledDensity
        if (kotlin.math.abs(words.textSize - px) > 0.5f) words.textSize = size
        showMore()
    }

    /** the newest message in view: its end, or its start when it alone is taller than the half */
    fun toNewest() {
        scroll.post {
            val l = words.layout ?: return@post
            val top = l.getLineTop(l.getLineForOffset(newest.coerceIn(0, words.text.length))) + words.paddingTop
            val end = maxOf(0, words.height - scroll.height)
            scroll.scrollTo(0, minOf(end, maxOf(0, top - dp(12))))
            showMore()
        }
    }
}
