package com.materialvpn.core.tunnel.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import io.nekohasekai.libbox.InterfaceUpdateListener
import java.net.NetworkInterface

/**
 * Process-wide tracker of the *underlying* default network — the network the
 * tunnel dials through, never our own VPN.
 *
 * A per-uid default-network callback (and `ConnectivityManager.activeNetwork`)
 * reports our own tun once the VPN is established: publishing that network to
 * libbox would make sing-box bind outbound sockets to tun0 (blackhole), and a
 * DNS resolver seeded with it would loop queries back into the tunnel. The
 * reference implementations (sing-box-for-android, LxBox) therefore track the
 * underlying network through a `NetworkRequest`, whose default capabilities
 * implicitly exclude VPN transports.
 *
 * Responsibilities:
 * - exposes [defaultNetwork] for [LocalResolver] (DNS on the underlay);
 * - publishes the default interface to libbox's InterfaceUpdateListener (the
 *   interface name + index are delivered synchronously at subscribe time, as
 *   the engine expects, then on every change);
 * - fan-outs change events to [TunnelNetworkMonitor] (debounced engine reset).
 *
 * Every call into the libbox listener is a JNI hop into Go and must not throw;
 * failures degrade to "no default interface" instead of aborting the process.
 */
object DefaultNetworkMonitor {
    private val lock = Any()
    private var appContext: Context? = null
    private var registeredCallback: ConnectivityManager.NetworkCallback? = null
    private var callbackThread: HandlerThread? = null
    private var libboxListener: InterfaceUpdateListener? = null
    private val changeListeners = mutableMapOf<Any, (Network?) -> Unit>()

    @Volatile
    var defaultNetwork: Network? = null
        private set

    /** Idempotent; a second start without an intervening [stop] is a no-op. */
    fun start(context: Context) {
        val manager =
            context.applicationContext.getSystemService(ConnectivityManager::class.java)
                ?: return
        synchronized(lock) {
            if (registeredCallback != null) return
            // Seed from the active network, explicitly excluding our own VPN:
            // activeNetwork is the per-uid default, which is the tun itself
            // whenever the tunnel is already up.
            defaultNetwork = manager.activeNetwork?.takeUnless(::isVpnNetwork)
            val thread = HandlerThread("MaterialVpnNetMon").apply { start() }
            val handler = Handler(thread.looper)
            val request =
                NetworkRequest
                    .Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                    .build()
            val callback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        track(network)
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) {
                        track(network)
                    }

                    override fun onLost(network: Network) {
                        synchronized(lock) {
                            if (defaultNetwork == network) {
                                // The best network is gone; re-seed from
                                // whatever the system now considers active.
                                defaultNetwork =
                                    manager.activeNetwork?.takeUnless(::isVpnNetwork)
                            }
                        }
                        publish()
                    }

                    private fun track(network: Network) {
                        synchronized(lock) { defaultNetwork = network }
                        publish()
                    }
                }
            val registered =
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        manager.registerBestMatchingNetworkCallback(request, callback, handler)
                    } else {
                        manager.requestNetwork(request, callback, handler)
                    }
                }.isSuccess
            if (!registered) {
                thread.quitSafely()
                return
            }
            appContext = context.applicationContext
            registeredCallback = callback
            callbackThread = thread
        }
        publish()
    }

    /** Idempotent; safe to call without a prior [start]. */
    fun stop() {
        val (callback, thread, manager) =
            synchronized(lock) {
                val callback = registeredCallback ?: return
                registeredCallback = null
                val manager = appContext?.getSystemService(ConnectivityManager::class.java)
                appContext = null
                defaultNetwork = null
                Triple(callback, callbackThread.also { callbackThread = null }, manager)
            }
        manager?.let { runCatching { it.unregisterNetworkCallback(callback) } }
        thread?.quitSafely()
    }

    /** Registers libbox's interface listener; publishes the current interface synchronously. */
    fun setListener(listener: InterfaceUpdateListener?) {
        synchronized(lock) { libboxListener = listener }
        if (listener != null) publish()
    }

    /** Fan-out hook for [TunnelNetworkMonitor]; the network argument may be null. */
    fun addChangeListener(
        owner: Any,
        onChange: (Network?) -> Unit,
    ) {
        synchronized(lock) { changeListeners[owner] = onChange }
    }

    fun removeChangeListener(owner: Any) {
        synchronized(lock) { changeListeners.remove(owner) }
    }

    private fun publish() {
        val (listener, network) = synchronized(lock) { libboxListener to defaultNetwork }
        publishInterface(listener, network)
        synchronized(lock) { changeListeners.values.toList() }.forEach { it(network) }
    }

    /** JNI no-throw discipline: any failure degrades to "no default interface". */
    private fun publishInterface(
        listener: InterfaceUpdateListener?,
        network: Network?,
    ) {
        if (listener == null) return
        runCatching {
            if (network == null) {
                listener.updateDefaultInterface("", -1, false, false)
                return@runCatching
            }
            val manager =
                appContext?.getSystemService(ConnectivityManager::class.java)
            val name = manager?.getLinkProperties(network)?.interfaceName.orEmpty()
            if (name.isEmpty()) {
                listener.updateDefaultInterface("", -1, false, false)
                return@runCatching
            }
            // The interface appears in NetworkInterface shortly after the
            // network callback; the engine needs the index right away.
            for (attempt in 0 until 10) {
                val index =
                    runCatching { NetworkInterface.getByName(name)?.index }.getOrNull()
                if (index != null) {
                    val metered =
                        manager
                            ?.getNetworkCapabilities(network)
                            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
                    listener.updateDefaultInterface(name, index, metered, false)
                    return@runCatching
                }
                Thread.sleep(50)
            }
            listener.updateDefaultInterface("", -1, false, false)
        }.onFailure {
            runCatching { listener.updateDefaultInterface("", -1, false, false) }
        }
    }

    private fun isVpnNetwork(network: Network): Boolean =
        appContext
            ?.getSystemService(ConnectivityManager::class.java)
            ?.getNetworkCapabilities(network)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}
