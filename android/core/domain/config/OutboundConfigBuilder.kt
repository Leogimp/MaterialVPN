package com.materialvpn.core.domain.config

import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.model.VlessSecurity
import com.materialvpn.core.domain.model.VlessTransport
import com.materialvpn.core.domain.parser.internal.isIpLiteral
import com.materialvpn.core.domain.parser.internal.isValidIpv6
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

object OutboundConfigBuilder {
    const val PROXY_TAG = "proxy"
    const val DIRECT_TAG = "direct"
    const val SHADOW_TLS_TAG = "shadowtls-out"

    /** Includes the optional ShadowTLS hop before the proxy and the direct outbound last. */
    fun buildOutbounds(profile: VlessProfile): JsonArray = buildJsonArray {
        buildShadowTlsOutbound(profile)?.let(::add)
        add(buildProxyOutbound(profile))
        add(buildDirectOutbound())
    }

    fun buildProxyOutbound(profile: VlessProfile): JsonObject = when (profile.kind) {
        ProxyKind.VLESS -> buildVlessOutbound(profile)
        ProxyKind.SHADOWSOCKS -> buildShadowsocksOutbound(profile)
    }

    fun buildShadowTlsOutbound(profile: VlessProfile): JsonObject? {
        if (profile.kind != ProxyKind.SHADOWSOCKS) return null
        val port = profile.shadowTlsPort ?: return null
        val password = profile.shadowTlsPassword?.takeIf(String::isNotEmpty) ?: return null
        return buildJsonObject {
            put("type", "shadowtls")
            put("tag", SHADOW_TLS_TAG)
            put("server", profile.host)
            put("server_port", port)
            put("version", profile.shadowTlsVersion)
            put("password", password)
            putJsonObject("tls") {
                put("enabled", true)
                put("server_name", profile.shadowTlsSni?.takeIf(String::isNotEmpty) ?: profile.host)
            }
        }
    }

    fun buildDirectOutbound(): JsonObject = buildJsonObject {
        put("type", "direct")
        put("tag", DIRECT_TAG)
    }

    fun buildServerRouteRule(profile: VlessProfile): JsonObject = buildJsonObject {
        val host = profile.host
        if (isIpLiteral(host)) {
            val prefix = if (isValidIpv6(host)) "/128" else "/32"
            putJsonArray("ip_cidr") { add(host + prefix) }
        } else {
            putJsonArray("domain") { add(host) }
        }
        put("outbound", DIRECT_TAG)
    }

    private fun buildVlessOutbound(profile: VlessProfile): JsonObject = buildJsonObject {
        put("type", "vless")
        put("tag", PROXY_TAG)
        put("server", profile.host)
        put("server_port", profile.port)
        put("uuid", profile.uuid.toString())
        if (profile.flow.isNotEmpty()) put("flow", profile.flow)
        buildTls(profile)?.let { put("tls", it) }
        buildTransport(profile)?.let { put("transport", it) }
    }

    private fun buildShadowsocksOutbound(profile: VlessProfile): JsonObject = buildJsonObject {
        put("type", "shadowsocks")
        put("tag", PROXY_TAG)
        put("server", profile.host)
        put("server_port", profile.port)
        put("method", profile.ssMethod)
        put("password", profile.ssPassword)
        if (buildShadowTlsOutbound(profile) != null) put("detour", SHADOW_TLS_TAG)
    }

    private fun buildTls(profile: VlessProfile): JsonObject? {
        if (profile.security == VlessSecurity.NONE) return null
        return buildJsonObject {
            put("enabled", true)
            put("server_name", profile.sni.ifEmpty { profile.host })
            if (profile.alpn.isNotEmpty()) {
                putJsonArray("alpn") { profile.alpn.forEach(::add) }
            }
            if (profile.allowInsecure) put("insecure", true)

            if (profile.security == VlessSecurity.REALITY) {
                putJsonObject("utls") {
                    put("enabled", true)
                    put("fingerprint", profile.fp.ifEmpty { "chrome" })
                }
                putJsonObject("reality") {
                    put("enabled", true)
                    put("public_key", profile.pbk)
                    put("short_id", profile.sid)
                }
            } else if (profile.fp.isNotEmpty()) {
                putJsonObject("utls") {
                    put("enabled", true)
                    put("fingerprint", profile.fp)
                }
            }
        }
    }

    private fun buildTransport(profile: VlessProfile): JsonObject? = when (profile.transport) {
        VlessTransport.TCP -> null
        VlessTransport.WS -> buildJsonObject {
            put("type", "ws")
            put("path", profile.path.ifEmpty { "/" })
            if (profile.transportHost.isNotEmpty()) {
                putJsonObject("headers") { put("Host", profile.transportHost) }
            }
        }
        VlessTransport.GRPC -> buildJsonObject {
            put("type", "grpc")
            put("service_name", profile.serviceName)
        }
        VlessTransport.H2, VlessTransport.HTTP -> buildJsonObject {
            put("type", "http")
            put("path", profile.path.ifEmpty { "/" })
            if (profile.transportHost.isNotEmpty()) {
                putJsonArray("host") { add(profile.transportHost) }
            }
        }
        VlessTransport.HTTP_UPGRADE -> buildJsonObject {
            put("type", "httpupgrade")
            put("path", profile.path.ifEmpty { "/" })
            put("host", profile.transportHost)
        }
        VlessTransport.XHTTP -> buildJsonObject {
            put("type", "xhttp")
            put("path", profile.path.ifEmpty { "/" })
            put("host", profile.transportHost)
            if (profile.mode.isNotEmpty()) put("mode", profile.mode)
        }
    }
}
