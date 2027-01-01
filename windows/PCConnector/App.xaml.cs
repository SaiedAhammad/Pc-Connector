using System.Windows;
using System.Windows.Media;

namespace PCConnector;

public partial class App : Application
{
    public static void ApplyTheme(string theme)
    {
        var res = Current.Resources;
        switch (theme)
        {
            case "light": // Clean White
                res["BgBrush"] = new SolidColorBrush(ColorFromHex("#F4F6FA"));
                res["SidebarBrush"] = new SolidColorBrush(ColorFromHex("#FFFFFF"));
                res["SurfaceBrush"] = new SolidColorBrush(ColorFromHex("#FFFFFF"));
                res["SurfaceAltBrush"] = new SolidColorBrush(ColorFromHex("#EEF2F7"));
                res["BorderBrushTheme"] = new SolidColorBrush(ColorFromHex("#D8E0EB"));
                res["TextPrimaryBrush"] = new SolidColorBrush(ColorFromHex("#0F172A"));
                res["TextMutedBrush"] = new SolidColorBrush(ColorFromHex("#475569"));
                res["AccentBrush"] = new SolidColorBrush(ColorFromHex("#0F4C81"));
                res["AccentTextBrush"] = new SolidColorBrush(ColorFromHex("#FFFFFF"));
                res["SuccessBrush"] = new SolidColorBrush(ColorFromHex("#15803D"));
                res["DangerBrush"] = new SolidColorBrush(ColorFromHex("#B91C1C"));
                break;

            case "dark": // True Deep Black
                res["BgBrush"] = new SolidColorBrush(ColorFromHex("#060608"));
                res["SidebarBrush"] = new SolidColorBrush(ColorFromHex("#0C0C10"));
                res["SurfaceBrush"] = new SolidColorBrush(ColorFromHex("#121217"));
                res["SurfaceAltBrush"] = new SolidColorBrush(ColorFromHex("#1C1C24"));
                res["BorderBrushTheme"] = new SolidColorBrush(ColorFromHex("#2A2A35"));
                res["TextPrimaryBrush"] = new SolidColorBrush(ColorFromHex("#F4F4F6"));
                res["TextMutedBrush"] = new SolidColorBrush(ColorFromHex("#9CA3AF"));
                res["AccentBrush"] = new SolidColorBrush(ColorFromHex("#3B82F6"));
                res["AccentTextBrush"] = new SolidColorBrush(ColorFromHex("#FFFFFF"));
                res["SuccessBrush"] = new SolidColorBrush(ColorFromHex("#4ADE80"));
                res["DangerBrush"] = new SolidColorBrush(ColorFromHex("#F87171"));
                break;

            default: // "blue" / Ocean Deep Blue
                res["BgBrush"] = new SolidColorBrush(ColorFromHex("#081529"));
                res["SidebarBrush"] = new SolidColorBrush(ColorFromHex("#0C1E3A"));
                res["SurfaceBrush"] = new SolidColorBrush(ColorFromHex("#11284B"));
                res["SurfaceAltBrush"] = new SolidColorBrush(ColorFromHex("#183661"));
                res["BorderBrushTheme"] = new SolidColorBrush(ColorFromHex("#254A80"));
                res["TextPrimaryBrush"] = new SolidColorBrush(ColorFromHex("#EFF6FF"));
                res["TextMutedBrush"] = new SolidColorBrush(ColorFromHex("#93B7E0"));
                res["AccentBrush"] = new SolidColorBrush(ColorFromHex("#38BDF8"));
                res["AccentTextBrush"] = new SolidColorBrush(ColorFromHex("#06172A"));
                res["SuccessBrush"] = new SolidColorBrush(ColorFromHex("#4ADE80"));
                res["DangerBrush"] = new SolidColorBrush(ColorFromHex("#F87171"));
                break;
        }
    }

    private static Color ColorFromHex(string hex) =>
        (Color)ColorConverter.ConvertFromString(hex);
}
