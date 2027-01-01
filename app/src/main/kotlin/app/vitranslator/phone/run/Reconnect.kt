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
        drops.addLast(now)
        while (now - drops.first() > DROPS_FOR_MS) drops.removeFirst()
        return true
    }

    /** the drops of the last quarter of an hour (F309) */
    private val drops = ArrayDeque<Long>()

    /** (Gamefa 0.6.11, support #420/#397: the Wi-Fi gone for longer than 10 s, three tries 3 s apart gave up)
     * the wait before the next try: longer each time, a minute in all. */
    fun delayMs(): Long = DELAYS_MS[(used - 1).coerceIn(0, DELAYS_MS.size - 1)]

    /** Started or stopped by the user: a fresh count. */
    fun reset() {
        used = 0
        streamingSince = null
        drops.clear()
    }

    /**
     * 0.6.84 (support #1906: on a Wi-Fi that loses packets one lost piece kept the picture standing, "missing frames from 56
     * to 71, 56 to 72, ..."): a stream that dropped once asks for a new whole picture as soon as a piece is lost. A stream
     * that has not dropped keeps what the player chose.
     *
     * 0.6.88 (F309, #1998, #2001, #2063, #2066, #2087: cut and connected again every minute or two, all of them on a 2.4 GHz Wi-Fi at
     * -56 to -75 dBm): the same heavy picture came back over the same weak Wi-Fi each time. From the second drop within a quarter of an
     * hour a lighter one is asked for, from the fourth a lighter one still; the words are read from it as well.
     */
    fun options(chosen: app.vitranslator.phone.read.StreamOptions): app.vitranslator.phone.read.StreamOptions {
        val c = if (used > 0) chosen.copy(fastRecovery = true) else chosen
        val most = mostKbps()
        if (most == 0) return c
        return c.copy(bitrateKbps = if (c.bitrateKbps in 1..most) c.bitrateKbps else most, xboxResolution = 720)
    }

    /** the heaviest picture for a Wi-Fi that dropped it that often (0: no limit) */
    fun mostKbps(): Int = when (drops.size) {
        0, 1 -> 0
        2, 3 -> 5_000
        else -> 3_000
    }

    companion object {
        /** reconnections in a row before giving up */
        const val TRIES = 6

        /** streaming this long counts as stable again (the count starts over) */
        const val STABLE_AFTER_MS = 60_000L

        const val DROPS_FOR_MS = 15 * 60_000L

        /** the wait before connecting again (the first; see [delayMs]) */
        const val DELAY_MS = 3_000L
        private val DELAYS_MS = longArrayOf(3_000L, 5_000L, 8_000L, 12_000L, 15_000L, 20_000L)
    }
}
