using System.Reflection;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using VpnCore;

namespace MaterialVpn;

public partial class App : Application
{
    private const string MutexName = @"Local\MaterialVpn.SingleInstance";
    private const string ActivateEventName = @"Local\MaterialVpn.Activate";

    private static Mutex? _instanceMutex;
    private static EventWaitHandle? _activateEvent;
    private static string? _pendingDeepLink;

    protected override void OnStartup(StartupEventArgs e)
    {
        // Surface every crash path into the app log so issues can be
        // diagnosed without a debugger attached.
        DispatcherUnhandledException += (_, args) =>
        {
            AppPaths.Log("Dispatcher exception: " + args.Exception);
            args.Handled = true;
        };
        AppDomain.CurrentDomain.UnhandledException += (_, args) =>
            AppPaths.Log("Unhandled exception: " + args.ExceptionObject);
        TaskScheduler.UnobservedTaskException += (_, args) =>
        {
            AppPaths.Log("Unobserved task exception: " + args.Exception);
            args.SetObserved();
        };

        // materialvpn://add-sub?url=... links arrive as command-line arguments.
        var deepLinkUrl = "";
        foreach (var arg in e.Args)
        {
            if (DeepLink.TryParse(arg, out var parsed))
            {
                deepLinkUrl = parsed;
                break;
            }
        }

        bool createdNew;
        try
        {
            _instanceMutex = new Mutex(true, MutexName, out createdNew);
        }
        catch (AbandonedMutexException)
        {
            // Previous instance exited abnormally; we now own the mutex.
            createdNew = true;
        }

        if (!createdNew)
        {
            // Forward the link through the handoff file so the running
            // instance can open its Add dialog with the URL prefilled.
            if (deepLinkUrl.Length > 0) DeepLink.WriteHandoff(deepLinkUrl);
            SignalExistingInstance();
            // Release the handle we got; we don't own the single-instance lock.
            _instanceMutex?.Dispose();
            _instanceMutex = null;
            Shutdown();
            return;
        }

        _activateEvent = new EventWaitHandle(false, EventResetMode.AutoReset, ActivateEventName);
        StartActivationListener();
        if (deepLinkUrl.Length > 0) _pendingDeepLink = deepLinkUrl;
        // Repair the materialvpn:// protocol registration for portable installs;
        // installed setups already get it (and its uninstall cleanup) via the
        // installer's [Registry] section.
        DeepLink.EnsureProtocolRegistered();
        base.OnStartup(e);
        ForwardPendingDeepLink();
    }

    protected override void OnSessionEnding(SessionEndingCancelEventArgs e)
    {
        ShutdownMainViewModel();
        base.OnSessionEnding(e);
    }

    protected override void OnExit(ExitEventArgs e)
    {
        ShutdownMainViewModel();
        DisposeSingleInstanceResources();
        base.OnExit(e);
    }

    private void StartActivationListener()
    {
        var evt = _activateEvent;
        if (evt == null) return;

        _ = Task.Factory.StartNew(() =>
        {
            try
            {
                while (true)
                {
                    evt.WaitOne();
                    Dispatcher.BeginInvoke(ActivateExistingInstance);
                }
            }
            catch (ObjectDisposedException)
            {
                // Normal shutdown: event was disposed.
            }
            catch
            {
                // Best-effort listener; never crash the app.
            }
        }, CancellationToken.None, TaskCreationOptions.LongRunning, TaskScheduler.Default);
    }

    private void ActivateExistingInstance()
    {
        try
        {
            if (MainWindow is not Window mw) return;

            // Prefer the app's tray-aware restore path when available.
            var showFromTray = mw.GetType().GetMethod(
                "ShowFromTray",
                BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
            if (showFromTray != null)
            {
                showFromTray.Invoke(mw, null);
                return;
            }

            mw.Show();
            if (mw.WindowState == WindowState.Minimized) mw.WindowState = WindowState.Normal;
            mw.Activate();
        }
        catch
        {
            // Best-effort activation.
        }

        // A second instance may have handed over a materialvpn:// link
        // just before signaling; consume it after the window is visible.
        if (DeepLink.TryReadHandoff(out var handedUrl))
        {
            ForwardDeepLink(handedUrl);
        }
    }

    /// <summary>Hands a cold-start deep link to the main window once it exists.</summary>
    private void ForwardPendingDeepLink()
    {
        if (_pendingDeepLink is not { Length: > 0 } url) return;
        _pendingDeepLink = null;
        ForwardDeepLink(url);
    }

    /// <summary>Opens the Add dialog with a subscription URL from a deep link.</summary>
    private void ForwardDeepLink(string subUrl)
    {
        try
        {
            if (MainWindow is MainWindow mw)
            {
                mw.ViewModel.OpenAddWithSubscription(subUrl);
            }
        }
        catch (Exception ex)
        {
            AppPaths.Log("DeepLink forward error: " + ex);
        }
    }

    private static void SignalExistingInstance()
    {        // The first instance creates the mutex before the activation event, so
        // retry briefly to cover the startup window between those two steps.
        for (int i = 0; i < 20; i++)
        {
            try
            {
                using var evt = EventWaitHandle.OpenExisting(ActivateEventName);
                evt.Set();
                return;
            }
            catch (WaitHandleCannotBeOpenedException)
            {
                Thread.Sleep(50);
            }
            catch
            {
                return;
            }
        }
    }

    private static void DisposeSingleInstanceResources()
    {
        try
        {
            _activateEvent?.Dispose();
            _activateEvent = null;
        }
        catch
        {
        }

        try
        {
            if (_instanceMutex != null)
            {
                _instanceMutex.ReleaseMutex();
                _instanceMutex.Dispose();
                _instanceMutex = null;
            }
        }
        catch
        {
        }
    }

    private void ShutdownMainViewModel()
    {
        try
        {
            if (MainWindow is MainWindow mw)
                mw.ViewModel.Shutdown();
        }
        catch
        {
            // Best-effort; never block app shutdown.
        }
    }
}