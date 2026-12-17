using System;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Threading.Tasks;
using VpnSubscriptions;
using Xunit;

public class SubscriptionRefreshFailureTests
{
    [Fact]
    public async Task RefreshAllAsync_UnreachableSubscription_ReportsFailureWithoutThrowing()
    {
        var port = GetFreePort();
        var dir = CreateTempDir();
        try
        {
            using var svc = new SubscriptionService(dir);
            var sub = svc.AddSubscription("Broken-" + Guid.NewGuid().ToString("N"), $"http://127.0.0.1:{port}/sub");

            var summary = await svc.RefreshAllAsync();

            Assert.Equal(1, summary.Total);
            Assert.Equal(0, summary.Succeeded);
            Assert.Equal(1, summary.Failed);
            Assert.Empty(sub.Profiles);
        }
        finally
        {
            TryDeleteDir(dir);
        }
    }

    [Fact]
    public async Task RefreshAsync_ServerError_KeepsCachedProfiles()
    {
        const string ssBody = "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@1.2.3.4:443#cached";
        var port = GetFreePort();
        using var listener = new TcpListener(IPAddress.Loopback, port);
        listener.Start();
        var dir = CreateTempDir();
        try
        {
            using var svc = new SubscriptionService(dir);
            var sub = svc.AddSubscription("Flaky-" + Guid.NewGuid().ToString("N"), $"http://127.0.0.1:{port}/sub");

            // First refresh succeeds and caches one profile.
            var serve = ServeOnceAsync(listener, status: "200 OK", body: ssBody);
            Assert.True(await svc.RefreshAsync(sub));
            await serve;
            Assert.Single(sub.Profiles);

            // A later refresh that fails must keep the cached profile instead of
            // throwing (which used to crash the app) or wiping the subscription.
            var fail = ServeTwiceAsync(listener, status: "500 Internal Server Error", body: "");
            Assert.False(await svc.RefreshAsync(sub));
            await fail;
            Assert.Single(sub.Profiles);
        }
        finally
        {
            listener.Stop();
            TryDeleteDir(dir);
        }
    }

    private static async Task ServeOnceAsync(TcpListener listener, string status, string body)
    {
        using var client = await listener.AcceptTcpClientAsync();
        using var stream = client.GetStream();
        using var reader = new StreamReader(stream, Encoding.ASCII, false, 1024, leaveOpen: true);
        string? line;
        while (!string.IsNullOrEmpty(line = await reader.ReadLineAsync())) { }
        var bytes = Encoding.UTF8.GetBytes(body);
        var header = Encoding.ASCII.GetBytes(
            $"HTTP/1.1 {status}\r\nContent-Type: text/plain\r\nContent-Length: {bytes.Length}\r\nConnection: close\r\n\r\n");
        await stream.WriteAsync(header, 0, header.Length);
        await stream.WriteAsync(bytes, 0, bytes.Length);
        await stream.FlushAsync();
    }

    // FetchAsync retries once, so a failed refresh needs two responses.
    private static async Task ServeTwiceAsync(TcpListener listener, string status, string body)
    {
        await ServeOnceAsync(listener, status, body);
        await ServeOnceAsync(listener, status, body);
    }

    private static int GetFreePort()
    {
        var l = new TcpListener(IPAddress.Loopback, 0);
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
