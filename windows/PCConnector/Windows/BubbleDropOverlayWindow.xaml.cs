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
        Left = work.Right - Width - 16;
        Top = work.Top + (work.Height - Height) / 2;
    }

    public void UpdatePreview(BubblePreviewInfo info, string lang)
    {
        var work = SystemParameters.WorkArea;
        if (info.Edge == "top")
        {
            Left = work.Left + (work.Width - Width) / 2;
            Top = work.Top + 12;
        }
        else
        {
            PositionOnRightEdge();
        }

        if (!IsVisible) Show();

        HeaderText.Text = Localization.Get(lang, "bubble_incoming");
        FileNameText.Text = info.FileName;
        HintText.Text = info.Progress >= 0.85
            ? Localization.Get(lang, "bubble_release")
            : $"{(int)(info.Progress * 100)}%";

        double targetScale = 0.72 + (0.30 * Math.Clamp(info.Progress, 0, 1));
        double slideX = info.Edge == "top" ? 0 : (1.0 - Math.Clamp(info.Progress, 0, 1)) * 140.0;
        double slideY = info.Edge == "top" ? -(1.0 - Math.Clamp(info.Progress, 0, 1)) * 80.0 : 0;

        Card.BorderBrush = new SolidColorBrush(info.Progress >= 0.85
            ? (Color)ColorConverter.ConvertFromString("#4ADE80")
            : (Color)ColorConverter.ConvertFromString("#60A5FA"));

        AnimateTransform(targetScale, slideX, slideY, 120);
        Opacity = Math.Clamp(0.35 + info.Progress * 0.65, 0.35, 1.0);
    }

    public void PlayCommitAndHide()
    {
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
        AnimateTransform(1.08, 0, 0, 180);
        var fade = new DoubleAnimation(Opacity, 0, TimeSpan.FromMilliseconds(320)) { EasingFunction = ease };
        fade.Completed += (_, _) => Hide();
        BeginAnimation(OpacityProperty, fade);
    }

    public void PlayCancelAndHide()
    {
        AnimateTransform(0.65, 150, 0, 180);
        var fade = new DoubleAnimation(Opacity, 0, TimeSpan.FromMilliseconds(180));
        fade.Completed += (_, _) => Hide();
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
}
