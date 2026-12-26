package app.vitranslator.phone.ui

import android.widget.LinearLayout
import app.vitranslator.phone.run.Gemma
import app.vitranslator.phone.run.MlTranslate
import app.vitranslator.phone.run.Offline
import app.vitranslator.phone.run.PhoneTr
import app.vitranslator.phone.run.PhoneWords

/**
 * F246 (owner 2026-12-26): «ترجمهٔ خود گوشی» in «منبع ترجمه»: its switch, its two models (download, on from where it was cut, delete), a
 * sentence to try it with, and in plain words what it is and that gamefa's AI translates better.
 */
internal class PhoneTrCard(private val h: Host) {
    private val k = h.k
    private val act = h.act
    val view = k.column()

    companion object {
        const val WHAT = "وقتی هوش مصنوعی گیمفا جواب ندهد (اینترنت قطع یا ضعیف باشد، سرور جواب ندهد یا سهم ترجمهٔ روز پر شده باشد)، خود گوشی جمله را ترجمه می‌کند تا چیزی جا نماند."
        const val QUALITY = "کیفیت این ترجمه از ترجمهٔ هوش مصنوعی گیمفا پایین‌تر است: ساده‌تر و گاهی رسمی یا اشتباه است و اصطلاح و شوخی را همیشه نمی‌فهمد."
        val MORE = listOf(
            "اول همیشه بستهٔ روی گوشی و هوش مصنوعی گیمفا هستند. ترجمهٔ خود گوشی فقط جای خالی را پر می‌کند.",
            "این ترجمه فقط روی صفحهٔ شما نشان داده می‌شود و هیچ‌جا ذخیره نمی‌شود؛ دفعهٔ بعد که همان جمله بیاید، ترجمهٔ اصلی گیمفا می‌آید.",
            "جمله‌هایی که خود گوشی ترجمه می‌کند دوبله ندارند.",
            "برای همهٔ بازی‌هاست. بازی شما در فهرست نیست؟ «بازی‌های دیگر» را انتخاب کنید: زیرنویس انگلیسی پایین تصویر را خود گوشی ترجمه می‌کند.",
            "بعد از دانلود، بدون اینترنت هم کار می‌کند.",
            "استفاده از آن به انتخاب خودتان است: هر وقت نخواستید خاموشش کنید؛ آن وقت جمله‌ای که هوش مصنوعی جواب نداده انگلیسی می‌ماند.",
        )
        const val LIGHT = "ترجمه با Google Translate؛ حدود ۳۰ مگابایت، برای همهٔ گوشی‌ها. سریع است ولی ترجمه‌اش ساده و رسمی است و گاهی منظور را درست نمی‌رساند."
        const val STRONG = "جدیدترین مدل گوگل برای گوشی (Gemma 4)؛ دانلود حدود ۲٫۵ گیگابایت و جای لازم حدود ۳٫۵ گیگابایت، برای گوشی‌هایی با حداقل ۸ گیگابایت رم. ترجمه‌اش روان‌تر و به حرف زدن نزدیک‌تر است، ولی کندتر است و باتری بیشتری مصرف می‌کند."
        /** what a player reads when the small model's download did not come */
        const val LIGHT_FAILED = "دانلود انجام نشد. این فایل از سرور گوگل می‌آید: اینترنت را بررسی کنید و دوباره بزنید؛ اگر باز نشد، یک بار با اینترنت دیگری (وای‌فای یا سیم‌کارت) امتحان کنید."
        const val TRY = "Come on, we gotta get out of here before the cops show up."
    }

    init {
        draw()
    }

