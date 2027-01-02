using System.Runtime.InteropServices;

namespace PCConnector.Core;

/// <summary>
/// Windows 10 (build 20348+) / Windows 11 native Per-Process Audio Loopback capture.
/// Uses ActivateAudioInterfaceAsync("VAD\\Process_Loopback") to capture:
///   - ONLY a single app's process tree audio (includeProcessTree = true), OR
///   - ALL apps' software audio excluding our own process (includeProcessTree = false).
/// Because it taps the Windows audio engine software mix BEFORE endpoint speaker mute/volume,
/// audio continues recording even when laptop speakers are muted or set to 0%.
/// </summary>
public sealed class PerProcessAudioCapture : IDisposable
{
    private const string VirtualAudioDeviceProcessLoopback = @"VAD\Process_Loopback";
    private static readonly Guid IID_IAudioClient = new("1CB9AD4C-DBFA-4c32-B178-C2F568A703B2");
    private static readonly Guid IID_IAudioCaptureClient = new("C8ADBD64-E71E-48a0-A4DE-185C395CD317");

    private const ushort VT_BLOB = 65;
    private const uint AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK = 1;
    private const uint PROCESS_LOOPBACK_MODE_INCLUDE_TARGET_PROCESS_TREE = 0;
    private const uint PROCESS_LOOPBACK_MODE_EXCLUDE_TARGET_PROCESS_TREE = 1;

    private const int AUDCLNT_SHAREMODE_SHARED = 0;
    private const uint AUDCLNT_STREAMFLAGS_LOOPBACK = 0x00020000;
    private const uint AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY = 0x08000000;
    private const uint AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM = 0x80000000;
    private const uint AUDCLNT_BUFFERFLAGS_SILENT = 0x2;

    private const ushort WAVE_FORMAT_PCM = 1;
    private const ushort WAVE_FORMAT_IEEE_FLOAT = 3;

