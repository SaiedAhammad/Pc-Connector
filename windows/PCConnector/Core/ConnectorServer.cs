using System.Collections.Concurrent;
using System.IO;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Text.Json;

namespace PCConnector.Core;

public sealed record IncomingFileMeta(
    string TransferId,
    string FileName,
    long Size,
    string Origin,
    string TargetPath,
    FileStream Stream,
    IncrementalHash Hasher)
{
    public long ReceivedBytes { get; set; }
}

public sealed record BubblePreviewInfo(string BubbleId, string FileName, long Size, string Edge, double Progress);

public sealed class ConnectorServer : IDisposable
{
    private readonly PairedDeviceStore _store;
    private readonly TlsCertificateManager _cert;
    private readonly GuestShareServer _guestServer;
    private readonly ScreenStreamer _screenStreamer;
    private readonly AudioStreamer _audioStreamer;
    private TcpListener? _listener;
    private CancellationTokenSource? _cts;

    private readonly SemaphoreSlim _writeLock = new(1, 1);
    private SslStream? _activeStream;
    private TcpClient? _activeClient;
    private bool _authenticated;
    private int _failedPairAttempts;
    private DateTime _pairCooldownUntilUtc = DateTime.MinValue;

    private readonly ConcurrentDictionary<string, IncomingFileMeta> _incomingFiles = new();
    private readonly ConcurrentDictionary<string, TaskCompletionSource<bool>> _offerAcks = new();

    public string CurrentPin { get; private set; } = GeneratePin();
    public string ConnectedDeviceName { get; private set; } = "";
    public string ConnectedDeviceIp { get; private set; } = "";
    public bool IsClientAuthenticated => _authenticated && _activeStream != null;
    public bool IsAudioStreaming => _audioStreamer.IsRunning;
    public bool IsScreenStreaming => _screenStreamer.IsRunning;
    public string AudioLastError => _audioStreamer.LastError;

    public Func<string, string, string, Task<bool>>? OnConnectionApprovalRequested { get; set; }
    public Action<string>? OnStatusChanged { get; set; }
    public Action<string>? OnNoteReceived { get; set; }
    public Action<string>? OnClipboardReceived { get; set; }
    public Action<string, string, long, string>? OnFileTransferUpdated { get; set; }
    public Action<string, string>? OnFileReceivedComplete { get; set; }
    public Action<BubblePreviewInfo>? OnBubblePreview { get; set; }
    public Action<string>? OnBubbleCommit { get; set; }
    public Action<string>? OnBubbleCancel { get; set; }
    public Action? OnPairedDevicesChanged { get; set; }
    public Action? OnToolsStateChanged { get; set; }
    public Action<string, bool?>? OnRecorderCommand { get; set; }

    public ConnectorServer(PairedDeviceStore store, TlsCertificateManager cert, GuestShareServer guestServer)
    {
        _store = store;
        _cert = cert;
        _guestServer = guestServer;
        _screenStreamer = new ScreenStreamer(SendScreenFrameAsync);
        _audioStreamer = new AudioStreamer(SendAudioPcmAsync);
    }

    public void RegeneratePin()
    {
        CurrentPin = GeneratePin();
    }

    public string BuildQrPayloadJson()
    {
        var payload = new
        {
            pcId = _store.Settings.PcId,
            pcName = Environment.MachineName,
            ips = DiscoveryServer.GetLocalIPv4Addresses(),
            tlsPort = Protocol.TlsPort,
            pin = CurrentPin,
            fingerprint = _cert.FingerprintSha256,
            macAddress = DiscoveryServer.GetPrimaryMacAddress()
        };
        return JsonSerializer.Serialize(payload);
    }

    public void Start()
    {
        Stop();
        _cts = new CancellationTokenSource();
        _listener = new TcpListener(IPAddress.Any, Protocol.TlsPort);
        _listener.Server.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
        _listener.Start();
        _ = Task.Run(() => AcceptLoopAsync(_cts.Token));
    }

