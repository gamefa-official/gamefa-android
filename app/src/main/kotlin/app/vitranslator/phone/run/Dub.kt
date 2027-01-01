package app.vitranslator.phone.run

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import app.vitranslator.phone.App
import app.vitranslator.phone.BuildConfig
import java.security.MessageDigest

/**
 * gamefa (owner 2026-11-21): the Persian dub, played on the phone (speaker or headphones) while the
 * game plays on the TV. Every translated line has one voice file on gamefa's server, made once
 * (gtr 0.5.0, https://app.gamefa.com/audio/<k>.m4a). Its name is the line's key, computed here the
 * way the server computes it: sha1("gta6|fa|" + norm(English)). The named lines wait in a queue, in
 * order, and their voices play one after another (0.4.23); a voice the server lacks is made at once
 * (gtr /dub). 0.4.39 (owner 2026-11-22: "every dialogue dubbed to the end, the new ones kept in memory;
 * never one left out because the dub is behind, even after the game's dialogue has ended, so nothing of
 * the story is lost"): no line is dropped for being late any more; the queue plays every one in order,
 * a little faster while it is behind, and a voice that could not be made is asked for again.
 */
class Dub(private val ctx: Context) {
    private val thread = HandlerThread("dub").apply { start() }
    private val handler = Handler(thread.looper)
    private var player: MediaPlayer? = null
    /** the TV app: the voice being said, decoded by the app itself (F225: a TV's own player takes the picture's way too) */
    private var pcm: PcmVoice? = null
    /** the TV app: whose turn it is, from the fetching of its voice to its last word */
    private var turn: Any? = null
    private val speaking get() = player != null || turn != null
    private var lastId = -1L
    private var current = ""
    /** when the newest dialogue line appeared, when the line now spoken appeared, and its speed */
    private var newestAt = 0L
    private var newestText = ""
    private var curAt = 0L
    private var curSpeed = 1f

