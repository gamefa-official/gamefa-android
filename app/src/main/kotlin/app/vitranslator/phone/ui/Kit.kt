package app.vitranslator.phone.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/**
 * Gamefa's look (0.6.52, owner 2026-12-24: "the menus' colours as Gamefa's, a design that is not VI Translator's, two themes,
 * black and light"; the same as Windows' ui/style.css): the site's red on black or on white, flat, corners a little rounded.
 * Every screen is built from the parts here.
 */
class Kit(val ctx: Context, val dark: Boolean) {
    private val cache = HashMap<String, Typeface>()

    // ---- colours (style.css :root and [data-theme="dark"])
    val bg = if (dark) 0xff0b0c10.toInt() else 0xfff3f4f7.toInt()
    val panel = if (dark) 0xff14161c.toInt() else 0xffffffff.toInt()
    val panel2 = if (dark) 0xff1d2028.toInt() else 0xffeceef3.toInt()
    val panel3 = if (dark) 0xff353a47.toInt() else 0xffcfd4de.toInt()
    val line = if (dark) 0xff282c37.toInt() else 0xffd9dde6.toInt()
    val text = if (dark) 0xfff3f4f7.toInt() else 0xff14161c.toInt()
    val muted = if (dark) 0xffa0a7b5.toInt() else 0xff5a6272.toInt()
    /** what is translated and running now */
    val live = if (dark) 0xff2fd08a.toInt() else 0xff0f8a55.toInt()
    /** links, icons and the borders of what is chosen, on the app's own background */
    val accentUi = if (dark) 0xffff5574.toInt() else 0xffcf163d.toInt()
    val accentSoft = if (dark) 0x29ec204b else 0x17ec204b
    val stage = if (dark) 0xff050608.toInt() else 0xff0b0c10.toInt()
    val ok = live
    val warn = if (dark) 0xffffb454.toInt() else 0xffb45309.toInt()
    val err = if (dark) 0xffff8a7a.toInt() else 0xffb3261e.toInt()

    /** the read-area boxes (drawn over the dark game picture) */
    val accent = 0xffffd25a.toInt()

    // ---- type: the desktop's Tajawal for right-to-left interfaces, the system's sans for the rest
    private val arabicUi = T.code in listOf("ar", "fa", "ur")
    val regular: Typeface = if (arabicUi) font("Tajawal-Regular.ttf") else Typeface.create("sans-serif", Typeface.NORMAL)
    val bold: Typeface = if (arabicUi) font("Tajawal-Bold.ttf") else Typeface.create("sans-serif", Typeface.BOLD)
    val heavy: Typeface = if (arabicUi) font("Tajawal-ExtraBold.ttf") else Typeface.create("sans-serif-black", Typeface.NORMAL)
    // (read from the sofa: bigger in the TV app)
    val base = if (Remote.TV) 17f else if (arabicUi) 15f else 14f

    /** the smallest touch target (Android's guideline) */
    val touch = 48

    fun font(file: String): Typeface = cache.getOrPut(file) {
        // gamefa 0.6.5 (F145, owner 2026-12-11: "the Persian «ک» wrong"): Tajawal has no Persian ک گ ی چ ژ, so Android drew
        // those from another font and the words came apart: Noto Sans Arabic (all of them) in its place, at its weights
        if (file.startsWith("Tajawal")) {
            val weight = when {
                "ExtraBold" in file -> 800
                "Bold" in file -> 700
                else -> 400
            }
            return@getOrPut try {
                Typeface.Builder(ctx.assets, "fonts/NotoSansArabic.ttf").setFontVariationSettings("'wght' $weight").build()
            } catch (e: RuntimeException) {
                null
            } ?: if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        try {
            Kit.fontFile(ctx, file)?.let { Typeface.createFromFile(it) } ?: Typeface.DEFAULT
        } catch (e: RuntimeException) {
            Typeface.DEFAULT
        }
    }

    fun dp(v: Number): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    // ---- shapes
    fun round(color: Int, radius: Number, stroke: Int? = null, strokeWidth: Number = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(strokeWidth), stroke)
        }

    /** Gamefa's red: what is chosen, the main buttons */
    fun brand(radius: Number): GradientDrawable = round(BRAND, radius)

