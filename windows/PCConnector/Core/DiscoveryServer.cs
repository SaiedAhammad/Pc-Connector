using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;

namespace PCConnector.Core;

public sealed class DiscoveryServer : IDisposable
{
    private readonly PairedDeviceStore _store;
    private readonly TlsCertificateManager _cert;
    private UdpClient? _udp;
    private CancellationTokenSource? _cts;

    public DiscoveryServer(PairedDeviceStore store, TlsCertificateManager cert)
    {
        _store = store;
        _cert = cert;
    }

    public void Start()
    {
        Stop();
        _cts = new CancellationTokenSource();
        _udp = new UdpClient();
        _udp.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
        _udp.Client.Bind(new IPEndPoint(IPAddress.Any, Protocol.DiscoveryPort));
        _ = Task.Run(() => ListenLoopAsync(_cts.Token));
    }

    private async Task ListenLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested && _udp != null)
        {
            try
            {
                var result = await _udp.ReceiveAsync(ct);
                using var doc = JsonDocument.Parse(result.Buffer);
                var root = doc.RootElement;
                if (!root.TryGetProperty("type", out var typeProp) || typeProp.GetString() != "DISCOVER_REQUEST")
                    continue;

                var replyObj = new
                {
                    type = "DISCOVER_RESPONSE",
                    pcId = _store.Settings.PcId,
                    pcName = Environment.MachineName,
                    tlsPort = Protocol.TlsPort,
                    ips = GetLocalIPv4Addresses(),
                    fingerprint = _cert.FingerprintSha256,
                    requiresPassword = _store.HasPassword,
                    macAddress = GetPrimaryMacAddress(),
                    version = Protocol.Version
                };
                byte[] bytes = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(replyObj));
                await _udp.SendAsync(bytes, bytes.Length, result.RemoteEndPoint);
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch
            {
                // Ignore malformed packets or transient socket resets
            }
        }
    }

    public static string GetPrimaryMacAddress()
    {
        try
        {
            var candidates = NetworkInterface.GetAllNetworkInterfaces()
                .Where(ni => ni.OperationalStatus == OperationalStatus.Up)
                .Where(ni => ni.NetworkInterfaceType is NetworkInterfaceType.Ethernet or NetworkInterfaceType.Wireless80211)
                .Select(ni => new { ni, bytes = ni.GetPhysicalAddress().GetAddressBytes() })
                .Where(x => x.bytes.Length == 6 && x.bytes.Any(b => b != 0))
                .OrderByDescending(x => x.ni.NetworkInterfaceType == NetworkInterfaceType.Ethernet)
                .ThenByDescending(x => x.ni.GetIPProperties().GatewayAddresses.Count > 0)
                .FirstOrDefault();

            if (candidates != null)
            {
                return string.Join(":", candidates.bytes.Select(b => b.ToString("X2")));
            }
        }
        catch
        {
        }
        return "";
    }

    public static List<string> GetLocalIPv4Addresses()
    {
        var result = new List<string>();
        try
        {
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != OperationalStatus.Up) continue;
                if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                {
                    if (ua.Address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(ua.Address))
                    {
                        result.Add(ua.Address.ToString());
                    }
                }
            }
        }
        catch
        {
        }
        return result.Distinct().ToList();
    }

    public void Stop()
    {
        _cts?.Cancel();
        _cts?.Dispose();
        _cts = null;
        _udp?.Dispose();
        _udp = null;
    }

    public void Dispose() => Stop();
}
