package com.materialvpn.core.tunnel.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Battery-conscious network watcher for the tunnel: one
 * [ConnectivityManager.NetworkCallback] follows the system default network
 * (available / lost / capabilities), a ~2s debounce collapses each burst of
 * events into a single request, and
 * [TunnelServiceCoordinator.requestNetworkReset] asks the live engine to
 * rebind its sockets — the libbox equivalent of reconnecting after the
 * underlying network changed.
 *
 * The monitor holds the application context only, starts idempotently, and
 * must be stopped with [stop] to release the callback and the debounce job.
 */
class TunnelNetworkMonitor(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val debounceMillis: Long = DEBOUNCE_MILLIS,
    private val onRequestReset: () -> Unit = TunnelServiceCoordinator::requestNetworkReset,
) {
    private val lock = Any()
    private var appContext: Context? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var pendingJob: Job? = null

    /** Idempotent; a second start without an intervening [stop] is a no-op. */
    fun start(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            if (callback != null) return
            val manager = app.getSystemService(ConnectivityManager::class.java) ?: return
            val newCallback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        onNetworkEvent()
                    }

                    override fun onLost(network: Network) {
                        onNetworkEvent()
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) {
                        onNetworkEvent()
                    }
                }
            // A registration failure (missing permission, dead system server)
            // leaves the monitor inert instead of crashing the service.
            runCatching { manager.registerDefaultNetworkCallback(newCallback) }
                .onSuccess {
                    appContext = app
                    callback = newCallback
                }
        }
    }

    /** Idempotent; safe to call without a prior [start]. */
    fun stop() {
        synchronized(lock) {
            callback?.let { registered ->
                appContext?.getSystemService(ConnectivityManager::class.java)?.let { manager ->
                    runCatching { manager.unregisterNetworkCallback(registered) }
                }
            }
            callback = null
            appContext = null
            pendingJob?.cancel()
            pendingJob = null
        }
    }

    /** Debounces one burst of callback events into a single reset request. */
    internal fun onNetworkEvent() {
        synchronized(lock) {
            pendingJob?.cancel()
            pendingJob =
                scope.launch {
                    delay(debounceMillis)
                    onRequestReset()
                }
        }
    }

    private companion object {
        const val DEBOUNCE_MILLIS = 2_000L
    }
}
