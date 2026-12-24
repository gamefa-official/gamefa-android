package app.vitranslator.phone.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/**
 * 0.5.1 (owner 2026-12-05: «گروه‌ها» inside the app like the messages): the site's groups (BuddyPress) from
 * gft-app-login 1.9.12's msg/groups, msg/group, msg/group_write, msg/group_join. Two lists (mine, all, with a
 * search), then one group: its posts, each with its comments, a box to write, «پاسخ», join / leave.
 */
class Groups(private val act: Activity, private val k: Kit, private val loggedOut: () -> Unit) {
    val view = FrameLayout(act).apply { setBackgroundColor(k.bg) }
    private var groupId = 0
    private var tab = "mine"
    private var query = ""

    private fun dp(v: Int) = k.dp(v)

    private fun pic(url: String, size: Int, round: Boolean = true) = ImageView(act).apply {
        background = GradientDrawable().apply {
            if (round) shape = GradientDrawable.OVAL else cornerRadius = dp(10).toFloat()
            setColor(k.line)
        }
        clipToOutline = true
        scaleType = ImageView.ScaleType.CENTER_CROP
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        Api.picture(url.let { if (it.startsWith("//")) "https:$it" else it }, this)
    }

    /** Why a list or a group didn't open: the site's word, or ours (the site without 1.9.12: its English «no route»). */
    private fun why(code: Int, j: JSONObject?, what: String): String = when {
        j?.optString("code") == "rest_no_route" -> "گروه‌ها در برنامه به‌زودی باز می‌شود؛ فعلاً از سایت گیمفا (gamefa.com) ببینید."
        code <= 0 -> Api.failText(code)
        else -> j?.optString("message")?.ifEmpty { null } ?: "$what (کد $code)."
    }

    private fun toast(j: JSONObject?, fallback: String) =
        Toast.makeText(act, j?.optString("message")?.ifEmpty { null } ?: fallback, Toast.LENGTH_LONG).show()

