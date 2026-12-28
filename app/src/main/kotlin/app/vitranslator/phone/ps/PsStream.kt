package app.vitranslator.phone.ps

import android.os.SystemClock
import android.util.Log
import app.vitranslator.phone.ps.chiaki.CantDisplayEvent
import app.vitranslator.phone.ps.chiaki.Codec
import app.vitranslator.phone.ps.chiaki.ConnectInfo
import app.vitranslator.phone.ps.chiaki.ConnectVideoProfile
import app.vitranslator.phone.ps.chiaki.ConnectedEvent
import app.vitranslator.phone.ps.chiaki.CreateError
import app.vitranslator.phone.ps.chiaki.LoginPinRequestEvent
import app.vitranslator.phone.ps.chiaki.QuitEvent
import app.vitranslator.phone.ps.chiaki.RumbleEvent
import app.vitranslator.phone.ps.chiaki.Session
import app.vitranslator.phone.ps.chiaki.VideoFPSPreset
import app.vitranslator.phone.ps.chiaki.VideoResolutionPreset
import app.vitranslator.phone.read.Levels
import app.vitranslator.phone.read.Reader
import app.vitranslator.phone.read.StreamOptions
import app.vitranslator.phone.read.StreamStats
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * PS Remote Play from the PS5, for reading only: chiaki-ng's session decodes the video with
 * MediaCodec straight into a GPU texture (GlFrames: no screen), no sound. Every frame is taken at
 * once (so the decoder never waits); about 4 a second are copied and read.
 *
 * The stream's options (StreamOptions, the core's Streaming settings) choose the codec, the frame
 * rate, the bitrate, the decoder, the copy off the GL thread's way (threaded), a keyframe at once
 * after lost frames (fast recovery), and the numbers for the stream line.
 */
