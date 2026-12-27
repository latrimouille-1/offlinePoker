package offlinepoker.server

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

object LocalAddresses {
    private val hotspotPrefixes = listOf("ap", "swlan", "softap", "wlan1", "wlan2", "wifi_br", "bridge")
    private val cellularPrefixes = listOf("rmnet", "ccmni", "pdp", "v4-rmnet", "tun", "ppp", "clat", "dummy")

    /** IPv4 addresses that other phones may reach this one at, with the hotspot's first. */
    fun list(): List<String> =
        localNetworks()
            .sortedBy { network -> if (hotspotPrefixes.any { network.name.startsWith(it) }) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }

    /** Known local networks: an address and the number of leading bits shared by its neighbours. */
    @Volatile
    private var neighbourhoods: List<Pair<ByteArray, Int>> = emptyList()

    /** True for this phone, and for devices on the same Wi-Fi network or hotspot. False for the Internet. */
    fun isNearby(remote: InetAddress): Boolean {
        if (remote.isLoopbackAddress) return true
        if (matches(remote)) return true
        // The hotspot may have been turned on since the last time.
        neighbourhoods = localNetworks().flatMap { it.interfaceAddresses }
            .map { it.address.address to it.networkPrefixLength.toInt() }
        return matches(remote)
    }

    private fun matches(remote: InetAddress) =
        neighbourhoods.any { (address, bits) -> sharesPrefix(remote.address, address, bits) }

    internal fun sharesPrefix(a: ByteArray, b: ByteArray, bits: Int) =
        a.size == b.size && bits > 0 && (0 until bits).all { bit ->
            val mask = 0x80 shr bit % 8
            a[bit / 8].toInt() and mask == b[bit / 8].toInt() and mask
        }

    /** Every active network except mobile data and VPNs. */
    private fun localNetworks(): List<NetworkInterface> =
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { network ->
            network.isUp && !network.isLoopback && cellularPrefixes.none { network.name.startsWith(it) }
        }
}
