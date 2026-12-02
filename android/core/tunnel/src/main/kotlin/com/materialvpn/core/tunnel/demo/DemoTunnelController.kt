package com.materialvpn.core.tunnel.demo

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.SettingsValidator
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.tunnel.ElapsedTimeClock
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelEvent
import com.materialvpn.core.domain.tunnel.TunnelFailure
import com.materialvpn.core.domain.tunnel.TunnelMode
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.core.domain.tunnel.TunnelStateMachine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Demo [TunnelController] for the frontend port. It walks the shared
 * [TunnelStateMachine] through `PREPARING -> CONNECTING -> CONNECTED` on fake
 * delays and back through `STOPPING -> DISCONNECTED` on stop. It never touches
 * sockets, `VpnService`, tun interfaces, notifications, or permissions, and it
 * never returns [TunnelStartResult.NeedsVpnConsent] (reserved for the future
 * Android backend). Nothing is routed: the connection is simulated and the UI
 * must keep labeling it as a demo.
 *
 * Transitions and session replacement are serialized behind a monitor lock, and
 * every acting start/stop/reset bumps a generation token. Pending work checks
 * the token after every suspension and ignores stale results from superseded
 * operations, so duplicate or racing taps converge on a safe state.
 */
class DemoTunnelController(
    private val clock: ElapsedTimeClock,
    private val sessionIdGenerator: () -> String = { UUID.randomUUID().toString() },
    private val timings: Timings = Timings(),
) : TunnelController {
    /**
     * Simulated transition delays, matching the demo contract. Tests override
     * them or rely on virtual time instead of waiting on a real clock.
     */
    data class Timings(
        val prepareMillis: Long = 600,
        val connectMillis: Long = 400,
        val stopMillis: Long = 150,
    )

    /**
     * Test-only seams for exercising `ERROR` and `REVOKED` handling. They stay
     * null in normal use, so the demo never fails or revokes spontaneously.
     */
    var failureHook: (() -> TunnelFailure?)? = null
    var revocationHook: (() -> Unit)? = null

    override val mode: TunnelMode = TunnelMode.DEMO

    private val lock = Any()

    /** Guarded by [lock]. Incremented by every acting start/stop/reset. */
    private var generation = 0L

    private val _state = MutableStateFlow(TunnelState.DISCONNECTED)
    override val state: StateFlow<TunnelState> = _state.asStateFlow()

    private val _session = MutableStateFlow<TunnelSession?>(null)
    override val session: StateFlow<TunnelSession?> = _session.asStateFlow()

    override suspend fun start(
        profile: VlessProfile,
        settings: AppSettings,
    ): TunnelStartResult {
        if (!SettingsValidator.validate(settings)) {
            return TunnelStartResult.Failed(TunnelFailure.INVALID_SETTINGS)
        }
        val token: Long =
            synchronized(lock) {
                when (_state.value) {
                    TunnelState.ERROR,
                    TunnelState.REVOKED,
                    -> return TunnelStartResult.Failed(TunnelFailure.UNKNOWN)

                    TunnelState.STOPPING -> return TunnelStartResult.Failed(TunnelFailure.CANCELLED)

                    TunnelState.PREPARING,
                    TunnelState.CONNECTING,
                    TunnelState.CONNECTED,
                    TunnelState.RECONNECTING,
                    -> return TunnelStartResult.Started

                    TunnelState.DISCONNECTED -> Unit
                }
                generation += 1
                applyEvent(TunnelEvent.START)
                failureHook?.invoke()?.let { failure ->
                    applyEvent(TunnelEvent.FAILED)
                    return TunnelStartResult.Failed(failure)
                }
                if (revocationHook != null) {
                    revocationHook?.invoke()
                    applyEvent(TunnelEvent.REVOKED)
                    return TunnelStartResult.Failed(TunnelFailure.UNKNOWN)
                }
                generation
            }
        try {
            delay(timings.prepareMillis)
            var stale = false
            synchronized(lock) {
                stale = generation != token
                if (!stale) {
                    applyEvent(TunnelEvent.PREPARED)
                }
            }
            if (stale) {
                return TunnelStartResult.Failed(TunnelFailure.CANCELLED)
            }
            delay(timings.connectMillis)
            var connected = false
            synchronized(lock) {
                stale = generation != token
                if (!stale) {
                    applyEvent(TunnelEvent.CORE_CONNECTED)
                    _session.value =
                        TunnelSession(
                            sessionId = sessionIdGenerator(),
                            profileId = ProfileId(profile.name),
                            startedAtElapsedRealtime = clock.elapsedRealtime(),
                        )
                    connected = true
                }
            }
            return if (stale || !connected) {
                TunnelStartResult.Failed(TunnelFailure.CANCELLED)
            } else {
                TunnelStartResult.Started
            }
        } catch (cancellation: CancellationException) {
            abandonStart(token)
            throw cancellation
        }
    }

    override suspend fun stop() {
        val token: Long =
            synchronized(lock) {
                when (_state.value) {
                    TunnelState.PREPARING,
                    TunnelState.CONNECTING,
                    TunnelState.CONNECTED,
                    TunnelState.RECONNECTING,
                    -> {
                        generation += 1
                        applyEvent(TunnelEvent.DISCONNECT)
                        generation
                    }

                    // Duplicate stop during STOPPING is idempotent; idle/error states have nothing to stop.
                    else -> return
                }
            }
        try {
            delay(timings.stopMillis)
        } catch (cancellation: CancellationException) {
            finishStop(token)
            throw cancellation
        }
        finishStop(token)
    }

    override fun reset() {
        synchronized(lock) {
            if (_state.value == TunnelState.ERROR || _state.value == TunnelState.REVOKED) {
                generation += 1
                applyEvent(TunnelEvent.RESET)
                _session.value = null
            }
        }
    }

    /**
     * Caller cancellation mid-start must restore a safe non-connected state, but
     * only while this start still owns the state machine.
     */
    private suspend fun abandonStart(token: Long) {
        withContext(NonCancellable) {
            synchronized(lock) {
                if (generation == token) {
                    applyEvent(TunnelEvent.DISCONNECT)
                    applyEvent(TunnelEvent.STOPPED)
                    _session.value = null
                }
            }
        }
    }

    private suspend fun finishStop(token: Long) {
        withContext(NonCancellable) {
            synchronized(lock) {
                if (generation == token) {
                    applyEvent(TunnelEvent.STOPPED)
                    _session.value = null
                }
            }
        }
    }

    /** Caller must hold [lock]. Publishes only transitions the shared machine accepts. */
    private fun applyEvent(event: TunnelEvent) {
        val transition = TunnelStateMachine.transition(_state.value, event)
        if (transition.accepted) {
            _state.value = transition.state
        }
    }
}
