using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.CompilerServices;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;
using LanScanBridge.App.Services;
using LanScanBridge.Core;

namespace LanScanBridge.App.ViewModels;

public sealed class MainViewModel : INotifyPropertyChanged
{
    private readonly BridgeRepository _repository;
    private readonly BridgeServer _server;
    private readonly WindowsKeyboardInjector _injector;
    private readonly UpdateClient _updateClient = new();
    private readonly Action _hideDashboard;
    private readonly Action _exitApplication;
    private readonly Dispatcher _dispatcher;
    private readonly DispatcherTimer _timer;
    private readonly HashSet<Guid> _knownConnections = new();

    private int _charDelayMs;
    private int _duplicateWindowMs;
    private DateTime _statsDay;

    private bool _isServiceRunning;
    private string _serviceError = string.Empty;
    private string _serviceDetailText = "正在初始化后台服务…";

    private string _headerStatusText = "正在启动后台服务…";
    private Brush _statusPillBackground = Palette.PillBlueBackground;
    private Brush _statusPillForeground = Palette.PillBlueForeground;
    private Brush _statusPillDotBrush = Palette.PillBlueDot;

    private string _pairingCodeRaw = string.Empty;
    private string _pairingCodeDisplay = "--- ---";
    private string _pairingRemainingText = "有效期剩余 --:--";
    private double _pairingProgress;
    private string _pairingCopyFeedback = string.Empty;

    private bool _isPhoneConnected;
    private string _connectedSummaryText = "等待手机连接";

    private bool _autoEnter = true;
    private bool _isPaused;
    private bool _redirectFocus = true;
    private bool _autoStart;
    private string _settingsError = string.Empty;

    private int _statTotal;
    private int _statInjected;
    private int _statDuplicate;
    private int _statPaused;

    private string _lastScanText = "等待扫码";
    private Brush _lastScanBrush = Palette.TextMuted;

    private bool _hasScans;
    private bool _hasTrustedDevices;
    private string _trustedSummaryText = "尚无已配对手机";
    private string _networkSummaryText = "正在检测局域网地址…";

    private bool _isCheckingUpdate;
    private bool _isDownloadingUpdate;
    private bool _isExitingForUpdate;
    private UpdateInfo? _availableUpdate;
    private string _updateButtonText = "检查更新";

    public MainViewModel(
        BridgeRepository repository,
        BridgeServer server,
        WindowsKeyboardInjector injector,
        Action hideDashboard,
        Action exitApplication)
    {
        _repository = repository ?? throw new ArgumentNullException(nameof(repository));
        _server = server ?? throw new ArgumentNullException(nameof(server));
        _injector = injector ?? throw new ArgumentNullException(nameof(injector));
        _hideDashboard = hideDashboard ?? throw new ArgumentNullException(nameof(hideDashboard));
        _exitApplication = exitApplication ?? throw new ArgumentNullException(nameof(exitApplication));
        _dispatcher = Application.Current?.Dispatcher ?? Dispatcher.CurrentDispatcher;

        RefreshCodeCommand = new RelayCommand(_ => RefreshCode());
        CopyPairingCodeCommand = new RelayCommand(_ => CopyPairingCode(), _ => IsServiceRunning);
        RetryStartCommand = new RelayCommand(_ => StartService());
        ClearHistoryCommand = new RelayCommand(_ => ClearHistory());
        HideToTrayCommand = new RelayCommand(_ => _hideDashboard());
        ExitCommand = new RelayCommand(_ => _exitApplication());
        CheckUpdateCommand = new RelayCommand(_ => OnUpdateButtonClicked(), _ => !IsUpdating);

        var settings = _repository.LoadSettings();
        _autoEnter = settings.AutoEnter;
        _isPaused = settings.InjectionPaused;
        _redirectFocus = settings.RedirectFocus;
        _charDelayMs = settings.CharDelayMs;
        _duplicateWindowMs = settings.DuplicateWindowMs;
        _injector.RedirectFocus = _redirectFocus;

        try
        {
            _autoStart = StartupManager.IsEnabled();
        }
        catch (Exception)
        {
            _autoStart = false;
        }

        _statsDay = DateTime.Today;
        _server.ScanRecorded += OnScanRecordedFromServer;
        _server.ClientsChanged += OnClientsChangedFromServer;
        _server.PairingRequested += OnPairingRequestedFromServer;

        LoadHistory();
        ReloadStats();
        StartService();

        OnPropertyChanged(nameof(AutoEnter));
        OnPropertyChanged(nameof(IsPaused));
        OnPropertyChanged(nameof(RedirectFocus));
        OnPropertyChanged(nameof(PauseRowDescription));
        OnPropertyChanged(nameof(AutoStart));

        _timer = new DispatcherTimer(DispatcherPriority.Background)
        {
            Interval = TimeSpan.FromMilliseconds(500),
        };
        _timer.Tick += (_, _) => OnTimerTick();
        _timer.Start();

        // Background version check shortly after startup so the dashboard button can turn green
        // without waiting for the user to click "check for updates".
        _ = AutoCheckForUpdatesAsync();
    }