    /** A panel: the desktop's .card / section look. */
    fun card(pad: Int = 14, vararg kids: View): LinearLayout = column(*kids).apply {
        background = round(panel, 12, line)
        setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
    }

    fun column(vararg kids: View) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        for (k in kids) addView(k)
    }

    fun row(vararg kids: View, gap: Int = 8) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        kids.forEachIndexed { i, k ->
            // (a child's own layout is kept: grow()'s weight, an icon's size)
            val p = (k.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (i > 0) p.marginStart = dp(gap)
            addView(k, p)
        }
    }

    /** [v] takes the row's free width */
    fun grow(v: View): View = v.also {
        // (an empty spacer: no height of its own, or it would take the row's whole height)
        it.layoutParams = LinearLayout.LayoutParams(0, if (v.javaClass == View::class.java) 1 else ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    fun gap(h: Int) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

    fun scroll(content: View) = ScrollView(ctx).apply {
        isFillViewport = true
        seenBar(this)
        addView(content)
    }

    /** (0.6.52, owner 2026-12-24: "the scrolling is not seen"): the bar stays, in a colour that can be seen */
    fun seenBar(v: ScrollView, color: Int = panel3) = v.apply {
        isVerticalScrollBarEnabled = true
        isScrollbarFadingEnabled = false
        scrollBarSize = dp(5)
        if (android.os.Build.VERSION.SDK_INT >= 29) verticalScrollbarThumbDrawable = round(color, 3)
    }

    // ---- text
    fun text(s: CharSequence, size: Float = base, color: Int = text, face: Typeface = regular) = TextView(ctx).apply {
        this.text = if (s is String) Remote.say(s) else s
        // (a sentence in the interface's direction, even when it starts with a Latin word: "Xbox: …")
        textDirection = if (T.rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        textSize = size
        setTextColor(color)
        typeface = face
        setLineSpacing(0f, 1.15f)
    }

    /** a name that stays on one line (OneLine) */
    fun line(s: String, size: Float = base, color: Int = text, face: Typeface = regular): TextView = OneLine(ctx).apply {
        this.text = Remote.say(s)
        textDirection = if (T.rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        textSize = size
        setTextColor(color)
        typeface = face
    }

    /** a section title (h3) */
    fun h3(s: String) = text(s, base + 2f, text, bold).apply {
        setPadding(0, dp(18), 0, dp(6))
        // (Gamefa's red mark before a heading)
        setCompoundDrawablesRelative(Bar(BRAND, dp(4), dp(18)), null, null, null)
        compoundDrawablePadding = dp(9)
    }

    /** a heading's red mark */
    private class Bar(color: Int, private val w: Int, private val h: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        init { setBounds(0, 0, w, h) }
        override fun draw(c: Canvas) {
            val b = bounds
            c.drawRoundRect(RectF(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()), w / 2f, w / 2f, paint)
        }
        override fun getIntrinsicWidth() = w
        override fun getIntrinsicHeight() = h
        override fun setAlpha(a: Int) { paint.alpha = a }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { paint.colorFilter = f }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /**
     * a member's name, and «مشترک گیمفا» with a crown after it while they have a subscription (the site says so; owner 2026-12-23:
     * these words in place of the golden tick, as on the site, not to be taken for the blue one of verified members)
     */
    fun person(name: String, gold: Boolean, size: Float = base): CharSequence {
        if (!gold || name.isEmpty()) return name
        val px = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, size, ctx.resources.displayMetrics).toInt()
        val d = ctx.getDrawable(app.vitranslator.phone.R.drawable.ic_gold) ?: return name
        d.setBounds(0, 0, px, px)
        val out = android.text.SpannableStringBuilder(name)
        // (the mark between keeps the crown after the name whatever the name's direction)
        out.append(if (T.rtl) "\u200F " else "\u200E ").append("♛", object : android.text.style.ImageSpan(d, ALIGN_BASELINE) {
            override fun draw(c: android.graphics.Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, p: android.graphics.Paint) {
                c.save()
                c.translate(x, y - px * 0.86f)
                drawable.draw(c)
                c.restore()
            }
        }, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val at = out.length
        out.append("\u00A0مشترک\u00A0گیمفا")
        out.setSpan(android.text.style.ForegroundColorSpan(GOLD), at, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        out.setSpan(android.text.style.RelativeSizeSpan(0.8f), at, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }

    fun person(p: org.json.JSONObject?, size: Float = base) = person(p?.optString("name") ?: "", p?.optBoolean("gold") == true, size)

    fun muted(s: CharSequence, small: Boolean = false) = text(s, if (small) base - 1f else base - 0.5f, muted)

    /** the desktop's small uppercase label (glance cards, sub-headings) */
    fun label(s: String) = text(s.uppercase(), base - 2.5f, muted, bold).apply { letterSpacing = 0.06f }

    fun badge(s: String, on: Boolean = false) = text(s, base - 2.5f, if (on) Color.WHITE else muted, bold).apply {
        // (nothing said, nothing drawn: not an empty square)
        background = if (s.isEmpty()) null else if (on) brand(6) else round(panel2, 6)
        setPadding(dp(9), dp(3), dp(9), dp(3))
    }

    /** a note box (.callout) */
    fun callout(s: CharSequence = "", tone: Int? = null) = text(s, base - 0.5f, tone ?: text).apply {
        background = round(panel2, 9)
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    // ---- buttons
    fun button(s: String, primary: Boolean = false, danger: Boolean = false, icon: Int = 0, click: () -> Unit) = TextView(ctx).apply {
        text = s
        textSize = base
        typeface = bold
        gravity = Gravity.CENTER
        minHeight = dp(touch)
        setPadding(dp(18), dp(10), dp(18), dp(10))
        setTextColor(if (primary) Color.WHITE else if (danger) err else this@Kit.text)
        background = if (primary) brand(10) else round(panel2, 10, line)
        if (icon != 0) {
            setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(icon, if (primary) Color.WHITE else this@Kit.text, 18), null, null, null)
            compoundDrawablePadding = dp(8)
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { click() }
        pressFeedback(this)
    }

    fun link(s: String, click: () -> Unit) = text(s, base, accentUi, bold).apply {
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(touch)
        setPadding(dp(8), dp(10), dp(8), dp(10))
        isClickable = true
        setOnClickListener { click() }
    }

    fun iconButton(icon: Int, desc: String, click: () -> Unit) = ImageView(ctx).apply {
        setImageDrawable(tinted(icon, muted, 21))
        scaleType = ImageView.ScaleType.CENTER
        background = round(panel2, 10)
        contentDescription = desc
        layoutParams = LinearLayout.LayoutParams(dp(touch), dp(touch))
        setOnClickListener { click() }
        pressFeedback(this)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun pressFeedback(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> view.alpha = 0.75f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.alpha = if (view.isEnabled) 1f else 0.45f
            }
            false
        }
    }

    fun tinted(res: Int, color: Int, sizeDp: Int): Drawable? = ctx.getDrawable(res)?.mutate()?.apply {
        setTint(color)
        setBounds(0, 0, dp(sizeDp), dp(sizeDp))
    }

    fun icon(res: Int, color: Int = muted, sizeDp: Int = 18) = ImageView(ctx).apply {
        setImageDrawable(tinted(res, color, sizeDp))
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    // ---- switches: the desktop's .switch (a label and a track, filled with the sunset when on)
    fun switch(label: String, on: Boolean, small: Boolean = false, changed: (Boolean) -> Unit): SwitchRow =
        SwitchRow(this, label, on, small, changed)

    /** a checkbox line (.check), as a switch: easier to hit on a phone */
    fun check(label: String, on: Boolean, changed: (Boolean) -> Unit) = switch(label, on, false, changed)

    // ---- fields
    fun field(label: String, input: View, help: String? = null) = column(
        text(label, base - 1f, muted, bold).apply { setPadding(0, dp(12), 0, dp(6)) },
        input,
    ).also { if (help != null) it.addView(muted(help, true).apply { setPadding(0, dp(4), 0, 0) }) }

    fun input(value: String, hint: String = "", password: Boolean = false, number: Boolean = false, ltr: Boolean = false, changed: (String) -> Unit) =
        EditText(ctx).apply {
            setText(value)
            this.hint = hint
            textSize = base
            typeface = regular
            setTextColor(this@Kit.text)
            setHintTextColor(muted)
            background = round(panel2, 9, line)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minHeight = dp(touch)
            isSingleLine = true
            inputType = when {
                password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                number -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            if (ltr) textDirection = View.TEXT_DIRECTION_LTR
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = changed(s?.toString() ?: "")
            })
        }

    /** A choice (the desktop's <select>): shows the chosen label; a tap opens the list. */
    fun select(options: List<Pair<String, String>>, value: String, title: String = "", fontOf: ((String) -> Typeface?)? = null, note: String = "", unit: String = "گزینه", oneLine: Boolean = false, changed: (String) -> Unit): TextView {
        val tv = if (oneLine) OneLine(ctx) else TextView(ctx)
        fun show(v: String) {
            tv.text = options.firstOrNull { it.first == v }?.second ?: v
            fontOf?.invoke(v)?.let { tv.typeface = it } ?: run { tv.typeface = regular }
        }
        tv.apply {
            textSize = base
            setTextColor(this@Kit.text)
            background = round(panel2, 9, line)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minHeight = dp(touch)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = if (oneLine) 1 else 2
            ellipsize = TextUtils.TruncateAt.END
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, tinted(app.vitranslator.phone.R.drawable.ic_chevron, muted, 16)?.let { RotatedDrawable(it, 90f) }, null)
            compoundDrawablePadding = dp(6)
            tag = value
            show(value)
            setOnClickListener {
                if (!isEnabled) return@setOnClickListener
                pick(title, options, tag as String, fontOf, note, unit, oneLine) { v ->
                    tag = v
                    show(v)
                    changed(v)
                }
            }
        }
        return tv
    }

    /**
     * The list of a select, in the app's look; [picked] gets the value chosen. 0.6.52 (owner 2026-12-24: "the scrolling of the
     * games' list is not seen, some may not know there are more games below"): how many there are beside the title, a scroll
     * bar that stays, and while there is more below, a red line at the bottom that says how many (a tap goes on).
     * [note]: a warning under the title.
     */
    fun pick(title: String, options: List<Pair<String, String>>, current: String, fontOf: ((String) -> Typeface?)? = null, note: String = "", unit: String = "گزینه", oneLine: Boolean = false, picked: (String) -> Unit) {
        val d = Dialog(ctx)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = pickBox(title, options, current, fontOf, note, unit, oneLine) { v ->
            d.dismiss()
            if (v != current) picked(v)
        }
        d.setContentView(box)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setLayout((ctx.resources.displayMetrics.widthPixels * (if (Remote.TV) 0.55 else 0.9)).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        Remote.watch(box)
        d.show()
    }

    fun pickBox(title: String, options: List<Pair<String, String>>, current: String, fontOf: ((String) -> Typeface?)?, note: String, unit: String, oneLine: Boolean = false, search: Boolean = !Remote.TV, tap: (String) -> Unit): View {
        val list = column().apply { setPadding(0, dp(4), 0, dp(4)) }
        val rows = ArrayList<View>()
        val labels = ArrayList<String>()
        val heads = ArrayList<View>()
        val names = options.filter { !it.first.startsWith(GROUP) }.map { it.second }
        for ((v, label) in options) {
            if (v.startsWith(GROUP)) {
                list.addView(label(label).apply { setPadding(dp(18), dp(14), dp(18), dp(4)) }.also { heads += it })
                continue
            }
            val on = v == current
            val item = row(
                icon(app.vitranslator.phone.R.drawable.ic_check, if (on) Color.WHITE else Color.TRANSPARENT, 18).apply {
                    background = if (on) brand(999) else round(Color.TRANSPARENT, 999, muted, 1.5)
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                },
                (if (on) bold else (fontOf?.invoke(v) ?: regular)).let { f -> grow(if (oneLine) line(label, base + 0.5f, text, f).apply { (this as OneLine).among = names } else text(label, base + 0.5f, text, f)) },
                gap = 12,
            ).apply {
                background = if (on) round(accentSoft, 10) else null
                setPadding(dp(12), dp(12), dp(12), dp(12))
                minimumHeight = dp(touch + 4)
                setOnClickListener { tap(v) }
            }
            list.addView(item, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(6); marginEnd = dp(10) })
            rows += item
            labels += label
        }
        val sv = seenBar(ScrollView(ctx), BRAND).apply { addView(list) }
        val more = text("", base - 0.5f, Color.WHITE, bold).apply {
            gravity = Gravity.CENTER
            background = brand(0)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            visibility = View.GONE
            setOnClickListener { sv.smoothScrollBy(0, sv.height * 2 / 3) }
            if (Remote.TV) isFocusable = false
        }
        fun below() {
            // (a row counts as below until most of it is seen)
            val n = rows.count { it.visibility == View.VISIBLE && it.top + it.height * 2 / 3 > sv.scrollY + sv.height }
            more.text = "▼  ${fa(n)} $unit دیگر پایین‌تر"
            val v = if (n > 0) View.VISIBLE else View.GONE
            if (more.visibility != v) more.post { more.visibility = v }
        }
        sv.setOnScrollChangeListener { _, _, _, _, _ -> below() }
        sv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> below() }
        // (what is chosen in view when the list opens)
        val at = options.filterNot { it.first.startsWith(GROUP) }.indexOfFirst { it.first == current }
        if (at > 0) sv.post { sv.scrollTo(0, (rows[at].top - sv.height / 3).coerceAtLeast(0)) }
        if (Remote.TV) sv.post { rows.getOrNull(at.coerceAtLeast(0))?.requestFocus() }
        val most = (ctx.resources.displayMetrics.heightPixels * 0.78).toInt()
        val box = object : LinearLayout(ctx) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.AT_MOST))
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = round(panel, 14, line)
            clipToOutline = true
            layoutDirection = if (T.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        if (title.isNotEmpty()) box.addView(row(grow(text(title, base + 2f, text, heavy)), badge("${fa(rows.size)} $unit"), gap = 8).apply { setPadding(dp(18), dp(16), dp(18), dp(10)) })
        if (note.isNotEmpty()) box.addView(warnBox(note), LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(14); marginEnd = dp(14); bottomMargin = dp(10) })
        // 0.6.80 (forty-six games): a long list is searched by a piece of the name; not with a TV's remote, where writing takes longer than going down
        if (rows.size > 20 && search) {
            val none = muted("چیزی با این نام در فهرست نیست.").apply { setPadding(dp(18), dp(14), dp(18), dp(14)); visibility = View.GONE }
            list.addView(none)
            box.addView(input("", "جست‌وجو در نام $unit" + "ها (انگلیسی)") { q ->
                val at0 = foundNames(labels, q)
                rows.forEachIndexed { i, r -> r.visibility = if (i in at0) View.VISIBLE else View.GONE }
                heads.forEach { it.visibility = if (q.isBlank()) View.VISIBLE else View.GONE }
                none.visibility = if (at0.isEmpty()) View.VISIBLE else View.GONE
                sv.scrollTo(0, 0)
                sv.post { below() }
            }.apply { tag = "search" }, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(14); marginEnd = dp(14); bottomMargin = dp(10) })
        }
        box.addView(View(ctx).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, dp(1)))
        // (its own height when all fits, else what is left above the red line)
        box.addView(sv, LinearLayout.LayoutParams(-1, -2, 1f))
        box.addView(more, LinearLayout.LayoutParams(-1, -2))
        return box
    }

    /** a warning that is seen: Gamefa's soft red, a red mark at its start */
    fun warnBox(s: String) = text(s, base - 1f, text).apply {
        background = round(accentSoft, 9)
        setLineSpacing(0f, 1.25f)
        setCompoundDrawablesRelative(Bar(BRAND, dp(4), dp(34)), null, null, null)
        compoundDrawablePadding = dp(10)
        setPadding(dp(10), dp(9), dp(12), dp(9))
    }

    /** a number in Persian digits */
    fun fa(n: Int): String = n.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

    /** A small dialog of the app's: [content] on a transparent window, 88% of the screen's width. */
    fun dialog(content: View): Dialog {
        val d = Dialog(ctx)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(content)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setLayout((ctx.resources.displayMetrics.widthPixels * (if (Remote.TV) 0.6 else 0.88)).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        Remote.watch(content)
        return d
    }

    /** A question with OK / Cancel (the desktop's ask()). */
    fun ask(question: String, ok: String, yes: () -> Unit) {
        val d = Dialog(ctx)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = card(
            18,
            text(question, base + 0.5f),
            gap(16),
            row(
                grow(View(ctx)),
                link(T("Cancel")) { d.dismiss() },
                button(ok, danger = true) {
                    d.dismiss()
                    yes()
                },
            ),
        )
        d.setContentView(box)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setLayout((ctx.resources.displayMetrics.widthPixels * (if (Remote.TV) 0.6 else 0.88)).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        Remote.watch(box)
        d.show()
    }

    /** A slider with its value shown (the desktop's range + .val). */
    fun slider(min: Float, max: Float, step: Float, value: Float, fmt: (Float) -> String, changed: (Float) -> Unit): LinearLayout {
        val steps = ((max - min) / step).toInt().coerceAtLeast(1)
        val v = text(fmt(value), base - 1f, muted, bold).apply { minWidth = dp(48); gravity = Gravity.END }
        val sb = SeekBar(ctx).apply {
            this.max = steps
            minimumHeight = dp(touch)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            progress = ((value - min) / step).toInt().coerceIn(0, steps)
            progressTintList = ColorStateList.valueOf(BRAND)
            thumbTintList = ColorStateList.valueOf(BRAND)
            progressBackgroundTintList = ColorStateList.valueOf(panel3)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val x = min + p * step
                    v.text = fmt(x)
                    if (fromUser) changed(x)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(v)
        }
    }

    // ---- the mobile screens' parts (the bottom bar's screens)

    /** A screen's title: big, with what the screen is for under it. */
    fun pageTitle(title: String, sub: String? = null, end: View? = null): View {
        val col = column(text(title, base + 15f, text, heavy).apply { setLineSpacing(0f, 1f) })
        if (!sub.isNullOrEmpty()) col.addView(text(sub, base - 0.5f, muted).apply { setPadding(0, dp(2), 0, 0) })
        val r = if (end == null) column(col) else row(grow(col), end, gap = 12)
        return r.apply { setPadding(0, dp(18), 0, dp(14)) }
    }

    /** A section's heading inside a screen (bold, a little bigger than the text). */
    fun section(s: String) = text(s, base + 2.5f, text, heavy).apply { setPadding(0, dp(20), 0, dp(10)) }

    /** An icon on a soft square of its colour (the More tiles, the cards' leading icons). */
    fun iconChip(res: Int, color: Int, size: Int = 44, icon: Int = 22) = ImageView(ctx).apply {
        setImageDrawable(tinted(res, color, icon))
        scaleType = ImageView.ScaleType.CENTER
        background = round((color and 0x00ffffff) or (if (dark) 0x2a000000 else 0x1f000000), 14)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    /** A rounded card of the mobile screens: a bigger radius than [card], no elevation. */
    fun box(pad: Int = 16, vararg kids: View): LinearLayout = column(*kids).apply {
        background = round(panel, 14, line)
        setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
    }

    /**
     * A segmented choice (two or three short options side by side in a pill): [changed] gets the value
     * picked. The chosen one is filled with Gamefa's red.
     */
    fun segmented(options: List<Pair<String, String>>, value: String, changed: (String) -> Unit): LinearLayout {
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            // (a two-line option would push the others down to its first line's baseline)
            isBaselineAligned = false
            background = round(panel2, 11, line)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        var current = value
        val items = ArrayList<TextView>()
        fun paint() {
            for ((i, t) in items.withIndex()) {
                val on = options[i].first == current
                t.background = if (on) brand(8) else null
                t.setTextColor(if (on) Color.WHITE else muted)
            }
        }
        for ((v, label) in options) {
            val t = text(label, base - 1f, muted, bold).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                minHeight = dp(42)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                isClickable = true
                setOnClickListener {
                    if (current == v) return@setOnClickListener
                    current = v
                    paint()
                    changed(v)
                }
            }
            items += t
            bar.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        paint()
        return bar
    }

    /** A settings line: an icon, its name, then [end] (a value, a switch, a chevron). */
    fun settingRow(icon: Int, label: String, end: View?, click: (() -> Unit)? = null): LinearLayout {
        val r = row(icon(icon, accentUi, 22), grow(text(label, base + 0.5f, text, bold)), gap = 14)
        if (end != null) r.addView(end)
        r.minimumHeight = dp(60)
        r.setPadding(0, dp(8), 0, dp(8))
        if (click != null) {
            r.isClickable = true
            r.setOnClickListener { click() }
        }
        return r
    }

    /** a chevron pointing to the screen's end (the direction a row leads to) */
    fun chevron(): ImageView = icon(app.vitranslator.phone.R.drawable.ic_chevron, muted, 18).apply {
        // (drawn pointing right: turned for right-to-left)
        if (T.rtl) scaleX = -1f
    }

    /** a thin line between a box's rows */
    fun divider() = View(ctx).apply {
        setBackgroundColor(line)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    }

    fun hscroll(content: View) = HorizontalScrollView(ctx).apply {
        // (0.6.52: that there is more to the side is seen too)
        isHorizontalScrollBarEnabled = true
        isScrollbarFadingEnabled = false
        scrollBarSize = dp(4)
        if (android.os.Build.VERSION.SDK_INT >= 29) horizontalScrollbarThumbDrawable = round(BRAND, 2)
        addView(content)
    }

    /** A colour swatch that cycles through a palette on tap (the desktop's colour inputs). */
    fun colorPick(value: String, changed: (String) -> Unit): View {
        val sw = View(ctx).apply { minimumHeight = dp(touch) }
        val label = text(value, base - 1f, muted)
        fun paint(c: String) {
            sw.background = round(parse(c), 8, line)
            label.text = c
        }
        paint(value)
        val presets = listOf("#ffffff", "#ffd25a", "#3ef0d8", "#ff5aa5", "#ff9a4a", "#000000", "#1a1400", "#20182b")
        val row = row(sw, label)
        sw.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        row.minimumHeight = dp(touch)
        row.setOnClickListener {
            pick(T("Color"), presets.map { it to it } + listOf("custom" to T("Custom…")), label.text.toString()) { c ->
                if (c == "custom") {
                    val e = input(label.text.toString(), "#rrggbb", ltr = true) {}
                    var d: Dialog? = null
                    d = dialog(card(18, e, gap(12), button(T("OK"), primary = true) {
                        val v = e.text.toString().trim()
                        if (Regex("^#[0-9a-fA-F]{6}$").matches(v)) {
                            paint(v.lowercase())
                            changed(v.lowercase())
                        }
                        d?.dismiss()
                    }))
                    d.show()
                } else {
                    paint(c)
                    changed(c)
                }
            }
        }
        return row
    }

    companion object {
        /** the words «مشترک گیمفا»: the site's gold, readable on light and dark */
        private val GOLD = 0xffc98f00.toInt()

        /** Gamefa's red (the site's, the logo's) */
        val BRAND = 0xffec204b.toInt()

        /**
         * A font bundled with the shared core (uiFont: the TV page's fonts, SIL Open Font License), as a
         * file in the app's cache that Typeface can open; written once per core version. Null in a build
         * without the core's library (the system's font is used).
         */
        fun fontFile(ctx: Context, file: String): java.io.File? = synchronized(this) {
            try {
                val f = java.io.File(ctx.cacheDir, "fonts/" + app.vitranslator.core.coreVersion() + "/" + file)
                if (!f.exists()) {
                    val bytes = app.vitranslator.core.uiFont(file) ?: return null
                    f.parentFile?.mkdirs()
                    // (whole or not at all: another screen may open it at once)
                    val tmp = java.io.File(f.path + ".tmp")
                    tmp.writeBytes(bytes)
                    tmp.renameTo(f)
                }
                f
            } catch (e: Throwable) {
                null
            }
        }

        /** an option that is a heading in a select's list */
        const val GROUP = "\u0000group:"

        fun parse(c: String): Int = try {
            Color.parseColor(c)
        } catch (e: IllegalArgumentException) {
            Color.WHITE
        }
    }
}

/** A drawable turned by [degrees] (the chevron, pointing down). */
class RotatedDrawable(private val d: Drawable, private val degrees: Float) : Drawable() {
    init {
        bounds = d.bounds
    }

    override fun draw(c: Canvas) {
        c.save()
        c.rotate(degrees, bounds.exactCenterX(), bounds.exactCenterY())
        d.bounds = bounds
        d.draw(c)
        c.restore()
    }

    override fun getIntrinsicWidth() = d.bounds.width()
    override fun getIntrinsicHeight() = d.bounds.height()
    override fun setAlpha(a: Int) { d.alpha = a }
    override fun setColorFilter(f: android.graphics.ColorFilter?) { d.colorFilter = f }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** The desktop's .switch: a label, then a track that fills with the sunset when on. */
@SuppressLint("ViewConstructor")
class SwitchRow(private val k: Kit, label: String, on: Boolean, small: Boolean, private val changed: (Boolean) -> Unit) : LinearLayout(k.ctx) {
    var on = on
        private set
    private val track = Track()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val t = k.text(label, if (small) k.base - 1f else k.base, k.text, if (small) k.bold else k.regular)
        addView(t, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(track, LayoutParams(k.dp(44), k.dp(26)).apply { marginStart = k.dp(10) })
        setPadding(0, k.dp(if (small) 6 else 11), 0, k.dp(if (small) 6 else 11))
        minimumHeight = k.dp(if (small) 44 else k.touch)
        isClickable = true
        setOnClickListener {
            if (!isEnabled) return@setOnClickListener
            set(!this.on)
            changed(this.on)
        }
    }

    fun set(v: Boolean) {
        on = v
        track.invalidate()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.45f
    }

    private inner class Track : View(k.ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val r = RectF(0f, 0f, w, h)
            if (on) {
                p.color = Kit.BRAND
            } else {
                p.color = k.panel3
            }
            c.drawRoundRect(r, h / 2, h / 2, p)
            p.color = Color.WHITE
            val kr = h / 2 - k.dp(3)
            // (the knob goes to the end when on, whatever the direction)
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val atEnd = on != rtl
            c.drawCircle(if (atEnd) w - h / 2 else h / 2, h / 2, kr, p)
        }
    }
}

/**
 * 0.6.70, F248 (owner 2026-12-26, F226: "names that take two lines: write them so they take one"): one line whatever the phone's
 * letter size; where the name doesn't fit, its letters get smaller, just enough (down to [LEAST] of their size, then "…").
 */
class OneLine(ctx: android.content.Context) : TextView(ctx) {
    /** the names of the same list: the longest one sets the size of all of them */
    var among: List<String> = emptyList()
    private var full = textSize
    private var fitting = false

    init {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    override fun setTextSize(unit: Int, size: Float) {
        super.setTextSize(unit, size)
        if (!fitting) full = textSize
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val room = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
            val need = need()
            val size = full * (if (need <= room || need <= 0f) 1f else (room / need * 0.98f).coerceIn(LEAST, 1f))
            if (kotlin.math.abs(size - textSize) > 0.1f) {
                fitting = true
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
                fitting = false
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** F315 (crashes 2763, 2818, 2026-12-30): with 130 games each of the 130 names measured all the others, several times a layout: the phone
     * stood still for five seconds as the list opened. The longest name of a list is measured once for all its rows. */
    private fun need(): Float {
        val mine = text.toString()
        val p = android.text.TextPaint(paint).apply { textSize = full }
        if (among.isEmpty()) return p.measureText(mine)
        if (lastOf !== among || lastSize != full || lastFace != typeface) {
            lastOf = among
            lastSize = full
            lastFace = typeface
            last = among.maxOf { p.measureText(it) }
            looked++
        }
        return last
    }

    companion object {
        const val LEAST = 0.6f

        /** the last list measured (the main thread's only): its names, letters, and the longest one's width */
        private var lastOf: List<String>? = null
        private var lastSize = 0f
        private var lastFace: Typeface? = null
        private var last = 0f
        internal var looked = 0
    }
}

/** F316 (crash 2819, 2026-12-31): a snapshot's answer came after the app's screen was closed, and the window to show it in closed the whole
 * program. Work that comes back late does all it does; only a window that has no screen left to stand on is dropped. */
internal fun shownStill(block: () -> Unit) {
    try {
        block()
    } catch (e: android.view.WindowManager.BadTokenException) {
        android.util.Log.w("Kit", "a window for a screen that is gone", e)
    }
}

/** the places of the names with every word of [q] in them ("god war", "re 4" of "Resident Evil 4") */
internal fun foundNames(names: List<String>, q: String): List<Int> {
    val w = q.lowercase().map { if (it in '۰'..'۹') '0' + (it - '۰') else it }.joinToString("").split(Regex("[^\\p{L}0-9]+")).filter { it.isNotEmpty() }
    return names.indices.filter { i ->
        val n = names[i].lowercase().replace("ö", "o")
        val short = Regex("[\\p{L}0-9]+").findAll(n).joinToString("") { it.value.take(if (it.value[0].isDigit()) 9 else 1) }
        w.all { it in n || short.startsWith(it) || it.length > 1 && it in short }
    }
}
