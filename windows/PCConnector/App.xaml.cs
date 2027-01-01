using System.Windows;
using System.Windows.Media;

namespace PCConnector;

public partial class App : Application
{
    public static void ApplyTheme(string theme)
    {
        var res = Current.Resources;
        bool dark = theme == "dark";

        res["BgBrush"] = new SolidColorBrush(ColorFromHex(dark ? "#0B1120" : "#F8FAFC"));
        res["SurfaceBrush"] = new SolidColorBrush(ColorFromHex(dark ? "#111827" : "#FFFFFF"));
        res["SurfaceAltBrush"] = new SolidColorBrush(ColorFromHex(dark ? "#1E293B" : "#F1F5F9"));
        res["BorderBrushTheme"] = new SolidColorBrush(ColorFromHex(dark ? "#334155" : "#E2E8F0"));
        res["TextPrimaryBrush"] = new SolidColorBrush(ColorFromHex(dark ? "#F1F5F9" : "#0F172A"));
        res["TextMutedBrush"] = new SolidColorBrush(ColorFromHex(dark ? "#94A3B8" : "#475569"));
        res["AccentBrush"] = new SolidColorBrush(ColorFromHex(dark ? "#3B82F6" : "#0F4C81"));
        res["AccentTextBrush"] = new SolidColorBrush(ColorFromHex("#FFFFFF"));
        res["SuccessBrush"] = new SolidColorBrush(ColorFromHex(dark ? "#4ADE80" : "#15803D"));
        res["DangerBrush"] = new SolidColorBrush(ColorFromHex(dark ? "#F87171" : "#B91C1C"));
    }

    private static Color ColorFromHex(string hex) =>
        (Color)ColorConverter.ConvertFromString(hex);
}
