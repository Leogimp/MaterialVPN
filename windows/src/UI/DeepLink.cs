using System;
using System.IO;
using Microsoft.Win32;
using VpnCore;

namespace MaterialVpn;

/// <summary>
/// Parses and dispatches <c>materialvpn://add-sub?url=...&amp;name=...</c> launch
/// links so the subscription page's "Add" button can hand a subscription URL
/// straight to the app. A second instance (single-instance app) writes the URL
/// to a handoff file and activates the first instance, which consumes it.
/// </summary>
public static class DeepLink
{
    public const string Scheme = "materialvpn";
    public const string Host = "add-sub";

    /// <summary>Handoff file used to pass a link from a second instance to the first.</summary>
    public static string HandoffPath { get; } =
        Path.Combine(AppPaths.DataDirectory, "deeplink.txt");

    /// <summary>
    /// Parses one command-line argument as a <c>materialvpn://add-sub</c> link.
    /// Returns true and the subscription URL when the argument is a valid link.
    /// </summary>
    public static bool TryParse(string? raw, out string subUrl)
    {
        subUrl = "";
        if (string.IsNullOrWhiteSpace(raw)) return false;

        Uri uri;
        try
        {
            uri = new Uri(raw.Trim());
        }
        catch (UriFormatException)
        {
            return false;
        }

        if (!string.Equals(uri.Scheme, Scheme, StringComparison.OrdinalIgnoreCase)) return false;
        if (!string.Equals(uri.Host, Host, StringComparison.OrdinalIgnoreCase)) return false;

        var url = GetQueryValue(uri.Query, "url");
        if (!IsHttpUrl(url)) return false;

        subUrl = url;
        return true;
    }

    private static bool IsHttpUrl(string value) =>
        value.StartsWith("http://", StringComparison.OrdinalIgnoreCase) ||
        value.StartsWith("https://", StringComparison.OrdinalIgnoreCase);

    /// <summary>Extracts a decoded query value from a raw query string ("?a=1&b=2").</summary>
    private static string GetQueryValue(string query, string key)
    {
        if (string.IsNullOrEmpty(query)) return "";
        var trimmed = query.StartsWith("?", StringComparison.Ordinal) ? query[1..] : query;
        foreach (var pair in trimmed.Split('&'))
        {
            var sep = pair.IndexOf('=');
            if (sep <= 0) continue;
            if (!string.Equals(pair[..sep], key, StringComparison.OrdinalIgnoreCase)) continue;
            var value = pair[(sep + 1)..];
            var withPlus = value.Replace('+', ' ');
            return Uri.UnescapeDataString(withPlus);
        }

        return "";
    }

    /// <summary>Writes the URL for the running instance to pick up.</summary>
    public static void WriteHandoff(string subUrl)
    {
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(HandoffPath)!);
            File.WriteAllText(HandoffPath, subUrl);
        }
        catch (Exception ex)
        {
            AppPaths.Log("DeepLink handoff write error: " + ex);
        }
    }

    /// <summary>Reads and removes a handoff link left by a second instance.</summary>
    public static bool TryReadHandoff(out string subUrl)
    {
        subUrl = "";
        string text;
        try
        {
            if (!File.Exists(HandoffPath)) return false;
            text = File.ReadAllText(HandoffPath).Trim();
            File.Delete(HandoffPath);
        }
        catch (Exception ex)
        {
            AppPaths.Log("DeepLink handoff read error: " + ex);
            return false;
        }

        // The handoff file stores the subscription URL itself (not the
        // materialvpn:// wrapper that carried it between processes).
        if (!IsHttpUrl(text)) return false;
        subUrl = text;
        return true;
    }

    /// <summary>Removes a stale handoff file (best-effort).</summary>
    public static void ClearHandoff()
    {
        try
        {
            File.Delete(HandoffPath);
        }
        catch
        {
            // Nothing to clean up or already gone.
        }
    }

    /// <summary>
    /// Registers the <c>materialvpn://</c> protocol for the current user so the
    /// subscription page's Add button works for portable installs too. The
    /// installer writes the same keys; the app only repairs them when missing.
    /// </summary>
    public static void EnsureProtocolRegistered()
    {
        try
        {
            var exePath = Environment.ProcessPath;
            if (string.IsNullOrEmpty(exePath)) return;
            var command = $"\"{exePath}\" \"%1\"";

            using (var root = Registry.CurrentUser.OpenSubKey(@"Software\Classes\materialvpn", writable: true)
                       ?? Registry.CurrentUser.CreateSubKey(@"Software\Classes\materialvpn"))
            {
                if (root is null) return;
                if (root.GetValue("URL Protocol") is null) root.SetValue("URL Protocol", "");
            }

            using (var cmd = Registry.CurrentUser.OpenSubKey(@"Software\Classes\materialvpn\shell\open\command", writable: true)
                       ?? Registry.CurrentUser.CreateSubKey(@"Software\Classes\materialvpn\shell\open\command"))
            {
                if (cmd is null) return;
                var existing = cmd.GetValue(null) as string;
                if (!string.Equals(existing, command, StringComparison.OrdinalIgnoreCase))
                {
                    cmd.SetValue(null, command);
                }
            }
        }
        catch (Exception ex)
        {
            // Registration is best-effort; the installer covers installed setups.
            AppPaths.Log("DeepLink protocol register error: " + ex);
        }
    }
}
