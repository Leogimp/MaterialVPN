using System;
using System.Diagnostics;
using System.Net.Http;
using System.Reflection;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using VpnCore;

namespace MaterialVpn;

/// <summary>
/// Checks GitHub for a newer release of the app. Both the automatic check on
/// cold start and the manual "Check for updates" button in Settings go through
/// this; it never auto-installs anything — it only compares versions and hands
/// the user to the releases page.
/// </summary>
public static class UpdateService
{
    private const string LatestApiUrl = "https://api.github.com/repos/Leogimp/MaterialVPN/releases/latest";
    public const string ReleasesUrl = "https://github.com/Leogimp/MaterialVPN/releases/latest";

    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(10) };

    /// <summary>Matches "1.2.3"-style runs (2+ dotted numbers) inside release tags like "android-v0.2.23".</summary>
    private static readonly Regex VersionPattern = new(@"\d+(?:\.\d+){1,3}", RegexOptions.Compiled);

    static UpdateService()
    {
        // GitHub rejects API requests without a User-Agent.
        Http.DefaultRequestHeaders.UserAgent.ParseAdd("MaterialVPN/" + CurrentVersion());
    }

    public sealed record UpdateInfo(string Version, string Url);

    /// <summary>The running app's version, e.g. "0.2.20" (csproj Version).</summary>
    public static string CurrentVersion()
    {
        var v = Assembly.GetEntryAssembly()?.GetName().Version;
        return v == null ? "0.0.0" : v.ToString(3);
    }

    /// <summary>
    /// Fetches the latest stable release from GitHub. Null means the network
    /// failed or the response wasn't understood — the caller just shows a
    /// soft "couldn't check" message.
    /// </summary>
    public static async Task<UpdateInfo?> CheckLatestAsync()
    {
        try
        {
            using var resp = await Http.GetAsync(LatestApiUrl);
            if (!resp.IsSuccessStatusCode)
            {
                AppPaths.Log("Update check: GitHub returned " + (int)resp.StatusCode);
                return null;
            }
            using var stream = await resp.Content.ReadAsStreamAsync();
            var release = await JsonSerializer.DeserializeAsync<GitHubRelease>(stream);
            var tag = release?.TagName?.Trim();
            if (string.IsNullOrEmpty(tag)) return null;
            // Normalize for display: "android-v0.2.23" shows up as "0.2.23".
            var parsed = ParseVersion(tag);
            var display = parsed == null ? tag : string.Join(".", parsed);
            return new UpdateInfo(display, string.IsNullOrEmpty(release?.HtmlUrl) ? ReleasesUrl : release!.HtmlUrl);
        }
        catch (Exception ex)
        {
            // Best-effort diagnostics: a silent null made "GitHub unreachable"
            // impossible to tell apart from "our code is broken".
            AppPaths.Log("Update check failed: " + ex.Message);
            return null;
        }
    }

    /// <summary>True when <paramref name="latest"/> is a strictly newer X.Y.Z than the running build.</summary>
    public static bool IsNewerVersion(string latest, string current)
    {
        var l = ParseVersion(latest);
        var c = ParseVersion(current);
        if (l == null || c == null) return false;
        for (int i = 0; i < 3; i++)
            if (l[i] != c[i]) return l[i] > c[i];
        return false;
    }

    /// <summary>"v1.2.3" / "android-v0.2.23" / "1.2.3-beta" → [1, 2, 3]. The
    /// numeric version may be embedded in a prefixed tag, so it's pulled out
    /// with a regex; null when the tag carries no version at all.</summary>
    private static int[]? ParseVersion(string? version)
    {
        if (string.IsNullOrWhiteSpace(version)) return null;
        // Longest number-dotted run in the tag, ignoring suffixes like "-beta".
        var matches = VersionPattern.Matches(version.Trim());
        if (matches.Count == 0) return null;
        var parts = matches[^1].Value.Split('.');
        var nums = new int[3];
        for (int i = 0; i < Math.Min(3, parts.Length); i++)
            if (!int.TryParse(parts[i], out nums[i])) return null;
        return nums;
    }

    /// <summary>Opens the releases page in the user's default browser.</summary>
    public static void OpenReleasesPage()
    {
        try
        {
            Process.Start(new ProcessStartInfo { FileName = ReleasesUrl, UseShellExecute = true });
        }
        catch (Exception ex)
        {
            AppPaths.Log("OpenReleasesPage error: " + ex.Message);
        }
    }

    private sealed record GitHubRelease(
        [property: JsonPropertyName("tag_name")] string? TagName,
        [property: JsonPropertyName("html_url")] string? HtmlUrl);
}
