using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;

namespace PCConnector.Core;

/// <summary>
/// Built-in Windows DirectShow virtual camera publisher ("PC Connector Camera").
/// Feeds live phone camera frames directly to Zoom, Google Meet, Messenger, Discord,
/// Teams, and browsers via the bundled MIT-licensed softcam.dll — NO OBS Studio required!
/// </summary>
public sealed class VirtualCameraPublisher : IDisposable
{
    private const string DllName = "softcam.dll";
    private const int DefaultWidth = 640;
    private const int DefaultHeight = 480;

    [DllImport(DllName, CallingConvention = CallingConvention.Cdecl)]
    private static extern IntPtr scCreateCamera(int width, int height, float framerate);

    [DllImport(DllName, CallingConvention = CallingConvention.Cdecl)]
    private static extern void scSendFrame(IntPtr camera, byte[] image);

    [DllImport(DllName, CallingConvention = CallingConvention.Cdecl)]
    private static extern void scDeleteCamera(IntPtr camera);

    private readonly object _lock = new();
    private IntPtr _cam = IntPtr.Zero;
    private Bitmap? _canvas;
    private Graphics? _graphics;
    private byte[]? _bgrBuffer;
    private volatile bool _available;
    private string _lastError = "";

    public bool IsDllPresent => File.Exists(Path.Combine(AppContext.BaseDirectory, DllName));
    public bool IsActive => _cam != IntPtr.Zero;
    public bool IsAvailable => _available;
    public string LastError => _lastError;

    public bool EnsureStarted(int width = DefaultWidth, int height = DefaultHeight)
    {
        lock (_lock)
        {
            if (_cam != IntPtr.Zero) return true;
            if (!IsDllPresent)
            {
                _available = false;
                _lastError = "softcam.dll not bundled in this build.";
                return false;
            }
            try
            {
                _cam = scCreateCamera(width, height, 0f);
                if (_cam == IntPtr.Zero)
                {
                    _available = false;
                    _lastError = "Could not initialize PC Connector Camera.";
                    return false;
                }
                _canvas = new Bitmap(width, height, PixelFormat.Format24bppRgb);
                _graphics = Graphics.FromImage(_canvas);
                _graphics.InterpolationMode = InterpolationMode.Bilinear;
                _graphics.SmoothingMode = SmoothingMode.HighSpeed;
                _bgrBuffer = new byte[width * height * 3];
                _available = true;
                _lastError = "";
                return true;
            }
            catch (Exception ex)
            {
                _available = false;
                _lastError = ex.Message;
                CleanupUnlocked();
                return false;
            }
        }
    }

    public void SendJpegFrame(byte[] jpegBytes, int rotationDeg, bool mirror)
    {
        if (jpegBytes.Length == 0) return;
        lock (_lock)
        {
            if (_cam == IntPtr.Zero && !EnsureStarted()) return;
            var canvas = _canvas;
            var g = _graphics;
            var bgr = _bgrBuffer;
            if (canvas == null || g == null || bgr == null) return;

            try
            {
                using var ms = new MemoryStream(jpegBytes, false);
                using var src = Image.FromStream(ms);

                int rot = ((rotationDeg % 360) + 360) % 360;
                if (rot == 90) src.RotateFlip(RotateFlipType.Rotate90FlipNone);
                else if (rot == 180) src.RotateFlip(RotateFlipType.Rotate180FlipNone);
                else if (rot == 270) src.RotateFlip(RotateFlipType.Rotate270FlipNone);
                if (mirror) src.RotateFlip(RotateFlipType.RotateNoneFlipX);

                // Fit frame cleanly into virtual webcam canvas without stretching
                g.Clear(Color.Black);
                float scale = Math.Min(canvas.Width / (float)Math.Max(src.Width, 1), canvas.Height / (float)Math.Max(src.Height, 1));
                int drawW = Math.Max(1, (int)Math.Round(src.Width * scale));
                int drawH = Math.Max(1, (int)Math.Round(src.Height * scale));
                int drawX = (canvas.Width - drawW) / 2;
                int drawY = (canvas.Height - drawH) / 2;
                g.DrawImage(src, drawX, drawY, drawW, drawH);

                var rect = new Rectangle(0, 0, canvas.Width, canvas.Height);
                var data = canvas.LockBits(rect, ImageLockMode.ReadOnly, PixelFormat.Format24bppRgb);
                try
                {
                    int rowBytes = canvas.Width * 3;
                    for (int y = 0; y < canvas.Height; y++)
                    {
                        Marshal.Copy(IntPtr.Add(data.Scan0, y * data.Stride), bgr, y * rowBytes, rowBytes);
                    }
                }
                finally
                {
                    canvas.UnlockBits(data);
                }

                scSendFrame(_cam, bgr);
            }
            catch (Exception ex)
            {
                _lastError = ex.Message;
            }
        }
    }

    public static bool RegisterVirtualCamera(out string error)
    {
        error = "";
        string dllPath = Path.Combine(AppContext.BaseDirectory, DllName);
        if (!File.Exists(dllPath))
        {
            error = "softcam.dll not found beside PCConnector.exe. Install the latest PCConnector-Setup-x64.exe release.";
            return false;
        }
        try
        {
            var p = Process.Start(new ProcessStartInfo("regsvr32.exe", $"/s \"{dllPath}\"")
            {
                UseShellExecute = true,
                Verb = "runas"
            });
            p?.WaitForExit(15000);
            return p == null || p.ExitCode == 0;
        }
        catch (Exception ex)
        {
            error = ex.Message;
            return false;
        }
    }

    public void Stop()
    {
        lock (_lock)
        {
            CleanupUnlocked();
        }
    }

    private void CleanupUnlocked()
    {
        _graphics?.Dispose();
        _graphics = null;
        _canvas?.Dispose();
        _canvas = null;
        _bgrBuffer = null;
        if (_cam != IntPtr.Zero)
        {
            try { scDeleteCamera(_cam); } catch { }
            _cam = IntPtr.Zero;
        }
    }

    public void Dispose() => Stop();
}
