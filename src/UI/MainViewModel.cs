using System;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Linq;
using System.Net.Http;
using System.Net.Sockets;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Input;
using System.Windows.Threading;
using VpnCore;
using VpnSubscriptions;

namespace VpnApp;

public sealed class RelayCommand : ICommand
{
    private readonly Action<object?> _execute;
    private readonly Func<object?, bool>? _canExecute;
    public RelayCommand(Action<object?> execute, Func<object?, bool>? canExecute = null)
    { _execute = execute; _canExecute = canExecute; }
    public event EventHandler? CanExecuteChanged
    {
        add { CommandManager.RequerySuggested += value; }
        remove { CommandManager.RequerySuggested -= value; }
    }
    public bool CanExecute(object? p) => _canExecute?.Invoke(p) ?? true;
    public void Execute(object? p) => _execute(p);
}

public sealed class MainViewModel : INotifyPropertyChanged
{
    public const string GlyphPower = "\uE7E8";   // power button
    public const string GlyphShield = "\uEA18";  // shield

    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(2) };

    private readonly SubscriptionService _subs = new();
    private readonly CoreController _core = new();
    private readonly AppSettings _settings = AppSettings.Load();
    private readonly DispatcherTimer _durationTimer;

    private CancellationTokenSource? _trafficCts;
    private DateTime _sessionStart;
    private ulong _lastDown;
    private ulong _lastUp;
    private bool _lastValid;

    private string _selectedGroup = "Subscriptions";
    private VlessProfile? _selected;
    private int _selectedPageIndex;

    private string _status = "";
    private string _headerLabel = "Virtual Shield";
    private string _statusDisplay = "Off";
    private string _orbIcon = GlyphPower;
    private string _currentNodeName = "No node selected";
    private string _latencyText = "--ms";
    private string _downText = "0.0";
    private string _upText = "0.0";
    private string _sessionText = "00:00:00";
    private string _totalDownText = "0 B";
    private string _totalUpText = "0 B";
    private string _nodeCountText = "0 nodes";
    private string _mtuText;
    private string _selectedStack;
    private bool _isConnected;
    private bool _isBusy;
    private bool _hasError;

    public event PropertyChangedEventHandler? PropertyChanged;

    public ObservableCollection<VlessProfile> Profiles { get; } = new();
    public ObservableCollection<string> Groups { get; } = new() { "Subscriptions", "Local" };

    public MainViewModel()
    {
        _mtuText = _settings.Mtu.ToString();
        _selectedStack = string.IsNullOrEmpty(_settings.Stack) ? "system" : _settings.Stack;

        _core.StateChanged += (_, s) => Application.Current?.Dispatcher?.Invoke(() => OnCoreState(s));
        _durationTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        _durationTimer.Tick += (_, _) => UpdateSessionText();

        LoadProfiles();

        ConnectCommand = new RelayCommand(async _ => await ToggleConnectAsync(),
            _ => _selected != null || _core.State is CoreState.Connected or CoreState.Connecting);
        AddCommand = new RelayCommand(_ => OnAdd());
        UpdateCommand = new RelayCommand(async _ => await UpdateAsync());
        PingCommand = new RelayCommand(_ => Ping());
        SaveSettingsCommand = new RelayCommand(_ => SaveSettings());
        SelectPageCommand = new RelayCommand(o =>
        {
            if (int.TryParse(o?.ToString(), out var i)) SelectedPageIndex = i;
        });
        ShowNodesCommand = new RelayCommand(_ => SelectedPageIndex = 1);
    }

    // ----- profile groups -----

    public string SelectedGroup
    {
        get => _selectedGroup;
        set { _selectedGroup = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(SelectedGroup))); LoadProfiles(); }
    }

    public VlessProfile? Selected
    {
        get => _selected;
        set
        {
            _selected = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Selected)));
            if (value != null)
            {
                CurrentNodeName = string.IsNullOrEmpty(value.Name) ? value.Host : value.Name;
                LatencyText = LatencyFromDescription(value.Description) ?? "--ms";
            }
            CommandManager.InvalidateRequerySuggested();
        }
    }

    // ----- navigation -----

    public int SelectedPageIndex
    {
        get => _selectedPageIndex;
        set { _selectedPageIndex = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(SelectedPageIndex))); }
    }

    // ----- shield page state -----

    public bool IsConnected
    {
        get => _isConnected;
        private set { _isConnected = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsConnected))); }
    }

    public bool IsBusy
    {
        get => _isBusy;
        private set { _isBusy = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsBusy))); }
    }

    public bool HasError
    {
        get => _hasError;
        private set { _hasError = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(HasError))); }
    }

    public string HeaderLabel
    {
        get => _headerLabel;
        private set { _headerLabel = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(HeaderLabel))); }
    }

    public string StatusDisplay
    {
        get => _statusDisplay;
        private set { _statusDisplay = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(StatusDisplay))); }
    }

    public string OrbIcon
    {
        get => _orbIcon;
        private set { _orbIcon = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(OrbIcon))); }
    }

    /// <summary>Small line under the pill for progress / error detail.</summary>
    public string Status
    {
        get => _status;
        set { _status = value ?? ""; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Status))); }
    }

    public string CurrentNodeName
    {
        get => _currentNodeName;
        private set { _currentNodeName = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(CurrentNodeName))); }
    }

    public string LatencyText
    {
        get => _latencyText;
        private set { _latencyText = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(LatencyText))); }
    }

    public string DownText
    {
        get => _downText;
        private set { _downText = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(DownText))); }
    }

    public string UpText
    {
        get => _upText;
        private set { _upText = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(UpText))); }
    }

    // ----- stats page -----

    public string SessionText
    {
        get => _sessionText;
        private set { _sessionText = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(SessionText))); }
    }

    public string TotalDownText
    {
        get => _totalDownText;
        private set { _totalDownText = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(TotalDownText))); }
    }

    public string TotalUpText
    {
        get => _totalUpText;
        private set { _totalUpText = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(TotalUpText))); }
    }

    public string NodeCountText
    {
        get => _nodeCountText;
        private set { _nodeCountText = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(NodeCountText))); }
    }

    // ----- settings page -----

    public string MtuText
    {
        get => _mtuText;
        set { _mtuText = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(MtuText))); }
    }

    public string SelectedStack
    {
        get => _selectedStack;
        set { _selectedStack = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(SelectedStack))); }
    }

    public string DataDirectoryPath => AppPaths.DataDirectory;

    // ----- commands -----

    public ICommand ConnectCommand { get; }
    public ICommand AddCommand { get; }
    public ICommand UpdateCommand { get; }
    public ICommand PingCommand { get; }
    public ICommand SaveSettingsCommand { get; }
    public ICommand SelectPageCommand { get; }
    public ICommand ShowNodesCommand { get; }

    // ----- implementation -----

    private void LoadProfiles()
    {
        Profiles.Clear();
        var list = _selectedGroup == "Local"
            ? _subs.Subscriptions.Where(s => s.IsLocal).SelectMany(s => s.Profiles)
            : _subs.Subscriptions.Where(s => !s.IsLocal).SelectMany(s => s.Profiles);
        foreach (var p in list) Profiles.Add(p);
        NodeCountText = _subs.Subscriptions.SelectMany(s => s.Profiles).Count() + " nodes";
        if (_selected != null && !Profiles.Contains(_selected))
            Selected = Profiles.FirstOrDefault();
        else if (_selected == null)
            Selected = Profiles.FirstOrDefault();
    }

    private async Task ToggleConnectAsync()
    {
        if (_core.State is CoreState.Connected or CoreState.Connecting)
        {
            Status = "Disconnecting...";
            await _core.StopAsync();
            Status = "";
            return;
        }
        if (_selected == null)
        {
            Status = "Select a node first";
            SelectedPageIndex = 1;
            return;
        }
        Status = "Connecting...";
        await _core.StartAsync(_selected, ParseMtu(), SelectedStack);
    }

    private void OnCoreState(CoreState s)
    {
        IsBusy = s == CoreState.Connecting;
        IsConnected = s == CoreState.Connected;
        HasError = s == CoreState.Error;
        switch (s)
        {
            case CoreState.Disconnected:
                HeaderLabel = "Virtual Shield";
                StatusDisplay = "Off";
                OrbIcon = GlyphPower;
                Status = "";
                StopMonitors();
                DownText = "0.0"; UpText = "0.0";
                LatencyText = LatencyFromDescription(_selected?.Description) ?? "--ms";
                break;
            case CoreState.Connecting:
                HeaderLabel = "Establishing Connection";
                StatusDisplay = "Connecting";
                OrbIcon = GlyphPower;
                break;
            case CoreState.Connected:
                HeaderLabel = "Connection Established";
                StatusDisplay = "Protected";
                OrbIcon = GlyphShield;
                Status = "";
                StartMonitors();
                break;
            case CoreState.Error:
                HeaderLabel = "Connection Failed";
                StatusDisplay = "Error";
                OrbIcon = GlyphPower;
                Status = _core.LastError ?? "Unknown error";
                StopMonitors();
                break;
        }
        CommandManager.InvalidateRequerySuggested();
    }

    private void StartMonitors()
    {
        _sessionStart = DateTime.UtcNow;
        UpdateSessionText();
        _lastValid = false;
        StopMonitors(); // ensure clean state
        _trafficCts = new CancellationTokenSource();
        var ct = _trafficCts.Token;
        _ = Task.Run(() => MonitorLoopAsync(ct), ct);
        _durationTimer.Start();
    }

    private void StopMonitors()
    {
        _trafficCts?.Cancel();
        _trafficCts = null;
        _durationTimer.Stop();
    }

    /// <summary>Polls the sing-box clash API once per second while connected:
    /// live speeds, session totals and node latency.</summary>
    private async Task MonitorLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                var json = await Http.GetStringAsync($"http://{SingBoxConfigBuilder.ClashApiEndpoint}/connections", ct);
                using var doc = JsonDocument.Parse(json);
                var down = doc.RootElement.TryGetProperty("downloadTotal", out var d) && d.TryGetUInt64(out var dv) ? dv : 0UL;
                var up = doc.RootElement.TryGetProperty("uploadTotal", out var u) && u.TryGetUInt64(out var uv) ? uv : 0UL;
                Application.Current?.Dispatcher?.Invoke(() => ApplyTraffic(down, up));
            }
            catch (Exception) { /* controller not ready yet — retry next tick */ }

            // latency probe of the selected node
            var sel = _selected;
            if (sel != null)
            {
                var ms = await ProbeLatencyAsync(sel);
                if (!ct.IsCancellationRequested && ms != null)
                    Application.Current?.Dispatcher?.Invoke(() => LatencyText = ms + "ms");
            }

            try { await Task.Delay(1000, ct); }
            catch (TaskCanceledException) { break; }
        }
    }

    private void ApplyTraffic(ulong down, ulong up)
    {
        if (_lastValid)
        {
            DownText = ((down - _lastDown) * 8 / 1_000_000.0).ToString("F1");
            UpText = ((up - _lastUp) * 8 / 1_000_000.0).ToString("F1");
        }
        _lastValid = true;
        _lastDown = down;
        _lastUp = up;
        TotalDownText = FormatBytes(down);
        TotalUpText = FormatBytes(up);
    }

    private void UpdateSessionText()
    {
        var t = DateTime.UtcNow - _sessionStart;
        SessionText = $"{(int)t.TotalHours:00}:{t.Minutes:00}:{t.Seconds:00}";
    }

    private void OnAdd()
    {
        try
        {
            VpnCore.AppPaths.Log("OnAdd clicked");
            var dlg = new AddDialogWindow();
            dlg.Owner = System.Windows.Application.Current.MainWindow;
            var result = dlg.ShowDialog();
            VpnCore.AppPaths.Log("Add dialog result: " + result);
            if (result == true)
            {
                var text = dlg.Input?.Trim() ?? "";
                if (string.IsNullOrEmpty(text)) return;
                if (text.StartsWith("vless://", StringComparison.OrdinalIgnoreCase))
                {
                    _subs.AddLocalLink(text);
                    SelectedGroup = "Local";
                }
                else if (text.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || text.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
                {
                    _subs.AddSubscription("Sub " + (_subs.Subscriptions.Count + 1), text);
                }
                else return;
                LoadProfiles();
                Status = "";
            }
        }
        catch (Exception ex)
        {
            VpnCore.AppPaths.Log("OnAdd error: " + ex);
            Status = "Error: " + ex.Message;
        }
    }

    private async Task UpdateAsync()
    {
        Status = "Updating subscriptions...";
        await _subs.RefreshAllAsync();
        LoadProfiles();
        Status = "Subscriptions updated";
    }

    private void Ping()
    {
        Status = "Pinging nodes...";
        Task.Run(async () =>
        {
            foreach (var p in Profiles)
            {
                try
                {
                    var t = System.Diagnostics.Stopwatch.StartNew();
                    using var c = new TcpClient();
                    var conn = c.ConnectAsync(p.Host, p.Port);
                    if (await Task.WhenAny(conn, Task.Delay(2000)) == conn && c.Connected)
                        p.Description = "ping " + t.ElapsedMilliseconds + " ms";
                    else p.Description = "timeout";
                }
                catch { p.Description = "timeout"; }
            }
            System.Windows.Application.Current?.Dispatcher?.Invoke(() =>
            {
                LoadProfiles();
                if (_selected != null)
                    LatencyText = LatencyFromDescription(_selected.Description) ?? "--ms";
                Status = "";
            });
        });
    }

    private void SaveSettings()
    {
        _settings.Mtu = ParseMtu();
        _settings.Stack = SelectedStack is "system" or "gvisor" or "mixed" ? SelectedStack : "system";
        _settings.Save();
        Status = "Settings saved";
    }

    private int ParseMtu()
    {
        if (int.TryParse(MtuText, out var mtu) && mtu is >= 128 and <= 10000) return mtu;
        return 1400;
    }

    private static string? LatencyFromDescription(string? description)
    {
        if (string.IsNullOrEmpty(description) || !description.StartsWith("ping ")) return null;
        var end = description.IndexOf(" ms", StringComparison.Ordinal);
        if (end > 5 && long.TryParse(description.AsSpan(5, end - 5), out _))
            return description[5..end] + "ms";
        return null;
    }

    private static async Task<long?> ProbeLatencyAsync(VlessProfile p)
    {
        try
        {
            var t = System.Diagnostics.Stopwatch.StartNew();
            using var c = new TcpClient();
            var conn = c.ConnectAsync(p.Host, p.Port);
            if (await Task.WhenAny(conn, Task.Delay(2000)) == conn && c.Connected)
                return t.ElapsedMilliseconds;
            return null;
        }
        catch { return null; }
    }

    private static string FormatBytes(ulong bytes)
    {
        double v = bytes;
        string unit = "B";
        if (v >= 1024) { v /= 1024; unit = "KB"; }
        if (v >= 1024) { v /= 1024; unit = "MB"; }
        if (v >= 1024) { v /= 1024; unit = "GB"; }
        if (v >= 1024) { v /= 1024; unit = "TB"; }
        return v.ToString(unit == "B" ? "F0" : "F1") + " " + unit;
    }
}
