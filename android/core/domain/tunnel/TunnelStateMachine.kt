package com.materialvpn.core.domain.tunnel

enum class TunnelEvent {
    START,
    PREPARED,
    CORE_CONNECTED,
    CONNECTION_LOST,
    RETRY,
    FAILED,
    DISCONNECT,
    REVOKED,
    STOPPED,
    RESET,
}

data class TunnelTransition(
    val previous: TunnelState,
    val state: TunnelState,
    val accepted: Boolean,
) {
    val changed: Boolean
        get() = previous != state
}

/**
 * Pure transition rules. The service must serialize calls and remain the only owner that
 * publishes the returned state; duplicate or stale events are ignored deterministically.
 */
object TunnelStateMachine {
    fun transition(current: TunnelState, event: TunnelEvent): TunnelTransition {
        val next = when (current) {
            TunnelState.DISCONNECTED -> when (event) {
                TunnelEvent.START -> TunnelState.PREPARING
                else -> current
            }
            TunnelState.PREPARING -> when (event) {
                TunnelEvent.PREPARED -> TunnelState.CONNECTING
                TunnelEvent.FAILED -> TunnelState.ERROR
                TunnelEvent.DISCONNECT -> TunnelState.STOPPING
                TunnelEvent.REVOKED -> TunnelState.REVOKED
                else -> current
            }
            TunnelState.CONNECTING -> when (event) {
                TunnelEvent.CORE_CONNECTED -> TunnelState.CONNECTED
                TunnelEvent.CONNECTION_LOST -> TunnelState.RECONNECTING
                TunnelEvent.FAILED -> TunnelState.ERROR
                TunnelEvent.DISCONNECT -> TunnelState.STOPPING
                TunnelEvent.REVOKED -> TunnelState.REVOKED
                else -> current
            }
            TunnelState.CONNECTED -> when (event) {
                TunnelEvent.CONNECTION_LOST -> TunnelState.RECONNECTING
                TunnelEvent.DISCONNECT -> TunnelState.STOPPING
                // An external stop (notification Disconnect, engine-requested
                // stop) finalizes the session without the controller having
                // walked into STOPPING first.
                TunnelEvent.STOPPED -> TunnelState.DISCONNECTED
                TunnelEvent.REVOKED -> TunnelState.REVOKED
                else -> current
            }
            TunnelState.RECONNECTING -> when (event) {
                TunnelEvent.CORE_CONNECTED -> TunnelState.CONNECTED
                TunnelEvent.RETRY -> TunnelState.CONNECTING
                TunnelEvent.CONNECTION_LOST -> TunnelState.RECONNECTING
                TunnelEvent.FAILED -> TunnelState.ERROR
                TunnelEvent.DISCONNECT -> TunnelState.STOPPING
                TunnelEvent.STOPPED -> TunnelState.DISCONNECTED
                TunnelEvent.REVOKED -> TunnelState.REVOKED
                else -> current
            }
            TunnelState.STOPPING -> when (event) {
                TunnelEvent.STOPPED -> TunnelState.DISCONNECTED
                TunnelEvent.DISCONNECT -> TunnelState.STOPPING
                TunnelEvent.REVOKED -> TunnelState.REVOKED
                else -> current
            }
            TunnelState.ERROR -> when (event) {
                TunnelEvent.RESET -> TunnelState.DISCONNECTED
                TunnelEvent.DISCONNECT -> TunnelState.STOPPING
                else -> current
            }
            TunnelState.REVOKED -> when (event) {
                TunnelEvent.RESET -> TunnelState.DISCONNECTED
                else -> current
            }
        }
        val recognized = next != current || event.isIdempotentFor(current)
        return TunnelTransition(previous = current, state = next, accepted = recognized)
    }

    private fun TunnelEvent.isIdempotentFor(state: TunnelState): Boolean = when (state) {
        TunnelState.RECONNECTING -> this == TunnelEvent.CONNECTION_LOST
        TunnelState.STOPPING -> this == TunnelEvent.DISCONNECT
        else -> false
    }
}
