package com.materialvpn.core.domain.parser

import com.materialvpn.core.domain.SAMPLE_SS_LINK
import com.materialvpn.core.domain.base64
import com.materialvpn.core.domain.base64Url
import com.materialvpn.core.domain.model.ProxyKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ShadowsocksParserTest {
    @Test
    fun sip002DesktopFixtureParses() {
        val profile = VlessParser.parse(SAMPLE_SS_LINK).profile!!
        assertEquals(ProxyKind.SHADOWSOCKS, profile.kind)
        assertEquals("203.0.113.10", profile.host)
        assertEquals(8443, profile.port)
        assertEquals("2022-blake3-aes-256-gcm", profile.ssMethod)
        assertTrue(profile.ssPassword.startsWith("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="))
        assertEquals("ss-node", profile.name)
    }

    @Test
    fun legacyFullBase64LinkParsesPasswordContainingColon() {
        val inner = "2022-blake3-aes-256-gcm:PASS1:PASS2@1.2.3.4:9999"
        val profile = VlessParser.parse("ss://${base64(inner)}#legacy").profile!!
        assertEquals(ProxyKind.SHADOWSOCKS, profile.kind)
        assertEquals("1.2.3.4", profile.host)
        assertEquals(9999, profile.port)
        assertEquals("PASS1:PASS2", profile.ssPassword)
        assertEquals("legacy", profile.name)
    }

    @Test
    fun unpaddedBase64UrlUserInfoParses() {
        val userInfo = base64Url("aes-256-gcm:url-password")
        val profile = ShadowsocksParser.parse("ss://$userInfo@example.com:8388#url").profile!!
        assertEquals("aes-256-gcm", profile.ssMethod)
        assertEquals("url-password", profile.ssPassword)
    }

    @Test
    fun percentEncodedPlainUserInfoParses() {
        val profile = ShadowsocksParser.parse("ss://aes-256-gcm:p%40ss%3Aword@example.com:8388").profile!!
        assertEquals("p@ss:word", profile.ssPassword)
        assertEquals("example.com", profile.name)
    }

    @Test
    fun shadowTlsFieldsAndUnknownPluginParamArePreserved() {
        val userInfo = base64("aes-256-gcm:password")
        val profile =
            ShadowsocksParser
                .parse(
                    "ss://$userInfo@example.com:8388?shadowtls-port=443&shadowtls-password=secret&shadowtls-sni=Example.com&shadowtls-version=2&plugin=v2ray-plugin",
                ).profile!!
        assertEquals(443, profile.shadowTlsPort)
        assertEquals("secret", profile.shadowTlsPassword)
        assertEquals("Example.com", profile.shadowTlsSni)
        assertEquals(2, profile.shadowTlsVersion)
        assertEquals("v2ray-plugin", profile.unknownParams["plugin"])
    }

    @Test
    fun stableUuidMatchesDesktopGuidFixture() {
        val userInfo = base64("2022-blake3-aes-256-gcm:testpass")
        val profile = ShadowsocksParser.parse("ss://$userInfo@1.2.3.4:443").profile!!
        assertEquals(UUID.fromString("837281c4-e877-0f53-de82-065c73fa2d22"), profile.uuid)
    }

    @Test
    fun stableUuidNormalizesOnlyDesktopCaseInsensitiveFields() {
        val first =
            ShadowsocksParser.stableShadowsocksUuid(
                host = "EXAMPLE.COM",
                port = 443,
                method = "AES-256-GCM",
                password = "Secret",
                shadowTlsPort = 443,
                shadowTlsPassword = "chain-secret",
                shadowTlsSni = "TLS.EXAMPLE.COM",
                shadowTlsVersion = 3,
            )
        val second =
            ShadowsocksParser.stableShadowsocksUuid(
                host = "example.com",
                port = 443,
                method = "aes-256-gcm",
                password = "Secret",
                shadowTlsPort = 443,
                shadowTlsPassword = "chain-secret",
                shadowTlsSni = "tls.example.com",
                shadowTlsVersion = 3,
            )
        val changedPassword =
            ShadowsocksParser.stableShadowsocksUuid(
                host = "example.com",
                port = 443,
                method = "aes-256-gcm",
                password = "secret",
                shadowTlsPort = 443,
                shadowTlsPassword = "chain-secret",
                shadowTlsSni = "tls.example.com",
                shadowTlsVersion = 3,
            )
        assertEquals(first, second)
        assertNotEquals(first, changedPassword)
    }

    @Test
    fun bracketedIpv6EndpointParses() {
        val userInfo = base64("aes-256-gcm:password")
        val profile = ShadowsocksParser.parse("ss://$userInfo@[2001:db8::2]:8388").profile!!
        assertEquals("2001:db8::2", profile.host)
        assertEquals(8388, profile.port)
    }

    @Test
    fun malformedLinksReturnErrorsWithoutThrowing() {
        val userInfo = base64("aes-256-gcm:password")
        val links =
            listOf(
                "ss://",
                "ss://not-base64!",
                "ss://${base64("aes-256-gcm:@h:443")}",
                "ss://$userInfo@h:0",
                "ss://$userInfo@bad_host:443",
                "ss://$userInfo@h:443?shadowtls-port=70000",
                "ss://$userInfo@h:443?shadowtls-version=4",
                "ss://$userInfo@h:443?path=%00",
            )
        for (link in links) {
            val result = VlessParser.parse(link)
            assertFalse("Link should be rejected: $link", result.isSuccess)
            assertTrue(result.error!!.isNotEmpty())
        }
    }

    @Test
    fun missingShadowTlsPasswordRemainsNull() {
        val userInfo = base64("aes-256-gcm:password")
        val profile = ShadowsocksParser.parse("ss://$userInfo@h:443?shadowtls-port=443").profile!!
        assertEquals(443, profile.shadowTlsPort)
        assertNull(profile.shadowTlsPassword)
    }
}
