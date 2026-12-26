package app.vitranslator.phone.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** F247: the server's reasons are written for Windows, where «محلی» can be chosen; the phone's app has no such choice. */
class SnapsTest {
    @Test
    fun `the reason stays, the advice for Windows goes`() {
        for ((a, b) in listOf(
            "ترجمهٔ عکس برای هر نفر ۲ عکس در هر ۲۴ ساعت است؛ عکس بعدی از ساعت ۱۲:۳۰ (به وقت تهران). تا آن موقع «محلی» را انتخاب کنید." to
                "ترجمهٔ عکس برای هر نفر ۲ عکس در هر ۲۴ ساعت است؛ عکس بعدی از ساعت ۱۲:۳۰ (به وقت تهران).",
            "ترجمهٔ عکس امروز به سقف رسیده؛ فعلاً «محلی» را انتخاب کنید." to "ترجمهٔ عکس امروز به سقف رسیده.",
            "بودجهٔ هوش مصنوعی گیمفا موقتاً تمام شده؛ «محلی» را انتخاب کنید." to "بودجهٔ هوش مصنوعی گیمفا موقتاً تمام شده.",
            "سرور گیمفا جواب نداد؛ اینترنت را بررسی کنید یا «محلی» را انتخاب کنید." to "سرور گیمفا جواب نداد؛ اینترنت را بررسی کنید.",
            "اشتراک ترجمه فعال نیست." to "اشتراک ترجمه فعال نیست.",
        )) assertEquals(b, Snaps.said(a))
    }
}
