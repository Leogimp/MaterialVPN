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
    }

    private void Group_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton rb && rb.Tag is string tag)
            ViewModel.SelectedGroup = tag;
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
}
