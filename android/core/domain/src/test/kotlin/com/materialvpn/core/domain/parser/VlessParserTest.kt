package com.materialvpn.core.domain.parser

import com.materialvpn.core.domain.REALITY_LINK
import com.materialvpn.core.domain.TEST_UUID
import com.materialvpn.core.domain.base64
import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.VlessParseResult
import com.materialvpn.core.domain.model.VlessSecurity
import com.materialvpn.core.domain.model.VlessTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VlessParserTest {
    @Test
    fun realityLinkParsesExpectedFields() {
        val result = VlessParser.parse(REALITY_LINK)
        assertTrue(result.error.orEmpty(), result.isSuccess)
        val profile = result.profile!!
        assertEquals("VLESS REALITY-CLIENT-TEST", profile.name)
        assertEquals(VlessSecurity.REALITY, profile.security)
        assertEquals("example.com", profile.sni)
        assertEquals("/abc", profile.spx)
        assertEquals("", profile.flow)
        assertEquals("VLESS REALITY", profile.description)
        assertEquals("chrome", profile.fp)
        assertEquals("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", profile.pbk)
        assertTrue(profile.supportX25519Mlkem768)
    }

    @Test
    fun tcpPlainParses() {
        val profile =
            VlessParser
                .parse(
                    "vless://$TEST_UUID@example.com:8443?security=none&type=tcp#TCP",
                ).profile!!
        assertEquals("example.com", profile.host)
        assertEquals(8443, profile.port)
        assertEquals(VlessSecurity.NONE, profile.security)
        assertEquals(VlessTransport.TCP, profile.transport)
        assertEquals("TCP", profile.name)
    }

    @Test
    fun wsTlsParses() {
        val profile =
            VlessParser
                .parse(
                    "vless://$TEST_UUID@example.com:443?security=tls&sni=example.com&type=ws&path=%2Fws&host=cdn.example.com#WS",
                ).profile!!
        assertEquals(VlessSecurity.TLS, profile.security)
        assertEquals(VlessTransport.WS, profile.transport)
        assertEquals("/ws", profile.path)
        assertEquals("cdn.example.com", profile.transportHost)
    }

    @Test
    fun grpcParsesServiceNameAliases() {
        val camelCase =
            VlessParser
                .parse(
                    "vless://$TEST_UUID@example.com:443?security=tls&type=grpc&serviceName=mygrpc#G",
                ).profile!!
        val snakeCase =
            VlessParser
                .parse(
                    "vless://$TEST_UUID@example.com:443?type=grpc&service_name=mygrpc",
                ).profile!!
        assertEquals(VlessTransport.GRPC, camelCase.transport)
        assertEquals("mygrpc", camelCase.serviceName)
        assertEquals("mygrpc", snakeCase.serviceName)
    }

    @Test
    fun percentEncodedSpxAndPathDecode() {
        val profile =
            VlessParser
                .parse(
                    "vless://$TEST_UUID@h:443?spx=%2Fabc&type=ws&path=%2Fweb%20socket",
                ).profile!!
        assertEquals("/abc", profile.spx)
        assertEquals("/web socket", profile.path)

        val doubleEncoded =
            VlessParser
                .parse(
                    "vless://$TEST_UUID@h:443?spx=%252Fabc&type=ws&path=%252Fws",
                ).profile!!
        assertEquals("/abc", doubleEncoded.spx)
        assertEquals("/ws", doubleEncoded.path)
    }

    @Test
    fun unknownParamsArePreserved() {
        val profile =
            VlessParser
                .parse(
                    "vless://$TEST_UUID@h:443?foo=bar&type=tcp#name?fragmentKey=fragmentValue",
                ).profile!!
        assertEquals("bar", profile.unknownParams["foo"])
        assertEquals("fragmentValue", profile.unknownParams["fragmentKey"])
    }

    @Test
    fun malformedInputReturnsErrorWithoutThrowing() {
        val result = VlessParser.parse("not a link")
        assertFalse(result.isSuccess)
        assertNotNull(result.error)
        assertTrue(result is VlessParseResult.Failure)
    }

    @Test
    fun omittedPortDefaultsTo443() {
        val profile = VlessParser.parse("vless://$TEST_UUID@example.com?type=tcp").profile!!
        assertEquals(443, profile.port)
    }

    @Test
    fun unknownSecurityIsRejected() {
        val result = VlessParser.parse("vless://$TEST_UUID@h:443?security=obscure&type=tcp")
        assertFalse(result.isSuccess)
        assertTrue(result.error!!.contains("security", ignoreCase = true))
    }

    @Test
    fun emptySecurityIsRejected() {
        val result = VlessParser.parse("vless://$TEST_UUID@h:443?security=&type=tcp")
        assertFalse(result.isSuccess)
    }

    @Test
    fun unknownTransportIsRejected() {
        val result = VlessParser.parse("vless://$TEST_UUID@h:443?security=tls&type=quic")
        assertFalse(result.isSuccess)
        assertTrue(result.error!!.contains("transport", ignoreCase = true))
    }

    @Test
    fun invalidUuidIsRejected() {
        for (uuid in listOf("not-a-uuid", "11111111-2222-3333-4444", "1111111122223333444455555555555555z")) {
            assertFalse(VlessParser.parse("vless://$uuid@h:443").isSuccess)
        }
    }

    @Test
    fun invalidHostsAreRejected() {
        val hosts = listOf("bad_host", "-bad.example", "example..com", "999.1.1.1", "[not-ipv6]")
        for (host in hosts) {
            assertFalse("Host should be rejected: $host", VlessParser.parse("vless://$TEST_UUID@$host:443").isSuccess)
        }
    }

    @Test
    fun invalidPortsAreRejected() {
        for (authority in listOf("h:0", "h:65536", "h:abc", "h:", "h:999999999999999999999")) {
            assertFalse(
                "Authority should be rejected: $authority",
                VlessParser.parse("vless://$TEST_UUID@$authority").isSuccess,
            )
        }
    }

    @Test
    fun percentEncodedAndLiteralControlCharactersAreRejected() {
        assertFalse(VlessParser.parse("vless://$TEST_UUID@h:443?path=%0A").isSuccess)
        assertFalse(VlessParser.parse("vless://$TEST_UUID@h:443#bad\u0000name").isSuccess)
    }

    @Test
    fun allowInsecureFlagIsPreservedForLaterConfirmation() {
        for (value in listOf("true", "1", "yes", "TRUE")) {
            assertTrue(
                VlessParser.parse("vless://$TEST_UUID@h:443?security=tls&allowInsecure=$value").profile!!.allowInsecure,
            )
        }
        for (value in listOf("false", "0", "no")) {
            assertFalse(
                VlessParser.parse("vless://$TEST_UUID@h:443?security=tls&allowInsecure=$value").profile!!.allowInsecure,
            )
        }
    }

    @Test
    fun allSupportedTransportsParse() {
        val expected =
            mapOf(
                "tcp" to VlessTransport.TCP,
                "ws" to VlessTransport.WS,
                "grpc" to VlessTransport.GRPC,
                "h2" to VlessTransport.H2,
                "http" to VlessTransport.HTTP,
                "httpupgrade" to VlessTransport.HTTP_UPGRADE,
                "xhttp" to VlessTransport.XHTTP,
            )
        for ((value, transport) in expected) {
            val profile = VlessParser.parse("vless://$TEST_UUID@h:443?type=$value").profile!!
            assertEquals(transport, profile.transport)
        }
    }

    @Test
    fun queryDescriptionAndPlusInFragmentNameArePreserved() {
        val profile =
            VlessParser
                .parse(
                    "vless://$TEST_UUID@h:443?serverDescription=${base64("from query")}#A+B",
                ).profile!!
        assertEquals("A+B", profile.name)
        assertEquals("from query", profile.description)
    }

    @Test
    fun bracketedIpv6EndpointParses() {
        val profile = VlessParser.parse("vless://$TEST_UUID@[2001:db8::1]:8443?type=tcp").profile!!
        assertEquals("2001:db8::1", profile.host)
        assertEquals(8443, profile.port)
    }

    @Test
    fun schemeAndKnownValuesAreCaseInsensitive() {
        val profile = VlessParser.parse("VLESS://$TEST_UUID@h:443?SECURITY=TLS&TYPE=WS").profile!!
        assertEquals(ProxyKind.VLESS, profile.kind)
        assertEquals(VlessSecurity.TLS, profile.security)
        assertEquals(VlessTransport.WS, profile.transport)
    }

    @Test
    fun compactUuidMatchesDesktopAcceptance() {
        val profile = VlessParser.parse("vless://11111111222233334444555555555555@h:443").profile!!
        assertEquals(TEST_UUID, profile.uuid.toString())
    }
}
