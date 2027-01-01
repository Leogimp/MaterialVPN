using System;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Globalization;
using System.Linq;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Net.Sockets;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Input;
using System.Windows.Threading;
using VpnCore;
using VpnSubscriptions;

namespace MaterialVpn;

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

public sealed class NodeTab : INotifyPropertyChanged
{
    private bool _isSelected;
    public string Name { get; }
    public Subscription? Subscription { get; }
    public bool IsManual => Subscription == null;
    public bool IsSelected
    {
        get => _isSelected;
        set
        {
            if (_isSelected == value) return;
            _isSelected = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsSelected)));
        }
    }

    public event PropertyChangedEventHandler? PropertyChanged;

    public NodeTab(string name, Subscription? subscription)
    {
        Name = name;
        Subscription = subscription;
    }
}

public sealed class MainViewModel : INotifyPropertyChanged
{
    public const string GlyphPower = "\uE7E8";   // power button

    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(2) };

    private readonly SubscriptionService _subs = new();
    private readonly CoreController _core = new();
    private readonly AppSettings _settings = AppSettings.Load();
    private readonly TelemetryService _telemetry;
    private readonly DispatcherTimer _durationTimer;

    private CancellationTokenSource? _trafficCts;
    private DateTime _sessionStart;
    private ulong _lastDown;
    private ulong _lastUp;
    private bool _lastValid;
    private int _shutdown;
    private bool _uiSuspended;

    private NodeTab? _selectedTab;
    private VlessProfile? _selected;
    private int _selectedPageIndex;

    private string _status = "";
    private string _headerLabel = "Material VPN";
    private string _statusDisplay = "Off";
    private string _orbIcon = GlyphPower;
    private string _currentNodeName = "No config selected";
    private string _latencyText = "--ms";
    private string _downText = "0.0";
    private string _upText = "0.0";
    private string _sessionText = "00:00:00";
    private string _totalDownText = "0 B";
    private string _totalUpText = "0 B";
    private string _nodeCountText = "0 configs";
    private string _mtuText;
    private string _selectedStack;
    private bool _isConnected;
    private bool _isBusy;
    private bool _hasError;
    private bool _isAddOpen;
    private string _addInput = "";
    private string _addMessage = "";
    private bool _addMessageIsError;
    private string _ctaText = "Choose a plan";

    private bool _isConfigWarningOpen;
    private string _configWarningMessage = "";
    private VlessProfile? _pendingConnectProfile;
    private CancellationTokenSource? _probeCts;
    private bool _suppressNextProbe;
    private int _updateInFlight;

    private bool _isTelemetryPromptOpen;
    private bool _isCheckingUpdates;
    private bool _isUpdateAvailable;
    private string _updateStatusText = "";
    private bool _startupUpdateCheckDone;

    /// <summary>Working connections before the one-time "help us improve"
    /// data-collection prompt is queued for the next time the window is shown.</summary>
    private const int TelemetryPromptAfterConnections = 4;

    public event PropertyChangedEventHandler? PropertyChanged;

    public ObservableCollection<VlessProfile> Profiles { get; } = new();
    public ObservableCollection<NodeTab> Tabs { get; } = new();

    public bool HasAnyConfigs => _subs.Subscriptions.Any(s => s.Profiles.Count > 0);
    public bool HasTabs => Tabs.Count > 0;

    public MainViewModel()
    {
        _mtuText = _settings.Mtu.ToString();
        _selectedStack = string.IsNullOrEmpty(_settings.Stack) ? "system" : _settings.Stack;
        _telemetry = new TelemetryService(_settings, _core);

        _core.StateChanged += (_, s) => Application.Current?.Dispatcher?.Invoke(() => OnCoreState(s));
        _durationTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        _durationTimer.Tick += (_, _) => UpdateSessionText();

        LoadProfiles();
        foreach (var tier in PlanTier.CreateCatalog(this)) Tiers.Add(tier);
        LoadPlanState();

        ConnectCommand = new RelayCommand(async _ => await ToggleConnectAsync(),
            _ => _selected != null || _core.State is CoreState.Connected or CoreState.Connecting);
        AddCommand = new RelayCommand(_ => OnAdd());
        ConfirmAddCommand = new RelayCommand(_ => ConfirmAdd(), _ => !string.IsNullOrWhiteSpace(AddInput));
        CloseAddCommand = new RelayCommand(_ => CloseAdd());
        UpdateCommand = new RelayCommand(async _ => await UpdateAsync(),
            _ => Volatile.Read(ref _updateInFlight) == 0);
        PingCommand = new RelayCommand(_ => Ping());
        SaveSettingsCommand = new RelayCommand(_ => SaveSettings());
        CheckForUpdatesCommand = new RelayCommand(async _ => await CheckForUpdatesAsync(manual: true),
            _ => !_isCheckingUpdates);
        OpenReleasesCommand = new RelayCommand(_ => UpdateService.OpenReleasesPage());
        PurchaseCommand = new RelayCommand(_ => OpenPurchase(),
            _ => SelectedTier != null && !(IsSubscribed && SelectedTier.Id == _settings.ActivePlanId));
        ConfirmPurchaseCommand = new RelayCommand(async _ => await ConfirmPurchaseAsync(), _ => !_purchaseBusy);
        CancelPurchaseCommand = new RelayCommand(_ => ClosePurchase(), _ => !_purchaseBusy);
        DeleteNodeCommand = new RelayCommand(o => OnDeleteNode(o as VlessProfile));
        ConnectNodeCommand = new RelayCommand(o =>
        {
            if (o is VlessProfile p) Selected = p;
            ConnectCommand.Execute(null);
        });
        SelectPageCommand = new RelayCommand(o =>
        {
            if (int.TryParse(o?.ToString(), out var i)) SelectedPageIndex = i;
        });
        ShowNodesCommand = new RelayCommand(_ => SelectedPageIndex = 1);
        ManageConfigsFromWarningCommand = new RelayCommand(_ =>
        {
            // "Manage configs" should open config tab. If a broken connection was detected
            // after connect we already disconnected; just close the warning and navigate.
            CloseConfigWarning();
            SelectedPageIndex = 1;
        });
        ConnectFromWarningCommand = new RelayCommand(async _ => await ConnectFromWarningAsync());
        AcceptTelemetryCommand = new RelayCommand(_ => AcceptTelemetry());
        DeclineTelemetryCommand = new RelayCommand(_ => DeclineTelemetry());
    }

    // ----- profile groups -----

    public NodeTab? SelectedTab
    {
        get => _selectedTab;
        set
        {
            if (ReferenceEquals(_selectedTab, value)) return;
            if (_selectedTab != null) _selectedTab.IsSelected = false;
            _selectedTab = value;
            if (_selectedTab != null) _selectedTab.IsSelected = true;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(SelectedTab)));
            LoadProfilesForSelectedTab();
        }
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

    // ----- home page state -----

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

    // ----- plans (subscription) page -----

    private bool _isYearly;
    private bool _isSubscribed;
    private string _activePlanName = "No active plan";
    private string _activePlanDetail = "Pick a tier below to unlock the network";
    private bool _isPurchaseOpen;
    private string _purchaseMessage = "";
    private PlanTier? _selectedTier;
    private bool _purchaseBusy;

    /// <summary>The three tiers, low to high: Native, Adaptive, Expressive.</summary>
    public ObservableCollection<PlanTier> Tiers { get; } = new();

    /// <summary>Yearly billing: two months free, shown everywhere prices are.</summary>
    public bool IsYearly
    {
        get => _isYearly;
        set
        {
            if (_isYearly == value) return;
            _isYearly = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsYearly)));
            foreach (var tier in Tiers) tier.NotifyPricingChanged();
            UpdateCta();
            CommandManager.InvalidateRequerySuggested();
        }
    }

    public PlanTier? SelectedTier
    {
        get => _selectedTier;
        set
        {
            if (ReferenceEquals(_selectedTier, value)) return;
            _selectedTier = value;
            foreach (var t in Tiers) t.IsSelected = ReferenceEquals(t, value);
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(SelectedTier)));
            UpdateCta();
            CommandManager.InvalidateRequerySuggested();
        }
    }

    public bool IsSubscribed
    {
        get => _isSubscribed;
        private set { _isSubscribed = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsSubscribed))); }
    }

    public string ActivePlanName
    {
        get => _activePlanName;
        private set { _activePlanName = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(ActivePlanName))); }
    }

    public string ActivePlanDetail
    {
        get => _activePlanDetail;
        private set { _activePlanDetail = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(ActivePlanDetail))); }
    }

    public bool IsPurchaseOpen
    {
        get => _isPurchaseOpen;
        private set { _isPurchaseOpen = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsPurchaseOpen))); }
    }

    public string PurchaseMessage
    {
        get => _purchaseMessage;
        private set { _purchaseMessage = value ?? ""; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(PurchaseMessage))); }
    }

    public string CtaText
    {
        get => _ctaText;
        private set { _ctaText = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(CtaText))); }
    }

    private void UpdateCta()
    {
        if (SelectedTier == null) { CtaText = "Choose a plan"; return; }
        if (IsSubscribed && SelectedTier.Id == _settings.ActivePlanId)
        {
            CtaText = "Current plan";
            return;
        }
        CtaText = $"Subscribe to {SelectedTier.Name} · {SelectedTier.PriceDisplay} {SelectedTier.PriceUnit}";
    }

    /// <summary>Restores the saved plan and preselects a tier (the active one,
    /// or the featured "Best value" tier for a fresh install).</summary>
    private void LoadPlanState()
    {
        foreach (var tier in Tiers) tier.NotifyPricingChanged();
        var active = Tiers.FirstOrDefault(t => t.Id == _settings.ActivePlanId);
        IsYearly = string.Equals(_settings.ActivePlanCycle, "yearly", StringComparison.OrdinalIgnoreCase);
        RefreshActivePlan();
        SelectedTier = active ?? Tiers.FirstOrDefault(t => t.IsFeatured) ?? Tiers.FirstOrDefault();
    }

    private void RefreshActivePlan()
    {
        var active = Tiers.FirstOrDefault(t => t.Id == _settings.ActivePlanId);
        if (active == null || string.IsNullOrEmpty(_settings.ActivePlanCycle))
        {
            IsSubscribed = false;
            ActivePlanName = "No active plan";
            ActivePlanDetail = "Pick a tier below to unlock the network";
            return;
        }

        IsSubscribed = true;
        ActivePlanName = active.Name;
        bool yearly = string.Equals(_settings.ActivePlanCycle, "yearly", StringComparison.OrdinalIgnoreCase);
        string renews = "-";
        if (DateTime.TryParse(_settings.ActivePlanSince, CultureInfo.InvariantCulture,
                DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out var since))
        {
            var next = yearly ? since.AddYears(1) : since.AddMonths(1);
            renews = next.ToLocalTime().ToString("MMM d, yyyy", CultureInfo.InvariantCulture);
        }
        ActivePlanDetail = $"{(yearly ? "Yearly" : "Monthly")} billing · renews {renews}";
    }

    private void OpenPurchase()
    {
        if (SelectedTier == null) return;
        if (IsSubscribed && SelectedTier.Id == _settings.ActivePlanId) return;
        VpnCore.AppPaths.Log("OpenPurchase: tier=" + SelectedTier.Id + " yearly=" + IsYearly);
        var tier = SelectedTier;
        PurchaseMessage =
            $"{tier.Name} · {(IsYearly ? "yearly" : "monthly")} plan\n" +
            $"{tier.PriceDisplay} {tier.PriceUnit} — billed {(IsYearly ? "every year" : "every month")}.\n\n" +
            "Demo checkout. No card is charged and the plan activates immediately.";
        IsPurchaseOpen = true;
    }

    private void ClosePurchase() => IsPurchaseOpen = false;

    private async Task ConfirmPurchaseAsync()
    {
        var tier = SelectedTier;
        if (tier == null || _purchaseBusy) return;
        _purchaseBusy = true;
        CommandManager.InvalidateRequerySuggested();
        try
        {
            // simulated payment round-trip: the UI shows the confirm dialog
            // button in its disabled state until this resolves
            await Task.Delay(1400);
            _settings.ActivePlanId = tier.Id;
            _settings.ActivePlanCycle = IsYearly ? "yearly" : "monthly";
            _settings.ActivePlanSince = DateTime.UtcNow.ToString("o", CultureInfo.InvariantCulture);
            _settings.Save();
            RefreshActivePlan();
            UpdateCta();
            IsPurchaseOpen = false;
            Status = $"Payment successful — {tier.Name} is now active";
        }
        catch (Exception ex)
        {
            VpnCore.AppPaths.Log("ConfirmPurchase error: " + ex);
            PurchaseMessage = "Payment failed: " + ex.Message;
        }
        finally
        {
            _purchaseBusy = false;
            CommandManager.InvalidateRequerySuggested();
        }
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

    /// <summary>Opt-in beta feedback toggle (Protelemetry). Saves immediately
    /// and starts/stops all telemetry collection; off by default.</summary>
    public bool TelemetryEnabled
    {
        get => _settings.TelemetryEnabled;
        set
        {
            if (_settings.TelemetryEnabled == value) return;
            _settings.TelemetryEnabled = value;
            _settings.Save();
            _telemetry.SetEnabled(value);
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(TelemetryEnabled)));
            Status = value ? "Beta feedback enabled" : "Beta feedback disabled";
        }
    }

    // ----- updates (GitHub release check) -----

    /// <summary>Automatic update check on every fresh launch. Saves immediately;
    /// the manual "Check for updates" button works regardless of this toggle.</summary>
    public bool UpdatesEnabled
    {
        get => _settings.UpdatesEnabled;
        set
        {
            if (_settings.UpdatesEnabled == value) return;
            _settings.UpdatesEnabled = value;
            _settings.Save();
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(UpdatesEnabled)));
            UpdateStatusText = value ? "Update checks on launch enabled" : "Update checks on launch disabled";
        }
    }

    public bool IsCheckingUpdates
    {
        get => _isCheckingUpdates;
        private set
        {
            _isCheckingUpdates = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsCheckingUpdates)));
            CommandManager.InvalidateRequerySuggested(); // re-enable/disable the check button
        }
    }

    public bool IsUpdateAvailable
    {
        get => _isUpdateAvailable;
        private set { _isUpdateAvailable = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsUpdateAvailable))); }
    }

    /// <summary>Result line under the "Check for updates" button in Settings.</summary>
    public string UpdateStatusText
    {
        get => _updateStatusText;
        private set { _updateStatusText = value ?? ""; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(UpdateStatusText))); }
    }

    public string AppVersionText => "Material VPN " + UpdateService.CurrentVersion();

    /// <summary>
    /// Called once from MainWindow.Loaded, i.e. on a fresh launch (never again
    /// on tray restores / refocuses). When the toggle is on, quietly checks
    /// GitHub for a newer release and mentions it on the status line.
    /// </summary>
    public async Task RunStartupUpdateCheckAsync()
    {
        if (_startupUpdateCheckDone) return;
        _startupUpdateCheckDone = true;
        if (!_settings.UpdatesEnabled) return;
        await CheckForUpdatesAsync(manual: false);
    }

    private async Task CheckForUpdatesAsync(bool manual)
    {
        if (_isCheckingUpdates) return;
        IsCheckingUpdates = true;
        try
        {
            UpdateStatusText = "Checking for updates…";
            var latest = await UpdateService.CheckLatestAsync();
            if (latest == null)
            {
                // A failed startup check stays silent; a failed manual check tells the user.
                IsUpdateAvailable = false;
                UpdateStatusText = manual ? "Couldn't check for updates — GitHub unreachable" : "";
                return;
            }
            if (UpdateService.IsNewerVersion(latest.Version, UpdateService.CurrentVersion()))
            {
                IsUpdateAvailable = true;
                UpdateStatusText = "Update available: v" + latest.Version + " — download from GitHub";
                Status = "Update available: v" + latest.Version + " — see Settings";
            }
            else
            {
                IsUpdateAvailable = false;
                UpdateStatusText = "You're up to date (v" + UpdateService.CurrentVersion() + ")";
            }
        }
        finally
        {
            IsCheckingUpdates = false;
        }
    }

    // ----- add config panel -----

    public bool IsAddOpen
    {
        get => _isAddOpen;
        private set { _isAddOpen = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsAddOpen))); }
    }

    public string AddInput
    {
        get => _addInput;
        set
        {
            _addInput = value ?? "";
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(AddInput)));
            CommandManager.InvalidateRequerySuggested(); // enables/disables the Add button live
        }
    }

    /// <summary>
    /// Opens the Add dialog with a subscription URL prefilled, used by the
    /// materialvpn://add-sub deep link (subscription page Add button, second
    /// instance handoff). The user confirms with the existing Add flow.
    /// </summary>
    public void OpenAddWithSubscription(string subUrl)
    {
        var url = subUrl?.Trim() ?? "";
        if (url.Length == 0) return;
        AddInput = url;
        IsAddOpen = true;
    }

    /// <summary>Hint / error line under the input box of the add panel.</summary>
    public string AddMessage
    {
        get => _addMessage;
        private set { _addMessage = value ?? ""; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(AddMessage))); }
    }

    public bool AddMessageIsError
    {
        get => _addMessageIsError;
        private set { _addMessageIsError = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(AddMessageIsError))); }
    }

    public void SetAddMessage(string message, bool isError = false)
    {
        // prefix errors with a glyph so the state doesn't rely on color alone
        AddMessage = isError && !string.IsNullOrEmpty(message) ? "✕ " + message : message;
        AddMessageIsError = isError;
    }

    // ----- config warning popup -----

    public bool IsConfigWarningOpen
    {
        get => _isConfigWarningOpen;
        private set { _isConfigWarningOpen = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsConfigWarningOpen))); }
    }

    public string ConfigWarningMessage
    {
        get => _configWarningMessage;
        private set { _configWarningMessage = value ?? ""; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(ConfigWarningMessage))); }
    }

    private void ShowConfigWarning(string message, VlessProfile? pendingConnect)
    {
        _pendingConnectProfile = pendingConnect;
        ConfigWarningMessage = message;
        IsConfigWarningOpen = true;
    }

    private void CloseConfigWarning()
    {
        IsConfigWarningOpen = false;
        _pendingConnectProfile = null;
    }

    public string DataDirectoryPath => AppPaths.DataDirectory;

    // ----- data collection prompt (one-time, after 4 working connections) -----

    public bool IsTelemetryPromptOpen
    {
        get => _isTelemetryPromptOpen;
        private set { _isTelemetryPromptOpen = value; PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsTelemetryPromptOpen))); }
    }

    public ICommand AcceptTelemetryCommand { get; }
    public ICommand DeclineTelemetryCommand { get; }

    /// <summary>
    /// Called whenever the main window becomes visible/focused again (app
    /// start, restored from the tray, refocused). If four or more connections
    /// actually worked and the user was never asked, pops the one-time
    /// data-collection prompt — the user is never interrupted mid-session.
    /// </summary>
    public void NotifyWindowShown() => MaybeShowTelemetryPrompt();

    private void MaybeShowTelemetryPrompt()
    {
        if (_settings.TelemetryEnabled || _settings.TelemetryPrompted) return;
        if (_settings.SuccessfulConnections < TelemetryPromptAfterConnections) return;
        // Mark as asked up-front so the prompt is exactly once per install,
        // even if the app is closed before answering.
        _settings.TelemetryPrompted = true;
        _settings.Save();
        IsTelemetryPromptOpen = true;
    }

    private void AcceptTelemetry()
    {
        IsTelemetryPromptOpen = false;
        TelemetryEnabled = true; // saves, starts collection, shows a status line
    }

    private void DeclineTelemetry()
    {
        IsTelemetryPromptOpen = false;
        Status = "No problem — you can enable data collection anytime in Settings";
    }

    /// <summary>
    /// Counts a connection that actually works (the post-connect probe reached
    /// the internet through the tunnel). Once four have accumulated, the next
    /// time the user is back in the app the one-time data-collection prompt
    /// shows up (see <see cref="MaybeShowTelemetryPrompt"/>).
    /// </summary>
    private void RecordSuccessfulConnection()
    {
        try
        {
            _settings.SuccessfulConnections++;
            _settings.Save();
        }
        catch (Exception ex)
        {
            VpnCore.AppPaths.Log("RecordSuccessfulConnection error: " + ex.Message);
        }
    }

    // ----- commands -----

    public ICommand ConnectCommand { get; }
    public ICommand AddCommand { get; }
    public ICommand ConfirmAddCommand { get; }
    public ICommand CloseAddCommand { get; }
    public ICommand UpdateCommand { get; }
    public ICommand PingCommand { get; }
    public ICommand SaveSettingsCommand { get; }
    public ICommand CheckForUpdatesCommand { get; }
    public ICommand OpenReleasesCommand { get; }
    public ICommand DeleteNodeCommand { get; }
    public ICommand ConnectNodeCommand { get; }
    public ICommand SelectPageCommand { get; }
    public ICommand ShowNodesCommand { get; }
    public ICommand ManageConfigsFromWarningCommand { get; }
    public ICommand ConnectFromWarningCommand { get; }
    public ICommand PurchaseCommand { get; }
    public ICommand ConfirmPurchaseCommand { get; }
    public ICommand CancelPurchaseCommand { get; }

    // ----- implementation -----

    private void LoadProfiles()
    {
        RebuildTabs();

        if (_selectedTab == null || !Tabs.Contains(_selectedTab))
            _selectedTab = PickDefaultTab();

        foreach (var t in Tabs)
            t.IsSelected = ReferenceEquals(t, _selectedTab);
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(SelectedTab)));

        LoadProfilesForSelectedTab();
        NodeCountText = _subs.Subscriptions.SelectMany(s => s.Profiles).Count() + " configs";
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(HasAnyConfigs)));
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(HasTabs)));

        if (HasAnyConfigs && Status.StartsWith("No configs yet", StringComparison.Ordinal))
            Status = "";
    }

    private void RebuildTabs()
    {
        var hasManual = _subs.Subscriptions.Any(s => s.IsLocal && s.Profiles.Count > 0);
        var remoteSubs = _subs.Subscriptions.Where(s => !s.IsLocal).ToList();

        var next = new List<NodeTab>();
        if (hasManual || remoteSubs.Count > 0)
        {
            if (hasManual)
                next.Add(new NodeTab("Manual", null));
            foreach (var sub in remoteSubs)
                next.Add(new NodeTab(string.IsNullOrWhiteSpace(sub.Name) ? "Subscription" : sub.Name, sub));
        }

        var same = Tabs.Count == next.Count;
        if (same)
        {
            for (int i = 0; i < Tabs.Count; i++)
            {
                if (!SameTab(Tabs[i], next[i])) { same = false; break; }
            }
        }
        if (same) return;

        var previous = _selectedTab;
        Tabs.Clear();
        foreach (var t in next) Tabs.Add(t);

        if (previous != null)
            _selectedTab = Tabs.FirstOrDefault(t => SameTab(t, previous));
    }

    private static bool SameTab(NodeTab a, NodeTab b)
    {
        if (a.IsManual && b.IsManual) return true;
        return ReferenceEquals(a.Subscription, b.Subscription);
    }

    private NodeTab? PickDefaultTab()
    {
        if (Tabs.Count == 0) return null;
        var manual = Tabs.FirstOrDefault(t => t.IsManual);
        if (manual != null && GetProfilesForTab(manual).Count > 0) return manual;
        var withProfiles = Tabs.FirstOrDefault(t => GetProfilesForTab(t).Count > 0);
        return withProfiles ?? Tabs[0];
    }

    private void LoadProfilesForSelectedTab()
    {
        var loaded = _selectedTab == null ? new List<VlessProfile>() : GetProfilesForTab(_selectedTab);
        Profiles.Clear();
        foreach (var p in loaded) Profiles.Add(p);

        if (_selected != null && !Profiles.Contains(_selected))
            Selected = Profiles.FirstOrDefault();
        else if (_selected == null)
            Selected = Profiles.FirstOrDefault();
    }

    private List<VlessProfile> GetProfilesForTab(NodeTab tab)
    {
        if (tab.IsManual)
            return _subs.Subscriptions.Where(s => s.IsLocal).SelectMany(s => s.Profiles).ToList();
        return tab.Subscription?.Profiles.ToList() ?? new List<VlessProfile>();
    }

    private static string? GetConfigWarning(VlessProfile p)
    {
        if (string.IsNullOrWhiteSpace(p.Host))
            return "The config is missing a server host.";
        if (p.Port is <= 0 or > 65535)
            return "The config has an invalid server port.";

        if (p.Kind == ProxyKind.Shadowsocks)
        {
            if (string.IsNullOrWhiteSpace(p.SsMethod))
                return "The Shadowsocks config is missing an encryption method.";
            if (string.IsNullOrWhiteSpace(p.SsPassword))
                return "The Shadowsocks config is missing a password.";
            return null;
        }

        if (p.Security == VlessSecurity.Reality && string.IsNullOrWhiteSpace(p.Pbk))
            return "The Reality config is missing a public key (pbk).";
        if (p.Transport == VlessTransport.Grpc && string.IsNullOrWhiteSpace(p.ServiceName))
            return "The gRPC config is missing a service name.";
        return null;
    }

    private void CancelProbe()
    {
        var cts = Interlocked.Exchange(ref _probeCts, null);
        try { cts?.Cancel(); } catch { }
        try { cts?.Dispose(); } catch { }
    }

    private void StartPostConnectProbe(VlessProfile? profile)
    {
        CancelProbe();
        if (profile == null) return;
        if (_suppressNextProbe)
        {
            _suppressNextProbe = false;
            return;
        }

        var cts = new CancellationTokenSource();
        _probeCts = cts;
        var ct = cts.Token;
        var target = profile;

        _ = Task.Run(async () =>
        {
            try
            {
                // Give the tunnel/routes a moment to settle before probing.
                await Task.Delay(2500, ct);
                if (ct.IsCancellationRequested) return;
                if (_core.State != CoreState.Connected || !ReferenceEquals(_selected, target)) return;

                var ok = await ProbeConnectivityAsync(ct);
                if (ct.IsCancellationRequested) return;
                if (ok)
                {
                    // The tunnel actually reaches the internet: this counts as
                    // a working connection for the data-collection prompt.
                    Application.Current?.Dispatcher?.Invoke(RecordSuccessfulConnection);
                    return;
                }
                if (_core.State != CoreState.Connected || !ReferenceEquals(_selected, target)) return;

                VpnCore.AppPaths.Log("Post-connect connectivity probe failed for " + (target.Name ?? target.Host));
                var disp = Application.Current?.Dispatcher;
                if (disp == null) return;
                disp.InvokeAsync(() => _ = HandleFailedProbeAsync(target));
            }
            catch (OperationCanceledException) { }
            catch (Exception ex)
            {
                VpnCore.AppPaths.Log("Post-connect probe error: " + ex.Message);
            }
        }, CancellationToken.None);
    }

    private async Task HandleFailedProbeAsync(VlessProfile target)
    {
        try
        {
            if (_core.State != CoreState.Connected || !ReferenceEquals(_selected, target)) return;
            CancelProbe();
            await _core.StopAsync();
            Status = "Connection is not working because of the config.";
            ShowConfigWarning(
                "Connection is not working because of the config.\n\nThe VPN tunnel started, but the config could not reach the internet.",
                target);
        }
        catch (Exception ex)
        {
            VpnCore.AppPaths.Log("HandleFailedProbeAsync error: " + ex.Message);
        }
    }

    private static async Task<bool> ProbeConnectivityAsync(CancellationToken ct)
    {
        // Try a few lightweight endpoints; any HTTP response means the config works.
        string[] urls =
        {
            "https://connectivitycheck.gstatic.com/generate_204",
            "https://www.cloudflare.com/cdn-cgi/trace",
            "https://www.msftconnecttest.com/connecttest.txt"
        };

        using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(4) };
        http.DefaultRequestHeaders.UserAgent.ParseAdd("MaterialVPN-ConnectivityCheck/1.0");

        foreach (var url in urls)
        {
            if (ct.IsCancellationRequested) return false;
            try
            {
                using var resp = await http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, ct);
                var code = (int)resp.StatusCode;
                if (code >= 200 && code < 500)
                    return true;
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested)
            {
                return false;
            }
            catch
            {
                // try next endpoint
            }
        }

        return false;
    }

    private async Task ToggleConnectAsync()
    {
        VpnCore.AppPaths.Log($"Orb clicked: state={_core.State} selected={_selected?.Name ?? "(none)"}");
        if (_core.State is CoreState.Connected or CoreState.Connecting)
        {
            Status = "Disconnecting...";
            CancelProbe();
            await _core.StopAsync();
            Status = "";
            VpnCore.AppPaths.Log("Disconnect done");
            return;
        }
        if (_selected == null)
        {
            Status = "Select a config first";
            SelectedPageIndex = 1;
            VpnCore.AppPaths.Log("Orb clicked with no selection");
            return;
        }

        var warning = GetConfigWarning(_selected);
        if (warning != null)
        {
            VpnCore.AppPaths.Log("Config warning before connect: " + warning);
            ShowConfigWarning(warning + "\n\nConnection may not work because of the config.", _selected);
            return;
        }

        _suppressNextProbe = false;
        Status = "Connecting...";
        await _core.StartAsync(_selected, ParseMtu(), SelectedStack);
    }

    private async Task ConnectFromWarningAsync()
    {
        var profile = _pendingConnectProfile ?? _selected;
        CloseConfigWarning();
        if (profile == null)
        {
            Status = "Select a config first";
            SelectedPageIndex = 1;
            return;
        }
        if (_core.State is CoreState.Connected or CoreState.Connecting)
        {
            CancelProbe();
            await _core.StopAsync();
        }
        Selected = profile;
        // User explicitly chose to connect despite the warning; don't immediately warn again.
        _suppressNextProbe = true;
        Status = "Connecting...";
        await _core.StartAsync(profile, ParseMtu(), SelectedStack);
    }

    private void OnCoreState(CoreState s)
    {
        IsBusy = s == CoreState.Connecting;
        IsConnected = s == CoreState.Connected;
        HasError = s == CoreState.Error;
        switch (s)
        {
            case CoreState.Disconnected:
                HeaderLabel = "Material VPN";
                StatusDisplay = "Off";
                OrbIcon = GlyphPower;
                Status = "";
                CancelProbe();
                StopMonitors();
                DownText = "0.0"; UpText = "0.0";
                LatencyText = LatencyFromDescription(_selected?.Description) ?? "--ms";
                break;
            case CoreState.Connecting:
                HeaderLabel = "Establishing Connection";
                StatusDisplay = "Connecting";
                OrbIcon = GlyphPower;
                CancelProbe();
                break;
            case CoreState.Connected:
                HeaderLabel = "Connection Established";
                StatusDisplay = "Protected";
                OrbIcon = GlyphPower;
                Status = "";
                StartMonitors();
                StartPostConnectProbe(_selected);
                break;
            case CoreState.Error:
                HeaderLabel = "Connection Failed";
                StatusDisplay = "Error";
                OrbIcon = GlyphPower;
                Status = _core.LastError ?? "Unknown error";
                VpnCore.AppPaths.Log("Core error: " + (_core.LastError ?? "unknown"));
                CancelProbe();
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
        // window parked in the tray: keep no per-second UI polling alive,
        // ResumeUiWork() restarts the monitors once the window is shown again
        if (_uiSuspended) return;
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

    /// <summary>
    /// Window was closed to the tray: stop every UI-driven loop (traffic poll,
    /// session timer). The sing-box backend keeps running untouched.
    /// </summary>
    public void SuspendUiWork()
    {
        _uiSuspended = true;
        StopMonitors();
    }

    /// <summary>Window is visible again: restart the live monitors if connected.</summary>
    public void ResumeUiWork()
    {
        _uiSuspended = false;
        if (_isConnected) StartMonitors();
    }

    public void Shutdown()
    {
        if (Interlocked.Exchange(ref _shutdown, 1) != 0) return;
        try
        {
            StopMonitors();
            _subs.Dispose();
            try { _telemetry.Dispose(); } catch { }
            try { _core.Dispose(); } catch { }
        }
        catch
        {
            // Best-effort shutdown; never throw during app exit.
        }
    }

    /// <summary>Polls the sing-box clash API once per second while connected:
    /// live speeds, session totals and config latency.</summary>
    private async Task MonitorLoopAsync(CancellationToken ct)
    {
        var nextLatencyProbeUtc = DateTime.UtcNow;
        while (!ct.IsCancellationRequested)
        {
            try
            {
                // The Clash API requires the per-run bearer secret the core generated;
                // without it every poll returns 401 and the cards never update.
                using var req = new HttpRequestMessage(HttpMethod.Get, $"http://{SingBoxConfigBuilder.ClashApiEndpoint}/connections");
                if (!string.IsNullOrEmpty(_core.ClashApiSecret))
                    req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", _core.ClashApiSecret);
                using var resp = await Http.SendAsync(req, ct);
                resp.EnsureSuccessStatusCode();
                var json = await resp.Content.ReadAsStringAsync(ct);
                using var doc = JsonDocument.Parse(json);
                var down = doc.RootElement.TryGetProperty("downloadTotal", out var d) && d.TryGetUInt64(out var dv) ? dv : 0UL;
                var up = doc.RootElement.TryGetProperty("uploadTotal", out var u) && u.TryGetUInt64(out var uv) ? uv : 0UL;
                Application.Current?.Dispatcher?.Invoke(() => ApplyTraffic(down, up));
            }
            catch (Exception) { /* controller not ready yet - retry next tick */ }

            // latency probe of the selected config (throttled to reduce direct connection churn)
            var sel = _selected;
            if (sel != null && DateTime.UtcNow >= nextLatencyProbeUtc)
            {
                var ms = await ProbeLatencyAsync(sel);
                if (!ct.IsCancellationRequested && ms != null)
                    Application.Current?.Dispatcher?.Invoke(() => LatencyText = ms + "ms");
                nextLatencyProbeUtc = DateTime.UtcNow.AddSeconds(15);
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
        AddInput = "";
        SetAddMessage("");
        IsAddOpen = true;
    }

    private void CloseAdd() => IsAddOpen = false;

    private void ConfirmAdd()
    {
        try
        {
            var text = AddInput?.Trim() ?? "";
            if (string.IsNullOrEmpty(text))
            {
                SetAddMessage("Paste a vless://, ss:// or http(s):// link first", isError: true);
                return;
            }
            Subscription? addedSub = null;
            bool addedLocal = false;
            if (text.StartsWith("vless://", StringComparison.OrdinalIgnoreCase) ||
                text.StartsWith("ss://", StringComparison.OrdinalIgnoreCase))
            {
                _subs.AddLocalLink(text);
                addedLocal = true;
            }
            else if (text.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || text.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
            {
                addedSub = _subs.AddSubscription("Sub " + (_subs.Subscriptions.Count + 1), text);
            }
            else
            {
                SetAddMessage("Unsupported link - expected vless://, ss:// or http(s)://", isError: true);
                return;
            }
            LoadProfiles();
            if (addedLocal)
                SelectedTab = Tabs.FirstOrDefault(t => t.IsManual) ?? SelectedTab;
            else if (addedSub != null)
                SelectedTab = Tabs.FirstOrDefault(t => ReferenceEquals(t.Subscription, addedSub)) ?? SelectedTab;
            Status = "";
            AddInput = "";
            SetAddMessage("");
            IsAddOpen = false;
            if (addedSub != null)
                _ = AutoRefreshAddedSubscriptionAsync(addedSub);
        }
        catch (Exception ex)
        {
            VpnCore.AppPaths.Log("ConfirmAdd error: " + ex);
            SetAddMessage("Error: " + ex.Message, isError: true);
        }
    }

    private async Task AutoRefreshAddedSubscriptionAsync(Subscription sub)
    {
        try
        {
            Status = "Updating subscription...";
            var updated = await _subs.RefreshAsync(sub);
            LoadProfiles();
            Status = updated ? "Subscription updated" : "Subscription added (update failed)";
        }
        catch (Exception ex)
        {
            VpnCore.AppPaths.Log("AutoRefreshAddedSubscription error: " + ex);
            Status = "Subscription added (update failed)";
        }
    }

    private void OnDeleteNode(VlessProfile? profile)
    {
        if (profile == null) return;
        if (_core.State is CoreState.Connected or CoreState.Connecting)
        {
            Status = "Disconnect before deleting a config";
            return;
        }
        if (!_subs.RemoveProfile(profile)) return;
        var name = profile.Name;
        Application.Current?.Dispatcher?.InvokeAsync(() =>
        {
            if (Selected == profile) Selected = null;
            LoadProfiles();
            Status = $"Removed {name}";
        });
    }

    private async Task UpdateAsync()
    {
        if (Interlocked.Exchange(ref _updateInFlight, 1) != 0) return;
        CommandManager.InvalidateRequerySuggested();
        try
        {
            Status = "Updating subscriptions...";
            var summary = await _subs.RefreshAllAsync();
            LoadProfiles();
            Status = summary switch
            {
                { Total: 0 } => "No subscriptions to update",
                { Failed: 0 } => "Subscriptions updated",
                { Succeeded: 0 } => "Subscription update failed",
                _ => $"{summary.Succeeded} subscription(s) updated, {summary.Failed} failed",
            };
        }
        catch (Exception ex)
        {
            // UpdateCommand is an async void command handler: an exception here
            // would otherwise escape the dispatcher and crash the whole app.
            VpnCore.AppPaths.Log("UpdateAsync error: " + ex);
            Status = "Subscription update failed";
        }
        finally
        {
            Interlocked.Exchange(ref _updateInFlight, 0);
            CommandManager.InvalidateRequerySuggested();
        }
    }

    private void Ping()
    {
        Status = "Pinging configs...";
        var profiles = Profiles.ToList();
        Task.Run(async () =>
        {
            await Parallel.ForEachAsync(profiles, new ParallelOptions { MaxDegreeOfParallelism = 8 }, async (p, ct) =>
            {
                string desc;
                try
                {
                    var t = System.Diagnostics.Stopwatch.StartNew();
                    using var c = new TcpClient();
                    var conn = c.ConnectAsync(p.Host, p.Port, ct).AsTask();
                    if (await Task.WhenAny(conn, Task.Delay(2000, ct)) == conn && c.Connected)
                        desc = "ping " + t.ElapsedMilliseconds + " ms";
                    else
                        desc = "timeout";
                }
                catch
                {
                    desc = "timeout";
                }

                Application.Current?.Dispatcher?.Invoke(() => p.Description = desc);
            });

            Application.Current?.Dispatcher?.Invoke(() =>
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
