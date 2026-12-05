package com.materialvpn.core.domain.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtelemetryFilterTest {
    @Test
    fun clientCausedLinesAreKept() {
        val lines =
            listOf(
                "ERROR missing connect request",
                "FATAL start: parse config: invalid character",
                "ERROR engine failed to start (cause: io.nekohasekai.libbox.Libbox${'$'}EngineStartException)",
                "ERROR foreground start failed (cause: java.lang.Exception)",
                "ERROR tun: bind: address already in use",
                "panic: runtime error: invalid memory address",
                "ERROR tun: wintun: create: permission denied",
                "ERROR engine did not become ready",
                "ERROR service executor unavailable",
                "ERROR sing-box startup: port out of range",
            )
        lines.forEach { line ->
            assertTrue("should be client-caused: $line", ProtelemetryFilter.isClientCaused(line))
            assertNotNull(ProtelemetryFilter.sanitizeLine(line))
        }
    }

    @Test
    fun remoteOrNetworkFailuresAreDropped() {
        val lines =
            listOf(
                "ERROR outbound: dial tcp 203.0.113.10:443: i/o timeout",
                "ERROR inbound: dial: connection refused",
                "ERROR tls: handshake failed: certificate is not trusted",
                "ERROR outbound: connection reset by peer",
                "ERROR router: no available node",
                "INFO inbound/tun: tun started",
            )
        lines.forEach { line ->
            assertFalse("should be dropped: $line", ProtelemetryFilter.isClientCaused(line))
            assertNull(ProtelemetryFilter.sanitizeLine(line))
        }
    }

    @Test
    fun localBindTimeoutIsStillClientCaused() {
        // Client evidence outweighs network patterns in the same line.
        assertTrue(ProtelemetryFilter.isClientCaused("ERROR tun: bind: i/o timeout"))
    }

    @Test
    fun routineInfoLinesWithoutSeverityAreDropped() {
        assertFalse(ProtelemetryFilter.isClientCaused("engine started"))
        assertFalse(ProtelemetryFilter.isClientCaused("tunnel ready after 3 probes"))
    }

    @Test
    fun redactRemovesUuidsLinksHexAndHosts() {
        val redacted =
            ProtelemetryFilter.redact(
                "parse config: vless://ad3f2d34-1b2c-4d5e-9f0a-1234567890ab@vpn.example.com:443",
            )
        assertFalse(redacted.contains("ad3f2d34"))
        assertFalse(redacted.contains("vpn.example.com"))
        assertFalse(redacted.contains(":443"))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test
    fun redactRemovesIpAddresses() {
        val redacted = ProtelemetryFilter.redact("FATAL bind: 192.168.1.55:1080 already in use")
        assertFalse(redacted.contains("192.168.1.55"))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test
    fun redactKeepsPlainTechnicalContent() {
        val redacted = ProtelemetryFilter.redact("FATAL decode config at content: missing field server")
        assertEquals("FATAL decode config at content: missing field server", redacted)
    }

    @Test
    fun emptyLinesAreNeverKept() {
        assertFalse(ProtelemetryFilter.isClientCaused(""))
        assertFalse(ProtelemetryFilter.isClientCaused("   "))
        assertNull(ProtelemetryFilter.sanitizeLine(null))
    }
}
