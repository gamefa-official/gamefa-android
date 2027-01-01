package app.vitranslator.phone.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import app.vitranslator.phone.R
import app.vitranslator.phone.ps.Ps5

/**
 * gamefa (owner 2026-11-21: "many players know little; setup must be complete before playing, and
 * every error must say what to do, so they never need support"). The phone's own checks before
 * PS Remote Play (Wi-Fi, VPN, battery saver, the PS5 paired), drawn as a checklist with a fix button
 * each, and every Remote Play failure turned into a plain Persian cause and fix.
 */
object Setup {
    data class Check(val ok: Boolean, val blocking: Boolean, val title: String, val fix: String, val action: String?, val open: ((Activity) -> Unit)?)

    private fun caps(ctx: Context): List<NetworkCapabilities> {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        @Suppress("DEPRECATION")
        return cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
    }

    /** on Wi-Fi or Ethernet, or (0.4.73) the phone's own hotspot is on, with the PS5 on it */
    fun onLan(ctx: Context) = caps(ctx).any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } ||
        app.vitranslator.phone.ps.Ps5.lanBroadcasts().isNotEmpty()
    fun vpnOn(ctx: Context) = caps(ctx).any { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
    fun batteryFree(ctx: Context) = ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) ?: true
    fun paired(ctx: Context) = Ps5.saved(ctx) != null

    /** 0.4.98 (owner 2026-12-04, realme: the battery settings page has only «allow in background», and the check stays
     *  red): the system's own window that takes Gamefa out of the battery optimisation; the settings list if it cannot */
    fun batteryAsk(a: Activity) {
        try {
            a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:" + a.packageName)))
        } catch (e: Exception) {
            settings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)(a)
        }
    }

    private fun settings(action: String): (Activity) -> Unit = { a ->
        try {
            a.startActivity(Intent(action))
        } catch (e: Exception) {
            a.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun checks(ctx: Context): List<Check> = listOf(
        Check(
            onLan(ctx), true,
            if (Remote.TV) "تلویزیون به اینترنت خانه وصل است" else "گوشی به وای‌فای خانه یا هات‌اسپات خودش وصل است",
            if (Remote.TV) "تلویزیون به شبکهٔ خانه وصل نیست. در تنظیمات تلویزیون، آن را با کابل شبکه یا وای‌فای به همان مودمی وصل کنید که PS5 به آن وصل است." else "گوشی به وای‌فای وصل نیست و هات‌اسپات گوشی هم روشن نیست. یا به وای‌فای همان مودمی وصل شوید که PS5 به آن وصل است، یا هات‌اسپات همین گوشی را روشن کنید و PS5 را به آن وصل کنید (راهنما › PS5 › «بدون مودم: هات‌اسپات گوشی»). اینترنت موبایل به‌تنهایی کار نمی‌کند.",
            "تنظیمات وای‌فای", settings(Settings.ACTION_WIFI_SETTINGS),
        ),
        Check(
            !vpnOn(ctx), true,
            "VPN خاموش است",
            "VPN روشن است. VPN جلوی پیدا کردن و وصل شدن به PS5 را می‌گیرد. برنامهٔ VPN را باز کنید و خاموشش کنید (فیلترشکن لازم نیست).",
            "تنظیمات VPN", settings(Settings.ACTION_VPN_SETTINGS),
        ),
        Check(
            batteryFree(ctx), false,
            "صرفه‌جویی باتری برای Gamefa خاموش است",
            "صرفه‌جویی باتری ممکن است وسط بازی ترجمه را قطع کند. دکمه را بزنید و در پنجره‌ای که می‌آید «اجازه دادن» (Allow) را بزنید. (در بعضی گوشی‌ها مثل ریلمی و اوپو «مجاز کردن در پس‌زمینه» به‌تنهایی کافی نیست.)",
            "خاموش کردن صرفه‌جویی", { a -> batteryAsk(a) },
        ),
        Check(
            paired(ctx), true,
            "گوشی به PS5 وصل (Pair) شده است",
            "هنوز به PS5 وصل نشده‌اید. در همین صفحه سه مرحلهٔ «حساب PSN»، «پیدا کردن PS5» و «کد PS5» را کامل کنید.",
            null, null,
        ),
        // (a TV is always plugged in, and has no such page)
    ).filterNot { Remote.TV && "باتری" in it.title }.map { it.copy(title = Ps5.say(it.title), fix = Ps5.say(it.fix)) }

    /** The first check that stops translating, or null when all are fine. */
    fun blocker(ctx: Context): Check? = checks(ctx).firstOrNull { it.blocking && !it.ok }

    /** The checklist card (re-drawn by the panel on resume). */
    fun card(h: Host): View {
        val k = h.k
        val col = k.column()
        col.addView(k.text("پیش از شروع", k.base + 1f, k.text, k.heavy))
        for (c in checks(h.act)) {
            val icon = k.text(if (c.ok) "✓" else if (c.blocking) "✗" else "!", k.base + 1f, if (c.ok) k.ok else if (c.blocking) k.err else k.warn, k.heavy)
            val texts = k.column(k.text(c.title, k.base - 0.5f, if (c.ok) k.text else (if (c.blocking) k.err else k.warn), k.bold))
            if (!c.ok) {
                texts.addView(k.muted(c.fix, small = true).apply { setLineSpacing(0f, 1.3f); setPadding(0, k.dp(3), 0, 0) })
                if (c.action != null && c.open != null) {
                    texts.addView(k.button(c.action) { c.open.invoke(h.act) }.apply {
                        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(6) }
                    })
                }
            }
            col.addView(k.row(icon, k.grow(texts), gap = 10).apply { setPadding(0, k.dp(8), 0, k.dp(4)) })
        }
        return k.card(14, col)
    }

    /**
     * gamefa 0.4.85 (owner 2026-11-25: "a button right where the error shows that explains the steps to fix it";
     * F030: "Unknown Session Request Error" on a Redmi Pad 2 with a TV, the second player with it): the steps for
     * a Remote Play failure, in order, for the «راهنمای رفع خطا» button under «شروع ترجمه».
     */
    fun fixSteps(detail: String?, console: String): String {
        return Remote.say(Ps5.say(steps(detail, console)))
    }

    private fun steps(detail: String?, console: String): String {
        val d = (detail ?: "").lowercase()
        if (console == "phone") return listOf(
            "«شروع ترجمه» را بزنید و در پنجرهٔ اندروید «کل صفحه» را انتخاب کنید (نه «یک برنامه»).",
            "اگر زیرنویس روی بازی نمی‌آید: «بازی» › «منبع» › «این گوشی» › «اجازهٔ نمایش روی بازی» را بزنید و گیمفا را روشن کنید.",
            "گوشی را افقی نگه دارید و زیرنویس انگلیسی بازی را روشن کنید.",
            "بازی درست انتخاب شده باشد («بازی شما»).",
            "برنامه‌ای که جلوی عکس گرفتن از صفحه را می‌گیرد (صفحهٔ سیاه) قابل خواندن نیست.",
        ).let { numbered(it) }
        if (console == "xbox") return listOf(
            "ایکس‌باکس روشن یا در حالت Sleep باشد و در آن Settings › Devices & connections › Remote features روشن باشد.",
            "در گوشی با همان حساب مایکروسافتی وارد شده باشید که روی ایکس‌باکس است.",
            "ریموت ایکس‌باکس از سرورهای مایکروسافت وصل می‌شود؛ گوشی و ایکس‌باکس هر دو اینترنت داشته باشند.",
            "اگر از ایران وصل نشد، همان DNS یا VPN که برای بازی آنلاین ایکس‌باکس استفاده می‌کنید را روی مودم روشن کنید.",
            "برنامهٔ Xbox یا Remote Play دیگری روی گوشی‌ها و کامپیوترها باز نباشد.",
            "ایکس‌باکس را یک بار کامل ری‌استارت کنید و دوباره «شروع ترجمه» را بزنید.",
        ).let { numbered(it) }
        val first = when {
            "80108b12" in d -> listOf("Remote Play برای حسابی که با آن Pair Device زده‌اید روشن نیست. در PS5: Settings › System › Remote Play › Enable Remote Play را روشن کنید و کلید کنار «حساب دوم» (همان حسابی که آیدی‌اش را در برنامه نوشته‌اید) را هم روشن کنید. هر حساب روی PS5 کلید جدای خودش را دارد.")
            // (owner 2026-12-04, support #189 #192 #202 #208 #211 #214: «دسته قطع میشه», "Server shutting down")
            "shutting down" in d -> listOf(
                "برنامه باید با «حساب دوم» به PS5 وصل باشد، نه حسابی که با آن بازی می‌کنید؛ وگرنه PS5 کنترل بازی را از دستهٔ شما می‌گیرد و دسته خاموش می‌شود. در «منبع» «قطع اتصال» را بزنید، در PS5 با «حساب دوم» وارد شوید، Settings › System › Remote Play › Pair Device را بزنید و کد تازه را بنویسید؛ بعد دوباره با حساب خودتان وارد بازی شوید.",
                "اول دستهٔ PS5 را روشن کنید و وارد بازی شوید، بعد «شروع ترجمه» را بزنید. روشن کردن دسته بعد از وصل شدن برنامه، ریموت پلی را قطع می‌کند.",
            )
            "in use" in d || "80108b10" in d || "already" in d -> listOf("ریموت پلی PS5 دست برنامهٔ دیگری است. برنامهٔ PS Remote Play سونی (روی گوشی، تبلت یا کامپیوتر)، PlayStation Portal یا گوشی دیگری که Gamefa رویش باز است را کامل ببندید.")
            // 0.6.14 (support #1244 #1245 #1280): a refusal chiaki has no name for
            "80108b13" in d -> listOf(
                "PS5 را کامل خاموش کنید (نه حالت استراحت)، ۳۰ ثانیه از برق بکشید و دوباره روشن کنید.",
                "در PS5 با «حساب دوم» وارد شوید و Settings › System › Remote Play › Enable Remote Play را روشن کنید.",
                "در برنامه «منبع» › «قطع اتصال» را بزنید و با همان حساب دوم دوباره Pair Device را انجام دهید.",
            )
            // 0.6.14 (support #1271): the PS5 closed its control connection while it still held an earlier Remote Play
            "ctrl" in d -> listOf("PS5 هنوز اتصال قبلی را نبسته است. یک دقیقه صبر کنید و دوباره «شروع ترجمه» را بزنید؛ اگر باز آمد، PS5 را کامل ری‌استارت کنید (Power › Restart PS5).")
            "80108b15" in d -> listOf("ریموت پلی روی PS5 خطا داده است. PS5 را کامل ری‌استارت کنید (Power › Restart PS5، نه حالت استراحت).")
            "connect failed" in d && "refused" !in d -> listOf(
                "PS5 روشن باشد و گوشی و PS5 هر دو به همان مودم وصل باشند (نه یکی به «شبکهٔ مهمان» یا تقویت‌کننده با اسم دیگر).",
                "VPN و پروکسی گوشی را خاموش کنید.",
                "در PS5: Settings › System › Power Saving › Features Available in Rest Mode › «Stay Connected to the Internet» و «Enable Turning on PS5 from Network» را روشن کنید.",
                "مودم را یک بار خاموش و روشن کنید؛ بعد «شروع ترجمه» را بزنید. برنامه خودش آدرس تازهٔ PS5 را پیدا می‌کند.",
            )
            "80108b02" in d || "80108b09" in d -> listOf(
                "PS5 این گوشی را با این حساب نمی‌شناسد. در «راه‌اندازی» › «منبع» «قطع اتصال» را بزنید.",
                "در PS5 با «حساب دوم» (همان آیدی‌ای که در برنامه نوشته‌اید) وارد شوید، Settings › System › Remote Play › Pair Device را بزنید و کد ۸ رقمی تازه را در برنامه بنویسید.",
            )
            "version" in d || "80108b11" in d -> listOf("نرم‌افزار PS5 را به‌روز کنید: Settings › System › System Software › System Software Update.")
            "regist" in d || "psn" in d -> listOf(
                "PS5 این گوشی را نمی‌شناسد. در «راه‌اندازی» › «منبع» «قطع اتصال» را بزنید.",
                "در PS5 با «حساب دوم» وارد شوید و Settings › System › Remote Play › Pair Device را بزنید و کد ۸ رقمی تازه را در برنامه بنویسید.",
            )
            "pin" in d || "passcode" in d -> listOf("PS5 رمز ورود حساب را خواست؛ همان رمز ۴ رقمی حسابی که روی PS5 است را بزنید.")
            "timeout" in d || "unreachable" in d || "host is down" in d || "network" in d || "connect" in d || "socket" in d -> listOf(
                "PS5 روشن (یا در حالت استراحت) باشد و گوشی و PS5 هر دو به همان مودم وصل باشند.",
                "VPN و پروکسی گوشی خاموش باشد.",
                "اگر مودم را عوض یا ری‌استارت کرده‌اید، در «منبع» دوباره PS5 را پیدا کنید.",
            )
            else -> emptyList()
        }
        val common = listOf(
            "هر ریموت پلی دیگر را ببندید: برنامهٔ PS Remote Play سونی (روی گوشی، تبلت یا کامپیوتر)، PlayStation Portal یا گوشی دیگری که Gamefa رویش باز است. PS5 در یک زمان فقط یک ریموت پلی قبول می‌کند.",
            "PS5 را کامل ری‌استارت کنید (Power › Restart PS5، نه حالت استراحت) و یک دقیقه صبر کنید.",
            "در PS5: Settings › System › Remote Play › «Enable Remote Play» روشن باشد، و کلید کنار «حساب دوم» (همان حسابی که آیدی‌اش در برنامه است) هم روشن باشد.",
            "گوشی و PS5 روی یک مودم باشند و VPN گوشی خاموش باشد.",
            "اگر باز وصل نشد، دوباره وصل کنید: «راه‌اندازی» › «منبع» › «قطع اتصال»؛ بعد در PS5 با «حساب دوم» وارد شوید، Settings › System › Remote Play › Pair Device را بزنید و کد ۸ رقمی تازه را در برنامه بنویسید.",
        )
        return numbered(first + common.filter { c -> first.none { it.take(25) == c.take(25) } }) +
            "\n\nبعد از هر مرحله یک بار «شروع ترجمه» را بزنید. اگر هیچ‌کدام درست نشد، «هنوز درست نشد» را بزنید و برای پشتیبانی بنویسید چه شد."
    }

    private fun numbered(l: List<String>): String {
        val fa = "۰۱۲۳۴۵۶۷۸۹"
        return l.mapIndexed { i, t -> (i + 1).toString().map { fa[it - '0'] }.joinToString("") + ") " + t }.joinToString("\n\n")
    }

    /** A Remote Play failure (chiaki's words) in plain Persian, with what to do. */
    fun explain(detail: String?): String = Remote.say(Ps5.say(plain(detail)))

    private fun plain(detail: String?): String {
        // the app's own message, already in Persian (not linked to a PS5...)
        if (detail != null && detail.any { it in '\u0600'..'\u06FF' }) return detail
        val d = (detail ?: "").lowercase()
        return when {
            d.isEmpty() -> "اتصال قطع شد. دوباره «شروع ترجمه» را بزنید."
            // 0.6.91: this phone's own screen
            app.vitranslator.phone.run.TranslateService.SCREEN_ENDED in d -> "اندروید دیدن صفحهٔ گوشی را تمام کرد (با «توقف» در اعلان‌ها، قفل شدن گوشی، یا برنامهٔ دیگری که صفحه را ضبط می‌کند). دوباره «شروع ترجمه» را بزنید."
            app.vitranslator.phone.run.TranslateService.SCREEN_REFUSED in d -> "اندروید اجازهٔ دیدن صفحهٔ گوشی را نداد. دوباره «شروع ترجمه» را بزنید و در پنجرهٔ اندروید «کل صفحه» و بعد «شروع» را انتخاب کنید."
            // 0.4.87 (F030/F032 and 7 more reports: "Unknown Session Request Error", the PS5's code 0x80108b12)
            "80108b12" in d -> "PS5 اتصال را رد کرد: " + "Remote Play برای حسابی که با آن Pair Device زده‌اید روشن نیست. در PS5: Settings › System › Remote Play › Enable Remote Play را روشن کنید و کلید کنار «حساب دوم» (همان حسابی که آیدی‌اش را در برنامه نوشته‌اید) را هم روشن کنید. هر حساب روی PS5 کلید جدای خودش را دارد."
            "80108b10" in d ->
                "ریموت پلی PS5 دست برنامهٔ دیگری است (برنامهٔ PS Remote Play سونی یا یک گوشی دیگر). آن را ببندید و دوباره «شروع ترجمه» را بزنید."
            "in use" in d || "already" in d ->
                "ریموت پلی PS5 دست برنامهٔ دیگری است (برنامهٔ PS Remote Play سونی یا یک گوشی دیگر). آن را ببندید و دوباره «شروع ترجمه» را بزنید."
            "address already in use" in d || "os error 98" in d ->
                "یک برنامهٔ دیگر روی گوشی همان درگاه را گرفته است (معمولاً یک برنامهٔ ترجمهٔ دیگر). آن را از گوشی حذف کنید، Gamefa را کامل ببندید و دوباره باز کنید."
            "80108b02" in d || "80108b09" in d -> "PS5 این گوشی را با این حساب نمی‌شناسد. در «منبع» «قطع اتصال» را بزنید، در PS5 با «حساب دوم» (همان آیدی‌ای که در برنامه نوشته‌اید) وارد شوید و Pair Device را دوباره انجام دهید."
            "80108b13" in d -> "PS5 این اتصال را رد کرد (کد 0x80108b13). PS5 را کامل خاموش کنید (نه حالت استراحت)، ۳۰ ثانیه از برق بکشید و دوباره روشن کنید."
            "ctrl" in d -> "PS5 هنوز اتصال قبلی را نبسته است. یک دقیقه صبر کنید و دوباره «شروع ترجمه» را بزنید؛ اگر باز آمد، PS5 را کامل ری‌استارت کنید."
            "heartbeat" in d -> "ارتباط وای‌فای بین گوشی و PS5 چند ثانیه قطع شد. گوشی را روی وای‌فای ۵ گیگاهرتز و نزدیک مودم بگذارید، اگر می‌شود PS5 را با کابل به مودم وصل کنید و دوباره «شروع ترجمه» را بزنید."
            "80108b15" in d -> "ریموت پلی روی PS5 خطا داد. PS5 را یک بار کامل ری‌استارت کنید (Power › Restart PS5) و دوباره امتحان کنید."
            "80108b11" in d -> "نرم‌افزار PS5 با برنامه نمی‌خواند. PS5 را به‌روز کنید (Settings › System › System Software)."
            "connect failed" in d && "refused" !in d -> "PS5 جواب نداد؛ برنامه روی شبکه هم دنبالش گشت و پیدایش نکرد. PS5 روشن باشد، گوشی و PS5 به یک مودم (نه شبکهٔ مهمان) وصل باشند و VPN گوشی خاموش باشد؛ بعد دوباره «شروع ترجمه» را بزنید."
            "version" in d -> "نرم‌افزار PS5 با برنامه نمی‌خواند. PS5 را به‌روز کنید (Settings › System › System Software)."
            "crash" in d -> "ریموت پلی روی PS5 خطا داد. PS5 را یک بار خاموش و روشن کنید و دوباره امتحان کنید."
            "regist" in d || "psn" in d -> "PS5 این گوشی را نشناخت. در بخش «منبع» «قطع اتصال» را بزنید و دوباره Pair Device را انجام دهید."
            "pin" in d || "passcode" in d -> "PS5 رمز ورود حساب را خواست؛ همان رمز ۴ رقمی حساب روی PS5 را بزنید."
            "refused" in d ->
                "PS5 اتصال را قبول نکرد. مطمئن شوید Remote Play در PS5 روشن است (Settings › System › Remote Play). اگر PS5 را تازه روشن کرده‌اید یک دقیقه صبر کنید."
            "shutting down" in d -> "PS5 با «شروع ترجمه» دستهٔ شما را خاموش کرد و اتصال را بست. یعنی برنامه با همان حسابی وصل شده که با آن بازی می‌کنید (یا دسته بعد از وصل شدن روشن شد). در «منبع» «قطع اتصال» را بزنید، در PS5 با «حساب دوم» (نه حساب بازی) وارد شوید و Pair Device را دوباره بزنید. بعد اول دسته را روشن کنید و وارد بازی شوید، بعد «شروع ترجمه»."
            "remote disconnected" in d || "shutdown" in d || "disconnect" in d ->
                "PS5 اتصال را قطع کرد (خاموش شد، به حالت استراحت رفت یا کس دیگری با ریموت پلی وصل شد). دوباره «شروع ترجمه» را بزنید."
            "timeout" in d || "unreachable" in d || "host is down" in d || "network" in d || "connect" in d || "socket" in d ->
                "به PS5 نرسیدیم. PS5 روشن (یا در حالت استراحت) باشد، گوشی و PS5 به یک مودم وصل باشند و VPN خاموش باشد. اگر مودم را عوض یا ری‌استارت کرده‌اید، در «منبع» دوباره PS5 را پیدا کنید."
            // (0.4.70, owner 2026-11-24: "the Persian and the English are mixed up; the parenthesis on a line of its own"):
            // the PS5's English words alone on the middle line (RLM: the line stays right-aligned, the brackets right)
            else -> "خطا در اتصال به PS5:\n\u200F($detail)\nPS5 شروع ریموت پلی را قبول نکرد. دکمهٔ «راهنمای رفع خطا» را بزنید."
        }
    }
}
