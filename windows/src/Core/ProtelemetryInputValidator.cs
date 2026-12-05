using System;
using System.Text.RegularExpressions;

namespace VpnCore;

/// <summary>
/// Strict validation for the Protelemetry inputs a user can type in the
/// settings card (and settings.json). Everything that leaves the device is a
/// controlled URL plus a token, so the rules are deliberately narrow — the
/// point is that no free-form input ever reaches the HTTP layer:
///   - endpoint: absolute http(s) URL, hostname/IP only (no userinfo),
///     optional port 1-65535, optional bounded path, no query/fragment,
///     no whitespace or control characters, bounded length;
///   - token: bounded length, printable, no control characters or CR/LF
///     (header-injection safe).
/// Mirrors <c>android/core/domain/telemetry/ProtelemetryInputValidator.kt</c>.
/// </summary>
public static class ProtelemetryInputValidator
{
    public const int MaxEndpointLength = 500;
    public const int MaxTokenLength = 512;
    public const int MaxFingerprintLength = 64;

    private static readonly string[] ForbiddenEndpointChars =
        { " ", "\t", "\r", "\n", "\0", "\"", "'", "<", ">", "\\", "^", "`", "{", "|", "}", "#", "?" };

    private static readonly Regex HostPattern =
        new(@"^[a-zA-Z0-9]([a-zA-Z0-9\-]{0,61}[a-zA-Z0-9])?(\.[a-zA-Z0-9]([a-zA-Z0-9\-]{0,61}[a-zA-Z0-9])?)*$", RegexOptions.Compiled);

    private static readonly Regex Ipv4Pattern =
        new(@"^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$", RegexOptions.Compiled);

    private static readonly Regex Ipv6Pattern =
        new(@"^[0-9A-Fa-f:.]+$", RegexOptions.Compiled);

    private static readonly Regex PathSegmentPattern =
        new(@"^[A-Za-z0-9\-._~!$&'()*+,;=:@%/]*$", RegexOptions.Compiled);

    /// <summary>True when <paramref name="raw"/> is a collector URL the exporter may use.</summary>
    public static bool ValidEndpoint(string? raw)
    {
        if (string.IsNullOrEmpty(raw)) return false;
        var value = raw.Trim();
        if (value.Length > MaxEndpointLength) return false;
        foreach (var c in value)
        {
            if (c < 0x20 || c == ' ') return false;
            foreach (var f in ForbiddenEndpointChars)
                if (f.Length == 1 && f[0] == c) return false;
        }

        var schemeEnd = value.IndexOf("://", StringComparison.Ordinal);
        if (schemeEnd <= 0) return false;
        var scheme = value[..schemeEnd].ToLowerInvariant();
        if (scheme is not ("http" or "https")) return false;

        var authorityAndPath = value[(schemeEnd + 3)..];
        if (authorityAndPath.Length == 0) return false;
        if (authorityAndPath.Contains('@')) return false;

        var slash = authorityAndPath.IndexOf('/');
        var authority = slash < 0 ? authorityAndPath : authorityAndPath[..slash];
        var path = slash < 0 ? "" : authorityAndPath[slash..];
        if (authority.Length == 0) return false;

        string hostPart;
        int? port = null;
        var colon = authority.LastIndexOf(':');
        if ((colon > 0 && !authority.Contains(']')) || authority.Contains("]:"))
        {
            hostPart = authority[..colon];
            var portText = authority[(colon + 1)..];
            // Digits only: int.TryParse would accept "+4318", which the URL
            // layer then rejects — validation must match what is dialed.
            if (portText.Length == 0 || !portText.All(char.IsDigit)) return false;
            if (!int.TryParse(portText, out var p) || p is < 1 or > 65535) return false;
            port = p;
        }
        else
        {
            hostPart = authority;
        }
        if (hostPart.Length == 0) return false;

        var host = hostPart.StartsWith("[", StringComparison.Ordinal) && hostPart.EndsWith("]", StringComparison.Ordinal)
            ? hostPart[1..^1]
            : hostPart;
        if (host.Length == 0) return false;

        var isIpv6 =
            hostPart.StartsWith("[", StringComparison.Ordinal) && hostPart.EndsWith("]", StringComparison.Ordinal) &&
            Ipv6Pattern.IsMatch(host) && host.Contains(':');
        var isIpv4 = Ipv4Pattern.IsMatch(host) && Array.TrueForAll(host.Split('.'), s =>
            int.TryParse(s, out var n) && n is >= 0 and <= 255 && (s.Length == 1 || s[0] != '0')); // no octal octets
        var isHostname = HostPattern.IsMatch(host);
        if (!isIpv6 && !isIpv4 && !isHostname) return false;

        // Non-canonical IPv4 literals ("2130706433", "0x7f.1", "0177.0.0.1",
        // "256.256.256.256", "0x7f.0x0.0x0.0x1") slip past the hostname
        // pattern, but the URL layer resolves them to arbitrary IPv4
        // addresses the string never names. Hex-letter-only hosts
        // ("cafe.cafe") stay valid DNS names.
        if (!isIpv4 && IsNonCanonicalIpLiteral(host)) return false;

        if (path.Length > 0)
        {
            if (!path.StartsWith("/", StringComparison.Ordinal)) return false;
            if (path.Length > MaxEndpointLength / 2) return false;
            var lowerPath = path.ToLowerInvariant();
            // ".." including its percent-encoded forms: Uri canonicalization
            // would resolve "%2e%2e" segments on the collector's server.
            if (lowerPath.Contains("%2e") || lowerPath.Contains("%2f") || lowerPath.Contains("%5c")) return false;
            if (path.Contains("..") || Uri.UnescapeDataString(path).Contains("..")) return false;
            if (!PathSegmentPattern.IsMatch(path)) return false;
        }
        _ = port;
        return true;
    }

    /// <summary>True when the URL/DNS layer would resolve <paramref name="host"/>
    /// as an IPv4 literal (decimal "2130706433"/"127.1", hex "0x7f", octal
    /// "0177", or any mix of those across dots) instead of a DNS name.
    /// Hex-letter-only hosts ("cafe.cafe") contain no digit and stay valid.</summary>
    private static bool IsNonCanonicalIpLiteral(string host)
    {
        if (!host.Any(char.IsDigit)) return false;
        if (host.All(c => char.IsAsciiDigit(c) || c == '.')) return true;
        return host.Split('.').Any(part =>
            part.StartsWith("0x", StringComparison.OrdinalIgnoreCase) ||
            (part.Length > 1 && part[0] == '0' && part.All(char.IsAsciiDigit)));
    }

    /// <summary>True when <paramref name="raw"/> may be sent as a Bearer token.</summary>
    public static bool ValidToken(string? raw)
    {
        if (string.IsNullOrEmpty(raw)) return true; // token is optional
        if (raw.Length > MaxTokenLength) return false;
        foreach (var c in raw)
            if (c < 0x21 || c > 0x7E) return false; // printable ASCII only
        return true;
    }

    /// <summary>
    /// True when <paramref name="raw"/> may travel in HTTP headers as the
    /// anonymous install fingerprint. Same rule as the token: bounded length,
    /// printable ASCII, no CR/LF or control characters (header-injection safe).
    /// </summary>
    public static bool ValidFingerprint(string? raw)
    {
        if (string.IsNullOrEmpty(raw)) return false;
        if (raw.Length > MaxFingerprintLength) return false;
        foreach (var c in raw)
            if (c < 0x21 || c > 0x7E) return false; // printable ASCII only
        return true;
    }
}