class PsStream(
    private val console: PsConsole,
    private val reader: Reader,
    private val listener: Listener,
    private val logFile: String?,
) {
    interface Listener {
        fun onState(state: State, detail: String?)

        /** The PS5 asks for the user's login passcode (the PSN account has one). */
        fun onLoginPin(incorrect: Boolean)

        /** The PS5 can't stream what it shows (true), or can again (false); the stream stays up. On chiaki's thread. */
        fun onCantDisplay(cantDisplay: Boolean) {}
    }

    enum class State { CONNECTING, STREAMING, ENDED, FAILED }

    private var gl: GlFrames? = null
    private var session: Session? = null
    private var poller: ScheduledExecutorService? = null
    private var watchdog: ScheduledExecutorService? = null

    /** when the last frame came (SystemClock.elapsedRealtime), 0 before the stream showed the game */
    @Volatile
    private var lastFrameAt = 0L

    /** the PS5 says it can't stream what it shows: no frames then, and that's not a stall */
    @Volatile
    private var cantDisplay = false

    @Volatile
    private var ended = false

    /**
     * How the stream ended, once it has: the network lost the PS5 (a Wi-Fi hiccup, or no picture for
     * [STALL_MS] while the session still counted as up) rather than the PS5 refusing, shutting down
     * or the user stopping; and the PS5 still holding a session (in use: after a drop, for a moment).
     */
    @Volatile
    var lostConnection = false
        private set

    @Volatile
    var stillInUse = false
        private set

    /** frames the decoder gave (all of them, read or not) */
    @Volatile
    var frames = 0L
        private set

    /** The numbers for the stream line, while it's on (StreamOptions.stats). */
    var stats: StreamStats? = null
        private set

    fun start(resolution: VideoResolutionPreset = VideoResolutionPreset.RES_1080P, options: StreamOptions = StreamOptions()) {
        val profile = profile(resolution, options, Ps5.ps4)
        // (through the GPU: the decoder's own buffers can't be read by the CPU on every phone, see GlFrames)
        val glFrames = GlFrames(profile.width, profile.height, options.threaded, Levels.ps5()) { frame ->
            this.frames++
            lastFrameAt = SystemClock.elapsedRealtime()
            try {
                reader.offer(frame)
            } catch (e: RuntimeException) {
                Log.w(TAG, "frame", e)
            }
        }
        val surface = if (glFrames.start()) glFrames.surface else null
        if (surface == null) {
            glFrames.stop()
            listener.onState(State.FAILED, "video: the phone's GPU could not be used")
            return
        }
        gl = glFrames

        // 0.5.3: the game's sound on the phone, as «صدای بازی روی گوشی» says (the PS5 mutes the TV meanwhile)
        app.vitranslator.phone.ps.chiaki.Chiaki.gameAudio(app.vitranslator.phone.ps.chiaki.Chiaki.soundOn)
        val info = ConnectInfo(
            !Ps5.ps4, console.host, console.registKey, console.rpKey, profile,
            decoder = if (options.software) 1 else 0, lowLatency = options.lowLatency, fastRecovery = options.fastRecovery,
        )
        val s = try {
            Session(info, logFile, false)
        } catch (e: CreateError) {
            listener.onState(State.FAILED, e.errorCode.toString())
            return
        }
        s.eventCallback = { ev ->
            when (ev) {
                ConnectedEvent -> {
                    lastFrameAt = SystemClock.elapsedRealtime()
                    listener.onState(State.STREAMING, null)
                }
                is LoginPinRequestEvent -> listener.onLoginPin(ev.pinIncorrect)
                is QuitEvent -> if (!ended) {
                    ended = true
                    lostConnection = lostConnection(ev.reason.value, ev.reasonString)
                    stillInUse = ev.reason.value == QUIT_IN_USE
                    listener.onState(if (ev.reason.isError) State.FAILED else State.ENDED, ev.reasonString ?: ev.reason.toString())
                }
                is RumbleEvent -> Unit
                is CantDisplayEvent -> {
                    cantDisplay = ev.cantDisplay
                    // (the picture again: the stall is counted from now)
                    if (!ev.cantDisplay) lastFrameAt = SystemClock.elapsedRealtime()
                    listener.onCantDisplay(ev.cantDisplay)
                }
            }
        }
        session = s
        if (options.stats) pollStats(s, profile)
        watchStall()
        listener.onState(State.CONNECTING, null)
        // 0.6.25 (crash reports: "Main thread stuck 5 s" in ChiakiNative.sessionSetSurface <- PsStream.start, 3 players):
        // the surface starts the phone's video decoder, seconds on some phones; with the session's start, on a thread of
        // its own. stop() waits for it (startLock) on its own thread, so the session is never freed while starting.
        Thread({
            synchronized(startLock) {
                if (ended) return@Thread
                try {
                    s.setSurface(surface)
                    val err = s.start()
                    if (!err.isSuccess && !ended) listener.onState(State.FAILED, err.toString())
                } catch (e: Throwable) {
                    Log.w(TAG, "start", e)
                    if (!ended) listener.onState(State.FAILED, "start: ${e.message}")
                }
            }
        }, "ps-start").start()
    }

    /** the session's start and its stop, never at the same time */
    private val startLock = Any()

    /**
     * A stream that stops giving pictures while the session still counts as up (Wi-Fi lost the video
     * but not the PS5's control connection, or the decoder stopped): ended as a lost connection after
     * [STALL_MS], so the app connects again instead of showing "reading" with nothing read. Not while
     * the PS5 says it can't stream what it shows (it sends nothing then).
     */
    private fun watchStall() {
        val w = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "ps-stall").apply { isDaemon = true } }
        watchdog = w
        w.scheduleWithFixedDelay({
            val at = lastFrameAt
            if (ended || at == 0L || cantDisplay) return@scheduleWithFixedDelay
            val quiet = SystemClock.elapsedRealtime() - at
            if (quiet > STALL_MS) {
                ended = true
                lostConnection = true
                Log.w(TAG, "no picture from the PS5 for $quiet ms: the stream counts as lost")
                listener.onState(State.FAILED, "no picture from the PS5 for ${quiet / 1000} s")
            }
        }, STALL_CHECK_MS, STALL_CHECK_MS, TimeUnit.MILLISECONDS)
    }

    /** The stream line's numbers from chiaki's decoder, once a second. */
    private fun pollStats(s: Session, profile: ConnectVideoProfile) {
        val st = StreamStats().apply {
            width = profile.width
            height = profile.height
            codec = if (profile.codec == Codec.CODEC_H264) "H.264" else "H.265"
        }
        stats = st
        val p = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "ps-stats").apply { isDaemon = true } }
        poller = p
        p.scheduleWithFixedDelay({
            try {
                val v = s.videoStats() ?: return@scheduleWithFixedDelay
                st.received = v[0]
                st.bytes = v[1]
                st.lost = v[2]
                st.bad = v[3]
                st.decoded = v[4]
                st.decodeUs = v[5]
                st.decodeCount = v[6]
                st.keyframes = v[7]
                if (st.decoder.isEmpty()) st.decoder = s.decoderName()
            } catch (e: Throwable) {
                Log.w(TAG, "stats", e)
            }
        }, 0, 1, TimeUnit.SECONDS)
    }

    fun setLoginPin(pin: String) {
        session?.setLoginPin(pin)
    }

    fun stop() {
        ended = true
        watchdog?.shutdownNow()
        watchdog = null
        poller?.shutdownNow()
        poller = null
        val s = session
        session = null
        val g = gl
        gl = null
        // 0.5.0 (crashes: "Hang: ChiakiNative.sessionStop/sessionFree", 38 times, 32 players): the session's stop waits for
        // its threads (seconds with a PS5 gone from the network) and ran on the main thread (Android: app not answering).
        // All of it on a thread of its own, in the same order: the session first, then what it drew into.
        Thread({
            try {
                if (s != null) synchronized(startLock) {
                    s.stop()
                    s.dispose()
                }
            } catch (e: Throwable) {
                Log.w(TAG, "stop", e)
            }
            try {
                g?.stop()
            } catch (e: Throwable) {
                Log.w(TAG, "stop release", e)
            }
        }, "ps-stop").start()
    }

    companion object {
        private const val TAG = "PsStream"

        /** no picture this long, while the PS5 can show the game: the stream is lost */
        const val STALL_MS = 10_000L   // (0.6.84: from 15 s, the first picture too: counted from the connection)
        private const val STALL_CHECK_MS = 1_000L

        /** chiaki's quit reason for "Remote Play is in use elsewhere" (chiaki-ng's session.h) */
        private const val QUIT_IN_USE = 4

        /**
         * Chiaki's quit reasons that mean the network lost the PS5 (no answer in time), as opposed to
         * the PS5 refusing, being in use elsewhere, shutting down, or the user stopping. ChiakiQuitReason's
         * values (chiaki-ng's session.h, in its order): 2 SESSION_REQUEST_UNKNOWN, 7 CTRL_UNKNOWN,
         * 8 CTRL_CONNECT_FAILED, 10 STREAM_CONNECTION_UNKNOWN; not 1 STOPPED, 3 refused, 4 in use
         * elsewhere, 5 crashed, 6 version, 9 refused, 11 the PS5 disconnected, 12 it shut down, 13 PSN.
         * The same as the iPhone app's.
         *
         * F221 (#1548): 11 with "heartbeat failure" is a lost network too. When the Wi-Fi is gone for some
         * seconds and one packet to the PS5 is given up, the PS5 takes nothing that comes after it, stops
         * hearing the phone and ends the session itself: the phone has to connect again.
         */
        fun lostConnection(reason: Int, words: String? = null) =
            reason == 2 || reason == 7 || reason == 8 || reason == 10 || (reason == 11 && words.orEmpty().contains("heartbeat", ignoreCase = true))

        /**
         * The video profile chiaki asks the PS5 for: the resolution's preset, at the options' frame rate,
         * in H.264 or H.265, at the options' bitrate (else the preset's).
         */
        fun profile(resolution: VideoResolutionPreset, options: StreamOptions, ps4: Boolean = false): ConnectVideoProfile {
            // (a PS4 sends H.264 only)
            val fps = if (options.fps == 60) VideoFPSPreset.FPS_60 else VideoFPSPreset.FPS_30
            val p = ConnectVideoProfile.preset(resolution, fps, if (options.h265 && !ps4) Codec.CODEC_H265 else Codec.CODEC_H264)
            return if (options.bitrateKbps > 0) p.copy(bitrate = options.bitrateKbps) else p
        }
    }
}
