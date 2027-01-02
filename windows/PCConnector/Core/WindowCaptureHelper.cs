using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using System.Text;

namespace PCConnector.Core;

public sealed class WindowTargetInfo
{
    public IntPtr Hwnd { get; init; }
    public uint ProcessId { get; init; }
    public string Title { get; init; } = "";
    public string ProcessName { get; init; } = "";
    public string DisplayLabel => string.IsNullOrWhiteSpace(ProcessName) ? Title : $"{ProcessName} — {Title}";
    public override string ToString() => DisplayLabel;
}

/// <summary>
/// Lists open desktop windows and captures a specific window directly via PrintWindow(PW_RENDERFULLCONTENT)
/// so covering or switching to another app does NOT pollute the recording with other windows.
/// </summary>
public static class WindowCaptureHelper
{
    private const int DWMWA_EXTENDED_FRAME_BOUNDS = 9;
    private const int DWMWA_CLOAKED = 14;
    private const uint PW_RENDERFULLCONTENT = 0x00000002;

    private delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);

    [StructLayout(LayoutKind.Sequential)]
    private struct RECT
    {
        public int Left;
        public int Top;
        public int Right;
        public int Bottom;
        public int Width => Math.Max(0, Right - Left);
        public int Height => Math.Max(0, Bottom - Top);
    }

    [DllImport("user32.dll")]
    private static extern bool EnumWindows(EnumWindowsProc lpEnumFunc, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern bool IsWindow(IntPtr hWnd);

    [DllImport("user32.dll")]
    private static extern bool IsWindowVisible(IntPtr hWnd);

    [DllImport("user32.dll")]
    private static extern bool IsIconic(IntPtr hWnd);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern int GetWindowText(IntPtr hWnd, StringBuilder lpString, int nMaxCount);

    [DllImport("user32.dll")]
    private static extern int GetWindowTextLength(IntPtr hWnd);

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint lpdwProcessId);

    [DllImport("user32.dll")]
    private static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool PrintWindow(IntPtr hWnd, IntPtr hdcBlt, uint nFlags);

    [DllImport("dwmapi.dll")]
    private static extern int DwmGetWindowAttribute(IntPtr hwnd, int dwAttribute, out RECT pvAttribute, int cbAttribute);

    [DllImport("dwmapi.dll")]
    private static extern int DwmGetWindowAttribute(IntPtr hwnd, int dwAttribute, out int pvAttribute, int cbAttribute);

    public static bool IsWindowAlive(IntPtr hwnd) => hwnd != IntPtr.Zero && IsWindow(hwnd);
    public static bool IsWindowMinimized(IntPtr hwnd) => hwnd != IntPtr.Zero && IsIconic(hwnd);

    public static List<WindowTargetInfo> ListOpenWindows()
    {
        var results = new List<WindowTargetInfo>();
        int myPid = Environment.ProcessId;

        EnumWindows((hwnd, _) =>
        {
            if (!IsWindowVisible(hwnd)) return true;

            int len = GetWindowTextLength(hwnd);
            if (len <= 0) return true;

            // Skip cloaked UWP/virtual-desktop hidden windows
            if (DwmGetWindowAttribute(hwnd, DWMWA_CLOAKED, out int cloaked, sizeof(int)) == 0 && cloaked != 0)
                return true;

            var sb = new StringBuilder(len + 2);
            GetWindowText(hwnd, sb, sb.Capacity);
            string title = sb.ToString().Trim();
            if (string.IsNullOrWhiteSpace(title)) return true;
            if (title is "Program Manager" or "Windows Input Experience" or "Microsoft Text Input Application"
                or "PC Connector Recorder" or "Choose Recording Source")
                return true;

            GetWindowThreadProcessId(hwnd, out uint pid);
            if (pid == 0 || pid == (uint)myPid) return true;

            if (!IsIconic(hwnd) && TryGetWindowBounds(hwnd, out var rect))
            {
                if (rect.Width < 100 || rect.Height < 80) return true;
            }

            string procName = "";
            try
            {
                using var proc = Process.GetProcessById((int)pid);
                procName = proc.ProcessName;
            }
            catch { }

            results.Add(new WindowTargetInfo
            {
                Hwnd = hwnd,
                ProcessId = pid,
                Title = title,
                ProcessName = procName
            });
            return true;
        }, IntPtr.Zero);

        return results.OrderBy(w => w.ProcessName, StringComparer.OrdinalIgnoreCase)
                      .ThenBy(w => w.Title, StringComparer.OrdinalIgnoreCase)
                      .ToList();
    }

    public static bool TryGetWindowBounds(IntPtr hwnd, out Rectangle bounds)
    {
        bounds = Rectangle.Empty;
        if (hwnd == IntPtr.Zero) return false;

        if (DwmGetWindowAttribute(hwnd, DWMWA_EXTENDED_FRAME_BOUNDS, out RECT dwmRect, Marshal.SizeOf<RECT>()) == 0
            && dwmRect.Width > 0 && dwmRect.Height > 0)
        {
            bounds = new Rectangle(dwmRect.Left, dwmRect.Top, dwmRect.Width, dwmRect.Height);
            return true;
        }

        if (GetWindowRect(hwnd, out RECT rect) && rect.Width > 0 && rect.Height > 0)
        {
            bounds = new Rectangle(rect.Left, rect.Top, rect.Width, rect.Height);
            return true;
        }

        return false;
    }

    /// <summary>
    /// Captures a single app window directly via PrintWindow(PW_RENDERFULLCONTENT).
    /// Works even when covered by other windows; returns null if minimized or closed.
    /// </summary>
    public static Bitmap? CaptureWindow(IntPtr hwnd)
    {
        if (!IsWindowAlive(hwnd) || IsWindowMinimized(hwnd)) return null;
        if (!GetWindowRect(hwnd, out RECT r) || r.Width < 20 || r.Height < 20) return null;

        var bmp = new Bitmap(r.Width, r.Height, PixelFormat.Format32bppArgb);
        try
        {
            using var g = Graphics.FromImage(bmp);
            IntPtr hdc = g.GetHdc();
            bool ok;
            try
            {
                ok = PrintWindow(hwnd, hdc, PW_RENDERFULLCONTENT);
                if (!ok)
                {
                    ok = PrintWindow(hwnd, hdc, 0);
                }
            }
            finally
            {
                g.ReleaseHdc(hdc);
            }

            if (!ok)
            {
                bmp.Dispose();
                return null;
            }
            return bmp;
        }
        catch
        {
            bmp.Dispose();
            return null;
        }
    }
}
