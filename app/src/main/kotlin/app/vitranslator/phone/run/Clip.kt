package app.vitranslator.phone.run

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.util.Log
import android.view.Surface
import app.vitranslator.phone.App
import app.vitranslator.phone.core.Line
import app.vitranslator.phone.ps.chiaki.Chiaki
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 0.6.78 (owner 2026-12-27): the last thirty seconds of the game kept as a film, with the Persian subtitle on the picture and the
 * dub over the game's sound. Off until it is turned on. The pictures shown are drawn once more into the phone's own video encoder
 * ([app.vitranslator.phone.ps.GlFrames]) and only the last half minute is held in memory (about 20 MB); nothing is written until
 * the player asks for it. Whatever goes wrong here turns this off, never the translation.
 */
object Clip {
    const val WIDTH = 1280
    const val HEIGHT = 720
    /** a picture at most this often (30 a second; the game sends up to 60) */
    const val EVERY_NS = 25_000_000L
    private const val SECONDS = 30
    private const val TAG = "Clip"

    /** where the pictures are drawn, while it runs */
    @Volatile
    var surface: Surface? = null
        private set

    /** the subtitle now, drawn on each picture; null: none */
    @Volatile
    var words: Bitmap? = null
        private set

    /** why it stopped by itself (for the player's screen and the support report) */
    @Volatile
    var fault: String? = null
        private set

    private class Voice(val key: String, val atNs: Long, val speed: Float)

    private val ring = ClipRing((SECONDS + 3) * 1_000_000L)
    private val voices = ArrayDeque<Voice>()
    private val saving = AtomicBoolean(false)
    private var codec: MediaCodec? = null
    @Volatile
    private var format: MediaFormat? = null
    @Volatile
    private var run: Any? = null

    /** (saving into the gallery without asking for the phone's files: Android 10 and later) */
    val possible get() = Build.VERSION.SDK_INT >= 29 && Chiaki.available

    fun on(ctx: Context) = possible && ctx.getSharedPreferences("gamefa", 0).getBoolean("clip30", false)

    fun set(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("gamefa", 0).edit().putBoolean("clip30", on).apply()
        fault = null
        if (!on) stop()
    }

    /** for the support report: on or off, what is held, and how the last film went */
    fun report(ctx: Context) = (if (on(ctx)) "on" else "off") + (if (run != null) ", runs, ${ring.size()} pictures" else "") +
        (if (last.isEmpty()) "" else ", last: $last") + (fault?.let { ", stopped: $it" } ?: "")

    @Volatile
    private var last = ""

