package com.materialvpn.core.tunnel.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidPlatformInterfaceTest {
    @Test
    fun removesZoneFromScopedIPv6InterfaceAddress() {
        assertEquals(
            "fe80::8815:87ff:fed4:4981/64",
            formatInterfaceAddress("fe80::8815:87ff:fed4:4981%dummy0", 64),
        )
    }

    @Test
    fun leavesUnscopedAddressesUntouched() {
        assertEquals("192.168.1.2/24", formatInterfaceAddress("192.168.1.2", 24))
        assertEquals("2001:db8::1/128", formatInterfaceAddress("2001:db8::1", 128))
    }
}
