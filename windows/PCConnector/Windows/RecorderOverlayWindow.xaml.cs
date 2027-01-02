using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using PCConnector.Core;

namespace PCConnector.Windows;

public partial class RecorderOverlayWindow : Window
{
    private readonly ScreenRecorderService _recorder;
    private readonly DispatcherTimer _timer;
    private Func<string> _languageProvider;

    public RecorderOverlayWindow(ScreenRecorderService recorder, Func<string> languageProvider)
    {
        InitializeComponent();
        _recorder = recorder;
        _languageProvider = languageProvider;

        PositionTopRight();

        _timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(350) };
        _timer.Tick += (_, _) => RefreshUi();
        _timer.Start();

        RefreshUi();
    }

    public void PositionTopRight()
    {
        var work = SystemParameters.WorkArea;
        Left = Math.Max(work.Left + 12, work.Right - Width - 20);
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

        if (rec)
        {
            var e = _recorder.Elapsed;
            TimerText.Text = e.TotalHours >= 1
                ? $"{(int)e.TotalHours:00}:{e.Minutes:00}:{e.Seconds:00}"
                : $"{e.Minutes:00}:{e.Seconds:00}";
            RecDot.Fill = (e.Milliseconds / 500) % 2 == 0
                ? new SolidColorBrush(Color.FromRgb(0xEF, 0x44, 0x44))
                : new SolidColorBrush(Color.FromRgb(0x7F, 0x1D, 0x1D));
            RecToggleBtn.Content = bn ? "■ থামান" : "■ STOP";
            RecToggleBtn.Background = new SolidColorBrush(Color.FromRgb(0xB9, 0x1C, 0x1C));
        }
        else
        {
            TimerText.Text = "00:00";
            RecDot.Fill = new SolidColorBrush(Color.FromRgb(0x64, 0x74, 0x8B));
            RecToggleBtn.Content = bn ? "● রেকর্ড" : "● REC";
            RecToggleBtn.Background = new SolidColorBrush(Color.FromRgb(0xDC, 0x26, 0x26));
        }

        SysAudioBtn.Background = _recorder.RecordSystemAudio
            ? new SolidColorBrush(Color.FromRgb(0x02, 0x84, 0xC7))
            : new SolidColorBrush(Color.FromRgb(0x1E, 0x29, 0x3B));
        SysAudioBtn.Foreground = _recorder.RecordSystemAudio
            ? Brushes.White
            : new SolidColorBrush(Color.FromRgb(0x64, 0x74, 0x8B));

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

    private void RecToggleBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_recorder.IsRecording) _recorder.Stop();
        else _recorder.Start();
        RefreshUi();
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