    private fun under(v: android.view.View, top: Int = 8) = v.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(top) } }

    fun draw() {
        view.removeAllViews()
        val mine = PhoneTr.mine(act)
        val on = PhoneTr.on(act)
        view.addView(k.row(k.grow(k.section("ترجمهٔ خود گوشی")), k.badge("جدید")))
        view.addView(k.muted(WHAT))
        view.addView(under(k.warnBox(QUALITY)))
        if (!mine) {
            view.addView(under(k.muted("زمان استفادهٔ شما تمام شده است؛ ترجمهٔ خود گوشی هم مثل بقیهٔ برنامه با اشتراک باز می‌شود.")))
            view.addView(under(k.button("دیدن اشتراک‌ها", primary = true) { (act as? MainActivity)?.showMenu("sub") }))
        } else {
            view.addView(under(k.card(12, k.switch("ترجمهٔ خود گوشی", on) {
                PhoneTr.setOn(act, it)
                // (nothing works without the light one: it comes with the switch)
                if (it && !PhoneTr.lightReady()) light() else draw()
            })))
            if (on) {
                models()
                if (PhoneTr.ready(act)) tryIt()
            }
        }
        view.addView(under(k.link("توضیح کامل") {
            open = !open
            draw()
        }))
        if (open) for (m in MORE) view.addView(under(k.muted("• $m", small = true), 6))
    }

    private var open = false

    private fun light() {
        MlTranslate.startDownload("fa") { h.ui { draw() } }
        draw()
    }

    private fun model(name: String, note: String, badge: String, good: Boolean): LinearLayout = k.column(
        k.row(k.grow(k.text(name, k.base, k.text, k.bold)), k.badge(badge, good)),
        k.muted(note, small = true),
    ).apply {
        background = k.round(if (good) k.accentSoft else k.panel, 12, if (good) k.accentUi else k.line, if (good) 1.5 else 1)
        setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
        under(this)
    }

    private fun models() {
        val st = MlTranslate.state("fa")
        view.addView(model("مدل سبک", LIGHT, when (st) {
            MlTranslate.State.READY -> "آماده ✓"
            MlTranslate.State.DOWNLOADING -> "در حال دانلود…"
            else -> "دانلود نشده"
        }, st == MlTranslate.State.READY).apply {
            if (st == MlTranslate.State.FAILED) addView(k.text(LIGHT_FAILED, k.base - 1f, k.warn).apply { setPadding(0, k.dp(6), 0, 0) })
            if (st == MlTranslate.State.FAILED || st == MlTranslate.State.MISSING) addView(under(k.button(if (st == MlTranslate.State.FAILED) "دوباره دانلود کن" else "دانلود", primary = true) { light() }))
        })
        val cannot = Gemma.cannot(act)
        val here = Gemma.here(act)
        val ready = PhoneTr.strongReady(act)
        val busy = Gemma.downloading
        val strong = model("مدل قوی", STRONG, when {
            ready -> "آماده ✓"
            busy -> "${k.fa(Gemma.percent(act))}٪"
            here -> "خاموش"
            Gemma.begun(act) -> "ناتمام: ${k.fa(Gemma.percent(act))}٪"
            else -> "دانلود نشده"
        }, ready)
        view.addView(strong)
        fun link(s: String, click: () -> Unit) = strong.addView(k.link(s, click).apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(8) } })
        if (cannot != null) {
            strong.addView(k.muted(cannot, small = true).apply { setPadding(0, k.dp(6), 0, 0) })
            if (here || Gemma.begun(act)) link("حذف مدل قوی از گوشی") { remove() }
            return
        }
        if (Gemma.stopped.isNotEmpty() && !busy && !here) strong.addView(k.text(Gemma.stopped, k.base - 1f, k.warn).apply { setPadding(0, k.dp(6), 0, 0) })
        when {
            busy -> {
                strong.addView(k.muted("در حال دانلود؛ برنامه را باز نگه دارید. اگر قطع شود از همان‌جا ادامه می‌دهد.", small = true).apply { setPadding(0, k.dp(6), 0, 0) })
                strong.addView(under(k.button("توقف دانلود") {
                    Gemma.pause()
                    draw()
                }))
                tick()
            }
            !here -> strong.addView(under(k.button(if (Gemma.begun(act)) "ادامهٔ دانلود" else "دانلود (حدود ۲٫۵ گیگابایت)") { download() }))
            else -> {
                strong.addView(under(k.switch("از مدل قوی استفاده شود", PhoneTr.strong(act)) {
                    PhoneTr.setStrong(act, it)
                    draw()
                }))
                link("حذف مدل قوی از گوشی (آزاد شدن حدود ۳٫۳ گیگابایت)") { remove() }
            }
        }
    }

    private fun remove() = k.ask("مدل قوی از گوشی حذف شود؟ برای استفادهٔ دوباره باید از اول دانلود شود.", "حذف") {
        PhoneTr.setStrong(act, false)
        Gemma.delete(act) { h.ui { draw() } }
    }

    private fun download() {
        fun go() {
            PhoneTr.setStrong(act, true)
            Gemma.download(act) { h.ui { draw() } }
            draw()
        }
        val metered = act.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered
        if (metered) k.ask("الان با اینترنت سیم‌کارت وصل هستید. حدود ۲٫۵ گیگابایت از بستهٔ اینترنت شما کم می‌شود. دانلود شود؟", "دانلود") { go() } else go()
    }

    private var ticking = false
    private fun tick() {
        if (ticking) return
        ticking = true
        view.postDelayed({
            ticking = false
            if (view.isAttachedToWindow) draw()
        }, 2000)
    }

    private fun tryIt() {
        val out = k.muted("", small = true)
        val game = GamePick.now(h.cfg)
        lateinit var b: android.widget.TextView
        b = k.button("امتحان کن") {
            b.isEnabled = false
            out.text = "در حال ترجمه…"
            Thread {
                val strong = PhoneTr.strongReady(act)
                // (the strong one is loaded first: some seconds, once)
                if (strong) Gemma.warm(act)
                val end = System.currentTimeMillis() + 40_000
                while (strong && !Gemma.loaded && Gemma.loading && System.currentTimeMillis() < end) Thread.sleep(200)
                val t0 = System.currentTimeMillis()
                val fa = PhoneTr.line(act, TRY, game)
                val ms = System.currentTimeMillis() - t0
                h.ui {
                    b.isEnabled = true
                    out.text = if (fa == null) "ترجمه نشد؛ دوباره بزنید. اگر باز نشد، از «پشتیبانی» به ما بگویید." else
                        "$fa\n(${if (PhoneTr.lastStrong) "مدل قوی" else "مدل سبک"}، ${k.fa((ms / 1000).toInt())}٫${k.fa((ms % 1000 / 100).toInt())} ثانیه)" +
                            (if (strong && !PhoneTr.lastStrong && !Gemma.loaded) "\nمدل قوی الان باز نشد (حافظهٔ آزاد گوشی کم است)؛ تا باز شدنش مدل سبک ترجمه می‌کند." else "")
                }
            }.start()
        }
        view.addView(k.card(12, k.text("امتحان با یک جمله", k.base, k.text, k.bold), k.muted(TRY, small = true).apply { textDirection = android.view.View.TEXT_DIRECTION_LTR }, under(b), out).also { under(it) })
    }
}
