using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using PCConnector.Core;

namespace PCConnector.Windows;

public partial class RecorderOverlayWindow : Window
{
    // Windows 10 2004+ (build 19041+) & Windows 11: window stays 100% visible to user on screen,
    // completely invisible inside recorded video, screenshots, and screen shares (no black box).
    private const uint WDA_EXCLUDEFROMCAPTURE = 0x00000011;
    private static readonly IntPtr HWND_BOTTOM = new(1);
    private const uint SWP_NOSIZE = 0x0001;
    private const uint SWP_NOMOVE = 0x0002;
    private const uint SWP_NOACTIVATE = 0x0010;

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool SetWindowDisplayAffinity(IntPtr hWnd, uint dwAffinity);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool SetWindowPos(IntPtr hWnd, IntPtr hWndInsertAfter, int X, int Y, int cx, int cy, uint uFlags);

    private readonly ScreenRecorderService _recorder;
    private readonly DispatcherTimer _timer;
    private readonly Func<string> _languageProvider;
    private readonly Action? _onStartRequested;
    private bool _hasInitialPosition;

    public bool IsExcludedFromCapture { get; private set; }

    public RecorderOverlayWindow(ScreenRecorderService recorder, Func<string> languageProvider, Action? onStartRequested = null)
    {
        InitializeComponent();
        _recorder = recorder;
        _languageProvider = languageProvider;
        _onStartRequested = onStartRequested;

        Loaded += (_, _) =>
        {
            ApplyCaptureExclusion();
            if (!_hasInitialPosition)
            {
                _hasInitialPosition = true;
                PositionTopRight();
            }
            RefreshUi();
        };

        IsVisibleChanged += (_, _) =>
        {
            if (IsVisible) ApplyCaptureExclusion();
        };

        PositionTopRight();

        _timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(350) };
        _timer.Tick += (_, _) => RefreshUi();
        _timer.Start();

