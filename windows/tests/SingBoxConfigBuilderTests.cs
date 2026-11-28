using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using VpnCore;
using Xunit;

public class SingBoxConfigBuilderTests
{
    [Fact]
    public void RealityProfile_Fields()
    {
        var r = VlessParser.Parse("vless://11111111-2222-3333-4444-555555555555@203.0.113.1:443?encryption=none&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&security=reality&sid=0123456789abcdef&sni=example.com&spx=%2Fabc&support-x25519mlkem768=true&type=tcp#X");
        Assert.True(r.IsSuccess);
        var cfg = SingBoxConfigBuilder.Build(r.Profile!);
        Assert.Contains("\"server\": \"203.0.113.1\"", cfg);
        Assert.Contains("\"server_port\": 443", cfg);
        Assert.Contains("11111111-2222-3333-4444-555555555555", cfg);
        Assert.Contains("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", cfg);
        Assert.Contains("0123456789abcdef", cfg);
        Assert.Contains("\"server_name\": \"example.com\"", cfg);
        Assert.Contains("\"fingerprint\": \"chrome\"", cfg);
        Assert.DoesNotContain("\"multiplex\"", cfg);
    }

    [Fact]
    public void Config_PassesSingBoxCheck()
    {
        var r = VlessParser.Parse("vless://11111111-2222-3333-4444-555555555555@203.0.113.1:443?encryption=none&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&security=reality&sid=0123456789abcdef&sni=example.com&type=tcp#X");
        var cfg = SingBoxConfigBuilder.Build(r.Profile!);
        var dir = CreateTempDir();
        try
        {
            var file = Path.Combine(dir, "config.json");
            File.WriteAllText(file, cfg);
            var sb = FindSingBox();
            if (sb == null) return;
            var psi = new ProcessStartInfo(sb, $"check -c \"{file}\"") { RedirectStandardOutput = true, RedirectStandardError = true, UseShellExecute = false };
            var p = Process.Start(psi)!;
            p.WaitForExit(30000);
            var err = p.StandardError.ReadToEnd();
            Assert.True(p.ExitCode == 0, $"exit={p.ExitCode} err={err}");
        }
        finally
        {
            TryDeleteDir(dir);
        }
    }

    private static readonly string SampleSsLink =
        "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206TURFeU16UTFOamM0T1dGaVkyUmxaakF4TWpNME5UWTNPRGxoWW1Oa1pXWT06Wm1Wa1kySmhPVGczTmpVME16SXhNR1psWkdOaVlUazROelkxTkRNeU1UQT0=@203.0.113.10:8443#ss-node";

    [Fact]
    public void SsLink_Parses()
    {
        var r = VlessParser.Parse(SampleSsLink);
        Assert.True(r.IsSuccess, r.Error);
        var p = r.Profile!;
        Assert.Equal(ProxyKind.Shadowsocks, p.Kind);
        Assert.Equal("203.0.113.10", p.Host);
        Assert.Equal(8443, p.Port);
        Assert.Equal("2022-blake3-aes-256-gcm", p.SsMethod);
        Assert.StartsWith("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", p.SsPassword);
        Assert.Equal("ss-node", p.Name);
    }

    [Fact]
    public void SsLegacyLink_Parses()
    {
        var inner = "2022-blake3-aes-256-gcm:PASS1:PASS2@1.2.3.4:9999";
        var b64 = Convert.ToBase64String(System.Text.Encoding.UTF8.GetBytes(inner));
        var r = VlessParser.Parse($"ss://{b64}#legacy");
        Assert.True(r.IsSuccess, r.Error);
        var p = r.Profile!;
        Assert.Equal(ProxyKind.Shadowsocks, p.Kind);
        Assert.Equal("1.2.3.4", p.Host);
        Assert.Equal(9999, p.Port);
        Assert.Equal("PASS1:PASS2", p.SsPassword);
    }

