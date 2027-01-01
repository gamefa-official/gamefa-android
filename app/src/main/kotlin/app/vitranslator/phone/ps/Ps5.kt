package app.vitranslator.phone.ps

import android.content.Context
import android.util.Log
import app.vitranslator.core.PsLinkFailureKind
import app.vitranslator.core.psConsoleFromJson
import app.vitranslator.core.psConsoleJson
import app.vitranslator.core.psCredential
import app.vitranslator.core.psLinkFailure
import app.vitranslator.core.psPinOf
import app.vitranslator.phone.ps.chiaki.ChiakiLog
import app.vitranslator.phone.ps.chiaki.CreateError
import app.vitranslator.phone.ps.chiaki.DiscoveryHost
import app.vitranslator.phone.ps.chiaki.DiscoveryService
import app.vitranslator.phone.ps.chiaki.DiscoveryServiceOptions
import app.vitranslator.phone.ps.chiaki.Regist
import app.vitranslator.phone.ps.chiaki.RegistEventCanceled
import app.vitranslator.phone.ps.chiaki.RegistEventFailed
import app.vitranslator.phone.ps.chiaki.RegistEventSuccess
import app.vitranslator.phone.ps.chiaki.RegistInfo
import app.vitranslator.phone.ps.chiaki.Target
import java.net.InetSocketAddress
import java.util.Base64

/**
 * The PS5 this phone is registered with (Remote Play's keys for it), kept across runs as the
 * desktop keeps it (the shared core's JSON).
 */
data class PsConsole(
    val host: String,
    val nickname: String,
    val mac: ByteArray,
    val registKey: ByteArray,
    val rpKey: ByteArray,
) {
    fun toJson(): String = psConsoleJson(app.vitranslator.core.PsLinkedConsole(host, nickname, mac, registKey, rpKey))

    /** The number the PS5 wakes up for (its registration key, written in hex). */
    val credential: ULong?
        get() = psCredential(registKey)

    companion object {
        fun fromJson(s: String): PsConsole? = psConsoleFromJson(s)?.let { PsConsole(it.host, it.nickname, it.mac, it.registKey, it.rpKey) }
    }
}

object Ps5 {
    private const val TAG = "Ps5"
    private const val DISCOVERY_PORT = 987

    /**
     * 0.6.71 (F253, owner 2026-12-26: "the PS4 connection in the app"): the player's PlayStation is a PS4. The same Remote Play
     * (chiaki-ng does both); each console keeps its own link, address and name, so going back and forth loses nothing.
     */
    @Volatile
    var ps4 = false
        private set

    /** the word for the player's console on the screens */
    val word get() = if (ps4) "PS4" else "PS5"

    /** a setting of the "ps5" file that each console has its own of */
    fun own(name: String, four: Boolean = ps4) = if (four) name + "_ps4" else name

    fun load(ctx: Context) {
        ps4 = ctx.getSharedPreferences("ps5", Context.MODE_PRIVATE).getString("kind", "ps5") == "ps4"
    }

    fun choose(ctx: Context, four: Boolean) {
        ps4 = four
        ctx.getSharedPreferences("ps5", Context.MODE_PRIVATE).edit().putString("kind", if (four) "ps4" else "ps5").apply()
    }

    /** The app's words are written for the PS5: with a PS4 its name and its own menus in them. */
    fun say(s: String): String = if (ps4) onPs4(s) else s

    /** (pure, for tests) */
    fun onPs4(s: String): String {
        if ("PS5" !in s && "Pair" !in s && "Settings" !in s && "PlayStation 5" !in s && "Switch User" !in s) return s
        var t = s
        for ((a, b) in PS4_WORDS) t = t.replace(a, b)
        return t
    }

