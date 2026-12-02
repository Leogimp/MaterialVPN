package com.materialvpn.core.tunnel.engine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Debounce discipline of the network monitor and the coordinator reset seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class TunnelNetworkMonitorTest {
    private var resets = 0

    @Before
    fun resetCounters() {
        resets = 0
        TunnelServiceCoordinator.registerNetworkResetHook(null)
    }

    @After
    fun clearHook() {
        TunnelServiceCoordinator.registerNetworkResetHook(null)
    }

    @Test
    fun burstsOfNetworkEventsCollapseIntoOneDebouncedReset() =
        runTest {
            val monitor = createMonitor()
            monitor.onNetworkEvent()
            advanceTimeBy(1_000)
            monitor.onNetworkEvent()
            assertEquals(0, resets)
            // The second event restarted the debounce: nothing fires at the
            // first deadline.
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(0, resets)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(1, resets)
        }

    @Test
    fun stopDropsThePendingReset() =
        runTest {
            val monitor = createMonitor()
            monitor.onNetworkEvent()
            monitor.stop()
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(0, resets)
        }

    @Test
    fun requestNetworkResetInvokesTheHookOnlyWhenRegistered() {
        TunnelServiceCoordinator.requestNetworkReset()
        val hookResets = mutableListOf<Int>()
        TunnelServiceCoordinator.registerNetworkResetHook { hookResets.add(1) }
        TunnelServiceCoordinator.requestNetworkReset()
        TunnelServiceCoordinator.registerNetworkResetHook(null)
        TunnelServiceCoordinator.requestNetworkReset()
        assertEquals(listOf(1), hookResets)
    }

    private fun TestScope.createMonitor(): TunnelNetworkMonitor =
        TunnelNetworkMonitor(
            scope = backgroundScope,
            debounceMillis = 2_000,
            onRequestReset = { resets += 1 },
        )
}
