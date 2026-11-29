package com.materialvpn.core.tunnel.engine

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.VlessProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process handoff between [RealTunnelController] and [TunnelVpnService].
 * The service has no access to the composition root, and secrets must never
 * travel through Intent extras (they are visible to the system and to logs),
 * so the start request and the per-run Clash API client are parked here for
 * the duration of one start call. Everything lives only in memory and is
 * cleared as soon as the request is consumed or superseded.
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

        /** [detail] is a sanitized, non-secret failure description for the UI. */
        data class Failed(
            val detail: String,
        ) : ServiceEvent
    }

    @Volatile
    var pendingRequest: StartRequest? = null

    @Volatile
    var activeClashClient: ClashApiClient? = null
        private set

    /** Installed by the service while an engine is live; invoked on network changes. */
    @Volatile
    var networkResetHook: (() -> Unit)? = null
        private set

    private val _events = MutableStateFlow<ServiceEvent?>(null)

    /** Latest service event; the controller consumes and clears it. */
    val events: StateFlow<ServiceEvent?> = _events.asStateFlow()

    fun consumeRequest(): StartRequest? {
        val request = pendingRequest
        pendingRequest = null
        return request
    }

    fun publish(event: ServiceEvent) {
        _events.value = event
    }

    fun consumeEvent(): ServiceEvent? {
        val event = _events.value
        _events.value = null
        return event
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
