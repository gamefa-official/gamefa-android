package app.vitranslator.phone.ui

import app.vitranslator.phone.run.Live

/**
 * F268 (support #1767 "for minutes it only says it is connecting"): while the Xbox shows its Home the stream is not on, on purpose
 * (a game that starts with Remote Play connected loses its HDR and its sound): it begins by itself once a game is in front. The
 * app went on saying "connecting". What is said now, in one place.
 */
internal object XboxSay {
    /** is it only the game that is waited for? */
    fun waits(state: Live.State, xbox: Boolean, home: Boolean) = xbox && home && (state == Live.State.CONNECTING || state == Live.State.READING)
    fun waits(xbox: Boolean) = waits(Live.state, xbox, Live.xboxHome)

    const val SHORT = "منتظر بازی"
    const val TITLE = "بازی را روی ایکس‌باکس باز کنید"
    const val WHY = "ایکس‌باکس الان روی صفحهٔ خانه (Home) است. بازی را که باز کنید، چند ثانیه بعد ترجمه خودش شروع می‌شود؛ لازم نیست کاری بکنید."
    const val CONNECTING = "در حال وصل شدن به ایکس‌باکس…"
    const val CHECK = "ایکس‌باکس روشن یا در حالت Sleep باشد و Remote features روشن باشد. ممکن است تا یک دقیقه طول بکشد."
}
