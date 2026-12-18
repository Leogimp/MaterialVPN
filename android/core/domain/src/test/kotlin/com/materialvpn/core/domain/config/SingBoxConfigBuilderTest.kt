package com.materialvpn.core.domain.config

import com.materialvpn.core.domain.REALITY_LINK
import com.materialvpn.core.domain.SAMPLE_SS_LINK
import com.materialvpn.core.domain.model.DnsMode
import com.materialvpn.core.domain.parseProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SingBoxConfigBuilderTest {
    @Test
    fun defaultConfigHasNoClashListenerPathsOrStack() {
        val config = SingBoxConfigBuilder.build(parseProfile(REALITY_LINK))
        assertEquals("warn", config.jsonObject("log").string("level"))
        assertNull(config.jsonObject("log")["output"])
        assertNull(config["experimental"])
        assertFalse(config.toString().contains("clash_api"))
        assertFalse(config.toString().contains("19090"))

        val tun = config.jsonArray("inbounds").single().jsonObject
        assertEquals(1400, tun.int("mtu"))
        assertNull(tun["stack"])
        assertEquals(1, tun.jsonArray("address").size)
        assertTrue(config.toString().contains("prefer_ipv4"))
    }

    @Test
    fun explicitIpv6AndLegacyStackAreReflectedInConfig() {
        val config =
            SingBoxConfigBuilder.build(
                profile = parseProfile(REALITY_LINK),
                mtu = 1280,
                includeIPv6 = true,
                legacyStack = " gVisOr ",
            )
        val tun = config.jsonArray("inbounds").single().jsonObject
        assertEquals(1280, tun.int("mtu"))
        assertEquals(2, tun.jsonArray("address").size)
        assertEquals("gvisor", tun.string("stack"))
    }

    @Test
    fun shadowsocksConfigContainsShadowTlsProxyAndDirectOutbounds() {
        val profile =
            parseProfile(SAMPLE_SS_LINK).copy(
                shadowTlsPort = 443,
                shadowTlsPassword = "secret",
            )
        val outbounds = SingBoxConfigBuilder.build(profile).jsonArray("outbounds")
        assertEquals(listOf("shadowtls", "shadowsocks", "direct"), outbounds.map { it.jsonObject.string("type") })
        assertEquals("shadowtls-out", outbounds[1].jsonObject.string("detour"))
    }

    @Test
    fun clashApiBlockIsEmittedOnlyWhenRequested() {
        val withClash =
            SingBoxConfigBuilder.build(
                profile = parseProfile(REALITY_LINK),
                clashApiEndpoint = "127.0.0.1:19090",
                clashApiSecret = "secret",
            )
        val clash = withClash.jsonObject("experimental").jsonObject("clash_api")
        assertEquals("127.0.0.1:19090", clash.string("external_controller"))
        assertEquals("secret", clash.string("secret"))

        val withoutSecret = SingBoxConfigBuilder.build(parseProfile(REALITY_LINK), clashApiEndpoint = "127.0.0.1:19090")
        assertTrue(withoutSecret.jsonObject("experimental").jsonObject("clash_api")["secret"] == null)
    }

    @Test
    fun dnsModeAndCustomServersArePlumbedIntoConfig() {
        val custom =
            SingBoxConfigBuilder
                .build(parseProfile(REALITY_LINK), dnsMode = DnsMode.CUSTOM, customDnsServers = "8.8.8.8")
                .jsonObject("dns")
        assertEquals("dns-custom-1", custom.string("final"))
        val auto = SingBoxConfigBuilder.build(parseProfile(REALITY_LINK)).jsonObject("dns")
        assertEquals("dns-local", auto.string("final"))
    }

    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.int

    private fun JsonObject.jsonObject(key: String): JsonObject = getValue(key).jsonObject

    private fun JsonObject.jsonArray(key: String) = getValue(key).jsonArray
}
