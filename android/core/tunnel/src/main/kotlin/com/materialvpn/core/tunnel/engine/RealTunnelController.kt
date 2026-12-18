package com.materialvpn.core.tunnel.engine

import android.content.Context
import android.content.Intent
import android.net.VpnService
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.security.SecureRandom
import java.util.UUID

/**
 * Real [TunnelController] (`TunnelMode.REAL`), the Android counterpart of the
 * Windows core controller. The state machine, generation-token discipline and
 * serialization rules are identical to
 * [com.materialvpn.core.tunnel.demo.DemoTunnelController]; the difference is
 * that the work happens in [TunnelVpnService]:
 *
 * 1. `PREPARING` — settings validation and the `VpnService.prepare()` consent
 *    check. A missing consent returns [TunnelStartResult.NeedsVpnConsent] and
 *    the controller reverts to `DISCONNECTED`, so the retry after the user
 *    grants consent works without any extra reset.
 * 2. The service establishes the tun interface, starts the sing-box engine
 *    (libbox) with the generated config and probes the Clash API for
 *    readiness — mirroring the Windows readiness probe (20×500 ms).
 * 3. `CONNECTED` — the session is published on the service's Connected event;
 *    traffic counters come from [EngineStatsSource] over the same Clash API.
 *
 * Secrets (profile credentials, Clash secret) live only in the coordinator's
 * memory and are never published through state, events, or logs.
 */
