using System.Threading.Channels;
using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace PCConnector.Core;

/// <summary>
/// Ultra-low-latency Windows 10/11 WASAPI loopback audio streamer (zero extra drivers).
/// Streams native 48kHz mono 16-bit PCM in 20ms frames (1920 bytes) with a strict
/// DropOldest channel (capacity 1) so audio stays live and never builds lag.
/// </summary>
public sealed class AudioStreamer : IDisposable
{
    public const int DefaultSampleRate = 48000;
    private const int FrameDurationMs = 20;
    private static readonly Guid IeeeFloatSubFormat = new("00000003-0000-0010-8000-00805f9b34fb");

    private readonly Func<byte[], Task> _sendPcmAsync;
    private WasapiLoopbackCapture? _capture;
    private MMDevice? _renderDevice;
    private Channel<byte[]>? _channel;
    private CancellationTokenSource? _cts;
    private Task? _senderTask;
    private readonly List<byte> _accum = new(8192);
    private readonly object _accumLock = new();

    private int _targetSampleRate = DefaultSampleRate;
    private int _targetChunkBytes = DefaultSampleRate / (1000 / FrameDurationMs) * 2; // 1920 bytes for 20ms @ 48kHz
    private bool _didMutePc;
    private bool _originalMuteState;
    private bool _muteRequested;
    private long _silentFramesWhileMuted;
    private volatile bool _running;

    public bool IsRunning => _running;
    public int ActiveSampleRate => _targetSampleRate;
    public string LastError { get; private set; } = "";

    public AudioStreamer(Func<byte[], Task> sendPcmAsync)
    {
        _sendPcmAsync = sendPcmAsync;
    }

