using System;
using System.IO;
using System.Text.Json;

namespace VpnCore;

public sealed class AppSettings
{
    public int Mtu { get; set; } = 1400;
    public string Stack { get; set; } = "system";

    /// <summary>Opt-in beta feedback ("Protelemetry"). Off by default; when on,
    /// battery samples and client-caused connection-failure logs are shared.</summary>
    public bool TelemetryEnabled { get; set; } = false;

    /// <summary>Self-hosted OpenTelemetry collector (OTLP/HTTP) base URL.
    /// Empty disables uploading (nothing is collected either while the toggle
    /// is off).</summary>
    public string TelemetryEndpoint { get; set; } = "https://telem.localcon.space";

    /// <summary>Bearer token for the telemetry collector. Kept out of the UI
    /// on purpose; set it here or via a secret store, never in source.</summary>
    public string TelemetryToken { get; set; } = "";

    /// <summary>Active subscription tier id (empty = no plan). Demo checkout:
    /// the purchase flow on the Plans page writes the tier the user chose.</summary>
    public string ActivePlanId { get; set; } = "";

    /// <summary>Billing cycle of the active plan: "monthly" or "yearly".</summary>
    public string ActivePlanCycle { get; set; } = "";

    /// <summary>ISO-8601 UTC moment the active plan was purchased; drives the
    /// renewal date shown on the Plans page.</summary>
    public string ActivePlanSince { get; set; } = "";

    /// <summary>Anonymous install fingerprint: a random GUID generated once per
    /// install and sent as an OTLP resource attribute so the backend can
    /// attribute feedback to a client without collecting device identifiers.</summary>
    public string TelemetryFingerprint { get; set; } = "";

    /// <summary>How many connections actually worked (verified by the
    /// post-connect connectivity probe). Drives the one-time "help us improve"
    /// data-collection prompt shown after the fourth working connection.</summary>
    public int SuccessfulConnections { get; set; } = 0;

    /// <summary>The data-collection prompt has been shown once (accepted or
    /// declined): never pop it up again.</summary>
    public bool TelemetryPrompted { get; set; } = false;

    /// <summary>Check GitHub for a newer release every time the app cold-starts.
    /// On by default; the Settings page can turn it off.</summary>
    public bool UpdatesEnabled { get; set; } = true;

    private static string FilePath => Path.Combine(AppPaths.DataDirectory, "settings.json");

    public static AppSettings Load()
    {
        try
        {
            if (File.Exists(FilePath))
            {
                var loaded = JsonSerializer.Deserialize<AppSettings>(File.ReadAllText(FilePath)) ?? new AppSettings();
                if (string.IsNullOrWhiteSpace(loaded.TelemetryFingerprint))
                {
                    // First load on a fresh install: generate the anonymous
                    // fingerprint once and persist it immediately.
                    loaded.TelemetryFingerprint = Guid.NewGuid().ToString();
                    loaded.Save();
                }
                return loaded;
            }
        }
        catch (Exception) { }
        var fresh = new AppSettings { TelemetryFingerprint = Guid.NewGuid().ToString() };
        fresh.Save();
        return fresh;
    }

    public void Save()
    {
        try
        {
            Directory.CreateDirectory(AppPaths.DataDirectory);
            File.WriteAllText(FilePath, JsonSerializer.Serialize(this, new JsonSerializerOptions { WriteIndented = true }));
        }
        catch (Exception) { }
    }
}
