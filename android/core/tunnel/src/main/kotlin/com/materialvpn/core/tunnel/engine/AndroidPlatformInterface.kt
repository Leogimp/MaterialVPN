package com.materialvpn.core.tunnel.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.RoutePrefixIterator
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.io.IOException
import java.net.InetSocketAddress
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface
import java.net.NetworkInterface as JavaNetworkInterface

internal fun formatInterfaceAddress(
    hostAddress: String,
    prefixLength: Int,
): String = "${hostAddress.substringBefore('%')}/$prefixLength"

internal class AndroidPlatformInterface(
    context: Context,
    private val callbacks: LibboxEngine.Callbacks,
) : PlatformInterface {
    private val connectivityManager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val packageManager = context.applicationContext.packageManager
    private val monitorLock = Any()
    private val defaultInterfaceMonitors = mutableMapOf<InterfaceUpdateListener, ConnectivityManager.NetworkCallback>()
    private var myInterfaceName: String? = null

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!callbacks.protect(fd)) throw IOException("VPN socket protection failed")
    }

    override fun openTun(options: TunOptions): Int = callbacks.openTun(parseTunInfo(options))

    override fun getInterfaces(): NetworkInterfaceIterator {
        val excludedName = synchronized(monitorLock) { myInterfaceName }
        val interfaces =
            JavaNetworkInterface
                .getNetworkInterfaces()
                ?.toList()
                .orEmpty()
                .filter { it.isUp && !it.isLoopback && it.name != excludedName }
                .map(::toLibboxInterface)
        return NetworkInterfaceListIterator(interfaces)
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        val manager = connectivityManager ?: return
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    publishDefaultInterface(listener, network)
                }

                override fun onLost(network: Network) {
                    listener.updateDefaultInterface("", 0, false, false)
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    publishDefaultInterface(listener, network)
                }
            }
        synchronized(monitorLock) {
            defaultInterfaceMonitors[listener] = callback
        }
        try {
            manager.registerDefaultNetworkCallback(callback)
            manager.activeNetwork?.let { publishDefaultInterface(listener, it) }
        } catch (failure: Exception) {
            synchronized(monitorLock) { defaultInterfaceMonitors.remove(listener) }
            throw failure
        }
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        val manager = connectivityManager ?: return
        val callback =
            synchronized(monitorLock) {
                defaultInterfaceMonitors.remove(listener)
            } ?: return
        runCatching { manager.unregisterNetworkCallback(callback) }
    }

    override fun registerMyInterface(name: String) {
        synchronized(monitorLock) { myInterfaceName = name }
    }

    override fun clearDNSCache() = Unit

    override fun sendNotification(notification: io.nekohasekai.libbox.Notification?) = Unit

    override fun cancelNotification(
        identifier: String?,
        typeID: Int,
    ) = Unit

    override fun underNetworkExtension(): Boolean = false

    override fun underAppStore(): Boolean = false

    override fun includeAllNetworks(): Boolean = false

    override fun readWIFIState(): WIFIState? = null

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int,
    ): ConnectionOwner {
        val owner =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uid =
                    connectivityManager?.getConnectionOwnerUid(
                        ipProtocol,
                        InetSocketAddress(sourceAddress, sourcePort),
                        InetSocketAddress(destinationAddress, destinationPort),
                    ) ?: Process.INVALID_UID
                ConnectionOwner().also { it.userId = uid }
            } else {
                Libbox.findConnectionOwner(
                    ipProtocol,
                    sourceAddress,
                    sourcePort,
                    destinationAddress,
                    destinationPort,
                ) ?: ConnectionOwner().also { it.userId = Process.INVALID_UID }
            }
        val packages =
            if (owner.userId != Process.INVALID_UID) {
                packageManager.getPackagesForUid(owner.userId)
            } else {
                null
            }
        owner.userName = packages?.firstOrNull().orEmpty()
        owner.setAndroidPackageNames(StringListIterator(packages?.toList().orEmpty()))
        return owner
    }

    override fun startNeighborMonitor(listener: io.nekohasekai.libbox.NeighborUpdateListener?) = Unit

    override fun closeNeighborMonitor(listener: io.nekohasekai.libbox.NeighborUpdateListener?) = Unit

    override fun usePlatformShell(): Boolean = false

    override fun checkPlatformShell(): Unit = throw UnsupportedOperationException()

    override fun openShellSession(
        user: PlatformUser?,
        command: String?,
        environ: StringIterator?,
        term: String?,
        rows: Int,
        cols: Int,
    ): ShellSession = throw UnsupportedOperationException()

    override fun lookupUser(username: String?): PlatformUser = throw UnsupportedOperationException()

    override fun lookupSFTPServer(): String = throw UnsupportedOperationException()

    override fun readSystemSSHHostKey(): String = ""

    override fun tailscaleHostname(): String = ""

    override fun usePlatformBridge(): Boolean = false

    override fun createBridge(options: BridgeOptions?): BridgeSession = throw UnsupportedOperationException()

    override fun localDNSTransport(): LocalDNSTransport? = null

    private fun publishDefaultInterface(
        listener: InterfaceUpdateListener,
        network: Network,
    ) {
        val manager = connectivityManager ?: return
        val linkProperties = manager.getLinkProperties(network)
        val capabilities = manager.getNetworkCapabilities(network)
        val name = linkProperties?.interfaceName.orEmpty()
        val index =
            name
                .takeIf { it.isNotEmpty() }
                ?.let { runCatching { JavaNetworkInterface.getByName(it)?.index }.getOrNull() }
                ?: 0
        val expensive = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
        val constrained =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED) == false
        listener.updateDefaultInterface(name, index, expensive, constrained)
    }

    private fun toLibboxInterface(networkInterface: JavaNetworkInterface): LibboxNetworkInterface =
        LibboxNetworkInterface().apply {
            setIndex(networkInterface.index)
            setMTU(networkInterface.mtu)
            setName(networkInterface.name)
            setAddresses(
                StringListIterator(
                    networkInterface.interfaceAddresses.orEmpty().mapNotNull { address ->
                        address.address.hostAddress?.let { hostAddress ->
                            formatInterfaceAddress(hostAddress, address.networkPrefixLength.toInt())
                        }
                    },
                ),
            )
            setFlags(
                buildList {
                    if (networkInterface.isUp) add(FLAG_UP)
                    if (networkInterface.isLoopback) add(FLAG_LOOPBACK)
                    if (networkInterface.isPointToPoint) add(FLAG_POINT_TO_POINT)
                }.fold(0) { flags, flag -> flags or flag },
            )
            setType(interfaceType(networkInterface.name))
            setDNSServer(StringListIterator(emptyList()))
            setGateway(StringListIterator(emptyList()))
            setMetered(false)
        }

    private fun interfaceType(name: String): Int =
        when {
            name.startsWith("wlan") -> Libbox.InterfaceTypeWIFI
            name.startsWith(
                "rmnet",
            ) ||
                name.startsWith("ccmni") ||
                name.startsWith("pdp") -> Libbox.InterfaceTypeCellular
            name.startsWith("eth") -> Libbox.InterfaceTypeEthernet
            else -> Libbox.InterfaceTypeOther
        }

    private fun parseTunInfo(options: TunOptions): LibboxEngine.TunInfo =
        LibboxEngine.TunInfo(
            mtu = options.getMTU(),
            inet4Addresses = iterateAddresses(options.getInet4Address()),
            inet6Addresses = iterateAddresses(options.getInet6Address()),
            dnsServerAddresses = iterateStrings(options.getDNSServerAddress()),
        )

    private fun iterateAddresses(iterator: RoutePrefixIterator?): List<LibboxEngine.Address> {
        if (iterator == null) return emptyList()
        val result = mutableListOf<LibboxEngine.Address>()
        while (iterator.hasNext()) {
            val item = iterator.next() ?: continue
            val address = item.address() ?: continue
            result += LibboxEngine.Address(address, item.prefix())
        }
        return result
    }

    private fun iterateStrings(iterator: StringIterator?): List<String> {
        if (iterator == null) return emptyList()
        val result = mutableListOf<String>()
        while (iterator.hasNext()) {
            iterator.next()?.let(result::add)
        }
        return result
    }

    private class StringListIterator(
        values: List<String>,
    ) : StringIterator {
        private val iterator = values.iterator()
        private val size = values.size

        override fun hasNext(): Boolean = iterator.hasNext()

        override fun len(): Int = size

        override fun next(): String = iterator.next()
    }

    private class NetworkInterfaceListIterator(
        values: List<LibboxNetworkInterface>,
    ) : NetworkInterfaceIterator {
        private val iterator = values.iterator()

        override fun hasNext(): Boolean = iterator.hasNext()

        override fun next(): LibboxNetworkInterface = iterator.next()
    }

    private companion object {
        const val FLAG_UP = 1
        const val FLAG_LOOPBACK = 4
        const val FLAG_POINT_TO_POINT = 8
    }
}
