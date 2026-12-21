package offlinepoker.server

import java.net.Inet4Address
import java.net.NetworkInterface

object LocalAddresses {
    private val hotspotPrefixes = listOf("ap", "swlan", "softap", "wlan1", "wlan2", "wifi_br", "bridge")
    private val cellularPrefixes = listOf("rmnet", "ccmni", "pdp", "v4-rmnet", "tun", "ppp", "clat", "dummy")

    /** IPv4 addresses that other phones may reach this one at, with the hotspot's first. */
    fun list(): List<String> =
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { network ->
                network.isUp && !network.isLoopback && cellularPrefixes.none { network.name.startsWith(it) }
            }
            .sortedBy { network -> if (hotspotPrefixes.any { network.name.startsWith(it) }) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
}