class RealTunnelController(
    private val clock: ElapsedTimeClock,
    private val scope: CoroutineScope,
    private val sessionIdGenerator: () -> String = { UUID.randomUUID().toString() },
    private val permissionGate: VpnPermissionGate,
    private val serviceLauncher: ServiceLauncher,
    private val hasEngine: Boolean = LibboxEngine.isAvailable(),
    private val stopTimeoutMillis: Long = STOP_TIMEOUT_MILLIS,
    private val startupTimeoutMillis: Long = STARTUP_TIMEOUT_MILLIS,
) : TunnelController {
    override val mode: TunnelMode = TunnelMode.REAL

    /** False when the sing-box engine (libbox) is not bundled with the build. */
    val engineAvailable: Boolean = hasEngine

    private val lock = Any()

    /** Guarded by [lock]. Incremented by every acting start/stop/reset. */
    private var generation = 0L

    /** Guarded by [lock]. Session id of the start that currently owns the tunnel. */
    private var activeSessionId: String? = null

    /** Guarded by [lock]. Profile name of the start that currently owns the tunnel. */
    private var activeProfileName: String? = null

    /** Guarded by [lock]. Completed when the service confirms a stop. */
    private var stopSignal: CompletableDeferred<Unit>? = null

    private val _state = MutableStateFlow(TunnelState.DISCONNECTED)
    override val state: StateFlow<TunnelState> = _state.asStateFlow()

    private val _session = MutableStateFlow<TunnelSession?>(null)
    override val session: StateFlow<TunnelSession?> = _session.asStateFlow()

    /**
     * Last failure signal, published alongside the state transitions for
     * observers that must not compete for [TunnelServiceCoordinator.events]
     * (a single-consumer channel owned by the controller's collector).
     */
    private val _lastFailure = MutableStateFlow<TunnelFailureSignal?>(null)
    val lastFailure: StateFlow<TunnelFailureSignal?> = _lastFailure.asStateFlow()

    private var collectorStarted = false

    init {
        // Start listening immediately, not on the first start(): the
        // notification's Connect action can bring a session up without the
        // controller initiating anything, and that session must be adopted.
        ensureCollector()
    }

    /** Listen for service events once, on the injected scope. */
    private fun ensureCollector() {
        synchronized(lock) {
            if (collectorStarted) return
            collectorStarted = true
            scope.launch {
                TunnelServiceCoordinator.events.collect { event -> onServiceEvent(event) }
            }
        }
    }

    @Volatile
    private var pendingConsentIntent: Intent? = null

    /**
     * The system consent intent from the most recent [start] that returned
     * [TunnelStartResult.NeedsVpnConsent], consumed once by the UI launcher.
     */
    fun consumeConsentIntent(): Intent? {
        val intent = pendingConsentIntent
        pendingConsentIntent = null
        return intent
    }

    override suspend fun start(
        profile: VlessProfile,
        settings: AppSettings,
    ): TunnelStartResult {
        ensureCollector()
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
                if (!hasEngine) {
                    applyEvent(TunnelEvent.START)
                    applyEvent(TunnelEvent.FAILED)
                    _lastFailure.value = TunnelFailureSignal(detail = "engine not bundled", cause = null)
                    return TunnelStartResult.Failed(TunnelFailure.ENGINE_FAILURE)
                }
                generation += 1
                applyEvent(TunnelEvent.START)
                generation
            }
        try {
            // The consent check runs off the caller's dispatcher: it is a
            // blocking binder call into the system server.
            val consentIntent =
                withContext(Dispatchers.IO) {
                    permissionGate.prepare()
                }
            if (consentIntent != null) {
                // Nothing was started; go back to DISCONNECTED so the retry
                // after the grant is a plain start.
                pendingConsentIntent = consentIntent
                abandonStart(token)
                return TunnelStartResult.NeedsVpnConsent
            }
            val sessionId = sessionIdGenerator()
            val secret = newClashSecret()
            TunnelServiceCoordinator.pendingRequest =
                TunnelServiceCoordinator.StartRequest(
                    sessionId = sessionId,
                    profile = profile,
                    settings = settings,
                    clashApiEndpoint = CLASH_API_ENDPOINT,
                    clashApiSecret = secret,
                )
            TunnelServiceCoordinator.clearClashClient()
            synchronized(lock) {
                activeSessionId = sessionId
                activeProfileName = profile.name.ifEmpty { profile.host }
            }
            serviceLauncher.launch(TunnelVpnService.ACTION_CONNECT)
            scheduleStartupTimeout(token)
            // The service reports readiness asynchronously; the Connected
            // event publishes the session and moves the state to CONNECTED.
            return TunnelStartResult.Started
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            abandonStart(token)
            throw cancellation
        } catch (failure: Exception) {
            // Service launch can fail (e.g. foreground-service restrictions);
            // restore the idle state instead of leaving PREPARING stuck.
            abandonStart(token)
            return TunnelStartResult.Failed(TunnelFailure.UNKNOWN)
        }
    }

    override suspend fun stop() {
        val deferred = CompletableDeferred<Unit>()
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
                        stopSignal = deferred
                        generation
                    }

                    // Duplicate stop during STOPPING is idempotent; idle/error
                    // states have nothing to stop.
                    else -> return
                }
            }
        try {
            TunnelServiceCoordinator.pendingRequest = null
            serviceLauncher.launch(TunnelVpnService.ACTION_DISCONNECT)
            try {
                withTimeout(stopTimeoutMillis) { deferred.await() }
            } catch (_: TimeoutCancellationException) {
                // The service is wedged; finalize the state machine anyway so
                // the UI never stays in STOPPING.
            }
            finalizeStop(token)
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            finalizeStop(token)
            throw cancellation
        }
    }

    override fun reset() {
        synchronized(lock) {
            if (_state.value == TunnelState.ERROR || _state.value == TunnelState.REVOKED) {
                generation += 1
                applyEvent(TunnelEvent.RESET)
                activeSessionId = null
                activeProfileName = null
                _session.value = null
                TunnelServiceCoordinator.clearClashClient()
                TunnelServiceCoordinator.clearEvents()
            }
        }
    }

    private fun onServiceEvent(event: TunnelServiceCoordinator.ServiceEvent) {
        var stopCompleted: CompletableDeferred<Unit>? = null
        synchronized(lock) {
            when (event) {
                TunnelServiceCoordinator.ServiceEvent.Connected -> {
                    // A session started outside the controller (notification
                    // Connect reusing the retained request) must be adopted,
                    // otherwise the engine runs while the UI stays
                    // DISCONNECTED. Adoption walks the state machine up to
                    // CONNECTING; the shared CORE_CONNECTED handling below
                    // completes it.
                    adoptExternalSessionLocked()
                    if (_state.value == TunnelState.PREPARING) applyEvent(TunnelEvent.PREPARED)
                    if (applyEvent(TunnelEvent.CORE_CONNECTED) && _state.value == TunnelState.CONNECTED) {
                        publishSession()
                    }
                }

                is TunnelServiceCoordinator.ServiceEvent.Failed -> {
                    _lastFailure.value =
                        TunnelFailureSignal(detail = event.detail, cause = event.cause)
                    if (_state.value == TunnelState.CONNECTED || _state.value == TunnelState.RECONNECTING) {
                        applyEvent(TunnelEvent.CONNECTION_LOST)
                    } else {
                        applyEvent(TunnelEvent.FAILED)
                    }
                }

                TunnelServiceCoordinator.ServiceEvent.Revoked -> {
                    applyEvent(TunnelEvent.REVOKED)
                    clearActiveSessionLocked()
                }

                TunnelServiceCoordinator.ServiceEvent.Stopped -> {
                    if (_state.value == TunnelState.PREPARING || _state.value == TunnelState.CONNECTING) {
                        applyEvent(TunnelEvent.FAILED)
                        clearActiveSessionLocked()
                    } else {
                        applyEvent(TunnelEvent.STOPPED)
                        clearActiveSessionLocked()
                        stopCompleted = stopSignal
                        stopSignal = null
                    }
                }
            }
        }
        stopCompleted?.complete(Unit)
    }

    /**
     * Caller must hold [lock]. When the service reports a session that this
     * controller never started (notification-initiated Connect), walk from
     * DISCONNECTED into CONNECTING and record the session identity so the
     * usual `Connected` handling can publish it. No-op for controller-owned
     * starts or when no retained request exists.
     */
    private fun adoptExternalSessionLocked() {
        if (_state.value != TunnelState.DISCONNECTED) return
        val request = TunnelServiceCoordinator.lastRequest ?: return
        activeSessionId = request.sessionId
        activeProfileName = request.profile.name.ifEmpty { request.profile.host }
        applyEvent(TunnelEvent.START)
    }

    /** Caller must hold [lock]. */
    private fun publishSession() {
        val sessionId = activeSessionId ?: return
        val profileName = activeProfileName ?: return
        _session.value =
            TunnelSession(
                sessionId = sessionId,
                profileId = ProfileId(profileName),
                startedAtElapsedRealtime = clock.elapsedRealtime(),
            )
    }

    /** Caller must hold [lock]. */
    private fun clearActiveSessionLocked() {
        activeSessionId = null
        activeProfileName = null
        _session.value = null
        TunnelServiceCoordinator.clearClashClient()
        TunnelServiceCoordinator.clearRequest()
    }

    /** Caller cancellation mid-start must restore a safe non-connected state. */
    private suspend fun abandonStart(token: Long) {
        withContext(NonCancellable) {
            synchronized(lock) {
                if (generation == token) {
                    applyEvent(TunnelEvent.DISCONNECT)
                    applyEvent(TunnelEvent.STOPPED)
                    activeSessionId = null
                    activeProfileName = null
                    _session.value = null
                }
            }
        }
    }

    private fun scheduleStartupTimeout(token: Long) {
        scope.launch {
            delay(startupTimeoutMillis)
            val timedOut =
                synchronized(lock) {
                    if (generation == token && _state.value == TunnelState.PREPARING) {
                        applyEvent(TunnelEvent.FAILED)
                        clearActiveSessionLocked()
                        TunnelServiceCoordinator.pendingRequest = null
                        _lastFailure.value =
                            TunnelFailureSignal(detail = "engine did not become ready", cause = null)
                        true
                    } else {
                        false
                    }
                }
            if (timedOut) {
                runCatching { serviceLauncher.launch(TunnelVpnService.ACTION_DISCONNECT) }
            }
        }
    }

    private suspend fun finalizeStop(token: Long) {
        withContext(NonCancellable) {
            synchronized(lock) {
                if (generation == token) {
                    applyEvent(TunnelEvent.STOPPED)
                    clearActiveSessionLocked()
                }
            }
        }
    }

    /**
     * Caller must hold [lock]. Returns true when the transition was accepted,
     * so callers can react to real state changes rather than no-ops.
     */
    private fun applyEvent(event: TunnelEvent): Boolean {
        val transition = TunnelStateMachine.transition(_state.value, event)
        if (transition.accepted) {
            _state.value = transition.state
        }
        return transition.accepted && transition.changed
    }

    /**
     * Abstraction over the static [VpnService.prepare] consent check, so the
     * consent flow is unit-testable without an Android framework.
     */
    fun interface VpnPermissionGate {
        /** Null when consent is already granted; otherwise the consent intent. */
        fun prepare(): Intent?
    }

    /** Abstraction over service startup, so start/stop are unit-testable. */
    fun interface ServiceLauncher {
        fun launch(action: String)
    }

    class ContextVpnPermissionGate(
        private val context: Context,
    ) : VpnPermissionGate {
        override fun prepare(): Intent? = VpnService.prepare(context)
    }

    class ContextServiceLauncher(
        private val context: Context,
    ) : ServiceLauncher {
        override fun launch(action: String) {
            val intent = Intent(context, TunnelVpnService::class.java).setAction(action)
            if (action == TunnelVpnService.ACTION_CONNECT) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    /** Per-run secret for the Clash API listener, mirroring the Windows controller. */
    private fun newClashSecret(): String {
        val bytes = ByteArray(SECRET_BYTES)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString(SEPARATOR) { "%02x".format(it) }
    }

    private companion object {
        const val CLASH_API_ENDPOINT = "127.0.0.1:19090"
        const val SECRET_BYTES = 32
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val STARTUP_TIMEOUT_MILLIS = 75_000L
        const val SEPARATOR = ""
    }
}

/** Client-side failure description for observers; never contains secrets. */
data class TunnelFailureSignal(
    val detail: String,
    val cause: String?,
)
