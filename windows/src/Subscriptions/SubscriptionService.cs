using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;

namespace VpnSubscriptions;

public sealed class VlessProfileDto
{
    // reuse VpnCore.VlessProfile via project ref; store as serialized? We'll store links? 
}

/// <summary>Outcome of refreshing every remote subscription in one pass.</summary>
public readonly record struct RefreshSummary(int Total, int Succeeded, int Failed);

public sealed class Subscription
{
    public string Name { get; set; } = string.Empty;
    public string Url { get; set; } = string.Empty;
    public bool IsLocal { get; set; }
    public List<VpnCore.VlessProfile> Profiles { get; set; } = new();
}

public sealed class SubscriptionService : IDisposable
{
    private readonly HttpClient _http;
    private readonly string _file;
    private readonly object _saveLock = new();
    private List<Subscription> _subs = new();

    public SubscriptionService(string? dataDirectory = null)
    {
        _http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("VpnClient/1.0");
        var dir = string.IsNullOrWhiteSpace(dataDirectory)
            ? VpnCore.AppPaths.DataDirectory
            : dataDirectory;
        Directory.CreateDirectory(dir);
        _file = Path.Combine(dir, "subscriptions.json");
        Load();
    }

    public IReadOnlyList<Subscription> Subscriptions => _subs;

    private void Load()
    {
        try
        {
            if (File.Exists(_file))
            {
                var json = File.ReadAllText(_file);
                _subs = JsonSerializer.Deserialize<List<Subscription>>(json) ?? new();
            }
        }
        catch { _subs = new(); }
    }

    private void Save()
    {
        lock (_saveLock)
        {
            var json = JsonSerializer.Serialize(_subs, new JsonSerializerOptions { WriteIndented = true });
            var tmp = _file + ".tmp";
            File.WriteAllText(tmp, json);
            File.Move(tmp, _file, overwrite: true);
        }
    }

    public async Task<bool> RefreshAsync(Subscription sub)
    {
        if (sub.IsLocal) return true;
        try
        {
            string body = await FetchAsync(sub.Url);
            var profiles = ParseResponse(body);
            // dedup
            var existing = sub.Profiles;
            var merged = Dedup(existing.Concat(profiles));
            // keep old on failure? If parse yields none but fetch ok, maybe keep old. Spec: keep old on failed refresh.
            if (profiles.Count == 0 && existing.Count > 0)
            {
                // treat as failed? We'll keep old
                return false;
            }
            sub.Profiles = merged;
            Save();
            return true;
        }
        catch
        {
            return false;
        }
    }

    public async Task<RefreshSummary> RefreshAllAsync()
    {
        var remote = _subs.Where(s => !s.IsLocal).ToList();
        if (remote.Count == 0)
            return new RefreshSummary(Total: 0, Succeeded: 0, Failed: 0);

        int succeeded = 0;
        int failed = 0;
        await Parallel.ForEachAsync(remote, new ParallelOptions { MaxDegreeOfParallelism = 4 }, async (s, _) =>
        {
            // A refresh failure must never escape: the UI would otherwise treat
            // it as an unhandled async-void exception and terminate the app.
            try
            {
                if (await RefreshAsync(s).ConfigureAwait(false))
                    Interlocked.Increment(ref succeeded);
                else
                    Interlocked.Increment(ref failed);
            }
            catch
            {
                Interlocked.Increment(ref failed);
            }
        });
        return new RefreshSummary(remote.Count, succeeded, failed);
    }

    public void AddLocalLink(string link)
    {
        var sub = _subs.FirstOrDefault(s => s.IsLocal && s.Name == "Local")
                  ?? new Subscription { Name = "Local", IsLocal = true };
        if (!_subs.Contains(sub)) _subs.Add(sub);
        var r = VpnCore.VlessParser.Parse(link);
        if (r.IsSuccess && r.Profile != null)
        {
            if (!sub.Profiles.Any(p => Dup(p, r.Profile))) sub.Profiles.Add(r.Profile);
        }
        Save();
    }

    public Subscription AddSubscription(string name, string url)
    {
        var sub = new Subscription { Name = name, Url = url };
        _subs.Add(sub);
        Save();
        return sub;
    }


