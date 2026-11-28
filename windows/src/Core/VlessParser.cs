using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;

namespace VpnCore;

public static class VlessParser
{
    public static VlessParseResult Parse(string input)
    {
        if (string.IsNullOrWhiteSpace(input))
            return VlessParseResult.Fail("Input is empty.");

        input = input.Trim();
        if (input.StartsWith("ss://", StringComparison.OrdinalIgnoreCase))
            return ParseShadowsocks(input);
        if (!input.StartsWith("vless://", StringComparison.OrdinalIgnoreCase))
            return VlessParseResult.Fail("Unsupported scheme; expected vless:// or ss://.");

        Uri uri;
        try
        {
            uri = new Uri(input);
        }
        catch (Exception ex)
        {
            return VlessParseResult.Fail("Invalid URI: " + ex.Message);
        }

        var profile = new VlessProfile();

        // UUID
        var userInfo = uri.UserInfo;
        if (string.IsNullOrEmpty(userInfo))
            return VlessParseResult.Fail("Missing UUID.");
        string uuidStr = Uri.UnescapeDataString(userInfo);
        if (!Guid.TryParse(uuidStr, out var uuid))
            return VlessParseResult.Fail("Invalid UUID.");
        profile.Uuid = uuid;

        // host/port
        profile.Host = uri.Host;
        if (string.IsNullOrEmpty(profile.Host))
            return VlessParseResult.Fail("Missing host.");
        profile.Port = uri.Port > 0 ? uri.Port : 443;

        // query params
        var query = uri.Query;
        if (query.StartsWith("?")) query = query.Substring(1);
        var pairs = ParseQuery(query);

        foreach (var kv in pairs)
        {
            var key = kv.Key;
            var val = kv.Value;
            var low = key.ToLowerInvariant();
            switch (low)
            {
                case "encryption": profile.Encryption = val; break;
                case "security":
                    profile.Security = val.ToLowerInvariant() switch
                    {
                        "tls" => VlessSecurity.Tls,
                        "reality" => VlessSecurity.Reality,
                        _ => VlessSecurity.None
                    };
                    break;
                case "sni": case "servername": profile.Sni = val; break;
                case "fp": profile.Fp = val; break;
                case "alpn": profile.Alpn = val.Split(',').Select(s => s.Trim()).Where(s => s.Length > 0).ToList(); break;
                case "allowinsecure": profile.AllowInsecure = IsTruthy(val); break;
                case "pbk": case "publickey": profile.Pbk = val; break;
                case "sid": case "shortid": profile.Sid = val; break;
                case "spx": profile.Spx = Uri.UnescapeDataString(val); break;
                case "support-x25519mlkem768": profile.SupportX25519Mlkem768 = IsTruthy(val); break;
                case "flow": profile.Flow = val; break;
                case "type": profile.Transport = ParseTransport(val); break;
                case "path": profile.Path = Uri.UnescapeDataString(val); break;
                case "host": profile.TransportHost = val; break;
                case "servicename": case "service_name": profile.ServiceName = val; break;
                case "mode": profile.Mode = val; break;
                case "serverdescription":
                    profile.Description = DecodeBase64(val);
                    break;
                default:
                    profile.UnknownParams[key] = val;
                    break;
            }
        }

        // transport type may be encoded via type; default tcp. If path present with ws? keep.

        // name from fragment
        if (!string.IsNullOrEmpty(uri.Fragment))
        {
            var frag = uri.Fragment;
            if (frag.StartsWith("#")) frag = frag.Substring(1);
            // fragment may contain a query string, e.g. name?serverDescription=...
            var qIdx = frag.IndexOf('?');
            string namePart = qIdx >= 0 ? frag.Substring(0, qIdx) : frag;
            profile.Name = Uri.UnescapeDataString(namePart);
            if (qIdx >= 0)
            {
                var fquery = frag.Substring(qIdx + 1);
                var fpairs = ParseQuery(fquery);
                foreach (var kv in fpairs)
                {
                    if (kv.Key.Equals("serverDescription", StringComparison.OrdinalIgnoreCase))
                        profile.Description = DecodeBase64(kv.Value);
                    else
                        profile.UnknownParams[kv.Key] = kv.Value;
                }
            }
        }

        // If no name, maybe empty. Fine.

        if (profile.Encryption == null || profile.Encryption == "") profile.Encryption = "none";

        return VlessParseResult.Ok(profile);
    }

