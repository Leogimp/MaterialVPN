package com.materialvpn.core.domain.config

import com.materialvpn.core.domain.REALITY_LINK
import com.materialvpn.core.domain.SAMPLE_SS_LINK
import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.VlessSecurity
import com.materialvpn.core.domain.model.VlessTransport
import com.materialvpn.core.domain.parseProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboundConfigBuilderTest {
    @Test
    fun realityFieldsMatchDesktopOutput() {
        val outbound = OutboundConfigBuilder.buildProxyOutbound(parseProfile(REALITY_LINK))
        assertEquals("vless", outbound.string("type"))
        assertEquals("proxy", outbound.string("tag"))
        assertEquals("203.0.113.1", outbound.string("server"))
        assertEquals(443, outbound.int("server_port"))
        assertEquals("11111111-2222-3333-4444-555555555555", outbound.string("uuid"))

        val tls = outbound.jsonObject("tls")
        assertEquals("example.com", tls.string("server_name"))
        assertEquals("chrome", tls.jsonObject("utls").string("fingerprint"))
        val reality = tls.jsonObject("reality")
        assertEquals("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", reality.string("public_key"))
        assertEquals("0123456789abcdef", reality.string("short_id"))
        assertNull(outbound["transport"])
        assertNull(outbound["multiplex"])
    }

    @Test
    fun tlsIncludesAlpnFingerprintAndPreservedInsecureFlag() {
        val profile =
            parseProfile(REALITY_LINK).copy(
                security = VlessSecurity.TLS,
                allowInsecure = true,
                alpn = listOf("h2", "http/1.1"),
                fp = "firefox",
            )
        val tls = OutboundConfigBuilder.buildProxyOutbound(profile).jsonObject("tls")
        assertTrue(tls.boolean("enabled"))
        assertTrue(tls.boolean("insecure"))
        assertEquals("firefox", tls.jsonObject("utls").string("fingerprint"))
        assertEquals(listOf("h2", "http/1.1"), tls.jsonArray("alpn").map { it.jsonPrimitive.content })
        assertNull(tls["reality"])
    }

    @Test
    fun insecureFlagIsOmittedWhenFalse() {
        val tls =
            OutboundConfigBuilder
                .buildProxyOutbound(
                    parseProfile(REALITY_LINK).copy(security = VlessSecurity.TLS, allowInsecure = false),
                ).jsonObject("tls")
        assertNull(tls["insecure"])
    }

    @Test
    fun flowIsEmittedAndTcpTransportIsOmitted() {
        val outbound =
            OutboundConfigBuilder.buildProxyOutbound(
                parseProfile(REALITY_LINK).copy(flow = "xtls-rprx-vision"),
            )
        assertEquals("xtls-rprx-vision", outbound.string("flow"))
        assertNull(outbound["transport"])
    }

    @Test
    fun webSocketAndGrpcTransportsMatchDesktopSemantics() {
        val ws =
            OutboundConfigBuilder
                .buildProxyOutbound(
                    parseProfile(REALITY_LINK).copy(transport = VlessTransport.WS, transportHost = "cdn.example.com"),
                ).jsonObject("transport")
        assertEquals("ws", ws.string("type"))
        assertEquals("/", ws.string("path"))
        assertEquals("cdn.example.com", ws.jsonObject("headers").string("Host"))

        val grpc =
            OutboundConfigBuilder
                .buildProxyOutbound(
                    parseProfile(REALITY_LINK).copy(transport = VlessTransport.GRPC, serviceName = "mygrpc"),
                ).jsonObject("transport")
        assertEquals("grpc", grpc.string("type"))
        assertEquals("mygrpc", grpc.string("service_name"))
    }

    @Test
    fun httpTransportsMatchDesktopSemantics() {
        val base = parseProfile(REALITY_LINK).copy(path = "/custom", transportHost = "cdn.example.com")
        for (transport in listOf(VlessTransport.H2, VlessTransport.HTTP)) {
            val http =
                OutboundConfigBuilder
                    .buildProxyOutbound(
                        base.copy(transport = transport),
                    ).jsonObject("transport")
            assertEquals("http", http.string("type"))
            assertEquals("/custom", http.string("path"))
            assertEquals(listOf("cdn.example.com"), http.jsonArray("host").map { it.jsonPrimitive.content })
        }
    }

    @Test
    fun httpUpgradeAndXhttpIncludeHostEvenWhenEmpty() {
        val base = parseProfile(REALITY_LINK)
        for (transport in listOf(VlessTransport.HTTP_UPGRADE, VlessTransport.XHTTP)) {
            val outbound = OutboundConfigBuilder.buildProxyOutbound(base.copy(transport = transport))
            val config = outbound.jsonObject("transport")
            assertEquals(
                if (transport ==
                    VlessTransport.HTTP_UPGRADE
                ) {
                    "httpupgrade"
                } else {
                    "xhttp"
                },
                config.string("type"),
            )
            assertEquals("/", config.string("path"))
            assertEquals("", config.string("host"))
        }
    }

    @Test
    fun shadowsocksShadowTlsChainOrderAndDetourMatchDesktop() {
        val profile =
            parseProfile(SAMPLE_SS_LINK).copy(
                shadowTlsPort = 443,
                shadowTlsPassword = "chain-password",
                shadowTlsSni = "example.com",
                shadowTlsVersion = 3,
            )
        val outbounds = OutboundConfigBuilder.buildOutbounds(profile)
        assertEquals(listOf("shadowtls", "shadowsocks", "direct"), outbounds.map { it.jsonObject.string("type") })
        val shadowTls = outbounds[0].jsonObject
        assertEquals(443, shadowTls.int("server_port"))
        assertEquals(3, shadowTls.int("version"))
        assertEquals("example.com", shadowTls.jsonObject("tls").string("server_name"))
        val shadowsocks = outbounds[1].jsonObject
        assertEquals("shadowtls-out", shadowsocks.string("detour"))
        assertEquals(profile.ssMethod, shadowsocks.string("method"))
    }

    @Test
    fun shadowTlsSniFallsBackToHostAndMissingPasswordDisablesChain() {
        val profile = parseProfile(SAMPLE_SS_LINK).copy(shadowTlsPort = 443, shadowTlsPassword = "secret")
        val shadowTls = OutboundConfigBuilder.buildShadowTlsOutbound(profile)!!
        assertEquals(profile.host, shadowTls.jsonObject("tls").string("server_name"))
        assertNull(OutboundConfigBuilder.buildShadowTlsOutbound(profile.copy(shadowTlsPassword = null)))
        assertNull(OutboundConfigBuilder.buildShadowTlsOutbound(profile.copy(shadowTlsPassword = "")))
    }

    @Test
    fun plainShadowsocksHasNoDetour() {
        val outbound = OutboundConfigBuilder.buildProxyOutbound(parseProfile(SAMPLE_SS_LINK))
        assertEquals(ProxyKind.SHADOWSOCKS, parseProfile(SAMPLE_SS_LINK).kind)
        assertEquals("shadowsocks", outbound.string("type"))
        assertNull(outbound["detour"])
    }

    @Test
    fun serverRouteRulesHandleDomainIpv4AndIpv6() {
        val base = parseProfile(REALITY_LINK)
        assertEquals(
            listOf("example.com"),
            OutboundConfigBuilder
                .buildServerRouteRule(base.copy(host = "example.com"))
                .jsonArray("domain")
                .map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("203.0.113.1/32"),
            OutboundConfigBuilder.buildServerRouteRule(base).jsonArray("ip_cidr").map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("2001:db8::1/128"),
            OutboundConfigBuilder
                .buildServerRouteRule(base.copy(host = "2001:db8::1"))
                .jsonArray("ip_cidr")
                .map { it.jsonPrimitive.content },
        )
    }

    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.int

    private fun JsonObject.boolean(key: String): Boolean = getValue(key).jsonPrimitive.boolean

    private fun JsonObject.jsonObject(key: String): JsonObject = getValue(key).jsonObject

    private fun JsonObject.jsonArray(key: String) = getValue(key).jsonArray
}