    /** With the stream's start (again after a lost connection: it goes on). */
    @Synchronized
    fun start(ctx: Context) {
        if (!on(ctx) || run != null) return
        fault = null
        var c: MediaCodec? = null
        try {
            val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 5_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                // (the game's own decoder first)
                setInteger(MediaFormat.KEY_PRIORITY, 1)
            }
            c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val s = c.createInputSurface()
            c.start()
            codec = c
            Chiaki.clipSound(true)
            val mine = Any()
            run = mine
            surface = s
            val app = ctx.applicationContext
            Thread({ drain(app, c, s, mine) }, "clip").apply { isDaemon = true }.start()
        } catch (e: Exception) {
            Log.w(TAG, "start", e)
            try { c?.release() } catch (x: Exception) { }
            codec = null
            fail("این گوشی نمی‌تواند هم‌زمان با بازی فیلم بسازد.")
        }
    }

    @Synchronized
    fun stop() {
        if (run == null) return
        run = null
        surface = null
    }

    /** Something on the way of the pictures does not work: this ends, the game's picture goes on. */
    fun fail(why: String) {
        fault = why
        Log.w(TAG, "off: $why")
        stop()
    }

    /** a line of the dub begins now */
    fun said(key: String, speed: Float) {
        if (run == null) return
        synchronized(voices) {
            voices.addLast(Voice(key, System.nanoTime(), speed))
            while (voices.size > 40) voices.removeFirst()
        }
    }

    private fun drain(ctx: Context, c: MediaCodec, s: Surface, mine: Any) {
        val info = MediaCodec.BufferInfo()
        val pen = Pen(ctx)
        var line = 0L
        var until = 0L
        var looked = 0L
        try {
            while (run === mine) {
                val now = System.nanoTime()
                if (now - looked > 150_000_000L) {
                    looked = now
                    val l = App.core.lines(6).lastOrNull { it.dialogue && it.translated.isNotBlank() }
                    if (l != null && l.id != line) {
                        // (one that was there before the clip began is not said now)
                        val fresh = System.currentTimeMillis() - l.timeMs < 4000
                        line = l.id
                        until = if (fresh) now + holdNs(l) else 0L
                        words = if (fresh) pen.draw(l.translated) else null
                    } else if (until != 0L && now > until) {
                        until = 0L
                        words = null
                    }
                }
                val i = c.dequeueOutputBuffer(info, 50_000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = c.outputFormat
                if (i < 0) continue
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val b = ByteArray(info.size)
                    c.getOutputBuffer(i)!!.apply { position(info.offset); get(b) }
                    ring.add(ClipRing.Pic(b, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0))
                }
                c.releaseOutputBuffer(i, false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "encoder", e)
            if (run === mine) fail("ساختن فیلم روی این گوشی قطع شد.")
        } finally {
            // (the picture's thread lets go of the surface at its next picture, or has by now)
            Thread.sleep(150)
            try { c.stop() } catch (e: Exception) { }
            c.release()
            s.release()
            synchronized(this) {
                if (codec === c) {
                    codec = null
                    words = null
                    if (!saving.get()) forget()
                }
            }
        }
    }

    private fun forget() {
        ring.clear()
        synchronized(voices) { voices.clear() }
        Chiaki.clipSound(false)
    }

    /** a line stays as long as it takes to read */
    internal fun holdNs(l: Line) = (1800 + 75L * l.translated.length).coerceIn(2500, 8000) * 1_000_000L

    /** The film of the last half minute into the gallery; [done] (on a thread of its own) gets where it is, or null and why. */
    fun save(ctx: Context, done: (String?, String?) -> Unit) {
        val pics = ring.last(SECONDS * 1_000_000L)
        val f = format
        if (pics.size < 30 || f == null) {
            done(null, fault ?: "هنوز چیزی ضبط نشده؛ چند ثانیه بعد از شروع بازی دوباره بزنید.")
            return
        }
        if (!saving.compareAndSet(false, true)) return
        val sound = Chiaki.clipSoundNow()
        val said = synchronized(voices) { voices.toList() }
        val app = ctx.applicationContext
        Thread({
            val tmp = File(app.cacheDir, "clip.mp4")
            try {
                make(tmp, f, pics, sound, said)
                val size = tmp.length()
                val where = keep(app, tmp)
                last = "kept, ${size / 1024} KB, ${pics.size} pictures, " + (if (sound == null) "no sound" else "${sound.samples.size / sound.channels / maxOf(1, sound.rate)} s of sound") + ", ${said.size} voices"
                done(where, null)
            } catch (e: Exception) {
                Log.w(TAG, "save", e)
                last = "failed: $e"
                done(null, "ساختن فیلم نشد (${e.javaClass.simpleName}).")
            } finally {
                tmp.delete()
                saving.set(false)
                synchronized(this) { if (run == null && codec == null) forget() }
            }
        }, "clip-save").start()
    }

    private fun make(to: File, video: MediaFormat, pics: List<ClipRing.Pic>, sound: Chiaki.ClipSoundNow?, said: List<Voice>) {
        val t0 = pics.first().us
        val length = pics.last().us - t0
        var pcm: ShortArray? = null
        if (sound != null && sound.rate > 0) {
            // (its last sample was at [endNs]; laid out from the first picture on, silent where there is none)
            val frames = (length * sound.rate / 1_000_000).toInt()
            val out = ShortArray(frames * sound.channels)
            val first = ((sound.endNs / 1000 - t0) * sound.rate / 1_000_000).toInt() - sound.samples.size / sound.channels
            for (i in sound.samples.indices) {
                val k = i + first * sound.channels
                if (k in out.indices) out[k] = sound.samples[i]
            }
            for (v in said) {
                val at = ((v.atNs / 1000 - t0) * sound.rate / 1_000_000)
                if (at < -10L * sound.rate || at > frames) continue
                try {
                    val (s, rate) = decode(Offline.audioFile(v.key) ?: continue) ?: continue
                    ClipSound.lay(out, sound.channels, sound.rate, s, rate, at.toInt(), v.speed)
                } catch (e: Exception) {
                    Log.w(TAG, "voice", e)
                }
            }
            pcm = out
        }
        val aac = pcm?.let { encode(it, sound!!.rate, sound.channels) }
        val m = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val v = m.addTrack(video)
            val a = aac?.let { m.addTrack(it.first) }
            m.start()
            val info = MediaCodec.BufferInfo()
            for (p in pics) {
                info.set(0, p.bytes.size, p.us - t0, if (p.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                m.writeSampleData(v, ByteBuffer.wrap(p.bytes), info)
            }
            if (a != null) for (p in aac.second) {
                info.set(0, p.bytes.size, p.us, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                m.writeSampleData(a, ByteBuffer.wrap(p.bytes), info)
            }
            m.stop()
        } finally {
            m.release()
        }
    }

    /** the whole of [pcm] as AAC */
    private fun encode(pcm: ShortArray, rate: Int, channels: Int): Pair<MediaFormat, List<ClipRing.Pic>> {
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val out = ArrayList<ClipRing.Pic>()
        var f: MediaFormat? = null
        try {
            c.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            val info = MediaCodec.BufferInfo()
            var at = 0
            var fed = false
            val until = System.nanoTime() + 60_000_000_000L
            while (System.nanoTime() < until) {
                if (!fed) {
                    val i = c.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val b = c.getInputBuffer(i)!!.order(java.nio.ByteOrder.nativeOrder())
                        val n = minOf(b.remaining() / 2 / channels * channels, pcm.size - at)
                        b.asShortBuffer().put(pcm, at, n)
                        val us = at.toLong() / channels * 1_000_000 / rate
                        at += n
                        fed = at >= pcm.size
                        c.queueInputBuffer(i, 0, n * 2, us, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) f = c.outputFormat
                if (o < 0) continue
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val b = ByteArray(info.size)
                    c.getOutputBuffer(o)!!.apply { position(info.offset); get(b) }
                    out += ClipRing.Pic(b, info.presentationTimeUs, true)
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } finally {
            try { c.stop() } catch (e: IllegalStateException) { }
            c.release()
        }
        return checkNotNull(f) { "no sound format" } to out
    }

    /** a voice of the dub as plain sound, one channel */
    private fun decode(file: File): Pair<ShortArray, Int>? {
        val ex = MediaExtractor()
        var c: MediaCodec? = null
        try {
            ex.setDataSource(file.path)
            val i = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: return null
            ex.selectTrack(i)
            val f = ex.getTrackFormat(i)
            c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            c.configure(f, null, null, 0)
            c.start()
            var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var out = ShortArray(rate * 8)
            var n = 0
            var fed = false
            val info = MediaCodec.BufferInfo()
            val until = System.nanoTime() + 10_000_000_000L
            while (System.nanoTime() < until) {
                if (!fed) {
                    val k = c.dequeueInputBuffer(5000)
                    if (k >= 0) {
                        val r = ex.readSampleData(c.getInputBuffer(k)!!, 0)
                        fed = r < 0
                        c.queueInputBuffer(k, 0, maxOf(r, 0), maxOf(ex.sampleTime, 0L), if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        if (!fed) ex.advance()
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
                if (o < 0) continue
                val s = c.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }
                    .slice().order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                while (s.remaining() >= channels) {
                    if (n == out.size) out = out.copyOf(n * 2)
                    out[n++] = s.get()
                    for (x in 1 until channels) s.get()
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            return if (n == 0) null else out.copyOf(n) to rate
        } finally {
            try { c?.stop() } catch (e: IllegalStateException) { }
            c?.release()
            ex.release()
        }
    }

    private fun keep(ctx: Context, f: File): String {
        val name = "Gamefa-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date()) + ".mp4"
        val r = ctx.contentResolver
        val uri = checkNotNull(r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Gamefa")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        })) { "gallery" }
        try {
            checkNotNull(r.openOutputStream(uri)).use { o -> f.inputStream().use { it.copyTo(o) } }
            r.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            r.delete(uri, null, null)
            throw e
        }
        return "Movies/Gamefa/$name"
    }

    /** The subtitle as it is laid on the picture: the whole width of it, as high as its lines. */
    private class Pen(ctx: Context) {
        private val face = try { Typeface.createFromAsset(ctx.assets, "fonts/NotoSansArabic.ttf") } catch (e: Exception) { Typeface.DEFAULT_BOLD }

        private fun paint(edge: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face
            textSize = 36f
            color = if (edge) Color.BLACK else Color.WHITE
            if (edge) {
                style = Paint.Style.STROKE
                strokeWidth = 6f
                strokeJoin = Paint.Join.ROUND
            }
        }

        private fun lay(t: String, p: TextPaint) = StaticLayout.Builder.obtain(t, 0, t.length, p, WIDTH - 200)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setTextDirection(TextDirectionHeuristics.RTL).setMaxLines(4).build()

        fun draw(t: String): Bitmap {
            val edge = lay(t, paint(true))
            val b = Bitmap.createBitmap(WIDTH, edge.height + 12, Bitmap.Config.ARGB_8888)
            Canvas(b).apply {
                translate(100f, 6f)
                edge.draw(this)
                lay(t, paint(false)).draw(this)
            }
            return b
        }
    }
}
