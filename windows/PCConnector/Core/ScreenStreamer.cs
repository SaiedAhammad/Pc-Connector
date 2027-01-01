using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Windows;

namespace PCConnector.Core;

public sealed class ScreenStreamer : IDisposable
{
    private readonly Func<byte[], Task> _sendFrameAsync;
    private CancellationTokenSource? _cts;
    private bool _running;
    private readonly ImageCodecInfo? _jpegCodec;

    public bool IsRunning => _running;

    public ScreenStreamer(Func<byte[], Task> sendFrameAsync)
    {
        _sendFrameAsync = sendFrameAsync;
        _jpegCodec = ImageCodecInfo.GetImageEncoders()
            .FirstOrDefault(c => c.FormatID == ImageFormat.Jpeg.Guid);
    }

    public void Start(int maxWidth = 960, long quality = 55, int fps = 8)
    {
        if (_running) return;
        _running = true;
        _cts = new CancellationTokenSource();
        var ct = _cts.Token;
        int delayMs = Math.Clamp(1000 / Math.Max(fps, 1), 80, 500);

        _ = Task.Run(async () =>
        {
            while (!ct.IsCancellationRequested && _running)
            {
                try
                {
                    byte[]? jpeg = CaptureScreenJpeg(maxWidth, quality);
                    if (jpeg != null && jpeg.Length > 0)
                    {
                        await _sendFrameAsync(jpeg);
                    }
                }
                catch
                {
                    // Skip single transient capture failure (e.g. UAC prompt or lock screen)
                }

                try
                {
                    await Task.Delay(delayMs, ct);
                }
                catch (OperationCanceledException)
                {
                    break;
                }
            }
            _running = false;
        }, ct);
    }

    public void Stop()
    {
        _running = false;
        try { _cts?.Cancel(); } catch { }
        try { _cts?.Dispose(); } catch { }
        _cts = null;
    }

    private byte[]? CaptureScreenJpeg(int maxWidth, long quality)
    {
        int srcLeft = (int)SystemParameters.VirtualScreenLeft;
        int srcTop = (int)SystemParameters.VirtualScreenTop;
        int srcWidth = Math.Max((int)SystemParameters.PrimaryScreenWidth, 1);
        int srcHeight = Math.Max((int)SystemParameters.PrimaryScreenHeight, 1);

        // Capture primary monitor cleanly for crisp remote viewing on phone
        int capLeft = 0;
        int capTop = 0;
        if (srcWidth <= 0 || srcHeight <= 0)
        {
            capLeft = srcLeft;
            capTop = srcTop;
            srcWidth = 1280;
            srcHeight = 720;
        }

        using var fullBmp = new Bitmap(srcWidth, srcHeight, PixelFormat.Format24bppRgb);
        using (var g = Graphics.FromImage(fullBmp))
        {
            g.CopyFromScreen(capLeft, capTop, 0, 0, new System.Drawing.Size(srcWidth, srcHeight), CopyPixelOperation.SourceCopy);
        }

        Bitmap targetBmp = fullBmp;
        Bitmap? resizedBmp = null;
        try
        {
            if (srcWidth > maxWidth)
            {
                int dstW = maxWidth;
                int dstH = Math.Max(1, (int)Math.Round(srcHeight * (maxWidth / (double)srcWidth)));
                resizedBmp = new Bitmap(dstW, dstH, PixelFormat.Format24bppRgb);
                using var rg = Graphics.FromImage(resizedBmp);
                rg.InterpolationMode = InterpolationMode.Bilinear;
                rg.CompositingQuality = CompositingQuality.HighSpeed;
                rg.DrawImage(fullBmp, 0, 0, dstW, dstH);
                targetBmp = resizedBmp;
            }

            using var ms = new MemoryStream(64 * 1024);
            if (_jpegCodec != null)
            {
                using var encParams = new EncoderParameters(1);
                encParams.Param[0] = new EncoderParameter(Encoder.Quality, Math.Clamp(quality, 25L, 85L));
                targetBmp.Save(ms, _jpegCodec, encParams);
            }
            else
            {
                targetBmp.Save(ms, ImageFormat.Jpeg);
            }
            return ms.ToArray();
        }
        finally
        {
            resizedBmp?.Dispose();
        }
    }

    public void Dispose() => Stop();
}
