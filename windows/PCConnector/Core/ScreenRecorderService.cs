using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Net.Http;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Media.Imaging;
using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace PCConnector.Core;

public enum RecordingMode
{
    FullScreen = 0,
    SingleWindow = 1,
    Region = 2
}

public sealed class RecordingTarget
{
    public RecordingMode Mode { get; init; } = RecordingMode.FullScreen;
    public IntPtr WindowHandle { get; init; }
    public uint ProcessId { get; init; }
    public string WindowTitle { get; init; } = "";
    public Rectangle Region { get; init; }
    public string DisplayName { get; init; } = "Full Screen";
}

/// <summary>
/// Built-in zero-driver Windows screen recorder.
/// Supports Full Screen, Single App Window (even behind other apps), and Selected Region modes.
/// Uses Windows Per-Process Audio Loopback (mute-safe, single-app capable on Win 10 20348+ / Win 11)
/// with automatic fallback to WASAPI system loopback, plus optional Microphone & Phone Camera PiP.
/// Requires NO OBS Studio, NO VB-Cable, and NO external drivers.
/// </summary>
public sealed class ScreenRecorderService : IDisposable
{
    private const int SampleRate = 24000;
    private const int Channels = 1;
    private const int BlockAlign = 2; // 16-bit mono
    private const int TargetFps = 12;
    private const int MaxVideoWidth = 1280;
    private static readonly Guid IeeeFloatSubFormat = new("00000003-0000-0010-8000-00805f9b34fb");
    private static readonly HttpClient CamHttp = new() { Timeout = Timeout.InfiniteTimeSpan };

    [DllImport("user32.dll")]
    private static extern int GetSystemMetrics(int nIndex);

    private readonly object _stateLock = new();
    private readonly object _sysAudioLock = new();
    private readonly object _micAudioLock = new();
    private readonly object _camLock = new();

    private readonly Queue<float> _sysQueue = new(SampleRate * 2);
    private readonly Queue<float> _micQueue = new(SampleRate * 2);
    private byte[]? _latestCamJpeg;

    private CancellationTokenSource? _recordCts;
    private CancellationTokenSource? _camCts;
    private Task? _recordTask;
    private WasapiLoopbackCapture? _sysCapture;
    private PerProcessAudioCapture? _procCapture;
    private WaveInEvent? _micCapture;

    private volatile bool _isRecording;
    private volatile bool _isPaused;
    private volatile bool _recordSystemAudio = true;
    private volatile bool _recordMic = false;
    private volatile bool _includePhoneCam = false;
    private volatile bool _mirrorPhoneCam = true;
    private volatile int _camRotationDeg = 0;
    private string _cameraUrl = "";
    private readonly Stopwatch _elapsed = new();
    private RecordingTarget _currentTarget = new();

    public bool IsRecording => _isRecording;
    public bool IsPaused => _isPaused;
    public RecordingTarget CurrentTarget => _currentTarget;
    public string ActiveAudioMode { get; private set; } = "";
    public bool RecordSystemAudio
    {
        get => _recordSystemAudio;
        set
        {
            _recordSystemAudio = value;
            if (!value) lock (_sysAudioLock) { _sysQueue.Clear(); }
            OnStateChanged?.Invoke();
        }
    }

    public bool RecordMic
    {
        get => _recordMic;
        set
        {
            _recordMic = value;
            if (!value) lock (_micAudioLock) { _micQueue.Clear(); }
            if (_isRecording && !_isPaused)
            {
                if (value) StartMicCapture();
                else StopMicCapture();
            }
            else if (!value)
            {
                StopMicCapture();
            }
            OnStateChanged?.Invoke();
        }
    }

    public bool IncludePhoneCamera
    {
        get => _includePhoneCam;
        set
        {
            _includePhoneCam = value;
            if (value && !string.IsNullOrWhiteSpace(_cameraUrl))
            {
                StartCameraStream(_cameraUrl);
            }
            else if (!value)
            {
                StopCameraStream();
            }
            OnStateChanged?.Invoke();
        }
    }

    public bool MirrorPhoneCamera
    {
        get => _mirrorPhoneCam;
        set => _mirrorPhoneCam = value;
    }

    public int CameraRotationDeg
    {
        get => _camRotationDeg;
        set => _camRotationDeg = value;
    }

    public string CameraUrl
    {
        get => _cameraUrl;
        set
        {
            _cameraUrl = value?.Trim() ?? "";
            if (_includePhoneCam && !string.IsNullOrWhiteSpace(_cameraUrl))
            {
                StartCameraStream(_cameraUrl);
            }
        }
    }

