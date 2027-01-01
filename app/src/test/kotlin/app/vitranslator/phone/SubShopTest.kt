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
        // (gtr 0.84.0: with its number, last)
        assertEquals("شمارهٔ اشتراک" to "219872", SubShop.mine(j.put("number", 219872), now) { it.toString() }.last())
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

    /** 0.6.45: the places to pay to with the owner's titles, every number with its own copy; a server before it: the cards */
    @Test
    fun placesToPayTo() {
        val p = SubShop.pay(org.json.JSONObject("""{"cards":[{"number":"1"}],"pay":{"how":"مبلغ را واریز کنید:","ask":"لطفاً","ways":[{"id":"number","name":"کارت‌به‌کارت","note":""},{"id":"sheba","name":"شبا","note":"۲۴"}],
            "places":[{"title":"واریز سریع","who":"بانک ملی · به نام الف","logo":"data:image/png;base64,AA==","numbers":[{"kind":"number","label":"شمارهٔ کارت","number":"6037991234567893","show":"6037 9912 3456 7893","note":""},
            {"kind":"sheba","label":"شمارهٔ شبا","number":"IR580540105180021273113007","show":"IR58 0540","note":"پایا"}]},{"title":"خالی","numbers":[]}]}}"""))
        assertEquals(listOf("واریز سریع"), p.places.map { it.title })
        assertEquals(listOf("6037991234567893", "IR580540105180021273113007"), p.places[0].numbers.map { it.number })
        assertEquals(listOf("number", "sheba"), p.ways.map { it.id })
        val old = SubShop.pay(org.json.JSONObject("""{"cards":[{"number":"6037991234567893","bank":"ملی","owner":"الف"}]}"""))
        assertEquals(listOf("بانک ملی", "6037 9912 3456 7893"), listOf(old.places[0].title, old.places[0].numbers[0].show))
        assertEquals(0, old.ways.size)
        assertEquals(0, SubShop.pay(org.json.JSONObject("""{"cards":[],"card":null,"pay":null}""")).places.size)
    }

    /** F219: a member read «log in first» beside their plan: the login had ended, another phone had taken its place */
    @Test
    fun aLoginThatEndedSaysWhy() {
        fun j(s: String) = org.json.JSONObject(s)
        assertEquals("روی یک موبایل دیگر", app.vitranslator.phone.run.Sub.goneOf(403, j("""{"error":"e","gone":{"kind":"phone","moved":true,"text":"روی یک موبایل دیگر"}}""")))
        // a server from before gtr 0.74.0
        assertEquals(true, app.vitranslator.phone.run.Sub.goneOf(403, j("""{"ok":false}"""))!!.contains("دوباره"))
        // the CDN's or the network's own page, and every other answer: no word on the login
        assertEquals(null, app.vitranslator.phone.run.Sub.goneOf(403, null))
        assertEquals(null, app.vitranslator.phone.run.Sub.goneOf(402, j("""{"error":"e"}""")))
        assertEquals(null, app.vitranslator.phone.run.Sub.goneOf(200, j("""{"ok":true}""")))
        assertEquals(null, app.vitranslator.phone.run.Sub.goneOf(0, null))
    }

    /** the phone's app is a mobile to the site and the server; the TV's own (src/testTv) a TV */
    @Test
    fun whatTheAppCallsItself() {
        val tv = BuildConfig.TV_APP
        assertEquals(if (tv) "tv" else "android", app.vitranslator.phone.ui.Gamefa.PLATFORM)
        assertEquals("GamefaApp/" + BuildConfig.VERSION_NAME + (if (tv) " TV" else ""), app.vitranslator.phone.ui.Gamefa.AGENT)
    }

    /** PayPal (owner 2026-12-27: "5 dollars, for a year only"): its own money and plan, its kind not asked; the banks as they were */
    @Test
    fun payPalIsForItsOwnPlanAndAsksNoKind() {
        val p = SubShop.pay(org.json.JSONObject("""{"pay":{"how":"a","ask":"","ways":[{"id":"number","name":"x"},{"id":"sheba","name":"y"},{"id":"paypal","name":"PayPal"}],
            "places":[{"title":"ملی","who":"w","plan":"","way":"","amount":"","numbers":[{"label":"l","number":"1","show":"1"}]},
            {"title":"PayPal","who":"w","plan":"m12","way":"paypal","amount":"۵ دلار","numbers":[{"label":"پرداخت با PayPal","number":"با پشتیبانی تماس بگیرید","show":"با پشتیبانی تماس بگیرید","copy":false}]}]}}"""))
        assertEquals(listOf("number", "sheba"), p.waysAt(0).map { it.id })
        assertEquals(0, p.waysAt(1).size)
        assertEquals(listOf(0, 1, 0), listOf(p.placeFor("m1", 1), p.placeFor("m12", 1), p.placeFor("m1", 0)))
        assertEquals("۵ دلار", p.places[1].amount)
        // (owner 2026-12-28: no e-mail, "contact the support": words, nothing to copy; a bank's number is copied as before)
        assertEquals(listOf(true, false), p.places.map { it.numbers[0].copy })
        assertEquals("۵ دلار", SubShop.amount(org.json.JSONObject("""{"price":0,"amount":"۵ دلار"}""")))
        assertEquals("۱۵۰٬۰۰۰ تومان", SubShop.amount(org.json.JSONObject("""{"price":150000}""")))
        val on: (Long) -> String = { "d" }
        assertEquals("۵ دلار", SubShop.mine(org.json.JSONObject("""{"until":9,"mine":{"plan":"p","price":0,"amount":"۵ دلار"}}"""), 1L, on).first { it.first == "مبلغ" }.second)
        assertEquals(0, SubShop.mine(org.json.JSONObject("""{"until":9,"mine":{"plan":"p","price":0,"amount":""}}"""), 1L, on).count { it.first == "مبلغ" })
    }
}
