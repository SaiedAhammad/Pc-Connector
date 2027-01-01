using System.Threading.Channels;
using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace PCConnector.Core;

/// <summary>
/// Low-latency Windows 10/11 WASAPI loopback audio streamer (zero extra drivers).
/// Uses a bounded DropOldest channel + 40ms framing so audio never builds up a
/// backlog or plays stale sound after stopping.
/// </summary>
public sealed class AudioStreamer : IDisposable
{
    private const int TargetSampleRate = 24000;
    private const int TargetChunkBytes = 1920; // 40ms of 24kHz mono 16-bit PCM (960 samples * 2)
    private static readonly Guid IeeeFloatSubFormat = new("00000003-0000-0010-8000-00805f9b34fb");

    private readonly Func<byte[], Task> _sendPcmAsync;
    private WasapiLoopbackCapture? _capture;
    private MMDevice? _renderDevice;
    private Channel<byte[]>? _channel;
    private CancellationTokenSource? _cts;
    private Task? _senderTask;
    private readonly List<byte> _accum = new(TargetChunkBytes * 2);
    private readonly object _accumLock = new();

    private bool _didMutePc;
    private bool _originalMuteState;
    private bool _muteRequested;
    private long _silentFramesWhileMuted;
    private volatile bool _running;

    public bool IsRunning => _running;
    public string LastError { get; private set; } = "";

    public AudioStreamer(Func<byte[], Task> sendPcmAsync)
    {
        _sendPcmAsync = sendPcmAsync;
    }

    public bool Start(bool mutePcSpeakers = false)
    {
        if (_running)
        {
            ApplyMutePreference(mutePcSpeakers);
            return true;
        }
        LastError = "";
        _silentFramesWhileMuted = 0;
        _muteRequested = mutePcSpeakers;

        try
        {
            using var enumerator = new MMDeviceEnumerator();
            var device = enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
            _renderDevice = device;

            var capture = new WasapiLoopbackCapture(device);
            var srcFormat = capture.WaveFormat;
            int channels = Math.Max(srcFormat.Channels, 1);
            int srcRate = Math.Max(srcFormat.SampleRate, TargetSampleRate);
            bool isFloat = IsFloatFormat(srcFormat);

            // Strict capacity=2 DropOldest channel keeps PC->phone audio real-time (~80ms max)
            var channel = Channel.CreateBounded<byte[]>(new BoundedChannelOptions(2)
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

            capture.DataAvailable += (_, args) =>
            {
                if (!_running || args.BytesRecorded <= 0) return;
                byte[] pcm = ConvertToPcm16Mono24k(
                    args.Buffer,
                    args.BytesRecorded,
                    srcRate,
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
                    if (_silentFramesWhileMuted > 120)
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
                    // Prevent accumulator from ever holding >120ms of stale audio
                    if (_accum.Count > TargetChunkBytes * 3)
                    {
                        _accum.RemoveRange(0, _accum.Count - TargetChunkBytes * 2);
                    }
                    while (_accum.Count >= TargetChunkBytes && _running)
                    {
                        byte[] chunk = new byte[TargetChunkBytes];
                        _accum.CopyTo(0, chunk, 0, TargetChunkBytes);
                        _accum.RemoveRange(0, TargetChunkBytes);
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

    private static byte[] ConvertToPcm16Mono24k(
        byte[] buffer,
        int bytesRecorded,
        int srcRate,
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

        double step = srcRate / (double)TargetSampleRate;
        int outFrames = Math.Max(1, (int)(totalFrames / step));
        byte[] output = new byte[outFrames * 2];
        double peak = 0;

        for (int i = 0; i < outFrames; i++)
        {
            int srcFrame = Math.Min((int)(i * step), totalFrames - 1);
            int baseOffset = srcFrame * frameBytes;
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

            double mono = Math.Clamp(sum / channels, -1.0, 1.0);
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
