package com.materialvpn.core.data.ping

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Socket

/**
 * Pins latency-probe sockets to the underlying physical network so the TCP
 * handshake bypasses an active VPN tunnel.
 *
 * While the VPN is up every unbound socket is routed into the tun
 * interface, where the proxy stack completes the TCP handshake locally and
 * makes any destination look reachable within a few milliseconds. Binding
 * the probe socket to a non-VPN network restores a real round-trip
 * measurement.
 *
 * Binding is best effort: without a usable non-VPN network (or when the
 * system refuses the bind) the socket is left untouched, which degrades to
 * the pre-fix behavior instead of breaking the probe.
 */
class UnderlyingNetworkSocketBinder(
    context: Context,
) : SocketBinder {
    private val connectivityManager =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override fun bind(socket: Socket) {
        val network = underlyingNetwork() ?: return
        runCatching { network.bindSocket(socket) }
    }

    /** The default physical network, or the first usable non-VPN one. */
    private fun underlyingNetwork(): Network? {
        val manager = connectivityManager ?: return null
        return manager.allNetworks.firstOrNull { network ->
            val capabilities = manager.getNetworkCapabilities(network)
            capabilities != null &&
                !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                )
        }
    }
}
