using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.Json;
using System.Threading;

namespace VpnCore;

/// <summary>
/// Opt-in beta feedback ("Protelemetry") for the self-hosted
/// OpenTelemetry backend. While enabled it:
///   - samples battery status (charge %, AC line) once a minute and exports it
///     as an OTLP gauge metric (device.battery.level);
///   - captures sing-box logs on connection failure, keeps only client-caused
///     lines (ProtelemetryFilter) and exports them as OTLP log records.
/// Data is buffered in memory (capped) and pushed to the configured OTLP/HTTP
/// collector. When the user toggle is off, nothing is sampled or captured.
/// Uploads are rate limited: at most one flush per MinFlushIntervalSeconds,
/// with exponential backoff after failed sends, so a sing-box crash loop can
/// never flood the collector with requests.
/// </summary>
public sealed class TelemetryService : IDisposable
{
    private const string ScopeName = "material-vpn";
    private const int MaxLogRecords = 100;
    private const int MaxBatterySamples = 720; // 12h of 1-minute samples
    private const int MaxCapturedLineLength = 1000;
    private const int MaxBackoffMultiplier = 16;
    public const int MinFlushIntervalSeconds = 60;

    private readonly CoreController _core;
    private readonly Func<string?> _endpoint;
    private readonly Func<string?> _token;
    private readonly Func<string?> _fingerprint;
    private readonly Func<DateTimeOffset> _clock;
    private readonly Func<HttpRequestMessage, bool>? _sendOverride;
    private readonly int _minFlushSeconds;
    private static readonly HttpClient OtlpHttp = new() { Timeout = TimeSpan.FromSeconds(10) };
    private readonly object _lock = new();

    private readonly List<string> _coreSessionLog = new();
    private readonly List<LogRecord> _logRecords = new();
    private readonly List<BatterySample> _batterySamples = new();

    private Timer? _batteryTimer;
    private Timer? _flushTimer;
    private int _running; // 0/1; Volatile.Read has no bool overload
    private int _disposed;
    private bool _sending;
    private int _sendFailures;
    private DateTimeOffset? _lastSendAt;

    private bool Running => Volatile.Read(ref _running) != 0;

    private sealed class LogRecord
    {
        public long TimeUnixNano;
        public string Body = "";
    }

    private sealed class BatterySample
    {
        public long TimeUnixNano;
        public int LevelPercent; // 0-100, or -1 unknown
        public bool AcOnline;
    }

    public TelemetryService(AppSettings settings, CoreController core, Func<string?>? endpoint = null, Func<string?>? token = null, Func<string?>? fingerprint = null, Func<DateTimeOffset>? clock = null, Func<HttpRequestMessage, bool>? sendOverride = null, int? minFlushIntervalSeconds = null)
    {
        _core = core;
        _endpoint = endpoint ?? (() => settings.TelemetryEndpoint);
        _token = token ?? (() => settings.TelemetryToken);
        _fingerprint = fingerprint ?? (() => settings.TelemetryFingerprint);
        _clock = clock ?? (() => DateTimeOffset.UtcNow);
        _sendOverride = sendOverride;
        _minFlushSeconds = Math.Max(1, minFlushIntervalSeconds ?? MinFlushIntervalSeconds);
        _running = settings.TelemetryEnabled ? 1 : 0;

        _core.LogLine += OnCoreLog;
        _core.StateChanged += OnCoreState;

        if (_running == 1) Start();
    }

    /// <summary>Called by the settings toggle: starts/stops all collection.</summary>
    public void SetEnabled(bool enabled)
    {
        Volatile.Write(ref _running, enabled ? 1 : 0);
        if (enabled) Start();
        else Stop();
        AppPaths.Log("Protelemetry " + (enabled ? "enabled" : "disabled"));
    }

    private void Start()
    {
        lock (_lock)
        {
            _batteryTimer ??= new Timer(_ => SampleBattery(), null, TimeSpan.Zero, TimeSpan.FromMinutes(1));
            _flushTimer ??= new Timer(_ => Flush(), null, TimeSpan.FromMinutes(5), TimeSpan.FromMinutes(5));
        }
    }

    private void Stop()
    {
        lock (_lock)
        {
            _batteryTimer?.Dispose();
            _batteryTimer = null;
            _flushTimer?.Dispose();
            _flushTimer = null;
            _coreSessionLog.Clear();
            _batterySamples.Clear();
            // Consent ends here: nothing captured while enabled may ship after
            // the user turns telemetry off and on again later.
            _logRecords.Clear();
        }
    }

    private void OnCoreLog(object? sender, string? line)
    {
        if (string.IsNullOrEmpty(line)) return;
        lock (_lock)
        {
            if (_running == 0) return;
            _coreSessionLog.Add(line.Length > MaxCapturedLineLength ? line[..MaxCapturedLineLength] : line);
            if (_coreSessionLog.Count > 200) _coreSessionLog.RemoveAt(0);
        }
    }

