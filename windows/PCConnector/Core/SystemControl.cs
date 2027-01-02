using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;

namespace PCConnector.Core;

public sealed record LaunchableApp(string Id, string Name, string Target);

/// <summary>
/// Windows 10 and 11 compatible media, volume, slide, app launcher, browser, and power controller.
/// Uses Win32 virtual keys and safe built-in Windows executables.
/// </summary>
public static class SystemControl
{
    private const byte VK_MEDIA_NEXT_TRACK = 0xB0;
    private const byte VK_MEDIA_PREV_TRACK = 0xB1;
    private const byte VK_MEDIA_STOP = 0xB2;
    private const byte VK_MEDIA_PLAY_PAUSE = 0xB3;
    private const byte VK_VOLUME_MUTE = 0xAD;
    private const byte VK_VOLUME_DOWN = 0xAE;
    private const byte VK_VOLUME_UP = 0xAF;
    private const byte VK_BROWSER_BACK = 0xA6;
    private const byte VK_BROWSER_FORWARD = 0xA7;
    private const byte VK_BROWSER_REFRESH = 0xA8;

    private const uint KEYEVENTF_KEYUP = 0x0002;
    private const uint KEYEVENTF_EXTENDEDKEY = 0x0001;

    [DllImport("user32.dll")]
    private static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);

    [DllImport("powrprof.dll", SetLastError = true)]
    private static extern bool SetSuspendState(bool hibernate, bool forceCritical, bool disableWakeEvent);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool LockWorkStation();

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern uint SetThreadExecutionState(uint esFlags);

    private const uint ES_SYSTEM_REQUIRED = 0x00000001;
    private const uint ES_DISPLAY_REQUIRED = 0x00000002;

    private static void TapExtendedKey(byte vk)
    {
        keybd_event(vk, 0, KEYEVENTF_EXTENDEDKEY, UIntPtr.Zero);
        keybd_event(vk, 0, KEYEVENTF_EXTENDEDKEY | KEYEVENTF_KEYUP, UIntPtr.Zero);
    }

    public static void HandleMediaAction(string action)
    {
        switch (action.Trim().ToLowerInvariant())
        {
            case "play_pause":
                TapExtendedKey(VK_MEDIA_PLAY_PAUSE);
                break;
            case "next":
                TapExtendedKey(VK_MEDIA_NEXT_TRACK);
                break;
            case "prev":
                TapExtendedKey(VK_MEDIA_PREV_TRACK);
                break;
            case "stop":
                TapExtendedKey(VK_MEDIA_STOP);
                break;
            case "mute":
                TapExtendedKey(VK_VOLUME_MUTE);
                break;
            case "space":
                InputInjector.SendKeyEvent("SPACE", "tap");
                break;
            case "fullscreen":
                InputInjector.SendKeyEvent("F", "tap");
                break;
            case "seek_back":
                InputInjector.SendKeyEvent("LEFT", "tap");
                break;
            case "seek_forward":
                InputInjector.SendKeyEvent("RIGHT", "tap");
                break;
        }
    }

    public static void HandleVolumeDelta(int delta)
    {
        int steps = Math.Clamp(Math.Abs(delta), 1, 10);
        byte vk = delta >= 0 ? VK_VOLUME_UP : VK_VOLUME_DOWN;
        for (int i = 0; i < steps; i++)
        {
            TapExtendedKey(vk);
        }
    }

    public static void HandleSlideAction(string action)
    {
        switch (action.Trim().ToLowerInvariant())
        {
            case "next":
                InputInjector.SendKeyEvent("RIGHT", "tap");
                break;
            case "prev":
                InputInjector.SendKeyEvent("LEFT", "tap");
                break;
            case "start":
                InputInjector.SendKeyCombo(new[] { "SHIFT", "F5" });
                break;
            case "end":
                InputInjector.SendKeyEvent("ESC", "tap");
                break;
            case "blank":
                InputInjector.SendKeyEvent("B", "tap");
                break;
        }
    }

    public static void HandleAppSwitch(string action)
    {
        switch (action.Trim().ToLowerInvariant())
        {
            case "alt_tab":
                InputInjector.SendKeyCombo(new[] { "ALT", "TAB" });
                break;
            case "task_view":
                InputInjector.SendKeyCombo(new[] { "WIN", "TAB" });
                break;
            case "show_desktop":
                InputInjector.SendKeyCombo(new[] { "WIN", "D" });
                break;
            case "close_window":
                InputInjector.SendKeyCombo(new[] { "ALT", "F4" });
                break;
            case "prev_tab":
                InputInjector.SendKeyCombo(new[] { "CTRL", "SHIFT", "TAB" });
                break;
            case "next_tab":
                InputInjector.SendKeyCombo(new[] { "CTRL", "TAB" });
                break;
            case "new_tab":
                InputInjector.SendKeyCombo(new[] { "CTRL", "T" });
                break;
            case "close_tab":
                InputInjector.SendKeyCombo(new[] { "CTRL", "W" });
                break;
            case "back":
                TapExtendedKey(VK_BROWSER_BACK);
                break;
            case "forward":
                TapExtendedKey(VK_BROWSER_FORWARD);
                break;
            case "refresh":
                TapExtendedKey(VK_BROWSER_REFRESH);
                break;
        }
    }

    public static List<LaunchableApp> GetLaunchableApps()
    {
        var apps = new List<LaunchableApp>
        {
            new("youtube", "YouTube", "https://www.youtube.com"),
            new("netflix", "Netflix", "https://www.netflix.com"),
            new("spotify", "Spotify", "https://open.spotify.com"),
            new("explorer", "File Explorer", "explorer.exe"),
            new("notepad", "Notepad", "notepad.exe"),
            new("calc", "Calculator", "calc.exe"),
            new("browser", "Default Browser", "https://www.google.com")
        };

        string vlc64 = @"C:\Program Files\VideoLAN\VLC\vlc.exe";
        string vlc32 = @"C:\Program Files (x86)\VideoLAN\VLC\vlc.exe";
        if (File.Exists(vlc64)) apps.Add(new("vlc", "VLC Media Player", vlc64));
        else if (File.Exists(vlc32)) apps.Add(new("vlc", "VLC Media Player", vlc32));

        return apps;
    }

    public static void LaunchApp(string targetIdOrUrl)
    {
        string key = targetIdOrUrl.Trim().ToLowerInvariant();
        string target = key switch
        {
            "youtube" => "https://www.youtube.com",
            "netflix" => "https://www.netflix.com",
            "spotify" => TryFindSpotifyExe() ?? "https://open.spotify.com",
            "vlc" => TryFindVlcExe() ?? "vlc.exe",
            "chrome" => "chrome.exe",
            "edge" => "msedge.exe",
            "explorer" => "explorer.exe",
            "notepad" => "notepad.exe",
            "calc" => "calc.exe",
            "browser" => "https://www.google.com",
            _ => ""
        };

        if (string.IsNullOrWhiteSpace(target))
            return;

        try
        {
            Process.Start(new ProcessStartInfo(target) { UseShellExecute = true });
        }
        catch
        {
            // Ignore missing optional desktop apps gracefully
        }
    }

    public static bool ExecutePowerAction(string action, bool confirmed)
    {
        if (!confirmed) return false;
        try
        {
            switch (action.Trim().ToLowerInvariant())
            {
                case "shutdown":
                    Process.Start(new ProcessStartInfo("shutdown.exe", "/s /t 5") { CreateNoWindow = true, UseShellExecute = false });
                    return true;
                case "restart":
                    Process.Start(new ProcessStartInfo("shutdown.exe", "/r /t 5") { CreateNoWindow = true, UseShellExecute = false });
                    return true;
                case "logoff":
                    Process.Start(new ProcessStartInfo("shutdown.exe", "/l") { CreateNoWindow = true, UseShellExecute = false });
                    return true;
                case "sleep":
                    SetSuspendState(false, false, false);
                    return true;
                case "lock":
                    return LockWorkStation();
                case "wake":
                    SetThreadExecutionState(ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED);
                    InputInjector.MoveMouse(1, 0);
                    InputInjector.MoveMouse(-1, 0);
                    return true;
                default:
                    return false;
            }
        }
        catch
        {
            return false;
        }
    }

    private static string? TryFindVlcExe()
    {
        string p1 = @"C:\Program Files\VideoLAN\VLC\vlc.exe";
        string p2 = @"C:\Program Files (x86)\VideoLAN\VLC\vlc.exe";
        if (File.Exists(p1)) return p1;
        if (File.Exists(p2)) return p2;
        return null;
    }

    private static string? TryFindSpotifyExe()
    {
        string path = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            "Spotify",
            "Spotify.exe");
        return File.Exists(path) ? path : null;
    }
}