    public event PropertyChangedEventHandler? PropertyChanged;

    /// <summary>Raised on the UI thread when a phone asks for the pairing code; the tray should draw attention.</summary>
    public event Action<string>? PairingRequestedFromPhone;

    /// <summary>Raised on the UI thread when an authenticated phone connects.</summary>
    public event Action<ConnectedClient>? PhoneConnected;

    // ------------------------------------------------------------------ service

    public bool IsServiceRunning
    {
        get => _isServiceRunning;
        private set
        {
            if (Set(ref _isServiceRunning, value))
            {
                UpdateHeaderStatus();
                CommandManager.InvalidateRequerySuggested();
            }
        }
    }

    public string ServiceError
    {
        get => _serviceError;
        private set
        {
            if (Set(ref _serviceError, value))
            {
                OnPropertyChanged(nameof(HasServiceError));
            }
        }
    }

    public bool HasServiceError => !string.IsNullOrEmpty(ServiceError);

    public string ServiceDetailText
    {
        get => _serviceDetailText;
        private set => Set(ref _serviceDetailText, value);
    }

    public string HeaderStatusText
    {
        get => _headerStatusText;
        private set => Set(ref _headerStatusText, value);
    }

    public Brush StatusPillBackground
    {
        get => _statusPillBackground;
        private set => Set(ref _statusPillBackground, value);
    }

    public Brush StatusPillForeground
    {
        get => _statusPillForeground;
        private set => Set(ref _statusPillForeground, value);
    }

    public Brush StatusPillDotBrush
    {
        get => _statusPillDotBrush;
        private set => Set(ref _statusPillDotBrush, value);
    }

    public string TrayTooltip
    {
        get
        {
            var code = string.IsNullOrEmpty(_pairingCodeRaw) ? "------" : _pairingCodeRaw;
            var codeDisplay = code.Length == 6 ? code[..3] + " " + code[3..] : code;
            var state = !IsServiceRunning ? "服务未运行" : IsPaused ? "注入已暂停" : "后台运行中";
            var clients = IsPhoneConnected ? $"已连接 {ConnectedPhones.Count} 台手机" : "等待手机连接";
            return $"LanScan Bridge\n配对码 {codeDisplay} · {clients}\n{state}";
        }
    }

    public ICommand RetryStartCommand { get; }

    public void StartService()
    {
        try
        {
            _server.Start();
            ServiceError = string.Empty;
            ServiceDetailText = $"局域网发现 UDP {_server.DiscoveryPort} · 扫描接收 TCP {_server.TcpPort}";
            IsServiceRunning = true;
        }
        catch (Exception ex)
        {
            ServiceError = ex.Message + " 请确认端口没有被其他程序占用，然后点击重试。";
            ServiceDetailText = "后台服务未监听任何端口";
            IsServiceRunning = false;
        }

        RefreshNetworkSummary();
        RefreshPairing();
        RefreshConnectedClients();
        RefreshTrustedDevices();
        UpdateHeaderStatus();
    }

    // ------------------------------------------------------------------ pairing

    public string PairingCodeDisplay
    {
        get => _pairingCodeDisplay;
        private set => Set(ref _pairingCodeDisplay, value);
    }

    public string PairingRemainingText
    {
        get => _pairingRemainingText;
        private set => Set(ref _pairingRemainingText, value);
    }

    public double PairingProgress
    {
        get => _pairingProgress;
        private set => Set(ref _pairingProgress, value);
    }

