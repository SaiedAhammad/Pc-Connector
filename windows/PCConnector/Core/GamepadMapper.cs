namespace PCConnector.Core;

/// <summary>
/// Maps Android touch/gyro game controller state to customizable Windows keyboard AND mouse bindings
/// (e.g. MOUSE_LEFT for firing, MOUSE_RIGHT for aiming, WASD/Arrows, Space, Shift, Ctrl, E, R, etc.)
/// using hardware scan codes so PC games respond reliably without requiring extra drivers.
/// </summary>
public static class GamepadMapper
{
    private static readonly HashSet<string> HeldActions = new();
    private static readonly object KeyLock = new();

    private static string Resolve(Dictionary<string, string>? bindings, string slot, string fallback)
    {
        if (bindings != null && bindings.TryGetValue(slot, out var custom) && !string.IsNullOrWhiteSpace(custom))
            return custom.Trim().ToUpperInvariant();
        return fallback;
    }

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
        bool l2,
        bool r2,
        bool start,
        bool select,
        Dictionary<string, string>? bindings = null)
    {
        var desired = new HashSet<string>();

        void AddIf(bool active, string slot, string fallback)
        {
            if (!active) return;
            string action = Resolve(bindings, slot, fallback);
            if (!string.IsNullOrWhiteSpace(action) && action != "NONE")
                desired.Add(action);
        }

        // Joystick directions (uses stick_* bindings if provided, else classic WASD)
        AddIf(ly < -0.32, "stick_up", "W");
        AddIf(ly > 0.32, "stick_down", "S");
        AddIf(lx < -0.32, "stick_left", "A");
        AddIf(lx > 0.32, "stick_right", "D");

        // D-Pad buttons
        AddIf(up, "up", "W");
        AddIf(down, "down", "S");
        AddIf(left, "left", "A");
        AddIf(right, "right", "D");

        // Face buttons & Shoulders / Triggers
        AddIf(a, "a", "SPACE");
        AddIf(b, "b", "ESC");
        AddIf(x, "x", "E");
        AddIf(y, "y", "R");
        AddIf(l1, "l1", "SHIFT");
        AddIf(r1, "r1", "CTRL");
        AddIf(l2, "l2", "MOUSE_RIGHT");
        AddIf(r2, "r2", "MOUSE_LEFT");
        AddIf(start, "start", "ENTER");
        AddIf(select, "select", "TAB");

        lock (KeyLock)
        {
            foreach (var act in HeldActions.ToList())
            {
                if (!desired.Contains(act))
                {
                    InputInjector.SendBindingAction(act, "up");
                    HeldActions.Remove(act);
                }
            }
            foreach (var act in desired)
            {
                if (!HeldActions.Contains(act))
                {
                    InputInjector.SendBindingAction(act, "down");
                    HeldActions.Add(act);
                }
            }
        }
    }

    public static void ReleaseAll()
    {
        lock (KeyLock)
        {
            foreach (var act in HeldActions)
            {
                InputInjector.SendBindingAction(act, "up");
            }
            HeldActions.Clear();
        }
    }
}
