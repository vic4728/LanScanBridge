using System.ComponentModel;
using System.Windows;
using LanScanBridge.App.Services;
using LanScanBridge.App.ViewModels;
using LanScanBridge.Core;

namespace LanScanBridge.App;

public partial class MainWindow : Window
{
    private MainViewModel? _viewModel;

    public MainWindow()
    {
        InitializeComponent();
        SourceInitialized += (_, _) => NativeMethods.UseDarkTitleBar(this);
        Closing += OnClosing;
        DataContextChanged += OnDataContextChanged;
    }

    private void OnDataContextChanged(object sender, DependencyPropertyChangedEventArgs e)
    {
        if (_viewModel is not null)
        {
            _viewModel.UpdateAvailableDialogRequested -= OnUpdateAvailableDialogRequested;
            _viewModel.UpdateNoticeRequested -= OnUpdateNoticeRequested;
        }

        _viewModel = e.NewValue as MainViewModel;
        if (_viewModel is not null)
        {
            _viewModel.UpdateAvailableDialogRequested += OnUpdateAvailableDialogRequested;
            _viewModel.UpdateNoticeRequested += OnUpdateNoticeRequested;
        }
    }

    private void OnUpdateAvailableDialogRequested(UpdateInfo info)
    {
        var viewModel = _viewModel;
        if (viewModel is null)
        {
            return;
        }

        var dialog = new UpdateDialog(
            info,
            AppInfo.Version,
            (update, progress) => viewModel.DownloadAndApplyUpdateAsync(update, progress))
        {
            Owner = this,
        };
        dialog.ShowDialog();

        if (dialog.ApplyCompleted)
        {
            viewModel.ExitForUpdate();
        }
    }

    private void OnUpdateNoticeRequested(string title, string message, bool isError)
    {
        UpdateDialog.ShowNotice(this, title, message, isError);
    }

    private void OnClosing(object? sender, CancelEventArgs e)
    {
        if (Application.Current is App app && !app.IsShuttingDown)
        {
            // Closing the dashboard must never stop the background scanner service.
            e.Cancel = true;
            Hide();
            app.NotifyDashboardHidden();
        }
    }
}