    public string PairingCopyFeedback
    {
        get => _pairingCopyFeedback;
        private set => Set(ref _pairingCopyFeedback, value);
    }

    public ICommand RefreshCodeCommand { get; }
    public ICommand CopyPairingCodeCommand { get; }

    private void RefreshPairing()
    {
        if (!_server.IsRunning)
        {
            PairingCodeDisplay = "--- ---";
            PairingRemainingText = "后台服务未运行";
            PairingProgress = 0d;
            return;
        }

        PairingSnapshot snapshot;
        try
        {
            snapshot = _server.Pairing.GetSnapshot();
        }
        catch (Exception)
        {
            return;
        }

        var code = snapshot.Code;
        PairingCodeDisplay = code.Length == 6 ? code[..3] + " " + code[3..] : code;
        var seconds = Math.Max(0, snapshot.RemainingSeconds);
        PairingRemainingText = $"有效期剩余 {seconds / 60:00}:{seconds % 60:00}";
        PairingProgress = Math.Clamp(seconds / BridgeConstants.PairingCodeLifetime.TotalSeconds, 0d, 1d);

        if (!string.Equals(code, _pairingCodeRaw, StringComparison.Ordinal))
        {
            _pairingCodeRaw = code;
            OnPropertyChanged(nameof(TrayTooltip));
        }
    }

    private void RefreshCode()
    {
        if (!_server.IsRunning)
        {
            return;
        }

        _server.Pairing.RegenerateCode();
        PairingCopyFeedback = string.Empty;
        RefreshPairing();
    }

    private async void CopyPairingCode()
    {
        if (!_server.IsRunning)
        {
            return;
        }

        try
        {
            var code = _server.Pairing.GetSnapshot().Code;
            Clipboard.SetText(code);
            PairingCopyFeedback = "已复制";
        }
        catch (Exception)
        {
            PairingCopyFeedback = "复制失败";
            return;
        }

        try
        {
            await Task.Delay(1800);
        }
        catch (Exception)
        {
            return;
        }

        if (PairingCopyFeedback == "已复制")
        {
            PairingCopyFeedback = string.Empty;
        }
    }

    // ---------------------------------------------------------------- connected

    public ObservableCollection<ConnectedPhoneViewModel> ConnectedPhones { get; } = new();

    public bool IsPhoneConnected
    {
        get => _isPhoneConnected;
        private set
        {
            if (Set(ref _isPhoneConnected, value))
            {
                OnPropertyChanged(nameof(ConnectedSummaryText));
                OnPropertyChanged(nameof(TrayTooltip));
            }
        }
    }

    public string ConnectedSummaryText
    {
        get => _connectedSummaryText;
        private set => Set(ref _connectedSummaryText, value);
    }

    private void RefreshConnectedClients()
    {
        IReadOnlyList<ConnectedClient> clients;
        try
        {
            clients = _server.IsRunning ? _server.GetConnectedClients() : Array.Empty<ConnectedClient>();
        }
        catch (Exception)
        {
            clients = Array.Empty<ConnectedClient>();
        }

        var currentIds = new HashSet<Guid>(clients.Select(client => client.ConnectionId));
        _knownConnections.RemoveWhere(id => !currentIds.Contains(id));

        ConnectedPhones.Clear();
        foreach (var client in clients)
        {
            ConnectedPhones.Add(new ConnectedPhoneViewModel(client));
        }

        IsPhoneConnected = clients.Count > 0;
        ConnectedSummaryText = clients.Count switch
        {
            0 => _server.IsRunning ? "等待手机连接" : "后台服务未运行",
            1 => "已连接 1 台手机",
            _ => $"已连接 {clients.Count} 台手机",
        };

        foreach (var client in clients)
        {
            if (_knownConnections.Add(client.ConnectionId))
            {
                PhoneConnected?.Invoke(client);
            }
        }

        OnPropertyChanged(nameof(TrayTooltip));
    }

    private void OnClientsChangedFromServer()
    {
        PostToUi(() =>
        {
            RefreshConnectedClients();
            RefreshTrustedDevices();
        });
    }

    private void OnPairingRequestedFromServer(string deviceName)
    {
        PostToUi(() =>
        {
            RefreshPairing();
            PairingRequestedFromPhone?.Invoke(deviceName);
        });
    }

    // ----------------------------------------------------------------- settings

