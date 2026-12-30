using System.ComponentModel;
using System.Windows;
using LanScanBridge.App.Services;

namespace LanScanBridge.App;

public partial class MainWindow : Window
{
    public MainWindow()
    {
        InitializeComponent();
        SourceInitialized += (_, _) => NativeMethods.UseDarkTitleBar(this);
        Closing += OnClosing;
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
