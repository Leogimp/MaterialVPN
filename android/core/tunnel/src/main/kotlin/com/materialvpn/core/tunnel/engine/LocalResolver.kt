package com.materialvpn.core.tunnel.engine

import android.net.DnsResolver
import android.net.Network
import android.os.Build
import android.os.CancellationSignal
import android.system.ErrnoException
import io.nekohasekai.libbox.ExchangeContext
import io.nekohasekai.libbox.LocalDNSTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * sing-box's `local` DNS transport on Android, ported from the reference
 * implementations (sing-box-for-android / LxBox LocalResolver).
 *
 * Without it libbox falls back to a resolver that reads /etc/resolv.conf,
 * which does not exist on Android: the `local` DNS server would dial
 * 127.0.0.1:53 into the void and every DNS request routed through the tunnel
 * would time out until the connectivity probe tears the tunnel down.
 *
 * All queries run through the system DnsResolver bound to the underlying
 * default network ([DefaultNetworkMonitor.defaultNetwork], never our own
 * tun), so DNS both bypasses the tunnel and can never loop back into it.
 */
object LocalResolver : LocalDNSTransport {
    private const val RCODE_SERVFAIL = 2
    private const val RCODE_NXDOMAIN = 3

    private val executor: Executor = Dispatchers.IO.asExecutor()

    /** Raw wire-format exchanges need DnsResolver.rawQuery (API 29+). */
    override fun raw(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    override fun exchange(
        ctx: ExchangeContext,
        message: ByteArray,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            ctx.errorCode(RCODE_SERVFAIL)
            return
        }
        val network: Network =
            DefaultNetworkMonitor.defaultNetwork ?: run {
                // No underlying network right now (network switch/loss window):
                // answer SERVFAIL instead of throwing a noisy error per query.
                ctx.errorCode(RCODE_SERVFAIL)
                return
            }
        runBlocking {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                // sing-box abandons the query when its own context dies; stop
                // the Android-side query with it.
                ctx.onCancel { signal.cancel() }
                continuation.invokeOnCancellation { signal.cancel() }
                val callback =
                    object : DnsResolver.Callback<ByteArray> {
                        override fun onAnswer(
                            answer: ByteArray,
                            rcode: Int,
                        ) {
                            if (rcode == 0) ctx.rawSuccess(answer) else ctx.errorCode(rcode)
                            continuation.resume(Unit)
                        }

                        override fun onError(error: DnsResolver.DnsException) {
                            val cause = error.cause
                            if (cause is ErrnoException) {
                                ctx.errnoCode(cause.errno)
                                continuation.resume(Unit)
                            } else {
                                continuation.resumeWithException(error)
                            }
                        }
                    }
                DnsResolver
                    .getInstance()
                    .rawQuery(
                        network,
                        message,
                        DnsResolver.FLAG_NO_RETRY,
                        executor,
                        signal,
                        callback,
                    )
            }
        }
    }

    override fun lookup(
        ctx: ExchangeContext,
        network: String,
        domain: String,
    ) {
        val defaultNetwork: Network =
            DefaultNetworkMonitor.defaultNetwork ?: run {
                ctx.errorCode(RCODE_SERVFAIL)
                return
            }
        runBlocking {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                suspendCancellableCoroutine { continuation ->
                    val signal = CancellationSignal()
                    ctx.onCancel { signal.cancel() }
                    continuation.invokeOnCancellation { signal.cancel() }
                    val callback =
                        object : DnsResolver.Callback<Collection<InetAddress>> {
                            override fun onAnswer(
                                answer: Collection<InetAddress>,
                                rcode: Int,
                            ) {
                                if (rcode == 0) {
                                    ctx.success(
                                        answer.mapNotNull { it.hostAddress }.joinToString("\n"),
                                    )
                                } else {
                                    ctx.errorCode(rcode)
                                }
                                continuation.resume(Unit)
                            }

                            override fun onError(error: DnsResolver.DnsException) {
                                val cause = error.cause
                                if (cause is ErrnoException) {
                                    ctx.errnoCode(cause.errno)
                                    continuation.resume(Unit)
                                } else {
                                    continuation.resumeWithException(error)
                                }
                            }
                        }
                    val dnsResolver = DnsResolver.getInstance()
                    when (network.substringAfterLast("ip", "")) {
                        "4" ->
                            dnsResolver.query(
                                defaultNetwork,
                                domain,
                                DnsResolver.TYPE_A,
                                DnsResolver.FLAG_NO_RETRY,
                                executor,
                                signal,
                                callback,
                            )
                        "6" ->
                            dnsResolver.query(
                                defaultNetwork,
                                domain,
                                DnsResolver.TYPE_AAAA,
                                DnsResolver.FLAG_NO_RETRY,
                                executor,
                                signal,
                                callback,
                            )
                        else ->
                            dnsResolver.query(
                                defaultNetwork,
                                domain,
                                DnsResolver.FLAG_NO_RETRY,
                                executor,
                                signal,
                                callback,
                            )
                    }
                }
            } else {
                // Pre-Q fallback: Network.getAllByName binds to the given
                // network (API 21+), so this stays on the underlay too.
                val answer =
                    try {
                        defaultNetwork.getAllByName(domain)
                    } catch (_: UnknownHostException) {
                        ctx.errorCode(RCODE_NXDOMAIN)
                        return@runBlocking
                    }
                ctx.success(answer.mapNotNull { it.hostAddress }.joinToString("\n"))
            }
        }
    }
}