    /** a named line waiting for its voice and its turn */
    private class Pending(val k: String, val at: Long, val en: String = "", val tr: String = "", val game: String = "gta6", val kind: Int = DubMore.STORY) {
        var state = ASKING
        var asked = 0L
        var tries = 0
    }
    private val queue = ArrayDeque<Pending>()
    /** the lines queued lately, so that a line read again is said once (F243); the game's texts on their own */
    private val saidLines = SaidOnce()
    private val saidTexts = SaidOnce(DubMore.AGAIN_TEXTS, texts = true)
    private val whoSaid = WhoSaid()
    /** what the voice now playing is (DubMore) */
    private var curKind = DubMore.STORY
    @Volatile
    private var running = false

    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                tick()
            } catch (e: Exception) {
                Log.w(TAG, "tick", e)
                // (0.4.14: a fault here is seen in the heartbeat's status, not only in the phone's log)
                lastErr = "tick:" + e.javaClass.simpleName + ":" + (e.message ?: "").take(60)
            }
            handler.postDelayed(this, 250)
        }
    }

    fun start() {
        if (running) return
        running = true
        handler.post(poll)
    }

    fun stop() {
        running = false
        handler.post {
            queue.clear()
            release()
            thread.quitSafely()
        }
    }

    // owner 2026-11-21 ("does the dub work?"): 677 lines read in 3 hours, 25 with a speaker's name, so
    // almost nothing was dubbed. The dub needs the game's «speaker names» on; after 25 dialogue lines
    // with no name the player is told once, on the phone's screen.
    private var countedId = -1L
    private var plainLines = 0
    private var namedLines = 0
    private var namesToldAt = 0L

    private fun countNames(en: String) {
        // (0.6.59: GTA VI's warning does not stay for the game chosen after it)
        if (Offline.game != "gta6") {
            noNames = false
            plainLines = 0
            namedLines = 0
            return
        }
        // 0.6.5 (support 2026-12-08..11, ~12 players: "only the Spanish is dubbed"): with Speaker Names off the game still
        // writes the language ("Spanish: …"): not a name, so the player is told to turn the names on
        if (SPEAKER.containsMatchIn(en) && !languageTag(en)) {
            namedLines++
            named++
        } else if (en.trim().split(Regex("\\s+")).size >= 3) plainLines++
        if (namedLines >= 3 && namedLines * 10 > plainLines) noNames = false
        val off = plainLines >= 15 && namedLines * 10 < plainLines
        if (off) noNames = true
        if (off && System.currentTimeMillis() - namesToldAt > 20 * 60_000L) {
            namesToldAt = System.currentTimeMillis()
            plainLines = 0
            namedLines = 0
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                android.widget.Toast.makeText(
                    ctx,
                    "دوبله: زیرنویس بازی نام گوینده ندارد، پس صدایی پخش نمی‌شود. در تنظیمات زیرنویس بازی «Speaker Names / نام گوینده» را روشن کنید.",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    // the order lines are seen in (every mode), sent to the server 20 at a time
    private var seqId = -1L
    private val seq = ArrayList<String>()

    private fun tick() {
        ticks++
        if (Live.state != Live.State.READING) {
            if (seq.size >= 2) Offline.sendSeq(ctx, ArrayList(seq))
            seq.clear()
            Story.save(ctx)
            // (0.4.39: the lines already queued are still spoken - the dub finishes the story even when the
            // reading stops or the stream drops for a moment; «توقف» or the dub's switch empties it)
            if (!app.vitranslator.phone.ui.dubOn(ctx)) {
                queue.clear()
                release()
            }
            pump()
            return
        }
        // (0.4.39: 30, not 8: many short lines between two looks are all caught)
        val recent = App.core.lines(30)
        Story.add(ctx, Offline.game, recent)
        for (x in recent) {
            if (x.id <= seqId || x.translated.isBlank() || x.original.isBlank()) continue
            seqId = x.id
            val kx = key(x.original)
            if (seq.lastOrNull() != kx) seq.add(kx)
        }
        if (seq.size >= 20) {
            Offline.sendSeq(ctx, ArrayList(seq))
            // (the last one stays, so the next stretch is joined to this one)
            val last = seq.last()
            seq.clear()
            seq.add(last)
        }
        on = app.vitranslator.phone.ui.dubOn(ctx)
        if (!on) {
            queue.clear()
            waiting = 0
            release()
            return
        }
        for (x in recent) if (x.id > countedId && x.dialogue && x.original.isNotBlank()) {
            countedId = x.id
            countNames(x.original)
        }
        seen = recent.size
        // 0.4.13 (0.4.12 status: 11 named, 0 tried): the game's speaker name also arrives as a line of its own
        // ("Lucia:") right after the dialogue: every line new since the last look is checked (0.4.23: each
        // named one is queued)
        newLines(recent)
        pump()
        // 0.4.42: a newer subtitle came while a voice plays: that voice faster at once (never slower mid-line)
        pcm?.let { v ->
            val w = wanted()
            if (w > curSpeed + 0.01f) {
                v.speed = w
                curSpeed = w
                fastMid++
                topSpeed = maxOf(topSpeed, w)
            }
        }
        player?.let { mp ->
            val w = wanted()
            if (w > curSpeed + 0.01f) try {
                if (mp.isPlaying) {
                    mp.playbackParams = mp.playbackParams.setSpeed(w).setPitch(1f)
                    curSpeed = w
                    fastMid++
                    topSpeed = maxOf(topSpeed, w)
                }
            } catch (e: Exception) {
                // (a phone that cannot)
            }
        }
    }

    /**
     * 0.4.42 (owner 2026-11-22: "when the dub falls behind the subtitle, the same voice from memory said faster,
     * not made again"): how far behind the subtitle the dub is - the subtitle has moved on to a newer line, the
     * lines waiting, how long ago the spoken line appeared - gives its speed: 1, 1.15, 1.25, 1.35, at most 1.4
     * (the pitch kept)
     */
    private fun wanted(): Float {
        val own = DubMore.speed(ctx)
        // (0.6.44: a message read out has no picture to keep up with)
        if (curKind == DubMore.TEXTS) return own
        var n = queue.size
        if (newestAt > curAt + 300) n++
        // 0.6.0 b193 (owner 2026-12-06: "the dub behind the dialogue faster, so it catches up; the talk is very fast"):
        // each line waiting 0.15 faster; 3 / 5 / 8 s behind at least 1.3 / 1.5 / 1.7; at most 1.7 (the pitch kept)
        var s = 1f + 0.15f * minOf(n, 4)
        // 0.4.71 (owner 2026-11-24: "the dub is late and out of step"; dubstat: nearly every line played sped up): by
        // how many seconds the line now spoken is behind its subtitle too - 5 s 1.3, 8 s 1.4, 12 s 1.45 (the most)
        val behind = if (curAt > 0) System.currentTimeMillis() - curAt else 0L
        if (behind > 3000) s = maxOf(s, 1.3f)
        if (behind > 5000) s = maxOf(s, 1.5f)
        if (behind > 8000) s = maxOf(s, 1.7f)
        return minOf(s * own, 1.7f)
    }

    private fun newLines(recent: List<app.vitranslator.phone.core.Line>) {
        if (recent.isEmpty()) return
        if (lastId < 0) {
            lastId = recent.maxOf { it.id }
            return
        }
        val fresh = recent.filter { it.id > lastId }.sortedBy { it.id }
        if (fresh.isEmpty()) return
        lastId = fresh.maxOf { it.id }
        lastLine = fresh.last().original.take(40)
        // 0.4.23 (owner 2026-11-22: "Cal plays, Jason I don't hear"): a voice made at once takes ~3 s, and a
        // late voice was dropped when a newer line had come - Jason's short replies, Cal speaking right after,
        // were never heard (59 asked, 19 played). Now every named line goes into a queue in order, its voice
        // asked for at once, and the voices play one after another
        // (b194, owner 2026-12-06: "some lines are dubbed twice; each line once"): two speakers up together come as one
        // line, theirs "\n" apart; when a line joined it, the whole block looked new and the first was said again - each
        // line on its own now (its English and its Persian in the same place)
        val each = fresh.flatMap { l ->
            val en = l.original.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            val fa = l.translated.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (en.size > 1 && en.size == fa.size) en.indices.map { i -> l.copy(original = en[i], translated = fa[i]) } else listOf(l)
        }.flatMap { l -> SaidOnce.turns(l.original, l.translated).let { t -> if (t.size > 1) t.map { l.copy(original = it.first, translated = it.second) } else listOf(l) } }
        for (l in each) {
            if (l.translated.isBlank()) continue
            // F246: the phone's own simple translation is only shown: no voice, nothing of it sent
            if (PhoneTr.made(l.translated)) continue
            // 0.6.44: the people of the street, the lines without a name and the game's texts: only when turned on
            val game = Offline.game
            val kind = DubMore.kind(l.areaId, l.original, game) ?: continue
            if (kind == DubMore.TEXTS) {
                if (DubMore.on(ctx, kind)) more(l, kind, game)
                continue
            }
            // (the same subtitle read again, a letter off, is not a newer one)
            if (!similar(newestText, l.original)) {
                newestText = l.original
                newestAt = maxOf(newestAt, if (l.timeMs > 0) l.timeMs else System.currentTimeMillis())
            }
            // 0.4.31 (owner 2026-11-22): a line without its speaker's name (the game's Speaker Names off) is spoken
            // only when the server knows who says it - in that character's own voice; never in a guessed one
            // (0.6.36: the other games' lines without a name too, in one voice: gtr 0.56.0)
            if (kind == DubMore.PLAIN || languageTag(l.original)) {
                val vk = Offline.voiceFor(key(l.original))
                if (vk == null) {
                    if (kind == DubMore.PLAIN && DubMore.on(ctx, kind)) more(l, kind, game)
                    continue
                }
                val now = System.currentTimeMillis()
                val at = if (l.timeMs > 0) l.timeMs else now
                if (saidLines.again(l.original, l.translated, now)) continue
                saidLines.add(l.original, l.translated, now)
                tried++
                storyFirst()
                queue.addLast(Pending(vk, at).apply { state = READY })
                Offline.cacheAudio(vk)
                continue
            }
            // (b194, owner 2026-12-06: "the locals' voices not dubbed at all"): "Local:" / "Locals:" said only for whoever
            // turned them on (0.6.44)
            if (kind == DubMore.STREET) {
                if (DubMore.on(ctx, kind)) more(l, kind, game)
                continue
            }
            val now = System.currentTimeMillis()
            val at = if (l.timeMs > 0) l.timeMs else now
            lag = now - at
            val en = whoSaid.named(game, l.original, at)
            val k0 = key(en, game)
            // the game shows a line for seconds and it is read again, sometimes a letter different: once
            // (F243: nor when some of its words, or its name, were read late)
            if (saidLines.again(l.original, l.translated, now)) continue
            saidLines.add(l.original, l.translated, now)
            val k = k0
            tried++
            storyFirst()
            add(Pending(k, at, en, l.translated, game))
        }
    }

    private fun add(p: Pending) {
        queue.addLast(p)
        if (Offline.audioFile(p.k) != null || Offline.hasAudio(p.k)) {
            p.state = READY
            // (0.4.71, owner 2026-11-24: "players complain the dub is late"): fetched now, while the lines before it
            // play, so it starts at once from the phone instead of being streamed when its turn comes
            Offline.cacheAudio(p.k)
        } else {
            // not on the server yet: made now from this line (name and all)
            make(p)
        }
        if (p.kind != DubMore.TEXTS) Offline.ahead(ctx, p.k)
    }

    /** 0.6.44: a line of the story is here: the street's and the texts still waiting give way, a text being read stops */
    private fun storyFirst() {
        queue.removeAll { it.kind != DubMore.STORY }
        if (curKind == DubMore.TEXTS && speaking) release()
    }

    /** 0.6.44: a line said only because the player turned its kind on (DubMore) */
    private fun more(l: app.vitranslator.phone.core.Line, kind: Int, game: String) {
        val now = System.currentTimeMillis()
        val at = if (l.timeMs > 0) l.timeMs else now
        val said = if (kind == DubMore.TEXTS) saidTexts else saidLines
        if (l.original.count { it.isLetter() } < 2 || said.again(l.original, l.translated, now)) return
        // (left out now: a line of the street is not said later either, its moment is over; a text read again may be)
        if (!DubMore.joins(kind, queue.map { it.kind })) {
            if (kind != DubMore.TEXTS) said.add(l.original, l.translated, now)
            return
        }
        said.add(l.original, l.translated, now)
        extra++
        add(Pending(key(l.original, game), at, l.original, l.translated, game, kind))
    }

    /** Ask the server to make a line's voice; a failure is asked again (3 times in all) before it is left out. */
    private fun make(p: Pending) {
        p.state = ASKING
        p.asked = System.currentTimeMillis()
        p.tries++
        Offline.makeVoice(ctx, p.k, p.en, p.tr, p.game, p.kind != DubMore.STORY) { ok ->
            handler.post {
                if (ok) {
                    p.state = READY
                } else {
                    lastErr = "made:no"
                    if (p.tries < 3 && running) {
                        handler.postDelayed({ if (running && p.state == ASKING) make(p) }, 1500L * p.tries)
                    } else {
                        p.state = FAILED
                    }
                }
                if (running) pump()
            }
        }
    }

    /** The next voice, when none is playing: in order; one still being made is waited for. */
    private fun pump() {
        while (!speaking && queue.isNotEmpty()) {
            val p = queue.first()
            when {
                // (b193: far behind, the oldest lines are not said at all; F226: only when they are late)
                DubMore.leaveOut(queue.size, System.currentTimeMillis() - p.at, p.kind) -> {
                    queue.removeFirst()
                    skipped++
                }
                p.state == FAILED -> {
                    queue.removeFirst()
                    skipped++
                }
                // (a voice never answered for (the server's own wait is 60 s): not the whole queue stuck on it)
                p.state == ASKING && System.currentTimeMillis() - p.asked > 3 * 75_000L -> {
                    queue.removeFirst()
                    skipped++
                }
                p.state == ASKING -> break
                else -> {
                    queue.removeFirst()
                    curKind = p.kind
                    heard(p.k, p.en)
                    if (BuildConfig.TV_APP) sayHere(p.k, p.at) else play(p.k, 0, p.at)
                }
            }
        }
        waiting = queue.size
    }

    /** The TV app: the voice fetched whole, then said by the app itself (PcmVoice). */
    private fun sayHere(k: String, at: Long) {
        release()
        current = k
        curAt = at
        val mine = Any()
        turn = mine
        Offline.fetchAudio(k) {
            handler.post {
                if (!running || turn !== mine) return@post
                val f = Offline.audioFile(k)
                if (f == null) {
                    lastErr = "fetch"
                    skipped++
                    release()
                    pump()
                    return@post
                }
                // (said now: the last to go when the space is trimmed)
                f.setLastModified(System.currentTimeMillis())
                val speed = wanted()
                curSpeed = speed
                if (speed != 1f) {
                    fast++
                    topSpeed = maxOf(topSpeed, speed)
                }
                pcm = PcmVoice(f, speed) { heard ->
                    handler.post {
                        if (turn === mine) {
                            if (!heard) lastErr = "pcm"
                            release()
                            if (running) pump()
                        }
                    }
                }.start()
                played++
            }
        }
    }

    private fun play(k: String, attempt: Int, at: Long, fetched: Boolean = false) {
        release()
        current = k
        curAt = at
        val mp = MediaPlayer()
        player = mp
        // 0.6.51 (owner 2026-12-23: "someone with an Android TV: the dub from the TV's speaker, optional"): the TV gets the
        // phone's copy of the voice; the phone plays it too, silently, so the queue goes on as always, and aloud when no TV takes it
        val tv = tvOut(ctx) && App.core.tvSpeaks()
        if (tv && !fetched && Offline.audioFile(k) == null) {
            Offline.fetchAudio(k) { handler.post { if (running && player === mp) play(k, attempt, at, true) } }
            return
        }
        try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            // the phone's own copy first (offline, instant); else the server's, kept for next time
            val local = Offline.audioFile(k)
            // (played now: the last to go when the phone's space is trimmed)
            local?.setLastModified(System.currentTimeMillis())
            // (the game server first; the second try from Amsterdam)
            if (local != null) mp.setDataSource(local.path) else mp.setDataSource(Offline.audioUrl(Offline.AUDIO[attempt % Offline.AUDIO.size], k))
            var began = 0L
            mp.setOnPreparedListener {
                began = android.os.SystemClock.elapsedRealtime()
                // 0.4.39: while behind, a little faster (the pitch kept), so the dub catches up with the game
                // without leaving anything out (0.4.42: by how far behind the subtitle it is, [wanted])
                val speed = wanted()
                curSpeed = speed
                if (speed != 1f) try {
                    it.playbackParams = it.playbackParams.setSpeed(speed).setPitch(1f)
                    fast++
                    topSpeed = maxOf(topSpeed, speed)
                } catch (e: Exception) {
                    // (a phone that cannot: at its own speed)
                }
                val n = if (tv && local != null) App.core.sayOnTv(local.path, speed) else 0L
                if (n > 0) {
                    it.setVolume(0f, 0f)
                    handler.postDelayed({
                        if (App.core.tvTook(n)) {
                            onTv++
                            tvTookAt = android.os.SystemClock.elapsedRealtime()
                        } else {
                            tvMissed++
                            if (player === it && phoneSays(tvOnly(ctx), android.os.SystemClock.elapsedRealtime() - tvTookAt)) try {
                                it.seekTo(0)
                                it.setVolume(1f, 1f)
                            } catch (e: IllegalStateException) {
                                // (over already)
                            }
                        }
                    }, tvWait(android.os.SystemClock.elapsedRealtime() - tvTookAt, (it.duration / speed).toLong()))
                }
                it.start()
                Clip.said(k, speed)
                played++
                if (local == null) Offline.cacheAudio(k)
            }
            mp.setOnCompletionListener {
                if (player === it) {
                    release()
                    pump()
                }
            }
            mp.setOnErrorListener { p, what, extra ->
                lastErr = "$what/$extra"
                // the other server once (the game server, then Amsterdam); then the next line
                if (player === p) {
                    // (F243: half of it heard already: not from its beginning again)
                    if (attempt < 1 && (began == 0L || android.os.SystemClock.elapsedRealtime() - began < 700)) {
                        handler.postDelayed({ if (running && current == k && player === p) play(k, attempt + 1, at) }, 300L)
                    } else {
                        release()
                        pump()
                    }
                }
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.w(TAG, "play", e)
            release()
        }
    }

    private fun release() {
        pcm?.stop()
        pcm = null
        turn = null
        val p = player
        player = null
        try {
            p?.reset()
            p?.release()
        } catch (e: Exception) {
            // already gone
        }
    }

    companion object {
        private const val TAG = "Dub"

        // owner 2026-11-21 ("why no dub?" - the phone asked for no voice at all): what the dub is doing,
        // for the heartbeat (server log) and the subtitle screen's small status line
        @Volatile var ticks = 0
        @Volatile var on = false
        @Volatile var seen = 0
        @Volatile var tried = 0
        @Volatile var played = 0
        @Volatile var lastErr = ""
        @Volatile var lag = 0L
        @Volatile var lastLine = ""
        /** named lines waiting for their turn, and those left out (no voice could be made) */
        @Volatile var waiting = 0
        /** 0.6.5: the game's lines come without their speakers' names (its Speaker Names off): said on the screen */
        @Volatile var noNames = false
        @Volatile var skipped = 0
        /** 0.6.44: the lines said besides the story's (the street's, without a name, the game's texts) */
        @Volatile var extra = 0
        /** 0.6.51: the lines a TV said from its own speakers, and those it did not take (the phone said them) */
        @Volatile var onTv = 0

        /** the last voices given to be played, for a support report (#1748: "one line, three times"): which, when, by which file */
        private val voices = java.util.ArrayDeque<String>()
        private fun heard(k: String, en: String) = synchronized(voices) {
            voices.addLast(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + k.takeLast(6) + " " + en.replace('\n', ' ').take(36))
            while (voices.size > 14) voices.removeFirst()
        }
        fun lastVoices(): String = synchronized(voices) { voices.joinToString(" | ").ifEmpty { "none since the start" } }
        @Volatile var tvMissed = 0
        /** the TV asks all the time and fetches from the phone at once; past this it is not there */
        private const val TV_TAKES_MS = 600L
        @Volatile private var tvTookAt = -10_000_000L

        /**
         * 0.6.80 (support #1848: "some lines come from the phone in place of the TV"): how long the TV has to take a line. One that
         * took a line [sinceTook] ms ago is there, only its Wi-Fi is slow for a moment: longer, but never past the voice itself
         * ([length] ms: over in silence, it would be heard nowhere).
         */
        internal fun tvWait(sinceTook: Long, length: Long): Long =
            if (sinceTook < 90_000) minOf(1500L, length - 250).coerceAtLeast(TV_TAKES_MS) else TV_TAKES_MS

        /**
         * 0.6.91 (support #2136, #1848: "the voice suddenly jumps from the TV to the phone"): with «only the TV» a line the TV missed for a
         * moment stays a subtitle; a TV that took none for a minute and a half is not there, and the phone goes on, or no voice came at all.
         */
        internal fun phoneSays(onlyTv: Boolean, sinceTook: Long): Boolean = !onlyTv || sinceTook >= 90_000

        fun tvOnly(ctx: Context): Boolean = ctx.getSharedPreferences("gamefa", 0).getBoolean("dub_tv_only", false)

        fun setTvOnly(ctx: Context, on: Boolean) = ctx.getSharedPreferences("gamefa", 0).edit().putBoolean("dub_tv_only", on).apply()

        /** 0.6.51: the dub from the TV's speakers (off until chosen) */
        fun tvOut(ctx: Context): Boolean = ctx.getSharedPreferences("gamefa", 0).getBoolean("dub_tv", false)

        fun setTvOut(ctx: Context, on: Boolean) = ctx.getSharedPreferences("gamefa", 0).edit().putBoolean("dub_tv", on).apply()
        private const val ASKING = 0
        private const val READY = 1
        private const val FAILED = 2

        /** the same line read again, perhaps a letter or two different ("complcated") */
        fun similar(a: String, b: String): Boolean {
            val x = norm(a)
            val y = norm(b)
            if (x == y) return true
            val n = maxOf(x.length, y.length)
            if (n == 0 || kotlin.math.abs(x.length - y.length) > n / 6) return false
            return lettersOff(x, y) <= n / 6
        }

        /** how many letters to change, add or leave out to make one the other */
        fun lettersOff(x: String, y: String): Int {
            var prev = IntArray(y.length + 1) { it }
            for (i in 1..x.length) {
                val cur = IntArray(y.length + 1)
                cur[0] = i
                for (j in 1..y.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
                prev = cur
            }
            return prev[y.length]
        }
        /** a name and a colon near the start ("Jason: …", "EESAME Jason: …", "Kolt & Associates: …") */
        private val NAMED = Regex("^.{1,46}?[A-Za-z]:\\s")

        private val LANGUAGES = setOf(
            "SPANISH", "ITALIAN", "FRENCH", "GERMAN", "PORTUGUESE", "RUSSIAN", "CHINESE", "MANDARIN", "CANTONESE", "JAPANESE", "KOREAN", "ARABIC",
            "HAITIAN", "CREOLE", "ENGLISH", "VIETNAMESE", "HINDI", "PERSIAN", "FARSI", "TURKISH", "HEBREW", "GREEK", "POLISH", "UKRAINIAN", "YIDDISH",
        )

        /** "Spanish: …", "IN ITALIAN: …", "(Speaking Spanish): …": the game's language tag alone, no speaker's name */
        fun languageTag(en: String): Boolean {
            val c = en.take(48).indexOf(':')
            if (c < 0) return false
            val w = en.substring(0, c).uppercase(java.util.Locale.US).split(Regex("[^A-Z]+")).filter { it.length > 2 && it != "SPEAKING" }
            return w.isNotEmpty() && w.any { it in LANGUAGES } && w.all { it in LANGUAGES }
        }

        /** the English line starts with its speaker's name ("Jason: …") */
        fun named(en: String) = NAMED.containsMatchIn(en)

        // 0.4.43 (owner 2026-11-22: "check the faster dub works"): voices started faster, sped up mid-line, the top speed
        fun status(): String = "ticks=$ticks on=$on seen=$seen named=$named tried=$tried played=$played nonames=$noNames err=$lastErr lag=$lag q=$waiting skip=$skipped extra=$extra tv=${App.core.tvSpeaks()}/$onTv/$tvMissed fast=$fast mid=$fastMid top=${"%.2f".format(java.util.Locale.US, topSpeed)} ${perf()} live=${Live.state} last=$lastLine"

        /**
         * 0.4.91 (owner 2026-11-25, checklist Z2: "the delay measured on the phone"): the core's last minute, in ms -
         * a read of the areas (OCR), a translation, and the English on the screen to its Persian ready (avg/max)
         */
        private fun perf(): String = try {
            val j = org.json.JSONObject(app.vitranslator.phone.App.core.perfJson())
            fun one(k: String): String = j.optJSONObject(k)?.let { "${it.optDouble("avg").toInt()}/${it.optDouble("max").toInt()}" } ?: "-"
            "read=${one("read")} tr=${one("translate")} ready=${one("ready")} iv=${app.vitranslator.phone.App.core.configJson().let { org.json.JSONObject(it) }.let { "${it.optInt("interval_ms")}+${it.optInt("stable_ms")}" }}"
        } catch (e: Exception) {
            "read=-"
        }
        @Volatile var fast = 0
        @Volatile var fastMid = 0
        @Volatile var topSpeed = 1f
        @Volatile var named = 0
        /** gtr's SPEAKER: "LUCIA: …", "Dobbs: …", "(ak ) Dobbs: …" */
        private val SPEAKER = Regex("^\\s*(?:[(\\[][^)\\]]{0,12}[)\\]]\\s*|[^A-Za-z]{0,3})?([A-Z][A-Za-z0-9.'\\-]{1,14}(?: [A-Z][A-Za-z0-9.'\\-]{1,14}){0,2}):\\s+")
        private val QUOTES = mapOf('‘' to '\'', '’' to '\'', '“' to '"', '”' to '"', '–' to '-', '—' to '-', ' ' to ' ')

        /**
         * Python's \\s (gtr's norm) written out. 0.4.14: it was Regex("(?U)\\\\s+"), and Android's regex has no
         * (?U) flag, so every key() threw: no voice was ever asked for (0.4.13 status 88 named, 0 tried), no
         * line order reached the server and the phone's own copy of the translations was never used.
         */
        private val SPACES = Regex("[\\s\\u000B\\u001C-\\u001F\\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000]+")

        /** gtr's norm(): quotes and dashes plain, spaces one, the final full stops off, lower case. */
        fun norm(s: String): String {
            val t = buildString { for (c in s) append(QUOTES[c] ?: c) }
            return SPACES.replace(t, " ").trim().replace(Regex("\\.+$"), "").lowercase()
        }

        // owner 2026-11-21 ("can it be tested without a PlayStation?"): three real lines of the game whose
        // voices are on the server, played the way the dub plays them - the same key(), the same servers
        private val SAMPLES = listOf(
            "00000 Lucia: God, I don't even wanna think about it." to "15533c92a3a22218a00e03bb619c0bd127d90d8c",
            "0000n Jason: For sure. There's always a way. Ain't that right, Cal?" to "baeab515adfc72cafaa4cac1a39ecf206c42a317",
            "00000 Cal: Oh yeah, yeah." to "d088a0791b35824966d0b36fa8db705badfbbd7e",
        )
        private var testPlayer: MediaPlayer? = null

        /** The dub test: done(true/false, Persian message) on the main thread. */
        fun selfTest(done: (Boolean, String) -> Unit) {
            val main = Handler(android.os.Looper.getMainLooper())
            main.post {
                for ((en, want) in SAMPLES) {
                    val got = try {
                        key(en)
                    } catch (e: Exception) {
                        "خطا: " + e.javaClass.simpleName + " " + (e.message ?: "").take(80)
                    }
                    if (got != want) {
                        done(false, "دوبله خراب است: برنامه نشانی صدا را درست نمی‌سازد ($got). این پیام را برای پشتیبانی بفرستید.")
                        return@post
                    }
                }
                fun next(i: Int, attempt: Int) {
                    if (i >= SAMPLES.size) {
                        testPlayer = null
                        done(true, "دوبله سالم است: ${SAMPLES.size} صدای نمونه پخش شد. اگر صدایی نشنیدید، صدای رسانهٔ گوشی را زیاد کنید.")
                        return
                    }
                    val k = SAMPLES[i].second
                    val mp = MediaPlayer()
                    testPlayer = mp
                    try {
                        mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        mp.setDataSource(Offline.audioUrl(Offline.AUDIO[attempt], k))
                        mp.setOnPreparedListener { it.start() }
                        mp.setOnCompletionListener {
                            it.release()
                            next(i + 1, 0)
                        }
                        mp.setOnErrorListener { p, what, extra ->
                            p.release()
                            if (attempt + 1 < Offline.AUDIO.size) {
                                next(i, attempt + 1)
                            } else {
                                testPlayer = null
                                done(false, "صدا از سرور گیمفا نرسید (خطای $what/$extra). اینترنت گوشی را بررسی کنید و دوباره امتحان کنید.")
                            }
                            true
                        }
                        mp.prepareAsync()
                    } catch (e: Exception) {
                        mp.release()
                        testPlayer = null
                        done(false, "پخش صدا روی این گوشی نشد (${e.javaClass.simpleName}). این پیام را برای پشتیبانی بفرستید.")
                    }
                }
                next(0, 0)
            }
        }

        fun key(en: String, game: String = "gta6", lang: String = "fa"): String =
            MessageDigest.getInstance("SHA-1").digest("$game|$lang|${norm(en)}".toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
