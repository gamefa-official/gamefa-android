package app.vitranslator.phone.ui

import android.widget.LinearLayout
import android.widget.Toast
import app.vitranslator.phone.Prefs
import app.vitranslator.phone.run.Clip
import app.vitranslator.phone.run.Live

/** 0.6.78 (owner 2026-12-27): «۳۰ ثانیهٔ آخر بازی»: its switch, off until turned on, and with it on the button that keeps the film. */
class ClipCard(private val h: Host) {
    private val k = h.k
    val view: LinearLayout = k.column()

    init {
        draw()
    }

    private fun draw() {
        view.removeAllViews()
        val on = Clip.on(h.act)
        view.addView(k.column(
            k.row(k.grow(k.text("ذخیرهٔ ۳۰ ثانیهٔ آخر بازی", k.base, k.text, k.bold)), k.badge(if (on) "روشن" else "خاموش", on)),
            k.muted(Clip.fault ?: "یک صحنهٔ خوب را از دست ندهید: با یک دکمه، ۳۰ ثانیهٔ آخر با ${if (dubOn(h.act)) "زیرنویس و دوبلهٔ فارسی" else "زیرنویس فارسی"} در گالری گوشی (پوشهٔ Gamefa) ذخیره می‌شود. فقط برای PS5 و PS4. گوشی کمی بیشتر کار می‌کند و گرم‌تر می‌شود؛ لازم نداشتید خاموشش کنید.", small = true),
        ).apply {
            background = k.round(if (on) k.accentSoft else k.panel, 12, if (on) k.accentUi else k.line, if (on) 1.5 else 1)
            setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
            setOnClickListener {
                Clip.set(h.act, !on)
                if (!on && Prefs(h.act).console == "ps5" && Live.state == Live.State.READING) Clip.start(h.act)
                draw()
            }
        })
        if (on) view.addView(k.button("ذخیرهٔ ۳۰ ثانیهٔ آخر", primary = false) { save(h) }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) }
        })
    }

    companion object {
        fun save(h: Host) {
            val app = h.act.applicationContext
            Toast.makeText(app, "در حال ساختن فیلم…", Toast.LENGTH_SHORT).show()
            Clip.save(h.act) { where, why ->
                h.act.runOnUiThread { Toast.makeText(app, if (where != null) "فیلم در گالری، پوشهٔ Gamefa ذخیره شد." else why, Toast.LENGTH_LONG).show() }
            }
        }
    }
}
