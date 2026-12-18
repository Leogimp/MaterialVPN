package com.materialvpn.core.tunnel.engine

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Battery-conscious network watcher for the tunnel: a ~2s debounce collapses
 * each burst of underlying-network events into a single request, and
 * [TunnelServiceCoordinator.requestNetworkReset] asks the live engine to
 * rebind its sockets — the libbox equivalent of reconnecting after the
 * underlying network changed.
 *
 * Events come from [DefaultNetworkMonitor], which tracks the underlying
 * (non-VPN) network. Registering a raw per-uid default-network callback here
 * would also fire for our own tun appearing/disappearing and spam the engine
 * with resets around every start and stop.
 *
 * The monitor holds no context; it starts idempotently (delegating to the
 * shared monitor's change fan-out) and must be stopped with [stop].
 */
class TunnelNetworkMonitor(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val debounceMillis: Long = DEBOUNCE_MILLIS,
    private val onRequestReset: () -> Unit = TunnelServiceCoordinator::requestNetworkReset,
) {
    private val lock = Any()
    private var registered = false
    private var pendingJob: Job? = null

    /** Idempotent; a second start without an intervening [stop] is a no-op. */
    fun start(context: Context) {
        synchronized(lock) {
            if (registered) return
            registered = true
            DefaultNetworkMonitor.addChangeListener(this) { onNetworkEvent() }
        }
    }

    /** Idempotent; safe to call without a prior [start]. */
    fun stop() {
        val job =
            synchronized(lock) {
                registered = false
                val job = pendingJob
                pendingJob = null
                job
            }
        job?.cancel()
        DefaultNetworkMonitor.removeChangeListener(this)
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