    private fun screen(title: String, backTo: (() -> Unit)?, action: Pair<String, () -> Unit>? = null): Pair<LinearLayout, LinearLayout> {
        view.removeAllViews()
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(k.panel)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        if (backTo != null) head.addView(k.text("→", k.base + 4f, k.text, k.bold).apply {
            setPadding(0, 0, dp(14), 0)
            setOnClickListener { backTo() }
        })
        head.addView(k.text(title, k.base + 1.5f, k.text, k.heavy).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null) head.addView(TextView(act).apply {
            text = action.first
            textSize = 14f
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            background = GradientDrawable().apply { setColor(Shell.RED); cornerRadius = dp(14).toFloat() }
            setPadding(dp(14), dp(7), dp(14), dp(7))
            setOnClickListener { action.second() }
        })
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(12), dp(8), dp(12), dp(16))
        }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(head, LinearLayout.LayoutParams(-1, -2))
        }
        view.addView(col, FrameLayout.LayoutParams(-1, -1))
        return col to body
    }

    private fun note(body: LinearLayout, s: String) {
        body.addView(k.muted(s).apply { gravity = Gravity.CENTER; setPadding(0, dp(40), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
    }

    fun refresh() = if (groupId > 0) group(groupId) else list(tab)

    /** Back from a group to the list; false on the list (the menu takes it). */
    fun back(): Boolean {
        if (groupId == 0) return false
        list(tab)
        return true
    }

    // ---- the lists

    fun list(which: String = tab) {
        groupId = 0
        tab = which
        val (col, body) = screen("گروه‌ها", null)
        // two tabs: my groups / all groups
        val tabs = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(12), dp(10), dp(12), 0)
        }
        for ((key, label) in listOf("mine" to "گروه‌های من", "all" to "همهٔ گروه‌ها")) {
            val on = key == tab
            tabs.addView(TextView(act).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(if (on) Color.WHITE else k.text)
                paint.isFakeBoldText = on
                background = k.round(if (on) Shell.RED else k.panel, 16, if (on) null else k.line, 1)
                setPadding(dp(10), dp(9), dp(10), dp(9))
                setOnClickListener { if (!on) { query = ""; list(key) } }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        }
        col.addView(tabs, LinearLayout.LayoutParams(-1, -2))
        val search = EditText(act).apply {
            hint = if (tab == "all") "جستجوی گروه‌ها" else "جستجو در گروه‌های من"
            setText(query)
            setTextColor(k.text)
            setHintTextColor(k.muted)
            textSize = 15f
            maxLines = 1
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnEditorActionListener { v, _, _ ->
                query = v.text.toString().trim()
                list(tab)
                true
            }
        }
        col.addView(search, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(10), dp(12), 0) })
        col.addView(k.seenBar(ScrollView(act)).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        note(body, "در حال دریافت…")
        load(body, 1)
    }

    private fun load(body: LinearLayout, page: Int) {
        Api.post(act, "groups", JSONObject().put("tab", tab).put("page", page).put("q", query)) { code, j ->
            if (code == 401) return@post loggedOut()
            if (page == 1) body.removeAllViews()
            if (j == null || code != 200) return@post note(body, why(code, j, "گروه‌ها باز نشد"))
            val arr = j.optJSONArray("groups") ?: JSONArray()
            if (page == 1 && arr.length() == 0) {
                return@post note(body, when {
                    query.isNotEmpty() -> "گروهی با «$query» پیدا نشد."
                    tab == "mine" -> "هنوز عضو گروهی نیستید. در «همهٔ گروه‌ها» گروه‌ها را ببینید و عضو شوید."
                    else -> "هنوز گروهی در گیمفا ساخته نشده."
                })
            }
            for (i in 0 until arr.length()) body.addView(row(arr.getJSONObject(i)))
            if (page * 20 < j.optInt("total")) {
                body.addView(k.button("بیشتر") {
                    body.removeViewAt(body.childCount - 1)
                    load(body, page + 1)
                }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) } })
            }
        }
    }

    private fun kind(g: JSONObject) = when (g.optString("status")) {
        "private" -> "خصوصی"
        "hidden" -> "مخفی"
        else -> "عمومی"
    }

    private fun row(g: JSONObject): View {
        val sub = "${fa(g.optInt("members"))} عضو · ${kind(g)}" + (if (g.optBoolean("member")) " · عضو هستید" else if (g.optBoolean("asked")) " · درخواست فرستاده شد" else "")
        val texts = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            addView(k.text(g.optString("name"), k.base, k.text, k.bold).apply { maxLines = 1 })
            addView(k.text(sub, k.base - 2.5f, k.muted).apply { maxLines = 1 })
            val d = g.optString("desc")
            if (d.isNotEmpty()) addView(k.text(d, k.base - 2f, k.muted).apply { maxLines = 2 })
        }
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(12), dp(10), dp(12))
            background = k.round(k.panel, 14)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            addView(pic(g.optString("avatar"), 50, round = false))
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { group(g.optInt("id")) }
        }
    }

    // ---- one group

    fun group(id: Int) {
        groupId = id
        val (col, body) = screen("گروه", { list(tab) })
        col.addView(k.seenBar(ScrollView(act)).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        note(body, "در حال دریافت…")
        posts(col, body, id, 1)
    }

    private fun posts(col: LinearLayout, body: LinearLayout, id: Int, page: Int) {
        Api.post(act, "group", JSONObject().put("id", id).put("page", page)) { code, j ->
            if (code == 401) return@post loggedOut()
            if (groupId != id) return@post
            if (page == 1) body.removeAllViews()
            if (j == null || code != 200) return@post note(body, why(code, j, "گروه باز نشد"))
            val g = j.optJSONObject("group") ?: JSONObject()
            if (page == 1) {
                // the header's title: the group's name
                ((col.getChildAt(0) as? LinearLayout)?.let { h -> (0 until h.childCount).map { h.getChildAt(it) }.filterIsInstance<TextView>().lastOrNull() })
                    ?.text = g.optString("name").ifEmpty { "گروه" }
                body.addView(head(g))
                val shut = j.optString("note")
                if (shut.isNotEmpty()) return@post note(body, shut)
                if (j.optBoolean("can_write")) body.addView(writer("در گروه بنویسید…", "انتشار") { text, done ->
                    write(JSONObject().put("id", id).put("text", text)) { done(); group(id) }
                })
            }
            val arr = j.optJSONArray("posts") ?: JSONArray()
            if (page == 1 && arr.length() == 0) note(body, "هنوز چیزی در این گروه نوشته نشده.")
            for (i in 0 until arr.length()) body.addView(post(arr.getJSONObject(i), id, j.optBoolean("can_write")))
            if (page * 15 < j.optInt("total")) {
                body.addView(k.button("نوشته‌های قدیمی‌تر") {
                    body.removeViewAt(body.childCount - 1)
                    posts(col, body, id, page + 1)
                }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) } })
            }
        }
    }

    /** The group's picture, name, members, description and «عضو شدن» / «خروج از گروه». */
    private fun head(g: JSONObject): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = k.round(k.panel, 16)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        }
        box.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(pic(g.optString("avatar"), 56, round = false))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                addView(k.text(g.optString("name"), k.base + 1f, k.text, k.heavy))
                addView(k.text("${fa(g.optInt("members"))} عضو · گروه ${kind(g)}", k.base - 2.5f, k.muted))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        val d = g.optString("desc")
        if (d.isNotEmpty()) box.addView(k.text(d, k.base - 1f, k.text).apply { setPadding(0, dp(10), 0, 0); setTextIsSelectable(true) })
        val id = g.optInt("id")
        val name = g.optString("name")
        val btn = when {
            g.optBoolean("banned") -> k.muted("مدیر این گروه شما را از آن بیرون گذاشته است.", small = true)
            g.optBoolean("member") && !g.optBoolean("admin") -> k.button("خروج از گروه") {
                k.ask("از «$name» خارج شوید؟", "خروج") { join(id, false) }
            }
            g.optBoolean("member") -> null
            g.optBoolean("asked") -> k.muted("درخواست عضویت شما فرستاده شده؛ منتظر تأیید مدیر گروه باشید.", small = true)
            g.optBoolean("can_join") -> k.button(if (g.optString("status") == "private") "درخواست عضویت" else "عضو شدن", primary = true) { join(id, true) }
            else -> null
        }
        if (btn != null) box.addView(btn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        return box
    }

    private fun join(id: Int, yes: Boolean) {
        Api.post(act, "group_join", JSONObject().put("id", id).put("join", if (yes) 1 else 0)) { code, j ->
            if (code == 401) return@post loggedOut()
            toast(j, if (code <= 0) Api.failText(code) else "انجام نشد.")
            if (code == 200 && groupId == id) group(id)
        }
    }

    private fun write(body: JSONObject, ok: () -> Unit) {
        Api.post(act, "group_write", body) { code, j ->
            if (code == 401) return@post loggedOut()
            if (code == 200) ok() else toast(j, if (code <= 0) Api.failText(code) else "فرستاده نشد.")
        }
    }

    /** A box and its button; [send] gets the text and a «done» to empty the box. */
    private fun writer(hint: String, label: String, send: (String, () -> Unit) -> Unit): View {
        val input = EditText(act).apply {
            this.hint = hint
            setTextColor(k.text)
            setHintTextColor(k.muted)
            textSize = 15f
            minLines = 2
            maxLines = 6
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = k.round(k.panel, 14, k.line, 1)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        return LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
            addView(input, LinearLayout.LayoutParams(-1, -2))
            val b = k.button(label, primary = true) {}
            b.setOnClickListener {
                val t = input.text.toString().trim()
                if (t.isEmpty()) return@setOnClickListener
                b.isEnabled = false
                b.alpha = 0.5f
                send(t) { input.setText("") }
                b.postDelayed({ b.isEnabled = true; b.alpha = 1f }, 1500)
            }
            addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
    }

    private fun post(p: JSONObject, gid: Int, canWrite: Boolean): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = k.round(k.panel, 16)
            setPadding(dp(12), dp(12), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        box.addView(byline(p, 38))
        box.addView(k.text(p.optString("text"), k.base, k.text).apply { setPadding(0, dp(8), 0, dp(4)); setTextIsSelectable(true) })
        val cs = p.optJSONArray("comments") ?: JSONArray()
        val list = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), 0, 0, 0)
        }
        for (i in 0 until cs.length()) {
            val c = cs.getJSONObject(i)
            list.addView(comment(c, gid, p.optInt("id"), canWrite))
            val deeper = c.optJSONArray("comments") ?: JSONArray()
            for (n in 0 until deeper.length()) list.addView(comment(deeper.getJSONObject(n), gid, p.optInt("id"), canWrite, inner = true, parent = c.optInt("id")))
        }
        box.addView(list)
        if (canWrite) box.addView(k.text("پاسخ", k.base - 1.5f, Shell.RED, k.bold).apply {
            setPadding(0, dp(8), 0, dp(2))
            setOnClickListener { reply(gid, p.optInt("id"), 0, p.optJSONObject("by")?.optString("name") ?: "") }
        })
        return box
    }

    private fun byline(p: JSONObject, size: Int): View {
        val by = p.optJSONObject("by") ?: JSONObject()
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(pic(by.optString("avatar"), size))
            addView(k.text(k.person(by, k.base - 1f), k.base - 1f, k.text, k.bold).apply { setPadding(dp(10), 0, dp(10), 0); maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(k.text(when_(p.optLong("date")), k.base - 3.5f, k.muted))
        }
    }

    private fun comment(c: JSONObject, gid: Int, post: Int, canWrite: Boolean, inner: Boolean = false, parent: Int = 0): View =
        LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = k.round(k.bg, 12)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(6)
                marginStart = if (inner) dp(22) else 0
            }
            addView(byline(c, 28))
            addView(k.text(c.optString("text"), k.base - 1f, k.text).apply { setPadding(0, dp(6), 0, 0); setTextIsSelectable(true) })
            if (canWrite) addView(k.text("پاسخ", k.base - 2.5f, Shell.RED, k.bold).apply {
                setPadding(0, dp(6), 0, 0)
                setOnClickListener { reply(gid, post, if (inner) parent else c.optInt("id"), c.optJSONObject("by")?.optString("name") ?: "") }
            })
        }

    private fun reply(gid: Int, post: Int, parent: Int, to: String) {
        val input = EditText(act).apply {
            hint = "پاسخ…"
            minLines = 2
            maxLines = 6
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val wrap = FrameLayout(act).apply { setPadding(dp(18), dp(8), dp(18), 0); addView(input) }
        android.app.AlertDialog.Builder(act)
            .setTitle(if (to.isNotEmpty()) "پاسخ به $to" else "پاسخ")
            .setView(wrap)
            .setPositiveButton("ارسال") { _, _ ->
                val t = input.text.toString().trim()
                if (t.isEmpty()) return@setPositiveButton
                val b = JSONObject().put("id", gid).put("text", t).put("post", post)
                if (parent > 0) b.put("parent", parent)
                write(b) { if (groupId == gid) group(gid) }
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun fa(n: Int) = String.format(java.util.Locale("fa"), "%,d", n)

    /** Today: the hour; otherwise the Persian (Jalali) date. */
    private fun when_(unix: Long): String {
        if (unix <= 0) return ""
        val ms = unix * 1000
        val loc = android.icu.util.ULocale("fa_IR@calendar=persian")
        val today = android.text.format.DateUtils.isToday(ms)
        val f = if (today) android.icu.text.SimpleDateFormat("HH:mm", loc) else android.icu.text.SimpleDateFormat("d MMMM", loc)
        return f.format(java.util.Date(ms))
    }
}
