package app.vitranslator.phone.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Gamefa: the game's phone messages in their own half of the black screen (owner 2026-12-07). Owner 2026-12-16: "long
 * messages on the phone can't be scrolled, half a screen has no room for all of them": they scroll; the newest one at the
 * bottom, in view, unless the player is reading.
 * Owner 2026-12-18: "the messages sent can't be told from those received": each message its own bubble, as on the
 * game's phone — received on the right, dark, under its sender's name in its colour; the player's own on the left, blue;
 * a reply to pick outlined in blue.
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

    /** one message: [k] "msg" (received), "me" (sent), "choice" (a reply to pick) or "plain" (the side not known);
     * [who] the name above it, blank when not shown (the same sender as the one before) */
    data class Msg(val k: String, val who: String, val whoColor: Int, val text: String)

    val list = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(6), dp(6), dp(6), dp(6))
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
        addView(list, LayoutParams(-1, -2))
        visibility = View.GONE
    }
    // (owner 2026-12-18: "the last message shown, scrolled up for the others: the newest matters most": the newest at
    // the bottom, in view; «▲ پیام‌های قبلی» at the top while there are older ones above, «▼ پیام‌های جدیدتر» at the
    // bottom only when the player has scrolled up)
    private fun pill(t: String) = TextView(context).apply {
        text = t
        textSize = 13f
        setTextColor(Color.WHITE)
        background = round(Color.argb(235, 60, 60, 72), 12)
        setPadding(dp(12), dp(5), dp(12), dp(5))
        visibility = View.GONE
    }
    val more = pill("▼ پیام‌های جدیدتر").apply {
        setOnClickListener {
            touchedAt = 0L
            scroll.smoothScrollTo(0, maxOf(0, list.height - scroll.height))
        }
    }
    val older = pill("▲ پیام‌های قبلی").apply {
        setOnClickListener {
            touchedAt = System.currentTimeMillis()
            scroll.smoothScrollBy(0, -(scroll.height * 0.8f).toInt())
        }
    }

    init {
        addView(scroll, LayoutParams(-1, -2, Gravity.CENTER))
        addView(more, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        addView(older, LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        visibility = View.GONE
        scroll.viewTreeObserver.addOnScrollChangedListener { showMore() }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { showMore() } }
    }

    private fun showMore() {
        more.visibility = if (drawn.isNotBlank() && scroll.canScrollVertically(1)) View.VISIBLE else View.GONE
        older.visibility = if (drawn.isNotBlank() && scroll.canScrollVertically(-1)) View.VISIBLE else View.GONE
    }

    /** the half's free space: below the buttons at the top, above the state line at the bottom */
    fun clear(top: Int, bottom: Int) {
        if (paddingTop != top || paddingBottom != bottom) setPadding(dp(12), top, dp(12), bottom)
    }

    private var drawnSize = 0f
    private var drawnFace: Typeface? = null

    /**
     * [msgs]: the messages, the newest last; drawn again only when they changed (drawn each time, the place scrolled
     * to was lost). [away]: the game's phone is put away: what the player is reading stays.
     */
    fun show(msgs: List<Msg>, away: Boolean, size: Float, face: Typeface?) {
        val busy = reading()
        val key = msgs.joinToString("\u0001") { it.k + "\u0002" + it.who + "\u0002" + it.text }
        val look = size != drawnSize || face !== drawnFace
        if ((key != drawn || look) && !(busy && (away || msgs.isEmpty()) && !look)) {
            drawn = key
            drawnSize = size
            drawnFace = face
            list.removeAllViews()
            val wide = ((if (width > 0) width else resources.displayMetrics.widthPixels / 2) * 0.82f).toInt()
            for ((i, m) in msgs.withIndex()) list.addView(bubble(m, i, size, face, wide))
            newest = msgs.size - 1
            scroll.visibility = if (msgs.isEmpty()) View.GONE else View.VISIBLE
            if (!busy) toNewest()
        }
        showMore()
    }

    private fun bubble(m: Msg, i: Int, size: Float, face: Typeface?, wide: Int): View {
        val mine = m.k == "me" || m.k == "choice"
        val side = if (mine) Gravity.LEFT else Gravity.RIGHT
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = side }
        if (m.who.isNotBlank()) col.addView(TextView(context).apply {
            text = m.who
            textSize = size * 0.72f
            typeface = Typeface.create(face, Typeface.BOLD)
            setTextColor(m.whoColor)
            setPadding(dp(6), 0, dp(6), dp(2))
        }, LinearLayout.LayoutParams(-2, -2).apply { gravity = side })
        col.addView(TextView(context).apply {
            text = m.text
            textSize = size
            typeface = face
            maxWidth = wide
            textDirection = View.TEXT_DIRECTION_RTL
            setLineSpacing(0f, 1.2f)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            when (m.k) {
                "me" -> { setTextColor(Color.WHITE); background = round(Color.rgb(30, 110, 225), 16) }
                "choice" -> {
                    setTextColor(Color.rgb(150, 205, 255))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Color.argb(60, 30, 110, 225)); cornerRadius = dp(16).toFloat(); setStroke(dp(2), Color.rgb(30, 110, 225))
                    }
                }
                else -> { setTextColor(Color.WHITE); background = round(Color.argb(235, 52, 52, 60), 16) }
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { gravity = side })
        col.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (i == 0) 0 else if (m.who.isBlank()) dp(4) else dp(12) }
        return col
    }

    /** the newest message in view: its end, or its start when it alone is taller than the half */
    fun toNewest() {
        scroll.post {
            val last = list.getChildAt(newest.coerceAtMost(list.childCount - 1)) ?: return@post
            val top = last.top + list.paddingTop
            val end = maxOf(0, list.height - scroll.height)
            scroll.scrollTo(0, minOf(end, maxOf(0, top - dp(12))))
            showMore()
        }
    }
}
