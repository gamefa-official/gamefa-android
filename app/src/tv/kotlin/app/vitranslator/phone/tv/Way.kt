package app.vitranslator.phone.tv

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.provider.Settings
import android.webkit.WebView
import app.vitranslator.phone.App
import app.vitranslator.phone.run.Dub

/** Where the game is watched, and what this TV can do for it. */
object Way {
    /** the console's own picture on its HDMI input, the Persian drawn over it: the best picture, no delay */
    const val HDMI = "hdmi"
    /** the same input played by this app (no permission needed), the Persian over it */
    const val HDMI_INSIDE = "hdmi_inside"
    /** Remote Play's picture inside this app: any TV or box, a little late */
    const val STREAM = "stream"

    val NAMES = listOf(
        HDMI to "روی ورودی HDMI (پیشنهادی): بهترین تصویر",
        HDMI_INSIDE to "داخل برنامه از HDMI: اگر راه اول روی این تلویزیون نشد",
        STREAM to "داخل برنامه با ریموت پلی: روی هر تلویزیون و باکسی، تصویر کمی دیرتر می‌آید",
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences("gamefa", 0)

    /** a box or a stick plugged into a TV has no HDMI input of its own: only Remote Play's picture is there */
    fun possible(hdmi: Int): List<String> = if (hdmi == 0) listOf(STREAM) else listOf(HDMI, HDMI_INSIDE, STREAM)

    fun of(chosen: String?, hdmi: Int): String = chosen?.takeIf { it in possible(hdmi) } ?: possible(hdmi).first()

    fun now(ctx: Context): String = of(sp(ctx).getString("tv_way", null), Inputs.passthrough(ctx).size)

    fun choose(ctx: Context, way: String) = sp(ctx).edit().putString("tv_way", way).remove("tv_taken").apply()

    // ---- 0.6.66 (#1619, #1711: a Gplus TV): the input played inside the app, and the TV's own HDMI screen comes over it at once

    /** (pure) the app left the screen by itself within seconds of opening the input: neither Home nor «leave» */
    // (F312, #2085's film, Gplus GTV-65PU751S: Android calls a screen opened by another app «the user leaves» too, so the TV's own screen
    // was taken for the Home key and nothing was ever said: in the first seconds nobody presses Home)
    fun taken(way: String, finishing: Boolean, home: Boolean, sinceTuneMs: Long) = way == HDMI_INSIDE && !finishing && sinceTuneMs in 0..(if (home) 6_000 else 20_000)

    fun tookOver(ctx: Context) = sp(ctx).getBoolean("tv_taken", false)

    fun setTaken(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("tv_taken", on).apply()

    /** the console's input: its id, chosen once */
    fun input(ctx: Context): Inputs.Hdmi? {
        val all = Inputs.passthrough(ctx)
        return all.firstOrNull { it.id == sp(ctx).getString("tv_input", "") } ?: all.singleOrNull()
    }

    fun setInput(ctx: Context, id: String) = sp(ctx).edit().putString("tv_input", id).apply()

    /** The TV's own screen of that input, opened; false when this TV has no way for an app to do it. */
    fun open(ctx: Context, input: Inputs.Hdmi): Boolean = try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(input.id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: RuntimeException) {
        android.util.Log.w("Way", "open input", e)
        false
    }

    /** for the support's report: all that decides whether it works on this TV */
    fun report(ctx: Context): String = buildString {
        append("way=").append(now(ctx)).append(", overlay allowed=").append(Settings.canDrawOverlays(ctx)).append(", shown=").append(Overlay.shown)
        append(", refused=").append(Overlay.refused).append(", inputs=").append(Inputs.passthrough(ctx).joinToString("|") { it.label + ":" + it.id.takeLast(24) })
        append(", chosen=").append(input(ctx)?.label ?: "-").append(", input now=").append(Inputs.current(ctx.contentResolver) ?: "not told")
        append(", inside=").append(PlayActivity.said).append(if (tookOver(ctx)) " (the TV's own screen came over it)" else "").append(", page=").append(GamePage.said)
        append(", web engine=").append(try { WebView.getCurrentWebViewPackage()?.versionName } catch (e: RuntimeException) { null } ?: "none")
        val m = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
        append(", memory free=").append(m.availMem shr 20).append("/").append(m.totalMem shr 20).append(" MB low=").append(m.lowMemory)
        val c = try { org.json.JSONObject(App.core.configJson()) } catch (e: Exception) { org.json.JSONObject() }
        append(", decoder=").append(c.optString("stream_decoder").ifEmpty { "hardware" }).append(", show=").append(app.vitranslator.phone.ui.showMode(ctx))
        append(", dub: ").append(Dub.status())
    }
}
