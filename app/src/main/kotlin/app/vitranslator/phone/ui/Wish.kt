package app.vitranslator.phone.ui

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import app.vitranslator.phone.Gtr
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 0.6.86 (owner 2026-12-29: "a part for the names of suggested games, so I see which one is asked for most; in support, two tabs"): the
 * games this member would like in the app, up to the server's own number of them (gtr 0.83.0 /wish).
 */
object Wish {
    class Game(val id: String, val name: String, val have: Boolean)

    class State(val max: Int, val mine: List<Game>, val said: String, val error: String)

    /** null: not an answer of the server */
    fun read(j: JSONObject?): State? {
        val a = j?.optJSONArray("mine") ?: return null
        return State(j.optInt("max", 5), (0 until a.length()).map { a.getJSONObject(it) }.map { Game(it.optString("id"), it.optString("name"), it.optBoolean("have")) },
            j.optString("said"), j.optString("error"))
    }

    fun ask(key: String, add: String = "", del: String = "") = "/wish?p=android&key=" + e(key) +
        (if (add.isEmpty()) "" else "&add=" + e(add)) + (if (del.isEmpty()) "" else "&del=" + e(del))

    private fun e(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun fa(n: Int) = n.toString().map { if (it in '0'..'9') '\u06F0' + (it - '0') else it }.joinToString("")

    /** the tab; [load] asks the server for this member's list (when the tab is opened, so no request before) */
    class Tab(private val act: Activity, private val k: Kit) {
        private var typed = ""
        private var busy = false
        private var state: State? = null
        private val note = k.text("", k.base - 1f, k.text, k.bold).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(8), 0, 0) }
        private val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        private val field = k.input("", "مثلاً: Days Gone یا دیز گان") { typed = it }.apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(60))
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> add(); true }
        }
        val view: View = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(k.h3("بازی پیشنهادی"))
            addView(k.muted("دوست دارید کدام بازی به گیمفا اضافه شود؟ اسمش را فارسی یا انگلیسی بنویسید. پیشنهادها شمرده می‌شوند؛ پیشنهاد به معنی اضافه شدن حتمی نیست.", small = true).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.3f)
            })
            addView(field, wide(10))
            addView(k.button("ثبت پیشنهاد", primary = true) { add() }, wide(10))
            addView(note, wide(0))
            addView(list, wide(6))
        }

        private fun wide(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(top) }

        private fun add() {
            val name = typed.trim()
            if (name.length < 2) note.text = "اول اسم بازی را بنویسید." else go(add = name)
        }

        fun load() {
            if (state == null) go()
        }

        private fun go(add: String = "", del: String = "") {
            if (busy) return
            busy = true
            note.text = if (add.isEmpty() && del.isEmpty()) "در حال گرفتن…" else "کمی صبر کنید…"
            Api.get(Gtr.url + ask(Gamefa.token(act), add, del)) { j ->
                busy = false
                val s = read(j)
                note.text = if (s == null) "انجام نشد؛ اینترنت را بررسی کنید و دوباره امتحان کنید." else s.error.ifEmpty { s.said }
                if (s != null) {
                    state = s
                    if (add.isNotEmpty() && s.error.isEmpty()) field.setText("")
                    draw(s)
                }
            }
        }

        internal fun draw(s: State) {
            list.removeAllViews()
            if (s.mine.isEmpty()) return
            list.addView(k.text("پیشنهادهای شما (${fa(s.mine.size)} از ${fa(s.max)})", k.base - 0.5f, k.text, k.bold), wide(8))
            for (g in s.mine) {
                val name = k.text(g.name + if (g.have) "  ✓ در برنامه هست" else "", k.base, k.text).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
                list.addView(k.card(8, k.row(k.grow(name), k.iconButton(app.vitranslator.phone.R.drawable.ic_trash, "برداشتن " + g.name) { go(del = g.id) }, gap = 8)), wide(8))
            }
        }
    }
}
