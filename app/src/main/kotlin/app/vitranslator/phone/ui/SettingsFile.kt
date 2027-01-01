package app.vitranslator.phone.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import org.json.JSONObject

/**
 * F318 (owner 2027-01-01: "the most complete app in this field"; another app has it): the player's settings in one file, to be kept or taken
 * to a new phone. Only how things look and behave: nothing that opens an account or a console (the login, the PS5's and the Xbox's
 * registration, the TVs' keys, this phone's own id) is ever written, and a file's other keys are not read back.
 */
object SettingsFile {
    const val SAVE = 51
    const val OPEN = 52
    const val KIND = "gamefa-settings"
    private const val MAX = 2 shl 20

    enum class T { S, B, I, F }

    /** the "gamefa" preferences: the subtitle's look on the phone and the TV, the dub, the sound, the extras */
    val OWN = mapOf(
        "sub_size" to T.S, "sub_font" to T.S, "sub_color" to T.S, "name_size" to T.S, "name_color" to T.S, "show_names" to T.B, "show_before" to T.B,
        "areas_in_place" to T.B, "sub_stay" to T.S, "subs_bare" to T.B,
        "tv_size" to T.S, "tv_font" to T.S, "tv_color" to T.S, "tv_place" to T.S, "tv_bg" to T.S, "tv_shift" to T.S, "tv_look_set" to T.B,
        "show_mode" to T.S, "dub_speed" to T.S, "dub_extra" to T.B, "dub_tv" to T.B, "dub_tv_only" to T.B, "float_place" to T.S, "more_on" to T.B,
        "game_audio" to T.B, "xbox_audio" to T.B, "clip30" to T.B, "phone_tr" to T.B, "pack_auto" to T.B, "cache_mb" to T.I,
    )

    /** the "prefs" preferences: the game, the console, the capture card, the full screen of translations */
    val APP = mapOf(
        "game" to T.S, "console" to T.S, "dark" to T.B, "preview" to T.B, "xbox_web_player" to T.B, "stream_low_latency" to T.B,
        "card_driver" to T.S, "card_4k" to T.B, "card_sound" to T.B, "live_text_size" to T.F, "live_english" to T.B, "live_rotation" to T.S,
    )

    /** the core's settings (config.json): the game profiles the player made, the times, the stream */
    val CORE = listOf(
        "profile", "profiles", "area_fx", "gamefa_look", "gamefa_stay_s", "gamefa_map_text", "gamefa_h265", "theme", "fps_badge", "fps_corner",
        "stream_codec", "stream_fps", "stream_bitrate_kbps", "stream_fast_recovery", "ps5_resolution", "xbox_resolution",
    )

    /** a value as its setting keeps it, or null when the file has something else there */
    fun typed(v: Any?, t: T): Any? = when (t) {
        T.S -> (v as? String)?.takeIf { it.length <= 200 }
        T.B -> v as? Boolean
        T.I -> (v as? Number)?.toInt()
        T.F -> (v as? Number)?.toFloat()?.takeIf { it.isFinite() }
    }

    private fun chosen(all: Map<String, *>, keys: Map<String, T>) = JSONObject().apply {
        for ((k, t) in keys) typed(all[k], t)?.let { put(k, if (it is Float) it.toDouble() else it) }
    }

    fun text(own: Map<String, *>, app: Map<String, *>, core: JSONObject, version: String): String = JSONObject()
        .put("kind", KIND).put("v", 1).put("version", version)
        .put("own", chosen(own, OWN)).put("app", chosen(app, APP))
        .put("core", JSONObject().apply { for (k in CORE) if (core.has(k) && !core.isNull(k)) put(k, core.get(k)) })
        .toString(1)

    class Read(val own: Map<String, Any>, val app: Map<String, Any>, val core: JSONObject)

