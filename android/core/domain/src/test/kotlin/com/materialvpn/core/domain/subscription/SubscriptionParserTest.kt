package com.materialvpn.core.domain.subscription

import com.materialvpn.core.domain.REALITY_LINK
import com.materialvpn.core.domain.SIMPLE_SS_LINK
import com.materialvpn.core.domain.TEST_UUID
import com.materialvpn.core.domain.base64
import com.materialvpn.core.domain.base64Url
import com.materialvpn.core.domain.model.ProxyKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionParserTest {
    @Test
    fun base64SingleShadowsocksLineWithoutNewlineParses() {
        val body = base64(SIMPLE_SS_LINK)
        val result = SubscriptionParser.parse(body) as SubscriptionParseResult.Success
        assertEquals(1, result.profiles.size)
        val profile = result.profiles.single()
        assertEquals(ProxyKind.SHADOWSOCKS, profile.kind)
        assertEquals("1.2.3.4", profile.host)
        assertEquals(443, profile.port)
    }

    @Test
    fun plainTextSingleShadowsocksLineParses() {
        val result = SubscriptionParser.parse(SIMPLE_SS_LINK) as SubscriptionParseResult.Success
        assertEquals(1, result.profiles.size)
        assertEquals(ProxyKind.SHADOWSOCKS, result.profiles.single().kind)
    }

    @Test
    fun base64SingleVlessLineWithoutNewlineParses() {
        val link =
            "vless://11111111-1111-1111-1111-111111111111@1.2.3.4:443" +
                "?encryption=none&security=tls&sni=example.com&type=tcp#vless"
        val result = SubscriptionParser.parse(base64(link)) as SubscriptionParseResult.Success
        assertEquals(1, result.profiles.size)
        assertEquals(ProxyKind.VLESS, result.profiles.single().kind)
    }

    @Test
    fun base64UrlBodyWithCommentsParses() {
        val text = "# comment\n$REALITY_LINK\n// another comment\n$SIMPLE_SS_LINK\n"
        val result = SubscriptionParser.parse(base64Url(text)) as SubscriptionParseResult.Success
        assertEquals(listOf(ProxyKind.VLESS, ProxyKind.SHADOWSOCKS), result.profiles.map { it.kind })
    }

    @Test
    fun lineWrappedBase64BodyParses() {
        val encoded = base64("$REALITY_LINK\n$SIMPLE_SS_LINK")
        val body = encoded.chunked(24).joinToString("\r\n")
        val result = SubscriptionParser.parse(body) as SubscriptionParseResult.Success
        assertEquals(2, result.profiles.size)
    }

    @Test
    fun plainTextCommentsUnsupportedAndMalformedLinesAreSkipped() {
        val body =
            """
            # comment
            // comment
            vmess://unsupported
            vless://not-a-uuid@h:443
            $SIMPLE_SS_LINK
            """.trimIndent()
        val result = SubscriptionParser.parse(body) as SubscriptionParseResult.Success
        assertEquals(1, result.profiles.size)
        assertEquals("1.2.3.4", result.profiles.single().host)
    }

    @Test
    fun bodyOverFiveMegabytesIsRejected() {
        val body = "x".repeat(SubscriptionParser.MAX_BODY_BYTES + 1)
        val result = SubscriptionParser.parse(body)
        assertTrue(result is SubscriptionParseResult.Failure)
        assertEquals(SubscriptionParseError.BODY_TOO_LARGE, result.error)
    }

    @Test
    fun bodyLimitCountsUtf8BytesRatherThanCharacters() {
        val body = "é".repeat(SubscriptionParser.MAX_BODY_BYTES / 2 + 1)
        val result = SubscriptionParser.parse(body)
        assertTrue(result is SubscriptionParseResult.Failure)
        assertEquals(SubscriptionParseError.BODY_TOO_LARGE, result.error)
    }

    @Test
    fun moreThanTenThousandValidProfilesIsRejected() {
        val line = "vless://$TEST_UUID@h:443?type=tcp"
        val body = List(SubscriptionParser.MAX_PROFILES + 1) { line }.joinToString("\n")
        val result = SubscriptionParser.parse(body)
        assertTrue(result is SubscriptionParseResult.Failure)
        assertEquals(SubscriptionParseError.PROFILE_LIMIT_EXCEEDED, result.error)
    }

    @Test
    fun exactlyTenThousandProfilesIsAccepted() {
        val line = "vless://$TEST_UUID@h:443?type=tcp"
        val body = List(SubscriptionParser.MAX_PROFILES) { line }.joinToString("\n")
        val result = SubscriptionParser.parse(body) as SubscriptionParseResult.Success
        assertEquals(SubscriptionParser.MAX_PROFILES, result.profiles.size)
    }

    @Test
    fun invalidBase64FallsBackToPlainTextAndReturnsNoProfiles() {
        val result = SubscriptionParser.parse("%%%not-base64%%%") as SubscriptionParseResult.Success
        assertTrue(result.profiles.isEmpty())
    }
}
