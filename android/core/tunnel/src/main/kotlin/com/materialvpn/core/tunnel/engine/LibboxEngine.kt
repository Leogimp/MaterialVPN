package com.materialvpn.core.tunnel.engine

import android.content.Context
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.SystemProxyStatus

class LibboxEngine(
    private val context: Context,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onServiceStop()

        fun openTun(info: TunInfo): Int

        fun protect(fd: Int): Boolean
    }

    data class TunInfo(
        val mtu: Int,
        val inet4Addresses: List<Address>,
        val inet6Addresses: List<Address>,
        val dnsServerAddresses: List<String>,
    )

    data class Address(
        val address: String,
        val prefix: Int,
    )

    class EngineStartException(
        cause: Throwable? = null,
    ) : Exception(cause)

    private var commandServer: CommandServer? = null

    companion object {
        private const val PKG = "io.nekohasekai.libbox"

        fun isAvailable(): Boolean =
            try {
                Class.forName("$PKG.CommandServer")
                Class.forName("$PKG.Libbox")
                true
            } catch (_: Throwable) {
                false
            }
    }

    fun start(
        configJson: String,
        basePath: String,
        workingPath: String,
        tempPath: String,
    ) {
        commandServer = null
        try {
            val setupOptions =
                SetupOptions().apply {
                    setBasePath(basePath)
                    setWorkingPath(workingPath)
                    setTempPath(tempPath)
                    setDebug(false)
                    // Work around golang/go#68760 (Android thread stack corruption
                    // in Go->Java->Go callbacks). Upstream SFA enables this for
                    // every Android version it supports.
                    setFixAndroidStack(true)
                }
            Libbox.setup(setupOptions)

            val handler =
                object : CommandServerHandler {
                    override fun serviceStop() {
                        callbacks.onServiceStop()
                    }

                    override fun serviceReload() = Unit

                    override fun getSystemProxyStatus(): SystemProxyStatus =
                        SystemProxyStatus().apply {
                            setAvailable(false)
                            setEnabled(false)
                        }

                    override fun setSystemProxyEnabled(enabled: Boolean) = Unit

                    override fun triggerNativeCrash() = Unit

                    override fun writeDebugMessage(message: String) = Unit

                    override fun connectSSHAgent(): Int = 0
                }
            val server =
                CommandServer(
                    handler,
                    AndroidPlatformInterface(context.applicationContext, callbacks),
                )
            commandServer = server
            server.start()
            server.startOrReloadService(configJson, OverrideOptions())
        } catch (failure: Throwable) {
            runCatching { commandServer?.close() }
            commandServer = null
            throw EngineStartException(failure)
        }
    }

    fun stop() {
        val server = commandServer ?: return
        commandServer = null
        runCatching { server.closeService() }
        runCatching { server.close() }
    }

    fun isRunning(): Boolean = commandServer != null

    fun requestNetworkReset() {
        val server = commandServer ?: return
        runCatching { server.resetNetwork() }
    }
}