        RefreshUi();
    }

    protected override void OnSourceInitialized(EventArgs e)
    {
        base.OnSourceInitialized(e);
        ApplyCaptureExclusion();
    }

    private void ApplyCaptureExclusion()
    {
        try
        {
            IntPtr hwnd = new WindowInteropHelper(this).Handle;
            if (hwnd != IntPtr.Zero)
            {
                IsExcludedFromCapture = SetWindowDisplayAffinity(hwnd, WDA_EXCLUDEFROMCAPTURE);
            }
        }
        catch
        {
            IsExcludedFromCapture = false;
        }
    }

    public void PositionTopRight()
    {
        var work = SystemParameters.WorkArea;
        double w = ActualWidth > 10 ? ActualWidth : (double.IsNaN(Width) ? 450 : Width);
        Left = Math.Max(work.Left + 12, work.Right - w - 20);
        Top = work.Top + 20;
    }

    public void UpdateCameraFrame(BitmapImage? bmp)
    {
        Dispatcher.BeginInvoke(() =>
        {
            if (!_recorder.IncludePhoneCamera)
            {
                CamBubbleBorder.Visibility = Visibility.Collapsed;
                CamBubbleImage.Source = null;
                return;
            }
            CamBubbleBorder.Visibility = Visibility.Visible;
            CamBubbleFlip.ScaleX = _recorder.MirrorPhoneCamera ? -1 : 1;
            CamBubbleImage.Source = bmp;
            CamBubbleHint.Visibility = bmp == null ? Visibility.Visible : Visibility.Collapsed;
        });
    }

    public void RefreshUi()
    {
        bool bn = _languageProvider() == "bn";
        bool rec = _recorder.IsRecording;
        bool paused = rec && _recorder.IsPaused;

        GripIcon.ToolTip = IsExcludedFromCapture
            ? (bn
                ? "টেনে যেকোনো জায়গায় রাখুন — এই প্যানেল রেকর্ডের ভেতরে দেখা যাবে না (শুধু আপনিই দেখবেন)"
                : "Drag to move anywhere — hidden from recorded video (visible only to you)")
            : (bn
                ? "টেনে যেকোনো জায়গায় রাখুন (রেকর্ড থেকে লুকাতে Windows 10 2004+ বা Windows 11 প্রয়োজন)"
                : "Drag to move anywhere (hide-from-capture requires Windows 10 2004+ or Windows 11)");

        if (rec)
        {
            var e = _recorder.Elapsed;
            TimerText.Text = e.TotalHours >= 1
                ? $"{(int)e.TotalHours:00}:{e.Minutes:00}:{e.Seconds:00}"
                : $"{e.Minutes:00}:{e.Seconds:00}";

            RecStartBtn.Visibility = Visibility.Collapsed;
            RecPauseResumeBtn.Visibility = Visibility.Visible;
            RecEndBtn.Visibility = Visibility.Visible;
            RecEndBtn.Content = bn ? "■ শেষ" : "■ End";
            RecEndBtn.ToolTip = bn ? "রেকর্ডিং শেষ করে সেভ করুন" : "End and Save Recording";
            bool singleApp = _recorder.CurrentTarget.Mode == RecordingMode.SingleWindow &&
                             _recorder.CurrentTarget.WindowHandle != IntPtr.Zero;
            SendBehindBtn.Visibility = singleApp ? Visibility.Visible : Visibility.Collapsed;
            SendBehindBtn.ToolTip = bn
                ? "মিনিমাইজ না করে এই অ্যাপটি পেছনে পাঠান (রেকর্ড লাইভ চলতে থাকবে!)"
                : "Send recorded app behind other windows (keeps video live without minimizing)";

            if (paused)
            {
                RecDot.Fill = new SolidColorBrush(Color.FromRgb(0xF5, 0x9E, 0x0B));
                TimerText.Foreground = new SolidColorBrush(Color.FromRgb(0xFC, 0xD3, 0x4D));
                RecPauseResumeBtn.Content = bn ? "▶ চালু" : "▶ Resume";
                RecPauseResumeBtn.Background = new SolidColorBrush(Color.FromRgb(0x05, 0x96, 0x69));
                RecPauseResumeBtn.ToolTip = bn ? "এখান থেকেই রেকর্ডিং আবার চালু করুন" : "Resume Recording from here";
            }
            else
            {
                RecDot.Fill = (e.Milliseconds / 500) % 2 == 0
                    ? new SolidColorBrush(Color.FromRgb(0xEF, 0x44, 0x44))
                    : new SolidColorBrush(Color.FromRgb(0x7F, 0x1D, 0x1D));
                TimerText.Foreground = new SolidColorBrush(Color.FromRgb(0xF8, 0xFA, 0xFC));
                RecPauseResumeBtn.Content = bn ? "❚❚ বিরতি" : "❚❚ Pause";
                RecPauseResumeBtn.Background = new SolidColorBrush(Color.FromRgb(0xD9, 0x77, 0x06));
                RecPauseResumeBtn.ToolTip = bn ? "রেকর্ডিং এখানে থামান (সেভ হবে না)" : "Pause Recording (keeps same video open)";
            }
        }
        else
        {
            TimerText.Text = "00:00";
            TimerText.Foreground = new SolidColorBrush(Color.FromRgb(0xF8, 0xFA, 0xFC));
            RecDot.Fill = new SolidColorBrush(Color.FromRgb(0x64, 0x74, 0x8B));
            RecStartBtn.Visibility = Visibility.Visible;
            RecStartBtn.Content = bn ? "● রেকর্ড" : "● REC";
            RecStartBtn.ToolTip = bn ? "রেকর্ডিং শুরু করুন" : "Start Recording";
            RecPauseResumeBtn.Visibility = Visibility.Collapsed;
            RecEndBtn.Visibility = Visibility.Collapsed;
            SendBehindBtn.Visibility = Visibility.Collapsed;
        }

        SysAudioBtn.Background = _recorder.RecordSystemAudio
            ? new SolidColorBrush(Color.FromRgb(0x02, 0x84, 0xC7))
            : new SolidColorBrush(Color.FromRgb(0x1E, 0x29, 0x3B));
        SysAudioBtn.Foreground = _recorder.RecordSystemAudio
            ? Brushes.White
            : new SolidColorBrush(Color.FromRgb(0x64, 0x74, 0x8B));
        SysAudioBtn.ToolTip = _recorder.RecordSystemAudio
            ? (bn
                ? "স্ক্রিন/অ্যাপ সাউন্ড রেকর্ড চালু (ল্যাপটপ মিউট রাখলেও সাউন্ড রেকর্ড হবে)"
                : "Screen/App audio recording ON (keeps recording even if laptop speakers are muted)")
            : (bn
                ? "স্ক্রিন/অ্যাপ সাউন্ড রেকর্ড বন্ধ"
                : "Screen/App audio recording OFF");

        MicBtn.Background = _recorder.RecordMic
            ? new SolidColorBrush(Color.FromRgb(0x10, 0xB9, 0x81))
            : new SolidColorBrush(Color.FromRgb(0x1E, 0x29, 0x3B));
        MicBtn.Foreground = _recorder.RecordMic
            ? Brushes.White
            : new SolidColorBrush(Color.FromRgb(0x94, 0xA3, 0xB8));

        CamBtn.Background = _recorder.IncludePhoneCamera
            ? new SolidColorBrush(Color.FromRgb(0x8B, 0x5C, 0xF6))
            : new SolidColorBrush(Color.FromRgb(0x1E, 0x29, 0x3B));
        CamBtn.Foreground = _recorder.IncludePhoneCamera
            ? Brushes.White
            : new SolidColorBrush(Color.FromRgb(0x94, 0xA3, 0xB8));

        CamBubbleBorder.Visibility = _recorder.IncludePhoneCamera ? Visibility.Visible : Visibility.Collapsed;
        CamBubbleHint.Text = bn ? "ফোন ক্যামেরা যুক্ত হচ্ছে…" : "Connecting phone camera…";
    }

    private void DragSurface_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (e.ButtonState == MouseButtonState.Pressed)
        {
            try { DragMove(); } catch { }
        }
    }

    private void RecStartBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_onStartRequested != null)
        {
            _onStartRequested();
        }
        else
        {
            _recorder.Start();
        }
        RefreshUi();
    }

    private void RecPauseResumeBtn_Click(object sender, RoutedEventArgs e)
    {
        _recorder.TogglePause();
        RefreshUi();
    }

    private void RecEndBtn_Click(object sender, RoutedEventArgs e)
    {
        _recorder.Stop();
        RefreshUi();
    }

    private void SendBehindBtn_Click(object sender, RoutedEventArgs e)
    {
        var target = _recorder.CurrentTarget;
        if (target.Mode == RecordingMode.SingleWindow && target.WindowHandle != IntPtr.Zero)
        {
            try
            {
                SetWindowPos(target.WindowHandle, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
            }
            catch { }
        }
    }

    private void SysAudioBtn_Click(object sender, RoutedEventArgs e)
    {
        _recorder.RecordSystemAudio = !_recorder.RecordSystemAudio;
        RefreshUi();
    }

    private void MicBtn_Click(object sender, RoutedEventArgs e)
    {
        _recorder.RecordMic = !_recorder.RecordMic;
        RefreshUi();
    }

    private void CamBtn_Click(object sender, RoutedEventArgs e)
    {
        _recorder.IncludePhoneCamera = !_recorder.IncludePhoneCamera;
        RefreshUi();
    }

    private void FolderBtn_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            Directory.CreateDirectory(_recorder.OutputDirectory);
            Process.Start(new ProcessStartInfo("explorer.exe", _recorder.OutputDirectory) { UseShellExecute = true });
        }
        catch { }
    }

    private void CloseBtn_Click(object sender, RoutedEventArgs e)
    {
        Hide();
    }

    protected override void OnClosed(EventArgs e)
    {
        _timer.Stop();
        base.OnClosed(e);
    }
}
