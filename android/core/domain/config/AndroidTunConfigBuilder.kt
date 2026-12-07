package com.materialvpn.core.domain.config

import com.materialvpn.core.domain.model.VlessProfile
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
        normalizeLegacyStack(legacyStack)?.let { put("stack", it) }
        // Improves UDP mapping stability (QUIC/games) with no TCP throughput cost.
        put("endpoint_independent_nat", true)
    }

    fun buildDns(): JsonObject = buildJsonObject {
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
        }
        put("final", REMOTE_DNS_TAG)
        put("strategy", "prefer_ipv4")
    }

    fun buildRoute(profile: VlessProfile): JsonObject = buildJsonObject {
        putJsonArray("rules") {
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
}
