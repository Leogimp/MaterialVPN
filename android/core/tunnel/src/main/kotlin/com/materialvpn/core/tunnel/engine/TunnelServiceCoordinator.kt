package com.materialvpn.core.tunnel.engine

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.VlessProfile
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * In-process handoff between [RealTunnelController] and [TunnelVpnService].
 * The service has no access to the composition root, and secrets must never
 * travel through Intent extras (they are visible to the system and to logs),
 * so the start request and the per-run Clash API client are parked here for
 * the duration of one start call. Everything lives only in memory and is
 * cleared as soon as the request is consumed or superseded.
 *
 * The consumed request is additionally retained as [lastRequest] for as long
 * as that session lives, so the tunnel notification's Connect action can
 * reconnect a silently-died engine with the exact same credentials. It is
 * cleared by every teardown path; after a stop no secrets are retained.
 */
object TunnelServiceCoordinator {
    data class StartRequest(
        val sessionId: String,
        val profile: VlessProfile,
        val settings: AppSettings,
        val clashApiEndpoint: String,
        val clashApiSecret: String,
    )

    sealed interface ServiceEvent {
        data object Connected : ServiceEvent

        data object Stopped : ServiceEvent

        data object Revoked : ServiceEvent

        /**
         * [detail] is a sanitized, non-secret failure description for the UI.
         * [cause] optionally carries the exception class name (never a secret)
         * so opt-in telemetry can attribute the failure to the client.
         */
        data class Failed(
            val detail: String,
            val cause: String? = null,
        ) : ServiceEvent
    }

    @Volatile
    var pendingRequest: StartRequest? = null

    /**
     * The request behind the current (or most recent) session, retained for
     * the tunnel notification's Connect action; null while idle. Set when a
     * pending request is consumed, cleared on teardown.
     */
    @Volatile
    var lastRequest: StartRequest? = null
        private set

    @Volatile
    var activeClashClient: ClashApiClient? = null
        private set

    /** Installed by the service while an engine is live; invoked on network changes. */
    @Volatile
    var networkResetHook: (() -> Unit)? = null
        private set

    private val _events = Channel<ServiceEvent>(Channel.UNLIMITED)

    val events: Flow<ServiceEvent> = _events.receiveAsFlow()

    fun consumeRequest(): StartRequest? {
        val request = pendingRequest
        pendingRequest = null
        if (request != null) lastRequest = request
        return request
    }

    /** Drops the retained session request; called by every teardown path. */
    fun clearRequest() {
        lastRequest = null
    }

    fun publish(event: ServiceEvent) {
        _events.trySend(event)
    }

    fun clearEvents() {
        while (_events.tryReceive().isSuccess) {
            Unit
        }
    }

    fun registerClashClient(
        endpoint: String,
        secret: String,
    ) {
        activeClashClient = ClashApiClient(endpoint = endpoint, secret = secret)
    }

    fun clearClashClient() {
        activeClashClient = null
    }

    fun registerNetworkResetHook(hook: (() -> Unit)?) {
        networkResetHook = hook
    }

    /** Debounced network change from [TunnelNetworkMonitor]; no-op without a live engine. */
    fun requestNetworkReset() {
        networkResetHook?.invoke()
    }
}