    public string LastSavedFile { get; private set; } = "";
    public string LastError { get; private set; } = "";
    public TimeSpan Elapsed => _elapsed.Elapsed;

    public string OutputDirectory
    {
        get
        {
            string videos = Environment.GetFolderPath(Environment.SpecialFolder.MyVideos);
            if (string.IsNullOrWhiteSpace(videos))
                videos = Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments);
            return Path.Combine(videos, "PC Connector Recordings");
        }
    }

    public Action? OnStateChanged { get; set; }
    public Action<BitmapImage?>? OnCameraFrame { get; set; }
    public Action<byte[]>? OnRawCameraJpeg { get; set; }
    public Action<string>? OnRecordingSaved { get; set; }
    public Action<string>? OnAutoStopped { get; set; }

    public bool Start(RecordingTarget? target = null)
    {
        lock (_stateLock)
        {
            if (_isRecording)
            {
                if (_isPaused)
                {
                    ResumeInternal();
                    OnStateChanged?.Invoke();
                }
                return true;
            }
            LastError = "";
            ActiveAudioMode = "";
            _currentTarget = target ?? new RecordingTarget();

            if (_currentTarget.Mode == RecordingMode.SingleWindow &&
                !WindowCaptureHelper.IsWindowAlive(_currentTarget.WindowHandle))
            {
                LastError = "Selected app window is closed.";
                OnStateChanged?.Invoke();
                return false;
            }

            try
            {
                Directory.CreateDirectory(OutputDirectory);
                string fileName = $"PCConnector_{DateTime.Now:yyyyMMdd_HHmmss}.avi";
                string outPath = Path.Combine(OutputDirectory, fileName);

                lock (_sysAudioLock) { _sysQueue.Clear(); }
                lock (_micAudioLock) { _micQueue.Clear(); }

                _recordCts = new CancellationTokenSource();
                var ct = _recordCts.Token;

                var activeTarget = _currentTarget;
                StartSysAudioCapture(activeTarget);
                if (_recordMic) StartMicCapture();
                if (_includePhoneCam && !string.IsNullOrWhiteSpace(_cameraUrl))
                {
                    StartCameraStream(_cameraUrl);
                }

                _isPaused = false;
                _isRecording = true;
                _elapsed.Restart();
                _recordTask = Task.Run(() => RecordLoop(outPath, activeTarget, ct), ct);
                OnStateChanged?.Invoke();
                return true;
            }
            catch (Exception ex)
            {
                LastError = ex.Message;
                _isRecording = false;
                _isPaused = false;
                StopSysAudioCapture();
                StopMicCapture();
                OnStateChanged?.Invoke();
                return false;
            }
        }
    }

    public void Pause()
    {
        lock (_stateLock)
        {
            if (!_isRecording || _isPaused) return;
            _isPaused = true;
            _elapsed.Stop();
            lock (_sysAudioLock) { _sysQueue.Clear(); }
            lock (_micAudioLock) { _micQueue.Clear(); }
        }
        OnStateChanged?.Invoke();
    }

    public void Resume()
    {
        lock (_stateLock)
        {
            if (!_isRecording || !_isPaused) return;
            ResumeInternal();
        }
        OnStateChanged?.Invoke();
    }

    private void ResumeInternal()
    {
        lock (_sysAudioLock) { _sysQueue.Clear(); }
        lock (_micAudioLock) { _micQueue.Clear(); }
        if (_recordMic && _micCapture == null)
        {
            StartMicCapture();
        }
        _isPaused = false;
        _elapsed.Start();
    }

    public void TogglePause()
    {
        if (!_isRecording) return;
        if (_isPaused) Resume();
        else Pause();
    }

    public void Stop()
    {
        Task? taskToWait;
        lock (_stateLock)
        {
            if (!_isRecording) return;
            _isPaused = false;
            _isRecording = false;
            _recordCts?.Cancel();
            taskToWait = _recordTask;
        }

        try { taskToWait?.Wait(3000); } catch { }
        _elapsed.Stop();
        StopSysAudioCapture();
        StopMicCapture();
        _recordCts?.Dispose();
        _recordCts = null;
        _recordTask = null;
        OnStateChanged?.Invoke();
    }

    public void EnsureCameraPreview(bool active, string url)
    {
        _cameraUrl = url?.Trim() ?? "";
        if (active && !string.IsNullOrWhiteSpace(_cameraUrl))
        {
            StartCameraStream(_cameraUrl);
        }
        else if (!active && !_includePhoneCam)
        {
            StopCameraStream();
        }
    }

    private void StartSysAudioCapture(RecordingTarget target)
    {
        StopSysAudioCapture();

        // 1. Prefer Windows native Per-Process Audio Loopback (mute-safe, taps software mix before speaker mute/volume):
        //    - SingleWindow mode: ONLY target app's process tree audio (e.g. Chrome + all Chrome audio subprocesses).
        //    - FullScreen/Region mode: ALL apps' software audio excluding our own process.
        try
        {
            bool singleApp = target.Mode == RecordingMode.SingleWindow && target.ProcessId > 0;
            uint pid = singleApp ? target.ProcessId : (uint)Environment.ProcessId;
            var procCap = new PerProcessAudioCapture
            {
                OnAudioData = (buf, bytes, rate, ch, isFloat, bps) =>
                {
                    if (!_isRecording || _isPaused || !_recordSystemAudio || bytes <= 0) return;
                    PushResampledToQueue(_sysQueue, _sysAudioLock, buf, bytes, rate, ch, isFloat, bps);
                }
            };
            if (procCap.Start(pid, includeProcessTree: singleApp))
            {
                _procCapture = procCap;
                ActiveAudioMode = singleApp ? "Single App Audio (Mute-Safe)" : "PC Audio (Mute-Safe)";
                return;
            }
            procCap.Dispose();
        }
        catch { }

        // 2. Fallback for older Windows 10 builds (< 20348): standard WASAPI Loopback
        try
        {
            using var enumerator = new MMDeviceEnumerator();
            var device = enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
            var cap = new WasapiLoopbackCapture(device);
            var fmt = cap.WaveFormat;
            int srcRate = Math.Max(fmt.SampleRate, SampleRate);
            int channels = Math.Max(fmt.Channels, 1);
            bool isFloat = fmt.Encoding == WaveFormatEncoding.IeeeFloat ||
                           (fmt is WaveFormatExtensible ext && ext.SubFormat == IeeeFloatSubFormat) ||
                           fmt.BitsPerSample == 32;
            int bps = Math.Max(fmt.BitsPerSample / 8, 2);

            cap.DataAvailable += (_, args) =>
            {
                if (!_isRecording || _isPaused || !_recordSystemAudio || args.BytesRecorded <= 0) return;
                PushResampledToQueue(_sysQueue, _sysAudioLock, args.Buffer, args.BytesRecorded, srcRate, channels, isFloat, bps);
            };
            cap.StartRecording();
            _sysCapture = cap;
            ActiveAudioMode = "PC Loopback Audio";
        }
        catch
        {
            ActiveAudioMode = "";
            // Continue recording video/mic even if loopback device unavailable
        }
    }

    private void StopSysAudioCapture()
    {
        var proc = _procCapture;
        _procCapture = null;
        if (proc != null)
        {
            try { proc.Stop(); } catch { }
            try { proc.Dispose(); } catch { }
        }

        var cap = _sysCapture;
        _sysCapture = null;
        if (cap != null)
        {
            try { cap.StopRecording(); } catch { }
            try { cap.Dispose(); } catch { }
        }
    }

    private void StartMicCapture()
    {
        StopMicCapture();
        try
        {
            var mic = new WaveInEvent
            {
                WaveFormat = new WaveFormat(SampleRate, 16, 1),
                BufferMilliseconds = 40
            };
            mic.DataAvailable += (_, args) =>
            {
                if (!_isRecording || _isPaused || !_recordMic || args.BytesRecorded <= 0) return;
                PushResampledToQueue(_micQueue, _micAudioLock, args.Buffer, args.BytesRecorded, SampleRate, 1, false, 2);
            };
            mic.StartRecording();
            _micCapture = mic;
        }
        catch (Exception ex)
        {
            LastError = $"Mic: {ex.Message}";
        }
    }

    private void StopMicCapture()
    {
        var mic = _micCapture;
        _micCapture = null;
        if (mic != null)
        {
            try { mic.StopRecording(); } catch { }
            try { mic.Dispose(); } catch { }
        }
    }

    private static void PushResampledToQueue(
        Queue<float> queue,
        object qLock,
        byte[] buffer,
        int bytesRecorded,
        int srcRate,
        int channels,
        bool isFloat,
        int bytesPerSample)
    {
        int frameBytes = bytesPerSample * channels;
        if (frameBytes <= 0) return;
        int totalFrames = bytesRecorded / frameBytes;
        if (totalFrames <= 0) return;

        double step = srcRate / (double)SampleRate;
        int outCount = Math.Max(1, (int)(totalFrames / step));

        lock (qLock)
        {
            for (int i = 0; i < outCount; i++)
            {
                int srcFrame = Math.Min((int)(i * step), totalFrames - 1);
                int offBase = srcFrame * frameBytes;
                double sum = 0;
                for (int c = 0; c < channels; c++)
                {
                    int off = offBase + c * bytesPerSample;
                    if (isFloat && off + 4 <= bytesRecorded)
                        sum += BitConverter.ToSingle(buffer, off);
                    else if (bytesPerSample == 3 && off + 3 <= bytesRecorded)
                        sum += ((buffer[off + 2] << 24) | (buffer[off + 1] << 16) | (buffer[off] << 8)) / 2147483648.0;
                    else if (bytesPerSample == 2 && off + 2 <= bytesRecorded)
                        sum += BitConverter.ToInt16(buffer, off) / 32768.0;
                }
                if (queue.Count > SampleRate * 2) queue.Dequeue();
                queue.Enqueue((float)Math.Clamp(sum / channels, -1.0, 1.0));
            }
        }
    }

    private byte[] PullMixedPcm(int sampleCount)
    {
        byte[] pcm = new byte[sampleCount * 2];
        lock (_sysAudioLock)
        {
            lock (_micAudioLock)
            {
                for (int i = 0; i < sampleCount; i++)
                {
                    float sys = _recordSystemAudio && _sysQueue.Count > 0 ? _sysQueue.Dequeue() : 0f;
                    float mic = _recordMic && _micQueue.Count > 0 ? _micQueue.Dequeue() : 0f;
                    float mixed = Math.Clamp(sys + mic, -1f, 1f);
                    short s = (short)(mixed * 32767f);
                    pcm[i * 2] = (byte)(s & 0xFF);
                    pcm[i * 2 + 1] = (byte)((s >> 8) & 0xFF);
                }
            }
        }
        return pcm;
    }

    private void StartCameraStream(string url)
    {
        StopCameraStream();
        if (!url.StartsWith("http://", StringComparison.OrdinalIgnoreCase) &&
            !url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
        {
            url = "http://" + url;
        }
        _camCts = new CancellationTokenSource();
        var ct = _camCts.Token;
        _ = Task.Run(() => CamLoopAsync(url, ct), ct);
    }

    public void StopCameraStream()
    {
        var old = _camCts;
        _camCts = null;
        if (old != null)
        {
            try { old.Cancel(); } catch { }
            old.Dispose();
        }
        lock (_camLock) { _latestCamJpeg = null; }
        OnCameraFrame?.Invoke(null);
    }

    private async Task CamLoopAsync(string url, CancellationToken ct)
    {
        try
        {
            using var resp = await CamHttp.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, ct);
            resp.EnsureSuccessStatusCode();
            using var stream = await resp.Content.ReadAsStreamAsync(ct);

            var buf = new byte[16384];
            using var frameBuf = new MemoryStream(128 * 1024);
            bool inFrame = false;
            byte prev = 0;

            while (!ct.IsCancellationRequested)
            {
                int n = await stream.ReadAsync(buf, ct);
                if (n <= 0) break;

                for (int i = 0; i < n; i++)
                {
                    byte b = buf[i];
                    if (!inFrame)
                    {
                        if (prev == 0xFF && b == 0xD8)
                        {
                            inFrame = true;
                            frameBuf.SetLength(0);
                            frameBuf.WriteByte(0xFF);
                            frameBuf.WriteByte(0xD8);
                        }
                    }
                    else
                    {
                        if (frameBuf.Length < 4 * 1024 * 1024)
                            frameBuf.WriteByte(b);
                        else
                        {
                            inFrame = false;
                            frameBuf.SetLength(0);
                            prev = b;
                            continue;
                        }

                        if (prev == 0xFF && b == 0xD9)
                        {
                            byte[] jpeg = frameBuf.ToArray();
                            inFrame = false;
                            frameBuf.SetLength(0);

                            lock (_camLock) { _latestCamJpeg = jpeg; }
                            OnRawCameraJpeg?.Invoke(jpeg);

                            try
                            {
                                using var ms = new MemoryStream(jpeg, false);
                                var bmp = new BitmapImage();
                                bmp.BeginInit();
                                bmp.CacheOption = BitmapCacheOption.OnLoad;
                                bmp.StreamSource = ms;
                                bmp.EndInit();
                                bmp.Freeze();
                                OnCameraFrame?.Invoke(bmp);
                            }
                            catch { }
                        }
                    }
                    prev = b;
                }
            }
        }
        catch { }
    }

    private void RecordLoop(string outputPath, RecordingTarget target, CancellationToken ct)
    {
        int srcX = 0, srcY = 0;
        int srcW, srcH;

        if (target.Mode == RecordingMode.Region && target.Region.Width >= 64 && target.Region.Height >= 64)
        {
            int vx = GetSystemMetrics(76); // SM_XVIRTUALSCREEN
            int vy = GetSystemMetrics(77); // SM_YVIRTUALSCREEN
            int vw = Math.Max(GetSystemMetrics(78), 640); // SM_CXVIRTUALSCREEN
            int vh = Math.Max(GetSystemMetrics(79), 480); // SM_CYVIRTUALSCREEN

            srcX = Math.Clamp(target.Region.X, vx, vx + vw - 64);
            srcY = Math.Clamp(target.Region.Y, vy, vy + vh - 64);
            srcW = Math.Clamp(target.Region.Width, 64, vx + vw - srcX);
            srcH = Math.Clamp(target.Region.Height, 64, vy + vh - srcY);
        }
        else if (target.Mode == RecordingMode.SingleWindow &&
                 WindowCaptureHelper.TryGetWindowBounds(target.WindowHandle, out var wb) &&
                 wb.Width >= 100 && wb.Height >= 80)
        {
            srcW = wb.Width;
            srcH = wb.Height;
        }
        else
        {
            srcW = Math.Max(GetSystemMetrics(0), 640);
            srcH = Math.Max(GetSystemMetrics(1), 480);
        }

        int vidW = srcW > MaxVideoWidth ? MaxVideoWidth : srcW;
        int vidH = (int)Math.Round(srcH * (vidW / (double)Math.Max(srcW, 1)));
        vidW &= ~1;
        vidH &= ~1;
        if (vidW < 320 && target.Mode != RecordingMode.Region) vidW = 320;
        if (vidH < 240 && target.Mode != RecordingMode.Region) vidH = 240;
        if (vidW < 64) vidW = 64;
        if (vidH < 64) vidH = 64;

        var jpegCodec = ImageCodecInfo.GetImageEncoders().First(c => c.FormatID == ImageFormat.Jpeg.Guid);
        using var jpegParams = new EncoderParameters(1);
        jpegParams.Param[0] = new EncoderParameter(System.Drawing.Imaging.Encoder.Quality, 72L);

        using var rawScreen = target.Mode == RecordingMode.SingleWindow
            ? new Bitmap(16, 16, PixelFormat.Format24bppRgb)
            : new Bitmap(srcW, srcH, PixelFormat.Format24bppRgb);
        using var gScreen = Graphics.FromImage(rawScreen);
        using var outFrame = new Bitmap(vidW, vidH, PixelFormat.Format24bppRgb);
        using var gOut = Graphics.FromImage(outFrame);
        gOut.InterpolationMode = InterpolationMode.Bilinear;
        gOut.SmoothingMode = SmoothingMode.AntiAlias;
        gOut.Clear(Color.FromArgb(11, 18, 32));

        using var fs = new FileStream(outputPath, FileMode.Create, FileAccess.ReadWrite, FileShare.Read);
        using var bw = new BinaryWriter(fs, Encoding.ASCII, leaveOpen: true);

        // Write placeholder AVI headers (patched accurately at Stop)
        var writer = new AviMuxWriter(bw, fs, vidW, vidH, TargetFps, SampleRate, Channels, BlockAlign);
        writer.WriteHeaders();

        var frameSw = Stopwatch.StartNew();
        double frameIntervalMs = 1000.0 / TargetFps;
        long totalFrames = 0;
        long totalAudioSamples = 0;
        bool autoClosed = false;
        bool hasLastValidWindowFrame = false;

        try
        {
            while (!ct.IsCancellationRequested && _isRecording)
            {
                if (_isPaused)
                {
                    Thread.Sleep(50);
                    continue;
                }

                // Auto-stop and save cleanly if the recorded single app window was closed
                if (target.Mode == RecordingMode.SingleWindow &&
                    !WindowCaptureHelper.IsWindowAlive(target.WindowHandle))
                {
                    autoClosed = true;
                    break;
                }

                long frameStartMs = frameSw.ElapsedMilliseconds;

                // 1. Capture frame according to selected source mode
                if (target.Mode == RecordingMode.SingleWindow)
                {
                    using var winBmp = WindowCaptureHelper.CaptureWindow(target.WindowHandle);
                    if (winBmp != null)
                    {
                        DrawFitCentered(gOut, winBmp, vidW, vidH);
                        hasLastValidWindowFrame = true;
                    }
                    else if (!hasLastValidWindowFrame)
                    {
                        // Window started minimized — clean dark placeholder until restored
                        gOut.Clear(Color.FromArgb(11, 18, 32));
                    }
                    // When minimized after recording began, outFrame retains the last valid frame (never flashes black)
                }
                else
                {
                    gScreen.CopyFromScreen(srcX, srcY, 0, 0, new Size(srcW, srcH), CopyPixelOperation.SourceCopy);
                    gOut.DrawImage(rawScreen, 0, 0, vidW, vidH);
                }

                // 2. Optional live Phone Camera PiP bubble composited right onto video frame
                if (_includePhoneCam)
                {
                    byte[]? camBytes;
                    lock (_camLock) { camBytes = _latestCamJpeg; }
                    if (camBytes != null && camBytes.Length > 0)
                    {
                        DrawCameraPip(gOut, camBytes, vidW, vidH);
                    }
                }

                // 3. Encode video frame to JPEG & write AVI '00dc' chunk
                using var ms = new MemoryStream(128 * 1024);
                outFrame.Save(ms, jpegCodec, jpegParams);
                writer.WriteVideoChunk(ms.ToArray());
                totalFrames++;

                // 4. Keep audio strictly locked to pause-aware recording elapsed time
                long expectedSamples = (long)(_elapsed.Elapsed.TotalSeconds * SampleRate);
                long deficit = expectedSamples - totalAudioSamples;
                if (deficit > 200)
                {
                    int samplesNow = (int)Math.Clamp(deficit, 200, SampleRate / 2);
                    byte[] pcm = PullMixedPcm(samplesNow);
                    writer.WriteAudioChunk(pcm);
                    totalAudioSamples += samplesNow;
                }

                long spent = frameSw.ElapsedMilliseconds - frameStartMs;
                int sleepMs = (int)Math.Max(0, frameIntervalMs - spent);
                if (sleepMs > 0)
                {
                    Thread.Sleep(sleepMs);
                }
            }
        }
        catch (Exception ex)
        {
            LastError = ex.Message;
        }
        finally
        {
            long elapsedMs = Math.Max(_elapsed.ElapsedMilliseconds, 100);
            writer.FinalizeFile(totalFrames, totalAudioSamples, elapsedMs);
            fs.Flush();
            LastSavedFile = outputPath;

            if (autoClosed)
            {
                _isPaused = false;
                _isRecording = false;
                _elapsed.Stop();
                StopSysAudioCapture();
                StopMicCapture();
                OnAutoStopped?.Invoke(outputPath);
                OnStateChanged?.Invoke();
            }

            if (totalFrames > 0)
            {
                OnRecordingSaved?.Invoke(outputPath);
            }
        }
    }

    private static void DrawFitCentered(Graphics g, Bitmap src, int dstW, int dstH)
    {
        g.Clear(Color.FromArgb(11, 18, 32));
        double scale = Math.Min(dstW / (double)Math.Max(src.Width, 1), dstH / (double)Math.Max(src.Height, 1));
        int drawW = Math.Max(1, (int)Math.Round(src.Width * scale));
        int drawH = Math.Max(1, (int)Math.Round(src.Height * scale));
        int ox = (dstW - drawW) / 2;
        int oy = (dstH - drawH) / 2;
        g.DrawImage(src, ox, oy, drawW, drawH);
    }

    private void DrawCameraPip(Graphics g, byte[] jpegBytes, int vidW, int vidH)
    {
        try
        {
            using var ms = new MemoryStream(jpegBytes, false);
            using var camImg = Image.FromStream(ms);

            int rot = _camRotationDeg % 360;
            if (rot == 90) camImg.RotateFlip(RotateFlipType.Rotate90FlipNone);
            else if (rot == 180) camImg.RotateFlip(RotateFlipType.Rotate180FlipNone);
            else if (rot == 270) camImg.RotateFlip(RotateFlipType.Rotate270FlipNone);
            if (_mirrorPhoneCam) camImg.RotateFlip(RotateFlipType.RotateNoneFlipX);

            int pipW = Math.Max(160, (int)(vidW * 0.21));
            int pipH = Math.Max(120, (int)(pipW * (camImg.Height / (double)Math.Max(camImg.Width, 1))));
            if (pipH > vidH * 0.34)
            {
                pipH = (int)(vidH * 0.34);
                pipW = (int)(pipH * (camImg.Width / (double)Math.Max(camImg.Height, 1)));
            }

            int margin = 20;
            int x = vidW - pipW - margin;
            int y = vidH - pipH - margin;
            var rect = new Rectangle(x, y, pipW, pipH);

            using var path = CreateRoundedRect(rect, 14);
            var prevClip = g.Clip;
            g.SetClip(path);
            g.DrawImage(camImg, rect);
            g.Clip = prevClip;

            using var borderPen = new Pen(Color.FromArgb(230, 56, 189, 248), 3f);
            g.DrawPath(borderPen, path);
        }
        catch { }
    }

    private static GraphicsPath CreateRoundedRect(Rectangle r, int radius)
    {
        var path = new GraphicsPath();
        int d = radius * 2;
        path.AddArc(r.X, r.Y, d, d, 180, 90);
        path.AddArc(r.Right - d, r.Y, d, d, 270, 90);
        path.AddArc(r.Right - d, r.Bottom - d, d, d, 0, 90);
        path.AddArc(r.X, r.Bottom - d, d, d, 90, 90);
        path.CloseFigure();
        return path;
    }

    public void Dispose()
    {
        Stop();
        StopCameraStream();
    }

    private sealed class AviMuxWriter
    {
        private readonly BinaryWriter _bw;
        private readonly FileStream _fs;
        private readonly int _w, _h, _fps, _sampleRate, _channels, _blockAlign;
        private readonly List<(string ChunkId, uint Flags, uint Offset, uint Length)> _index = new(2048);

        private long _riffSizePos;
        private long _avihMicroSecPos;
        private long _avihTotalFramesPos;
        private long _vidRatePos;
        private long _vidScalePos;
        private long _vidLengthPos;
        private long _audLengthPos;
        private long _moviSizePos;
        private long _moviTagStartPos;

        public AviMuxWriter(BinaryWriter bw, FileStream fs, int w, int h, int fps, int sampleRate, int channels, int blockAlign)
        {
            _bw = bw; _fs = fs; _w = w; _h = h; _fps = fps;
            _sampleRate = sampleRate; _channels = channels; _blockAlign = blockAlign;
        }

        private void Tag(string s) => _bw.Write(Encoding.ASCII.GetBytes(s));

        public void WriteHeaders()
        {
            Tag("RIFF");
            _riffSizePos = _fs.Position; _bw.Write(0u);
            Tag("AVI ");

            Tag("LIST");
            long hdrlSizePos = _fs.Position; _bw.Write(0u);
            long hdrlStart = _fs.Position;
            Tag("hdrl");

            // avih (56 bytes)
            Tag("avih"); _bw.Write(56u);
            _avihMicroSecPos = _fs.Position; _bw.Write((uint)(1_000_000 / _fps));
            _bw.Write((uint)(_w * _h * 3)); // dwMaxBytesPerSec
            _bw.Write(0u);                  // dwPaddingGranularity
            _bw.Write(0x10u);               // AVIF_HASINDEX
            _avihTotalFramesPos = _fs.Position; _bw.Write(0u);
            _bw.Write(0u);                  // dwInitialFrames
            _bw.Write(2u);                  // dwStreams (video + audio)
            _bw.Write((uint)(_w * _h));     // dwSuggestedBufferSize
            _bw.Write((uint)_w);
            _bw.Write((uint)_h);
            _bw.Write(0u); _bw.Write(0u); _bw.Write(0u); _bw.Write(0u);

            // Video stream LIST strl
            Tag("LIST");
            long strlVidSizePos = _fs.Position; _bw.Write(0u);
            long strlVidStart = _fs.Position;
            Tag("strl");

            Tag("strh"); _bw.Write(56u);
            Tag("vids"); Tag("MJPG");
            _bw.Write(0u);                  // dwFlags
            _bw.Write((ushort)0);           // wPriority
            _bw.Write((ushort)0);           // wLanguage
            _bw.Write(0u);                  // dwInitialFrames
            _vidScalePos = _fs.Position; _bw.Write(1u);
            _vidRatePos = _fs.Position; _bw.Write((uint)_fps);
            _bw.Write(0u);                  // dwStart
            _vidLengthPos = _fs.Position; _bw.Write(0u);
            _bw.Write((uint)(_w * _h));     // dwSuggestedBufferSize
            _bw.Write(0xFFFFFFFFu);         // dwQuality
            _bw.Write(0u);                  // dwSampleSize
            _bw.Write((short)0); _bw.Write((short)0); _bw.Write((short)_w); _bw.Write((short)_h);

            Tag("strf"); _bw.Write(40u);
            _bw.Write(40u);                 // biSize
            _bw.Write(_w);
            _bw.Write(_h);
            _bw.Write((ushort)1);           // biPlanes
            _bw.Write((ushort)24);          // biBitCount
            Tag("MJPG");                    // biCompression
            _bw.Write((uint)(_w * _h * 3)); // biSizeImage
            _bw.Write(0); _bw.Write(0); _bw.Write(0u); _bw.Write(0u);

            PatchSize(strlVidSizePos, strlVidStart);

            // Audio stream LIST strl
            Tag("LIST");
            long strlAudSizePos = _fs.Position; _bw.Write(0u);
            long strlAudStart = _fs.Position;
            Tag("strl");

            Tag("strh"); _bw.Write(56u);
            Tag("auds"); _bw.Write(0u);     // fccHandler = 0 for PCM
            _bw.Write(0u);                  // dwFlags
            _bw.Write((ushort)0);           // wPriority
            _bw.Write((ushort)0);           // wLanguage
            _bw.Write(0u);                  // dwInitialFrames
            _bw.Write((uint)_blockAlign);   // dwScale
            _bw.Write((uint)(_sampleRate * _blockAlign)); // dwRate
            _bw.Write(0u);                  // dwStart
            _audLengthPos = _fs.Position; _bw.Write(0u);
            _bw.Write((uint)(_sampleRate * _blockAlign / 4)); // dwSuggestedBufferSize
            _bw.Write(0xFFFFFFFFu);         // dwQuality
            _bw.Write((uint)_blockAlign);   // dwSampleSize
            _bw.Write((short)0); _bw.Write((short)0); _bw.Write((short)0); _bw.Write((short)0);

            Tag("strf"); _bw.Write(18u);
            _bw.Write((ushort)1);           // PCM
            _bw.Write((ushort)_channels);
            _bw.Write((uint)_sampleRate);
            _bw.Write((uint)(_sampleRate * _blockAlign));
            _bw.Write((ushort)_blockAlign);
            _bw.Write((ushort)16);          // wBitsPerSample
            _bw.Write((ushort)0);           // cbSize

            PatchSize(strlAudSizePos, strlAudStart);
            PatchSize(hdrlSizePos, hdrlStart);

            // movi LIST
            Tag("LIST");
            _moviSizePos = _fs.Position; _bw.Write(0u);
            _moviTagStartPos = _fs.Position;
            Tag("movi");
        }

        public void WriteVideoChunk(byte[] jpeg)
        {
            uint offset = (uint)(_fs.Position - _moviTagStartPos);
            Tag("00dc");
            _bw.Write((uint)jpeg.Length);
            _bw.Write(jpeg);
            if ((jpeg.Length & 1) == 1) _bw.Write((byte)0);
            _index.Add(("00dc", 0x10u, offset, (uint)jpeg.Length));
        }

        public void WriteAudioChunk(byte[] pcm)
        {
            uint offset = (uint)(_fs.Position - _moviTagStartPos);
            Tag("01wb");
            _bw.Write((uint)pcm.Length);
            _bw.Write(pcm);
            if ((pcm.Length & 1) == 1) _bw.Write((byte)0);
            _index.Add(("01wb", 0x10u, offset, (uint)pcm.Length));
        }

        public void FinalizeFile(long totalFrames, long totalAudioSamples, long elapsedMs)
        {
            PatchSize(_moviSizePos, _moviTagStartPos);

            // idx1 index
            Tag("idx1");
            _bw.Write((uint)(_index.Count * 16));
            foreach (var entry in _index)
            {
                Tag(entry.ChunkId);
                _bw.Write(entry.Flags);
                _bw.Write(entry.Offset);
                _bw.Write(entry.Length);
            }

            long endPos = _fs.Position;

            // Patch exact frame rate from wall-clock elapsed time for locked A/V sync
            uint frames = (uint)Math.Max(totalFrames, 1);
            uint scale = (uint)Math.Max(elapsedMs, 1);
            uint rate = (uint)Math.Min(uint.MaxValue, (ulong)frames * 1000UL);
            uint microSecPerFrame = (uint)Math.Max(1000, elapsedMs * 1000L / frames);

            _fs.Position = _avihMicroSecPos; _bw.Write(microSecPerFrame);
            _fs.Position = _avihTotalFramesPos; _bw.Write((uint)totalFrames);
            _fs.Position = _vidScalePos; _bw.Write(scale);
            _fs.Position = _vidRatePos; _bw.Write(rate);
            _fs.Position = _vidLengthPos; _bw.Write((uint)totalFrames);
            _fs.Position = _audLengthPos; _bw.Write((uint)totalAudioSamples);

            _fs.Position = _riffSizePos;
            _bw.Write((uint)(endPos - 8));
            _fs.Position = endPos;
        }

        private void PatchSize(long sizeFieldPos, long contentStartPos)
        {
            long cur = _fs.Position;
            _fs.Position = sizeFieldPos;
            _bw.Write((uint)(cur - contentStartPos));
            _fs.Position = cur;
        }
    }
}
