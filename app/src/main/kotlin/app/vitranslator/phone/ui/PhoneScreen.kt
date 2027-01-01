package app.vitranslator.phone.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import app.vitranslator.phone.R
import app.vitranslator.phone.Prefs
import app.vitranslator.phone.run.FloatSub
import app.vitranslator.phone.run.ScreenSource
import app.vitranslator.phone.run.TranslateService

/**
 * 0.6.91 (owner 2027-01-01: "add GlossaSub's features"): «این گوشی» as the picture's source: a game on the phone itself, or the console
 * in Sony's or Microsoft's own app on it, with the Persian subtitle over it ([ScreenSource], [FloatSub]).
 */
object PhoneScreen {
    const val ASK = 71
    const val ABOUT = "بازی‌ای که روی همین گوشی باز است: بازی خود گوشی، یا کنسول در برنامهٔ PS Remote Play سونی، Xbox، Steam Link یا هر برنامهٔ دیگر. زیرنویس فارسی روی خود بازی می‌آید."

    /** (the page's test is in the TV build: see src/testTv) */
    internal var tvApp = Remote.TV

    /** A television has no other app to read; Android 8 on: the window over other apps as it is now. */
    fun offered(act: Activity): Boolean = !tvApp && !app.vitranslator.phone.BuildConfig.GOOGLE && Build.VERSION.SDK_INT >= 26 && !act.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    fun tile(h: Host, on: Boolean, changed: () -> Unit): View {
        val k = h.k
        return k.row(
            k.icon(R.drawable.ic_phone, if (on) k.accentUi else k.muted, 26),
            k.grow(k.column(
                k.text("این گوشی", k.base - 0.5f, if (on) k.text else k.muted, k.bold),
                k.text("بازی یا برنامهٔ روی همین گوشی · تازه و آزمایشی", k.base - 2f, k.muted),
            )),
            gap = 12,
        ).apply {
            background = if (on) k.round(k.panel2, 20, k.accentUi, 2) else k.round(k.panel, 20, k.line)
            setPadding(k.dp(16), k.dp(10), k.dp(16), k.dp(10))
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            contentDescription = "این گوشی"
            setOnClickListener {
                if (Prefs(h.act).console != "phone") {
                    Prefs(h.act).console = "phone"
                    changed()
                }
            }
        }
    }

    fun setup(h: Host, add: (View) -> Unit, again: () -> Unit) {
        val k = h.k
        val allowed = ScreenSource.canFloat(h.act)
        val card = k.card(14)
        card.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(14) }
        card.addView(k.text(if (allowed) "✓ اجازهٔ نمایش روی بازی داده شده است" else "۱) اجازهٔ نمایش روی بازی", k.base, if (allowed) k.ok else k.text, k.bold))
        if (!allowed) {
            card.addView(k.muted("اندروید یک بار می‌پرسد. در صفحه‌ای که باز می‌شود «Gamefa» را پیدا و روشن کنید، بعد به برنامه برگردید.", small = true))
            card.addView(k.button("دادن اجازه", primary = true) { allow(h.act) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } })
        }
        add(card)
        val how = k.card(14)
        how.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
        how.addView(k.text("کار با آن", k.base, k.text, k.bold))
        how.addView(k.muted(
            "• «بازی شما» را درست انتخاب کنید و «شروع ترجمه» را بزنید.\n" +
                "• اندروید هر بار می‌پرسد چه چیزی دیده شود: «کل صفحه» را انتخاب کنید.\n" +
                "• به بازی بروید، گوشی را افقی بگیرید و زیرنویس انگلیسی بازی را روشن کنید.\n" +
                "• تصویر فقط روی خود گوشی خوانده می‌شود و جایی فرستاده یا ذخیره نمی‌شود.\n" +
                "• پایان: «توقف» در اعلان گیمفا.",
            small = true,
        ).apply { setLineSpacing(0f, 1.3f) })
        add(how)
        val place = k.card(14)
        place.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) }
        place.addView(k.text("جای زیرنویس فارسی", k.base, k.text, k.bold))
        place.addView(k.segmented(FloatSub.PLACES, FloatSub.get(h.act)) { FloatSub.set(h.act, it) }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) } })
        place.addView(k.muted("اندازه، رنگ و فونت از «ظاهر زیرنویس» می‌آید.", small = true))
        add(place)
    }

    private fun allow(act: Activity) {
        val own = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.packageName))
        for (i in listOf(own, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + act.packageName)))) {
            try {
                act.startActivity(i)
                return
            } catch (e: RuntimeException) {
                // (a phone without that page: the next)
            }
        }
        Toast.makeText(act, "در تنظیمات گوشی، بخش برنامه‌ها، «نمایش روی برنامه‌های دیگر» را برای Gamefa روشن کنید.", Toast.LENGTH_LONG).show()
    }

    fun start(act: Activity, k: Kit) {
        if (!ScreenSource.canFloat(act)) {
            k.ask("برای آمدن زیرنویس روی بازی، اندروید یک اجازه می‌خواهد: «نمایش روی برنامه‌های دیگر». آن را برای Gamefa روشن کنید و دوباره «شروع ترجمه» را بزنید.", "دادن اجازه") { allow(act) }
            return
        }
        val m = act.getSystemService(MediaProjectionManager::class.java)
        try {
            @Suppress("DEPRECATION")
            act.startActivityForResult(
                // (the whole screen: one app alone would stop at the game's own login page or launcher)
                if (Build.VERSION.SDK_INT >= 34) m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) else m.createScreenCaptureIntent(),
                ASK,
            )
        } catch (e: RuntimeException) {
            Toast.makeText(act, "این گوشی اجازهٔ خواندن صفحه را به برنامه‌ها نمی‌دهد.", Toast.LENGTH_LONG).show()
        }
    }

    fun picked(act: Activity, result: Int, data: Intent?) {
        if (result != Activity.RESULT_OK || data == null) {
            Toast.makeText(act, "بدون اجازهٔ دیدن صفحه، زیرنویس بازی خوانده نمی‌شود.", Toast.LENGTH_LONG).show()
            return
        }
        TranslateService.startPhone(act, result, data)
        Toast.makeText(act, "حالا به بازی بروید؛ زیرنویس فارسی روی بازی می‌آید.", Toast.LENGTH_LONG).show()
    }
}
