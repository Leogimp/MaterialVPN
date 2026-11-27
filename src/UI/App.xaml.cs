using System.Reflection;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;

namespace VpnApp;

public partial class App : Application
{
    private const string MutexName = @"Local\VirtualShield.VpnApp.SingleInstance";
    private const string ActivateEventName = @"Local\VirtualShield.VpnApp.Activate";

    private static Mutex? _instanceMutex;
    private static EventWaitHandle? _activateEvent;

    protected override void OnStartup(StartupEventArgs e)
    {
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
            SignalExistingInstance();
            // Release the handle we got; we don't own the single-instance lock.
            _instanceMutex?.Dispose();
            _instanceMutex = null;
            Shutdown();
            return;
        }

        _activateEvent = new EventWaitHandle(false, EventResetMode.AutoReset, ActivateEventName);
        StartActivationListener();
        base.OnStartup(e);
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
    }

    private static void SignalExistingInstance()
    {
        // The first instance creates the mutex before the activation event, so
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