package app.vitranslator.phone.run

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The last pictures of the game, as the phone's encoder gave them: the oldest go as new ones come ([Clip]). */
class ClipRing(private val keepUs: Long) {
    class Pic(val bytes: ByteArray, val us: Long, val key: Boolean)

    private val pics = ArrayDeque<Pic>()

    @Synchronized
    fun add(p: Pic) {
        // (a picture older than the last: a new stream's clock; what was there is of no use with it)
        if (pics.isNotEmpty() && p.us <= pics.last().us) pics.clear()
        pics.addLast(p)
        while (pics.size > 1 && p.us - pics.first().us > keepUs) pics.removeFirst()
    }

    /** The last [us] of it, beginning with a whole picture (a key one), or as much as there is. */
    @Synchronized
    fun last(us: Long): List<Pic> {
        val end = pics.lastOrNull()?.us ?: return emptyList()
        val all = pics.toList()
        val from = all.indexOfLast { it.key && end - it.us >= us }.takeIf { it >= 0 } ?: all.indexOfFirst { it.key }
        return if (from < 0) emptyList() else all.subList(from, all.size)
    }

    @Synchronized
    fun clear() = pics.clear()

    @Synchronized
    fun size() = pics.size
}

/** The clip's sound: the game's, with the Persian dub over it where it was said. */
object ClipSound {
    /**
     * [voice] (one channel at [rate]) laid over [game] ([channels] at [gameRate]) from its frame [at] on, said [speed] times as
     * fast at its own pitch; the game's sound a little lower under it.
     */
    fun lay(game: ShortArray, channels: Int, gameRate: Int, voice: ShortArray, rate: Int, at: Int, speed: Float) {
        val said = faster(voice, rate, speed)
        val n = (said.size.toLong() * gameRate / rate).toInt()
        for (i in 0 until n) {
            val f = at + i
            if (f < 0) continue
            if ((f + 1) * channels > game.size) return
            val x = i.toDouble() * rate / gameRate
            val a = x.toInt()
            val v = said[a] + (said[min(a + 1, said.size - 1)] - said[a]) * (x - a)
            for (c in 0 until channels) {
                val k = f * channels + c
                game[k] = (game[k] * 0.6 + v).roundToInt().coerceIn(-32768, 32767).toShort()
            }
        }
    }

    /** The same voice in less time with its pitch kept: pieces of 30 ms, each where it goes on best from the one before. */
    fun faster(s: ShortArray, rate: Int, speed: Float): ShortArray {
        if (abs(speed - 1f) < 0.02f || s.size < rate / 10) return s
        val half = rate * 15 / 1000
        val seek = rate * 8 / 1000
        val out = FloatArray((s.size / speed).toInt() + 2 * half)
        var to = 0
        var from = 0
        while (to + 2 * half < out.size) {
            val want = (to * speed).toInt()
            var best = want
            if (to > 0) {
                // (what would have come next after the last piece, looked for near where this one should begin)
                val next = from + half
                var least = Long.MAX_VALUE
                for (d in max(-seek, -want)..seek step 2) {
                    if (want + d + half >= s.size || next + half >= s.size) break
                    var diff = 0L
                    for (i in 0 until half step 4) diff += abs(s[want + d + i] - s[next + i])
                    if (diff < least) {
                        least = diff
                        best = want + d
                    }
                }
            }
            if (best + 2 * half >= s.size) break
            for (i in 0 until 2 * half) {
                val w = if (i < half) (if (to == 0) 1f else i / half.toFloat()) else (2 * half - i) / half.toFloat()
                out[to + i] += s[best + i] * w
            }
            from = best
            to += half
        }
        return ShortArray(min(to + half, out.size)) { out[it].roundToInt().coerceIn(-32768, 32767).toShort() }
    }
}
