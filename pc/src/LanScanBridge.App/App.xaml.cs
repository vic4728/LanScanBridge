using System;
using System.ComponentModel;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using LanScanBridge.App.Services;
using LanScanBridge.App.ViewModels;
using LanScanBridge.Core;

namespace LanScanBridge.App;

/// <summary>
/// Application entry point. The PC side runs as a background tray process: no window is shown
/// on startup. The dashboard is created lazily from the tray icon or with the --show argument.
/// </summary>
public partial class App : Application
{
    private const string SingleInstanceMutexName = @"Local\LanScanBridge.SingleInstance";
    private const string ShowDashboardEventName = @"Local\LanScanBridge.ShowDashboard";

    private Mutex? _instanceMutex;
    private EventWaitHandle? _showEvent;
    private CancellationTokenSource? _showListenerCts;

    private BridgeRepository? _repository;
    private BridgeServer? _server;
    private ForegroundWindowTracker? _tracker;
    private WindowsKeyboardInjector? _injector;
    private MainViewModel? _viewModel;
    private TrayIconService? _tray;
    private MainWindow? _window;

    private bool _hiddenBalloonShown;

    public bool IsShuttingDown { get; private set; }

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);

        // Upgrade hand-off: the freshly downloaded executable replaces the installed one and restarts it.
        if (UpdateInstaller.TryGetApplyRequest(e.Args, out var waitingProcessId, out var updateTargetPath))
        {
            IsShuttingDown = true;
            UpdateInstaller.ApplyAndRestart(waitingProcessId, updateTargetPath);
            Shutdown();
            return;
        }

        if (!AcquireSingleInstance())
        {
            SignalExistingInstanceToShow();
            IsShuttingDown = true;
            Shutdown();
            return;
        }

        StartShowRequestListener();

        try
        {
            InitializeServices();
        }
        catch (Exception ex)
        {
            MessageBox.Show(
                "LanScan Bridge 启动失败：\n" + ex.Message,
                "LanScan Bridge",
                MessageBoxButton.OK,
                MessageBoxImage.Error);
            RequestExit();
            return;
        }

        if (e.Args.Any(arg => string.Equals(arg, "--show", StringComparison.OrdinalIgnoreCase)))
        {
            ShowDashboard();
        }
    }

    private bool AcquireSingleInstance()
    {
        _instanceMutex = new Mutex(initiallyOwned: true, SingleInstanceMutexName, out var createdNew);
        if (createdNew)
        {
            return true;
        }

        // The named mutex may be a leftover from a crashed process (abandoned). Try to take it.
        try
        {
            if (_instanceMutex.WaitOne(0, exitContext: false))
            {
                return true;
            }
        }
        catch (AbandonedMutexException)
        {
            return true;
        }

        _instanceMutex.Dispose();
        _instanceMutex = null;
        return false;
    }

    private void SignalExistingInstanceToShow()
    {
        try
        {
            using var showEvent = EventWaitHandle.OpenExisting(ShowDashboardEventName);
            showEvent.Set();
        }
        catch (Exception)
        {
            // No listener (e.g. the other process is still starting); nothing else to do.
        }
    }

    private void StartShowRequestListener()
    {
        _showEvent = new EventWaitHandle(false, EventResetMode.AutoReset, ShowDashboardEventName);
        _showListenerCts = new CancellationTokenSource();
        var token = _showListenerCts.Token;
        var showEvent = _showEvent;

        _ = Task.Run(() =>
        {
            while (!token.IsCancellationRequested)
            {
                try
                {
                    if (!showEvent.WaitOne(250))
                    {
                        continue;
                    }
                }
                catch (Exception)
                {
                    break;
                }

                Dispatcher.BeginInvoke(DispatcherPriority.Normal, new Action(ShowDashboard));
            }
        });
    }

    private void InitializeServices()
    {
        _repository = new BridgeRepository(BridgeRepository.DefaultDbPath);
        _repository.Initialize();
        var instanceId = _repository.GetOrCreateInstanceId();

        _tracker = new ForegroundWindowTracker();
        _tracker.Start();

        _injector = new WindowsKeyboardInjector(_tracker);
        var coordinator = new ScanCoordinator(_repository, _injector);
        _server = new BridgeServer(
            _repository,
            coordinator,
            new BridgeOptions
            {
                ServerName = Environment.MachineName,
                InstanceId = instanceId,
            });

        _viewModel = new MainViewModel(_repository, _server, _injector, HideDashboard, RequestExit);
        _viewModel.PairingRequestedFromPhone += OnPairingRequested;
        _viewModel.PhoneConnected += OnPhoneConnected;
        _viewModel.PropertyChanged += OnViewModelPropertyChanged;

        _tray = new TrayIconService(() => _viewModel?.IsPaused ?? false);
        _tray.OpenRequested += ShowDashboard;
        _tray.CopyCodeRequested += CopyPairingCodeFromTray;
        _tray.TogglePauseRequested += TogglePauseFromTray;
        _tray.ExitRequested += RequestExit;

        UpdateTray();

        if (_viewModel.HasServiceError)
        {
            _tray.ShowBalloon("LanScan Bridge 启动失败", _viewModel.ServiceError, warning: true);
            ShowDashboard();
        }
        else
        {
            _tray.ShowBalloon(
                "LanScan Bridge 已在后台运行",
                "手机连接同一 Wi-Fi 后会自动发现本机。双击托盘图标或右键选择「打开控制面板」查看配对码。");
        }
    }

    public void ShowDashboard()
    {
        if (IsShuttingDown || _viewModel is null)
        {
            return;
        }

        if (_window is null)
        {
            _window = new MainWindow
            {
                DataContext = _viewModel,
            };

            try
            {
                var source = BrandIcon.CreateWindowIcon();
                if (source is not null)
                {
                    _window.Icon = source;
                }
            }
            catch (Exception)
            {
                // The window icon is cosmetic.
            }
        }

        if (!_window.IsVisible)
        {
            _window.Show();
        }

        if (_window.WindowState == WindowState.Minimized)
        {
            _window.WindowState = WindowState.Normal;
        }

        _window.Activate();
        _window.Topmost = true;
        _window.Topmost = false;
        _window.Focus();
    }

    public void HideDashboard()
    {
        _window?.Hide();
    }

    public void NotifyDashboardHidden()
    {
        if (_hiddenBalloonShown || _tray is null)
        {
            return;
        }

        _hiddenBalloonShown = true;
        _tray.ShowBalloon(
            "LanScan Bridge 仍在后台运行",
            "关闭控制面板不会停止服务，手机扫描会继续输入到焦点窗口。双击托盘图标可重新打开。");
    }

    public void RequestExit()
    {
        if (IsShuttingDown)
        {
            return;
        }

        IsShuttingDown = true;
        Shutdown();
    }

    private void OnPairingRequested(string deviceName)
    {
        _tray?.ShowBalloon(
            "手机请求配对",
            $"「{deviceName}」正在请求连接。打开控制面板查看 6 位配对码。");
    }

    private void OnPhoneConnected(ConnectedClient client)
    {
        _tray?.ShowBalloon(
            "手机已连接 · 扫码枪已就绪",
            $"「{client.DeviceName}」已连接，USB 扫码枪模拟已就绪，可直接开始扫码。");
    }

    private void OnViewModelPropertyChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(MainViewModel.TrayTooltip)
            or nameof(MainViewModel.IsPaused)
            or nameof(MainViewModel.IsPhoneConnected))
        {
            UpdateTray();
        }
    }

    private void UpdateTray()
    {
        if (_tray is null || _viewModel is null)
        {
            return;
        }

        _tray.Update(_viewModel.IsPhoneConnected, _viewModel.IsPaused, _viewModel.TrayTooltip);
    }

    private void CopyPairingCodeFromTray()
    {
        if (_viewModel is null)
        {
            return;
        }

        if (!_viewModel.IsServiceRunning)
        {
            _tray?.ShowBalloon("后台服务未运行", "请打开控制面板并重试启动后台服务。", warning: true);
            return;
        }

        try
        {
            var code = _server!.Pairing.GetSnapshot().Code;
            Clipboard.SetText(code);
            _tray?.ShowBalloon("配对码已复制", $"当前配对码 {code[..3]} {code[3..]}，请在 5 分钟内完成配对。");
        }
        catch (Exception ex)
        {
            _tray?.ShowBalloon("复制失败", ex.Message, warning: true);
        }
    }

    private void TogglePauseFromTray()
    {
        if (_viewModel is not null)
        {
            _viewModel.IsPaused = !_viewModel.IsPaused;
        }
    }

    protected override void OnSessionEnding(SessionEndingCancelEventArgs e)
    {
        IsShuttingDown = true;
        base.OnSessionEnding(e);
    }

    protected override void OnExit(ExitEventArgs e)
    {
        IsShuttingDown = true;

        try
        {
            _showListenerCts?.Cancel();
        }
        catch (Exception)
        {
        }

        try
        {
            _tray?.Dispose();
        }
        catch (Exception)
        {
        }

        try
        {
            _server?.StopAsync().GetAwaiter().GetResult();
        }
        catch (Exception)
        {
        }

        try
        {
            _tracker?.Stop();
        }
        catch (Exception)
        {
        }

        _showEvent?.Dispose();
        _showListenerCts?.Dispose();

        if (_instanceMutex is not null)
        {
            try
            {
                _instanceMutex.ReleaseMutex();
            }
            catch (Exception)
            {
            }

            _instanceMutex.Dispose();
            _instanceMutex = null;
        }

        base.OnExit(e);
    }
}
