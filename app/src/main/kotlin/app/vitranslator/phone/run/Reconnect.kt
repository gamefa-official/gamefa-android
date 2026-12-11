package app.vitranslator.phone.run

/**
 * When the console's stream drops by itself (the home network lost the console for a moment, or
 * the picture stopped coming), the app connects again on its own instead of stopping: a few times in
 * a row at most, and the count starts over once the stream has run for a while. Stopped by the user,
 * refused by the console, or ended by it on purpose, the stream stays stopped. (The iPhone app's.)
 */
class Reconnect {
    var used = 0
        private set
    private var streamingSince: Long? = null

    /** The stream shows the game ([now]: SystemClock.elapsedRealtime). */
    fun streaming(now: Long) {
        streamingSince = now
    }

    /**
     * The stream ended: true when it should be connected again now ([dropped]: the connection was
     * lost rather than ended on purpose; [wasStreaming]: it had shown the game). A first start that
     * never showed the game isn't tried again (wrong console, PS5 off: the user sees why); a
     * reconnection that couldn't connect yet is, up to [TRIES].
     */
    fun shouldRetry(dropped: Boolean, wasStreaming: Boolean, now: Long): Boolean {
        streamingSince?.let { if (now - it >= STABLE_AFTER_MS) used = 0 }
        streamingSince = null
        if (!dropped || !(wasStreaming || used > 0) || used >= TRIES) return false
        used++
        return true
    }

    /** Started or stopped by the user: a fresh count. */
    fun reset() {
        used = 0
        streamingSince = null
    }

    companion object {
        /** reconnections in a row before giving up */
        const val TRIES = 3

        /** streaming this long counts as stable again (the count starts over) */
        const val STABLE_AFTER_MS = 60_000L

        /** the wait before connecting again */
        const val DELAY_MS = 3_000L
    }
}
