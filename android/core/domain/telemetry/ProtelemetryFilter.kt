package com.materialvpn.core.domain.telemetry

/**
 * Chooses which connection-failure lines may leave the device as opt-in beta
 * telemetry ("Protelemetry"). Only client-caused failures are kept — config
 * and engine problems, local tun/foreground-service issues — while
 * remote/network-caused failures (dial timeouts, TLS/handshake, refused or
 * reset connections to the server) are dropped. Remote evidence vetoes: a
 * mixed line like "tls: invalid certificate" is still remote-caused; only a
 * failing local resource (tun adapter, local bind) can override it. Kept
 * lines are additionally stripped of control characters and redacted so
 * server identifiers and credentials never travel.
 *
 * Mirrors the Windows client (`windows/src/Core/ProtelemetryFilter.cs`), plus
 * the failure detail strings the Android service publishes, which must carry
 * a severity prefix (`ERROR <detail>`) to pass the severity gate.
 */
object ProtelemetryFilter {
    /** Evidence the failure came from the remote peer or the network: veto. */
    private val remotePatterns =
        listOf(
            "dial tcp", "dial udp", "connect:", "connection refused",
            "i/o timeout", "connection timed out", "network is unreachable",
            "no route to host", "connection reset", "broken pipe",
            "handshake", "certificate", "tls", "no available node",
        )

    /**
     * Local resource failures strong enough to override remote evidence on
     * the same line ("tun: bind: i/o timeout" is still a local failure).
     */
    private val strongLocalPatterns =
        listOf("bind:", "address already in use", "permission denied")

    /**
     * Weaker local evidence; only counts when no remote evidence is present,
     * so a remote dial tagged "inbound/tun:" is still dropped.
     */
    private val localResourcePatterns =
        listOf("tun:", "wintun")

    /**
     * Config/engine problems a client failure must show. Deliberately narrow:
     * generic words ("invalid", "empty", "duplicate", "tun", "adapter",
     * "startup", "engine") misclassified remote failures and are not evidence.
     * The Android service detail strings are covered by "libbox",
     * "foreground", "executor", "connect request", "did not become ready".
     */
    private val clientPatterns =
        listOf(
            "parse", "decode config", "unknown field", "missing field",
            "unmarshal", "failed to build", "out of memory", "stack overflow",
            "out of range", "not loaded",
            "libbox", "foreground", "executor", "connect request",
            "did not become ready",
            // Safe again under the remote veto: "engine: dial tcp ..." lines
            // with remote evidence are still dropped; a local engine start
            // failure needs this evidence to ship.
            "engine",
        )

    /** Failure evidence a line must show before pattern matching. */
    private val severityPatterns = listOf("error", "fatal", "warn", "failed")

    /** UUIDs, scheme'd links, hex keys (16+ chars: covers short ss/trojan
     * passwords) and base64 blobs (must contain a digit so long camel-case
     * identifiers are not eaten) carry credentials/identifiers. */
    private val secretsRegex =
        Regex(
            "\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b" +
                "|\\w+://\\S+" +
                "|\\b[0-9a-fA-F]{16,}\\b" +
                "|\\b(?=[A-Za-z0-9+/]*\\d)[A-Za-z0-9+/]{20,}={0,2}\\b",
        )

    /** Bracketed and bare IPv6 tokens (with optional port). Requires at
     * least two colons so ordinary "word: word" text is never touched. */
    private val ipv6Regex =
        Regex(
            "\\[[0-9A-Fa-f:.]+\\](?::\\d{1,5})?" +
                "|(?<![0-9A-Fa-f:.])(?=[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*:)[0-9A-Fa-f:.]{2,}(?::\\d{1,5})?(?![0-9A-Fa-f:.])",
        )

    /** IPv4[:port], dotted hostnames[:port] (port digits unbounded, trailing
     * dot allowed) and single-label host:port identify the user's servers. */
    private val hostsRegex =
        Regex(
            "\\b\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}(?::\\d{1,5})?" +
                "|(?<![\\w.\\-])(?:[a-zA-Z0-9\\-]+\\.)+[a-zA-Z]{2,}\\.?(?::\\d{1,5})?(?![.\\d])" +
                "|(?<![\\w.\\-])[a-zA-Z0-9\\-]{1,63}:\\d{1,5}(?![.\\d])",
        )

    /** Characters that must never survive into an exported line: control
     * characters, Unicode line breaks, zero-width and bidi controls (they
     * forge lines or hide redaction boundaries). */
    private fun isUnsafeChar(c: Char): Boolean =
        c.code < 0x20 || c.code == 0x7F ||
            c.code in 0x200B..0x200F || c.code in 0x2028..0x202F ||
            c.code in 0x2060..0x206F || c.code == 0x85

    private fun stripUnsafe(line: String): String =
        buildString(line.length) { line.forEach { if (!isUnsafeChar(it)) append(it) } }

    const val REDACTED = "[redacted]"

    /** Exported lines are capped so a runaway string cannot bloat the payload. */
    const val MAX_SANITIZED_LINE_LENGTH = 1000

    /** True when the failure line looks client-caused. */
    fun isClientCaused(line: String?): Boolean {
        if (line.isNullOrBlank()) return false
        val lowered = line.lowercase()

        // A core/engine crash is client-side no matter how the line reads.
        if (lowered.contains("panic")) return true

        // Require failure evidence first so routine info lines never ship.
        if (severityPatterns.none { lowered.contains(it) }) return false

        // Remote evidence vetoes; only a failing local resource (tun adapter,
        // local bind) can override it on the same line. Without remote
        // evidence, config/parse problems or local resource failures qualify.
        if (remotePatterns.any { lowered.contains(it) }) {
            return strongLocalPatterns.any { lowered.contains(it) }
        }
        return clientPatterns.any { lowered.contains(it) } ||
            localResourcePatterns.any { lowered.contains(it) } ||
            strongLocalPatterns.any { lowered.contains(it) }
    }

    /** Removes credentials, server identifiers and endpoints from a line. */
    fun redact(line: String): String =
        hostsRegex
            .replace(ipv6Regex.replace(secretsRegex.replace(line, REDACTED), REDACTED), REDACTED)

    /** Returns the redacted, control-character-free and length-capped line
     * if it is client-caused, otherwise null. Control characters are stripped
     * BEFORE redaction so they cannot break regex boundaries, and the line is
     * bounded BEFORE the regex work: runaway lines would otherwise exhaust
     * the regex engine's stack. */
    fun sanitizeLine(line: String?): String? {
        if (line == null || !isClientCaused(line)) return null
        val bounded = stripUnsafe(line).take(MAX_SANITIZED_LINE_LENGTH)
        val redacted = redact(bounded)
        return if (redacted.length > MAX_SANITIZED_LINE_LENGTH) {
            redacted.take(MAX_SANITIZED_LINE_LENGTH)
        } else {
            redacted
        }
    }
}
