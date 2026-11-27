using System.Windows;

namespace VpnApp;

public partial class App : Application
{
    protected override void OnSessionEnding(SessionEndingCancelEventArgs e)
    {
        ShutdownMainViewModel();
        base.OnSessionEnding(e);
    }

    protected override void OnExit(ExitEventArgs e)
    {
        ShutdownMainViewModel();
        base.OnExit(e);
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