    public bool Start(bool mutePcSpeakers = false, int sampleRate = DefaultSampleRate)
    {
        int normalizedRate = sampleRate is 24000 or 44100 or 48000 ? sampleRate : DefaultSampleRate;
        if (_running)
        {
            if (_targetSampleRate != normalizedRate)
            {
                Stop();
            }
            else
            {
                ApplyMutePreference(mutePcSpeakers);
                return true;
            }
        }

        LastError = "";
        _silentFramesWhileMuted = 0;
        _muteRequested = mutePcSpeakers;
        _targetSampleRate = normalizedRate;
        _targetChunkBytes = Math.Max(640, (_targetSampleRate * FrameDurationMs / 1000) * 2);

        try
        {
            using var enumerator = new MMDeviceEnumerator();
            var device = enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
            _renderDevice = device;

            var capture = new WasapiLoopbackCapture(device);
            var srcFormat = capture.WaveFormat;
            int channels = Math.Max(srcFormat.Channels, 1);
            int srcRate = Math.Max(srcFormat.SampleRate, 8000);
            bool isFloat = IsFloatFormat(srcFormat);

            // Capacity=1 DropOldest guarantees minimum latency (~20ms framing + zero backlog)
            var channel = Channel.CreateBounded<byte[]>(new BoundedChannelOptions(1)
            {
                SingleReader = true,
                SingleWriter = false,
                FullMode = BoundedChannelFullMode.DropOldest
            });
            _channel = channel;
            _cts = new CancellationTokenSource();
            var token = _cts.Token;

            _senderTask = Task.Run(async () =>
            {
                try
                {
                    await foreach (var frame in channel.Reader.ReadAllAsync(token))
                    {
                        if (!_running || token.IsCancellationRequested) break;
                        try
                        {
                            await _sendPcmAsync(frame);
                        }
                        catch
                        {
                            // Drop transient write failure rather than stalling audio
                        }
                    }
                }
                catch (OperationCanceledException)
                {
                }
            }, token);

            lock (_accumLock) { _accum.Clear(); }

            int chunkBytes = _targetChunkBytes;
            int targetRate = _targetSampleRate;

            capture.DataAvailable += (_, args) =>
            {
                if (!_running || args.BytesRecorded <= 0) return;
                byte[] pcm = ConvertToPcm16Mono(
                    args.Buffer,
                    args.BytesRecorded,
                    srcRate,
                    targetRate,
                    channels,
                    isFloat,
                    srcFormat.BitsPerSample,
                    out bool isSilent);

                if (pcm.Length == 0) return;

                // Only warn about Mute PC when Windows meter shows audio playing while loopback is dead silent
                bool meterActive = false;
                if (_didMutePc && isSilent)
                {
                    try { meterActive = _renderDevice != null && _renderDevice.AudioMeterInformation.MasterPeakValue > 0.01f; } catch { }
                }
                if (_didMutePc && isSilent && meterActive)
                {
                    _silentFramesWhileMuted++;
                    if (_silentFramesWhileMuted > 180)
                    {
                        LastError = "Mute PC চালু থাকায় আপনার অডিও ড্রাইভার লুপব্যাক মিউট করে দিচ্ছে — চাইলে ফোনের ‘Mute PC’ সুইচটি অফ করে দেখুন।";
                    }
                }
                else
                {
                    _silentFramesWhileMuted = 0;
                    if (LastError.Contains("Mute PC"))
                    {
                        LastError = "";
                    }
                }

                lock (_accumLock)
                {
                    _accum.AddRange(pcm);
                    // Hard cap at 2 frames (40ms) so stale audio can never accumulate
                    if (_accum.Count > chunkBytes * 2)
                    {
                        _accum.RemoveRange(0, _accum.Count - chunkBytes);
                    }
                    while (_accum.Count >= chunkBytes && _running)
                    {
                        byte[] chunk = new byte[chunkBytes];
                        _accum.CopyTo(0, chunk, 0, chunkBytes);
                        _accum.RemoveRange(0, chunkBytes);
                        channel.Writer.TryWrite(chunk);
                    }
                }
            };

            capture.RecordingStopped += (_, args) =>
            {
                if (args.Exception != null)
                {
                    LastError = args.Exception.Message;
                }
                _running = false;
                RestoreMuteIfNeeded();
            };

            _capture = capture;
            _running = true;
            capture.StartRecording();

            ApplyMutePreference(mutePcSpeakers);
            return true;
        }
        catch (Exception ex)
        {
            LastError = ex.Message;
            Stop();
            return false;
        }
    }

    private static bool IsFloatFormat(WaveFormat fmt)
    {
        if (fmt.Encoding == WaveFormatEncoding.IeeeFloat) return true;
        if (fmt is WaveFormatExtensible ext && ext.SubFormat == IeeeFloatSubFormat) return true;
        return fmt.BitsPerSample == 32;
    }

    private void ApplyMutePreference(bool mutePcSpeakers)
    {
        _muteRequested = mutePcSpeakers;
        try
        {
            if (_renderDevice == null) return;
            if (mutePcSpeakers)
            {
                if (!_didMutePc)
                {
                    _originalMuteState = _renderDevice.AudioEndpointVolume.Mute;
                    _renderDevice.AudioEndpointVolume.Mute = true;
                    _didMutePc = true;
                }
            }
            else
            {
                RestoreMuteIfNeeded();
            }
        }
        catch
        {
            // Ignore restricted endpoint mute errors
        }
    }

    private void RestoreMuteIfNeeded()
    {
        if (!_didMutePc) return;
        try
        {
            if (_renderDevice != null)
            {
                _renderDevice.AudioEndpointVolume.Mute = _originalMuteState;
            }
        }
        catch
        {
        }
        _didMutePc = false;
    }

