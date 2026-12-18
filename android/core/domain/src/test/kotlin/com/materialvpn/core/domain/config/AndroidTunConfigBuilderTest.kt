package com.materialvpn.core.domain.config

import com.materialvpn.core.domain.REALITY_LINK
import com.materialvpn.core.domain.model.DnsMode
import com.materialvpn.core.domain.parseProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidTunConfigBuilderTest {
    @Test
    fun defaultsAreMtu1400Ipv4OnlyAndStackOmitted() {
        val tun = AndroidTunConfigBuilder.build()
        assertEquals("tun", tun.string("type"))
        assertEquals("tun-in", tun.string("tag"))
        assertEquals(1400, tun.int("mtu"))
        assertTrue(tun.boolean("auto_route"))
        assertNull(tun["interface_name"])
        assertNull(tun["strict_route"])
        assertEquals(listOf("172.19.0.1/30"), tun.jsonArray("address").map { it.jsonPrimitive.content })
        assertNull(tun["stack"])
        assertTrue(tun.boolean("endpoint_independent_nat"))
        // Legacy inbound sniff fields were removed in sing-box 1.13; sniffing
        // is now a route rule action instead.
        assertNull(tun["sniff"])
        assertNull(tun["sniff_override_destination"])
    }

    @Test
    fun nonPositiveMtuFallsBackToDefault() {
        assertEquals(1400, AndroidTunConfigBuilder.build(mtu = 0).int("mtu"))
        assertEquals(1400, AndroidTunConfigBuilder.build(mtu = -1).int("mtu"))
        assertEquals(1280, AndroidTunConfigBuilder.build(mtu = 1280).int("mtu"))
    }

    @Test
    fun ipv6IsIncludedOnlyWhenExplicitlyEnabled() {
        val addresses = AndroidTunConfigBuilder.build(includeIPv6 = true).jsonArray("address")
        assertEquals(listOf("172.19.0.1/30", "fd00::1/126"), addresses.map { it.jsonPrimitive.content })
        assertFalse(
            AndroidTunConfigBuilder.build(includeIPv6 = false).jsonArray("address").any {
                it.jsonPrimitive.content.contains(':')
            },
        )
    }

    @Test
    fun validatedLegacyStacksAreNormalizedAndIncludedOnlyOnRequest() {
        for (stack in listOf("system", "gvisor", "mixed", " gVisOr ")) {
            assertEquals(stack.trim().lowercase(), AndroidTunConfigBuilder.build(legacyStack = stack).string("stack"))
        }
        assertNull(AndroidTunConfigBuilder.build(legacyStack = "bogus")["stack"])
        assertNull(AndroidTunConfigBuilder.build(legacyStack = "")["stack"])
    }

    @Test
    fun dnsAutoResolvesLocallyFirstWithEncryptedFallbackDefined() {
        val dns = AndroidTunConfigBuilder.buildDns()
        val servers = dns.jsonArray("servers")
        val remote = servers[0].jsonObject
        assertEquals("tls", remote.string("type"))
        assertEquals("1.1.1.1", remote.string("server"))
        assertEquals("proxy", remote.string("detour"))
        val local = servers[1].jsonObject
        assertEquals("local", local.string("type"))
        assertEquals("direct", local.string("detour"))
        // Auto: local resolver first for fast page loads; the encrypted
        // remote server stays defined for the route's domain resolver.
        assertEquals("dns-local", dns.string("final"))
        assertEquals("prefer_ipv4", dns.string("strategy"))
    }

    @Test
    fun dnsCloudflareResolvesOverTlsThroughProxy() {
        val dns = AndroidTunConfigBuilder.buildDns(DnsMode.CLOUDFLARE)
        assertEquals("dns-remote", dns.string("final"))
    }

    @Test
    fun dnsCustomUsesValidServerIpsThroughProxy() {
        val dns = AndroidTunConfigBuilder.buildDns(DnsMode.CUSTOM, "8.8.8.8, bogus.example 9.9.9.9")
        assertEquals("dns-custom-1", dns.string("final"))
        val custom =
            dns.jsonArray("servers").map { it.jsonObject }.filter { it.string("tag").startsWith("dns-custom-") }
        assertEquals(listOf("dns-custom-1", "dns-custom-2"), custom.map { it.string("tag") })
        assertEquals(listOf("8.8.8.8", "9.9.9.9"), custom.map { it.string("server") })
        custom.forEach { server ->
            assertEquals("udp", server.string("type"))
            assertEquals("proxy", server.string("detour"))
        }
    }

    @Test
    fun dnsCustomWithoutValidServersFallsBackToAuto() {
        assertEquals("dns-local", AndroidTunConfigBuilder.buildDns(DnsMode.CUSTOM, "").string("final"))
        assertEquals(
            "dns-local",
            AndroidTunConfigBuilder.buildDns(DnsMode.CUSTOM, "bogus.example").string("final"),
        )
    }

    @Test
    fun customServersKeepOnlyDistinctIpLiterals() {
        assertEquals(
            listOf("8.8.8.8", "2606:4700:4700::1111"),
            AndroidTunConfigBuilder.normalizeCustomServers(" 8.8.8.8, bogus.example;8.8.8.8\t2606:4700:4700::1111\n"),
        )
        assertTrue(AndroidTunConfigBuilder.normalizeCustomServers("").isEmpty())
    }

    @Test
    fun routeRejectsYouTubeQuicThenSendsPrivateRangesAndProxyServerDirect() {
        val route = AndroidTunConfigBuilder.buildRoute(parseProfile(REALITY_LINK))
        val rules = route.jsonArray("rules")
        assertEquals("sniff", rules[0].jsonObject.string("action"))
        assertEquals("tun-in", rules[0].jsonObject.string("inbound"))
        // QUIC on YouTube/Google video hosts is rejected so the apps fall
        // back to the stable proxied TCP path (block outbound is removed in
        // sing-box 1.13, hence the reject rule action).
        assertEquals("quic", rules[1].jsonObject.string("protocol"))
        assertEquals("reject", rules[1].jsonObject.string("action"))
        assertTrue(
            rules[1]
                .jsonObject
                .jsonArray("domain_suffix")
                .map { it.jsonPrimitive.content }
                .contains("googlevideo.com"),
        )
        assertEquals("direct", rules[2].jsonObject.string("outbound"))
        assertTrue(rules[2].jsonObject.boolean("ip_is_private"))
        assertEquals("direct", rules[3].jsonObject.string("outbound"))
        assertEquals(
            listOf("203.0.113.1/32"),
            rules[3].jsonObject.jsonArray("ip_cidr").map { it.jsonPrimitive.content },
        )
        assertEquals("proxy", route.string("final"))
        assertEquals("dns-remote", route.string("default_domain_resolver"))
    }

    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.int

    private fun JsonObject.boolean(key: String): Boolean = getValue(key).jsonPrimitive.boolean

    private fun JsonObject.jsonArray(key: String) = getValue(key).jsonArray

    private fun JsonObject.jsonObject(key: String): JsonObject = getValue(key).jsonObject
}
