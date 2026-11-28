using VpnCore;
using Xunit;

public class VlessParserTests
{
    private const string RealityLink = "vless://11111111-2222-3333-4444-555555555555@203.0.113.1:443?encryption=none&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=&security=reality&sid=0123456789abcdef&sni=example.com&spx=%2Fabc&support-x25519mlkem768=true&type=tcp#VLESS%20REALITY-CLIENT-TEST?serverDescription=VkxFU1MgUkVBTElUWQ==";

    [Fact]
    public void RealityLink_ParsesExpected()
    {
        var r = VlessParser.Parse(RealityLink);
        Assert.True(r.IsSuccess, r.Error);
        var p = r.Profile!;
        Assert.Equal("VLESS REALITY-CLIENT-TEST", p.Name);
        Assert.Equal(VlessSecurity.Reality, p.Security);
        Assert.Equal("example.com", p.Sni);
        Assert.Equal("/abc", p.Spx);
        Assert.Equal(string.Empty, p.Flow);
        Assert.Equal("VLESS REALITY", p.Description);
        Assert.Equal("chrome", p.Fp);
        Assert.Equal("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", p.Pbk);
    }

    [Fact]
    public void TcpPlain_Parses()
    {
        var link = "vless://11111111-2222-3333-4444-555555555555@example.com:8443?security=none&type=tcp#TCP";
        var r = VlessParser.Parse(link);
        Assert.True(r.IsSuccess);
        var p = r.Profile!;
        Assert.Equal("example.com", p.Host);
        Assert.Equal(8443, p.Port);
        Assert.Equal(VlessSecurity.None, p.Security);
        Assert.Equal(VlessTransport.Tcp, p.Transport);
        Assert.Equal("TCP", p.Name);
    }

    [Fact]
    public void WsTls_Parses()
    {
        var link = "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls&sni=example.com&type=ws&path=%2Fws&host=cdn.example.com#WS";
        var r = VlessParser.Parse(link);
        Assert.True(r.IsSuccess);
        var p = r.Profile!;
        Assert.Equal(VlessSecurity.Tls, p.Security);
        Assert.Equal(VlessTransport.Ws, p.Transport);
        Assert.Equal("/ws", p.Path);
        Assert.Equal("cdn.example.com", p.TransportHost);
    }

    [Fact]
    public void Grpc_Parses()
    {
        var link = "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls&type=grpc&serviceName=mygrpc#G";
        var r = VlessParser.Parse(link);
        Assert.True(r.IsSuccess);
        var p = r.Profile!;
        Assert.Equal(VlessTransport.Grpc, p.Transport);
        Assert.Equal("mygrpc", p.ServiceName);
    }

    [Fact]
    public void Malformed_NoThrow()
    {
        var r = VlessParser.Parse("not a link");
        Assert.False(r.IsSuccess);
        Assert.NotNull(r.Error);
    }

    [Fact]
    public void PercentEncoded_Spx()
    {
        var link = "vless://11111111-2222-3333-4444-555555555555@h:443?spx=%2Fabc&type=tcp";
        var r = VlessParser.Parse(link);
        Assert.True(r.IsSuccess);
        Assert.Equal("/abc", r.Profile!.Spx);
    }

    [Fact]
    public void UnknownParams_Preserved()
    {
        var link = "vless://11111111-2222-3333-4444-555555555555@h:443?foo=bar&type=tcp";
        var r = VlessParser.Parse(link);
        Assert.True(r.IsSuccess);
        Assert.True(r.Profile!.UnknownParams.ContainsKey("foo"));
        Assert.Equal("bar", r.Profile.UnknownParams["foo"]);
    }
}
