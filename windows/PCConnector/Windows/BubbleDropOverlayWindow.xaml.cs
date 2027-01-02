using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Animation;
using PCConnector.Core;
using Localization = PCConnector.Core.Localization;

namespace PCConnector.Windows;

public partial class BubbleDropOverlayWindow : Window
{
    public BubbleDropOverlayWindow()
    {
        InitializeComponent();
        PositionOnRightEdge();
    }

    private void PositionOnRightEdge()
    {
        var work = SystemParameters.WorkArea;
        Left = work.Right - Width - 10;
        Top = work.Top + (work.Height - Height) / 2;
    }

    public void UpdatePreview(BubblePreviewInfo info, string lang)
    {
        var work = SystemParameters.WorkArea;
        if (info.Edge == "top")
        {
            Left = work.Left + (work.Width - Width) / 2;
            Top = work.Top + 10;
        }
        else
        {
            PositionOnRightEdge();
        }

        // Clear any previous fade animation hold so Opacity updates properly every single time!
        BeginAnimation(OpacityProperty, null);

        if (!IsVisible) Show();

        double prog = Math.Clamp(info.Progress, 0, 1);
        bool ready = prog >= 0.85;

        HeaderText.Text = Localization.Get(lang, "bubble_incoming");
        FileNameText.Text = info.FileName;
        DropProgress.Value = prog * 100.0;
        DropProgress.Foreground = new SolidColorBrush(ready
            ? (Color)ColorConverter.ConvertFromString("#4ADE80")
            : (Color)ColorConverter.ConvertFromString("#38BDF8"));

        HintText.Text = ready
            ? Localization.Get(lang, "bubble_release")
            : $"{(int)(prog * 100)}%";

        RippleRing.BorderBrush = new SolidColorBrush(ready
            ? (Color)ColorConverter.ConvertFromString("#AA4ADE80")
            : (Color)ColorConverter.ConvertFromString("#9938BDF8"));
        RippleRing.Background = new SolidColorBrush(ready
            ? (Color)ColorConverter.ConvertFromString("#304ADE80")
            : (Color)ColorConverter.ConvertFromString("#260EA5E9"));

        double targetScale = 0.78 + (0.24 * prog);
        double slideX = info.Edge == "top" ? 0 : (1.0 - prog) * 140.0;
        double slideY = info.Edge == "top" ? -(1.0 - prog) * 90.0 : 0;

        AnimateTransform(targetScale, slideX, slideY, 110);
        AnimateRipple(0.92 + prog * 0.14);
        Opacity = Math.Clamp(0.45 + prog * 0.55, 0.45, 1.0);
    }

