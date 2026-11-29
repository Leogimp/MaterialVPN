package com.materialvpn.core.tunnel.engine

import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Reflective adapter around the sing-box engine bindings (`io.nekohasekai.libbox`,
 * the gomobile `libbox` AAR), mirroring how the official sing-box Android client
 * embeds the core:
 *
 * - `Libbox.setup(SetupOptions)` once, with app-private base/working/temp paths.
 * - a `CommandServer(handler, platformInterface)` fed the raw sing-box config
 *   JSON (which must contain the tun inbound) via `startOrReloadService`.
 * - the platform interface receives `openTun(TunOptions)` when the tun inbound
 *   starts; the app establishes the VpnService tun and hands back the fd.
 * - `autoDetectInterfaceControl(fd)` protects outbound sockets from the tunnel.
 *
 * The bindings are loaded reflectively because the pinned libbox AAR is still
 * an open release decision (see `android/README.md`). When the AAR is added as
 * a compile-time dependency, this class keeps working unchanged — reflection
 * resolves the very same API. Without it, [isAvailable] is false and the
 * controller fails fast with `ENGINE_FAILURE`.
 *
 * Error messages surfaced upward are sanitized: engine exception text can
 * contain endpoint URLs or credentials, so only a stable class name is kept.
 */
class LibboxEngine(
    private val callbacks: Callbacks,
) {
    /** The engine asks the app to stop itself (user stop from inside Go). */
    interface Callbacks {
        fun onServiceStop()

        /** Build the tun interface and return its file descriptor. */
        fun openTun(info: TunInfo): Int

        /** Protect an outbound socket from being routed into the tunnel. */
        fun protect(fd: Int)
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

    class EngineStartException : Exception()

    private var commandServer: Any? = null

    companion object {
        private const val PKG = "io.nekohasekai.libbox"
        private const val DEFAULT_MTU = 1400

        /** True when the libbox bindings are present in the build. */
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
        try {
            val libbox = Class.forName("$PKG.Libbox")
            val setupOptions = Class.forName("$PKG.SetupOptions").getDeclaredConstructor().newInstance()
            setProperty(setupOptions, "basePath", basePath)
            setProperty(setupOptions, "workingPath", workingPath)
            setProperty(setupOptions, "tempPath", tempPath)
            setProperty(setupOptions, "debug", false)
            invokeStatic(libbox, "setup", setupOptions)

            val handler =
                proxy(
                    Class.forName("$PKG.CommandServerHandler"),
                    mapOf("serviceStop" to { callbacks.onServiceStop() }),
                )
            val platformInterface =
                proxy(
                    Class.forName("$PKG.PlatformInterface"),
                    mapOf(
                        "openTun" to { args -> callbacks.openTun(parseTunInfo(args.first() as Any)) },
                        "autoDetectInterfaceControl" to { args -> callbacks.protect(args.first() as Int) },
                        // The service owns its own foreground notification.
                        "sendNotification" to { },
                        "cancelNotification" to { },
                    ),
                )

            val server =
                Class
                    .forName("$PKG.CommandServer")
                    .getDeclaredConstructor(
                        Class.forName("$PKG.CommandServerHandler"),
                        Class.forName("$PKG.PlatformInterface"),
                    ).newInstance(handler, platformInterface)
            invoke(server, "start")
            invoke(server, "startOrReloadService", configJson, null)
            commandServer = server
        } catch (failure: Throwable) {
            // Never propagate engine exception text upward; it can contain
            // endpoint URLs or credentials from the config.
            throw EngineStartException()
        }
    }

    /** Idempotent; safe to call after a failed start. */
    fun stop() {
        val server = commandServer ?: return
        commandServer = null
        runCatching { invoke(server, "closeService") }
        runCatching { invoke(server, "close") }
    }

    fun isRunning(): Boolean = commandServer != null

    /** Asks the live engine to rebind to the current network; no-op when idle. */
    fun requestNetworkReset() {
        val server = commandServer ?: return
        runCatching { invoke(server, "resetNetwork") }
    }

    private fun parseTunInfo(options: Any): TunInfo {
        val mtu = invoke(options, "mtu") as? Int ?: DEFAULT_MTU
        return TunInfo(
            mtu = mtu,
            inet4Addresses = iterateAddresses(invoke(options, "inet4Address")),
            inet6Addresses = iterateAddresses(invoke(options, "inet6Address")),
            dnsServerAddresses = iterateStrings(invoke(options, "dnsServerAddress")),
        )
    }

    /** Reads a gomobile iterator (`hasNext` / `next`) of address objects. */
    private fun iterateAddresses(iterator: Any?): List<Address> {
        if (iterator == null) return emptyList()
        val result = mutableListOf<Address>()
        val hasNext = iterator.javaClass.getMethod("hasNext")
        val next = iterator.javaClass.getMethod("next")
        while (hasNext.invoke(iterator) as Boolean) {
            val item = next.invoke(iterator)
            val address = invoke(item, "address") as? String ?: continue
            val prefix = invoke(item, "prefix") as? Int ?: continue
            result += Address(address, prefix)
        }
        return result
    }

    private fun iterateStrings(iterator: Any?): List<String> {
        if (iterator == null) return emptyList()
        val result = mutableListOf<String>()
        val hasNext = iterator.javaClass.getMethod("hasNext")
        val next = iterator.javaClass.getMethod("next")
        while (hasNext.invoke(iterator) as Boolean) {
            (next.invoke(iterator) as? String)?.let(result::add)
        }
        return result
    }

    private fun proxy(
        interfaceClass: Class<*>,
        handlers: Map<String, (List<Any?>) -> Any?>,
    ): Any =
        Proxy.newProxyInstance(
            interfaceClass.classLoader,
            arrayOf(interfaceClass),
            InvocationHandler { _, method, args ->
                handlers[method.name]?.invoke(args?.toList() ?: emptyList()) ?: defaultReturn(method)
            },
        )

    private fun defaultReturn(method: Method): Any? =
        when (method.returnType) {
            Void.TYPE -> null
            Boolean::class.javaPrimitiveType -> false
            Int::class.javaPrimitiveType -> 0
            Long::class.javaPrimitiveType -> 0L
            Float::class.javaPrimitiveType -> 0f
            Double::class.javaPrimitiveType -> 0.0
            Short::class.javaPrimitiveType -> 0.toShort()
            Byte::class.javaPrimitiveType -> 0.toByte()
            Char::class.javaPrimitiveType -> '\u0000'
            else -> null
        }

    private fun setProperty(
        target: Any,
        name: String,
        value: Any?,
    ) {
        // Optional fields differ between libbox versions; skip missing ones.
        runCatching {
            target.javaClass.getField(name).set(target, value)
        }
    }

    private fun invokeStatic(
        clazz: Class<*>,
        name: String,
        vararg args: Any?,
    ): Any? {
        val method = findMethod(clazz.methods, name, args.size)
        return method.invoke(null, *args)
    }

    private fun invoke(
        target: Any,
        name: String,
        vararg args: Any?,
    ): Any? {
        val method = findMethod(target.javaClass.methods, name, args.size)
        return method.invoke(target, *args)
    }

    /** Resolves overloads by arity; the libbox API has no arity collisions. */
    private fun findMethod(
        methods: Array<Method>,
        name: String,
        arity: Int,
    ): Method =
        methods.firstOrNull { it.name == name && it.parameterTypes.size == arity }
            ?: throw NoSuchMethodException("$name/$arity")
}
