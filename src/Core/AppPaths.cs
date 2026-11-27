namespace VpnCore;

public static class AppPaths
{
    public const string AppName = "VpnClient";

    private static readonly Lazy<string> _dataDir = new(ResolveDataDirectory);

    public static string DataDirectory => _dataDir.Value;

    private static string ResolveDataDirectory()
    {
        var appDir = Path.Combine(AppContext.BaseDirectory, "data");
        var legacyDir = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), AppName);

        try
        {
            Directory.CreateDirectory(appDir);
            MigrateLegacyData(appDir, legacyDir);
            return appDir;
        }
        catch
        {
            Directory.CreateDirectory(legacyDir);
            return legacyDir;
        }
    }

    private static void MigrateLegacyData(string appDir, string legacyDir)
    {
        try
        {
            if (!Directory.Exists(legacyDir)) return;

            foreach (var name in new[] { "subscriptions.json", "settings.json" })
            {
                var dst = Path.Combine(appDir, name);
                var src = Path.Combine(legacyDir, name);
                if (File.Exists(dst) || !File.Exists(src)) continue;
                File.Copy(src, dst, overwrite: false);
            }
        }
        catch { }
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