    public bool AutoEnter
    {
        get => _autoEnter;
        set
        {
            if (Set(ref _autoEnter, value))
            {
                SaveSettings();
            }
        }
    }

    public bool IsPaused
    {
        get => _isPaused;
        set
        {
            if (!Set(ref _isPaused, value))
            {
                return;
            }

            SaveSettings();
            OnPropertyChanged(nameof(PauseRowDescription));
            UpdateHeaderStatus();
        }
    }

    public bool RedirectFocus
    {
        get => _redirectFocus;
        set
        {
            if (Set(ref _redirectFocus, value))
            {
                _injector.RedirectFocus = value;
                SaveSettings();
            }
        }
    }

    public string PauseRowDescription => IsPaused
        ? "已暂停：仍记录扫描，但不向任何窗口键入。"
        : "启用后仍记录扫描，但不向当前窗口键入。";

    public bool AutoStart
    {
        get => _autoStart;
        set
        {
            if (!Set(ref _autoStart, value))
            {
                return;
            }

            try
            {
                StartupManager.SetEnabled(value);
                SettingsError = string.Empty;
            }
            catch (Exception ex)
            {
                _autoStart = !value;
                OnPropertyChanged(nameof(AutoStart));
                SettingsError = "开机自启动设置失败：" + ex.Message;
            }
        }
    }

    public string SettingsError
    {
        get => _settingsError;
        private set
        {
            if (Set(ref _settingsError, value))
            {
                OnPropertyChanged(nameof(HasSettingsError));
            }
        }
    }

    public bool HasSettingsError => !string.IsNullOrEmpty(SettingsError);

    private void SaveSettings()
    {
        try
        {
            var settings = new BridgeSettings
            {
                AutoEnter = AutoEnter,
                CharDelayMs = _charDelayMs,
                InjectionPaused = IsPaused,
                RedirectFocus = RedirectFocus,
                MinimizeToTray = true,
                DuplicateWindowMs = _duplicateWindowMs,
            }.Normalize();
            _repository.SaveSettings(settings);
            _charDelayMs = settings.CharDelayMs;
            _duplicateWindowMs = settings.DuplicateWindowMs;
            SettingsError = string.Empty;
        }
        catch (Exception ex)
        {
            SettingsError = "保存设置失败：" + ex.Message;
        }
    }

    // ------------------------------------------------------------------- stats

    public int StatTotal
    {
        get => _statTotal;
        private set => Set(ref _statTotal, value);
    }

    public int StatInjected
    {
        get => _statInjected;
        private set => Set(ref _statInjected, value);
    }

    public int StatDuplicate
    {
        get => _statDuplicate;
        private set => Set(ref _statDuplicate, value);
    }

    public int StatPaused
    {
        get => _statPaused;
        private set => Set(ref _statPaused, value);
    }

    public string LastScanText
    {
        get => _lastScanText;
        private set => Set(ref _lastScanText, value);
    }

    public Brush LastScanBrush
    {
        get => _lastScanBrush;
        private set => Set(ref _lastScanBrush, value);
    }

    private void ReloadStats()
    {
        try
        {
            var startOfDay = new DateTimeOffset(DateTime.Today).ToUnixTimeMilliseconds();
            var stats = _repository.GetStats(startOfDay);
            StatTotal = stats.Total;
            StatInjected = stats.Injected;
            StatDuplicate = stats.Duplicate;
            StatPaused = stats.Paused;
        }
        catch (Exception ex)
        {
            SettingsError = "读取统计数据失败：" + ex.Message;
        }
    }

    // ----------------------------------------------------------------- history

    public ObservableCollection<ScanRowViewModel> ScanRows { get; } = new();

    public bool HasScans
    {
        get => _hasScans;
        private set => Set(ref _hasScans, value);
    }

    public ICommand ClearHistoryCommand { get; }

    private void LoadHistory()
    {
        try
        {
            var rows = _repository.GetRecentScans(200);
            ScanRows.Clear();
            foreach (var record in rows)
            {
                ScanRows.Add(new ScanRowViewModel(record));
            }

            HasScans = ScanRows.Count > 0;
        }
        catch (Exception ex)
        {
            SettingsError = "读取扫描记录失败：" + ex.Message;
        }
    }

    private void OnScanRecordedFromServer(ScanRecord record)
    {
        PostToUi(() => ApplyScanRecord(record));
    }

