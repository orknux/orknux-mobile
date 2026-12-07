package io.mszymanski.orknux.mobile.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class LocalNetworkTest {
    private fun local(address: String) = LocalNetwork.isLocalAddress(InetAddress.getByName(address))

    @Test
    fun privateAndLinkLocalAddressesAreTheLocalNetwork() {
        listOf("192.168.0.190", "10.0.2.2", "172.16.4.1", "172.31.255.254", "169.254.1.1", "fe80::1", "fd12:3456::1")
            .forEach { assertTrue(it, local(it)) }
    }

    /** Loopback is the phone itself, which `adb reverse` reaches without the permission. */
    @Test
    fun publicAndLoopbackAddressesAreNot() {
        listOf("8.8.8.8", "172.32.0.1", "127.0.0.1", "::1", "2001:db8::1").forEach { assertFalse(it, local(it)) }
    }

    @Test
    fun aDotLocalNameIsLocalWithoutBeingLookedUp() = runTest {
        assertTrue(LocalNetwork.isLocal("orknux.local"))
        assertTrue(LocalNetwork.isLocal("192.168.0.190"))
    }
}
