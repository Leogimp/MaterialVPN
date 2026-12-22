package com.materialvpn.core.domain.tunnel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunnelStateMachineTest {
    @Test
    fun normalLifecycleFollowsDeterministicPath() {
        var state = TunnelState.DISCONNECTED
        val path =
            listOf(
                TunnelEvent.START to TunnelState.PREPARING,
                TunnelEvent.PREPARED to TunnelState.CONNECTING,
                TunnelEvent.CORE_CONNECTED to TunnelState.CONNECTED,
                TunnelEvent.DISCONNECT to TunnelState.STOPPING,
                TunnelEvent.STOPPED to TunnelState.DISCONNECTED,
            )
        for ((event, expected) in path) {
            val transition = TunnelStateMachine.transition(state, event)
            assertTrue(transition.accepted)
            assertTrue(transition.changed)
            assertEquals(expected, transition.state)
            state = transition.state
        }
    }

    @Test
    fun connectedCanRecoverDirectlyAfterConnectionLoss() {
        val transition = TunnelStateMachine.transition(TunnelState.CONNECTED, TunnelEvent.CONNECTION_LOST)
        assertEquals(TunnelState.RECONNECTING, transition.state)
        assertEquals(
            TunnelState.CONNECTED,
            TunnelStateMachine.transition(transition.state, TunnelEvent.CORE_CONNECTED).state,
        )
    }

    @Test
    fun reconnectingCanReturnThroughConnecting() {
        val retry = TunnelStateMachine.transition(TunnelState.RECONNECTING, TunnelEvent.RETRY)
        assertEquals(TunnelState.CONNECTING, retry.state)
        assertEquals(
            TunnelState.CONNECTED,
            TunnelStateMachine.transition(retry.state, TunnelEvent.CORE_CONNECTED).state,
        )
    }

    @Test
    fun connectionLossWhileConnectingEntersReconnecting() {
        assertEquals(
            TunnelState.RECONNECTING,
            TunnelStateMachine.transition(TunnelState.CONNECTING, TunnelEvent.CONNECTION_LOST).state,
        )
    }

    @Test
    fun failureMovesToErrorAndRequiresReset() {
        val failed = TunnelStateMachine.transition(TunnelState.CONNECTING, TunnelEvent.FAILED)
        assertEquals(TunnelState.ERROR, failed.state)
        assertFalse(TunnelStateMachine.transition(failed.state, TunnelEvent.START).accepted)
        assertEquals(
            TunnelState.DISCONNECTED,
            TunnelStateMachine.transition(failed.state, TunnelEvent.RESET).state,
        )
    }

    @Test
    fun everyActiveStateCanStop() {
        val active =
            listOf(
                TunnelState.PREPARING,
                TunnelState.CONNECTING,
                TunnelState.CONNECTED,
                TunnelState.RECONNECTING,
            )
        for (state in active) {
            assertEquals(
                TunnelState.STOPPING,
                TunnelStateMachine.transition(state, TunnelEvent.DISCONNECT).state,
            )
        }
    }

    @Test
    fun everyActiveStateCanBeRevokedAndThenReset() {
        val active =
            listOf(
                TunnelState.PREPARING,
                TunnelState.CONNECTING,
                TunnelState.CONNECTED,
                TunnelState.RECONNECTING,
            )
        for (state in active) {
            val revoked = TunnelStateMachine.transition(state, TunnelEvent.REVOKED)
            assertEquals(TunnelState.REVOKED, revoked.state)
            assertEquals(
                TunnelState.DISCONNECTED,
                TunnelStateMachine.transition(revoked.state, TunnelEvent.RESET).state,
            )
        }
    }

    @Test
    fun stoppingOnlyFinishesOnStoppedEvent() {
        assertEquals(
            TunnelState.DISCONNECTED,
            TunnelStateMachine.transition(TunnelState.STOPPING, TunnelEvent.STOPPED).state,
        )
        assertFalse(TunnelStateMachine.transition(TunnelState.STOPPING, TunnelEvent.CORE_CONNECTED).accepted)
    }

    @Test
    fun externalStopWhileActiveLandsDisconnected() {
        // The service can stop without the controller initiating it (notification
        // Disconnect, engine-requested stop); the state machine must finalize.
        assertEquals(
            TunnelState.DISCONNECTED,
            TunnelStateMachine.transition(TunnelState.CONNECTED, TunnelEvent.STOPPED).state,
        )
        assertEquals(
            TunnelState.DISCONNECTED,
            TunnelStateMachine.transition(TunnelState.RECONNECTING, TunnelEvent.STOPPED).state,
        )
    }

    @Test
    fun staleAndIllegalEventsAreIgnored() {
        val cases =
            listOf(
                TunnelState.CONNECTED to TunnelEvent.PREPARED,
                TunnelState.DISCONNECTED to TunnelEvent.STOPPED,
                TunnelState.ERROR to TunnelEvent.START,
                TunnelState.REVOKED to TunnelEvent.START,
            )
        for ((state, event) in cases) {
            val transition = TunnelStateMachine.transition(state, event)
            assertFalse(transition.accepted)
            assertFalse(transition.changed)
            assertEquals(state, transition.state)
        }
    }

    @Test
    fun duplicateActiveEventsAreAcceptedIdempotently() {
        val disconnect = TunnelStateMachine.transition(TunnelState.STOPPING, TunnelEvent.DISCONNECT)
        assertTrue(disconnect.accepted)
        assertFalse(disconnect.changed)
        assertEquals(TunnelState.STOPPING, disconnect.state)

        val lost = TunnelStateMachine.transition(TunnelState.RECONNECTING, TunnelEvent.CONNECTION_LOST)
        assertTrue(lost.accepted)
        assertFalse(lost.changed)
        assertEquals(TunnelState.RECONNECTING, lost.state)
    }

    @Test
    fun sameInputsAlwaysProduceSameTransition() {
        val first = TunnelStateMachine.transition(TunnelState.CONNECTED, TunnelEvent.CONNECTION_LOST)
        repeat(20) {
            assertEquals(first, TunnelStateMachine.transition(TunnelState.CONNECTED, TunnelEvent.CONNECTION_LOST))
        }
    }
}
