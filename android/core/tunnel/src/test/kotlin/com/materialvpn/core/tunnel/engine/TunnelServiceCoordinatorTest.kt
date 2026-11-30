package com.materialvpn.core.tunnel.engine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TunnelServiceCoordinatorTest {
    @Test
    fun identicalFailuresAreDeliveredSeparately() =
        runTest {
            val received = mutableListOf<TunnelServiceCoordinator.ServiceEvent>()
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    TunnelServiceCoordinator.events.take(2).toList(received)
                }
            val failure = TunnelServiceCoordinator.ServiceEvent.Failed("engine failed to start")

            TunnelServiceCoordinator.publish(failure)
            TunnelServiceCoordinator.publish(failure)
            advanceUntilIdle()

            assertEquals(listOf(failure, failure), received)
            collector.cancel()
        }
}