    private void ApplyScanRecord(ScanRecord record)
    {
        var row = new ScanRowViewModel(record);
        ScanRows.Insert(0, row);
        while (ScanRows.Count > 200)
        {
            ScanRows.RemoveAt(ScanRows.Count - 1);
        }

        HasScans = true;

        StatTotal++;
        switch (record.Status)
        {
            case ScanStatus.Ok:
                StatInjected++;
                break;
            case ScanStatus.Duplicate:
                StatDuplicate++;
                break;
            case ScanStatus.Paused:
                StatPaused++;
                break;
        }

        LastScanText = $"最近一次：{ScanRowViewModel.Sanitize(record.Code, 34)} · {row.StatusText} · {row.TimeText[^8..]}";
        LastScanBrush = row.StatusForeground;
    }

    private void ClearHistory()
    {
        if (ScanRows.Count == 0)
        {
            return;
        }

        var answer = MessageBox.Show(
            "确定清空全部扫描记录吗？\n此操作只删除电脑端的扫描历史，不可恢复。",
            "清空扫描记录",
            MessageBoxButton.YesNo,
            MessageBoxImage.Question);
        if (answer != MessageBoxResult.Yes)
        {
            return;
        }

        try
        {
            _repository.DeleteAllScans();
            ScanRows.Clear();
            HasScans = false;
            LastScanText = "等待扫码";
            LastScanBrush = Palette.TextMuted;
            ReloadStats();
        }
        catch (Exception ex)
        {
            MessageBox.Show("清空扫描记录失败：" + ex.Message, "LanScan Bridge", MessageBoxButton.OK, MessageBoxImage.Error);
        }
    }

    // ----------------------------------------------------------------- trusted

    public ObservableCollection<TrustedDeviceViewModel> TrustedDevices { get; } = new();

    public bool HasTrustedDevices
    {
        get => _hasTrustedDevices;
        private set => Set(ref _hasTrustedDevices, value);
    }

    public string TrustedSummaryText
    {
        get => _trustedSummaryText;
        private set => Set(ref _trustedSummaryText, value);
    }

    private void RefreshTrustedDevices()
    {
        try
        {
            var devices = _repository.GetTrustedDevices();
            TrustedDevices.Clear();
            foreach (var device in devices)
            {
                TrustedDevices.Add(new TrustedDeviceViewModel(device, RequestRevoke));
            }

            HasTrustedDevices = TrustedDevices.Count > 0;
            TrustedSummaryText = TrustedDevices.Count switch
            {
                0 => "尚无已配对手机",
                1 => "1 台手机已配对，可免码直连",
                _ => $"{TrustedDevices.Count} 台手机已配对，可免码直连",
            };
        }
        catch (Exception ex)
        {
            SettingsError = "读取已配对设备失败：" + ex.Message;
        }
    }

    private void RequestRevoke(TrustedDeviceViewModel device)
    {
        var answer = MessageBox.Show(
            $"移除已配对手机「{device.Name}」？\n\n移除后，该手机需要重新输入配对码；当前连接会立即断开。",
            "移除已配对手机",
            MessageBoxButton.YesNo,
            MessageBoxImage.Warning);
        if (answer != MessageBoxResult.Yes)
        {
            return;
        }

        try
        {
            _repository.RevokeTrustedDevice(device.DeviceId);
            _server.DisconnectDevice(device.DeviceId);
            RefreshTrustedDevices();
            RefreshConnectedClients();
        }
        catch (Exception ex)
        {
            MessageBox.Show("移除设备失败：" + ex.Message, "LanScan Bridge", MessageBoxButton.OK, MessageBoxImage.Error);
        }
    }

    // ------------------------------------------------------------------ footer

    public string NetworkSummaryText
    {
        get => _networkSummaryText;
        private set => Set(ref _networkSummaryText, value);
    }

    public string DatabasePath => _repository.DbPath;

    private void RefreshNetworkSummary()
    {
        if (!_server.IsRunning)
        {
            NetworkSummaryText = "后台服务未运行 · 点击上方「重试启动」恢复监听";
            return;
        }

        var addresses = GetLocalIPv4Addresses();
        var addressText = addresses.Count > 0 ? string.Join(" / ", addresses.Take(2)) : "未检测到局域网地址";
        NetworkSummaryText = $"局域网 {addressText}  ·  发现 UDP {_server.DiscoveryPort}  ·  接收 TCP {_server.TcpPort}";
    }