    /** (the longer ones first) */
    private val PS4_WORDS = listOf(
        "Settings › System › Remote Play › Pair Device" to "Settings › Remote Play Connection Settings › Add Device",
        "Settings › System › Remote Play" to "Settings › Remote Play Connection Settings",
        "Settings › System › Power Saving › Features Available in Rest Mode" to "Settings › Power Save Settings › Set Features Available in Rest Mode",
        "Enable Turning on PS5 from Network" to "Enable Turning On PS4 from Network",
        "Settings › System › System Software › System Software Update" to "Settings › System Software Update",
        "Settings › System › System Software" to "Settings › System Software Update",
        "Settings › Network › Connection Status › View Connection Status" to "Settings › Network › View Connection Status",
        "Settings › Users and Accounts › Login Settings › Set PS5 Login Passcode" to "Settings › Login Settings › Passcode Management",
        "عکس پروفایل › Switch User" to "دکمهٔ PS دسته را نگه دارید › Switch User",
        "Add User" to "New User",
        "Pair Device" to "Add Device",
        "PlayStation 5" to "PlayStation 4",
        "PS5" to "PS4",
    )

    /** The height of the picture asked for: a PS4 sends H.264 only, and 1080p only a PS4 Pro */
    fun resolution(ctx: Context, ps5: Int): Int =
        if (ps4) ctx.getSharedPreferences("ps5", Context.MODE_PRIVATE).getInt("resolution_ps4", 720) else ps5

    /**
     * How a console is registered with, by the software it says it runs ("11508001"): a PS4 from 8.0, from 7.0, or older; not
     * found on the network (its address typed): 8.0 or later, as nearly every PS4 now is.
     */
    fun target(four: Boolean, version: String?): Target {
        if (!four) return Target.PS5_1
        val v = version?.trim()?.toIntOrNull() ?: return Target.PS4_10
        return if (v >= 8_000_000) Target.PS4_10 else if (v >= 7_000_000) Target.PS4_9 else Target.PS4_8
    }

    fun saved(ctx: Context): PsConsole? = saved(ctx.getSharedPreferences("ps5", Context.MODE_PRIVATE))

    fun saved(p: android.content.SharedPreferences): PsConsole? = p.getString(own("console"), null)?.let { PsConsole.fromJson(it) }

    fun save(ctx: Context, c: PsConsole?) {
        ctx.getSharedPreferences("ps5", Context.MODE_PRIVATE).edit().apply {
            if (c == null) remove(own("console")) else putString(own("console"), c.toJson())
        }.apply()
    }

    /** The PSN account ID from the sign-in (base64 of 8 bytes), kept for registering again. */
    fun accountId(ctx: Context): String = ctx.getSharedPreferences("ps5", Context.MODE_PRIVATE).getString("account_id", "") ?: ""

    fun saveAccountId(ctx: Context, id: String) {
        ctx.getSharedPreferences("ps5", Context.MODE_PRIVATE).edit().putString("account_id", id).apply()
    }

    /** names of the mobile data's (and tunnels') interfaces: not a home network */
    private fun mobileIf(n: String) = listOf("rmnet", "ccmni", "seth", "pdp", "clat", "v4-", "tun", "wwan", "dummy", "ppp", "ip6tnl", "sit", "p2p", "lo").any { n.startsWith(it) }