    public void ShowReceivedToast(string fileName, string lang)
    {
        PositionOnRightEdge();
        BeginAnimation(OpacityProperty, null);
        if (!IsVisible) Show();

        HeaderText.Text = lang == "bn" ? "ফাইল চলে এসেছে ✓" : "File Received ✓";
        FileNameText.Text = fileName;
        DropProgress.Value = 100;
        DropProgress.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#4ADE80"));
        HintText.Text = lang == "bn" ? "ওপেন হচ্ছে…" : "Opening…";
        Opacity = 1.0;

        AnimateTransform(1.04, 0, 0, 180);
        AnimateRipple(1.12);

        var fade = new DoubleAnimation(1.0, 0.0, TimeSpan.FromMilliseconds(500))
        {
            BeginTime = TimeSpan.FromMilliseconds(1600),
            EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }
        };
        fade.Completed += (_, _) =>
        {
            BeginAnimation(OpacityProperty, null);
            Hide();
        };
        BeginAnimation(OpacityProperty, fade);
    }

    public void ShowSendingToast(string fileName, bool done, string lang)
    {
        PositionOnRightEdge();
        BeginAnimation(OpacityProperty, null);
        if (!IsVisible) Show();

        HeaderText.Text = done
            ? (lang == "bn" ? "ফোনে পৌঁছে গেছে ✓" : "Sent to Phone ✓")
            : (lang == "bn" ? "ফোনে পাঠানো হচ্ছে…" : "Sending to Phone…");
        FileNameText.Text = fileName;
        DropProgress.Value = done ? 100 : 55;
        DropProgress.Foreground = new SolidColorBrush(done
            ? (Color)ColorConverter.ConvertFromString("#4ADE80")
            : (Color)ColorConverter.ConvertFromString("#38BDF8"));
        HintText.Text = done
            ? (lang == "bn" ? "গ্যালারি / Downloads-এ সেভ হয়েছে" : "Saved in Gallery / Downloads")
            : (lang == "bn" ? "Bubble Drop চালু আছে…" : "Bubble Drop active…");

        RippleRing.BorderBrush = new SolidColorBrush(done
            ? (Color)ColorConverter.ConvertFromString("#AA4ADE80")
            : (Color)ColorConverter.ConvertFromString("#9938BDF8"));
        RippleRing.Background = new SolidColorBrush(done
            ? (Color)ColorConverter.ConvertFromString("#304ADE80")
            : (Color)ColorConverter.ConvertFromString("#260EA5E9"));
        Opacity = 1.0;

        if (done)
        {
            AnimateTransform(1.05, 0, 0, 170);
            AnimateRipple(1.15);
            var fade = new DoubleAnimation(1.0, 0.0, TimeSpan.FromMilliseconds(480))
            {
                BeginTime = TimeSpan.FromMilliseconds(1500),
                EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }
            };
            fade.Completed += (_, _) =>
            {
                BeginAnimation(OpacityProperty, null);
                Hide();
            };
            BeginAnimation(OpacityProperty, fade);
        }
        else
        {
            AnimateTransform(1.0, 0, 0, 180);
            AnimateRipple(1.06);
        }
    }

    public void UpdateSendingProgress(string fileName, int percent, string lang)
    {
        PositionOnRightEdge();
        BeginAnimation(OpacityProperty, null);
        if (!IsVisible) Show();

        int pct = Math.Clamp(percent, 0, 99);
        HeaderText.Text = lang == "bn" ? "ফোনে পাঠানো হচ্ছে…" : "Sending to Phone…";
        FileNameText.Text = fileName;
        DropProgress.Value = pct;
        DropProgress.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#38BDF8"));
        HintText.Text = $"{pct}%";
        RippleRing.BorderBrush = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#9938BDF8"));
        RippleRing.Background = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#260EA5E9"));
        Opacity = 1.0;
    }

    public void ShowSendingErrorToast(string fileName, string error, string lang)
    {
        PositionOnRightEdge();
        BeginAnimation(OpacityProperty, null);
        if (!IsVisible) Show();

        HeaderText.Text = lang == "bn" ? "পাঠানো যায়নি ✕" : "Send Failed ✕";
        FileNameText.Text = fileName;
        DropProgress.Value = 100;
        DropProgress.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#EF4444"));
        HintText.Text = string.IsNullOrWhiteSpace(error)
            ? (lang == "bn" ? "আবার চেষ্টা করুন" : "Please try again")
            : error;
        RippleRing.BorderBrush = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#AAEF4444"));
        RippleRing.Background = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#30EF4444"));
        Opacity = 1.0;

        var fade = new DoubleAnimation(1.0, 0.0, TimeSpan.FromMilliseconds(450))
        {
            BeginTime = TimeSpan.FromMilliseconds(2600),
            EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }
        };
        fade.Completed += (_, _) =>
        {
            BeginAnimation(OpacityProperty, null);
            Hide();
        };
        BeginAnimation(OpacityProperty, fade);
    }

    public void PlayCommitAndHide()
    {
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
        AnimateTransform(1.08, 0, 0, 180);
        AnimateRipple(1.18);
        var fade = new DoubleAnimation(Opacity, 0, TimeSpan.FromMilliseconds(360)) { EasingFunction = ease };
        fade.Completed += (_, _) =>
        {
            BeginAnimation(OpacityProperty, null);
            Hide();
        };
        BeginAnimation(OpacityProperty, fade);
    }

    public void PlayCancelAndHide()
    {
        AnimateTransform(0.68, 160, 0, 180);
        var fade = new DoubleAnimation(Opacity, 0, TimeSpan.FromMilliseconds(200));
        fade.Completed += (_, _) =>
        {
            BeginAnimation(OpacityProperty, null);
            Hide();
        };
        BeginAnimation(OpacityProperty, fade);
    }

    private void AnimateTransform(double scale, double shiftX, double shiftY, int durationMs)
    {
        var dur = TimeSpan.FromMilliseconds(durationMs);
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
        CardScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(scale, dur) { EasingFunction = ease });
        CardScale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(scale, dur) { EasingFunction = ease });
        CardShift.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(shiftX, dur) { EasingFunction = ease });
        CardShift.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(shiftY, dur) { EasingFunction = ease });
    }

    private void AnimateRipple(double scale)
    {
        var dur = TimeSpan.FromMilliseconds(160);
        var ease = new SineEase { EasingMode = EasingMode.EaseOut };
        RippleScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(scale, dur) { EasingFunction = ease });
        RippleScale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(scale, dur) { EasingFunction = ease });
    }
}