    [StructLayout(LayoutKind.Sequential)]
    private struct AUDIOCLIENT_PROCESS_LOOPBACK_PARAMS
    {
        public uint TargetProcessId;
        public uint ProcessLoopbackMode;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct AUDIOCLIENT_ACTIVATION_PARAMS
    {
        public uint ActivationType;
        public AUDIOCLIENT_PROCESS_LOOPBACK_PARAMS ProcessLoopbackParams;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct PROPVARIANT_BLOB
    {
        public ushort vt;
        public ushort wReserved1;
        public ushort wReserved2;
        public ushort wReserved3;
        public uint cbSize;
        public uint _pad; // align IntPtr on 64-bit Windows
        public IntPtr pBlobData;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct WAVEFORMATEX
    {
        public ushort wFormatTag;
        public ushort nChannels;
        public uint nSamplesPerSec;
        public uint nAvgBytesPerSec;
        public ushort nBlockAlign;
        public ushort wBitsPerSample;
        public ushort cbSize;
    }

    [ComImport]
    [Guid("94EA2B94-E9CC-49E0-C0FF-EE64CA8F5B90")]
    [InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAgileObject
    {
    }

    [ComImport]
    [Guid("72A22D78-CDE4-431D-B8CC-843A71199B6D")]
    [InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IActivateAudioInterfaceAsyncOperation
    {
        [PreserveSig]
        int GetActivateResult(
            out int activateResult,
            [MarshalAs(UnmanagedType.IUnknown)] out object activatedInterface);
    }

    [ComImport]
    [Guid("41D949AB-9862-444A-80F6-C261334DA5EB")]
    [InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IActivateAudioInterfaceCompletionHandler
    {
        [PreserveSig]
        int ActivateCompleted(
            [MarshalAs(UnmanagedType.Interface)] IActivateAudioInterfaceAsyncOperation activateOperation);
    }

    [ComImport]
    [Guid("1CB9AD4C-DBFA-4c32-B178-C2F568A703B2")]
    [InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioClient
    {
        [PreserveSig]
        int Initialize(
            int shareMode,
            uint streamFlags,
            long hnsBufferDuration,
            long hnsPeriodicity,
            ref WAVEFORMATEX pFormat,
            IntPtr audioSessionGuid);

        [PreserveSig]
        int GetBufferSize(out uint pNumBufferFrames);

        [PreserveSig]
        int GetStreamLatency(out long phnsLatency);

        [PreserveSig]
        int GetCurrentPadding(out uint pNumPaddingFrames);

        [PreserveSig]
        int IsFormatSupported(int shareMode, ref WAVEFORMATEX pFormat, out IntPtr ppClosestMatch);

        [PreserveSig]
        int GetMixFormat(out IntPtr ppDeviceFormat);

        [PreserveSig]
        int GetDevicePeriod(out long phnsDefaultDevicePeriod, out long phnsMinimumDevicePeriod);

        [PreserveSig]
        int Start();

        [PreserveSig]
        int Stop();

        [PreserveSig]
        int Reset();

        [PreserveSig]
        int SetEventHandle(IntPtr eventHandle);

        [PreserveSig]
        int GetService([In] ref Guid riid, [MarshalAs(UnmanagedType.IUnknown)] out object ppv);
    }

    [ComImport]
    [Guid("C8ADBD64-E71E-48a0-A4DE-185C395CD317")]
    [InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioCaptureClient
    {
        [PreserveSig]
        int GetBuffer(
            out IntPtr ppData,
            out uint pNumFramesToRead,
            out uint pdwFlags,
            out ulong pu64DevicePosition,
            out ulong pu64QPCPosition);

        [PreserveSig]
        int ReleaseBuffer(uint numFramesRead);

        [PreserveSig]
        int GetNextPacketSize(out uint pNumFramesInNextPacket);
    }

    [DllImport("mmdevapi.dll", CharSet = CharSet.Unicode, ExactSpelling = true)]
    private static extern int ActivateAudioInterfaceAsync(
        [MarshalAs(UnmanagedType.LPWStr)] string deviceInterfacePath,
        [In] ref Guid riid,
        ref PROPVARIANT_BLOB activationParams,
        [MarshalAs(UnmanagedType.Interface)] IActivateAudioInterfaceCompletionHandler completionHandler,
        [MarshalAs(UnmanagedType.Interface)] out IActivateAudioInterfaceAsyncOperation activationOperation);

    private sealed class CompletionHandler : IActivateAudioInterfaceCompletionHandler, IAgileObject
    {
        private readonly ManualResetEventSlim _done = new(false);
        public int Hr { get; private set; } = -1;
        public object? AudioClient { get; private set; }

        public int ActivateCompleted(IActivateAudioInterfaceAsyncOperation activateOperation)
        {
            try
            {
                int hr = activateOperation.GetActivateResult(out int activateHr, out object iface);
                Hr = hr < 0 ? hr : activateHr;
                AudioClient = Hr >= 0 ? iface : null;
            }
            catch (Exception ex)
            {
                Hr = ex.HResult;
                AudioClient = null;
            }
            finally
            {
                _done.Set();
            }
            return 0;
        }

        public bool Wait(int timeoutMs) => _done.Wait(timeoutMs);
    }

    private CancellationTokenSource? _cts;
    private Task? _captureTask;
    private volatile bool _isActive;

    public bool IsActive => _isActive;
    public string LastError { get; private set; } = "";

    /// <summary>
    /// Invoked with captured PCM audio (buffer, byteCount, sampleRate, channels, isFloat, bytesPerSample).
    /// </summary>
    public Action<byte[], int, int, int, bool, int>? OnAudioData { get; set; }

    public bool Start(uint targetProcessId, bool includeProcessTree)
    {
        Stop();
        LastError = "";

        if (Environment.OSVersion.Version.Build < 20348)
        {
            LastError = "Per-app loopback requires Windows 10 build 20348+ / Windows 11";
            return false;
        }

        IAudioClient? audioClient = null;
        IAudioCaptureClient? captureClient = null;
        IntPtr pActivationParams = IntPtr.Zero;

        try
        {
            var actParams = new AUDIOCLIENT_ACTIVATION_PARAMS
            {
                ActivationType = AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK,
                ProcessLoopbackParams = new AUDIOCLIENT_PROCESS_LOOPBACK_PARAMS
                {
                    TargetProcessId = targetProcessId,
                    ProcessLoopbackMode = includeProcessTree
                        ? PROCESS_LOOPBACK_MODE_INCLUDE_TARGET_PROCESS_TREE
                        : PROCESS_LOOPBACK_MODE_EXCLUDE_TARGET_PROCESS_TREE
                }
            };

            int size = Marshal.SizeOf<AUDIOCLIENT_ACTIVATION_PARAMS>();
            pActivationParams = Marshal.AllocHGlobal(size);
            Marshal.StructureToPtr(actParams, pActivationParams, false);

            var propVar = new PROPVARIANT_BLOB
            {
                vt = VT_BLOB,
                cbSize = (uint)size,
                pBlobData = pActivationParams
            };

            var handler = new CompletionHandler();
            Guid riid = IID_IAudioClient;
            int hr = ActivateAudioInterfaceAsync(
                VirtualAudioDeviceProcessLoopback,
                ref riid,
                ref propVar,
                handler,
                out var op);

            if (hr < 0)
            {
                LastError = $"ActivateAudioInterfaceAsync failed: 0x{hr:X8}";
                return false;
            }

            if (!handler.Wait(3000) || handler.Hr < 0 || handler.AudioClient is not IAudioClient client)
            {
                LastError = $"Process loopback activation failed: 0x{handler.Hr:X8}";
                if (op != null) try { Marshal.ReleaseComObject(op); } catch { }
                return false;
            }

            try { Marshal.ReleaseComObject(op); } catch { }
            audioClient = client;

            // Prefer 48kHz stereo 16-bit PCM (widely supported with AUTOCONVERTPCM); fallback to 24kHz mono 16-bit
            uint flags = AUDCLNT_STREAMFLAGS_LOOPBACK | AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
            long bufferDuration = 2_000_000; // 200ms in 100ns units

            WAVEFORMATEX fmt = MakePcmFormat(48000, 2, 16);
            int initHr = audioClient.Initialize(AUDCLNT_SHAREMODE_SHARED, flags, bufferDuration, 0, ref fmt, IntPtr.Zero);
            if (initHr < 0)
            {
                fmt = MakePcmFormat(44100, 2, 16);
                initHr = audioClient.Initialize(AUDCLNT_SHAREMODE_SHARED, flags, bufferDuration, 0, ref fmt, IntPtr.Zero);
            }
            if (initHr < 0)
            {
                fmt = MakePcmFormat(48000, 2, 32, isFloat: true);
                initHr = audioClient.Initialize(AUDCLNT_SHAREMODE_SHARED, flags, bufferDuration, 0, ref fmt, IntPtr.Zero);
            }
            if (initHr < 0)
            {
                LastError = $"IAudioClient.Initialize failed: 0x{initHr:X8}";
                ReleaseCom(audioClient);
                return false;
            }

            Guid capGuid = IID_IAudioCaptureClient;
            int svcHr = audioClient.GetService(ref capGuid, out object capObj);
            if (svcHr < 0 || capObj is not IAudioCaptureClient capClient)
            {
                LastError = $"GetService(IAudioCaptureClient) failed: 0x{svcHr:X8}";
                ReleaseCom(audioClient);
                return false;
            }
            captureClient = capClient;

            int startHr = audioClient.Start();
            if (startHr < 0)
            {
                LastError = $"IAudioClient.Start failed: 0x{startHr:X8}";
                ReleaseCom(captureClient);
                ReleaseCom(audioClient);
                return false;
            }

            int srcRate = (int)fmt.nSamplesPerSec;
            int channels = fmt.nChannels;
            bool isFloat = fmt.wFormatTag == WAVE_FORMAT_IEEE_FLOAT;
            int bytesPerSample = Math.Max(fmt.wBitsPerSample / 8, 2);
            int blockAlign = Math.Max(fmt.nBlockAlign, channels * bytesPerSample);

            _cts = new CancellationTokenSource();
            var ct = _cts.Token;
            _isActive = true;

            var localClient = audioClient;
            var localCap = captureClient;
            _captureTask = Task.Run(() => CaptureLoop(localClient, localCap, srcRate, channels, isFloat, bytesPerSample, blockAlign, ct), ct);
            return true;
        }
        catch (Exception ex)
        {
            LastError = ex.Message;
            _isActive = false;
            ReleaseCom(captureClient);
            ReleaseCom(audioClient);
            return false;
        }
        finally
        {
            if (pActivationParams != IntPtr.Zero)
            {
                Marshal.FreeHGlobal(pActivationParams);
            }
        }
    }

    private void CaptureLoop(
        IAudioClient audioClient,
        IAudioCaptureClient captureClient,
        int srcRate,
        int channels,
        bool isFloat,
        int bytesPerSample,
        int blockAlign,
        CancellationToken ct)
    {
        byte[] scratch = new byte[srcRate * blockAlign / 4];
        try
        {
            while (!ct.IsCancellationRequested && _isActive)
            {
                int hr = captureClient.GetNextPacketSize(out uint packetFrames);
                if (hr < 0) break;

                if (packetFrames == 0)
                {
                    Thread.Sleep(10);
                    continue;
                }

                while (packetFrames > 0 && !ct.IsCancellationRequested && _isActive)
                {
                    hr = captureClient.GetBuffer(
                        out IntPtr pData,
                        out uint numFrames,
                        out uint bufFlags,
                        out _,
                        out _);
                    if (hr < 0) break;

                    try
                    {
                        int bytes = (int)(numFrames * blockAlign);
                        if (bytes > 0)
                        {
                            if (scratch.Length < bytes)
                                scratch = new byte[bytes];

                            if ((bufFlags & AUDCLNT_BUFFERFLAGS_SILENT) != 0 || pData == IntPtr.Zero)
                            {
                                Array.Clear(scratch, 0, bytes);
                            }
                            else
                            {
                                Marshal.Copy(pData, scratch, 0, bytes);
                            }

                            OnAudioData?.Invoke(scratch, bytes, srcRate, channels, isFloat, bytesPerSample);
                        }
                    }
                    finally
                    {
                        captureClient.ReleaseBuffer(numFrames);
                    }

                    hr = captureClient.GetNextPacketSize(out packetFrames);
                    if (hr < 0) break;
                }
            }
        }
        catch
        {
            // Exit cleanly on stop or target app exit
        }
        finally
        {
            _isActive = false;
            try { audioClient.Stop(); } catch { }
            ReleaseCom(captureClient);
            ReleaseCom(audioClient);
        }
    }

    public void Stop()
    {
        _isActive = false;
        var cts = _cts;
        _cts = null;
        if (cts != null)
        {
            try { cts.Cancel(); } catch { }
        }
        var task = _captureTask;
        _captureTask = null;
        if (task != null)
        {
            try { task.Wait(1500); } catch { }
        }
        cts?.Dispose();
    }

    private static WAVEFORMATEX MakePcmFormat(uint sampleRate, ushort channels, ushort bitsPerSample, bool isFloat = false)
    {
        ushort align = (ushort)(channels * (bitsPerSample / 8));
        return new WAVEFORMATEX
        {
            wFormatTag = isFloat ? WAVE_FORMAT_IEEE_FLOAT : WAVE_FORMAT_PCM,
            nChannels = channels,
            nSamplesPerSec = sampleRate,
            nBlockAlign = align,
            nAvgBytesPerSec = sampleRate * align,
            wBitsPerSample = bitsPerSample,
            cbSize = 0
        };
    }

    private static void ReleaseCom(object? obj)
    {
        if (obj != null)
        {
            try { Marshal.ReleaseComObject(obj); } catch { }
        }
    }

    public void Dispose()
    {
        Stop();
    }
}
