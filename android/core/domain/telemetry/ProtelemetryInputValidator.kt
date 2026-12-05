package com.materialvpn.core.domain.telemetry

/**
 * Strict validation for the Protelemetry inputs a user can type in Settings.
 * Everything that leaves the device is a controlled URL plus a token, so the
 * rules are deliberately narrow — the point is that no free-form input ever
 * reaches the HTTP layer:
 *
 *  - endpoint: absolute http(s) URL, hostname/IP only (no userinfo), optional
 *    port 1-65535, optional path with a bounded charset, no query/fragment,
 *    no whitespace or control characters, bounded length;
 *  - token: bounded length, printable, no control characters or CR/LF
 *    (header-injection safe).
 */
object ProtelemetryInputValidator {
    const val MAX_ENDPOINT_LENGTH = 500
    const val MAX_TOKEN_LENGTH = 512
    const val MAX_FINGERPRINT_LENGTH = 64

    private const val FORBIDDEN_ENDPOINT_CHARS = " \t\r\n\u0000\"'<>\\^`{|}#?"

    private val hostPattern =
        Regex("""^[a-zA-Z0-9]([a-zA-Z0-9\-]{0,61}[a-zA-Z0-9])?(\.[a-zA-Z0-9]([a-zA-Z0-9\-]{0,61}[a-zA-Z0-9])?)*$""")

    private val ipv4Pattern = Regex("""^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$""")

    private val ipv6Pattern = Regex("""^[0-9A-Fa-f:.]+$""")

    private val pathSegmentPattern = Regex("""^[A-Za-z0-9\-._~!$&'()*+,;=:@%/]*$""")

    /** True when [raw] is a collector URL the exporter is allowed to use. */
    fun validEndpoint(raw: String?): Boolean {
        if (raw.isNullOrEmpty()) return false
        val value = raw.trim()
        if (value.length > MAX_ENDPOINT_LENGTH) return false
        if (value.any { it.code < 0x20 || it == ' ' }) return false
        if (value.any { it in FORBIDDEN_ENDPOINT_CHARS }) return false

        val schemeEnd = value.indexOf("://")
        if (schemeEnd <= 0) return false
        val scheme = value.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return false

        val authorityAndPath = value.substring(schemeEnd + 3)
        if (authorityAndPath.isEmpty()) return false

        // No userinfo, no query or fragment (already excluded by charset).
        if (authorityAndPath.contains('@')) return false

        val authority =
            authorityAndPath
                .substringBefore('/')
                .substringBefore('\\')
        val path = authorityAndPath.removePrefix(authority)

        if (authority.isEmpty()) return false
        val hostPart: String
        val port: Int?
        val colon = authority.lastIndexOf(':')
        if (colon > 0 && !authority.contains(']') || authority.contains("]:")) {
            hostPart = authority.substring(0, colon)
            // Digits only: toIntOrNull would accept "+4318", which diverges
            // from what the URL layer is willing to dial.
            val portText = authority.substring(colon + 1)
            if (portText.isEmpty() || !portText.all { it.isDigit() }) return false
            port = portText.toIntOrNull()
            if (port == null || port !in 1..65535) return false
        } else {
            hostPart = authority
            port = null
        }
        if (hostPart.isEmpty()) return false

        val host =
            if (hostPart.startsWith("[") && hostPart.endsWith("]")) {
                hostPart.substring(1, hostPart.length - 1) // bracketed IPv6
            } else {
                hostPart
            }
        if (host.isEmpty()) return false
        val isIpv6 = hostPart.startsWith("[") && hostPart.endsWith("]") &&
            ipv6Pattern.matches(host) && host.contains(':')
        val isIpv4 = ipv4Pattern.matches(host) && host.split('.').all {
            val octet = it.toIntOrNull()
            octet in 0..255 && (it.length == 1 || it[0] != '0') // no octal octets
        }
        val isHostname = hostPattern.matches(host)
        if (!isIpv6 && !isIpv4 && !isHostname) return false

        // Non-canonical IPv4 literals ("2130706433", "0x7f.1", "0177.0.0.1",
        // "256.256.256.256", "0x7f.0x0.0x0.0x1") slip past the hostname
        // pattern, but the URL/DNS layer resolves them to arbitrary IPv4
        // addresses the string never names. Hex-letter-only hosts
        // ("cafe.cafe") stay valid DNS names.
        if (!isIpv4 && isNonCanonicalIpLiteral(host)) return false

        if (path.isNotEmpty()) {
            if (!path.startsWith("/")) return false
            if (path.length > MAX_ENDPOINT_LENGTH / 2) return false
            val lowerPath = path.lowercase()
            // Percent-encoded dot/escape segments: URI canonicalization on the
            // wire would resolve "%2e%2e" and escape an enforced base path.
            if (lowerPath.contains("%2e") || lowerPath.contains("%2f") || lowerPath.contains("%5c")) return false
            // Path traversal is pointless here but rejected anyway, in both
            // literal and single-decoded form.
            if (path.contains("..")) return false
            if (decodePercent(path).contains("..")) return false
            if (!pathSegmentPattern.matches(path)) return false
        }
        return true
    }

    /**
     * True when the URL/DNS layer would resolve [host] as an IPv4 literal
     * (decimal "2130706433"/"127.1", hex "0x7f", octal "0177", or any mix of
     * those across dots) instead of a DNS name. Hex-letter-only hosts
     * ("cafe.cafe") contain no digit and stay valid DNS names.
     */
    private fun isNonCanonicalIpLiteral(host: String): Boolean {
        if (!host.any { it.isDigit() }) return false
        if (host.all { it.isDigit() || it == '.' }) return true
        return host.split('.').any { part ->
            part.startsWith("0x", ignoreCase = true) ||
                (part.length > 1 && part[0] == '0' && part.all { it.isDigit() })
        }
    }

    private fun decodePercent(path: String): String =
        try {
            java.net.URLDecoder.decode(path, "UTF-8")
        } catch (_: Exception) {
            path
        }

    /** True when [raw] may be sent as a Bearer token (no header injection). */
    fun validToken(raw: String?): Boolean {
        if (raw.isNullOrEmpty()) return true // token is optional
        if (raw.length > MAX_TOKEN_LENGTH) return false
        // Printable ASCII only: no control characters, no CR/LF/tab, no spaces.
        return raw.all { it.code in 0x21..0x7E }
    }

    /**
     * True when [raw] may travel in HTTP headers or OTLP attributes as the
     * anonymous install fingerprint. Same rule as the token: bounded length,
     * printable ASCII, no CR/LF or control characters (header-injection safe).
     */
    fun validFingerprint(raw: String?): Boolean {
        if (raw.isNullOrEmpty()) return false
        if (raw.length > MAX_FINGERPRINT_LENGTH) return false
        return raw.all { it.code in 0x21..0x7E }
    }
}
