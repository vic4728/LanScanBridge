using System;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;
using LanScanBridge.Core;

namespace LanScanBridge.App;

/// <summary>
/// Themed modal dialog used by the PC updater. In "available" mode it shows the release notes with
/// a blue "更新" button and a red "取消" button; clicking "更新" switches to a green progress bar
/// with a percentage and automatically launches the verified installer when the download finishes.
/// </summary>
public partial class UpdateDialog : Window
{
    private static readonly Brush SuccessTextBrush = new SolidColorBrush(Color.FromRgb(0x6E, 0xE7, 0xB7));
    private static readonly Brush ErrorTextBrush = new SolidColorBrush(Color.FromRgb(0xFC, 0xA5, 0xA5));

    private readonly UpdateInfo? _info;
    private readonly Func<UpdateInfo, IProgress<double>, Task>? _applyAsync;
    private readonly bool _noticeOnly;

    private bool _busy;
    private bool _failed;
    private bool _canClose;

    /// <summary>True when the update was downloaded and the installer has been launched.</summary>
    public bool ApplyCompleted { get; private set; }

    /// <summary>Constructor used by the XAML designer only.</summary>
    public UpdateDialog()
    {
        InitializeComponent();
    }

    public UpdateDialog(UpdateInfo info, string currentVersion, Func<UpdateInfo, IProgress<double>, Task> applyAsync)
        : this()
    {
        _info = info ?? throw new ArgumentNullException(nameof(info));
        _applyAsync = applyAsync ?? throw new ArgumentNullException(nameof(applyAsync));

        TitleText.Text = $"发现新版本 v{info.Version}";
        var sizeText = info.Size > 0 ? $"{info.Size / 1024d / 1024d:F1} MB" : "大小未知";
        SubtitleText.Text = $"当前版本 v{currentVersion} · 升级包大小 {sizeText}";
        NotesText.Text = string.IsNullOrWhiteSpace(info.Notes) ? "（无更新说明）" : info.Notes.Trim();
        ConfirmButton.Content = "更新";
        CancelButton.Content = "取消";
        WireWindowEvents();
    }

    private UpdateDialog(string title, string message, bool isError)
        : this()
    {
        _noticeOnly = true;
        TitleText.Text = title;
        SubtitleText.Visibility = Visibility.Collapsed;
        NotesPanel.Visibility = Visibility.Collapsed;
        NoticeText.Text = message;
        NoticeText.Visibility = Visibility.Visible;
        IconGlyph.Text = isError ? "!" : "✓";
        IconGlyph.Foreground = isError ? ErrorTextBrush : SuccessTextBrush;
        IconBadge.Background = isError
            ? new SolidColorBrush(Color.FromRgb(0x3A, 0x1A, 0x22))
            : new SolidColorBrush(Color.FromRgb(0x0F, 0x2E, 0x26));
        CancelButton.Visibility = Visibility.Collapsed;
        ConfirmButton.Content = isError ? "关闭" : "确定";
        ConfirmButton.Style = (Style)FindResource(isError ? "RedButton" : "BlueButton");
        ConfirmButton.Margin = new Thickness(0);
        WireWindowEvents();
    }

    /// <summary>Shows a themed notice dialog (already up to date or update failure).</summary>
    public static void ShowNotice(Window owner, string title, string message, bool isError)
    {
        var dialog = new UpdateDialog(title, message, isError)
        {
            Owner = owner,
        };
        dialog.ShowDialog();
    }

    private void WireWindowEvents()
    {
        MouseLeftButtonDown += OnWindowMouseLeftButtonDown;
        PreviewKeyDown += OnPreviewKeyDown;
    }

    private void OnWindowMouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (e.ButtonState != MouseButtonState.Pressed || _busy)
        {
            return;
        }

        try
        {
            DragMove();
        }
        catch (InvalidOperationException)
        {
        }
    }

    private void OnPreviewKeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Escape && !_busy)
        {
            _canClose = true;
            Close();
        }
    }

    protected override void OnClosing(System.ComponentModel.CancelEventArgs e)
    {
        if (!_canClose)
        {
            e.Cancel = true;
            return;
        }

        base.OnClosing(e);
    }

    private void OnCancelClick(object sender, RoutedEventArgs e)
    {
        if (_busy)
        {
            return;
        }

        _canClose = true;
        Close();
    }

    private async void OnConfirmClick(object sender, RoutedEventArgs e)
    {
        if (_noticeOnly || _failed)
        {
            _canClose = true;
            Close();
            return;
        }

        if (_busy || _info is null || _applyAsync is null)
        {
            return;
        }

        _busy = true;
        ConfirmButton.IsEnabled = false;
        CancelButton.IsEnabled = false;
        ButtonRow.Visibility = Visibility.Collapsed;
        NotesPanel.Visibility = Visibility.Collapsed;
        NoticeText.Visibility = Visibility.Collapsed;
        DownloadPanel.Visibility = Visibility.Visible;
        DownloadTitle.Text = $"正在下载 v{_info.Version}…";
        DownloadHint.Text = "下载完成后将自动校验 SHA-256 并运行安装程序，请勿关闭窗口。";
        DownloadProgress.Value = 0;
        PercentText.Text = "0%";

        var progress = new Progress<double>(value =>
        {
            var percent = (int)Math.Round(Math.Clamp(value, 0d, 1d) * 100d);
            DownloadProgress.Value = percent;
            PercentText.Text = $"{percent}%";
        });

        try
        {
            await _applyAsync(_info, progress);
            DownloadProgress.Value = 100;
            PercentText.Text = "100%";
            DownloadTitle.Text = "下载完成，正在自动运行安装程序…";
            DownloadHint.Text = "安装程序启动后当前窗口会自动关闭，请稍候。";
            ApplyCompleted = true;
            await Task.Delay(450);
            _canClose = true;
            Close();
        }
        catch (Exception ex)
        {
            _failed = true;
            _busy = false;
            DownloadPanel.Visibility = Visibility.Collapsed;
            NoticeText.Text = "下载或运行安装程序失败：" + ex.Message;
            NoticeText.Foreground = ErrorTextBrush;
            NoticeText.Visibility = Visibility.Visible;
            ButtonRow.Visibility = Visibility.Visible;
            CancelButton.Visibility = Visibility.Collapsed;
            ConfirmButton.Content = "关闭";
            ConfirmButton.Style = (Style)FindResource("RedButton");
            ConfirmButton.Margin = new Thickness(0);
            ConfirmButton.IsEnabled = true;
        }
    }
}
