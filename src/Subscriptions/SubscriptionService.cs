using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Threading.Tasks;

namespace VpnSubscriptions;

public sealed class VlessProfileDto
{
    // reuse VpnCore.VlessProfile via project ref; store as serialized? We'll store links? 
}

public sealed class Subscription
{
    public string Name { get; set; } = string.Empty;
    public string Url { get; set; } = string.Empty;
    public bool IsLocal { get; set; }
    public List<VpnCore.VlessProfile> Profiles { get; set; } = new();
}

public sealed class SubscriptionService
{
    private readonly HttpClient _http;
    private readonly string _file;
    private List<Subscription> _subs = new();

    public SubscriptionService()
    {
        _http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("VpnClient/1.0");
        Directory.CreateDirectory(VpnCore.AppPaths.DataDirectory);
        _file = Path.Combine(VpnCore.AppPaths.DataDirectory, "subscriptions.json");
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
        var json = JsonSerializer.Serialize(_subs, new JsonSerializerOptions { WriteIndented = true });
        File.WriteAllText(_file, json);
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

    public async Task RefreshAllAsync()
    {
        foreach (var s in _subs.ToList())
            await RefreshAsync(s);
    }

    public void AddLocalLink(string link)
    {
        var sub = _subs.FirstOrDefault(s => s.IsLocal) ?? new Subscription { Name = "Local", IsLocal = true };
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
            if (!line.StartsWith("vless://", StringComparison.OrdinalIgnoreCase))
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
        if (s.Contains("vless://")) return null; // plain text
        try
        {
            var b = s.Replace("-", "+").Replace("_", "/");
            switch (b.Length % 4) { case 2: b += "=="; break; case 3: b += "="; break; }
            var bytes = Convert.FromBase64String(b);
            var txt = Encoding.UTF8.GetString(bytes);
            if (txt.Contains("vless://") || txt.Contains("\n")) return txt;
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

    private static bool Dup(VpnCore.VlessProfile a, VpnCore.VlessProfile b) =>
        a.Host == b.Host && a.Port == b.Port && a.Uuid == b.Uuid && a.Sni == b.Sni;
}