    [Fact]
    public void SsConfig_PassesSingBoxCheck()
    {
        var r = VlessParser.Parse(SampleSsLink);
        var p = r.Profile!;
        // Shadowsocks dialed through ShadowTLS v3 on 443
        p.ShadowTlsPort = 443;
        p.ShadowTlsPassword = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
        p.ShadowTlsSni = "example.com";
        var cfg = SingBoxConfigBuilder.Build(p);
        Assert.Contains("\"type\": \"shadowsocks\"", cfg);
        Assert.Contains("\"type\": \"shadowtls\"", cfg);
        Assert.Contains("\"detour\": \"shadowtls-out\"", cfg);

        var dir = CreateTempDir();
        try
        {
            var file = Path.Combine(dir, "config-ss.json");
            File.WriteAllText(file, cfg);
            var sb = FindSingBox();
            if (sb == null) return;
            var psi = new ProcessStartInfo(sb, $"check -c \"{file}\"") { RedirectStandardOutput = true, RedirectStandardError = true, UseShellExecute = false };
            var proc = Process.Start(psi)!;
            proc.WaitForExit(30000);
            var err = proc.StandardError.ReadToEnd();
            Assert.True(proc.ExitCode == 0, $"exit={proc.ExitCode} err={err}");
        }
        finally
        {
            TryDeleteDir(dir);
        }
    }

    [Fact]
    public void RemoveProfile_DeletesAndPersists()
    {
        var dir = CreateTempDir();
        try
        {
            var link = "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdEB0ZXN0LmNvbQ==@10.0.0.1:443#todelete";
            using (var svc = new VpnSubscriptions.SubscriptionService(dir))
            {
                svc.AddLocalLink(link);
                var p = svc.Subscriptions.SelectMany(s => s.Profiles).First(x => x.Host == "10.0.0.1");
                Assert.True(svc.RemoveProfile(p));
            }

            // reload from disk — must be gone
            using var svc2 = new VpnSubscriptions.SubscriptionService(dir);
            Assert.DoesNotContain(svc2.Subscriptions.SelectMany(s => s.Profiles), x => x.Host == "10.0.0.1" && x.Port == 443);
        }
        finally
        {
            TryDeleteDir(dir);
        }
    }

    [Fact]
    public void InvalidStack_FallsBackToSystem()
    {
        var r = VlessParser.Parse("vless://11111111-2222-3333-4444-555555555555@203.0.113.1:443?encryption=none&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&security=reality&sid=0123456789abcdef&sni=example.com&type=tcp#X");
        Assert.True(r.IsSuccess);
        var cfg = SingBoxConfigBuilder.Build(r.Profile!, 1400, "bogus");
        Assert.Contains("\"stack\": \"system\"", cfg);
    }

    [Fact]
    public void ValidStacks_AreAccepted()
    {
        var r = VlessParser.Parse("vless://11111111-2222-3333-4444-555555555555@203.0.113.1:443?encryption=none&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&security=reality&sid=0123456789abcdef&sni=example.com&type=tcp#X");
        Assert.True(r.IsSuccess);
        foreach (var stack in new[] { "system", "gvisor", "mixed", " gVisor " })
        {
            var cfg = SingBoxConfigBuilder.Build(r.Profile!, 1400, stack);
            var expected = stack.Trim().ToLowerInvariant();
            Assert.Contains($"\"stack\": \"{expected}\"", cfg);
        }
    }

    private static string CreateTempDir()
    {
        var dir = Path.Combine(Path.GetTempPath(), "VpnTests", Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(dir);
        return dir;
    }

    private static string? FindSingBox()
    {
        var candidates = new[]
        {
            Path.Combine(AppContext.BaseDirectory, "..", "..", "..", "..", "assets", "sing-box.exe"),
            Path.Combine(Directory.GetCurrentDirectory(), "windows", "assets", "sing-box.exe"),
            Path.Combine(Directory.GetCurrentDirectory(), "assets", "sing-box.exe"),
        };
        return candidates.Select(Path.GetFullPath).FirstOrDefault(File.Exists);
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