    public void Stop()
    {
        _running = false;
        _cts?.Cancel();
        _channel?.Writer.TryComplete();
        lock (_accumLock) { _accum.Clear(); }

        if (_capture != null)
        {
            try { _capture.StopRecording(); } catch { }
            try { _capture.Dispose(); } catch { }
            _capture = null;
        }
        RestoreMuteIfNeeded();
        if (_renderDevice != null)
        {
            try { _renderDevice.Dispose(); } catch { }
            _renderDevice = null;
        }
        _cts?.Dispose();
        _cts = null;
        _channel = null;
        _senderTask = null;
    }

    private static double ReadMonoSample(byte[] buffer, int bytesRecorded, int frameIndex, int channels, int bytesPerSample, int frameBytes, bool isFloat)
    {
        int baseOffset = frameIndex * frameBytes;
        double sum = 0;
        for (int c = 0; c < channels; c++)
        {
            int off = baseOffset + c * bytesPerSample;
            if (isFloat && off + 4 <= bytesRecorded)
            {
                sum += BitConverter.ToSingle(buffer, off);
            }
            else if (bytesPerSample == 3 && off + 3 <= bytesRecorded)
            {
                int val = (buffer[off + 2] << 24) | (buffer[off + 1] << 16) | (buffer[off] << 8);
                sum += val / 2147483648.0;
            }
            else if (bytesPerSample == 2 && off + 2 <= bytesRecorded)
            {
                sum += BitConverter.ToInt16(buffer, off) / 32768.0;
            }
        }
        return sum / channels;
    }

    private static byte[] ConvertToPcm16Mono(
        byte[] buffer,
        int bytesRecorded,
        int srcRate,
        int targetRate,
        int channels,
        bool isFloat,
        int bitsPerSample,
        out bool isSilent)
    {
        int bytesPerSample = Math.Max(bitsPerSample / 8, 2);
        int frameBytes = bytesPerSample * channels;
        isSilent = true;
        if (frameBytes <= 0) return Array.Empty<byte>();
        int totalFrames = bytesRecorded / frameBytes;
        if (totalFrames <= 0) return Array.Empty<byte>();

        double peak = 0;

        // Fast native path (zero resampling when Windows is already 48kHz)
        if (srcRate == targetRate)
        {
            byte[] direct = new byte[totalFrames * 2];
            for (int i = 0; i < totalFrames; i++)
            {
                double mono = Math.Clamp(ReadMonoSample(buffer, bytesRecorded, i, channels, bytesPerSample, frameBytes, isFloat), -1.0, 1.0);
                double abs = Math.Abs(mono);
                if (abs > peak) peak = abs;
                short sample = (short)(mono * 32767.0);
                direct[i * 2] = (byte)(sample & 0xFF);
                direct[i * 2 + 1] = (byte)((sample >> 8) & 0xFF);
            }
            isSilent = peak < 0.001;
            return direct;
        }

        // Linear interpolation resampling for clean quality (e.g. 44.1kHz -> 48kHz)
        double step = srcRate / (double)targetRate;
        int outFrames = Math.Max(1, (int)(totalFrames / step));
        byte[] output = new byte[outFrames * 2];

        for (int i = 0; i < outFrames; i++)
        {
            double pos = i * step;
            int idx0 = Math.Min((int)pos, totalFrames - 1);
            int idx1 = Math.Min(idx0 + 1, totalFrames - 1);
            double frac = pos - idx0;
            double s0 = ReadMonoSample(buffer, bytesRecorded, idx0, channels, bytesPerSample, frameBytes, isFloat);
            double s1 = ReadMonoSample(buffer, bytesRecorded, idx1, channels, bytesPerSample, frameBytes, isFloat);
            double mono = Math.Clamp(s0 + (s1 - s0) * frac, -1.0, 1.0);
            double abs = Math.Abs(mono);
            if (abs > peak) peak = abs;
            short sample = (short)(mono * 32767.0);
            output[i * 2] = (byte)(sample & 0xFF);
            output[i * 2 + 1] = (byte)((sample >> 8) & 0xFF);
        }

        isSilent = peak < 0.001;
        return output;
    }

    public void Dispose() => Stop();
}