    private static List<string> GetLocalIPv4Addresses()
    {
        var result = new List<string>();
        try
        {
            foreach (var network in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (network.OperationalStatus != OperationalStatus.Up
                    || network.NetworkInterfaceType is NetworkInterfaceType.Loopback or NetworkInterfaceType.Tunnel)
                {
                    continue;
                }

                foreach (var unicast in network.GetIPProperties().UnicastAddresses)
                {
                    if (unicast.Address.AddressFamily != AddressFamily.InterNetwork)
                    {
                        continue;
                    }

                    var text = unicast.Address.ToString();
                    if (text.StartsWith("169.254.", StringComparison.Ordinal) || IPAddress.IsLoopback(unicast.Address))
                    {
                        continue;
                    }

                    result.Add(text);
                }
            }
        }
        catch (Exception)
        {
        }

        return result.Distinct().ToList();
    }

    // ------------------------------------------------------------------ window

    public ICommand HideToTrayCommand { get; }
    public ICommand ExitCommand { get; }

    // ------------------------------------------------------------------ update

    /// <summary>Raised when the user asks to see details of an available update.</summary>
    public event Action<UpdateInfo>? UpdateAvailableDialogRequested;

    /// <summary>Raised for informational update notices (already up to date / check failed).</summary>
    public event Action<string, string, bool>? UpdateNoticeRequested;

    public string AppVersionText => "v" + AppInfo.Version;

    /// <summary>Caption shown inside the update button (the green dot is rendered separately).</summary>
    public string UpdateButtonText
    {
        get => _updateButtonText;
        private set
        {
            if (Set(ref _updateButtonText, value))
            {
                OnPropertyChanged(nameof(UpdateButtonShowsBadge));
            }
        }
    }

    /// <summary>True when a newer release has been found; the update button turns green.</summary>
    public bool IsUpdateAvailable => _availableUpdate is not null;

    /// <summary>The green "●" only accompanies the "发现新版本" caption, not checking/downloading text.</summary>
    public bool UpdateButtonShowsBadge => _availableUpdate is not null && !_isCheckingUpdate && !_isDownloadingUpdate;

    public bool IsUpdating => _isCheckingUpdate || _isDownloadingUpdate;

    public ICommand CheckUpdateCommand { get; }

    private async Task AutoCheckForUpdatesAsync()
    {
        try
        {
            await Task.Delay(1500).ConfigureAwait(false);
        }
        catch (Exception)
        {
            return;
        }

        PostToUi(() => _ = CheckForUpdatesAsync(silent: true));
    }

    private void OnUpdateButtonClicked()
    {
        if (IsUpdating || _isExitingForUpdate)
        {
            return;
        }

        var available = _availableUpdate;
        if (available is not null)
        {
            UpdateAvailableDialogRequested?.Invoke(available);
            return;
        }

        _ = CheckForUpdatesAsync(silent: false);
    }

    private async Task CheckForUpdatesAsync(bool silent)
    {
        if (_isCheckingUpdate || _isDownloadingUpdate || _isExitingForUpdate)
        {
            return;
        }

        _isCheckingUpdate = true;
        UpdateButtonText = "正在检查…";
        RaiseUpdateState();
        try
        {
            var info = await _updateClient.CheckAsync("pc", AppInfo.Version);
            _isCheckingUpdate = false;

            if (info is null)
            {
                _availableUpdate = null;
                UpdateButtonText = "检查更新";
                RaiseUpdateState();
                if (!silent)
                {
                    UpdateNoticeRequested?.Invoke(
                        "已是最新版本",
                        $"当前已是最新版本（v{AppInfo.Version}）。",
                        false);
                }
                return;
            }

            _availableUpdate = info;
            UpdateButtonText = "发现新版本";
            RaiseUpdateState();
        }
        catch (Exception ex)
        {
            _isCheckingUpdate = false;
            UpdateButtonText = _availableUpdate is null ? "检查更新" : "发现新版本";
            RaiseUpdateState();
            if (!silent)
            {
                UpdateNoticeRequested?.Invoke("检查更新失败", "检查更新失败：\n" + ex.Message, true);
            }
        }
    }

