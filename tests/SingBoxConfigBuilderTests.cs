using System;
using System.Diagnostics;
using System.IO;
using VpnCore;
using Xunit;

public class SingBoxConfigBuilderTests
{
    [Fact]
    public void RealityProfile_Fields()
    {
        var r = VlessParser.Parse("vless://11111111-2222-3333-4444-555555555555@203.0.113.1:443?encryption=none&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=&security=reality&sid=0123456789abcdef&sni=example.com&spx=%2Fabc&support-x25519mlkem768=true&type=tcp#X");
        Assert.True(r.IsSuccess);
        var cfg = SingBoxConfigBuilder.Build(r.Profile!);
        Assert.Contains("\"server\": \"203.0.113.1\"", cfg);
        Assert.Contains("\"server_port\": 443", cfg);
        Assert.Contains("11111111-2222-3333-4444-555555555555", cfg);
        Assert.Contains("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", cfg);
        Assert.Contains("0123456789abcdef", cfg);
        Assert.Contains("\"server_name\": \"example.com\"", cfg);
        Assert.Contains("\"fingerprint\": \"chrome\"", cfg);
        Assert.DoesNotContain("\"multiplex\"", cfg);
    }

    [Fact]
    public void Config_PassesSingBoxCheck()
    {
        var r = VlessParser.Parse("vless://11111111-2222-3333-4444-555555555555@203.0.113.1:443?encryption=none&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=&security=reality&sid=0123456789abcdef&sni=example.com&type=tcp#X");
        var cfg = SingBoxConfigBuilder.Build(r.Profile!);
        var dir = Path.Combine(Path.GetTempPath(), "vpn-test");
        Directory.CreateDirectory(dir);
        var file = Path.Combine(dir, "config.json");
        File.WriteAllText(file, cfg);
        var sb = Path.Combine(AppContext.BaseDirectory, "..", "..", "..", "..", "..", "assets", "sing-box.exe");
        if (!File.Exists(sb)) sb = Path.Combine(Directory.GetCurrentDirectory(), "assets", "sing-box.exe");
        if (!File.Exists(sb)) return;
        var psi = new ProcessStartInfo(sb, $"check -c \"{file}\"") { RedirectStandardOutput = true, RedirectStandardError = true, UseShellExecute = false };
        var p = Process.Start(psi)!;
        p.WaitForExit(30000);
        var err = p.StandardError.ReadToEnd();
        Assert.True(p.ExitCode == 0, $"exit={p.ExitCode} err={err}");
    }
}
