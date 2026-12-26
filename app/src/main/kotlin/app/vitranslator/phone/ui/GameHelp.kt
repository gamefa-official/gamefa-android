package app.vitranslator.phone.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.vitranslator.phone.App
import app.vitranslator.phone.Gtr
import app.vitranslator.phone.R
import app.vitranslator.phone.run.Live
import app.vitranslator.phone.run.PhoneTr
import app.vitranslator.phone.run.Story
import app.vitranslator.phone.run.Sub
import app.vitranslator.phone.run.Words
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.6.71 (F254, owner 2026-12-26): what helps a player besides the subtitles, on one page with three parts: «کجا بودم؟» (what
 * was going on, from the lines this player has seen), «گیر کردم» (the next step, from the game's picture now) and the words
 * (an English word of a line tapped: its meaning; kept; practised). gtr's /help answers, half a dollar a day for everyone.
 */
class GameHelp(private val h: Host, private var part: String, private val done: () -> Unit = {}) {
    private val k get() = h.k
    private val game get() = GamePick.now(h.cfg)
    private val body = k.column()
    private var dialog: Dialog? = null

    /** the answers of this run stay when the page is opened again */
    private var busy = false

    fun open() {
        val d = Dialog(h.act, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog = d
        d.setContentView(page { d.dismiss() })
        d.setOnDismissListener { dialog = null; done() }
        d.show()
    }

    /** the whole page; [close]: its ✕ */
    fun page(close: () -> Unit): View {
        val head = k.row(
            k.grow(k.text("کمک بازی", k.base + 5f, k.text, k.heavy)),
            k.iconButton(R.drawable.ic_close, "بستن", close),
        )
        val tabs = k.segmented(PARTS, part) { part = it; draw() }.apply { layoutParams = lp(12) }
        val col = k.column(head, k.muted("\u2068${GamePick.name(h.cfg, game)}\u2069", small = true), tabs, body).apply {
            setPadding(k.dp(16), k.dp(16), k.dp(16), k.dp(28))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        draw()
        return FrameLayout(h.act).apply {
            setBackgroundColor(k.bg)
            fitsSystemWindows = true
            addView(k.scroll(col), FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(top) }

    private fun draw() {
        body.removeAllViews()
        // (the free hours and the subscription open the whole app; without them nothing of it)
        if (!Sub.allowed(h.act)) {
            body.addView(k.callout(Sub.message(h.act).first, k.err).apply { layoutParams = lp(14) })
            return
        }
        when (part) {
            RECAP -> ask(RECAP, "از روی آخرین جمله‌هایی که در این بازی دیده‌اید می‌گوید داستان تا کجا رسیده بود. چیزی از ادامهٔ داستان لو نمی‌رود.",
                "سؤال شما (لازم نیست)", "مثلاً: قرار بود کجا برویم؟", "برایم تعریف کن")
            STUCK -> ask(STUCK, "تصویر همین لحظهٔ بازی را نگاه می‌کند و فقط قدم بعدی را می‌گوید. وقتی خود بازی روی صفحه است بزنید. گاهی ممکن است اشتباه کند؛ عکس روی سرور نمی‌ماند.",
                "سؤال شما (لازم نیست)", "مثلاً: این در چطور باز می‌شود؟", "قدم بعدی چیست؟")
            else -> words()
        }
    }

    // ---------------------------------------------------------------- «کجا بودم؟» and «گیر کردم»

    private fun ask(kind: String, about: String, label: String, hint: String, go: String) {
        body.addView(k.muted(about).apply { layoutParams = lp(14) })
        val q = k.input(asked[kind] ?: "", hint) { asked[kind] = it }
        body.addView(k.field(label, q))
        val out = k.column().apply { layoutParams = lp(14) }
        fun show(text: String, bad: Boolean) {
            out.removeAllViews()
            if (text.isEmpty()) return
            out.addView(if (bad) k.callout(text, k.err) else k.card(16, k.text(text, k.base + 1f, k.text).apply { setLineSpacing(0f, 1.45f); setTextIsSelectable(true) }))
        }
        val b = k.button(go, primary = true) {}
        b.setOnClickListener {
            if (busy) return@setOnClickListener
            busy = true
            b.text = "کمی صبر کنید…"
            show("", false)
            h.io {
                val (text, bad) = answer(kind, q.text.toString().trim())
                h.ui {
                    busy = false
                    b.text = go
                    if (!bad) said[kind + game] = text
                    show(text, bad)
                }
            }
        }
        body.addView(b.apply { layoutParams = lp(12) })
        body.addView(out)
        said[kind + game]?.let { show(it, false) }
    }

    private fun answer(kind: String, q: String): Pair<String, Boolean> {
        val j = JSONObject().put("kind", kind).put("game", game).put("q", q)
        val seen = Story.last(h.act, game, if (kind == RECAP) 160 else 12)
        if (kind == RECAP && seen.size < 4) return "هنوز جملهٔ کافی از این بازی ندیده‌اید. کمی با زیرنویس بازی کنید و دوباره بزنید." to true
        j.put("lines", JSONArray().apply { seen.forEach { put(JSONArray().put(it.en)) } })
        if (kind == STUCK) {
            val f = App.reader?.last
            if (Live.state != Live.State.READING || f == null) return "تصویری از بازی نیست. اول «شروع ترجمه» را بزنید و وقتی بازی روی صفحه است دوباره امتحان کنید." to true
            j.put("image", try {
                Base64.encodeToString(jpeg(f.first, f.second, f.third), Base64.NO_WRAP)
            } catch (e: Exception) {
                return "تصویر بازی آماده نشد؛ دوباره بزنید." to true
            })
        }
        val (r, err) = post(h.act, j)
        return if (r != null) r.optString("text") to false else (err ?: "") to true
    }

    // ---------------------------------------------------------------- the words

    private fun words() {
        val mine = Words.all(h.act)
        body.addView(k.muted("در جمله‌های پایین روی هر کلمهٔ انگلیسی بزنید تا معنی‌اش بیاید و اگر خواستید در دفتر بماند. دفتر فقط روی همین گوشی است.").apply { layoutParams = lp(14) })
        if (mine.size >= 3) body.addView(k.button("تمرین کلمه‌ها", primary = true) { practice() }.apply { layoutParams = lp(12) })
        body.addView(k.section("دفتر من (${k.fa(mine.size)})"))
        if (mine.isEmpty()) body.addView(k.muted("هنوز کلمه‌ای نگه نداشته‌اید."))
        val all = mine.size <= SHOWN || allShown
        for (w in if (all) mine else mine.take(SHOWN)) body.addView(row(w))
        if (!all) body.addView(k.link("نمایش همه") { allShown = true; draw() })
        body.addView(k.section("آخرین جمله‌های بازی"))
        val seen = Story.last(h.act, game, 40).reversed()
        if (seen.isEmpty()) body.addView(k.muted("بعد از کمی بازی با زیرنویس، جمله‌ها اینجا می‌آیند."))
        for (s in seen) body.addView(k.card(12,
            k.text("", k.base + 1f, k.text).also { tappable(h, it, s.en, s.fa) { draw() } },
            k.muted(s.fa, small = true).apply { setPadding(0, k.dp(4), 0, 0) },
        ).apply { layoutParams = lp(8) })
    }

    private var allShown = false

    private fun row(w: Words.Word): View = k.card(12, k.row(
        k.grow(k.column(
            k.text("\u2066${w.base}\u2069", k.base + 1f, k.text, k.bold),
            k.text(w.fa, k.base, k.muted),
        )),
        k.iconButton(R.drawable.ic_trash, "حذف ${w.base}") {
            k.ask("«\u2066${w.base}\u2069» از دفتر حذف شود؟", "حذف") { Words.remove(h.act, w.base); draw() }
        },
        gap = 10,
    )).apply { layoutParams = lp(8) }

    private fun practice() {
        val list = Words.practice(Words.all(h.act))
        var i = 0
        var knew = 0
        lateinit var d: Dialog
        val box = k.card(20)
        fun step() {
            box.removeAllViews()
            if (i >= list.size) {
                box.addView(k.text("تمام شد", k.base + 3f, k.text, k.heavy))
                box.addView(k.text("${k.fa(knew)} از ${k.fa(list.size)} کلمه را بلد بودید.", k.base + 1f))
                box.addView(k.button("بستن", primary = true) { d.dismiss() }.apply { layoutParams = lp(16) })
                return
            }
            val w = list[i]
            box.addView(k.muted("${k.fa(i + 1)} از ${k.fa(list.size)}", small = true))
            box.addView(k.text(w.base, k.base + 9f, k.text, k.heavy).apply { gravity = Gravity.CENTER; layoutParams = lp(10) })
            if (w.en.isNotEmpty()) box.addView(k.muted(w.en).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.CENTER; layoutParams = lp(6) })
            val under = k.column().apply { layoutParams = lp(14) }
            under.addView(k.button("معنی را نشان بده", primary = true) {
                under.removeAllViews()
                under.addView(k.text(w.fa, k.base + 4f, k.text, k.bold).apply { gravity = Gravity.CENTER })
                if (w.tr.isNotEmpty()) under.addView(k.muted(w.tr).apply { gravity = Gravity.CENTER; layoutParams = lp(4) })
                fun next(yes: Boolean) {
                    Words.answered(h.act, w.base, yes)
                    if (yes) knew++
                    i++
                    step()
                }
                under.addView(k.row(k.grow(k.button("بلد بودم", primary = true) { next(true) }), k.grow(k.button("بلد نبودم") { next(false) }), gap = 10).apply { layoutParams = lp(14) })
            })
            box.addView(under)
        }
        step()
        d = k.dialog(box)
        d.show()
    }

    companion object {
        const val RECAP = "recap"
        const val STUCK = "stuck"
        const val WORDS = "words"
        internal val PARTS = listOf(RECAP to "کجا بودم؟", STUCK to "گیر کردم", WORDS to "کلمه‌ها")
        private const val SHOWN = 8

        private val asked = HashMap<String, String>()
        private val said = HashMap<String, String>()
        private val known = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()

        /** the last question's end, for a support report */
        @Volatile var last = "not asked since the start"
            private set

        /** the three buttons under «شروع ترجمه» */
        fun buttons(h: Host): View {
            val k = h.k
            return k.card(14, k.text("کمک بازی", k.base, k.text, k.bold), LinearLayout(h.act).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
                PARTS.forEachIndexed { i, (id, name) ->
                    addView(k.button(name) { GameHelp(h, id).open() }.apply {
                        setPadding(k.dp(6), paddingTop, k.dp(6), paddingBottom)
                        maxLines = 1
                        if (android.os.Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(10, maxOf(11, k.base.toInt()), 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                    }, LinearLayout.LayoutParams(0, k.dp(46), 1f).apply { if (i > 0) marginStart = k.dp(8) })
                }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
            })
        }

        /** an English line whose words can be tapped */
        fun tappable(h: Host, v: TextView, en: String, tr: String, changed: () -> Unit = {}) {
            val s = SpannableString(en)
            for (p in Words.places(en)) s.setSpan(object : ClickableSpan() {
                override fun onClick(w: View) = meaning(h, en.substring(p), en, tr, changed)
                override fun updateDrawState(ds: TextPaint) = Unit
            }, p.first, p.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            v.text = s
            v.textDirection = View.TEXT_DIRECTION_LTR
            v.textAlignment = View.TEXT_ALIGNMENT_VIEW_END
            v.movementMethod = LinkMovementMethod.getInstance()
            v.highlightColor = Color.TRANSPARENT
        }

        /** a word's meaning in a small box, and «نگه دار» */
        private fun meaning(h: Host, word: String, en: String, tr: String, changed: () -> Unit) {
            if (!Sub.allowed(h.act)) return
            val k = h.k
            val title = k.text(word, k.base + 5f, k.text, k.heavy).apply { textDirection = View.TEXT_DIRECTION_LTR }
            val fa = k.text("در حال پیدا کردن معنی…", k.base + 1f, k.muted)
            val under = k.column()
            val d = k.dialog(k.card(20, title, fa.apply { setPadding(0, k.dp(8), 0, 0) }, under))
            d.show()
            h.io {
                val (r, err) = lookUp(h.act, word, en, GamePick.now(h.cfg))
                h.ui {
                    if (!d.isShowing) return@ui
                    if (r == null) {
                        fa.text = err
                        fa.setTextColor(k.err)
                        return@ui
                    }
                    val base = r.optString("base").ifEmpty { word.lowercase() }
                    val means = r.optString("fa")
                    if (means.isEmpty()) {
                        fa.text = "این کلمه نام است یا معنی جدا ندارد."
                        return@ui
                    }
                    if (base != word.lowercase()) title.text = "$word  ($base)"
                    fa.setTextColor(k.text)
                    fa.text = means
                    val kind = r.optString("kind")
                    if (kind.isNotEmpty()) under.addView(k.muted(kind, small = true).apply { setPadding(0, k.dp(4), 0, 0) })
                    val has = Words.has(h.act, base)
                    under.addView(k.button(if (has) "از دفتر بردار" else "در دفتر نگه دار", primary = !has) {
                        if (has) Words.remove(h.act, base)
                        else if (!Words.add(h.act, Words.Word(word.lowercase(), base, kind, means, en, tr)))
                            android.widget.Toast.makeText(h.act, "دفتر پر است (${k.fa(Words.MAX)} کلمه)؛ چند کلمه را حذف کنید.", android.widget.Toast.LENGTH_LONG).show()
                        d.dismiss()
                        changed()
                    }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(14) } })
                }
            }
        }

        /** The word at gtr (kept there for everyone); no answer: the phone's own translation of the word. */
        private fun lookUp(ctx: Context, word: String, en: String, game: String): Pair<JSONObject?, String?> {
            val w = word.lowercase()
            known[w]?.let { return it to null }
            val (r, err) = post(ctx, JSONObject().put("kind", "word").put("game", game).put("word", word).put("en", en), 15_000)
            if (r != null) return r.also { known[w] = it } to null
            val own = try {
                if (PhoneTr.ready(ctx)) PhoneTr.line(ctx, w, game, quick = true) else null
            } catch (e: Exception) {
                null
            }
            return if (own != null) JSONObject().put("base", w).put("kind", "ترجمهٔ خود گوشی").put("fa", own) to null else null to err
        }

        /** [rgba] as a JPEG small enough for the server (the picture's text still read) */
        internal fun jpeg(rgba: ByteArray, w: Int, h: Int): ByteArray {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            b.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(rgba, 0, w * h * 4))
            val s = if (w > 1280) Bitmap.createScaledBitmap(b, 1280, h * 1280 / w, true) else b
            var out = ByteArray(0)
            for (q in intArrayOf(80, 65, 50, 35)) {
                out = java.io.ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()
                if (out.size <= MOST) break
            }
            return out
        }

        /** (nginx takes 256 KB on the way; a third more in base64) */
        private const val MOST = 170_000

        /** gtr's /help: its answer, or why not, in Persian. Blocking. */
        private fun post(ctx: Context, j: JSONObject, readMs: Int = 75_000): Pair<JSONObject?, String?> {
            val t0 = System.currentTimeMillis()
            var code = 0
            val r = try {
                val c = URL(Gtr.url + "/help").openConnection() as HttpURLConnection
                try {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.connectTimeout = 8000
                    c.readTimeout = readMs
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(j.put("key", Gamefa.token(ctx)).toString().toByteArray()) }
                    code = c.responseCode
                    val a = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() } ?: ""
                    val o = try {
                        JSONObject(a)
                    } catch (e: Exception) {
                        null
                    }
                    if (code == 200 && o != null) o to null
                    else null to (o?.optString("error")?.ifEmpty { null } ?: if (code == 429) "کمی صبر کنید و دوباره بزنید." else "سرور گیمفا جواب نداد؛ چند ثانیه بعد دوباره بزنید.")
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                Gtr.failed()
                null to "به سرور گیمفا نرسیدیم؛ اینترنت را بررسی کنید و دوباره بزنید."
            }
            last = "${j.optString("kind")}: code $code, ${System.currentTimeMillis() - t0} ms" + (r.second?.let { ", $it" } ?: "")
            return r
        }
    }
}
