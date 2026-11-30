using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;
using System.Windows.Interop;

namespace MaterialVpn;

/// <summary>
/// Minimal Win32 tray icon (Shell_NotifyIcon) hosted on a hidden HwndSource
/// message window - no NuGet dependency, no visible window. The icon doubles
/// as a connection-state indicator: gray = off, amber = connecting, green =
/// protected, red = error. Left click restores the app, right click opens a
/// small context menu (Open / Connect-Disconnect / Exit).
/// </summary>
public sealed class TrayIconService : IDisposable
{
    private const uint WM_TRAY = 0x8000 + 1; // WM_APP + 1, tray callback message
    private const int NIM_ADD = 0, NIM_MODIFY = 1, NIM_DELETE = 2;
    private const int NIF_MESSAGE = 0x1, NIF_ICON = 0x2, NIF_TIP = 0x4, NIF_INFO = 0x10;
    private const uint NIIF_INFO = 0x1;
    private const int WM_LBUTTONUP = 0x0202, WM_LBUTTONDBLCLK = 0x0203, WM_RBUTTONUP = 0x0205;
    private const uint MF_STRING = 0x0, MF_SEPARATOR = 0x800;
    private const uint TPM_RIGHTBUTTON = 0x2, TPM_NONOTIFY = 0x80, TPM_RETURNCMD = 0x100;
    private const uint WM_NULL = 0;
    private const uint ID_OPEN = 1, ID_TOGGLE = 2, ID_EXIT = 3;

    private static readonly Color ColorOff = Color.FromArgb(0x6B, 0x72, 0x80);
    private static readonly Color ColorBusy = Color.FromArgb(0xFB, 0xBF, 0x24);
    private static readonly Color ColorConnected = Color.FromArgb(0x34, 0xD3, 0x99);
    private static readonly Color ColorError = Color.FromArgb(0xEF, 0x44, 0x44);

    /// <summary>Raised when the user left-clicks the icon: bring the app back.</summary>
    public event Action? RestoreRequested;

    /// <summary>Raised when the user picks Connect/Disconnect in the tray menu.</summary>
    public event Action? ToggleConnectRequested;

    /// <summary>Raised when the user picks Exit in the tray menu (real exit).</summary>
    public event Action? ExitRequested;

    private readonly HwndSource _source;
    private readonly int _taskbarCreated;
    private IntPtr _hIcon;
    private string _tooltip = "Material VPN";
    private string _stateKey = "";
    private bool _busy, _connected, _error;
    private bool _added;
    private bool _disposed;

    public TrayIconService()
    {
        var p = new HwndSourceParameters("VpnClient.TrayHost", 0, 0)
        {
            WindowStyle = 0, // never shown; message pump only
        };
        _source = new HwndSource(p);
        _source.AddHook(WndProc);
        _taskbarCreated = RegisterWindowMessage("TaskbarCreated");
    }

    /// <summary>Adds the icon if not present (safe to call repeatedly).</summary>
    public void Show()
    {
        if (_disposed || _added) return;
        _added = Apply(NIM_ADD, NIF_MESSAGE | NIF_ICON | NIF_TIP);
    }

    /// <summary>Refreshes icon color and tooltip for the current connection state.</summary>
    public void UpdateState(bool busy, bool connected, bool error)
    {
        if (_disposed) return;
        _busy = busy; _connected = connected; _error = error;

        string key = error ? "error" : busy ? "busy" : connected ? "on" : "off";
        string tip = key switch
        {
            "error" => "Material VPN - Error",
            "busy" => "Material VPN - Connecting...",
            "on" => "Material VPN - Protected",
            _ => "Material VPN - Off",
        };
        if (key == _stateKey) return;

        _stateKey = key;
        _tooltip = tip;
        var old = _hIcon;
        _hIcon = CreateIconHandle(key switch
        {
            "error" => ColorError,
            "busy" => ColorBusy,
            "on" => ColorConnected,
            _ => ColorOff,
        });

        if (!_added)
        {
            _added = Apply(NIM_ADD, NIF_MESSAGE | NIF_ICON | NIF_TIP);
        }
        else
        {
            Apply(NIM_MODIFY, NIF_ICON | NIF_TIP);
        }
        DestroyAndForget(old);
    }

