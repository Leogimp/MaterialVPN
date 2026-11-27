using System;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;

namespace VpnCore;

public enum CoreState { Disconnected, Connecting, Connected, Error }

public sealed class CoreController : IDisposable
{
    private Process? _proc;
    private readonly string _configPath;
    private CancellationTokenSource? _cts;
    private Task? _watchTask;
    private readonly List<string> _recentLogs = new();
    private readonly object _logLock = new();

    public CoreState State { get; private set; } = CoreState.Disconnected;
    public string? LastError { get; private set; }
    public event EventHandler<CoreState>? StateChanged;
    public event EventHandler<string>? LogLine;

    public CoreController()
    {
        Directory.CreateDirectory(AppPaths.DataDirectory);
        _configPath = Path.Combine(AppPaths.DataDirectory, "config.json");
    }

    public string ConfigPath => _configPath;

    public void KillOrphaned()
    {
        foreach (var p in Process.GetProcessesByName("sing-box"))
        {
            try { p.Kill(entireProcessTree: true); p.WaitForExit(3000); } catch { }
        }
    }

    public async Task StartAsync(VlessProfile profile, int mtu = 1400, string stack = "system")
    {
        if (State == CoreState.Connecting || State == CoreState.Connected) return;
        SetState(CoreState.Connecting);
        LastError = null;
        KillOrphaned();

        var cfg = SingBoxConfigBuilder.Build(profile, mtu, stack);
        File.WriteAllText(_configPath, cfg);
        SingBoxConfigBuilder.WriteDebug(profile);

        var psi = new ProcessStartInfo
        {
            FileName = FindSingBox(),
            Arguments = $"run -c \"{_configPath}\"",
            UseShellExecute = false,
            CreateNoWindow = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            WorkingDirectory = AppPaths.DataDirectory
        };

        _proc = new Process { StartInfo = psi, EnableRaisingEvents = true };
        _proc.OutputDataReceived += (_, e) => HandleLog(e.Data);
        _proc.ErrorDataReceived += (_, e) => HandleLog(e.Data);

        try
        {
            if (!_proc.Start())
            {
                SetState(CoreState.Error); LastError = "Failed to start sing-box"; return;
            }
            _proc.BeginOutputReadLine();
            _proc.BeginErrorReadLine();
        }
        catch (Exception ex)
        {
            SetState(CoreState.Error); LastError = ex.Message; return;
        }

        _cts = new CancellationTokenSource();
        _watchTask = Task.Run(() => WatchAsync(_cts.Token));

        // Connected detection: wait for TUN adapter or reachability
        await Task.Delay(1500);
        if (_proc.HasExited)
        {
            SetState(CoreState.Error); LastError = GetRecentLogs(); return;
        }
        SetState(CoreState.Connected);
    }

    private async Task WatchAsync(CancellationToken ct)
    {
        try
        {
            if (_proc == null) return;
            await _proc.WaitForExitAsync(ct);
        }
        catch (OperationCanceledException) { }
        if (ct.IsCancellationRequested) return;
        if (_proc != null && _proc.HasExited)
        {
            LastError = GetRecentLogs();
            SetState(CoreState.Error);
        }
    }

    public async Task StopAsync()
    {
        _cts?.Cancel();
        if (_proc != null && !_proc.HasExited)
        {
            try
            {
                _proc.Kill(entireProcessTree: true);
                await Task.Run(() => _proc.WaitForExit(5000));
            }
            catch { }
        }
        _proc = null;
        SetState(CoreState.Disconnected);
    }

    private void HandleLog(string? line)
    {
        if (string.IsNullOrEmpty(line)) return;
        lock (_logLock)
        {
            _recentLogs.Add(line);
            if (_recentLogs.Count > 50) _recentLogs.RemoveAt(0);
        }
        LogLine?.Invoke(this, line);
    }

    private string GetRecentLogs()
    {
        lock (_logLock) return string.Join(Environment.NewLine, _recentLogs.TakeLast(20));
    }

    private void SetState(CoreState s)
    {
        State = s;
        StateChanged?.Invoke(this, s);
    }

    private static string FindSingBox()
    {
        var local = Path.Combine(AppContext.BaseDirectory, "sing-box.exe");
        if (File.Exists(local)) return local;
        var assets = Path.Combine(AppContext.BaseDirectory, "..", "..", "..", "..", "assets", "sing-box.exe");
        if (File.Exists(assets)) return assets;
        return "sing-box.exe";
    }

    public void Dispose()
    {
        StopAsync().GetAwaiter().GetResult();
    }
}