    /** the file's settings that this app knows; null: not a file of this app */
    fun read(text: String): Read? {
        val j = try { JSONObject(text) } catch (_: Exception) { return null }
        if (j.optString("kind") != KIND) return null
        fun of(name: String, keys: Map<String, T>): Map<String, Any> {
            val o = j.optJSONObject(name) ?: return emptyMap()
            return keys.mapNotNull { (k, t) -> typed(o.opt(k), t)?.let { k to it } }.toMap()
        }
        val c = j.optJSONObject("core") ?: JSONObject()
        return Read(of("own", OWN), of("app", APP), JSONObject().apply { for (k in CORE) if (c.has(k) && !c.isNull(k)) put(k, c.get(k)) })
    }

    private fun put(ctx: Context, prefs: String, all: Map<String, Any>) {
        val e = ctx.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit()
        for ((k, v) in all) when (v) {
            is String -> e.putString(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Float -> e.putFloat(k, v)
        }
        e.commit()
    }

    private fun say(act: Activity, t: String) = Toast.makeText(act, t, Toast.LENGTH_LONG).show()

    private fun open(act: Activity, i: Intent, code: Int) = try {
        @Suppress("DEPRECATION")
        act.startActivityForResult(i, code)
    } catch (e: Exception) {
        say(act, "برنامه‌ای برای انتخاب فایل روی این دستگاه پیدا نشد.")
    }

    fun save(act: Activity) {
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        open(act, Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "gamefa-settings-$day.json"), SAVE)
    }

    fun restore(act: Activity) =
        open(act, Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), OPEN)

    /** MainActivity.onActivityResult; [again] starts the screens again with the settings just read */
    fun picked(act: Activity, cfg: Cfg, code: Int, resultCode: Int, data: Intent?, again: () -> Unit) {
        val uri = data?.data?.takeIf { resultCode == Activity.RESULT_OK } ?: return
        if (code == SAVE) write(act, cfg, uri) else load(act, cfg, uri, again)
    }

    private fun write(act: Activity, cfg: Cfg, uri: Uri) {
        val t = text(act.getSharedPreferences("gamefa", 0).all, act.getSharedPreferences("prefs", 0).all, cfg.c, app.vitranslator.phone.BuildConfig.VERSION_NAME)
        Thread {
            val ok = try {
                act.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(t.toByteArray()) }
                true
            } catch (e: Exception) {
                android.util.Log.w("gfa-settings", "not written", e)
                false
            }
            act.runOnUiThread { say(act, if (ok) "تنظیمات در فایل ذخیره شد." else "فایل ذخیره نشد؛ جای دیگری را انتخاب کنید.") }
        }.start()
    }

    private fun load(act: Activity, cfg: Cfg, uri: Uri, again: () -> Unit) {
        cfg.flush()
        Thread {
            val r = try {
                act.contentResolver.openInputStream(uri)!!.use { s ->
                    val b = java.io.ByteArrayOutputStream()
                    val part = ByteArray(1 shl 16)
                    while (true) {
                        val n = s.read(part)
                        if (n < 0) break
                        b.write(part, 0, n)
                        if (b.size() > MAX) error("too large")
                    }
                    read(b.toString("UTF-8"))
                }
            } catch (e: Exception) {
                android.util.Log.w("gfa-settings", "not read", e)
                null
            }
            // (the core first, and waited for: it checks every value, and the screens that start again read its settings)
            val ok = r != null && try {
                if (r.core.length() > 0) app.vitranslator.phone.App.core.updateConfig(r.core.toString())
                put(act, "gamefa", r.own)
                put(act, "prefs", r.app)
                true
            } catch (e: Exception) {
                android.util.Log.w("gfa-settings", "not used", e)
                false
            }
            act.runOnUiThread {
                say(act, if (ok) "تنظیمات از فایل برگشت." else if (r == null) "این فایل، فایل تنظیمات گیمفا نیست." else "تنظیمات این فایل خوانده نشد.")
                if (ok) again()
            }
        }.start()
    }
}
