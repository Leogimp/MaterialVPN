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
        if (!input.StartsWith("vless://", StringComparison.OrdinalIgnoreCase))
            return VlessParseResult.Fail("Unsupported scheme; expected vless://.");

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

    private static bool IsTruthy(string v) =>
        v.Equals("true", StringComparison.OrdinalIgnoreCase) || v == "1" || v.Equals("yes", StringComparison.OrdinalIgnoreCase);

    private static VlessTransport ParseTransport(string v) => v.ToLowerInvariant() switch
    {
        "ws" => VlessTransport.Ws,
        "grpc" => VlessTransport.Grpc,
        "h2" or "http" when false => VlessTransport.H2,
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