    private async Task AcceptLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested && _listener != null)
        {
            try
            {
                var client = await _listener.AcceptTcpClientAsync(ct);
                _ = Task.Run(() => HandleClientAsync(client, ct), ct);
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch
            {
                // Keep listening after transient socket error
            }
        }
    }

    private async Task HandleClientAsync(TcpClient client, CancellationToken ct)
    {
        string remoteIp = ((IPEndPoint?)client.Client.RemoteEndPoint)?.Address.ToString() ?? "unknown";
        SslStream? ssl = null;
        string deviceId = "";
        string deviceName = "Android Phone";
        bool sessionAuthenticated = false;

        try
        {
            client.NoDelay = true;
            ssl = new SslStream(client.GetStream(), false);
            await ssl.AuthenticateAsServerAsync(new SslServerAuthenticationOptions
            {
                ServerCertificate = _cert.Certificate,
                ClientCertificateRequired = false,
                EnabledSslProtocols = SslProtocols.None,
                CertificateRevocationCheckMode = System.Security.Cryptography.X509Certificates.X509RevocationMode.NoCheck
            }, ct);

            while (!ct.IsCancellationRequested)
            {
                var frame = await Protocol.ReadFrameAsync(ssl, ct);
                if (frame == null) break;

                byte type = frame.Value.Type;

                // STRICT SECURITY GATE: block all control/input/file commands before pairing + Accept
                bool allowedUnauth = type is Protocol.TypeHello or Protocol.TypePairRequest
                    or Protocol.TypeConnectRequest or Protocol.TypePing or Protocol.TypePong
                    or Protocol.TypeDisconnect;

                if (!sessionAuthenticated && !allowedUnauth)
                {
                    await WriteJsonLockedAsync(ssl, Protocol.TypeError, new
                    {
                        code = "unauthorized",
                        message = "Pair and click Accept on Windows first."
                    }, ct);
                    continue;
                }

                switch (type)
                {
                    case Protocol.TypeHello:
                    {
                        using var doc = frame.Value.AsJson();
                        deviceId = doc.RootElement.TryGetProperty("deviceId", out var pId) ? pId.GetString() ?? "" : "";
                        deviceName = doc.RootElement.TryGetProperty("deviceName", out var pName) ? pName.GetString() ?? "Phone" : "Phone";
                        bool isPaired = _store.Settings.PairedDevices.Any(d => d.DeviceId == deviceId);
                        await WriteJsonLockedAsync(ssl, Protocol.TypeHelloAck, new
                        {
                            pcId = _store.Settings.PcId,
                            pcName = Environment.MachineName,
                            paired = isPaired,
                            requiresPassword = _store.HasPassword,
                            fingerprint = _cert.FingerprintSha256,
                            macAddress = DiscoveryServer.GetPrimaryMacAddress()
                        }, ct);
                        break;
                    }

                    case Protocol.TypePairRequest:
                    {
                        if (DateTime.UtcNow < _pairCooldownUntilUtc)
                        {
                            await WriteJsonLockedAsync(ssl, Protocol.TypePairResult, new
                            {
                                ok = false,
                                reason = "rate_limited",
                                token = "",
                                fingerprint = _cert.FingerprintSha256
                            }, ct);
                            break;
                        }

                        using var doc = frame.Value.AsJson();
                        var root = doc.RootElement;
                        deviceId = root.TryGetProperty("deviceId", out var pId) ? pId.GetString() ?? deviceId : deviceId;
                        deviceName = root.TryGetProperty("deviceName", out var pName) ? pName.GetString() ?? deviceName : deviceName;
                        string pin = root.TryGetProperty("pin", out var pPin) ? pPin.GetString() ?? "" : "";
                        string password = root.TryGetProperty("password", out var pPwd) ? pPwd.GetString() ?? "" : "";

                        bool pinOk = string.Equals(pin.Trim(), CurrentPin, StringComparison.Ordinal);
                        bool pwdOk = _store.VerifyPassword(password);

                        if (!_store.HasPassword && !pinOk)
                        {
                            RegisterPairFailure();
                            await WriteJsonLockedAsync(ssl, Protocol.TypePairResult, new
                            {
                                ok = false,
                                reason = "bad_pin",
                                token = "",
                                fingerprint = _cert.FingerprintSha256
                            }, ct);
                            break;
                        }

                        if (!pwdOk)
                        {
                            RegisterPairFailure();
                            await WriteJsonLockedAsync(ssl, Protocol.TypePairResult, new
                            {
                                ok = false,
                                reason = "bad_password",
                                token = "",
                                fingerprint = _cert.FingerprintSha256
                            }, ct);
                            break;
                        }

                        if (!pinOk && !pwdOk)
                        {
                            RegisterPairFailure();
                            await WriteJsonLockedAsync(ssl, Protocol.TypePairResult, new
                            {
                                ok = false,
                                reason = "bad_pin",
                                token = "",
                                fingerprint = _cert.FingerprintSha256
                            }, ct);
                            break;
                        }

                        _failedPairAttempts = 0;
                        string token = _store.RegisterPairedDevice(deviceId, deviceName);
                        RegeneratePin();
                        OnPairedDevicesChanged?.Invoke();

                        await WriteJsonLockedAsync(ssl, Protocol.TypePairResult, new
                        {
                            ok = true,
                            reason = "ok",
                            token,
                            fingerprint = _cert.FingerprintSha256
                        }, ct);
                        break;
                    }

                    case Protocol.TypeConnectRequest:
                    {
                        using var doc = frame.Value.AsJson();
                        var root = doc.RootElement;
                        deviceId = root.TryGetProperty("deviceId", out var pId) ? pId.GetString() ?? deviceId : deviceId;
                        deviceName = root.TryGetProperty("deviceName", out var pName) ? pName.GetString() ?? deviceName : deviceName;
                        string token = root.TryGetProperty("token", out var pTok) ? pTok.GetString() ?? "" : "";

                        if (!_store.VerifyToken(deviceId, token))
                        {
                            await WriteJsonLockedAsync(ssl, Protocol.TypeConnectDecision, new
                            {
                                accepted = false,
                                reason = "invalid_token"
                            }, ct);
                            break;
                        }

                        bool accepted = _store.Settings.AutoAcceptPairedPhones;
                        if (!accepted && OnConnectionApprovalRequested != null)
                        {
                            accepted = await OnConnectionApprovalRequested(deviceName, remoteIp, deviceId);
                        }

                        if (accepted)
                        {
                            DisconnectActiveClient();
                            sessionAuthenticated = true;
                            _authenticated = true;
                            _activeClient = client;
                            _activeStream = ssl;
                            ConnectedDeviceName = deviceName;
                            ConnectedDeviceIp = remoteIp == "unknown" ? "" : remoteIp;

                            await WriteJsonLockedAsync(ssl, Protocol.TypeConnectDecision, new
                            {
                                accepted = true,
                                reason = "accepted",
                                sessionId = Guid.NewGuid().ToString(),
                                udpKeyBase64 = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32))
                            }, ct);
                            OnStatusChanged?.Invoke(deviceName);
                        }
                        else
                        {
                            await WriteJsonLockedAsync(ssl, Protocol.TypeConnectDecision, new
                            {
                                accepted = false,
                                reason = "rejected"
                            }, ct);
                        }
                        break;
                    }

                    case Protocol.TypePing:
                        await WriteJsonLockedAsync(ssl, Protocol.TypePong, new { ts = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() }, ct);
                        break;

                    case Protocol.TypePong:
                        break;

                    case Protocol.TypeDisconnect:
                        return;

                    case Protocol.TypeMouseMove:
                    {
                        using var doc = frame.Value.AsJson();
                        double dx = doc.RootElement.TryGetProperty("dx", out var x) ? x.GetDouble() : 0;
                        double dy = doc.RootElement.TryGetProperty("dy", out var y) ? y.GetDouble() : 0;
                        InputInjector.MoveMouse(dx, dy);
                        break;
                    }

                    case Protocol.TypeMouseButton:
                    {
                        using var doc = frame.Value.AsJson();
                        string btn = doc.RootElement.TryGetProperty("button", out var b) ? b.GetString() ?? "left" : "left";
                        string act = doc.RootElement.TryGetProperty("action", out var a) ? a.GetString() ?? "click" : "click";
                        bool lh = doc.RootElement.TryGetProperty("leftHanded", out var l) && l.GetBoolean();
                        InputInjector.MouseButton(btn, act, lh);
                        break;
                    }

                    case Protocol.TypeMouseScroll:
                    {
                        using var doc = frame.Value.AsJson();
                        double dx = doc.RootElement.TryGetProperty("dx", out var x) ? x.GetDouble() : 0;
                        double dy = doc.RootElement.TryGetProperty("dy", out var y) ? y.GetDouble() : 0;
                        InputInjector.Scroll(dx, dy);
                        break;
                    }

                    case Protocol.TypeKeyText:
                    {
                        using var doc = frame.Value.AsJson();
                        string text = doc.RootElement.TryGetProperty("text", out var t) ? t.GetString() ?? "" : "";
                        InputInjector.TypeUnicodeText(text);
                        break;
                    }

                    case Protocol.TypeKeyEvent:
                    {
                        using var doc = frame.Value.AsJson();
                        string key = doc.RootElement.TryGetProperty("key", out var k) ? k.GetString() ?? "" : "";
                        string act = doc.RootElement.TryGetProperty("action", out var a) ? a.GetString() ?? "tap" : "tap";
                        InputInjector.SendKeyEvent(key, act);
                        break;
                    }

                    case Protocol.TypeKeyCombo:
                    {
                        using var doc = frame.Value.AsJson();
                        if (doc.RootElement.TryGetProperty("keys", out var arr) && arr.ValueKind == JsonValueKind.Array)
                        {
                            var keys = arr.EnumerateArray().Select(e => e.GetString() ?? "").Where(s => !string.IsNullOrEmpty(s));
                            InputInjector.SendKeyCombo(keys);
                        }
                        break;
                    }

                    case Protocol.TypeNoteSend:
                    {
                        using var doc = frame.Value.AsJson();
                        string text = doc.RootElement.TryGetProperty("text", out var t) ? t.GetString() ?? "" : "";
                        if (!string.IsNullOrWhiteSpace(text))
                            OnNoteReceived?.Invoke(text);
                        break;
                    }

                    case Protocol.TypeBubblePreview:
                    {
                        using var doc = frame.Value.AsJson();
                        var r = doc.RootElement;
                        var info = new BubblePreviewInfo(
                            r.TryGetProperty("bubbleId", out var bi) ? bi.GetString() ?? "" : "",
                            r.TryGetProperty("fileName", out var fn) ? fn.GetString() ?? "File" : "File",
                            r.TryGetProperty("size", out var sz) ? sz.GetInt64() : 0,
                            r.TryGetProperty("edge", out var ed) ? ed.GetString() ?? "right" : "right",
                            r.TryGetProperty("progress", out var pr) ? pr.GetDouble() : 0
                        );
                        OnBubblePreview?.Invoke(info);
                        break;
                    }

                    case Protocol.TypeBubbleCommit:
                    {
                        using var doc = frame.Value.AsJson();
                        string bid = doc.RootElement.TryGetProperty("bubbleId", out var bi) ? bi.GetString() ?? "" : "";
                        OnBubbleCommit?.Invoke(bid);
                        break;
                    }

                    case Protocol.TypeBubbleCancel:
                    {
                        using var doc = frame.Value.AsJson();
                        string bid = doc.RootElement.TryGetProperty("bubbleId", out var bi) ? bi.GetString() ?? "" : "";
                        OnBubbleCancel?.Invoke(bid);
                        break;
                    }

                    case Protocol.TypeFileOffer:
                        await HandleFileOfferAsync(ssl, frame.Value, ct);
                        break;

                    case Protocol.TypeFileOfferAck:
                    {
                        using var doc = frame.Value.AsJson();
                        var r = doc.RootElement;
                        string id = r.TryGetProperty("transferId", out var pi) ? pi.GetString() ?? "" : "";
                        bool accepted = !r.TryGetProperty("accepted", out var pa) || pa.GetBoolean();
                        if (_offerAcks.TryRemove(id, out var tcs))
                        {
                            tcs.TrySetResult(accepted);
                        }
                        break;
                    }

                    case Protocol.TypeFileChunk:
                        HandleFileChunk(frame.Value.Payload);
                        break;

                    case Protocol.TypeFileComplete:
                        HandleFileComplete(frame.Value);
                        break;

                    case Protocol.TypePcFilesListReq:
                        await HandleListPcFilesAsync(ssl, frame.Value, ct);
                        break;

                    case Protocol.TypePcFilePullReq:
                    {
                        using var doc = frame.Value.AsJson();
                        string path = doc.RootElement.TryGetProperty("path", out var p) ? p.GetString() ?? "" : "";
                        if (File.Exists(path))
                        {
                            _ = Task.Run(() => SendFileToPhoneAsync(path), ct);
                        }
                        break;
                    }

                    case Protocol.TypeClipboardSync:
                    {
                        using var doc = frame.Value.AsJson();
                        string text = doc.RootElement.TryGetProperty("text", out var t) ? t.GetString() ?? "" : "";
                        if (!string.IsNullOrEmpty(text))
                            OnClipboardReceived?.Invoke(text);
                        break;
                    }

                    case Protocol.TypeMediaAction:
                    {
                        using var doc = frame.Value.AsJson();
                        string action = doc.RootElement.TryGetProperty("action", out var a) ? a.GetString() ?? "" : "";
                        SystemControl.HandleMediaAction(action);
                        break;
                    }

                    case Protocol.TypeVolumeDelta:
                    {
                        using var doc = frame.Value.AsJson();
                        int delta = doc.RootElement.TryGetProperty("delta", out var d) ? d.GetInt32() : 1;
                        SystemControl.HandleVolumeDelta(delta);
                        break;
                    }

                    case Protocol.TypeSlideAction:
                    {
                        using var doc = frame.Value.AsJson();
                        string action = doc.RootElement.TryGetProperty("action", out var a) ? a.GetString() ?? "" : "";
                        SystemControl.HandleSlideAction(action);
                        break;
                    }

                    case Protocol.TypeAppListReq:
                    {
                        var apps = SystemControl.GetLaunchableApps()
                            .Select(a => new { id = a.Id, name = a.Name, target = a.Target })
                            .ToList();
                        await WriteJsonLockedAsync(ssl, Protocol.TypeAppListRes, new { apps }, ct);
                        break;
                    }

                    case Protocol.TypeAppLaunch:
                    {
                        using var doc = frame.Value.AsJson();
                        string target = doc.RootElement.TryGetProperty("target", out var tg) ? tg.GetString() ?? "" : "";
                        SystemControl.LaunchApp(target);
                        break;
                    }

                    case Protocol.TypeAppSwitch:
                    {
                        using var doc = frame.Value.AsJson();
                        string action = doc.RootElement.TryGetProperty("action", out var a) ? a.GetString() ?? "" : "";
                        SystemControl.HandleAppSwitch(action);
                        break;
                    }

                    case Protocol.TypePowerAction:
                    {
                        using var doc = frame.Value.AsJson();
                        string action = doc.RootElement.TryGetProperty("action", out var a) ? a.GetString() ?? "" : "";
                        bool confirmed = doc.RootElement.TryGetProperty("confirmed", out var c) && c.GetBoolean();
                        string normAction = action.Trim().ToLowerInvariant();
                        if (confirmed && normAction is "unlock" or "wake_unlock")
                        {
                            SystemControl.ExecutePowerAction("wake", true);
                            UnlockCredentialManager.Instance.TriggerUnlock();
                        }
                        else
                        {
                            SystemControl.ExecutePowerAction(action, confirmed);
                        }
                        break;
                    }

                    case Protocol.TypeGuestLinkCreate:
                    {
                        using var doc = frame.Value.AsJson();
                        string path = doc.RootElement.TryGetProperty("path", out var p) ? p.GetString() ?? "" : "";
                        int minutes = doc.RootElement.TryGetProperty("minutes", out var m) ? m.GetInt32() : 10;
                        var entry = _guestServer.CreateShare(path, minutes);
                        if (entry != null)
                        {
                            await WriteJsonLockedAsync(ssl, Protocol.TypeGuestLinkInfo, new
                            {
                                ok = true,
                                token = entry.Token,
                                url = entry.Url,
                                fileName = entry.FileName,
                                expiresAtMs = new DateTimeOffset(entry.ExpiresAtUtc).ToUnixTimeMilliseconds()
                            }, ct);
                        }
                        else
                        {
                            await WriteJsonLockedAsync(ssl, Protocol.TypeGuestLinkInfo, new
                            {
                                ok = false,
                                message = "File not found on laptop."
                            }, ct);
                        }
                        break;
                    }

                    case Protocol.TypeGuestLinkRevoke:
                    {
                        using var doc = frame.Value.AsJson();
                        string token = doc.RootElement.TryGetProperty("token", out var tok) ? tok.GetString() ?? "" : "";
                        _guestServer.RevokeShare(token);
                        break;
                    }

                    case Protocol.TypeSysStatsReq:
                    {
                        var snap = SystemStatsProvider.ReadSnapshot();
                        await WriteJsonLockedAsync(ssl, Protocol.TypeSysStatsRes, new
                        {
                            cpuPercent = snap.CpuPercent,
                            ramUsedGb = snap.RamUsedGb,
                            ramTotalGb = snap.RamTotalGb,
                            diskFreeGb = snap.DiskFreeGb,
                            diskTotalGb = snap.DiskTotalGb,
                            osVersion = snap.OsVersion,
                            machineName = snap.MachineName,
                            uptimeSeconds = snap.UptimeSeconds,
                            audioStreaming = _audioStreamer.IsRunning,
                            audioError = _audioStreamer.LastError,
                            screenStreaming = _screenStreamer.IsRunning
                        }, ct);
                        break;
                    }

                    case Protocol.TypeScreenControl:
                    {
                        using var doc = frame.Value.AsJson();
                        bool enabled = doc.RootElement.TryGetProperty("enabled", out var en) && en.GetBoolean();
                        int maxWidth = doc.RootElement.TryGetProperty("maxWidth", out var mw) ? mw.GetInt32() : 960;
                        int fps = doc.RootElement.TryGetProperty("fps", out var f) ? f.GetInt32() : 8;
                        if (enabled)
                            _screenStreamer.Start(Math.Clamp(maxWidth, 480, 1280), 55, Math.Clamp(fps, 2, 15));
                        else
                            _screenStreamer.Stop();
                        OnToolsStateChanged?.Invoke();
                        break;
                    }

                    case Protocol.TypeScreenTouch:
                    {
                        using var doc = frame.Value.AsJson();
                        var r = doc.RootElement;
                        double x = r.TryGetProperty("x", out var px) ? px.GetDouble() : 0.5;
                        double y = r.TryGetProperty("y", out var py) ? py.GetDouble() : 0.5;
                        string action = r.TryGetProperty("action", out var pa) ? pa.GetString() ?? "move" : "move";
                        InputInjector.MoveMouseAbsolute(x, y);
                        if (action is "click" or "down" or "up" or "double")
                            InputInjector.MouseButton("left", action, false);
                        else if (action == "right")
                            InputInjector.MouseButton("right", "click", false);
                        break;
                    }

                    case Protocol.TypeAudioControl:
                    {
                        using var doc = frame.Value.AsJson();
                        bool enabled = doc.RootElement.TryGetProperty("enabled", out var en) && en.GetBoolean();
                        bool mutePc = !doc.RootElement.TryGetProperty("mutePc", out var mp) || mp.GetBoolean();
                        int sampleRate = doc.RootElement.TryGetProperty("sampleRate", out var sr)
                            ? sr.GetInt32()
                            : AudioStreamer.DefaultSampleRate;
                        if (enabled)
                            _audioStreamer.Start(mutePc, sampleRate);
                        else
                            _audioStreamer.Stop();
                        OnToolsStateChanged?.Invoke();
                        break;
                    }

                    case Protocol.TypeRecorderControl:
                    {
                        using var doc = frame.Value.AsJson();
                        var r = doc.RootElement;
                        string action = r.TryGetProperty("action", out var actEl) ? actEl.GetString() ?? "" : "";
                        bool? value = r.TryGetProperty("value", out var valEl) && valEl.ValueKind is JsonValueKind.True or JsonValueKind.False
                            ? valEl.GetBoolean()
                            : null;
                        OnRecorderCommand?.Invoke(action, value);
                        break;
                    }

                    case Protocol.TypeGamepadState:
                    {
                        using var doc = frame.Value.AsJson();
                        var r = doc.RootElement;
                        Dictionary<string, string>? bindings = null;
                        if (r.TryGetProperty("bindings", out var bEl) && bEl.ValueKind == JsonValueKind.Object)
                        {
                            bindings = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
                            foreach (var prop in bEl.EnumerateObject())
                            {
                                var v = prop.Value.GetString();
                                if (!string.IsNullOrWhiteSpace(v))
                                    bindings[prop.Name] = v;
                            }
                        }
                        GamepadMapper.ApplyState(
                            lx: r.TryGetProperty("lx", out var plx) ? plx.GetDouble() : 0,
                            ly: r.TryGetProperty("ly", out var ply) ? ply.GetDouble() : 0,
                            up: r.TryGetProperty("up", out var pup) && pup.GetBoolean(),
                            down: r.TryGetProperty("down", out var pdn) && pdn.GetBoolean(),
                            left: r.TryGetProperty("left", out var plt) && plt.GetBoolean(),
                            right: r.TryGetProperty("right", out var prt) && prt.GetBoolean(),
                            a: r.TryGetProperty("a", out var pa) && pa.GetBoolean(),
                            b: r.TryGetProperty("b", out var pb) && pb.GetBoolean(),
                            x: r.TryGetProperty("x", out var px) && px.GetBoolean(),
                            y: r.TryGetProperty("y", out var py) && py.GetBoolean(),
                            l1: r.TryGetProperty("l1", out var pl1) && pl1.GetBoolean(),
                            r1: r.TryGetProperty("r1", out var pr1) && pr1.GetBoolean(),
                            l2: r.TryGetProperty("l2", out var pl2) && pl2.GetBoolean(),
                            r2: r.TryGetProperty("r2", out var pr2) && pr2.GetBoolean(),
                            start: r.TryGetProperty("start", out var pst) && pst.GetBoolean(),
                            select: r.TryGetProperty("select", out var psl) && psl.GetBoolean(),
                            bindings: bindings);
                        break;
                    }

                    case Protocol.TypeTabletPointer:
                    {
                        using var doc = frame.Value.AsJson();
                        var r = doc.RootElement;
                        double x = r.TryGetProperty("x", out var px) ? px.GetDouble() : 0.5;
                        double y = r.TryGetProperty("y", out var py) ? py.GetDouble() : 0.5;
                        string action = r.TryGetProperty("action", out var pa) ? pa.GetString() ?? "move" : "move";
                        InputInjector.MoveMouseAbsolute(x, y);
                        if (action == "down")
                            InputInjector.MouseButton("left", "down", false);
                        else if (action == "up")
                            InputInjector.MouseButton("left", "up", false);
                        break;
                    }
                }
            }
        }
        catch
        {
            // Normal disconnect or TLS rejection
        }
        finally
        {
            if (sessionAuthenticated && ReferenceEquals(_activeStream, ssl))
            {
                _authenticated = false;
                _activeStream = null;
                _activeClient = null;
                ConnectedDeviceName = "";
                ConnectedDeviceIp = "";
                OnStatusChanged?.Invoke("");
            }
            ssl?.Dispose();
            client.Dispose();
        }
    }

    private void RegisterPairFailure()
    {
        _failedPairAttempts++;
        if (_failedPairAttempts >= 5)
        {
            _pairCooldownUntilUtc = DateTime.UtcNow.AddSeconds(30);
            _failedPairAttempts = 0;
        }
    }

    private async Task HandleFileOfferAsync(SslStream ssl, Protocol.Frame frame, CancellationToken ct)
    {
        using var doc = frame.AsJson();
        var r = doc.RootElement;
        string id = r.TryGetProperty("transferId", out var pi) ? pi.GetString() ?? Guid.NewGuid().ToString() : Guid.NewGuid().ToString();
        string rawName = r.TryGetProperty("fileName", out var pf) ? pf.GetString() ?? "file" : "file";
        long size = r.TryGetProperty("size", out var ps) ? ps.GetInt64() : 0;
        string origin = r.TryGetProperty("origin", out var po) ? po.GetString() ?? "manual" : "manual";

        string safeName = string.Join("_", rawName.Split(Path.GetInvalidFileNameChars()));
        if (string.IsNullOrWhiteSpace(safeName)) safeName = "received_file";
        Directory.CreateDirectory(_store.Settings.ReceiveFolder);
        string targetPath = GetUniquePath(Path.Combine(_store.Settings.ReceiveFolder, safeName));

        var fs = new FileStream(targetPath, FileMode.Create, FileAccess.Write, FileShare.None, 65536, useAsync: false);
        var hasher = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        _incomingFiles[id] = new IncomingFileMeta(id, safeName, size, origin, targetPath, fs, hasher);

        OnFileTransferUpdated?.Invoke(id, safeName, size, $"Receiving ({origin})…");
        await WriteJsonLockedAsync(ssl, Protocol.TypeFileOfferAck, new { transferId = id, accepted = true, resumeOffset = 0 }, ct);
    }

    private void HandleFileChunk(byte[] payload)
    {
        var (transferId, _, data) = Protocol.ParseFileChunkPayload(payload);
        if (!_incomingFiles.TryGetValue(transferId, out var meta)) return;
        meta.Stream.Write(data.Span);
        meta.Hasher.AppendData(data.Span);
        meta.ReceivedBytes += data.Length;
    }

    private void HandleFileComplete(Protocol.Frame frame)
    {
        using var doc = frame.AsJson();
        var r = doc.RootElement;
        string id = r.TryGetProperty("transferId", out var pi) ? pi.GetString() ?? "" : "";
        string expectedSha = r.TryGetProperty("sha256", out var ps) ? ps.GetString()?.ToLowerInvariant() ?? "" : "";
        if (!_incomingFiles.TryRemove(id, out var meta)) return;

        meta.Stream.Flush();
        meta.Stream.Dispose();
        string actualSha = Convert.ToHexString(meta.Hasher.GetHashAndReset()).ToLowerInvariant();
        meta.Hasher.Dispose();

        bool ok = string.IsNullOrWhiteSpace(expectedSha) || expectedSha == actualSha;
        OnFileTransferUpdated?.Invoke(id, meta.FileName, meta.Size, ok ? $"Saved: {meta.TargetPath}" : "Checksum mismatch");
        if (ok)
        {
            OnFileReceivedComplete?.Invoke(meta.FileName, meta.TargetPath);
        }
    }

    private async Task HandleListPcFilesAsync(SslStream ssl, Protocol.Frame frame, CancellationToken ct)
    {
        using var doc = frame.AsJson();
        string reqPath = doc.RootElement.TryGetProperty("path", out var p) ? p.GetString() ?? "" : "";
        var entries = new List<object>();

        try
        {
            if (string.IsNullOrWhiteSpace(reqPath))
            {
                string user = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
                string[] roots =
                {
                    Path.Combine(user, "Desktop"),
                    Path.Combine(user, "Downloads"),
                    Path.Combine(user, "Documents"),
                    Path.Combine(user, "Pictures")
                };
                foreach (var dir in roots.Where(Directory.Exists))
                {
                    entries.Add(new { name = Path.GetFileName(dir), fullPath = dir, isDir = true, size = 0L, modified = 0L });
                }
            }
            else if (Directory.Exists(reqPath))
            {
                var parent = Directory.GetParent(reqPath);
                if (parent != null)
                    entries.Add(new { name = "..", fullPath = parent.FullName, isDir = true, size = 0L, modified = 0L });

                foreach (var dir in Directory.GetDirectories(reqPath).Take(40))
                {
                    entries.Add(new { name = Path.GetFileName(dir), fullPath = dir, isDir = true, size = 0L, modified = 0L });
                }
                foreach (var file in Directory.GetFiles(reqPath).Take(80))
                {
                    var fi = new FileInfo(file);
                    entries.Add(new
                    {
                        name = fi.Name,
                        fullPath = fi.FullName,
                        isDir = false,
                        size = fi.Length,
                        modified = new DateTimeOffset(fi.LastWriteTimeUtc).ToUnixTimeMilliseconds()
                    });
                }
            }
        }
        catch
        {
        }

        await WriteJsonLockedAsync(ssl, Protocol.TypePcFilesListRes, new { path = reqPath, entries }, ct);
    }

    public async Task SendFileToPhoneAsync(string filePath)
    {
        var ssl = _activeStream;
        if (!_authenticated || ssl == null || !File.Exists(filePath)) return;

        var fi = new FileInfo(filePath);
        string transferId = Guid.NewGuid().ToString();
        OnFileTransferUpdated?.Invoke(transferId, fi.Name, fi.Length, "Sending to phone… 0%");

        var ackTcs = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        _offerAcks[transferId] = ackTcs;

        try
        {
            string mimeType = GetMimeType(filePath);
            await WriteJsonLockedAsync(ssl, Protocol.TypeFileOffer, new
            {
                transferId,
                fileName = fi.Name,
                size = fi.Length,
                mimeType,
                sha256 = "",
                origin = "pc_send"
            }, CancellationToken.None);

            // Wait briefly for phone to create MediaStore/gallery destination (prevents blasting chunks when rejected)
            using var ackTimeoutCts = new CancellationTokenSource(TimeSpan.FromSeconds(8));
            using var reg = ackTimeoutCts.Token.Register(() => ackTcs.TrySetResult(false));
            bool accepted = await ackTcs.Task;
            if (!accepted)
            {
                OnFileTransferUpdated?.Invoke(transferId, fi.Name, fi.Length, "Error: Phone did not accept file");
                return;
            }

            using var hasher = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
            await using var fs = new FileStream(
                filePath,
                FileMode.Open,
                FileAccess.Read,
                FileShare.ReadWrite,
                bufferSize: 131072,
                useAsync: true);

            var buffer = new byte[Protocol.FileChunkSize];
            long offset = 0;
            int lastPercent = 0;
            long lastNotifyTick = Environment.TickCount64;
            int chunkCounter = 0;

            while (true)
            {
                if (!_authenticated || _activeStream != ssl)
                {
                    OnFileTransferUpdated?.Invoke(transferId, fi.Name, fi.Length, "Error: Connection lost during transfer");
                    return;
                }

                int read = await fs.ReadAsync(buffer);
                if (read <= 0) break;

                hasher.AppendData(buffer, 0, read);
                var chunk = Protocol.BuildFileChunkPayload(transferId, offset, buffer, read);

                await _writeLock.WaitAsync();
                try
                {
                    await Protocol.WriteFrameAsync(ssl, Protocol.TypeFileChunk, chunk, CancellationToken.None);
                }
                finally
                {
                    _writeLock.Release();
                }

                offset += read;
                chunkCounter++;

                int pct = fi.Length > 0 ? (int)Math.Clamp(offset * 100L / fi.Length, 0, 99) : 99;
                long now = Environment.TickCount64;
                if (pct >= lastPercent + 2 || now - lastNotifyTick >= 180)
                {
                    lastPercent = pct;
                    lastNotifyTick = now;
                    OnFileTransferUpdated?.Invoke(transferId, fi.Name, fi.Length, $"Sending to phone… {pct}%");
                }

                // Periodically yield so ping/control frames never starve during large videos
                if (chunkCounter % 8 == 0)
                {
                    await Task.Yield();
                }
            }

            string sha = Convert.ToHexString(hasher.GetHashAndReset()).ToLowerInvariant();
            await WriteJsonLockedAsync(ssl, Protocol.TypeFileComplete, new { transferId, sha256 = sha, ok = true }, CancellationToken.None);
            OnFileTransferUpdated?.Invoke(transferId, fi.Name, fi.Length, "Sent to phone");
        }
        catch (Exception ex)
        {
            OnFileTransferUpdated?.Invoke(transferId, fi.Name, fi.Length, $"Error: {ex.Message}");
        }
        finally
        {
            _offerAcks.TryRemove(transferId, out _);
        }
    }

    public async Task SendNoteToPhoneAsync(string text)
    {
        var ssl = _activeStream;
        if (!_authenticated || ssl == null || string.IsNullOrWhiteSpace(text)) return;
        await WriteJsonLockedAsync(ssl, Protocol.TypeNoteSend, new
        {
            noteId = Guid.NewGuid().ToString(),
            text = text.Trim(),
            createdAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()
        }, CancellationToken.None);
    }

    public async Task SendClipboardToPhoneAsync(string text)
    {
        var ssl = _activeStream;
        if (!_authenticated || ssl == null || string.IsNullOrEmpty(text)) return;
        await WriteJsonLockedAsync(ssl, Protocol.TypeClipboardSync, new
        {
            text,
            source = "pc"
        }, CancellationToken.None);
    }

    public void DisconnectActiveClient()
    {
        var oldStream = _activeStream;
        var oldClient = _activeClient;
        _authenticated = false;
        _activeStream = null;
        _activeClient = null;
        _failedPairAttempts = 0;
        _pairCooldownUntilUtc = DateTime.MinValue;
        ConnectedDeviceName = "";
        ConnectedDeviceIp = "";

        _screenStreamer.Stop();
        _audioStreamer.Stop();
        GamepadMapper.ReleaseAll();
        foreach (var kv in _offerAcks)
        {
            if (_offerAcks.TryRemove(kv.Key, out var tcs))
                tcs.TrySetResult(false);
        }

        // Notify phone cleanly so it can immediately reconnect later without stale socket state
        if (oldStream != null)
        {
            try
            {
                Protocol.WriteJsonFrameAsync(oldStream, Protocol.TypeDisconnect, new { reason = "pc_disconnect" }, CancellationToken.None)
                    .Wait(200);
            }
            catch { }
            try { oldStream.Dispose(); } catch { }
        }
        try { oldClient?.Dispose(); } catch { }
        OnToolsStateChanged?.Invoke();
        OnStatusChanged?.Invoke("");
    }

    private async Task SendScreenFrameAsync(byte[] jpegBytes)
    {
        var ssl = _activeStream;
        if (!_authenticated || ssl == null || jpegBytes.Length == 0) return;
        await _writeLock.WaitAsync();
        try
        {
            await Protocol.WriteFrameAsync(ssl, Protocol.TypeScreenFrame, jpegBytes, CancellationToken.None);
        }
        catch
        {
            _screenStreamer.Stop();
        }
        finally
        {
            _writeLock.Release();
        }
    }

    private async Task SendAudioPcmAsync(byte[] pcmBytes)
    {
        var ssl = _activeStream;
        if (!_authenticated || ssl == null || pcmBytes.Length == 0) return;
        // Drop frame if write lock is busy >20ms so audio stays strictly real-time with minimal latency
        if (!await _writeLock.WaitAsync(20)) return;
        try
        {
            await Protocol.WriteFrameAsync(ssl, Protocol.TypeAudioPcm, pcmBytes, CancellationToken.None);
        }
        catch
        {
            _audioStreamer.Stop();
        }
        finally
        {
            _writeLock.Release();
        }
    }

    private async Task WriteJsonLockedAsync(SslStream ssl, byte type, object obj, CancellationToken ct)
    {
        await _writeLock.WaitAsync(ct);
        try
        {
            await Protocol.WriteJsonFrameAsync(ssl, type, obj, ct);
        }
        finally
        {
            _writeLock.Release();
        }
    }

    private static string GetUniquePath(string basePath)
    {
        if (!File.Exists(basePath)) return basePath;
        string dir = Path.GetDirectoryName(basePath) ?? "";
        string name = Path.GetFileNameWithoutExtension(basePath);
        string ext = Path.GetExtension(basePath);
        int i = 1;
        while (File.Exists(Path.Combine(dir, $"{name} ({i}){ext}"))) i++;
        return Path.Combine(dir, $"{name} ({i}){ext}");
    }

    private static string GetMimeType(string filePath)
    {
        return Path.GetExtension(filePath).ToLowerInvariant() switch
        {
            ".jpg" or ".jpeg" or ".jpe" => "image/jpeg",
            ".png" => "image/png",
            ".webp" => "image/webp",
            ".gif" => "image/gif",
            ".bmp" => "image/bmp",
            ".heic" => "image/heic",
            ".heif" => "image/heif",
            ".svg" => "image/svg+xml",
            ".mp4" or ".m4v" => "video/mp4",
            ".mkv" => "video/x-matroska",
            ".mov" => "video/quicktime",
            ".avi" => "video/x-msvideo",
            ".webm" => "video/webm",
            ".3gp" => "video/3gpp",
            ".mp3" => "audio/mpeg",
            ".wav" => "audio/wav",
            ".m4a" => "audio/mp4",
            ".ogg" => "audio/ogg",
            ".flac" => "audio/flac",
            ".pdf" => "application/pdf",
            ".zip" => "application/zip",
            ".apk" => "application/vnd.android.package-archive",
            ".txt" or ".log" => "text/plain",
            ".json" => "application/json",
            ".doc" => "application/msword",
            ".docx" => "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ".xls" => "application/vnd.ms-excel",
            ".xlsx" => "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            ".ppt" => "application/vnd.ms-powerpoint",
            ".pptx" => "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            _ => "application/octet-stream"
        };
    }

    private static string GeneratePin()
    {
        int n = RandomNumberGenerator.GetInt32(0, 1_000_000);
        return n.ToString("D6");
    }

    public void Stop()
    {
        DisconnectActiveClient();
        _cts?.Cancel();
        _cts?.Dispose();
        _cts = null;
        _listener?.Stop();
        _listener = null;
    }

    public void Dispose() => Stop();
}
