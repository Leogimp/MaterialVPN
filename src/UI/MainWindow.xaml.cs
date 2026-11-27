using System.Windows;
using System.Windows.Controls;
using VpnApp;

namespace VpnApp;

public partial class MainWindow : Window
{
    public MainViewModel ViewModel { get; } = new();
    public MainWindow()
    {
        InitializeComponent();
        DataContext = ViewModel;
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
}
