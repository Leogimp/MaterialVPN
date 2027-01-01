using System;
using System.ComponentModel;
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

namespace MaterialVpn;

public partial class MainWindow : Window
{
    public MainViewModel ViewModel { get; } = new();

    private readonly TrayIconService _tray = new();
    private bool _trayAnnounced;
    private bool _trayExit;

    public MainWindow()
    {
        InitializeComponent();
        DataContext = ViewModel;
        // never exceed the work area: the window is not resizable, so a fixed
        // 800px height would push the action bar off small laptop screens
        Height = Math.Min(Height, SystemParameters.WorkArea.Height);
        Closed += (_, _) =>
        {
            ViewModel.Shutdown();
            _tray.Dispose();
        };

        // close (X button, Alt+F4) parks the app in the tray; the VPN stays up.
        // A real exit only happens via the tray menu's Exit entry.
        Closing += OnWindowClosing;

        _tray.RestoreRequested += ShowFromTray;
        _tray.ToggleConnectRequested += () =>
        {
            if (ViewModel.ConnectCommand.CanExecute(null))
                ViewModel.ConnectCommand.Execute(null);
        };
        _tray.ExitRequested += ExitFromTray;
        ViewModel.PropertyChanged += OnViewModelPropertyChanged;
        // every time the window becomes visible/focused again (app start,
        // restored from tray, refocused) the one-time data-collection prompt
        // can pop up if it has been queued
        Activated += (_, _) => ViewModel.NotifyWindowShown();
        // Loaded fires exactly once per launch: quietly check GitHub for a new
        // release (if the Settings toggle is on). Tray restores don't re-run it.
        Loaded += async (_, _) => await ViewModel.RunStartupUpdateCheckAsync();

        _tray.UpdateState(ViewModel.IsBusy, ViewModel.IsConnected, ViewModel.HasError);
        _tray.Show();
    }

    // ----- tray lifecycle -----

    private void OnWindowClosing(object? sender, CancelEventArgs e)
    {
        if (_trayExit) return; // real exit: let the window close
        e.Cancel = true;
        MinimizeToTray();
    }

    private void MinimizeToTray()
    {
        ViewModel.SuspendUiWork();
        _tray.Show();
        if (!_trayAnnounced)
        {
            _trayAnnounced = true;
            _tray.ShowBalloon("Material VPN is still running",
                "The VPN connection stays active in the background. Use the tray icon to restore or exit.");
        }
        Hide();
    }

    public void ShowFromTray()
    {
        Show();
        if (WindowState == WindowState.Minimized) WindowState = WindowState.Normal;
        Activate();
        ViewModel.ResumeUiWork();
    }

    private void ExitFromTray()
    {
        _trayExit = true;
        ViewModel.Shutdown();
        _tray.Dispose();
        Application.Current.Shutdown();
    }

