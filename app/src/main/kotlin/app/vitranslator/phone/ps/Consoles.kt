package app.vitranslator.phone.ps

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * More than one console, or more than one account on a console (owner 2027-01-01: "add what GlossaSub has"; a PS5 in the living
 * room and one in the bedroom, two brothers on one PS5): a link made once is kept when another is made, and one press brings it
 * back, without a new code. The one in use stays where it was (Ps5.saved); the others are kept beside it.
 */
object Consoles {
    private const val OTHERS = "others"
    private val ITS = listOf("console", "address", "name")
    private val ACCOUNT = listOf("account_id", "online_id")

    /** One put aside: [name] the console's, [account] the PSN name it was linked with (may be empty). */
    data class Kept(val four: Boolean, val name: String, val host: String, val account: String)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("ps5", Context.MODE_PRIVATE)

    private fun read(p: SharedPreferences): List<JSONObject> = try {
        JSONArray(p.getString(OTHERS, "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    } catch (e: org.json.JSONException) {
        emptyList()
    }

    fun list(ctx: Context): List<Kept> = read(sp(ctx)).map {
        Kept(it.optBoolean("four"), it.optString("name").ifEmpty { if (it.optBoolean("four")) "PS4" else "PS5" }, it.optString("address"), it.optString("online_id"))
    }

    /** The one in use, as it is kept aside; null: nothing is linked. */
    private fun now(p: SharedPreferences): JSONObject? {
        val four = Ps5.ps4
        if (p.getString(Ps5.own("console", four), "").isNullOrEmpty()) return null
        val o = JSONObject().put("four", four)
        for (n in ITS) o.put(n, p.getString(Ps5.own(n, four), "") ?: "")
        for (n in ACCOUNT) o.put(n, p.getString(n, "") ?: "")
        if (o.optString("name").isEmpty()) o.put("name", Ps5.saved(p)?.nickname ?: "")
        return o
    }

    private fun write(p: SharedPreferences, all: List<JSONObject>, more: SharedPreferences.Editor.() -> Unit) {
        p.edit().putString(OTHERS, JSONArray(all).toString()).apply(more).apply()
    }

    /** The one in use is put aside, and the screen is ready to link another. */
    fun another(ctx: Context) {
        val p = sp(ctx)
        val n = now(p) ?: return
        write(p, read(p) + n) {
            for (k in ITS) remove(Ps5.own(k, Ps5.ps4))
            for (k in ACCOUNT) remove(k)
        }
    }

    /** Number [i] of [list] is the one in use from now on; the one that was is put aside in its place. */
    fun use(ctx: Context, i: Int) {
        val p = sp(ctx)
        val all = read(p).toMutableList()
        val o = all.getOrNull(i) ?: return
        val was = now(p)
        if (was != null) all[i] = was else all.removeAt(i)
        val (from, to) = Ps5.ps4 to o.optBoolean("four")
        write(p, all) {
            if (was != null) for (k in ITS) remove(Ps5.own(k, from))
            for (k in ITS) putString(Ps5.own(k, to), o.optString(k))
            for (k in ACCOUNT) putString(k, o.optString(k))
        }
        Ps5.choose(ctx, to)
    }

    fun drop(ctx: Context, i: Int) {
        val p = sp(ctx)
        write(p, read(p).filterIndexed { n, _ -> n != i }) {}
    }
}
