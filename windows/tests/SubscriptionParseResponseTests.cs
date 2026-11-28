using System;
using System.Text;
using VpnCore;
using VpnSubscriptions;
using Xunit;

public class SubscriptionParseResponseTests
{
    [Fact]
    public void ParseResponse_Base64SingleSsLine_NoNewline_IsParsed()
    {
        var link = "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@1.2.3.4:443#b64ss";
        var body = Convert.ToBase64String(Encoding.UTF8.GetBytes(link));

        var dir = CreateTempDir();
        try
        {
            using var svc = new SubscriptionService(dir);
            var profiles = svc.ParseResponse(body);

            Assert.Single(profiles);
            var p = profiles[0];
            Assert.Equal(ProxyKind.Shadowsocks, p.Kind);
            Assert.Equal("1.2.3.4", p.Host);
            Assert.Equal(443, p.Port);
        }
        finally
        {
            TryDeleteDir(dir);
        }
    }

    [Fact]
    public void ParseResponse_PlainTextSingleSsLine_IsParsed()
    {
        var body = "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@1.2.3.4:443#plainss";

        var dir = CreateTempDir();
        try
        {
            using var svc = new SubscriptionService(dir);
            var profiles = svc.ParseResponse(body);

            Assert.Single(profiles);
            Assert.Equal(ProxyKind.Shadowsocks, profiles[0].Kind);
        }
        finally
        {
            TryDeleteDir(dir);
        }
    }

    [Fact]
    public void ParseResponse_Base64SingleVlessLine_NoNewline_StillParsed()
    {
        var link = "vless://11111111-1111-1111-1111-111111111111@1.2.3.4:443?encryption=none&security=tls&sni=example.com&type=tcp#vless";
        var body = Convert.ToBase64String(Encoding.UTF8.GetBytes(link));

        var dir = CreateTempDir();
        try
        {
            using var svc = new SubscriptionService(dir);
            var profiles = svc.ParseResponse(body);

            Assert.Single(profiles);
            Assert.Equal(ProxyKind.Vless, profiles[0].Kind);
        }
        finally
        {
            TryDeleteDir(dir);
        }
    }

    private static string CreateTempDir()
    {
        var dir = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "VpnTests", Guid.NewGuid().ToString("N"));
        System.IO.Directory.CreateDirectory(dir);
        return dir;
    }

    private static void TryDeleteDir(string dir)
    {
        try
        {
            if (System.IO.Directory.Exists(dir))
                System.IO.Directory.Delete(dir, recursive: true);
        }
        catch
        {
            // best-effort cleanup; temp files should not fail tests
        }
    }
}
