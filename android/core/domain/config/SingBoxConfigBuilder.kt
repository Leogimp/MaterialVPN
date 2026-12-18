package com.materialvpn.core.domain.config

import com.materialvpn.core.domain.model.DnsMode
import com.materialvpn.core.domain.model.VlessProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

object SingBoxConfigBuilder {
    /**
     * Builds a sing-box/libbox configuration.
     *
     * When [clashApiEndpoint] is non-null the Clash API listener is enabled so
     * the running engine can be probed for readiness and polled for traffic
     * counters, mirroring the Windows core controller. The secret is never
     * logged and travels only between the tunnel controller and the engine.
     */
    fun build(
        profile: VlessProfile,
        mtu: Int = AndroidTunConfigBuilder.DEFAULT_MTU,
        includeIPv6: Boolean = false,
        legacyStack: String? = null,
        dnsMode: DnsMode = DnsMode.AUTO,
        customDnsServers: String = "",
        clashApiEndpoint: String? = null,
        clashApiSecret: String? = null,
    ): JsonObject = buildJsonObject {
        putJsonObject("log") { put("level", "warn") }
        put("dns", AndroidTunConfigBuilder.buildDns(dnsMode, customDnsServers))
        putJsonArray("inbounds") { add(AndroidTunConfigBuilder.build(mtu, includeIPv6, legacyStack)) }
        put("outbounds", OutboundConfigBuilder.buildOutbounds(profile))
        put("route", AndroidTunConfigBuilder.buildRoute(profile))
        if (clashApiEndpoint != null) {
            putJsonObject("experimental") {
                putJsonObject("clash_api") {
                    put("external_controller", clashApiEndpoint)
                    if (!clashApiSecret.isNullOrEmpty()) put("secret", clashApiSecret)
                }
            }
        }
    }
}