    /**
     * 0.4.73 (owner 2026-11-24: "players without a modem: the PS5 on the phone's hotspot, with or without internet"): the
     * broadcast address of each local network the phone is on - its Wi-Fi, or its own hotspot (ap0, swlan0, wlan1 …),
     * USB or Bluetooth tethering. With only the hotspot, Android sends 255.255.255.255 out on the mobile data (or
     * nowhere, with the data off), so the PS5 on the hotspot was never found.
     */
    fun lanBroadcasts(): List<java.net.InetAddress> = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !mobileIf(it.name) }
            .flatMap { it.interfaceAddresses }
            .filter { it.address is java.net.Inet4Address && it.address.isSiteLocalAddress }
            .mapNotNull { it.broadcast }
            .distinct()
    } catch (e: Exception) {
        emptyList()
    }

    /** The names of the local networks' interfaces the phone is on, its own hotspot's too. */
    fun lanInterfaces(): List<String> = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !mobileIf(it.name) && it.inetAddresses.toList().any { a -> a is java.net.Inet4Address && a.isSiteLocalAddress } }
            .map { it.name }
    } catch (e: Exception) {
        emptyList()
    }

    /**
     * Looks for PlayStations on the home network while open; [found] runs on chiaki's thread. 0.4.73: on
     * 255.255.255.255 and on each local network's own broadcast address (the phone's hotspot), the hosts merged.
     */
    fun discover(found: (List<DiscoveryHost>) -> Unit): List<DiscoveryService> {
        val seen = java.util.concurrent.ConcurrentHashMap<String, List<DiscoveryHost>>()
        val targets = (listOf<java.net.InetAddress>(java.net.InetAddress.getByAddress(byteArrayOf(-1, -1, -1, -1))) + lanBroadcasts()).distinct()
        return targets.mapNotNull { a ->
            try {
                DiscoveryService(DiscoveryServiceOptions(4U, 3U, 500U, InetSocketAddress(a, DISCOVERY_PORT))) { hosts ->
                    seen[a.hostAddress ?: ""] = hosts.filter { it.isPS5 != ps4 }
                    found(seen.values.flatten().distinctBy { it.hostAddr ?: it.hostId ?: "" })
                }
            } catch (e: CreateError) {
                Log.e(TAG, "discovery on $a failed: $e")
                null
            }
        }
    }

    /**
     * gamefa 0.6.5: the linked PS5 looked for on the network (blocking, at most 5 s), known by its own number (its MAC
     * address), never another PS5: it with its address now, and whether it is in rest mode; null when it doesn't answer.
     */
    fun findAgain(c: PsConsole): Pair<PsConsole, Boolean>? {
        val mac = c.mac.joinToString("") { "%02X".format(java.util.Locale.US, it) }
        val latch = java.util.concurrent.CountDownLatch(1)
        val got = java.util.concurrent.atomic.AtomicReference<DiscoveryHost?>()
        val services = discover { hosts ->
            hosts.firstOrNull { it.hostId?.uppercase()?.filter { x -> x.isLetterOrDigit() } == mac && !it.hostAddr.isNullOrEmpty() }?.let {
                got.set(it)
                latch.countDown()
            }
        }
        try {
            latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            services.forEach { it.dispose() }
        }
        val h = got.get() ?: return null
        return c.copy(host = h.hostAddr ?: c.host) to (h.state == DiscoveryHost.State.STANDBY)
    }

    /**
     * 0.6.43 (support #1473: "PS5 didn't answer" at every code; the phone's hotspot had given the PS5 a new address since it was
     * found): every PS5 that answers on the network now (blocking, at most [ms]; a moment longer after the first one).
     */
    fun look(ms: Long = 5000): List<DiscoveryHost> {
        val got = java.util.concurrent.atomic.AtomicReference<List<DiscoveryHost>>(emptyList())
        val latch = java.util.concurrent.CountDownLatch(1)
        val services = discover { hosts ->
            if (hosts.isNotEmpty()) {
                got.set(hosts)
                latch.countDown()
            }
        }
        try {
            if (latch.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS)) Thread.sleep(700)
        } finally {
            services.forEach { it.dispose() }
        }
        return got.get()
    }

    /**
     * Where the PS5 that was at [kept] (called [name]) answers now, of the ones [found] (address to name): the only one, or the
     * only one of its name; null when it is still there, none answered, or it can't be told which.
     */
    fun movedTo(found: List<Pair<String, String>>, kept: String, name: String): String? {
        val all = found.filter { it.first.isNotEmpty() }.distinctBy { it.first }
        if (all.isEmpty() || all.any { it.first == kept }) return null
        return (all.singleOrNull() ?: all.filter { name.isNotEmpty() && it.second == name }.singleOrNull())?.first
    }

    /** what the search after a failed link found, for the support report */
    fun noteLook(what: String) {
        linkLog.add(java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " looked again: " + what)
        while (linkLog.size > 8) linkLog.removeAt(0)
    }

    /** Wake a PS5 in rest mode. */
    fun wakeup(c: PsConsole) {
        val cred = c.credential ?: return
        DiscoveryService.wakeup(null, c.host, cred, !ps4)
    }

    /** How linking ended. */
    enum class LinkResult {
        LINKED,
        /** the PS5 answered but refused the PIN (wrong, or an old one: it changes each time Link Device opens) */
        WRONG_PIN,
        /** the PS5 isn't on its Link Device screen (closed, or timed out) */
        SCREEN_CLOSED,
        /** no PS5 answered at that address (off, another network, a wrong address) */
        NOT_FOUND,
        /** no PSN account ID, or the PS5 refused it */
        ACCOUNT,
        /** stopped by the app */
        CANCELED,
        /** something else (the log has it) */
        FAILED,
    }

    /**
     * 0.6.14 (support #1258 #1269 #1270 #1277 #1285: "the code does not work", nothing in the report but that): the last
     * linkings of this run, with the PS5's own reason code, for the support report. No PIN, key or account in it.
     */
    val linkLog = java.util.concurrent.CopyOnWriteArrayList<String>()

    /** the PS5's reason code in a linking's log ("0x80108b02"), or "" */
    fun reasonOf(log: List<String>): String = log.firstNotNullOfOrNull { Regex("0x80108b[0-9a-f]{2}").find(it.lowercase())?.value } ?: ""

    private fun note(r: LinkResult, log: List<String>) {
        val at = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        val found = log.any { "received search response" in it }
        linkLog.add("$at $r ${reasonOf(log)} ${word.lowercase()} ${if (found) "answered" else "no answer"}".replace("  ", " "))
        while (linkLog.size > 8) linkLog.removeAt(0)
    }

    /** An 8-digit PIN, as the PS5 shows it ("1234 5678"): its digits, or null. */
    fun pinOf(typed: String): Int? = psPinOf(typed)?.toInt()

    /** Why linking failed, from chiaki's log of it (its only event for a failure is "failed"). */
    fun failureOf(log: List<String>): LinkResult = when (psLinkFailure(log)) {
        PsLinkFailureKind.WRONG_PIN -> LinkResult.WRONG_PIN
        PsLinkFailureKind.ACCOUNT -> LinkResult.ACCOUNT
        PsLinkFailureKind.SCREEN_CLOSED -> LinkResult.SCREEN_CLOSED
        PsLinkFailureKind.NOT_FOUND -> LinkResult.NOT_FOUND
        PsLinkFailureKind.OTHER -> LinkResult.FAILED
    }

    /**
     * Register with the PS5 at [host], with the PSN account ID (base64) and the 8-digit PIN the PS5
     * shows (Settings, System, Remote Play, Link Device). [done] runs once, on chiaki's thread (or
     * at once, when linking can't start), with the console (LINKED) or why it failed; the caller
     * goes to the UI thread itself. Stop the Regist with stop() then dispose() (not on the UI thread:
     * dispose waits for chiaki's thread).
     */
    fun register(host: String, accountIdB64: String, pin: Int, version: String? = null, log: (String) -> Unit, done: (LinkResult, PsConsole?) -> Unit): Regist? {
        val id = try {
            Base64.getDecoder().decode(accountIdB64.trim())
        } catch (e: IllegalArgumentException) {
            null
        }
        if (id == null || id.size != RegistInfo.ACCOUNT_ID_SIZE) {
            log("bad account ID")
            done(LinkResult.FAILED, null)
            return null
        }
        val info = RegistInfo(target(ps4, version), host, false, null, id, pin)
        val lines = java.util.concurrent.CopyOnWriteArrayList<String>()
        val chiakiLog = ChiakiLog(ChiakiLog.Level.ALL.value and ChiakiLog.Level.VERBOSE.value.inv()) { level, text ->
            val line = ChiakiLog.formatLog(level, text)
            lines.add(line)
            log(line)
        }
        val once = java.util.concurrent.atomic.AtomicBoolean(false)
        fun finish(r: LinkResult, c: PsConsole?) {
            if (!once.get()) note(r, lines)
            if (once.compareAndSet(false, true)) done(r, c)
        }
        return try {
            Regist(info, chiakiLog) { ev ->
                when (ev) {
                    is RegistEventSuccess -> {
                        val h = ev.host
                        val console = try {
                            PsConsole(host, (h.serverNickname as String?) ?: "", h.serverMac, h.rpRegistKey, h.rpKey)
                        } catch (e: Exception) {
                            Log.e(TAG, "linked, but the answer is incomplete", e)
                            null
                        }
                        if (console != null) finish(LinkResult.LINKED, console) else finish(LinkResult.FAILED, null)
                    }
                    RegistEventCanceled -> finish(LinkResult.CANCELED, null)
                    RegistEventFailed -> finish(failureOf(lines), null)
                }
            }
        } catch (e: CreateError) {
            log("registration failed to start: $e")
            finish(LinkResult.FAILED, null)
            null
        }
    }
}
