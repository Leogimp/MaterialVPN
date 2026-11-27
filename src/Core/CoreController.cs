using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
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
    private readonly SemaphoreSlim _gate = new(1, 1);
    private int _startGeneration;
    private int _disposed;

    /// <summary>Per-app-run secret required by the local Clash API. Generated once to prevent unauthenticated local queries.</summary>
    public string ClashApiSecret { get; } = Convert.ToHexString(RandomNumberGenerator.GetBytes(32)).ToLowerInvariant();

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

    private static string PidFilePath => Path.Combine(AppPaths.DataDirectory, "sing-box.pid");

    public void KillOrphaned()
    {
        KillOwnedOrphanFromPidFile();
    }

    private void CleanupStaleManagedProcess()
    {
        var proc = _proc;
        var cts = _cts;
        if (proc == null && cts == null) return;

        int? pid = null;
        try { pid = proc?.Id; } catch { }

        try { cts?.Cancel(); } catch { }
        KillProcess(proc);

        _proc = null;
        _cts = null;
        _watchTask = null;

        try { cts?.Dispose(); } catch { }
        try { proc?.Dispose(); } catch { }

        if (pid.HasValue) TryDeletePidFile(pid.Value);
    }

    private void KillOwnedOrphanFromPidFile()
    {
        try
        {
            if (!File.Exists(PidFilePath)) return;
            var text = File.ReadAllText(PidFilePath).Trim();
            if (!int.TryParse(text, out var pid) || pid <= 0)
            {
                TryDeletePidFile();
                return;
            }

            try
            {
                var current = _proc;
                if (current != null && !current.HasExited && current.Id == pid)
                    return; // managed process is alive; StopAsync/normal lifecycle owns it
            }
            catch { }

            if (TryKillOwnedPid(pid))
                TryDeletePidFile();
        }
        catch
        {
            // Best-effort orphan cleanup; never throw into startup/stop paths.
        }
    }

    private static bool TryKillOwnedPid(int pid)
    {
        try
        {
            using var proc = Process.GetProcessById(pid);
            if (proc.HasExited) return true;
            if (!string.Equals(proc.ProcessName, "sing-box", StringComparison.OrdinalIgnoreCase)) return true;
            proc.Kill(entireProcessTree: true);
            proc.WaitForExit(3000);
            return proc.HasExited;
        }
        catch (ArgumentException)
        {
            return true; // process no longer exists
        }
        catch (InvalidOperationException)
        {
            return true; // process exited
        }
        catch
        {
            // Process may be inaccessible; keep PID file so we can retry on next startup.
            return false;
        }
    }

    private static void WritePidFile(int pid)
    {
        try
        {
            Directory.CreateDirectory(AppPaths.DataDirectory);
            File.WriteAllText(PidFilePath, pid.ToString());
        }
        catch { }
    }

    private static void TryDeletePidFile(int? expectedPid = null)
    {
        try
        {
            if (!File.Exists(PidFilePath)) return;
            if (expectedPid.HasValue)
            {
                var text = File.ReadAllText(PidFilePath).Trim();
                if (!int.TryParse(text, out var pid) || pid != expectedPid.Value) return;
            }
            File.Delete(PidFilePath);
        }
        catch { }
    }

    public async Task StartAsync(VlessProfile profile, int mtu = 1400, string stack = "system")
    {
        if (Volatile.Read(ref _disposed) != 0) return;
        try
        {
            await _gate.WaitAsync().ConfigureAwait(false);
        }
        catch (ObjectDisposedException)
        {
            return;
        }

        int generation;
        Process proc;
        CancellationTokenSource cts;
        try
        {
            if (Volatile.Read(ref _disposed) != 0) return;
            if (State == CoreState.Connecting || State == CoreState.Connected) return;
            SetState(CoreState.Connecting);
            LastError = null;
            ClearLogs();
            CleanupStaleManagedProcess();
            KillOrphaned();

            var cfg = SingBoxConfigBuilder.Build(profile, mtu, stack, ClashApiSecret);
            File.WriteAllText(_configPath, cfg);
            SingBoxConfigBuilder.WriteDebug(profile, mtu, stack, clashApiSecret: ClashApiSecret);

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

            proc = new Process { StartInfo = psi, EnableRaisingEvents = true };
            proc.OutputDataReceived += (_, e) => HandleLog(e.Data);
            proc.ErrorDataReceived += (_, e) => HandleLog(e.Data);

            try
            {
                if (!proc.Start())
                {
                    LastError = "Failed to start sing-box";
                    AppPaths.Log("sing-box start returned false");
                    SetState(CoreState.Error);
                    try { proc.Dispose(); } catch { }
                    return;
                }
                WritePidFile(proc.Id);
                proc.BeginOutputReadLine();
                proc.BeginErrorReadLine();
                AppPaths.Log($"sing-box launched (PID {proc.Id})");
            }
            catch (Exception ex)
            {
                LastError = "start failed: " + ex.Message;
                AppPaths.Log("sing-box start failed: " + ex);
                KillProcess(proc);
                SetState(CoreState.Error);
                try { proc.Dispose(); } catch { }
                return;
            }

            cts = new CancellationTokenSource();
            _proc = proc;
            _cts = cts;
            generation = ++_startGeneration;
            _watchTask = Task.Run(() => WatchAsync(proc, cts, generation));
        }
        finally
        {
            _gate.Release();
        }

        try
        {
            await WaitForReadyAsync(proc, cts, generation).ConfigureAwait(false);
        }
        catch (Exception ex)
        {
            var tail = GetRecentLogs();
            var err = "startup failed: " + ex.Message + (string.IsNullOrWhiteSpace(tail) ? "" : Environment.NewLine + tail);
            await FinalizeStartupFailureAsync(proc, cts, generation, err).ConfigureAwait(false);
        }
    }

    private async Task WaitForReadyAsync(Process proc, CancellationTokenSource cts, int generation)
    {
        try
        {
            await Task.Delay(800, cts.Token).ConfigureAwait(false);
        }
        catch (OperationCanceledException)
        {
            await FinalizeStartupFailureAsync(proc, cts, generation, "startup cancelled", cancelled: true).ConfigureAwait(false);
            return;
        }

        if (proc.HasExited)
        {
            await FinalizeStartupFailureAsync(proc, cts, generation, GetRecentLogs()).ConfigureAwait(false);
            return;
        }

        for (var i = 0; i < 20; i++)
        {
            if (cts.IsCancellationRequested)
            {
                await FinalizeStartupFailureAsync(proc, cts, generation, "startup cancelled", cancelled: true).ConfigureAwait(false);
                return;
            }
            if (proc.HasExited)
            {
                await FinalizeStartupFailureAsync(proc, cts, generation, GetRecentLogs()).ConfigureAwait(false);
                return;
            }
            if (await ProbeClashApiAsync(ClashApiSecret).ConfigureAwait(false))
            {
                await FinalizeStartupSuccessAsync(proc, cts, generation).ConfigureAwait(false);
                return;
            }
            try
            {
                await Task.Delay(500, cts.Token).ConfigureAwait(false);
            }
            catch (OperationCanceledException)
            {
                await FinalizeStartupFailureAsync(proc, cts, generation, "startup cancelled", cancelled: true).ConfigureAwait(false);
                return;
            }
        }

        var tail = GetRecentLogs();
        var err = "core did not become ready" + (string.IsNullOrWhiteSpace(tail) ? "" : Environment.NewLine + tail);
        await FinalizeStartupFailureAsync(proc, cts, generation, err).ConfigureAwait(false);
    }

    private async Task FinalizeStartupSuccessAsync(Process proc, CancellationTokenSource cts, int generation)
    {
        try { await _gate.WaitAsync().ConfigureAwait(false); }
        catch (ObjectDisposedException) { return; }
        try
        {
            if (generation != _startGeneration || !ReferenceEquals(_proc, proc) || !ReferenceEquals(_cts, cts))
                return;
            if (State != CoreState.Connecting) return;
            AppPaths.Log("clash api ready -> Connected");
            SetState(CoreState.Connected);
        }
        finally
        {
            try { _gate.Release(); } catch (ObjectDisposedException) { }
        }
    }

    private async Task FinalizeStartupFailureAsync(Process proc, CancellationTokenSource cts, int generation, string error, bool cancelled = false)
    {
        try { await _gate.WaitAsync().ConfigureAwait(false); }
        catch (ObjectDisposedException) { return; }
        try
        {
            if (generation != _startGeneration || !ReferenceEquals(_proc, proc) || !ReferenceEquals(_cts, cts))
                return;
            if (State != CoreState.Connecting) return;

            LastError = error;
            AppPaths.Log("startup failed: " + error);
            try { cts.Cancel(); } catch { }
            KillProcess(proc);
            CleanupCurrentProcessRefs(proc, cts);
            SetState(CoreState.Error);
        }
        finally
        {
            try { _gate.Release(); } catch (ObjectDisposedException) { }
        }

        // Best-effort wait for watcher to observe cancellation/exit; do not hold gate.
        try
        {
            var watch = _watchTask;
            if (watch != null) await watch.WaitAsync(TimeSpan.FromSeconds(2)).ConfigureAwait(false);
        }
        catch { }

        if (cancelled)
        {
            // Caller asked to stop/cancel startup; StopAsync may set Disconnected.
        }
    }

    private static async Task<bool> ProbeClashApiAsync(string secret)
    {
        try
        {
            using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(1));
            using var http = new HttpClient();
            using var req = new HttpRequestMessage(HttpMethod.Get, $"http://{SingBoxConfigBuilder.ClashApiEndpoint}/version");
            if (!string.IsNullOrEmpty(secret))
                req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", secret);
            using var resp = await http.SendAsync(req, cts.Token).ConfigureAwait(false);
            return resp.IsSuccessStatusCode;
        }
        catch { return false; }
    }

    private async Task WatchAsync(Process proc, CancellationTokenSource cts, int generation)
    {
        try
        {
            await proc.WaitForExitAsync(cts.Token).ConfigureAwait(false);
        }
        catch (OperationCanceledException) { }
        catch { }

        if (cts.IsCancellationRequested) return;

        try { await _gate.WaitAsync().ConfigureAwait(false); }
        catch (ObjectDisposedException) { return; }
        try
        {
            if (generation != _startGeneration || !ReferenceEquals(_proc, proc) || !ReferenceEquals(_cts, cts))
                return;
            if (State != CoreState.Connecting && State != CoreState.Connected)
                return;
            if (!proc.HasExited) return;

            LastError = GetRecentLogs();
            AppPaths.Log("sing-box exited unexpectedly; tail: " + LastError);
            CleanupCurrentProcessRefs(proc, cts);
            SetState(CoreState.Error);
        }
        finally
        {
            try { _gate.Release(); } catch (ObjectDisposedException) { }
        }
    }

    public Task StopAsync()
    {
        if (Volatile.Read(ref _disposed) != 0) return Task.CompletedTask;
        return StopCoreAsync();
    }

    private async Task StopCoreAsync()
    {
        Task? watchToWait = null;
        CancellationTokenSource? ctsToDispose = null;
        Process? procToDispose = null;
        int? stoppedPid = null;

        try
        {
            await _gate.WaitAsync().ConfigureAwait(false);
        }
        catch (ObjectDisposedException)
        {
            return;
        }

        try
        {
            ctsToDispose = _cts;
            procToDispose = _proc;
            watchToWait = _watchTask;
            try { stoppedPid = _proc?.Id; } catch { }

            try { _cts?.Cancel(); } catch { }
            KillProcess(_proc);

            _proc = null;
            _cts = null;
            _watchTask = null;
            _startGeneration++; // invalidate any in-flight startup/watcher for old generation
            if (State != CoreState.Disconnected) SetState(CoreState.Disconnected);
        }
        finally
        {
            try { _gate.Release(); } catch (ObjectDisposedException) { }
        }

        if (watchToWait != null)
        {
            try { await watchToWait.WaitAsync(TimeSpan.FromSeconds(5)).ConfigureAwait(false); } catch { }
        }

        if (stoppedPid.HasValue) TryDeletePidFile(stoppedPid.Value);
        else TryDeletePidFile();

        try { ctsToDispose?.Dispose(); } catch { }
        try { procToDispose?.Dispose(); } catch { }
    }

    private void CleanupCurrentProcessRefs(Process proc, CancellationTokenSource cts)
    {
        int? pid = null;
        try { pid = proc.Id; } catch { }

        if (ReferenceEquals(_proc, proc)) _proc = null;
        if (ReferenceEquals(_cts, cts)) _cts = null;
        _watchTask = null;
        try { cts.Dispose(); } catch { }
        try { proc.Dispose(); } catch { }

        if (pid.HasValue) TryDeletePidFile(pid.Value);
    }

    private static void KillProcess(Process? proc)
    {
        if (proc == null) return;
        try
        {
            if (!proc.HasExited)
            {
                proc.Kill(entireProcessTree: true);
                proc.WaitForExit(5000);
            }
        }
        catch { }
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

    private void ClearLogs()
    {
        lock (_logLock) _recentLogs.Clear();
    }

    private string GetRecentLogs()
    {
        lock (_logLock) return string.Join(Environment.NewLine, _recentLogs.TakeLast(20));
    }

    private void SetState(CoreState s)
    {
        State = s;
        try { StateChanged?.Invoke(this, s); } catch { }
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
        if (Interlocked.Exchange(ref _disposed, 1) != 0) return;
        try { StopCoreAsync().GetAwaiter().GetResult(); } catch { }
        try { _gate.Dispose(); } catch { }
    }
}
