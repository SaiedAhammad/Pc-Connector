using System.Runtime.InteropServices;

namespace PCConnector.Core;

/// <summary>
/// Win32 SendInput wrapper compatible with Windows 10 (64-bit).
/// Supports relative mouse motion, buttons, left-handed swap, scroll, Unicode text (including Bangla), and key combos.
/// </summary>
public static class InputInjector
{
    private const uint INPUT_MOUSE = 0;
    private const uint INPUT_KEYBOARD = 1;

    private const uint MOUSEEVENTF_MOVE = 0x0001;
    private const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
    private const uint MOUSEEVENTF_LEFTUP = 0x0004;
    private const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
    private const uint MOUSEEVENTF_RIGHTUP = 0x0010;
    private const uint MOUSEEVENTF_MIDDLEDOWN = 0x0020;
    private const uint MOUSEEVENTF_MIDDLEUP = 0x0040;
    private const uint MOUSEEVENTF_WHEEL = 0x0800;
    private const uint MOUSEEVENTF_HWHEEL = 0x1000;
    private const uint MOUSEEVENTF_ABSOLUTE = 0x8000;
    private const uint MOUSEEVENTF_VIRTUALDESK = 0x4000;

    private const uint KEYEVENTF_KEYUP = 0x0002;
    private const uint KEYEVENTF_UNICODE = 0x0004;

    [StructLayout(LayoutKind.Sequential)]
    private struct INPUT
    {
        public uint type;
        public InputUnion U;
    }

