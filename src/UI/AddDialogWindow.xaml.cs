using System.Windows;

namespace VpnApp;

public partial class AddDialogWindow : Window
{
    public string? Input { get; private set; }
    public AddDialogWindow()
    {
        InitializeComponent();
        InputBox.Focus();
    }
    private void Ok_Click(object sender, RoutedEventArgs e)
    {
        Input = InputBox.Text;
        DialogResult = true;
    }

    private void Close_Click(object sender, RoutedEventArgs e) => Close();
}
