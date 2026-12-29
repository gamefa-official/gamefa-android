package app.vitranslator.phone.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** PayPal (owner 2026-12-29): a button that opens the support's Telegram, no copy button; a number is never opened */
class PayTelegramTest {
    @Test
    fun onlyATelegramIdIsOpened() {
        fun t(s: String) = SubShop.PayNumber("x", s, s, "").opens
        assertEquals("https://t.me/gamefa_test", t("https://t.me/gamefa_test"))
        for (s in listOf("6037991234567893", "IR580540", "با پشتیبانی تماس بگیرید", "https://t.me.example.com/abcd", "https://example.com/t.me/abcd", "")) assertEquals(null, t(s))
    }
}
