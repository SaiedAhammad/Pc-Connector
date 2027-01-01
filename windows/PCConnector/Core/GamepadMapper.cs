namespace PCConnector.Core;

/// <summary>
/// Maps Android touch/gyro game controller state to instant Windows keyboard/mouse controls
/// so every PC game works immediately without requiring extra drivers.
/// </summary>
public static class GamepadMapper
{
    private static readonly HashSet<string> HeldKeys = new();
    private static readonly object KeyLock = new();

    public static void ApplyState(
        double lx,
        double ly,
        bool up,
        bool down,
        bool left,
        bool right,
        bool a,
        bool b,
        bool x,
        bool y,
        bool l1,
        bool r1,
        bool start,
        bool select)
    {
        var desired = new HashSet<string>();

        if (up || ly < -0.35) desired.Add("W");
        if (down || ly > 0.35) desired.Add("S");
        if (left || lx < -0.35) desired.Add("A");
        if (right || lx > 0.35) desired.Add("D");

        if (a) desired.Add("SPACE");
        if (b) desired.Add("ESC");
        if (x) desired.Add("E");
        if (y) desired.Add("R");
        if (l1) desired.Add("SHIFT");
        if (r1) desired.Add("CTRL");
        if (start) desired.Add("ENTER");
        if (select) desired.Add("TAB");

        lock (KeyLock)
        {
            foreach (var k in HeldKeys.ToList())
            {
                if (!desired.Contains(k))
                {
                    InputInjector.SendKeyEvent(k, "up");
                    HeldKeys.Remove(k);
                }
            }
            foreach (var k in desired)
            {
                if (!HeldKeys.Contains(k))
                {
                    InputInjector.SendKeyEvent(k, "down");
                    HeldKeys.Add(k);
                }
            }
        }
    }

    public static void ReleaseAll()
    {
        lock (KeyLock)
        {
            foreach (var k in HeldKeys)
            {
                InputInjector.SendKeyEvent(k, "up");
            }
            HeldKeys.Clear();
        }
    }
}
