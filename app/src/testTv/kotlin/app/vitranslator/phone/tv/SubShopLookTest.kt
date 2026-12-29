package app.vitranslator.phone.tv

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.SubShop
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** F240: with three banks the third was a line one pixel high; every place to pay to is seen, however many there are (build/tv-screens). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class SubShopLookTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)

    @Test
    fun everyPlaceIsSeen() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val k = Kit(a, true)
        val names = listOf("تجارت", "صادرات", "سامان", "PayPal", "ملت", "رسالت")
        val state = SubShop::class.java.getDeclaredField("state").apply { isAccessible = true }
        for (n in 2..6) {
            val places = JSONArray(names.take(n).map { JSONObject("""{"title":"$it","who":"بانک $it","numbers":[{"kind":"number","label":"شمارهٔ کارت","number":"1","show":"1"}]}""") })
            val plans = JSONArray("""[{"id":"m12","name":"۱۲ ماهه","days":365,"price":850000}]""")
            state.set(SubShop, JSONObject().put("ok", true).put("required", true).put("until", 0).put("plans", plans).put("cards", JSONArray()).put("pay", JSONObject().put("how", "واریز").put("ask", "").put("ways", JSONArray()).put("places", places)))
            val v = SubShop.view(a, k)
            v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            v.layout(0, 0, 720, v.measuredHeight)
            val b = Bitmap.createBitmap(720, v.height, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(k.bg); v.draw(this) }
            File("build/tv-screens").mkdirs()
            File("build/tv-screens/shop-$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val seen = all(v).filter { it.contentDescription?.toString() in names.take(n) && it is ViewGroup }
            assertEquals(names.take(n), seen.map { it.contentDescription.toString() })
            for (p in seen) assertTrue("$n: ${p.contentDescription} ${p.width}x${p.height}", p.height >= k.dp(50) && p.width in 300..352)
        }
        state.set(SubShop, null)
    }

    /** PayPal (owner 2026-12-29): nothing to copy; a TV has no Telegram, so its id is written there to read */
    @Test
    fun payPalIsTheSupportsId() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val k = Kit(a, true)
        val state = SubShop::class.java.getDeclaredField("state").apply { isAccessible = true }
        val place = JSONObject("""{"title":"PayPal","who":"PayPal (فقط اشتراک یک‌ساله) ۵ دلار","plan":"m12","way":"paypal","amount":"۵ دلار","numbers":[{"kind":"paypal","label":"با پشتیبانی تلگرام تماس بگیرید؛ آیدی","number":"https://t.me/gamefa_test","show":"t.me/gamefa_test","copy":true,"note":"۵ دلار برای اشتراک یک‌ساله."}]}""")
        state.set(SubShop, JSONObject().put("ok", true).put("required", true).put("until", 0).put("plans", JSONArray("""[{"id":"m12","name":"۱۲ ماهه","days":365,"price":850000}]""")).put("cards", JSONArray()).put("pay", JSONObject().put("how", "واریز").put("ask", "").put("ways", JSONArray()).put("places", JSONArray().put(place))))
        val v = SubShop.view(a, k)
        v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, 720, v.measuredHeight)
        val b = Bitmap.createBitmap(720, v.height, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(k.bg); v.draw(this) }
        File("build/tv-screens").mkdirs()
        File("build/tv-screens/shop-paypal.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        state.set(SubShop, null)
        val said = all(v).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        assertTrue("$said", "با پشتیبانی تلگرام تماس بگیرید" in said && "t.me/gamefa_test" in said)
        assertTrue(all(v).none { it.contentDescription?.startsWith("کپی") == true })
    }
}