    /// <summary>Parses Shadowsocks links (SIP002 and legacy full-base64), e.g.
    /// ss://base64(method:password)@host:port#name.</summary>
    private static VlessParseResult ParseShadowsocks(string input)
    {
        var rest = input["ss://".Length..];
        if (rest.Length == 0)
            return VlessParseResult.Fail("Empty ss:// link.");

        // split off the name fragment
        string name = string.Empty;
        var hashIdx = rest.IndexOf('#');
        if (hashIdx >= 0)
        {
            name = Uri.UnescapeDataString(rest[(hashIdx + 1)..]);
            rest = rest[..hashIdx];
        }
        // strip query (plugin params etc.)
        var qIdx = rest.IndexOf('?');
        string? query = qIdx >= 0 ? rest[(qIdx + 1)..] : null;
        if (qIdx >= 0) rest = rest[..qIdx];

        string userInfo;
        string hostPart;
        var atIdx = rest.LastIndexOf('@');
        if (atIdx >= 0)
        {
            userInfo = rest[..atIdx];
            hostPart = rest[(atIdx + 1)..];
        }
        else
        {
            // legacy: whole thing is base64 of method:password@host:port
            var decoded = DecodeBase64(rest);
            if (string.IsNullOrEmpty(decoded) || !decoded.Contains('@'))
                return VlessParseResult.Fail("Invalid ss:// link: cannot decode.");
            var innerAt = decoded.LastIndexOf('@');
            userInfo = decoded[..innerAt];
            hostPart = decoded[(innerAt + 1)..];
        }

        // userinfo = method:password (base64url or URL-encoded plain)
        string userInfoDecoded;
        if (userInfo.Contains(':') && !LooksBase64(userInfo))
            userInfoDecoded = Uri.UnescapeDataString(userInfo);
        else
        {
            userInfoDecoded = DecodeBase64(userInfo);
            if (string.IsNullOrEmpty(userInfoDecoded) || !userInfoDecoded.Contains(':'))
                userInfoDecoded = Uri.UnescapeDataString(userInfo);
        }
        var sep = userInfoDecoded.IndexOf(':');
        if (sep <= 0)
            return VlessParseResult.Fail("Invalid ss:// link: expected method:password.");
        var method = userInfoDecoded[..sep];
        var password = userInfoDecoded[(sep + 1)..];

        // host:port (IPv6 in brackets supported)
        string host;
        int port;
        if (hostPart.StartsWith("["))
        {
            var close = hostPart.IndexOf(']');
            if (close < 0) return VlessParseResult.Fail("Invalid ss:// link: unterminated IPv6 host.");
            host = hostPart[1..close];
            var rest2 = hostPart[(close + 1)..];
            if (!rest2.StartsWith(":") || !int.TryParse(rest2[1..], out port))
                return VlessParseResult.Fail("Invalid ss:// link: missing port.");
        }
        else
        {
            var colon = hostPart.LastIndexOf(':');
            if (colon < 0 || !int.TryParse(hostPart[(colon + 1)..], out port))
                return VlessParseResult.Fail("Invalid ss:// link: missing port.");
            host = hostPart[..colon];
        }
        if (host.Length == 0 || port is <= 0 or > 65535)
            return VlessParseResult.Fail("Invalid ss:// link: bad host/port.");

        var profile = new VlessProfile
        {
            Kind = ProxyKind.Shadowsocks,
            Host = host,
            Port = port,
            SsMethod = method,
            SsPassword = password,
            Name = string.IsNullOrEmpty(name) ? host : name,
            Encryption = "none"
        };

        // optional query params (non-standard extensions)
        if (query != null)
        {
            foreach (var kv in ParseQuery(query))
            {
                switch (kv.Key.ToLowerInvariant())
                {
                    case "shadowtls-port": if (int.TryParse(kv.Value, out var sp)) profile.ShadowTlsPort = sp; break;
                    case "shadowtls-password": profile.ShadowTlsPassword = kv.Value; break;
                    case "shadowtls-sni": profile.ShadowTlsSni = kv.Value; break;
                    case "shadowtls-version": if (int.TryParse(kv.Value, out var sv)) profile.ShadowTlsVersion = sv; break;
                    default: profile.UnknownParams[kv.Key] = kv.Value; break;
                }
            }
        }

        profile.Uuid = StableShadowsocksUuid(profile.Host, profile.Port, profile.SsMethod, profile.SsPassword,
            profile.ShadowTlsPort, profile.ShadowTlsPassword, profile.ShadowTlsSni, profile.ShadowTlsVersion);

        return VlessParseResult.Ok(profile);
    }

