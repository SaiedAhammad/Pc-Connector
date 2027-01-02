using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using DrawingRect = System.Drawing.Rectangle;

namespace PCConnector.Windows;

public partial class RegionSelectorWindow : Window
{
    private const uint WDA_EXCLUDEFROMCAPTURE = 0x00000011;

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool SetWindowDisplayAffinity(IntPtr hWnd, uint dwAffinity);

    private Point _startPoint;
    private bool _dragging;
    private Rect _currentDipRect;

    public DrawingRect SelectedPixelRegion { get; private set; }

    public RegionSelectorWindow(bool bangla)
    {
        InitializeComponent();

        Left = SystemParameters.VirtualScreenLeft;
        Top = SystemParameters.VirtualScreenTop;
        Width = SystemParameters.VirtualScreenWidth;
        Height = SystemParameters.VirtualScreenHeight;

        FullScreenGeom.Rect = new Rect(0, 0, Width, Height);
        SelectionGeom.Rect = Rect.Empty;

        HintText.Text = bangla
            ? "যেই জায়গাটুকু রেকর্ড করতে চান মাউস দিয়ে টেনে সিলেক্ট করুন  ·  বাতিল করতে Esc বা রাইট-ক্লিক করুন"
            : "Drag to select the exact area to record  ·  Press Esc or right-click to cancel";

        Loaded += (_, _) =>
        {
            Focus();
            Keyboard.Focus(this);
        };
    }

    protected override void OnSourceInitialized(EventArgs e)
    {
        base.OnSourceInitialized(e);
        try
        {
            IntPtr hwnd = new WindowInteropHelper(this).Handle;
            if (hwnd != IntPtr.Zero) SetWindowDisplayAffinity(hwnd, WDA_EXCLUDEFROMCAPTURE);
        }
        catch { }
    }

    private void RootGrid_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        _startPoint = e.GetPosition(RootGrid);
        _dragging = true;
        RootGrid.CaptureMouse();
        UpdateSelection(_startPoint);
    }

    private void RootGrid_MouseMove(object sender, MouseEventArgs e)
    {
        if (!_dragging) return;
        UpdateSelection(e.GetPosition(RootGrid));
    }

    private void RootGrid_MouseLeftButtonUp(object sender, MouseButtonEventArgs e)
    {
        if (!_dragging) return;
        _dragging = false;
        RootGrid.ReleaseMouseCapture();
        UpdateSelection(e.GetPosition(RootGrid));

        if (_currentDipRect.Width < 30 || _currentDipRect.Height < 30)
        {
            DialogResult = false;
            return;
        }

        // Convert DIP coordinates relative to window into physical screen pixels for Graphics.CopyFromScreen
        double scaleX = 1.0, scaleY = 1.0;
        var source = PresentationSource.FromVisual(this);
        if (source?.CompositionTarget != null)
        {
            var m = source.CompositionTarget.TransformToDevice;
            scaleX = m.M11;
            scaleY = m.M22;
        }

        int px = (int)Math.Round((Left + _currentDipRect.X) * scaleX);
        int py = (int)Math.Round((Top + _currentDipRect.Y) * scaleY);
        int pw = Math.Max(64, ((int)Math.Round(_currentDipRect.Width * scaleX)) & ~1);
        int ph = Math.Max(64, ((int)Math.Round(_currentDipRect.Height * scaleY)) & ~1);

        SelectedPixelRegion = new DrawingRect(px, py, pw, ph);
        DialogResult = true;
    }

    private void UpdateSelection(Point cur)
    {
        double x = Math.Min(_startPoint.X, cur.X);
        double y = Math.Min(_startPoint.Y, cur.Y);
        double w = Math.Abs(cur.X - _startPoint.X);
        double h = Math.Abs(cur.Y - _startPoint.Y);
        _currentDipRect = new Rect(x, y, w, h);

        SelectionGeom.Rect = _currentDipRect;
        SelectionBorder.Visibility = Visibility.Visible;
        Canvas.SetLeft(SelectionBorder, x);
        Canvas.SetTop(SelectionBorder, y);
        SelectionBorder.Width = w;
        SelectionBorder.Height = h;

        SizeBadge.Visibility = Visibility.Visible;
        SizeBadgeText.Text = $"{(int)w} × {(int)h}";
        Canvas.SetLeft(SizeBadge, x);
        Canvas.SetTop(SizeBadge, Math.Max(4, y - 28));
    }

    private void RootGrid_MouseRightButtonDown(object sender, MouseButtonEventArgs e)
    {
        DialogResult = false;
    }

    private void Window_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Escape)
        {
            DialogResult = false;
        }
    }
}
