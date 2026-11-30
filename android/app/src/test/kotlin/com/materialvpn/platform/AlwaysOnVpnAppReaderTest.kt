package com.materialvpn.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlwaysOnVpnAppReaderTest {
    private var alwaysOnPackage: String? = null
    private val appLabels = mutableMapOf<String, String?>()

    private val reader =
        AlwaysOnVpnAppReader(
            currentPackageName = "com.materialvpn",
            readAlwaysOnPackageName = { alwaysOnPackage },
            readAppLabel = { appLabels[it] },
        )

    @Test
    fun missingSettingReportsNoBlocker() {
        assertNull(reader.read())
    }

    @Test
    fun blankSettingReportsNoBlocker() {
        alwaysOnPackage = "   "

        assertNull(reader.read())
    }

    @Test
    fun currentPackageIsNotABlocker() {
        alwaysOnPackage = "com.materialvpn"

        assertNull(reader.read())
    }

    @Test
    fun otherPackageUsesItsResolvedLabel() {
        alwaysOnPackage = "com.v2ray.ang"
        appLabels["com.v2ray.ang"] = "v2rayNG"

        assertEquals(AlwaysOnVpnApp("com.v2ray.ang", "v2rayNG"), reader.read())
    }

    @Test
    fun missingLabelFallsBackToThePackageName() {
        alwaysOnPackage = "com.example.vpn"

        assertEquals(AlwaysOnVpnApp("com.example.vpn", "com.example.vpn"), reader.read())
    }

    @Test
    fun blankLabelFallsBackToThePackageName() {
        alwaysOnPackage = "com.example.vpn"
        appLabels["com.example.vpn"] = "   "

        assertEquals(AlwaysOnVpnApp("com.example.vpn", "com.example.vpn"), reader.read())
    }
}
