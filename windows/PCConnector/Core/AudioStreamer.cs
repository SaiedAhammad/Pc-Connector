using NAudio.Wave;

namespace PCConnector.Core;

/// <summary>
/// Captures Windows 10/11 system sound using WASAPI loopback (no extra driver required)
/// and streams 16-bit mono 24 kHz PCM chunks to the connected phone.
/// </summary>
public sealed class AudioStreamer : IDisposable
{
    private const int TargetSampleRate = 24000;
    private readonly Func<byte[], Task> _sendPcmAsync;
    private WasapiLoopbackCapture? _capture;
    private bool _running;

    public bool IsRunning => _running;
    public string LastError { get; private set; } = "";

    public AudioStreamer(Func<byte[], Task> sendPcmAsync)
    {
        _sendPcmAsync = sendPcmAsync;
    }

    public bool Start()
    {
        if (_running) return true;
        LastError = "";
        try
        {
            var capture = new WasapiLoopbackCapture();
            var srcFormat = capture.WaveFormat;
            int channels = Math.Max(srcFormat.Channels, 1);
            int srcRate = Math.Max(srcFormat.SampleRate, TargetSampleRate);
            bool isFloat = srcFormat.Encoding == WaveFormatEncoding.IeeeFloat || srcFormat.BitsPerSample == 32;

            capture.DataAvailable += (_, args) =>
            {
                if (!_running || args.BytesRecorded <= 0) return;
                byte[] pcm = ConvertToPcm16Mono24k(args.Buffer, args.BytesRecorded, srcRate, channels, isFloat, srcFormat.BitsPerSample);
                if (pcm.Length > 0)
                {
                    _ = _sendPcmAsync(pcm);
                }
            };

            capture.RecordingStopped += (_, _) =>
            {
                _running = false;
            };

            _capture = capture;
            _running = true;
            capture.StartRecording();
            return true;
        }
        catch (Exception ex)
        {
            LastError = ex.Message;
            Stop();
            return false;
        }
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
