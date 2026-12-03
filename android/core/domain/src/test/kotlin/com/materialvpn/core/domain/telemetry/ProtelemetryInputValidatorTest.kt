package com.materialvpn.core.domain.telemetry

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtelemetryInputValidatorTest {
    @Test
    fun acceptsValidCollectorUrls() {
        for (
        url in
        listOf(
            "https://telem.localcon.space",
            "https://telem.localcon.space:4318",
            "http://127.0.0.1:4318",
            "http://localhost",
            "https://otel.example.dev/v1-root/collector",
            "https://192.0.2.10",
            "HTTPS://OTEL.EXAMPLE.DEV",
            "http://[::1]:4318",
        )
        ) {
            assertTrue("should be valid: $url", ProtelemetryInputValidator.validEndpoint(url))
        }
    }

    @Test
    fun rejectsNonHttpSchemesAndRelativeValues() {
        for (
        url in
        listOf(
            "ftp://h",
            "file:///etc/passwd",
            "//host",
            "host:4318",
            "example.com",
            "",
            "   ",
        )
        ) {
            assertFalse("should be rejected: '$url'", ProtelemetryInputValidator.validEndpoint(url))
        }
    }

    @Test
    fun rejectsInjectionVectors() {
        for (
        url in
        listOf(
            "https://h/\u0000",
            "https://h/ x",
            "https://h\n.evil.com",
            "https://user:pass@h",
            "https://h?q=1",
            "https://h#f",
            "https://h/../admin",
            "https://h/\\evil",
            "https://h:'\"<>",
            "https://h:${"x".repeat(600)}",
        )
        ) {
            assertFalse("should be rejected: '$url'", ProtelemetryInputValidator.validEndpoint(url))
        }
    }

    @Test
    fun rejectsMalformedPortsAndHosts() {
        for (
        url in
        listOf(
            "https://h:0",
            "https://h:65536",
            "https://h:-1",
            "https://h:abc",
            "https://.",
            "https://-bad-.dev",
            "https://bad_.dev",
            "https://[::1",
        )
        ) {
            assertFalse("should be rejected: '$url'", ProtelemetryInputValidator.validEndpoint(url))
        }
    }

    @Test
    fun tokensAreOptionalButControlCharsAreRejected() {
        assertTrue(ProtelemetryInputValidator.validToken(null))
        assertTrue(ProtelemetryInputValidator.validToken(""))
        assertTrue(ProtelemetryInputValidator.validToken("abc-DEF_123.~"))
        assertFalse(ProtelemetryInputValidator.validToken("Bearer\u0000injected"))
        assertFalse(ProtelemetryInputValidator.validToken("a\r\nX-Injected: 1"))
        assertFalse(ProtelemetryInputValidator.validToken("has space"))
        assertFalse(ProtelemetryInputValidator.validToken("é"))
        assertFalse(ProtelemetryInputValidator.validToken("x".repeat(513)))
    }

    @Test
    fun nonCanonicalIpv4LiteralsAreRejected() {
        // All of these resolve to IPv4 addresses the string never names
        // (decimal, hex or octal encodings), so none may validate.
        for (
        url in
        listOf(
            "http://2130706433", // -> 127.0.0.1
            "http://3232235521", // -> 192.168.0.1
            "http://0x7f.0x0.0x0.0x1",
            "http://0177.0.0.1",
            "http://017700000001",
            "http://127.1",
            "http://1",
            "http://256.256.256.256",
        )
        ) {
            assertFalse("must be rejected: $url", ProtelemetryInputValidator.validEndpoint(url))
        }
    }

    @Test
    fun hexLetterHostnamesRemainValid() {
        assertTrue(ProtelemetryInputValidator.validEndpoint("https://cafe.cafe"))
        assertTrue(ProtelemetryInputValidator.validEndpoint("https://coffee.cafe"))
    }

    @Test
    fun encodedDotSegmentsAreRejected() {
        for (
        url in
        listOf(
            "https://h/%2e%2e/x",
            "https://h/%2e%2e/",
            "https://h/x/%2E%2E/y",
            "https://h/%2f/evil.com",
            "https://h/%5c/evil.com",
        )
        ) {
            assertFalse("must be rejected: $url", ProtelemetryInputValidator.validEndpoint(url))
        }
    }

    @Test
    fun signedAndMalformedPortsAreRejected() {
        for (
        url in
        listOf(
            "https://h:+4318",
            "https://h: 4318",
            "http://[::1]:+80",
        )
        ) {
            assertFalse("must be rejected: $url", ProtelemetryInputValidator.validEndpoint(url))
        }
    }

    @Test
    fun fingerprintsAreBoundedPrintableAscii() {
        assertTrue(ProtelemetryInputValidator.validFingerprint("0f8a2b1c-3d4e-4f5a-867b-9c0d1e2f3a4b"))
        assertFalse(ProtelemetryInputValidator.validFingerprint(""))
        assertFalse(ProtelemetryInputValidator.validFingerprint(null))
        assertFalse(ProtelemetryInputValidator.validFingerprint("a\r\nX-Injected: 1"))
        assertFalse(ProtelemetryInputValidator.validFingerprint("bad char: é"))
        assertFalse(ProtelemetryInputValidator.validFingerprint("x".repeat(65)))
    }
}
