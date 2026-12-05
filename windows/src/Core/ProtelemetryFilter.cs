using System;
using System.Text;
using System.Text.RegularExpressions;

namespace VpnCore;

/// <summary>
/// Chooses which sing-box failure lines may leave the device as opt-in
/// beta telemetry ("Protelemetry"). Only client-caused failures are kept
/// — config/parse problems, core crashes, local TUN adapter or port issues —
/// while remote/network-caused failures (dial timeouts, TLS/handshake,
/// refused or reset connections to the server) are dropped. Remote evidence
/// vetoes: a mixed line like "tls: invalid certificate" is still remote.
/// Kept lines are additionally stripped of control characters and redacted
/// so server identifiers and credentials never travel.
/// </summary>
public static class ProtelemetryFilter
{
    public const int MaxSanitizedLineLength = 1000;

    // Evidence the failure came from the remote peer or the network: veto.
    private static readonly string[] RemotePatterns =
    {
        "dial tcp", "dial udp", "connect:", "connection refused",
        "i/o timeout", "connection timed out", "network is unreachable",
        "no route to host", "connection reset", "broken pipe",
        "handshake", "certificate", "tls", "no available node",
    };

    // Local resource failures strong enough to override remote evidence on
    // the same line ("tun: bind: i/o timeout" is still a local failure).
    private static readonly string[] StrongLocalPatterns =
    {
        "bind:", "address already in use", "permission denied",
    };

    // Weaker local evidence; only counts when no remote evidence is present,
    // so a remote dial tagged "inbound/tun:" is still dropped.
    private static readonly string[] LocalResourcePatterns =
    {
        "tun:", "wintun",
    };

    // Config/core problems a client failure must show. Deliberately narrow:
    // generic words ("invalid", "empty", "duplicate", "tun", "adapter",
    // "startup") misclassified remote failures and are not evidence.
    private static readonly string[] ClientPatterns =
    {
        "parse", "decode config", "unknown field", "missing field",
        "unmarshal", "failed to build", "out of memory", "stack overflow",
        "out of range", "not loaded",
    };

    // Failure evidence a line must show before pattern matching, so routine
    // INFO lines (e.g. "tun started") are never shipped.
    private static readonly string[] SeverityPatterns = { "error", "fatal", "warn", "failed" };

    // UUIDs, scheme'd links, hex keys (16+ chars: covers short ss/trojan
    // passwords) and base64 blobs (must contain a digit so long camel-case
    // identifiers are not eaten) carry credentials/identifiers.
    private static readonly Regex Secrets = new(
        @"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b" + // UUID
        @"|\w+://\S+" +                                                       // any scheme'd URI
        @"|\b[0-9a-fA-F]{16,}\b" +                                            // hex keys/passwords
        @"|\b(?=[A-Za-z0-9+/]*\d)[A-Za-z0-9+/]{20,}={0,2}\b",                 // base64 credentials
        RegexOptions.Compiled);

    // Bracketed and bare IPv6 tokens (with optional port). Requires at least
    // two colons so ordinary "word: word" text is never touched.
    private static readonly Regex Ipv6 = new(
        @"\[[0-9A-Fa-f:.]+\](?::\d{1,5})?" +
        @"|(?<![0-9A-Fa-f:.])(?=[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*:)[0-9A-Fa-f:.]{2,}(?::\d{1,5})?(?![0-9A-Fa-f:.])",
        RegexOptions.Compiled);

    // IPv4[:port], dotted hostnames[:port] (port digits unbounded, trailing
    // dot allowed) and single-label host:port identify the user's servers.
    private static readonly Regex Hosts = new(
        @"\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}(?::\d{1,5})?" +                                 // IPv4[:port]
        @"|(?<![\w.\-])(?:[a-zA-Z0-9\-]+\.)+[a-zA-Z]{2,}\.?(?::\d{1,5})?(?![.\d])" +           // host.tld.[:port]
        @"|(?<![\w.\-])[a-zA-Z0-9\-]{1,63}:\d{1,5}(?![.\d])",                                 // single-label host:port
        RegexOptions.Compiled);

    /// <summary>Characters that must never survive into an exported line:
    /// control characters, Unicode line breaks, zero-width and bidi controls
    /// (they forge lines or hide redaction boundaries).</summary>
    private static bool IsUnsafeChar(char c) =>
        c < 0x20 || c == 0x7F ||
        c is >= '\u200B' and <= '\u200F' or >= '\u2028' and <= '\u202F' or >= '\u2060' and <= '\u206F' || c == '\u0085';

    private static string StripUnsafe(string line)
    {
        var sb = new StringBuilder(line.Length);
        foreach (var c in line)
            if (!IsUnsafeChar(c)) sb.Append(c);
        return sb.ToString();
    }

    /// <summary>True when the sing-box log line looks client-caused.</summary>
    public static bool IsClientCaused(string line)
    {
        if (string.IsNullOrWhiteSpace(line)) return false;
        var l = line.ToLowerInvariant();

        // A core crash is client-side no matter how the line reads.
        if (l.Contains("panic")) return true;

        // Require failure evidence first so routine INFO lines are never shipped.
        if (!ContainsAny(l, SeverityPatterns)) return false;

        // Remote evidence vetoes; only a failing local resource (tun adapter,
        // local bind) can override it on the same line. Without remote
        // evidence, config/parse problems or local resource failures qualify.
        if (ContainsAny(l, RemotePatterns)) return ContainsAny(l, StrongLocalPatterns);
        return ContainsAny(l, ClientPatterns) || ContainsAny(l, LocalResourcePatterns) || ContainsAny(l, StrongLocalPatterns);
    }

    private static bool ContainsAny(string text, string[] patterns)
    {
        foreach (var p in patterns)
            if (text.Contains(p)) return true;
        return false;
    }

    /// <summary>Removes credentials, server identifiers and endpoints from a log line.</summary>
    public static string Redact(string line) =>
        Hosts.Replace(Ipv6.Replace(Secrets.Replace(line, "[redacted]"), "[redacted]"), "[redacted]");

    /// <summary>Returns the redacted, control-character-free and length-capped
    /// line if it is client-caused, otherwise null. Control characters are
    /// stripped BEFORE redaction so they cannot break regex boundaries, and
    /// the line is bounded BEFORE the regex work: runaway lines would
    /// otherwise exhaust the regex engine's stack.</summary>
    public static string? SanitizeLine(string? line)
    {
        if (line == null || !IsClientCaused(line)) return null;
        var bounded = StripUnsafe(line);
        if (bounded.Length > MaxSanitizedLineLength) bounded = bounded[..MaxSanitizedLineLength];
        var redacted = Redact(bounded);
        return redacted.Length > MaxSanitizedLineLength ? redacted[..MaxSanitizedLineLength] : redacted;
    }
}