    /// <summary>One-shot notification balloon (used to tell the user the app still runs).</summary>
    public void ShowBalloon(string title, string text)
    {
        if (_disposed) return;
        if (!_added) Show();
        if (!_added) return;
        var nid = NewData(NIF_INFO);
        nid.szInfoTitle = Truncate(title, 63);
        nid.szInfo = Truncate(text, 255);
        nid.dwInfoFlags = NIIF_INFO;
        Shell_NotifyIcon(NIM_MODIFY, ref nid);
    }

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        if (_added)
        {
            var nid = NewData(0);
            Shell_NotifyIcon(NIM_DELETE, ref nid);
            _added = false;
        }
        DestroyAndForget(_hIcon);
        _hIcon = IntPtr.Zero;
        _source.Dispose();
    }

    // ----- implementation -----

    private bool Apply(int message, int flags)
    {
        var nid = NewData(flags);
        nid.hIcon = _hIcon;
        nid.szTip = Truncate(_tooltip, 127);
        return Shell_NotifyIcon(message, ref nid);
    }

    private NOTIFYICONDATA NewData(int flags) => new()
    {
        cbSize = Marshal.SizeOf<NOTIFYICONDATA>(),
        hWnd = _source.Handle,
        uID = 1,
        uFlags = (uint)flags,
        uCallbackMessage = WM_TRAY,
    };

    private IntPtr WndProc(IntPtr hwnd, int msg, IntPtr wParam, IntPtr lParam, ref bool handled)
    {
        if (msg == _taskbarCreated)
        {
            // explorer restarted: the taskbar was rebuilt, so re-register the icon
            if (_added) _added = Apply(NIM_ADD, NIF_MESSAGE | NIF_ICON | NIF_TIP);
            handled = true;
            return IntPtr.Zero;
        }
        if (msg != WM_TRAY)
        {
            return IntPtr.Zero;
        }

        handled = true;
        switch (lParam.ToInt32())
        {
            case WM_LBUTTONUP:
            case WM_LBUTTONDBLCLK:
                RestoreRequested?.Invoke();
                break;
            case WM_RBUTTONUP:
                ShowMenu();
                break;
        }
        return IntPtr.Zero;
    }

    private void ShowMenu()
    {
        IntPtr menu = CreatePopupMenu();
        AppendMenu(menu, MF_STRING, ID_OPEN, "Open");
        AppendMenu(menu, MF_STRING, ID_TOGGLE, _busy ? "Connecting..." : _connected ? "Disconnect" : "Connect");
        AppendMenu(menu, MF_SEPARATOR, 0, null);
        AppendMenu(menu, MF_STRING, ID_EXIT, "Exit");
        GetCursorPos(out var pt);

        // required so the menu closes when the user clicks elsewhere
        SetForegroundWindow(_source.Handle);
        int cmd = TrackPopupMenu(menu, TPM_RIGHTBUTTON | TPM_NONOTIFY | TPM_RETURNCMD,
            pt.X, pt.Y, 0, _source.Handle, IntPtr.Zero);
        DestroyMenu(menu);
        PostMessage(_source.Handle, WM_NULL, IntPtr.Zero, IntPtr.Zero);

        switch ((uint)cmd)
        {
            case ID_OPEN: RestoreRequested?.Invoke(); break;
            case ID_TOGGLE: ToggleConnectRequested?.Invoke(); break;
            case ID_EXIT: ExitRequested?.Invoke(); break;
        }
    }

    /// <summary>Draws the brand shield (state-colored) on a transparent 32x32 bitmap and returns an owned HICON.</summary>
    private static IntPtr CreateIconHandle(Color color)
    {
        using var bmp = new Bitmap(32, 32);
        using (var g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            using var path = BrandShieldPath();
            using var fill = new SolidBrush(color);
            g.FillPath(fill, path);
        }
        return bmp.GetHicon(); // owned: destroyed in DestroyAndForget / Dispose
    }

    /// <summary>
    /// The brand shield glyph from branding/virtual-shield-icon.svg, scaled from
    /// its 24-unit grid to fill a 32x32 canvas with a 3px margin.
    /// </summary>
    private static GraphicsPath BrandShieldPath()
    {
        // M12,1 L3,5 v6 c0,5.55 3.84,10.74 9,12 c5.16,-1.26 9,-6.45 9,-12 V5 L12,1 z
        var path = new GraphicsPath();
        path.StartFigure();
        path.AddLine(12f, 1f, 3f, 5f);
        path.AddLine(3f, 5f, 3f, 11f);
        path.AddBezier(3f, 11f, 3f, 16.55f, 6.84f, 21.74f, 12f, 23f);
        path.AddBezier(12f, 23f, 17.16f, 21.74f, 21f, 16.55f, 21f, 11f);
        path.AddLine(21f, 11f, 21f, 5f);
        path.AddLine(21f, 5f, 12f, 1f);
        path.CloseFigure();

        using var m = new Matrix();
        m.Translate(1.82f, 1.82f);
        m.Scale(1.18f, 1.18f, MatrixOrder.Append);
        path.Transform(m);
        return path;
    }

    private static void DestroyAndForget(IntPtr hIcon)
    {
        if (hIcon != IntPtr.Zero) DestroyIcon(hIcon);
    }

    private static string Truncate(string? value, int maxChars)
    {
        value ??= "";
        return value.Length <= maxChars ? value : value[..maxChars];
    }

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    private struct NOTIFYICONDATA
    {
        public int cbSize;
        public IntPtr hWnd;
        public uint uID;
        public uint uFlags;
        public uint uCallbackMessage;
        public IntPtr hIcon;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 128)] public string szTip;
        public uint dwState;
        public uint dwStateMask;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 256)] public string szInfo;
        public uint uVersion;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 64)] public string szInfoTitle;
        public uint dwInfoFlags;
        public Guid guidItem;
    }

    [DllImport("shell32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool Shell_NotifyIcon(int message, ref NOTIFYICONDATA data);

    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern int RegisterWindowMessage(string message);

    [DllImport("user32.dll")]
    private static extern IntPtr CreatePopupMenu();

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool AppendMenu(IntPtr hMenu, uint uFlags, uint uIDNewItem, string? lpNewItem);

    [DllImport("user32.dll")]
    private static extern int TrackPopupMenu(IntPtr hMenu, uint uFlags, int x, int y,
        int nReserved, IntPtr hWnd, IntPtr prcRect);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool DestroyMenu(IntPtr hMenu);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool SetForegroundWindow(IntPtr hWnd);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetCursorPos(out POINT lpPoint);

    [DllImport("user32.dll")]
    private static extern bool PostMessage(IntPtr hWnd, uint msg, IntPtr wParam, IntPtr lParam);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool DestroyIcon(IntPtr hIcon);

    [StructLayout(LayoutKind.Sequential)]
    private struct POINT
    {
        public int X;
        public int Y;
    }
}
