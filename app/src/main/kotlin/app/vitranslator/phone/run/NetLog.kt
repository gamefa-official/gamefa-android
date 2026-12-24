package app.vitranslator.phone.run

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper

/**
 * (F223, support #1557: "each time it starts translating my internet is cut": the report only said that nothing could be
 * reached.) When the phone's own network came and went, with the Wi-Fi's strength just before, for the support report:
 * a weak Wi-Fi, a modem that let the phone go and a VPN look different here. No network names, no addresses.
 */
object NetLog {
    private const val KEEP = 24
    private val lines = ArrayDeque<String>()
    private var last = ""
    @Volatile private var wifi: WifiManager? = null

    /** once, at the app's start; a phone that refuses it goes on without this log */
    fun start(ctx: Context) {
        try {
            val app = ctx.applicationContext
            wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) = add("LOST" + radio(), "lost")
                override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
                    val k = kind(c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI), c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                        c.hasTransport(NetworkCapabilities.TRANSPORT_VPN), c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
                    val net = if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "internet" else "NO internet"
                    add("$k, $net" + if (k.startsWith("wifi")) radio() else "", "$network $k $net")
                }
                override fun onLinkPropertiesChanged(network: Network, p: LinkProperties) = Unit
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            add("? " + e.javaClass.simpleName, "?")
        }
    }

    internal fun kind(wifi: Boolean, cell: Boolean, vpn: Boolean, wire: Boolean): String =
        listOfNotNull("wifi".takeIf { wifi }, "sim".takeIf { cell }, "cable".takeIf { wire }, "VPN".takeIf { vpn }).joinToString("+").ifEmpty { "other" }

    /** the Wi-Fi as the phone last saw it: strength, band, speed (none without Wi-Fi) */
    @Suppress("DEPRECATION")
    private fun radio(): String = try {
        val i = wifi?.connectionInfo
        if (i == null || i.rssi <= -127) "" else radio(i.rssi, i.frequency, i.linkSpeed)
    } catch (_: Exception) {
        ""
    }

    internal fun radio(rssi: Int, mhz: Int, mbps: Int): String =
        ", ${rssi}dBm${if (rssi <= -75) " WEAK" else ""} ${when { mhz >= 5925 -> "6GHz"; mhz >= 4900 -> "5GHz"; else -> "2.4GHz" }} ${mbps}Mbps"

    /** a new line only when something changed ([same]: what makes two of them the same) */
    @Synchronized internal fun add(text: String, same: String, at: String = clock()) {
        if (same == last) return
        last = same
        lines.addLast("$at $text")
        while (lines.size > KEEP) lines.removeFirst()
    }

    private fun clock() = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

    @Synchronized fun text(): String = lines.joinToString(" | ").ifEmpty { "-" } + " | now" + radio().ifEmpty { ", no Wi-Fi" }

    @Synchronized internal fun clear() { lines.clear(); last = "" }
}
