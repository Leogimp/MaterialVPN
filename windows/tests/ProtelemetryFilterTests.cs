using VpnCore;
using Xunit;

namespace VpnTests;

public class ProtelemetryFilterTests
{
    [Theory]
    [InlineData("FATAL[config] decode config at content: missing field: server")]
    [InlineData("FATAL start: parse config: invalid character")]
    [InlineData("ERROR[0004] failed to build tun: create adapter failed")]
    [InlineData("FATAL[log] open log file: bind: address already in use")]
    [InlineData("panic: runtime error: invalid memory address")]
    [InlineData("ERROR tun: wintun: create: permission denied")]
    [InlineData("ERROR sing-box startup: port out of range")]
    public void ClientCausedLinesAreKept(string line)
    {
        Assert.True(ProtelemetryFilter.IsClientCaused(line));
        Assert.NotNull(ProtelemetryFilter.SanitizeLine(line));
    }

    [Theory]
    [InlineData("ERROR outbound: dial tcp 203.0.113.10:443: i/o timeout")]
    [InlineData("WARN inbound: dial: connection refused")]
    [InlineData("ERROR tls: handshake failed: certificate is not trusted")]
    [InlineData("ERROR outbound: connection reset by peer")]
    [InlineData("ERROR router: no available node")]
    [InlineData("INFO inbound/tun: tun started")]
    public void RemoteOrNetworkFailuresAreDropped(string line)
    {
        Assert.False(ProtelemetryFilter.IsClientCaused(line));
        Assert.Null(ProtelemetryFilter.SanitizeLine(line));
    }

    [Fact]
    public void LocalBindTimeoutIsStillClientCaused()
    {
        // Client evidence outweighs network patterns in the same line.
        Assert.True(ProtelemetryFilter.IsClientCaused("ERROR tun: bind: i/o timeout"));
    }

    [Fact]
    public void RedactRemovesUuidsLinksHexAndHosts()
    {
        var redacted = ProtelemetryFilter.Redact(
            "parse config: vless://ad3f2d34-1b2c-4d5e-9f0a-1234567890ab@vpn.example.com:443");
        Assert.DoesNotContain("ad3f2d34", redacted);
        Assert.DoesNotContain("vpn.example.com", redacted);
        Assert.DoesNotContain(":443", redacted);
        Assert.Contains("[redacted]", redacted);
    }

    [Fact]
    public void RedactRemovesIpAddresses()
    {
        var redacted = ProtelemetryFilter.Redact("FATAL bind: 192.168.1.55:1080 already in use");
        Assert.DoesNotContain("192.168.1.55", redacted);
        Assert.Contains("[redacted]", redacted);
    }

    [Fact]
    public void RedactKeepsPlainTechnicalContent()
    {
        var redacted = ProtelemetryFilter.Redact("FATAL decode config at content: missing field server");
        Assert.Equal("FATAL decode config at content: missing field server", redacted);
    }

    [Fact]
    public void EmptyLinesAreNeverKept()
    {
        Assert.False(ProtelemetryFilter.IsClientCaused(""));
        Assert.False(ProtelemetryFilter.IsClientCaused("   "));
        Assert.Null(ProtelemetryFilter.SanitizeLine(null));
    }
}