    [StructLayout(LayoutKind.Explicit)]
    private struct InputUnion
    {
        [FieldOffset(0)] public MOUSEINPUT mi;
        [FieldOffset(0)] public KEYBDINPUT ki;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct MOUSEINPUT
    {
        public int dx;
        public int dy;
        public uint mouseData;
        public uint dwFlags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct KEYBDINPUT
    {
        public ushort wVk;
        public ushort wScan;
        public uint dwFlags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    [DllImport("user32.dll", SetLastError = true)]
    private static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

    public static void MoveMouse(double dx, double dy)
    {
        var inputs = new[]
        {
            new INPUT
            {
                type = INPUT_MOUSE,
                U = new InputUnion
                {
                    mi = new MOUSEINPUT
                    {
                        dx = (int)Math.Round(dx),
                        dy = (int)Math.Round(dy),
                        dwFlags = MOUSEEVENTF_MOVE
                    }
                }
            }
        };
        SendInput((uint)inputs.Length, inputs, Marshal.SizeOf<INPUT>());
    }

    public static void MoveMouseAbsolute(double normX, double normY)
    {
        int absX = (int)Math.Round(Math.Clamp(normX, 0.0, 1.0) * 65535.0);
        int absY = (int)Math.Round(Math.Clamp(normY, 0.0, 1.0) * 65535.0);
        var inputs = new[]
        {
            new INPUT
            {
                type = INPUT_MOUSE,
                U = new InputUnion
                {
                    mi = new MOUSEINPUT
                    {
                        dx = absX,
                        dy = absY,
                        dwFlags = MOUSEEVENTF_MOVE | MOUSEEVENTF_ABSOLUTE
                    }
                }
            }
        };
        SendInput((uint)inputs.Length, inputs, Marshal.SizeOf<INPUT>());
    }

    public static void MouseButton(string button, string action, bool leftHanded)
    {
        string resolved = button.ToLowerInvariant();
        if (leftHanded)
        {
            if (resolved == "left") resolved = "right";
            else if (resolved == "right") resolved = "left";
        }

        uint downFlag = resolved switch
        {
            "right" => MOUSEEVENTF_RIGHTDOWN,
            "middle" => MOUSEEVENTF_MIDDLEDOWN,
            _ => MOUSEEVENTF_LEFTDOWN
        };
        uint upFlag = resolved switch
        {
            "right" => MOUSEEVENTF_RIGHTUP,
            "middle" => MOUSEEVENTF_MIDDLEUP,
            _ => MOUSEEVENTF_LEFTUP
        };

        var list = new List<INPUT>();
        switch (action.ToLowerInvariant())
        {
            case "down":
                list.Add(MakeMouseFlag(downFlag));
                break;
            case "up":
                list.Add(MakeMouseFlag(upFlag));
                break;
            case "double":
                list.Add(MakeMouseFlag(downFlag));
                list.Add(MakeMouseFlag(upFlag));
                list.Add(MakeMouseFlag(downFlag));
                list.Add(MakeMouseFlag(upFlag));
                break;
            default: // click
                list.Add(MakeMouseFlag(downFlag));
                list.Add(MakeMouseFlag(upFlag));
                break;
        }
        SendInput((uint)list.Count, list.ToArray(), Marshal.SizeOf<INPUT>());
    }

    public static void Scroll(double dx, double dy)
    {
        var list = new List<INPUT>();
        if (Math.Abs(dy) > 0.1)
        {
            list.Add(new INPUT
            {
                type = INPUT_MOUSE,
                U = new InputUnion
                {
                    mi = new MOUSEINPUT
                    {
                        mouseData = unchecked((uint)(int)Math.Round(dy * 2.5)),
                        dwFlags = MOUSEEVENTF_WHEEL
                    }
                }
            });
        }
        if (Math.Abs(dx) > 0.1)
        {
            list.Add(new INPUT
            {
                type = INPUT_MOUSE,
                U = new InputUnion
                {
                    mi = new MOUSEINPUT
                    {
                        mouseData = unchecked((uint)(int)Math.Round(dx * 2.5)),
                        dwFlags = MOUSEEVENTF_HWHEEL
                    }
                }
            });
        }
        if (list.Count > 0)
            SendInput((uint)list.Count, list.ToArray(), Marshal.SizeOf<INPUT>());
    }

    public static void TypeUnicodeText(string text)
    {
        if (string.IsNullOrEmpty(text)) return;
        var inputs = new List<INPUT>(text.Length * 2);
        foreach (char ch in text)
        {
            inputs.Add(new INPUT
            {
                type = INPUT_KEYBOARD,
                U = new InputUnion
                {
                    ki = new KEYBDINPUT { wVk = 0, wScan = ch, dwFlags = KEYEVENTF_UNICODE }
                }
            });
            inputs.Add(new INPUT
            {
                type = INPUT_KEYBOARD,
                U = new InputUnion
                {
                    ki = new KEYBDINPUT { wVk = 0, wScan = ch, dwFlags = KEYEVENTF_UNICODE | KEYEVENTF_KEYUP }
                }
            });
        }
        SendInput((uint)inputs.Count, inputs.ToArray(), Marshal.SizeOf<INPUT>());
    }

    public static void SendKeyEvent(string key, string action)
    {
        ushort vk = MapVirtualKey(key);
        if (vk == 0) return;
        var list = new List<INPUT>();
        if (action == "down") list.Add(MakeKey(vk, false));
        else if (action == "up") list.Add(MakeKey(vk, true));
        else
        {
            list.Add(MakeKey(vk, false));
            list.Add(MakeKey(vk, true));
        }
        SendInput((uint)list.Count, list.ToArray(), Marshal.SizeOf<INPUT>());
    }

    public static void SendKeyCombo(IEnumerable<string> keys)
    {
        var vks = keys.Select(MapVirtualKey).Where(v => v != 0).ToList();
        if (vks.Count == 0) return;
        var list = new List<INPUT>(vks.Count * 2);
        foreach (var vk in vks) list.Add(MakeKey(vk, false));
        for (int i = vks.Count - 1; i >= 0; i--) list.Add(MakeKey(vks[i], true));
        SendInput((uint)list.Count, list.ToArray(), Marshal.SizeOf<INPUT>());
    }

    private static INPUT MakeMouseFlag(uint flag) => new()
    {
        type = INPUT_MOUSE,
        U = new InputUnion { mi = new MOUSEINPUT { dwFlags = flag } }
    };

    private static INPUT MakeKey(ushort vk, bool up) => new()
    {
        type = INPUT_KEYBOARD,
        U = new InputUnion { ki = new KEYBDINPUT { wVk = vk, dwFlags = up ? KEYEVENTF_KEYUP : 0 } }
    };

    private static ushort MapVirtualKey(string key) => key.Trim().ToUpperInvariant() switch
    {
        "CTRL" or "CONTROL" => 0x11,
        "ALT" => 0x12,
        "SHIFT" => 0x10,
        "WIN" or "META" => 0x5B,
        "ENTER" or "RETURN" => 0x0D,
        "BACKSPACE" => 0x08,
        "TAB" => 0x09,
        "ESC" or "ESCAPE" => 0x1B,
        "SPACE" => 0x20,
        "LEFT" => 0x25,
        "UP" => 0x26,
        "RIGHT" => 0x27,
        "DOWN" => 0x28,
        "DELETE" => 0x2E,
        "F1" => 0x70,
        "F2" => 0x71,
        "F3" => 0x72,
        "F4" => 0x73,
        "F5" => 0x74,
        "F6" => 0x75,
        "F7" => 0x76,
        "F8" => 0x77,
        "F9" => 0x78,
        "F10" => 0x79,
        "F11" => 0x7A,
        "F12" => 0x7B,
        "C" => 0x43,
        "D" => 0x44,
        "V" => 0x56,
        "X" => 0x58,
        "Z" => 0x5A,
        "A" => 0x41,
        "F" => 0x46,
        _ when key.Length == 1 && char.IsLetterOrDigit(key[0]) => char.ToUpperInvariant(key[0]),
        _ => 0
    };
}
