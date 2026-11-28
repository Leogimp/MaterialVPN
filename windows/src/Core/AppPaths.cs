namespace VpnCore;

public static class AppPaths
{
    public const string AppName = "VpnClient";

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

    public static void Log(string message)
    {
        try
        {
            Directory.CreateDirectory(DataDirectory);
            File.AppendAllText(Path.Combine(DataDirectory, "ui.log"),
                $"{DateTime.Now:HH:mm:ss.fff} {message}{Environment.NewLine}");
        }
        catch { }
    }
}