    public static Guid StableShadowsocksUuid(string host, int port, string method, string password,
        int? shadowTlsPort, string? shadowTlsPassword, string? shadowTlsSni, int shadowTlsVersion)
    {
        var key = string.Join("\n",
            host?.ToLowerInvariant() ?? string.Empty,
            port.ToString(),
            method?.ToLowerInvariant() ?? string.Empty,
            password ?? string.Empty,
            shadowTlsPort?.ToString() ?? string.Empty,
            shadowTlsPassword ?? string.Empty,
            shadowTlsSni?.ToLowerInvariant() ?? string.Empty,
            shadowTlsVersion.ToString());
        var bytes = System.Security.Cryptography.MD5.HashData(Encoding.UTF8.GetBytes(key));
        return new Guid(bytes);
    }

    private static bool LooksBase64(string s)
    {
        foreach (var c in s)
        {
            if (!(char.IsAsciiLetterOrDigit(c) || c == '+' || c == '/' || c == '-' || c == '_' || c == '='))
                return false;
        }
        return true;
    }

    private static bool IsTruthy(string v) =>
        v.Equals("true", StringComparison.OrdinalIgnoreCase) || v == "1" || v.Equals("yes", StringComparison.OrdinalIgnoreCase);

    private static VlessTransport ParseTransport(string v) => v.ToLowerInvariant() switch
    {
        "ws" => VlessTransport.Ws,
        "grpc" => VlessTransport.Grpc,
        "h2" => VlessTransport.H2,
        "http" => VlessTransport.Http,
        "httpupgrade" => VlessTransport.HttpUpgrade,
        "xhttp" => VlessTransport.Xhttp,
        _ => VlessTransport.Tcp
    };

    private static Dictionary<string, string> ParseQuery(string query)
    {
        var result = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        if (string.IsNullOrEmpty(query)) return result;
        foreach (var part in query.Split('&'))
        {
            if (string.IsNullOrEmpty(part)) continue;
            var idx = part.IndexOf('=');
            string key, val;
            if (idx < 0) { key = part; val = string.Empty; }
            else { key = part.Substring(0, idx); val = part.Substring(idx + 1); }
            key = Uri.UnescapeDataString(key);
            val = Uri.UnescapeDataString(val);
            result[key] = val;
        }
        return result;
    }

    private static string DecodeBase64(string value)
    {
        try
        {
            var s = value.Replace("-", "+").Replace("_", "/");
            switch (s.Length % 4)
            {
                case 2: s += "=="; break;
                case 3: s += "="; break;
            }
            var bytes = Convert.FromBase64String(s);
            return Encoding.UTF8.GetString(bytes);
        }
        catch
        {
            return string.Empty;
        }
    }
}
