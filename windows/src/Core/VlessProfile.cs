using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Linq;
using System.Text;

namespace VpnCore;

public enum VlessSecurity { None, Tls, Reality }
public enum VlessTransport { Tcp, Ws, Grpc, H2, Http, HttpUpgrade, Xhttp }
public enum ProxyKind { Vless, Shadowsocks }

public sealed class VlessProfile : INotifyPropertyChanged
{
    private string _description = string.Empty;

    public event PropertyChangedEventHandler? PropertyChanged;

    public ProxyKind Kind { get; set; } = ProxyKind.Vless;
    public Guid Uuid { get; set; }
    public string Host { get; set; } = string.Empty;
    public int Port { get; set; }
    public string Encryption { get; set; } = "none";
    public VlessSecurity Security { get; set; } = VlessSecurity.None;
    public string Sni { get; set; } = string.Empty;
    public string Fp { get; set; } = string.Empty;
    public List<string> Alpn { get; set; } = new();
    public bool AllowInsecure { get; set; }
    public string Pbk { get; set; } = string.Empty;
    public string Sid { get; set; } = string.Empty;
    public string Spx { get; set; } = string.Empty;
    public bool SupportX25519Mlkem768 { get; set; }
    public string Flow { get; set; } = string.Empty;
    public VlessTransport Transport { get; set; } = VlessTransport.Tcp;
    public string Path { get; set; } = string.Empty;
    public string TransportHost { get; set; } = string.Empty;
    public string ServiceName { get; set; } = string.Empty;
    public string Mode { get; set; } = string.Empty;
    public string Name { get; set; } = string.Empty;
    public string Description
    {
        get => _description;
        set
        {
            if (_description == value) return;
            _description = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Description)));
        }
    }

    // ----- Shadowsocks (Kind == Shadowsocks) -----
    public string SsMethod { get; set; } = string.Empty;
    public string SsPassword { get; set; } = string.Empty;

    /// <summary>Optional ShadowTLS v3 chain: when set, the Shadowsocks outbound is
    /// dialed through a shadowtls outbound (same host, this port).</summary>
    public int? ShadowTlsPort { get; set; }
    public string? ShadowTlsPassword { get; set; }
    public string? ShadowTlsSni { get; set; }
    public int ShadowTlsVersion { get; set; } = 3;

    public Dictionary<string, string> UnknownParams { get; set; } = new(StringComparer.OrdinalIgnoreCase);
}

public sealed class VlessParseResult
{
    public bool IsSuccess { get; init; }
    public VlessProfile? Profile { get; init; }
    public string? Error { get; init; }
    public static VlessParseResult Ok(VlessProfile p) => new() { IsSuccess = true, Profile = p };
    public static VlessParseResult Fail(string err) => new() { IsSuccess = false, Error = err };
}
