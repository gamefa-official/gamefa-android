package app.vitranslator.phone

import app.vitranslator.phone.ui.Remote
import org.junit.Assert.assertEquals
import org.junit.Test

/** The phone's sentences on the TV app: the phone becomes the TV, but a real phone stays one. */
class RemoteWordsTest {
    private fun same(s: String) = assertEquals(s, Remote.onTv(s))

    @Test
    fun the_phone_is_this_tv() {
        assertEquals("PS5 این تلویزیون را نشناخت. در «اتصال به PS5» «قطع اتصال» را بزنید", Remote.onTv("PS5 این گوشی را نشناخت. در بخش «منبع» «قطع اتصال» را بزنید"))
        assertEquals("PS5 روشن باشد و تلویزیون و PS5 به یک مودم وصل باشند", Remote.onTv("PS5 روشن باشد و گوشی و PS5 به یک مودم وصل باشند"))
    }

    @Test
    fun a_real_phone_stays_a_phone() {
        same("برنامهٔ PS Remote Play سونی (روی گوشی، تبلت یا کامپیوتر)، PlayStation Portal یا گوشی دیگری که Gamefa رویش باز است را کامل ببندید.")
        same("هات‌اسپات گوشی روشن باشد")
        same("Settings › System")
    }
}
