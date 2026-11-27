using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using Microsoft.Win32;
using VpnQr;

namespace VpnApp;

public partial class MainWindow : Window
{
    public MainViewModel ViewModel { get; } = new();
    public MainWindow()
    {
        InitializeComponent();
        DataContext = ViewModel;
        // never exceed the work area: the window is not resizable, so a fixed
        // 800px height would push the action bar off small laptop screens
        Height = Math.Min(Height, SystemParameters.WorkArea.Height);
        Closed += (_, _) => ViewModel.Shutdown();
    }

    private void Group_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton rb && rb.DataContext is NodeTab tab)
            ViewModel.SelectedTab = tab;
    }

    private void Stack_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton rb && rb.Content is string stack)
            ViewModel.SelectedStack = stack;
    }

    private void Nav_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton rb && rb.CommandParameter is string index)
            ViewModel.SelectedPageIndex = int.Parse(index);
    }

    private void NodeList_MouseDoubleClick(object sender, System.Windows.Input.MouseButtonEventArgs e)
    {
        if (ViewModel.Selected != null && ViewModel.ConnectCommand.CanExecute(null))
            ViewModel.ConnectCommand.Execute(null);
    }

    private void TabScroll_PreviewMouseWheel(object sender, System.Windows.Input.MouseWheelEventArgs e)
    {
        if (sender is ScrollViewer sv && sv.ScrollableWidth > 0)
        {
            sv.ScrollToHorizontalOffset(sv.HorizontalOffset - e.Delta);
            e.Handled = true;
        }
    }

    private void Minimize_Click(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;

    private void Close_Click(object sender, RoutedEventArgs e) => Close();

    // ----- add config panel -----

    private void AddOverlay_IsVisibleChanged(object sender, DependencyPropertyChangedEventArgs e)
    {
        if (e.NewValue is true)
            Dispatcher.BeginInvoke(() => { AddInputBox.Focus(); AddInputBox.SelectAll(); });
        else
            Dispatcher.BeginInvoke(() => AddBarButton.Focus());
    }

    private void Window_PreviewKeyDown(object sender, KeyEventArgs e)
    {
        if (!ViewModel.IsAddOpen) return;
        if (e.Key == Key.Escape)
        {
            ViewModel.CloseAddCommand.Execute(null);
            e.Handled = true;
        }
        else if (e.Key == Key.Enter && AddInputBox.IsKeyboardFocusWithin)
        {
            // confirm only while the input box is focused; a focused button
            // (e.g. Cancel) keeps its standard Enter activation
            if (ViewModel.ConfirmAddCommand.CanExecute(null))
                ViewModel.ConfirmAddCommand.Execute(null);
            else
                ViewModel.SetAddMessage("Paste a vless://, ss:// or http(s):// link first", isError: true);
            e.Handled = true;
        }
        else if (e.Key == Key.Enter && AddOverlay.IsKeyboardFocusWithin &&
                 Keyboard.FocusedElement is not System.Windows.Controls.Button { IsEnabled: true })
        {
            // Enter pressed somewhere non-interactive in the overlay: explain what's missing
            ViewModel.SetAddMessage("Paste a vless://, ss:// or http(s):// link first", isError: true);
            e.Handled = true;
        }
    }

    private bool _scanInFlight;
    private CancellationTokenSource? _scanCts;

    private async void ScanQr_Click(object sender, RoutedEventArgs e)
    {
        if (_scanInFlight) return;
        _scanInFlight = true;
        var scanButton = sender as System.Windows.Controls.Button;
        if (scanButton != null) scanButton.IsEnabled = false;
        // announce on the overlay's live region so screen readers hear why the app disappears
        ViewModel.SetAddMessage("Scanning your screen for a QR code…");
        _scanCts = new CancellationTokenSource();
        var cts = _scanCts;
        var toast = CreateScanToast();
        // clicking the toast cancels the scan
        toast.MouseLeftButtonDown += (_, _) => cts.Cancel();
        // hide the main window so it doesn't cover the QR code on screen;
        // the toast explains why the app disappeared
        Visibility = Visibility.Hidden;
        toast.Show();
        try
        {
            await Task.Delay(250);
            string? text = null;
            var left = (int)SystemParameters.VirtualScreenLeft;
            var top = (int)SystemParameters.VirtualScreenTop;
            var width = (int)SystemParameters.VirtualScreenWidth;
            var height = (int)SystemParameters.VirtualScreenHeight;

            using var bmp = new Bitmap(width, height, PixelFormat.Format32bppArgb);
            using (var g = Graphics.FromImage(bmp))
            {
                g.CopyFromScreen(left, top, 0, 0, new System.Drawing.Size(width, height));
            }
            if (cts.IsCancellationRequested)
            {
                ViewModel.SetAddMessage("Scan cancelled");
                return;
            }
            text = QrDecoder.DecodeBitmap(bmp);

            if (string.IsNullOrEmpty(text))
            {
                ViewModel.SetAddMessage("No QR code found on screen", isError: true);
                return;
            }
            ViewModel.AddInput = text;
            ViewModel.SetAddMessage("QR code scanned");
        }
        catch (Exception ex)
        {
            ViewModel.SetAddMessage("QR scan failed: " + ex.Message, isError: true);
        }
        finally
        {
            toast.Close();
            Visibility = Visibility.Visible;
            _scanInFlight = false;
            _scanCts?.Dispose();
            _scanCts = null;
            if (scanButton != null) scanButton.IsEnabled = true;
            await Dispatcher.BeginInvoke(() => { AddInputBox.Focus(); AddInputBox.SelectAll(); });
        }
    }

    /// <summary>Small always-on-top hint shown while the main window is hidden for a screen scan.</summary>
    private static Window CreateScanToast()
    {
        var toast = new Window
        {
            Width = 320,
            SizeToContent = SizeToContent.Height,
            WindowStyle = WindowStyle.None,
            ResizeMode = ResizeMode.NoResize,
            AllowsTransparency = true,
            ShowInTaskbar = false,
            ShowActivated = false,
            Topmost = true,
            Background = System.Windows.Media.Brushes.Transparent,
            Content = new System.Windows.Controls.Border
            {
                Background = new System.Windows.Media.SolidColorBrush(
                    System.Windows.Media.Color.FromRgb(0x2B, 0x29, 0x30)),
                CornerRadius = new System.Windows.CornerRadius(14),
                Padding = new Thickness(16, 12, 16, 12),
                Child = new System.Windows.Controls.TextBlock
                {
                    Text = "Scanning your screen for a QR code… (click to cancel)",
                    FontSize = 12.5,
                    Foreground = new System.Windows.Media.SolidColorBrush(
                        System.Windows.Media.Color.FromRgb(0xE6, 0xE1, 0xE3)),
                    TextAlignment = System.Windows.TextAlignment.Center
                }
            }
        };
        System.Windows.Automation.AutomationProperties.SetName(toast, "Scanning your screen for a QR code");
        var left = SystemParameters.VirtualScreenLeft;
        var top = SystemParameters.VirtualScreenTop;
        var width = SystemParameters.VirtualScreenWidth;
        var height = SystemParameters.VirtualScreenHeight;
        toast.Left = left + (width - toast.Width) / 2;
        toast.Top = top + height - 110;
        return toast;
    }

    private static bool IsSupportedLink(string text)
    {
        return text.StartsWith("vless://", StringComparison.OrdinalIgnoreCase) ||
               text.StartsWith("ss://", StringComparison.OrdinalIgnoreCase) ||
               text.StartsWith("http://", StringComparison.OrdinalIgnoreCase) ||
               text.StartsWith("https://", StringComparison.OrdinalIgnoreCase);
    }

    private void ImportFile_Click(object sender, RoutedEventArgs e)
    {
        ViewModel.SetAddMessage("");
        var dlg = new OpenFileDialog
        {
            Title = "Import config",
            Filter = "Config files (*.txt;*.conf;*.json)|*.txt;*.conf;*.json|All files (*.*)|*.*"
        };
        if (dlg.ShowDialog(this) != true) return;
        try
        {
            var text = File.ReadAllText(dlg.FileName);
            // import the first line that actually contains a supported link
            var link = text.Split(new[] { "\r\n", "\r", "\n" }, StringSplitOptions.RemoveEmptyEntries)
                           .Select(l => l.Trim())
                           .FirstOrDefault(IsSupportedLink);
            if (link == null)
            {
                ViewModel.SetAddMessage("The file doesn't contain a vless://, ss:// or http(s):// link", isError: true);
                return;
            }
            ViewModel.AddInput = link;
            ViewModel.SetAddMessage("Imported from file: " + Path.GetFileName(dlg.FileName));
            // move focus to the input so Enter confirms instead of re-opening the dialog
            Dispatcher.BeginInvoke(() => { AddInputBox.Focus(); AddInputBox.SelectAll(); });
        }
        catch (Exception ex)
        {
            ViewModel.SetAddMessage("Import failed: " + ex.Message, isError: true);
        }
    }

    private void ImportClipboard_Click(object sender, RoutedEventArgs e)
    {
        ViewModel.SetAddMessage("");
        try
        {
            var clipboard = Clipboard.GetText();
            // import the first line that actually contains a supported link,
            // validated up-front like the file import
            var link = clipboard.Split(new[] { "\r\n", "\r", "\n" }, StringSplitOptions.RemoveEmptyEntries)
                                .Select(l => l.Trim())
                                .FirstOrDefault(IsSupportedLink);
            if (link == null)
            {
                ViewModel.SetAddMessage("Clipboard doesn't contain a vless://, ss:// or http(s):// link", isError: true);
                return;
            }
            ViewModel.AddInput = link;
            AddInputBox.Focus();
            AddInputBox.SelectAll();
            ViewModel.SetAddMessage("Imported from clipboard");
        }
        catch (Exception ex)
        {
            ViewModel.SetAddMessage("Import failed: " + ex.Message, isError: true);
        }
    }
}