    public bool RemoveProfile(VpnCore.VlessProfile profile)
    {
        var sub = _subs.FirstOrDefault(s => s.Profiles.Contains(profile));
        if (sub == null) return false;
        sub.Profiles.Remove(profile);
        Save();
        return true;
    }

    private async Task<string> FetchAsync(string url)
    {
        Exception? last = null;
        for (int i = 0; i < 2; i++)
        {
            try
            {
                using var req = new HttpRequestMessage(HttpMethod.Get, url);
                var resp = await _http.SendAsync(req);
                resp.EnsureSuccessStatusCode();
                return await resp.Content.ReadAsStringAsync();
            }
            catch (Exception ex) { last = ex; await Task.Delay(500); }
        }
        throw last!;
    }

    public List<VpnCore.VlessProfile> ParseResponse(string body)
    {
        body = body.Trim();
        // try base64
        string text = body;
        try
        {
            var decoded = TryBase64(body);
            if (decoded != null) text = decoded;
        }
        catch { }
        // plain text fallback already
        var result = new List<VpnCore.VlessProfile>();
        foreach (var rawLine in text.Split(new[] { '\r', '\n' }, StringSplitOptions.RemoveEmptyEntries))
        {
            var line = rawLine.Trim();
            if (string.IsNullOrEmpty(line)) continue;
            if (line.StartsWith("#") || line.StartsWith("//")) continue;
            if (!line.StartsWith("vless://", StringComparison.OrdinalIgnoreCase) &&
                !line.StartsWith("ss://", StringComparison.OrdinalIgnoreCase))
            {
                // skip unsupported, log first 200? We'll skip
                continue;
            }
            var r = VpnCore.VlessParser.Parse(line);
            if (r.IsSuccess && r.Profile != null) result.Add(r.Profile);
        }
        return result;
    }

    private static string? TryBase64(string input)
    {
        var s = input.Replace("\n", "").Replace("\r", "").Trim();
        // if contains spaces/newlines maybe not base64; attempt
        if (s.Contains("vless://") || s.Contains("ss://")) return null; // plain text
        try
        {
            var b = s.Replace("-", "+").Replace("_", "/");
            switch (b.Length % 4) { case 2: b += "=="; break; case 3: b += "="; break; }
            var bytes = Convert.FromBase64String(b);
            var txt = Encoding.UTF8.GetString(bytes);
            if (txt.Contains("vless://") || txt.Contains("ss://") || txt.Contains("\n")) return txt;
            return null;
        }
        catch { return null; }
    }

    private static List<VpnCore.VlessProfile> Dedup(IEnumerable<VpnCore.VlessProfile> src)
    {
        var list = new List<VpnCore.VlessProfile>();
        foreach (var p in src)
        {
            if (!list.Any(x => Dup(x, p))) list.Add(p);
        }
        return list;
    }

    private static bool Dup(VpnCore.VlessProfile a, VpnCore.VlessProfile b)
    {
        if (a.Kind != b.Kind) return false;
        if (a.Kind == VpnCore.ProxyKind.Shadowsocks)
        {
            return string.Equals(a.Host, b.Host, StringComparison.OrdinalIgnoreCase)
                && a.Port == b.Port
                && string.Equals(a.SsMethod, b.SsMethod, StringComparison.OrdinalIgnoreCase)
                && string.Equals(a.SsPassword, b.SsPassword, StringComparison.Ordinal)
                && a.ShadowTlsPort == b.ShadowTlsPort
                && string.Equals(a.ShadowTlsPassword ?? string.Empty, b.ShadowTlsPassword ?? string.Empty, StringComparison.Ordinal)
                && string.Equals(a.ShadowTlsSni ?? string.Empty, b.ShadowTlsSni ?? string.Empty, StringComparison.OrdinalIgnoreCase)
                && a.ShadowTlsVersion == b.ShadowTlsVersion;
        }

        return a.Host == b.Host && a.Port == b.Port && a.Uuid == b.Uuid && a.Sni == b.Sni;
    }

    public void Dispose()
    {
        _http.Dispose();
    }
}
