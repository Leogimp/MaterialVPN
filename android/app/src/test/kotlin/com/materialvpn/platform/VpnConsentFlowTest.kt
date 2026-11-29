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
        var reported: Boolean? = null

        flow.launch(Intent("test")) { reported = it }

        assertEquals(false, reported)
        assertFalse(flow.isPending)
    }

    @Test
    fun armedLauncherReceivesIntentAndRoutesResultOnce() {
        val flow = VpnConsentFlow()
        val launched = mutableListOf<Intent>()
        flow.attachLauncher { launched += it }
        var reported: Boolean? = null

        val intent = Intent("android.net.VpnService")
        flow.launch(intent) { reported = it }

        assertEquals(listOf(intent), launched)
        assertTrue(flow.isPending)
        assertTrue(reported == null)

        flow.onLauncherResult(true)

        assertEquals(true, reported)
        assertFalse(flow.isPending)

        // A stale duplicate result must not re-deliver.
        flow.onLauncherResult(false)
        assertEquals(true, reported)
    }

    @Test
    fun launcherResultOnTheSecondAttemptIsDeliveredToTheCurrentCaller() {
        val flow = VpnConsentFlow()
        val results = mutableListOf<Boolean>()
        flow.attachLauncher { }

        flow.launch(Intent("test")) { results += it }
        flow.onLauncherResult(false)
        flow.launch(Intent("test")) { results += it }
        flow.onLauncherResult(true)

        assertEquals(listOf(false, true), results)
    }
}
