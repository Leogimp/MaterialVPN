package com.materialvpn.core.domain.config

import com.materialvpn.core.domain.model.DnsMode
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.parser.internal.isIpLiteral
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

object AndroidTunConfigBuilder {
    const val DEFAULT_MTU = 1400
    const val TUN_TAG = "tun-in"
    const val REMOTE_DNS_TAG = "dns-remote"
    const val LOCAL_DNS_TAG = "dns-local"
    const val CUSTOM_DNS_TAG_PREFIX = "dns-custom-"

    /**
     * YouTube/Google video delivery hosts. QUIC (UDP 443) through a lossy
     * tunnel is far less stable than TCP, and stalled QUIC handshakes are the
     * main reason YouTube feels slow with the VPN on: the app waits for the
     * UDP path before falling back. Rejecting QUIC for exactly these domains
     * makes the apps go straight to the proxied TCP path.
     */
    private val quicRejectDomains =
        listOf(
            "youtube.com",
            "youtu.be",
            "googlevideo.com",
            "ytimg.com",
            "ggpht.com",
            "youtubei.googleapis.com",
        )

    private val legacyStacks = setOf("system", "gvisor", "mixed")

    fun build(
        mtu: Int = DEFAULT_MTU,
        includeIPv6: Boolean = false,
        legacyStack: String? = null,
    ): JsonObject = buildJsonObject {
        put("type", "tun")
        put("tag", TUN_TAG)
        // Android owns the interface name and does not implement strict_route.
        put("auto_route", true)
        put("mtu", if (mtu > 0) mtu else DEFAULT_MTU)
        putJsonArray("address") {
            add("172.19.0.1/30")
            if (includeIPv6) add("fd00::1/126")
        }
        // Sniffing and destination override are configured as route rule
        // actions: the legacy inbound fields were removed in sing-box 1.13.
        normalizeLegacyStack(legacyStack)?.let { put("stack", it) }
        // Improves UDP mapping stability (QUIC/games) with no TCP throughput cost.
        put("endpoint_independent_nat", true)
    }

    /**
     * Builds the DNS config for the requested [dnsMode]. The remote
     * DNS-over-TLS server is always defined: besides being the
     * [DnsMode.CLOUDFLARE] default it serves as the route's
     * `default_domain_resolver` (the proxy server's own hostname must be
     * resolved through the tunnel, never by the proxy itself).
     */
    fun buildDns(
        dnsMode: DnsMode = DnsMode.AUTO,
        customServers: String = "",
    ): JsonObject {
        val custom = normalizeCustomServers(customServers)
        return buildJsonObject {
            putJsonArray("servers") {
                add(
                    buildJsonObject {
                        put("type", "tls")
                        put("tag", REMOTE_DNS_TAG)
                        put("server", "1.1.1.1")
                        put("detour", OutboundConfigBuilder.PROXY_TAG)
                    },
                )
                add(
                    buildJsonObject {
                        put("type", "local")
                        put("tag", LOCAL_DNS_TAG)
                        put("detour", OutboundConfigBuilder.DIRECT_TAG)
                    },
                )
                custom.forEachIndexed { index, server ->
                    add(
                        buildJsonObject {
                            put("type", "udp")
                            put("tag", customDnsTag(index))
                            put("server", server)
                            // Dialed through the tunnel so plain-UDP DNS is
                            // never visible to the underlay.
                            put("detour", OutboundConfigBuilder.PROXY_TAG)
                        },
                    )
                }
            }
            put("final", finalTag(dnsMode, custom))
            put("strategy", "prefer_ipv4")
        }
    }

    fun buildRoute(profile: VlessProfile): JsonObject = buildJsonObject {
        putJsonArray("rules") {
            // Sniffing recovers the real destination domain so the QUIC reject
            // rule can match and proxied connections carry the hostname
            // (server-side CDN resolution) instead of an underlay-resolved IP.
            // Replaces the legacy tun inbound sniff fields removed in 1.13.
            add(
                buildJsonObject {
                    put("inbound", TUN_TAG)
                    put("action", "sniff")
                },
            )
            // Force YouTube's QUIC traffic onto the proxied TCP
            // path (see [quicRejectDomains]). Uses the reject rule action —
            // the legacy block outbound was removed in sing-box 1.13.
            add(
                buildJsonObject {
                    put("protocol", "quic")
                    putJsonArray("domain_suffix") { quicRejectDomains.forEach(::add) }
                    put("action", "reject")
                },
            )
            add(
                buildJsonObject {
                    put("ip_is_private", true)
                    put("outbound", OutboundConfigBuilder.DIRECT_TAG)
                },
            )
            add(OutboundConfigBuilder.buildServerRouteRule(profile))
        }
        put("final", OutboundConfigBuilder.PROXY_TAG)
        put("auto_detect_interface", true)
        put("default_domain_resolver", REMOTE_DNS_TAG)
    }

    /** Null omits the deprecated option; unknown values are never emitted. */
    fun normalizeLegacyStack(stack: String?): String? =
        stack?.trim()?.lowercase()?.takeIf(legacyStacks::contains)

    /**
     * Splits a comma/space separated server list into valid IP literals.
     * Hostnames are dropped on purpose: a custom DNS server address would
     * itself need resolving (through the very tunnel it bootstraps), which
     * is a failure loop, so the setting only accepts IP addresses.
     */
    fun normalizeCustomServers(customServers: String): List<String> =
        customServers
            .split(',', ' ', ';', '\n', '\r', '\t')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .filter(::isIpLiteral)
            .distinct()

    /** Fallback order: CUSTOM > CLOUDFLARE > AUTO (local resolver first). */
    private fun finalTag(
        dnsMode: DnsMode,
        custom: List<String>,
    ): String =
        when {
            dnsMode == DnsMode.CUSTOM && custom.isNotEmpty() -> customDnsTag(0)
            dnsMode == DnsMode.CLOUDFLARE -> REMOTE_DNS_TAG
            else -> LOCAL_DNS_TAG
        }

    private fun customDnsTag(index: Int): String = "$CUSTOM_DNS_TAG_PREFIX${index + 1}"
}
