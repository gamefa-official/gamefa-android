package app.vitranslator.phone.tv

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.vitranslator.phone.ui.About
import app.vitranslator.phone.ui.Kit
import app.vitranslator.phone.ui.SettingsFile
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

/** F318: «پشتیبان تنظیمات» in «درباره», drawn, and what its two choices ask the phone for */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "fa-w400dp-h1100dp-xhdpi")
class SettingsFileLookTest {
    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)

    @Test
    fun theTwoChoices() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val about = About(a, Kit(a, true))
        about.draw()
        a.setContentView(about.moreCol)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val d = a.window.decorView
        val b = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888)
        d.draw(Canvas(b))
        File("build/tv-screens").mkdirs()
        File("build/tv-screens/settings-file.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        val row = all(about.moreCol).filterIsInstance<TextView>().single { it.text.startsWith("پشتیبان تنظیمات") }
        fun pick(i: Int): Intent {
            row.performClick()
            val box = shadowOf(ShadowAlertDialog.getLatestAlertDialog() as AlertDialog)
            box.clickOnItem(i)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            return shadowOf(a).nextStartedActivityForResult.also { assertEquals(if (i == 0) SettingsFile.SAVE else SettingsFile.OPEN, it.requestCode) }.intent
        }
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, pick(0).action)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, pick(1).action)
    }
}