    /// <summary>
    /// Downloads the update package, verifies its SHA-256 and automatically launches the downloaded
    /// installer. The caller closes its dialog afterwards and invokes <see cref="ExitForUpdate"/>.
    /// </summary>
    public async Task DownloadAndApplyUpdateAsync(UpdateInfo info, IProgress<double>? progress)
    {
        if (_isDownloadingUpdate)
        {
            throw new InvalidOperationException("已有更新正在下载。");
        }

        _isDownloadingUpdate = true;
        UpdateButtonText = "下载中 0%";
        RaiseUpdateState();
        try
        {
            Directory.CreateDirectory(UpdateInstaller.DownloadDirectory);
            var destination = UpdateInstaller.DownloadPathFor(info);
            var lastPercent = -1;
            var reporter = new Progress<double>(value =>
            {
                var clamped = Math.Clamp(value, 0d, 1d);
                progress?.Report(clamped);
                var percent = (int)Math.Round(clamped * 100d);
                if (percent != lastPercent)
                {
                    lastPercent = percent;
                    UpdateButtonText = $"下载中 {percent}%";
                }
            });

            await _updateClient.DownloadAsync(info, destination, reporter);
            progress?.Report(1d);
            _isDownloadingUpdate = false;
            UpdateButtonText = "正在运行安装程序…";
            RaiseUpdateState();

            // Start the freshly downloaded installer; it waits for this process to exit, replaces
            // the installed executable and restarts the dashboard.
            UpdateInstaller.Launch(destination);
            _isExitingForUpdate = true;
        }
        finally
        {
            if (_isDownloadingUpdate)
            {
                _isDownloadingUpdate = false;
            }

            if (!_isExitingForUpdate)
            {
                UpdateButtonText = _availableUpdate is null ? "检查更新" : "发现新版本";
            }

            RaiseUpdateState();
        }
    }

    public void ExitForUpdate()
    {
        if (_isExitingForUpdate)
        {
            _exitApplication();
        }
    }

    private void RaiseUpdateState()
    {
        OnPropertyChanged(nameof(UpdateButtonText));
        OnPropertyChanged(nameof(IsUpdateAvailable));
        OnPropertyChanged(nameof(UpdateButtonShowsBadge));
        OnPropertyChanged(nameof(IsUpdating));
        CommandManager.InvalidateRequerySuggested();
    }

    // ------------------------------------------------------------------ helpers

    private void UpdateHeaderStatus()
    {
        if (!IsServiceRunning)
        {
            HeaderStatusText = "后台服务未运行";
            StatusPillBackground = Palette.PillRedBackground;
            StatusPillForeground = Palette.PillRedForeground;
            StatusPillDotBrush = Palette.PillRedDot;
        }
        else if (IsPaused)
        {
            HeaderStatusText = "后台运行中 · 注入已暂停";
            StatusPillBackground = Palette.PillAmberBackground;
            StatusPillForeground = Palette.PillAmberForeground;
            StatusPillDotBrush = Palette.PillAmberDot;
        }
        else
        {
            HeaderStatusText = "后台服务运行中";
            StatusPillBackground = Palette.PillGreenBackground;
            StatusPillForeground = Palette.PillGreenForeground;
            StatusPillDotBrush = Palette.PillGreenDot;
        }

        OnPropertyChanged(nameof(TrayTooltip));
    }

    private void OnTimerTick()
    {
        RefreshPairing();
        if (DateTime.Today != _statsDay)
        {
            _statsDay = DateTime.Today;
            ReloadStats();
        }
    }

    private void PostToUi(Action action)
    {
        if (_dispatcher.HasShutdownStarted || _dispatcher.HasShutdownFinished)
        {
            return;
        }

        try
        {
            _dispatcher.BeginInvoke(DispatcherPriority.DataBind, action);
        }
        catch (Exception)
        {
            // The dispatcher can be shutting down concurrently with a network callback.
        }
    }

    private bool Set<T>(ref T field, T value, [CallerMemberName] string? propertyName = null)
    {
        if (EqualityComparer<T>.Default.Equals(field, value))
        {
            return false;
        }

        field = value;
        OnPropertyChanged(propertyName);
        return true;
    }

    private void OnPropertyChanged([CallerMemberName] string? propertyName = null) =>
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propertyName));
}