    private void OnViewModelPropertyChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is not (nameof(MainViewModel.IsConnected) or
            nameof(MainViewModel.IsBusy) or nameof(MainViewModel.HasError)))
            return;
        _tray.UpdateState(ViewModel.IsBusy, ViewModel.IsConnected, ViewModel.HasError);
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

    private void Tier_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton rb && rb.DataContext is PlanTier tier &&
            !ReferenceEquals(ViewModel.SelectedTier, tier))
            ViewModel.SelectedTier = tier;
    }

    private void Cycle_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton rb && rb.Content is string cycle)
            ViewModel.IsYearly = cycle.StartsWith("Yearly", StringComparison.Ordinal);
    }

    private void NodeList_MouseDoubleClick(object sender, System.Windows.Input.MouseButtonEventArgs e)
    {
        if (ViewModel.Selected != null && ViewModel.ConnectCommand.CanExecute(null))
            ViewModel.ConnectCommand.Execute(null);
    }

    // ----- orb shape morph (M3 expressive) -----

    private int _orbShapeIndex;
    private int _orbPrevShapeIndex;
    private double _lastSpinDir = 1;
    private int _orbMorphSeq;

    private void Orb_Loaded(object sender, RoutedEventArgs e)
    {
        // start on the circle, matching the previous fixed-circle design
        if (sender is System.Windows.Controls.Button orb &&
            orb.Template?.FindName("OrbShape", orb) is System.Windows.Shapes.Path shape)
        {
            _orbShapeIndex = 0;
            shape.Data = OrbShapes.All[0];
            ApplyOrbWeight(orb, 0);
        }
        // the edge curls stay hidden until the VPN is actually connected:
        // they draw out on connect and retract on disconnect
    }

    /// <summary>
    /// Applies the shape's display weight (cutout shapes render slightly larger
    /// so they feel the same visual weight as the plain convex shapes). The icon
    /// mirrors the weight so its proportion to the silhouette never changes.
    /// </summary>
    private static void ApplyOrbWeight(System.Windows.Controls.Button orb, int index)
    {
        double weight = OrbShapes.Weights[index];
        if (orb.Template?.FindName("OrbBase", orb) is System.Windows.Media.ScaleTransform orbBase)
        {
            orbBase.ScaleX = weight;
            orbBase.ScaleY = weight;
        }
        if (orb.Template?.FindName("IconBase", orb) is System.Windows.Media.ScaleTransform iconBase)
        {
            iconBase.ScaleX = weight;
            iconBase.ScaleY = weight;
        }
    }

    private void Orb_Click(object sender, RoutedEventArgs e)
    {
        if (sender is System.Windows.Controls.Button orb)
        {
            // Turning the VPN off replays the previous morph backwards: the orb
            // spins the opposite way and returns to the shape it came from,
            // instead of rolling a fresh random shape. The pre-click connection
            // state tells us which direction this press goes.
            bool turningOff = ViewModel.IsConnected || ViewModel.IsBusy;
            int next;
            double dir;
            if (turningOff)
            {
                next = _orbPrevShapeIndex != _orbShapeIndex
                    ? _orbPrevShapeIndex
                    : OrbShapes.NextIndex(_orbShapeIndex);
                dir = -_lastSpinDir;
            }
            else
            {
                _orbPrevShapeIndex = _orbShapeIndex;
                next = OrbShapes.NextIndex(_orbShapeIndex);
                dir = Random.Shared.Next(2) == 0 ? 1 : -1;
            }
            _lastSpinDir = dir;
            MorphOrb(orb, next, dir);
            if (turningOff) RetractCurls(); else RefreshCurls();
        }
    }

    // ----- random decorative edge curls -----

    /// <summary>
    /// Rebuilds both curl lines: each starts at its edge (left/right), follows a
    /// fresh random smooth route through the page and returns to that same edge.
    /// The route is a clamped Catmull-Rom spline through random points, converted
    /// to cubic beziers so it is continuously smooth.
    /// </summary>
    private void RefreshCurls()
    {
        if (OrbArea.ActualWidth < 50 || OrbArea.ActualHeight < 50) return;
        DrawCurl(CurlLeft, RandomCurl(OrbArea.ActualWidth, OrbArea.ActualHeight, fromLeft: true));
        DrawCurl(CurlRight, RandomCurl(OrbArea.ActualWidth, OrbArea.ActualHeight, fromLeft: false));
    }

    /// <summary>
    /// Assigns a fresh curl and animates it drawing itself from its start point
    /// (at the edge) to its end point, using the same sine ease-in-out speed
    /// curve and duration as the connect orb's spin, so both feel in sync.
    /// </summary>
    private void DrawCurl(System.Windows.Shapes.Path path, System.Windows.Media.Geometry geo)
    {
        double len = GeometryLength(geo);
        // dash units are multiples of the stroke thickness, so scale the length
        double dash = len / path.StrokeThickness;
        path.Data = geo;
        path.StrokeDashArray = new System.Windows.Media.DoubleCollection { dash, dash };
        path.StrokeDashOffset = dash;

        if (!SystemParameters.ClientAreaAnimation)
        {
            path.StrokeDashOffset = 0; // reduced motion: show fully drawn
            return;
        }

        path.BeginAnimation(System.Windows.Shapes.Path.StrokeDashOffsetProperty, null);
        var draw = new System.Windows.Media.Animation.DoubleAnimation(
            dash, 0, System.TimeSpan.FromSeconds(0.7))
        {
            EasingFunction = new System.Windows.Media.Animation.SineEase
            {
                EasingMode = System.Windows.Media.Animation.EasingMode.EaseInOut
            },
        };
        path.BeginAnimation(System.Windows.Shapes.Path.StrokeDashOffsetProperty, draw);
    }

    /// <summary>
    /// Polyline length of the geometry. Cubic/quadratic segments are sampled
    /// directly — GetFlattenedPathGeometry proved unreliable here (returned no
    /// enumerable segments for these figures).
    /// </summary>
    private static double GeometryLength(System.Windows.Media.Geometry g)
    {
        double len = 0;
        if (g is not System.Windows.Media.PathGeometry pg) return len;
        foreach (var fig in pg.Figures)
        {
            var prev = fig.StartPoint;
            foreach (var seg in fig.Segments)
            {
                switch (seg)
                {
                    case System.Windows.Media.LineSegment l:
                        len += PtDist(prev, l.Point);
                        prev = l.Point;
                        break;
                    case System.Windows.Media.PolyLineSegment pl:
                        foreach (var pt in pl.Points)
                        {
                            len += PtDist(prev, pt);
                            prev = pt;
                        }
                        break;
                    case System.Windows.Media.BezierSegment b:
                        for (int i = 1; i <= 16; i++)
                        {
                            double t = i / 16.0, mt = 1 - t;
                            var pt = new System.Windows.Point(
                                mt * mt * mt * prev.X + 3 * mt * mt * t * b.Point1.X + 3 * mt * t * t * b.Point2.X + t * t * t * b.Point3.X,
                                mt * mt * mt * prev.Y + 3 * mt * mt * t * b.Point1.Y + 3 * mt * t * t * b.Point2.Y + t * t * t * b.Point3.Y);
                            len += PtDist(prev, pt);
                            prev = pt;
                        }
                        break;
                    case System.Windows.Media.QuadraticBezierSegment q:
                        for (int i = 1; i <= 16; i++)
                        {
                            double t = i / 16.0, mt = 1 - t;
                            var pt = new System.Windows.Point(
                                mt * mt * prev.X + 2 * mt * t * q.Point1.X + t * t * q.Point2.X,
                                mt * mt * prev.Y + 2 * mt * t * q.Point1.Y + t * t * q.Point2.Y);
                            len += PtDist(prev, pt);
                            prev = pt;
                        }
                        break;
                }
            }
        }
        return len;
    }

    private static double PtDist(System.Windows.Point a, System.Windows.Point b) =>
        Math.Sqrt((a.X - b.X) * (a.X - b.X) + (a.Y - b.Y) * (a.Y - b.Y));

    /// <summary>
    /// Replays both curls backwards: the stroke retracts from its far end and
    /// slides back into the edge it came from, with the same sine speed curve
    /// and duration as the orb's reverse spin, then the geometry is cleared.
    /// </summary>
    private void RetractCurls()
    {
        RetractCurl(CurlLeft);
        RetractCurl(CurlRight);
    }

    private void RetractCurl(System.Windows.Shapes.Path path)
    {
        if (path.Data == null) return;
        if (path.StrokeDashArray is not System.Windows.Media.DoubleCollection arr || arr.Count == 0)
        {
            path.Data = null;
            return;
        }
        double dash = arr[0];
        if (!SystemParameters.ClientAreaAnimation)
        {
            path.Data = null; // reduced motion: no reverse animation
            return;
        }

        path.BeginAnimation(System.Windows.Shapes.Path.StrokeDashOffsetProperty, null);
        var retract = new System.Windows.Media.Animation.DoubleAnimation(
            0, dash, System.TimeSpan.FromSeconds(0.7))
        {
            EasingFunction = new System.Windows.Media.Animation.SineEase
            {
                EasingMode = System.Windows.Media.Animation.EasingMode.EaseInOut
            },
        };
        retract.Completed += (_, _) => path.Data = null;
        path.BeginAnimation(System.Windows.Shapes.Path.StrokeDashOffsetProperty, retract);
    }

    private static System.Windows.Media.Geometry RandomCurl(double width, double height, bool fromLeft)
    {
        var rnd = Random.Shared;
        double Rand(double min, double max) => min + rnd.NextDouble() * (max - min);

        // stay clear of the middle: the deepest reach is well under half the width
        double maxDepth = width * Rand(0.28, 0.42);

        // endpoints on the edge, in a random vertical order
        double y0 = Rand(0.12, 0.55) * height;
        double y1 = Rand(0.50, 0.88) * height;
        if (rnd.Next(2) == 0) (y0, y1) = (y1, y0);

        // 2-4 random bends: depth follows a sine arc out to maxDepth and back,
        // while the vertical position does a random walk — every press differs
        int bends = rnd.Next(2, 5);
        var pts = new List<System.Windows.Point> { new(0, y0) };
        double y = y0;
        for (int i = 1; i <= bends; i++)
        {
            double t = (double)i / (bends + 1);
            double depth = Math.Max(30, Math.Sin(t * Math.PI) * maxDepth * Rand(0.80, 1.0));
            y += Rand(-0.3, 0.3) * height;
            y = Math.Clamp(y, 0.08 * height, 0.92 * height);
            pts.Add(new System.Windows.Point(depth, y));
        }
        pts.Add(new System.Windows.Point(0, y1));

        if (!fromLeft)
        {
            for (int i = 0; i < pts.Count; i++)
                pts[i] = new System.Windows.Point(width - pts[i].X, pts[i].Y);
        }

        return SmoothSpline(pts);
    }

    /// <summary>Clamped Catmull-Rom spline through the points, as cubic beziers.</summary>
    private static System.Windows.Media.Geometry SmoothSpline(IReadOnlyList<System.Windows.Point> pts)
    {
        System.Windows.Point P(int i) => pts[Math.Clamp(i, 0, pts.Count - 1)];
        var fig = new System.Windows.Media.PathFigure { StartPoint = pts[0], IsClosed = false, IsFilled = false };
        for (int i = 0; i < pts.Count - 1; i++)
        {
            var c1 = new System.Windows.Point(P(i).X + (P(i + 1).X - P(i - 1).X) / 6, P(i).Y + (P(i + 1).Y - P(i - 1).Y) / 6);
            var c2 = new System.Windows.Point(P(i + 1).X - (P(i + 2).X - P(i).X) / 6, P(i + 1).Y - (P(i + 2).Y - P(i).Y) / 6);
            fig.Segments.Add(new System.Windows.Media.BezierSegment(c1, c2, P(i + 1), true));
        }
        var geo = new System.Windows.Media.PathGeometry(new[] { fig });
        geo.Freeze();
        return geo;
    }

    /// <summary>
    /// Spins the orb a full revolution (M3 emphasized easing) with a springy scale
    /// pulse, and swaps in the new shape at the pulse minimum so the change reads as
    /// one continuous spin. Honors the system "animate controls" (reduced motion)
    /// setting by swapping instantly. Re-clicks restart the morph from the current
    /// rotation instead of snapping back to 0°.
    /// </summary>
    private void MorphOrb(System.Windows.Controls.Button orb, int next, double dir)
    {
        var shape = orb.Template?.FindName("OrbShape", orb) as System.Windows.Shapes.Path;
        var rotate = orb.Template?.FindName("OrbRotate", orb) as System.Windows.Media.RotateTransform;
        var scale = orb.Template?.FindName("OrbScale", orb) as System.Windows.Media.ScaleTransform;

        if (shape == null || !SystemParameters.ClientAreaAnimation || rotate == null || scale == null)
        {
            _orbShapeIndex = next;
            if (shape != null) shape.Data = OrbShapes.All[next];
            ApplyOrbWeight(orb, next);
            return;
        }

        int seq = ++_orbMorphSeq;
        _orbShapeIndex = next;

        // M3 duration scale: extra-long1 (700 ms) for a deliberate, expressive morph
        const double duration = 0.7;

        rotate.BeginAnimation(System.Windows.Media.RotateTransform.AngleProperty, null);
        scale.BeginAnimation(System.Windows.Media.ScaleTransform.ScaleXProperty, null);
        scale.BeginAnimation(System.Windows.Media.ScaleTransform.ScaleYProperty, null);

        // spin direction is chosen by the caller: random when connecting,
        // the exact opposite of the last spin when disconnecting (replay)
        double from = rotate.Angle; // current (possibly mid-animation) angle

        // Sine ease-in-out: starts from rest, peak speed exactly at the center,
        // glides to rest — the spin reads as one smooth accelerate/decelerate arc
        var spin = new System.Windows.Media.Animation.DoubleAnimation(
            from, from + 360 * dir, System.TimeSpan.FromSeconds(duration))
        {
            EasingFunction = new System.Windows.Media.Animation.SineEase
            {
                EasingMode = System.Windows.Media.Animation.EasingMode.EaseInOut
            },
        };
        rotate.BeginAnimation(System.Windows.Media.RotateTransform.AngleProperty, spin);

        // spring-like pulse that mirrors the spin's speed profile: every segment
        // eases in and out, so the size also starts slow, moves fastest mid-morph
        // (while the orb is smallest and the geometry swaps) and settles slowly
        double start = scale.ScaleX; // current animated scale
        var pulse = new System.Windows.Media.Animation.DoubleAnimationUsingKeyFrames
        {
            Duration = new System.Windows.Duration(System.TimeSpan.FromSeconds(duration)),
        };
        pulse.KeyFrames.Add(new System.Windows.Media.Animation.EasingDoubleKeyFrame(start, System.TimeSpan.Zero));
        pulse.KeyFrames.Add(new System.Windows.Media.Animation.EasingDoubleKeyFrame(0.68,
            System.Windows.Media.Animation.KeyTime.FromTimeSpan(System.TimeSpan.FromSeconds(duration * 0.45)))
        {
            EasingFunction = new System.Windows.Media.Animation.QuadraticEase
            {
                EasingMode = System.Windows.Media.Animation.EasingMode.EaseInOut
            },
        });
        pulse.KeyFrames.Add(new System.Windows.Media.Animation.EasingDoubleKeyFrame(1.06,
            System.Windows.Media.Animation.KeyTime.FromTimeSpan(System.TimeSpan.FromSeconds(duration * 0.8)))
        {
            EasingFunction = new System.Windows.Media.Animation.QuadraticEase
            {
                EasingMode = System.Windows.Media.Animation.EasingMode.EaseInOut
            },
        });
        pulse.KeyFrames.Add(new System.Windows.Media.Animation.EasingDoubleKeyFrame(1.0,
            System.Windows.Media.Animation.KeyTime.FromTimeSpan(System.TimeSpan.FromSeconds(duration)))
        {
            EasingFunction = new System.Windows.Media.Animation.QuadraticEase
            {
                EasingMode = System.Windows.Media.Animation.EasingMode.EaseInOut
            },
        });
        scale.BeginAnimation(System.Windows.Media.ScaleTransform.ScaleXProperty, pulse);
        scale.BeginAnimation(System.Windows.Media.ScaleTransform.ScaleYProperty, pulse.Clone());

        // the icon rides the exact same pulse so its proportion to the silhouette
        // stays constant through the morph (it never rotates, staying upright)
        if (orb.Template.FindName("IconScale", orb) is System.Windows.Media.ScaleTransform iconScale)
        {
            iconScale.BeginAnimation(System.Windows.Media.ScaleTransform.ScaleXProperty, null);
            iconScale.BeginAnimation(System.Windows.Media.ScaleTransform.ScaleYProperty, null);

            var iconPulse = pulse.Clone();
            // rebase the first keyframe onto the icon's own current scale
            if (iconPulse.KeyFrames.Count > 0)
                iconPulse.KeyFrames[0].Value = iconScale.ScaleX;
            iconScale.BeginAnimation(System.Windows.Media.ScaleTransform.ScaleXProperty, iconPulse);
            iconScale.BeginAnimation(System.Windows.Media.ScaleTransform.ScaleYProperty, iconPulse.Clone());
        }

        // geometry swap is not animatable: swap while the orb is at its smallest
        var swapTimer = new System.Windows.Threading.DispatcherTimer
        {
            Interval = System.TimeSpan.FromSeconds(duration * 0.45),
        };
        swapTimer.Tick += (_, _) =>
        {
            swapTimer.Stop();
            if (seq != _orbMorphSeq) return; // a newer press already took over
            shape.Data = OrbShapes.All[next];
            ApplyOrbWeight(orb, next);
        };
        swapTimer.Start();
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
        if (ViewModel.IsPurchaseOpen)
        {
            if (e.Key == Key.Escape)
            {
                ViewModel.CancelPurchaseCommand.Execute(null);
                e.Handled = true;
            }
            return;
        }
        if (ViewModel.IsTelemetryPromptOpen)
        {
            // Escape counts as declining the data-collection prompt
            if (e.Key == Key.Escape)
            {
                ViewModel.DeclineTelemetryCommand.Execute(null);
                e.Handled = true;
            }
            return;
        }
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