    private void OnCoreState(object? sender, CoreState state)
    {
        if (state == CoreState.Connecting)
        {
            lock (_lock) _coreSessionLog.Clear();
            return;
        }
        if (state != CoreState.Error || !Running) return;

        string[] snapshot;
        lock (_lock) snapshot = _coreSessionLog.ToArray();

        // Only client-caused lines survive, redacted.
        var kept = snapshot
            .Select(ProtelemetryFilter.SanitizeLine)
            .OfType<string>()
            .ToList();
        if (kept.Count == 0) return; // remote/network failure: nothing to send

        lock (_lock)
        {
            foreach (var body in kept)
                _logRecords.Add(new LogRecord { TimeUnixNano = NowUnixNano(), Body = body });
            if (_logRecords.Count > MaxLogRecords)
                _logRecords.RemoveRange(0, _logRecords.Count - MaxLogRecords);
            // Captured once: repeated Error events from the same failing
            // session must not re-capture and re-upload identical records.
            _coreSessionLog.Clear();
        }
        AppPaths.Log($"Protelemetry captured {kept.Count} client-caused failure line(s)");
        Flush();
    }

    // ----- battery -----

    private void SampleBattery()
    {
        if (!Running) return;
        if (!TryGetPowerStatus(out var acOnline, out var levelPercent)) return;
        if (levelPercent < 0) return;

        lock (_lock)
        {
            if (_running == 0) return;
            _batterySamples.Add(new BatterySample { TimeUnixNano = NowUnixNano(), LevelPercent = levelPercent, AcOnline = acOnline });
            if (_batterySamples.Count > MaxBatterySamples) _batterySamples.RemoveAt(0);
        }
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct SYSTEM_POWER_STATUS
    {
        public byte ACLineStatus;        // 0 offline, 1 online, 255 unknown
        public byte BatteryFlag;
        public byte BatteryLifePercent;  // 0-100, 255 unknown
        public byte Reserved1;
        public uint BatteryLifeTime;
        public uint BatteryFullLifeTime;
    }

    [DllImport("kernel32.dll", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetSystemPowerStatus(out SYSTEM_POWER_STATUS lpSystemPowerStatus);

    private static bool TryGetPowerStatus(out bool acOnline, out int levelPercent)
    {
        acOnline = false;
        levelPercent = -1;
        try
        {
            if (!GetSystemPowerStatus(out var s)) return false;
            acOnline = s.ACLineStatus == 1;
            levelPercent = s.BatteryLifePercent == 255 ? -1 : s.BatteryLifePercent;
            return true;
        }
        catch { return false; } // non-Windows or API unavailable: skip the sample
    }

    // ----- OTLP/HTTP export -----

    private static long NowUnixNano() =>
        DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() * 1_000_000;

    private static object Attr(string key, string value) =>
        new { key, value = new { stringValue = value } };

    /// <summary>The fingerprint as it may appear in the OTLP payload: only
    /// values that pass ValidFingerprint travel; anything else degrades to
    /// "unset" so a hostile settings value can neither bloat the payload nor
    /// smuggle control characters to the collector.</summary>
    private string FingerprintForResource()
    {
        var fp = _fingerprint?.Invoke();
        return fp != null && ProtelemetryInputValidator.ValidFingerprint(fp) ? fp : "unset";
    }

    private object[] ResourceAttributes() =>
    [
        Attr("service.name", "material-vpn-windows"),
        Attr("service.version", AppVersion),
        Attr("client.platform", "windows"),
        Attr("client.fingerprint", FingerprintForResource()),
        Attr("telemetry.sdk.name", "material-vpn"),
        Attr("telemetry.sdk.language", "csharp"),
    ];

    private static string AppVersion
    {
        get
        {
            try { return System.Reflection.Assembly.GetEntryAssembly()?.GetName().Version?.ToString(3) ?? "1.0"; }
            catch { return "1.0"; }
        }
    }

    /// <summary>Pushes buffered logs and battery samples to the OTLP collector.
    /// Failures keep the data buffered for the next periodic flush. Sends are
    /// rate limited (MinFlushIntervalSeconds) and back off exponentially while
    /// the collector keeps rejecting, so error storms and a down collector can
    /// never turn this into a request flood.</summary>
    public void Flush()
    {
        if (!Running || Volatile.Read(ref _disposed) != 0) return;

        List<LogRecord> logs;
        List<BatterySample> battery;
        lock (_lock)
        {
            if (_running == 0 || _sending) return;
            var now = _clock(); // before _sending is set: a throw here cannot wedge the service
            if (_lastSendAt is { } last &&
                now - last < TimeSpan.FromSeconds(_minFlushSeconds * Math.Min(1 << Math.Min(_sendFailures, 4), MaxBackoffMultiplier)))
                return;
            if (_logRecords.Count == 0 && _batterySamples.Count == 0) return;
            logs = new List<LogRecord>(_logRecords);
            battery = new List<BatterySample>(_batterySamples);
            _sending = true;
            _lastSendAt = now;
        }

        var sentLogs = false;
        var sentBattery = false;
        try
        {
            var endpoint = _endpoint?.Invoke();
            if (!TryNormalizeEndpoint(endpoint, out var baseUri)) return; // no collector configured: keep buffering

            sentLogs = logs.Count == 0 || TrySend(baseUri, "v1/logs", BuildLogsPayload(logs));
            sentBattery = battery.Count == 0 || TrySend(baseUri, "v1/metrics", BuildMetricsPayload(battery));
        }
        catch
        {
            // Payload building must never crash the timer thread (an unhandled
            // exception there terminates the process); leave the data buffered.
        }
        finally
        {
            lock (_lock)
            {
                _sending = false;
                if (sentLogs && sentBattery) _sendFailures = 0;
                else _sendFailures = Math.Min(_sendFailures + 1, 64);
                if (sentLogs) _logRecords.RemoveAll(l => logs.Contains(l));
                if (sentBattery) _batterySamples.RemoveAll(b => battery.Contains(b));
            }
        }
    }

    private static bool TryNormalizeEndpoint(string? endpoint, out Uri baseUri)
    {
        baseUri = null!;
        if (!ProtelemetryInputValidator.ValidEndpoint(endpoint)) return false;
        if (!Uri.TryCreate(endpoint!.Trim().TrimEnd('/'), UriKind.Absolute, out var uri)) return false;
        if (uri.Scheme is not ("http" or "https")) return false;
        baseUri = uri;
        return true;
    }

    private bool TrySend(Uri baseUri, string path, object payload)
    {
        try
        {
            // Append explicitly: relative-Uri resolution would replace the last
            // path segment when the base endpoint has its own sub-path.
            using var content = new StringContent(JsonSerializer.Serialize(payload), Encoding.UTF8, "application/json");
            using var req = new HttpRequestMessage(HttpMethod.Post, baseUri.AbsoluteUri.TrimEnd('/') + "/" + path) { Content = content };
            // The fingerprint is user-controllable (settings.json); validate it
            // exactly like the token so no CR/LF can reach the header layer.
            var fp = _fingerprint?.Invoke();
            var ua = "MaterialVPN/" + AppVersion;
            if (!string.IsNullOrWhiteSpace(fp) && ProtelemetryInputValidator.ValidFingerprint(fp))
                ua += $" (Windows; fp={fp})";
            req.Headers.TryAddWithoutValidation("User-Agent", ua);
            var token = _token?.Invoke();
            if (!string.IsNullOrWhiteSpace(token) && ProtelemetryInputValidator.ValidToken(token))
                req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token.Trim());
            if (_sendOverride != null) return _sendOverride(req);
            using var resp = OtlpHttp.SendAsync(req).ConfigureAwait(false).GetAwaiter().GetResult();
            return resp.IsSuccessStatusCode;
        }
        catch { return false; }
    }

    private object BuildLogsPayload(List<LogRecord> logs) => new
    {
        resourceLogs = new[]
        {
            new
            {
                resource = new { attributes = ResourceAttributes() },
                scopeLogs = new[]
                {
                    new
                    {
                        scope = new { name = ScopeName },
                        logRecords = logs.Select(r => new
                        {
                            timeUnixNano = r.TimeUnixNano.ToString(CultureInfo.InvariantCulture),
                            observedTimeUnixNano = r.TimeUnixNano.ToString(CultureInfo.InvariantCulture),
                            severityNumber = 17, // ERROR
                            severityText = "ERROR",
                            body = new { stringValue = r.Body },
                            attributes = new[] { Attr("vpn.component", "sing-box"), Attr("vpn.failure.scope", "client") }
                        })
                    }
                }
            }
        }
    };

    private object BuildMetricsPayload(List<BatterySample> samples) => new
    {
        resourceMetrics = new[]
        {
            new
            {
                resource = new { attributes = ResourceAttributes() },
                scopeMetrics = new[]
                {
                    new
                    {
                        scope = new { name = ScopeName },
                        metrics = new object[]
                        {
                            new
                            {
                                name = "device.battery.level",
                                unit = "1",
                                gauge = new
                                {
                                    dataPoints = samples.Select(s => new
                                    {
                                        timeUnixNano = s.TimeUnixNano.ToString(CultureInfo.InvariantCulture),
                                        asInt = s.LevelPercent.ToString(CultureInfo.InvariantCulture),
                                        attributes = new[] { Attr("power.source", s.AcOnline ? "ac" : "battery") }
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
    };

    public void Dispose()
    {
        if (Interlocked.Exchange(ref _disposed, 1) != 0) return;
        Volatile.Write(ref _running, 0);
        try
        {
            _batteryTimer?.Dispose();
            _flushTimer?.Dispose();
        }
        catch { }
        _core.LogLine -= OnCoreLog;
        _core.StateChanged -= OnCoreState;
    }

    // Test hooks (visible to the test project via InternalsVisibleTo); the
    // CoreController events they wrap cannot be raised from outside the class.
    internal void TestCaptureLog(string line) => OnCoreLog(this, line);
    internal void TestErrorState() => OnCoreState(this, CoreState.Error);
    internal int TestPendingLogRecords { get { lock (_lock) return _logRecords.Count; } }
}
