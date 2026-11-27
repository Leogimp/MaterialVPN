using System;
using System.Collections.Generic;
using System.IO;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace VpnCore;

public static class SingBoxConfigBuilder
{
    /// <summary>Local clash API controller used by the UI to read live traffic stats.</summary>
    public const string ClashApiEndpoint = "127.0.0.1:19090";

    public static string Build(VlessProfile p, int mtu = 1400, string stack = "system")
    {
        if (p == null) throw new ArgumentNullException(nameof(p));
        if (mtu <= 0) mtu = 1400;

        var tls = BuildTls(p);
        var transport = BuildTransport(p);

        var vlessOutbound = new Dictionary<string, object?>
        {
            ["type"] = "vless",
            ["tag"] = "proxy",
            ["server"] = p.Host,
            ["server_port"] = p.Port,
            ["uuid"] = p.Uuid.ToString(),
        };
        if (!string.IsNullOrEmpty(p.Flow)) vlessOutbound["flow"] = p.Flow;
        if (tls != null) vlessOutbound["tls"] = tls;
        if (transport != null) vlessOutbound["transport"] = transport;
        // multiplex absent by default

        var directOutbound = new Dictionary<string, object?> { ["type"] = "direct", ["tag"] = "direct" };

        var config = new Dictionary<string, object?>
        {
            ["log"] = new Dictionary<string, object?> { ["level"] = "warn", ["output"] = Path.Combine(AppPaths.DataDirectory, "sing-box.log") },
            ["dns"] = new Dictionary<string, object?>
            {
                ["servers"] = new object[]
                {
                    new Dictionary<string, object?> { ["type"] = "tls", ["tag"] = "dns-remote", ["server"] = "1.1.1.1", ["detour"] = "proxy" },
                    new Dictionary<string, object?> { ["type"] = "local", ["tag"] = "dns-local", ["detour"] = "direct" }
                },
                ["final"] = "dns-remote",
                ["strategy"] = "prefer_ipv4"
            },
            ["inbounds"] = new object[]
            {
                new Dictionary<string, object?>
                {
                    ["type"] = "tun",
                    ["tag"] = "tun-in",
                    ["interface_name"] = "sb-tun0",
                    ["address"] = new[] { "172.19.0.1/30" },
                    ["auto_route"] = true,
                    ["strict_route"] = true,
                    ["stack"] = stack,
                    ["mtu"] = mtu
                }
            },
            ["outbounds"] = new object[] { vlessOutbound, directOutbound },
            ["experimental"] = new Dictionary<string, object?>
            {
                ["clash_api"] = new Dictionary<string, object?> { ["external_controller"] = ClashApiEndpoint }
            },
            ["route"] = new Dictionary<string, object?>
            {
                ["rules"] = new object[]
                {
                    new Dictionary<string, object?> { ["ip_is_private"] = true, ["outbound"] = "direct" },
                    // send proxy server direct to prevent loop
                    BuildServerRouteRule(p)
                },
                ["final"] = "proxy",
                ["auto_detect_interface"] = true,
                ["default_domain_resolver"] = "dns-remote"
            }
        };

        var opts = new JsonSerializerOptions { WriteIndented = true, DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull };
        return JsonSerializer.Serialize(config, opts);
    }

    private static Dictionary<string, object?> BuildServerRouteRule(VlessProfile p)
    {
        if (System.Net.IPAddress.TryParse(p.Host, out _))
            return new Dictionary<string, object?> { ["ip_cidr"] = new[] { p.Host + "/32" }, ["outbound"] = "direct" };
        return new Dictionary<string, object?> { ["domain"] = new[] { p.Host }, ["outbound"] = "direct" };
    }

    private static Dictionary<string, object?>? BuildTls(VlessProfile p)
    {
        if (p.Security == VlessSecurity.None) return null;
        var tls = new Dictionary<string, object?>
        {
            ["enabled"] = true,
            ["server_name"] = string.IsNullOrEmpty(p.Sni) ? p.Host : p.Sni
        };
        if (p.Alpn.Count > 0) tls["alpn"] = p.Alpn.ToArray();
        if (p.AllowInsecure) tls["insecure"] = true;

        if (p.Security == VlessSecurity.Reality)
        {
            tls["utls"] = new Dictionary<string, object?> { ["enabled"] = true, ["fingerprint"] = string.IsNullOrEmpty(p.Fp) ? "chrome" : p.Fp };
            tls["reality"] = new Dictionary<string, object?> { ["enabled"] = true, ["public_key"] = p.Pbk, ["short_id"] = p.Sid };
        }
        else
        {
            if (!string.IsNullOrEmpty(p.Fp))
                tls["utls"] = new Dictionary<string, object?> { ["enabled"] = true, ["fingerprint"] = p.Fp };
        }
        return tls;
    }

    private static Dictionary<string, object?>? BuildTransport(VlessProfile p)
    {
        switch (p.Transport)
        {
            case VlessTransport.Tcp: return null;
            case VlessTransport.Ws:
                var ws = new Dictionary<string, object?> { ["type"] = "ws", ["path"] = string.IsNullOrEmpty(p.Path) ? "/" : p.Path };
                if (!string.IsNullOrEmpty(p.TransportHost))
                    ws["headers"] = new Dictionary<string, string> { ["Host"] = p.TransportHost };
                return ws;
            case VlessTransport.Grpc:
                return new Dictionary<string, object?> { ["type"] = "grpc", ["service_name"] = p.ServiceName };
            case VlessTransport.H2:
            case VlessTransport.Http:
                var http = new Dictionary<string, object?> { ["type"] = "http", ["path"] = string.IsNullOrEmpty(p.Path) ? "/" : p.Path };
                if (!string.IsNullOrEmpty(p.TransportHost)) http["host"] = new[] { p.TransportHost };
                return http;
            case VlessTransport.HttpUpgrade:
                return new Dictionary<string, object?> { ["type"] = "httpupgrade", ["path"] = string.IsNullOrEmpty(p.Path) ? "/" : p.Path, ["host"] = p.TransportHost };
            case VlessTransport.Xhttp:
                return new Dictionary<string, object?> { ["type"] = "xhttp", ["path"] = string.IsNullOrEmpty(p.Path) ? "/" : p.Path, ["host"] = p.TransportHost };
            default: return null;
        }
    }

    public static void WriteDebug(VlessProfile p, string? path = null)
    {
        path ??= Path.Combine(AppPaths.DataDirectory, "config.debug.json");
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        File.WriteAllText(path, Build(p));
    }
}
