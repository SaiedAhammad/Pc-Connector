using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Input;
using System.Windows.Interop;
using PCConnector.Core;

namespace PCConnector.Windows;

public partial class CaptureSourceDialog : Window
{
    private const uint WDA_EXCLUDEFROMCAPTURE = 0x00000011;

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool SetWindowDisplayAffinity(IntPtr hWnd, uint dwAffinity);

    private readonly bool _bn;
    public RecordingTarget? SelectedTarget { get; private set; }
    public bool RequestRegionSelection { get; private set; }

    public CaptureSourceDialog(bool bangla)
    {
        InitializeComponent();
        _bn = bangla;
        ApplyText();
        RefreshWindows();
    }

    protected override void OnSourceInitialized(EventArgs e)
    {
        base.OnSourceInitialized(e);
        try
        {
            IntPtr hwnd = new WindowInteropHelper(this).Handle;
            if (hwnd != IntPtr.Zero) SetWindowDisplayAffinity(hwnd, WDA_EXCLUDEFROMCAPTURE);
        }
        catch { }
    }

    private void ApplyText()
    {
        if (_bn)
        {
            Title = "কী রেকর্ড করবেন? — PC Connector";
            HeaderTitle.Text = "কী রেকর্ড করতে চান?";
            HeaderSub.Text = "পুরো স্ক্রিন, নির্দিষ্ট জায়গা সিলেক্ট, অথবা শুধু একটি অ্যাপ উইন্ডো বেছে নিন।";
            FullScreenTitle.Text = "🖥  পুরো স্ক্রিন (সব)";
            FullScreenDesc.Text = "ল্যাপটপের যেকোনো অ্যাপ বা স্ক্রিনে যান না কেন — সব ভিডিও ও সাউন্ড রেকর্ড হবে।";
            RegionTitle.Text = "✂  নির্দিষ্ট জায়গা সিলেক্ট";
            RegionDesc.Text = "মাউস দিয়ে টেনে যেকোনো একটি অংশ বেছে শুধু সেইটুকুই রেকর্ড করুন।";
            SingleAppTitle.Text = "🪟  শুধু একটি অ্যাপ (যেমন: Chrome, Zoom)";
            RefreshBtn.Content = "↻ রিফ্রেশ";
            SingleAppHint.Text = "অন্য অ্যাপে কাজ করলেও শুধু এই অ্যাপের ভিডিও ও সাউন্ড রেকর্ড হবে। মিনিমাইজ করলে শেষ ফ্রেম ধরে রাখবে, আর ক্লোজ করলে রেকর্ডিং নিজে থেকেই সেভ হয়ে বন্ধ হবে।";
            MuteNoteText.Text = "টিপস: ল্যাপটপের স্পিকার মিউট রাখলেও সাউন্ড রেকর্ড হবে! তবে YouTube প্লেয়ারের ভেতরের মিউট বাটন অন থাকলে সাউন্ড যাবে না।";
            CancelBtn.Content = "বাতিল";
            RecordAppBtn.Content = "● এই অ্যাপ রেকর্ড";
        }
        else
        {
            Title = "Choose Recording Source";
            HeaderTitle.Text = "What do you want to record?";
            HeaderSub.Text = "Choose Full Screen, drag a custom area, or pick a single app window.";
            FullScreenTitle.Text = "🖥  Full Screen (All)";
            FullScreenDesc.Text = "Records the entire laptop screen & all PC sound everywhere you go.";
            RegionTitle.Text = "✂  Select Area (Region)";
            RegionDesc.Text = "Drag a box on screen to record only that exact portion.";
            SingleAppTitle.Text = "🪟  Single App Window Only (Chrome, Zoom, etc.)";
            RefreshBtn.Content = "↻ Refresh";
            SingleAppHint.Text = "Only that app's screen & sound are recorded — even when switching apps. Minimizing holds the last frame; closing auto-stops & saves.";
            MuteNoteText.Text = "Tip: Muting laptop speakers still records audio. Do not mute inside the YouTube player itself.";
            CancelBtn.Content = "Cancel";
            RecordAppBtn.Content = "● Record App";
        }
    }

    private void RefreshWindows()
    {
        var list = WindowCaptureHelper.ListOpenWindows();
        WindowsList.ItemsSource = list;
        if (list.Count > 0)
        {
            WindowsList.SelectedIndex = 0;
        }
    }

    private void RefreshBtn_Click(object sender, RoutedEventArgs e) => RefreshWindows();

    private void FullScreenBtn_Click(object sender, RoutedEventArgs e)
    {
        SelectedTarget = new RecordingTarget
        {
            Mode = RecordingMode.FullScreen,
            DisplayName = _bn ? "পুরো স্ক্রিন" : "Full Screen"
        };
        DialogResult = true;
    }

    private void RegionBtn_Click(object sender, RoutedEventArgs e)
    {
        RequestRegionSelection = true;
        DialogResult = true;
    }

    private void RecordAppBtn_Click(object sender, RoutedEventArgs e) => ConfirmSelectedWindow();

    private void WindowsList_MouseDoubleClick(object sender, MouseButtonEventArgs e) => ConfirmSelectedWindow();

    private void ConfirmSelectedWindow()
    {
        if (WindowsList.SelectedItem is not WindowTargetInfo win)
        {
            MessageBox.Show(this,
                _bn ? "তালিকা থেকে একটি অ্যাপ সিলেক্ট করুন।" : "Please select an app window from the list.",
                "PC Connector", MessageBoxButton.OK, MessageBoxImage.Information);
            return;
        }

        if (!WindowCaptureHelper.IsWindowAlive(win.Hwnd))
        {
            RefreshWindows();
            MessageBox.Show(this,
                _bn ? "এই অ্যাপটি বন্ধ হয়ে গেছে। আবার সিলেক্ট করুন।" : "That window was closed. Please pick another.",
                "PC Connector", MessageBoxButton.OK, MessageBoxImage.Warning);
            return;
        }

        SelectedTarget = new RecordingTarget
        {
            Mode = RecordingMode.SingleWindow,
            WindowHandle = win.Hwnd,
            ProcessId = win.ProcessId,
            WindowTitle = win.Title,
            DisplayName = string.IsNullOrWhiteSpace(win.ProcessName) ? win.Title : win.ProcessName
        };
        DialogResult = true;
    }

    private void CancelBtn_Click(object sender, RoutedEventArgs e)
    {
        DialogResult = false;
    }
}
