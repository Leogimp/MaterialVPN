package com.materialvpn.platform

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnConsentFlowTest {
    @Test
    fun launchWithoutArmedLauncherReportsDenied() {
        val flow = VpnConsentFlow()
        var reported: VpnConsentResult? = null

        flow.launch(Intent("test")) { reported = it }

        assertEquals(VpnConsentResult.Denied, reported)
        assertFalse(flow.isPending)
    }

    @Test
    fun armedLauncherReceivesIntentAndRoutesResultOnce() {
        val flow = VpnConsentFlow()
        val launched = mutableListOf<Intent>()
        flow.attachLauncher { launched += it }
        var reported: VpnConsentResult? = null

        val intent = Intent("android.net.VpnService")
        flow.launch(intent) { reported = it }

        assertEquals(listOf(intent), launched)
        assertTrue(flow.isPending)
        assertEquals(null, reported)

        flow.onLauncherResult(true)

        assertEquals(VpnConsentResult.Granted, reported)
        assertFalse(flow.isPending)

        flow.onLauncherResult(false)
        assertEquals(VpnConsentResult.Granted, reported)
    }

    @Test
    fun launcherResultOnTheSecondAttemptIsDeliveredToTheCurrentCaller() {
        val flow = VpnConsentFlow()
        val results = mutableListOf<VpnConsentResult>()
        flow.attachLauncher { }

        flow.launch(Intent("test")) { results += it }
        flow.onLauncherResult(false)
        flow.launch(Intent("test")) { results += it }
        flow.onLauncherResult(true)

        assertEquals(listOf(VpnConsentResult.Denied, VpnConsentResult.Granted), results)
    }

    @Test
    fun canceledConsentReportsTheAlwaysOnVpnBlocker() {
        val blocker = AlwaysOnVpnApp("com.v2ray.ang", "v2rayNG")
        val flow = VpnConsentFlow(alwaysOnVpnAppProvider = { blocker })
        flow.attachLauncher { }
        var reported: VpnConsentResult? = null

        flow.launch(Intent("test")) { reported = it }
        flow.onLauncherResult(false)

        assertEquals(VpnConsentResult.BlockedByAlwaysOn(blocker), reported)
    }

    @Test
    fun grantedConsentDoesNotReadTheAlwaysOnVpnSetting() {
        var reads = 0
        val flow =
            VpnConsentFlow(
                alwaysOnVpnAppProvider = {
                    reads += 1
                    AlwaysOnVpnApp("com.v2ray.ang", "v2rayNG")
                },
            )
        flow.attachLauncher { }
        var reported: VpnConsentResult? = null

        flow.launch(Intent("test")) { reported = it }
        flow.onLauncherResult(true)

        assertEquals(VpnConsentResult.Granted, reported)
        assertEquals(0, reads)
    }
}
