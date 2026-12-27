package offlinepoker

import offlinepoker.server.LocalAddresses
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalAddressesTest {
    private fun bytes(address: String) = InetAddress.getByName(address).address

    @Test
    fun comparesNetworkPrefixes() {
        fun same(a: String, b: String, bits: Int) = LocalAddresses.sharesPrefix(bytes(a), bytes(b), bits)
        assertTrue(same("192.168.43.7", "192.168.43.1", 24))
        assertFalse(same("192.168.44.7", "192.168.43.1", 24))
        assertTrue(same("172.20.10.14", "172.20.10.1", 28))
        assertFalse(same("172.20.10.17", "172.20.10.1", 28))
        assertTrue(same("fe80::1", "fe80::2", 64))
        assertFalse(same("2001:db8::1", "fe80::2", 64))
        assertFalse(same("fe80::1", "192.168.43.1", 24))
    }

    @Test
    fun onlyNeighboursAreNearby() {
        assertEquals(true, LocalAddresses.isNearby(InetAddress.getByName("127.0.0.1")))
        assertFalse(LocalAddresses.isNearby(InetAddress.getByName("8.8.8.8")))
        assertFalse(LocalAddresses.isNearby(InetAddress.getByName("2001:4860:4860::8888")))
    }
}
