using System;
using System.IO;
using System.Linq;
using System.Net;
using System.Text;
using System.Threading.Tasks;
using VpnCore;
using VpnSubscriptions;
using Xunit;

public class SubscriptionDedupTests
{
    private static string UniqueHost(string tag) => $"{tag}-{Guid.NewGuid():N}.example.test";

    [Fact]
    public void SsParse_SameLink_ProducesStableIdentity()
    {
        const string link = "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@1.2.3.4:443#dup";
        var a = VlessParser.Parse(link).Profile!;
        var b = VlessParser.Parse(link).Profile!;

        Assert.Equal(a.Kind, b.Kind);
        Assert.Equal(a.Host, b.Host);
        Assert.Equal(a.Port, b.Port);
        Assert.Equal(a.SsMethod, b.SsMethod);
        Assert.Equal(a.SsPassword, b.SsPassword);
        Assert.Equal(a.ShadowTlsPort, b.ShadowTlsPort);
        Assert.Equal(a.ShadowTlsPassword, b.ShadowTlsPassword);
        Assert.Equal(a.ShadowTlsSni, b.ShadowTlsSni);
        Assert.Equal(a.ShadowTlsVersion, b.ShadowTlsVersion);
        Assert.Equal(a.Uuid, b.Uuid);
    }

    [Fact]
    public void AddLocalLink_SsReAdd_DoesNotDuplicate()
    {
        var host = UniqueHost("readd");
        var link = $"ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@{host}:443#readd";
        var dir = CreateTempDir();
        try
        {
            using var svc = new SubscriptionService(dir);

            svc.AddLocalLink(link);
            svc.AddLocalLink(link);

            var matches = svc.Subscriptions.SelectMany(s => s.Profiles)
                .Where(p => p.Kind == ProxyKind.Shadowsocks && p.Host == host && p.Port == 443)
                .ToList();
            Assert.Single(matches);
        }
        finally
        {
            TryDeleteDir(dir);
        }
    }


    [Fact]
    public async Task RefreshAsync_Ss_DoesNotDuplicateExisting()
    {
        var host = UniqueHost("refresh");
        var ssBody = $"ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@{host}:443#refresh";
        var port = GetFreePort();
        using var listener = new System.Net.Sockets.TcpListener(IPAddress.Loopback, port);
        listener.Start();
        var url = $"http://127.0.0.1:{port}/sub";
        var dir = CreateTempDir();

        async Task ServeOnce()
        {
            using var client = await listener.AcceptTcpClientAsync();
            using var stream = client.GetStream();
            using var reader = new StreamReader(stream, Encoding.ASCII, false, 1024, leaveOpen: true);
            // read request headers
            string? line;
            while (!string.IsNullOrEmpty(line = await reader.ReadLineAsync())) { }
            var body = Encoding.UTF8.GetBytes(ssBody);
            var header = Encoding.ASCII.GetBytes(
                "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: " + body.Length + "\r\nConnection: close\r\n\r\n");
            await stream.WriteAsync(header, 0, header.Length);
            await stream.WriteAsync(body, 0, body.Length);
            await stream.FlushAsync();
        }

        var serve = Task.Run(async () =>
        {
            await ServeOnce();
            await ServeOnce();
        });

        try
        {
            using var svc = new SubscriptionService(dir);
            var sub = svc.AddSubscription("RefreshDedup-" + Guid.NewGuid().ToString("N"), url);

            var first = await svc.RefreshAsync(sub);
            var second = await svc.RefreshAsync(sub);

            Assert.True(first);
            Assert.True(second);
            var matches = sub.Profiles.Where(p => p.Kind == ProxyKind.Shadowsocks && p.Host == host && p.Port == 443).ToList();
            Assert.Single(matches);

            await serve;
        }
        finally
        {
            listener.Stop();
            TryDeleteDir(dir);
        }
    }

    private static int GetFreePort()
    {
        var l = new System.Net.Sockets.TcpListener(IPAddress.Loopback, 0);
        l.Start();
        var port = ((IPEndPoint)l.LocalEndpoint).Port;
        l.Stop();
        return port;
    }

    private static string CreateTempDir()
    {
        var dir = Path.Combine(Path.GetTempPath(), "VpnTests", Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(dir);
        return dir;
    }

    private static void TryDeleteDir(string dir)
    {
        try
        {
            if (Directory.Exists(dir))
                Directory.Delete(dir, recursive: true);
        }
        catch
        {
            // best-effort cleanup; temp files should not fail tests
        }
    }
}
