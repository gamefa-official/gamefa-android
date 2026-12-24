package app.vitranslator.phone.run

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import java.io.File
import kotlin.math.max

/**
 * The TV app (the same as Gamefa TV's): one voice of the dub, decoded by the app itself and given to Android as plain sound
 * (F225, support #1562: "with the dub from the TV's speakers the picture goes"). MediaPlayer is the TV maker's own player on many TVs, and it takes the TV's picture
 * path with it, the HDMI input's too; Android's own software decoder and an AudioTrack never touch the picture.
 * [over]: it has ended, or could not be decoded and nothing was heard (called once, on the voice's thread; not after stop()).
 */
class PcmVoice(private val file: File, speed: Float, private val over: (heard: Boolean) -> Unit) {
    /** how fast it is said: may be changed while it speaks (the pitch stays) */
    @Volatile var speed = speed
    private var applied = 1f
    @Volatile private var dead = false
    @Volatile private var durationMs = 0L
    @Volatile private var playedMs = 0L
    private var by = ""

    fun start() = apply { Thread({ run() }, "tv-voice-play").start() }

    fun stop() { dead = true }

    private fun run() {
        var heard = false
        try {
            heard = play()
        } catch (e: Exception) {
            Log.w("Dub", "pcm", e)
        }
        Log.i("Dub", "pcm: $playedMs of $durationMs ms, speed $speed, $by" + if (dead) ", stopped" else "")
        // (some of it heard, then a fault: it is not said again from its beginning)
        if (!dead) over(heard || playedMs > 0L)
    }

    /** true when sound was given to the speakers */
    private fun play(): Boolean {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        var track: AudioTrack? = null
        try {
            ex.setDataSource(file.path)
            val i = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: return false
            ex.selectTrack(i)
            val f = ex.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME)!!
            if (f.containsKey(MediaFormat.KEY_DURATION)) durationMs = f.getLong(MediaFormat.KEY_DURATION) / 1000
            val c = (software(mime)?.let { MediaCodec.createByCodecName(it) } ?: MediaCodec.createDecoderByType(mime)).also { codec = it }
            by = c.name
            c.configure(f, null, null, 0)
            c.start()
            val info = MediaCodec.BufferInfo()
            var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var frames = 0L
            var room = 0
            var fed = false
            val until = SystemClock.elapsedRealtime() + MAX_MS
            fun give(t: AudioTrack, b: ByteArray, n: Int) {
                var at = 0
                while (at < n && !dead) {
                    pace(t)
                    val w = t.write(b, at, minOf(n - at, 4096))
                    if (w <= 0) return
                    at += w
                    playedMs = heard(t) * 1000L / rate
                }
            }
            while (!dead && SystemClock.elapsedRealtime() < until) {
                if (!fed) {
                    val k = c.dequeueInputBuffer(5000)
                    if (k >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(k)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(k, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            c.queueInputBuffer(k, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && track == null) {
                    rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (o >= 0) {
                    if (info.size > 0) {
                        val t = track ?: speaker(rate, channels).let { (made, bytes) -> room = bytes; track = made; made }
                        val b = ByteArray(info.size)
                        c.getOutputBuffer(o)!!.apply { position(info.offset); get(b) }
                        give(t, b, b.size)
                        frames += b.size / (2 * channels)
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            val t = track ?: return false
            // (a short voice does not fill the track, which then never begins: silence after it; then its last word is waited for)
            give(t, ByteArray(room), room)
            // (the decoder's own padding may make it a little longer than the file says)
            while (!dead && heard(t) < frames && SystemClock.elapsedRealtime() < until) {
                playedMs = heard(t) * 1000L / rate
                Thread.sleep(20)
            }
            return true
        } finally {
            try { track?.pause(); track?.flush() } catch (e: IllegalStateException) { }
            track?.release()
            try { codec?.stop() } catch (e: IllegalStateException) { }
            codec?.release()
            ex.release()
        }
    }

    /** the speakers, already playing what will be written, and how many bytes the track holds */
    private fun speaker(rate: Int, channels: Int): Pair<AudioTrack, Int> {
        val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        // (a third of a second: a slow TV's decoder may fall behind for a moment)
        val room = max(AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT) * 2, rate / 3 * 2 * channels)
        val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val what = AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
        val t = AudioTrack(how, what, room, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE)
        pace(t)
        t.play()
        return t to room
    }

    private fun pace(t: AudioTrack) {
        val s = speed
        if (s == applied) return
        applied = s
        try {
            t.playbackParams = t.playbackParams.setSpeed(s).setPitch(1f)
        } catch (e: RuntimeException) {
            // (a TV that cannot: at its own speed)
        }
    }

    /** the frames heard so far (Android counts them in an Int without a sign) */
    private fun heard(t: AudioTrack): Long = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL

    /** Android's own decoder of this sound, not the TV maker's; null: none found, the system's choice */
    private fun software(mime: String): String? = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { i ->
        !i.isEncoder && (i.name.startsWith("OMX.google.") || i.name.startsWith("c2.android.")) && i.supportedTypes.any { it.equals(mime, true) }
    }?.name

    private companion object {
        const val MAX_MS = 60_000L
    }
}
