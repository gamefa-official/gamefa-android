package app.vitranslator.phone

import app.vitranslator.phone.run.Sub
import app.vitranslator.phone.ui.SubShop
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.6.30: a bank card's number however it is typed */
class SubShopTest {
    @Test
    fun cardDigits() {
        assertEquals("6219861012345676", SubShop.digits("۶۲۱۹ ۸۶۱۰-1234 ٥٦٧٦"))
        assertEquals("", SubShop.digits("کارت"))
    }

    /** 0.6.39: a running subscription shows its dates and nothing to pay */
    @Test
    fun runningSubscription() {
        val now = 1_800_000_000L
        val j = org.json.JSONObject("""{"until":${now + 180 * 86400},"cards":[],"mine":{"plan":"۶ ماهه","price":500000,"paid_at":${now - 7200},"start":$now}}""")
        assertEquals(
            listOf("مدت" to "۶ ماهه", "مبلغ" to "۵۰۰٬۰۰۰ تومان", "تاریخ واریز" to "${now - 7200}", "شروع اشتراک" to "$now", "پایان اشتراک" to "${now + 180 * 86400}", "باقی‌مانده" to "۱۸۰ روز"),
            SubShop.mine(j, now) { it.toString() },
        )
        // (given by the owner, with no payment)
        assertEquals(listOf("پایان اشتراک", "باقی‌مانده"), SubShop.mine(org.json.JSONObject("""{"until":${now + 60},"mine":{"plan":"","price":0,"paid_at":0,"start":0}}"""), now) { "" }.map { it.first })
    }

    /** 0.6.38: only the server's clear word stops the translation; its own end and a long silence too */
    @Test
    fun whoMayTranslate() {
        val now = 1_800_000_000L
        fun of(code: Int, s: String?) = Sub.of(code, s?.let { org.json.JSONObject(it) }, now)
        val bought = of(200, """{"ok":true,"required":true,"until":${now + 180 * 86400},"trial":0,"offline_days":14}""")!!
        assertEquals(true, bought.active(now) && bought.open && !bought.free)
        assertEquals(false, of(200, """{"ok":true,"required":true,"until":0}""")!!.active(now))
        assertEquals(false, of(200, """{"ok":true,"required":true,"until":0,"waiting":true}""")!!.active(now))
        assertEquals(true, of(200, """{"ok":true,"required":false,"until":0}""")!!.active(now))
        assertEquals(true, of(404, """{"ok":false}""")!!.active(now))
        for ((c, s) in listOf(0 to null, 502 to null, 404 to null, 403 to "{}", 503 to "{}")) assertEquals(null, of(c, s))
        // without the internet: some days; the clock put back does not help; it ends by itself
        assertEquals(true, bought.active(now + 13 * 86400))
        assertEquals(false, bought.active(now + 15 * 86400))
        assertEquals(false, bought.active(now - 3 * 86400))
        val hours = bought.copy(until = now + 3600, trial = now + 3600)
        assertEquals(true, hours.active(now + 3500))
        assertEquals(false, hours.active(now + 3700))
    }
}
