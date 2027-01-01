using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace PCConnector.Core;

/// <summary>
/// Captures Windows 10/11 system sound via WASAPI loopback (zero extra drivers)
/// and streams 16-bit mono 24 kHz PCM frames to the phone.
/// Supports optional laptop speaker mute while streaming (restores original state on stop).
/// </summary>
public sealed class AudioStreamer : IDisposable
{
    private const int TargetSampleRate = 24000;
    private readonly Func<byte[], Task> _sendPcmAsync;
    private WasapiLoopbackCapture? _capture;
    private MMDevice? _renderDevice;
    private bool _didMutePc;
    private bool _originalMuteState;
    private bool _running;

    public bool IsRunning => _running;
    public string LastError { get; private set; } = "";

    public AudioStreamer(Func<byte[], Task> sendPcmAsync)
    {
        _sendPcmAsync = sendPcmAsync;
    }

    public bool Start(bool mutePcSpeakers = true)
    {
        if (_running)
        {
            ApplyMutePreference(mutePcSpeakers);
            return true;
        }
        LastError = "";
        try
        {
            using var enumerator = new MMDeviceEnumerator();
            var device = enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
            _renderDevice = device;

            // Capture loopback directly from default Windows output device
            var capture = new WasapiLoopbackCapture(device);
            var srcFormat = capture.WaveFormat;
            int channels = Math.Max(srcFormat.Channels, 1);
            int srcRate = Math.Max(srcFormat.SampleRate, TargetSampleRate);
            bool isFloat = srcFormat.Encoding == WaveFormatEncoding.IeeeFloat || srcFormat.BitsPerSample == 32;

            capture.DataAvailable += (_, args) =>
            {
                if (!_running || args.BytesRecorded <= 0) return;
                byte[] pcm = ConvertToPcm16Mono24k(
                    args.Buffer,
                    args.BytesRecorded,
                    srcRate,
                    channels,
                    isFloat,
                    srcFormat.BitsPerSample);
                if (pcm.Length > 0)
                {
                    // Copy is safe because ConvertToPcm16Mono24k allocates a fresh byte[]
                    _ = _sendPcmAsync(pcm);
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

            // Apply laptop speaker mute AFTER starting loopback capture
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

    private void ApplyMutePreference(bool mutePcSpeakers)
    {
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
            // Ignore endpoint mute errors on restricted drivers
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
    }

    private static byte[] ConvertToPcm16Mono24k(
        byte[] buffer,
        int bytesRecorded,
        int srcRate,
        int channels,
        bool isFloat,
        int bitsPerSample)
    {
        int bytesPerSample = Math.Max(bitsPerSample / 8, 2);
        int frameBytes = bytesPerSample * channels;
        if (frameBytes <= 0) return Array.Empty<byte>();
        int totalFrames = bytesRecorded / frameBytes;
        if (totalFrames <= 0) return Array.Empty<byte>();

        double step = srcRate / (double)TargetSampleRate;
        int outFrames = Math.Max(1, (int)(totalFrames / step));
        byte[] output = new byte[outFrames * 2];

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
            short sample = (short)(mono * 32767.0);
            output[i * 2] = (byte)(sample & 0xFF);
            output[i * 2 + 1] = (byte)((sample >> 8) & 0xFF);
        }

        return output;
    }

    public void Dispose() => Stop();
}
