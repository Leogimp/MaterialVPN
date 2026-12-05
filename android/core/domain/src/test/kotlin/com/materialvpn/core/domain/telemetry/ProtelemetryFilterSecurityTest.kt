package com.materialvpn.core.domain.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Security regression tests for the Protelemetry export path: remote-caused
 * failures must never be exported as client-caused, and every identifier
 * (IPv6, bare hostnames, odd ports, short keys, base64 credentials) must be
 * redacted before anything leaves the device.
 */
class ProtelemetryFilterSecurityTest {
    @Test
    fun remoteFailuresAreNeverExportedAsClientCaused() {
        val lines =
            listOf(
                "ERROR tls: handshake failed: x509: certificate is invalid",
                "ERROR outbound/vless[main]: tunnel closed: connection reset by remote peer 203.0.113.7",
                "ERROR adapter[main]: dial tcp 203.0.113.10:443: i/o timeout",
                "ERROR server vpn.example.com rejected: duplicate client UUID",
                "ERROR registration with vpn.example.com failed at server startup",
                "WARN transport: remote 2001:db8::1 closed tunnel: broken pipe",
                "ERROR inbound/tun: connection refused",
                "ERROR engine: dial tcp 203.0.113.10:443: i/o timeout",
                "ERROR transport: read from vpn.example.com:443: empty reply from server",
            )
        lines.forEach { line ->
            assertFalse("remote failure must be dropped: $line", ProtelemetryFilter.isClientCaused(line))
            assertNull(ProtelemetryFilter.sanitizeLine(line))
        }
    }

    @Test
    fun localResourceFailuresStillOverrideRemoteEvidence() {
        assertTrue(ProtelemetryFilter.isClientCaused("ERROR tun: bind: i/o timeout"))
        assertTrue(ProtelemetryFilter.isClientCaused("ERROR tun: bind: address already in use"))
        assertTrue(ProtelemetryFilter.isClientCaused("ERROR tun: wintun: create: permission denied"))
    }

    @Test
    fun serviceDetailsRemainClientCaused() {
        val lines =
            listOf(
                "ERROR missing connect request",
                "ERROR engine failed to start (cause: io.nekohasekai.libbox.Libbox${'$'}EngineStartException)",
                "ERROR foreground start failed (cause: java.lang.Exception)",
                "ERROR engine did not become ready",
                "ERROR service executor unavailable",
            )
        lines.forEach { line ->
            assertTrue("should be client-caused: $line", ProtelemetryFilter.isClientCaused(line))
            assertNotNull(ProtelemetryFilter.sanitizeLine(line))
        }
    }

    @Test
    fun ipv6AddressesAreRedacted() {
        val bracketed = ProtelemetryFilter.redact("ERROR tun: bind: [2001:db8:85a3::8a2e:370:7334]:443 in use")
        assertFalse(bracketed.contains("2001:db8"))
        assertTrue(bracketed.contains("[redacted]"))
        val bare = ProtelemetryFilter.redact("ERROR tun: route setup failed for 2001:db8::1")
        assertFalse(bare.contains("2001:db8"))
        assertTrue(bare.contains("[redacted]"))
        val loopback = ProtelemetryFilter.redact("ERROR tun: bind: ::1:1080 in use")
        assertFalse(loopback.contains("::1"))
    }

    @Test
    fun bareHostnamesAndOddPortsAreRedacted() {
        val bare = ProtelemetryFilter.redact("ERROR server vpn.example.com rejected: config invalid")
        assertFalse(bare.contains("vpn.example.com"))
        val singleLabel = ProtelemetryFilter.redact("ERROR tun: bind: localhost:8443 already in use")
        assertFalse(singleLabel.contains("localhost:8443"))
        val oneDigitPort = ProtelemetryFilter.redact("ERROR tun: bind: vpn.example.org:1 in use")
        assertFalse(oneDigitPort.contains("vpn.example.org"))
        val sixDigitPort = ProtelemetryFilter.redact("ERROR server vpn.example.com:655360 rejected")
        assertFalse(sixDigitPort.contains("vpn.example.com"))
        val trailingDot = ProtelemetryFilter.redact("ERROR server vpn.example.com.:443 rejected")
        assertFalse(trailingDot.contains("vpn.example.com"))
        val uppercase = ProtelemetryFilter.redact("ERROR server VPN.EXAMPLE.COM rejected")
        assertFalse(uppercase.contains("VPN.EXAMPLE.COM"))
    }

    @Test
    fun shortKeysAndBase64CredentialsAreRedacted() {
        val shortHex = ProtelemetryFilter.redact("ERROR tun: bind: bad key 0123456789abcdef for session")
        assertFalse(shortHex.contains("0123456789abcdef"))
        val longHex = ProtelemetryFilter.redact("ERROR libbox: bad key DEADBEEF1234567890ABCDEF12345678")
        assertFalse(longHex.contains("DEADBEEF1234567890ABCDEF12345678"))
        val base64 = ProtelemetryFilter.redact("ERROR decode config: credential aGVsbG8gd29ybGQgY3JlZA== rejected")
        assertFalse(base64.contains("aGVsbG8gd29ybGQgY3JlZA=="))
    }

    @Test
    fun controlCharactersCannotDefeatRedaction() {
        val splitIp = ProtelemetryFilter.redact("ERROR tun: bind: 203.0.113.15\u0001:443 in use")
        val cleaned = splitIp.replace("\u0001", "")
        assertFalse("redaction must not be dodgeable via control chars: $cleaned", cleaned.contains("203.0.113"))
    }

    @Test
    fun bidiAndUnicodeLineBreaksNeverSurvive() {
        val sanitized = ProtelemetryFilter.sanitizeLine("ERROR tun: bind: vpn.example.com\u202E:443 in use")
        assertNotNull(sanitized)
        assertFalse(sanitized!!.contains("\u202E"))
        assertFalse(sanitized.contains("vpn.example.com"))
        val forged = ProtelemetryFilter.sanitizeLine("ERROR tun: bind: localhost\u000BFAKE next log entry")
        assertNotNull(forged)
        assertFalse(forged!!.contains("\u000B"))
    }

    @Test
    fun sanitizedLinesAreLengthCapped() {
        val long = "ERROR libbox failed to start " + "x.".repeat(10_000)
        val sanitized = ProtelemetryFilter.sanitizeLine(long)
        assertNotNull(sanitized)
        assertEquals(ProtelemetryFilter.MAX_SANITIZED_LINE_LENGTH, sanitized!!.length)
    }

    @Test
    fun plainTechnicalContentIsNotRedacted() {
        assertEquals(
            "FATAL decode config at content: missing field server",
            ProtelemetryFilter.redact("FATAL decode config at content: missing field server"),
        )
    }
}
