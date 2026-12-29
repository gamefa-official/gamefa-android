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
        const val ALL = "برای همه روشن است و مدل سبکش (حدود ۳۰ مگابایت) یک بار خودش دانلود می‌شود."
        const val QUALITY = "کیفیت این ترجمه از ترجمهٔ هوش مصنوعی گیمفا پایین‌تر است: ساده‌تر و گاهی رسمی یا اشتباه است و اصطلاح و شوخی را همیشه نمی‌فهمد."
        val MORE = listOf(
            "اول همیشه بستهٔ روی گوشی و هوش مصنوعی گیمفا هستند. ترجمهٔ خود گوشی فقط جای خالی را پر می‌کند.",
            "این ترجمه فقط روی صفحهٔ شما نشان داده می‌شود و هیچ‌جا ذخیره نمی‌شود؛ دفعهٔ بعد که همان جمله بیاید، ترجمهٔ اصلی گیمفا می‌آید.",
            "جمله‌هایی که خود گوشی ترجمه می‌کند دوبله ندارند.",
            "برای همهٔ بازی‌هاست. بازی شما در فهرست نیست؟ زیر فهرست، «بازی‌های دیگر» را بزنید: زیرنویس انگلیسی پایین تصویر را خود گوشی ترجمه می‌کند.",
            "بعد از دانلود، بدون اینترنت هم کار می‌کند. با به‌روزرسانی برنامه دوباره دانلود نمی‌شود.",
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

    private var looking = false
    private var known = true

    /** F267: is the light model here? Asked beside the page, which is drawn again with the answer. */
    private fun look() {
        if (looking) return
        looking = true
        MlTranslate.look("fa") { h.ui {
            looking = false
            draw()
        } }
    }

    fun draw() {
        // (asked once for the whole drawing: the answer may come in the middle of it)
        known = MlTranslate.known("fa")
        if (!known) look()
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
            view.addView(under(k.muted(ALL)))
            view.addView(under(k.card(12, k.switch("ترجمهٔ خود گوشی", on) {
                PhoneTr.setOn(act, it)
                // (nothing works without the light one: it comes with the switch)
                if (it && MlTranslate.known("fa") && !PhoneTr.lightReady()) light() else draw()
            })))
            models(on)
            if (PhoneTr.ready(act)) tryIt()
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

    /** the strong one is the player's choice and this phone can run it; else the light one is in use */
    private fun strongChosen() = PhoneTr.strong(act) && Gemma.cannot(act) == null

    private fun model(name: String, note: String, badge: String, chosen: Boolean): LinearLayout = k.column(
        k.row(k.grow(k.text(name, k.base, k.text, k.bold)), k.badge(badge, chosen)),
        k.muted(note, small = true),
    ).apply {
        background = k.round(if (chosen) k.accentSoft else k.panel, 12, if (chosen) k.accentUi else k.line, if (chosen) 1.5 else 1)
        setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10))
        under(this)
    }

    /**
     * F247 (owner 2026-12-26: "how is the light or the strong model chosen? there is no option"): both were shown only once the
     * switch was on. Now both are always there, each with its button; the one chosen is marked, and choosing one switches it on.
     */
    private fun models(on: Boolean) {
        val strong = on && strongChosen()
        view.addView(under(k.text("کدام مدل ترجمه کند؟ یکی را انتخاب کنید:", k.base, k.text, k.bold), 14))
        lightCard(on && !strong)
        strongCard(strong)
    }

    private fun pick(strong: Boolean) {
        PhoneTr.setOn(act, true)
        PhoneTr.setStrong(act, strong)
        // (the light one comes with the strong one too: it takes over when that is slow or is not loaded yet)
        if (MlTranslate.known("fa") && !PhoneTr.lightReady()) light() else draw()
    }

    private fun lightCard(chosen: Boolean) {
        val st = MlTranslate.state("fa")
        val c = model("مدل سبک", LIGHT, when {
            !known -> "در حال بررسی…"
            st == MlTranslate.State.DOWNLOADING -> "در حال دانلود…"
            chosen && st == MlTranslate.State.READY -> "فعال ✓"
            st == MlTranslate.State.READY -> "آماده"
            else -> "دانلود نشده"
        }, chosen)
        view.addView(c)
        if (!known) return
        if (st == MlTranslate.State.FAILED) c.addView(k.text(LIGHT_FAILED, k.base - 1f, k.warn).apply { setPadding(0, k.dp(6), 0, 0) })
        when {
            st == MlTranslate.State.DOWNLOADING -> tick() // (F251: it may have begun by itself: seen when it is here)
            st == MlTranslate.State.READY -> if (!chosen) c.addView(under(k.button("انتخاب مدل سبک", primary = true) { pick(false) }))
            st == MlTranslate.State.FAILED -> c.addView(under(k.button("دوباره دانلود کن", primary = true) { pick(false) }))
            else -> c.addView(under(k.button("انتخاب و دانلود (حدود ۳۰ مگابایت)", primary = true) { pick(false) }))
        }
    }

    private fun strongCard(chosen: Boolean) {
        val cannot = Gemma.cannot(act)
        val here = Gemma.here(act)
        val busy = Gemma.downloading
        val c = model("مدل قوی", STRONG, when {
            busy -> "${k.fa(Gemma.percent(act))}٪"
            chosen && here -> "فعال ✓"
            here -> "آماده"
            Gemma.begun(act) -> "ناتمام: ${k.fa(Gemma.percent(act))}٪"
            else -> "دانلود نشده"
        }, chosen)
        view.addView(c)
        fun link(s: String, click: () -> Unit) = c.addView(k.link(s, click).apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(8) } })
        if (cannot != null) {
            c.addView(k.muted(cannot, small = true).apply { setPadding(0, k.dp(6), 0, 0) })
            if (here || Gemma.begun(act)) link("حذف مدل قوی از گوشی") { remove() }
            return
        }
        if (Gemma.stopped.isNotEmpty() && !busy && !here) c.addView(k.text(Gemma.stopped, k.base - 1f, k.warn).apply { setPadding(0, k.dp(6), 0, 0) })
        when {
            busy -> {
                c.addView(k.muted("در حال دانلود؛ برنامه را باز نگه دارید. اگر قطع شود از همان‌جا ادامه می‌دهد. تا آماده شدنش مدل سبک ترجمه می‌کند.", small = true).apply { setPadding(0, k.dp(6), 0, 0) })
                c.addView(under(k.button("توقف دانلود") {
                    Gemma.pause()
                    draw()
                }))
                tick()
            }
            !here -> c.addView(under(k.button(if (Gemma.begun(act)) "ادامهٔ دانلود" else "انتخاب و دانلود (حدود ۲٫۵ گیگابایت)") { download() }))
            else -> {
                if (!chosen) c.addView(under(k.button("انتخاب مدل قوی", primary = true) { pick(true) }))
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
            Gemma.download(act) { h.ui { draw() } }
            pick(true)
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
                val end = System.currentTimeMillis() + 90_000
                while (strong && !Gemma.loaded && Gemma.loading && System.currentTimeMillis() < end) Thread.sleep(200)
                val t0 = System.currentTimeMillis()
                PhoneTr.forget()
                val fa = PhoneTr.line(act, TRY, game, patient = true)
                val ms = System.currentTimeMillis() - t0
                h.ui {
                    b.isEnabled = true
                    out.text = if (fa == null) "ترجمه نشد؛ دوباره بزنید. اگر باز نشد، از «پشتیبانی» به ما بگویید." else
                        "$fa\n(${if (!PhoneTr.lastStrong) "مدل سبک" else if (Gemma.gpu) "مدل قوی، با پردازندهٔ گرافیکی" else "مدل قوی"}، ${k.fa((ms / 1000).toInt())}٫${k.fa((ms % 1000 / 100).toInt())} ثانیه)" +
                            (if (strong && !PhoneTr.lastStrong && !Gemma.loaded) (if (Gemma.loading) "\nمدل قوی هنوز در حال باز شدن است (بار اول بیشتر طول می‌کشد)؛ کمی بعد دوباره بزنید." else "\nمدل قوی الان باز نشد (حافظهٔ آزاد گوشی کم است)؛ تا باز شدنش مدل سبک ترجمه می‌کند.") else "")
                }
            }.start()
        }
        view.addView(k.card(12, k.text("امتحان با یک جمله", k.base, k.text, k.bold), k.muted(TRY, small = true).apply { textDirection = android.view.View.TEXT_DIRECTION_LTR }, under(b), out).also { under(it) })
    }
}
