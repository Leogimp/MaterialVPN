using System.Text;

namespace VpnCore;

public static class AppPaths
{
    public const string AppName = "VpnClient";
    public const int MaxLogMessageLength = 2000;

    private static readonly Lazy<string> _dataDir = new(ResolveDataDirectory);

    public static string DataDirectory => _dataDir.Value;

    private static string ResolveDataDirectory()
    {
        // Single canonical store for every copy of the app (debug build, publish
        // build, any concurrently running instance): %APPDATA%\VpnClient.
        // Previously the store lived next to each exe ("exe\data"), so a debug
        // build and a publish build each kept their own configs/subscriptions
        // and went out of sync when several agents ran different copies.
        var dir = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), AppName);
        Directory.CreateDirectory(dir);
        return dir;
    }

    /// <summary>
    /// Input validation for every message that reaches ui.log: control
    /// characters and CR/LF are removed (a crafted message can never forge a
    /// second log entry) and the message is length-capped so a runaway string
    /// cannot bloat the file. Returns the safe form of <paramref name="message"/>.
    /// </summary>
    public static string SanitizeLogMessage(string? message)
    {
        if (string.IsNullOrEmpty(message)) return "";
        var sb = new StringBuilder(Math.Min(message.Length, MaxLogMessageLength));
        foreach (var c in message)
        {
            if (c == '\r' || c == '\n') sb.Append(' ');
            else if (c >= 0x20 && c != 0x7F) sb.Append(c);
        }
        var safe = sb.ToString();
        return safe.Length > MaxLogMessageLength ? safe[..MaxLogMessageLength] : safe;
    }

    public static void Log(string message)
    {
        try
        {
            Directory.CreateDirectory(DataDirectory);
            File.AppendAllText(Path.Combine(DataDirectory, "ui.log"),
                $"{DateTime.Now:HH:mm:ss.fff} {SanitizeLogMessage(message)}{Environment.NewLine}");
        }
        catch { }
    }
}