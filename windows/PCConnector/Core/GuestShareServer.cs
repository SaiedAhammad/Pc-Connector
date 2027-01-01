using System.Collections.Concurrent;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;

namespace PCConnector.Core;

public sealed record GuestShareEntry(string Token, string FilePath, string FileName, long Size, DateTime ExpiresAtUtc, string Url);

/// <summary>
/// Lightweight LAN HTTP file server using TcpListener (zero admin URL ACL needed on Windows 10/11).
/// Serves shared files via random 128-bit tokens that automatically expire after 10 minutes.
/// </summary>
public sealed class GuestShareServer : IDisposable
{
    private readonly ConcurrentDictionary<string, GuestShareEntry> _shares = new();
    private TcpListener? _listener;
    private CancellationTokenSource? _cts;

    public Action? OnSharesChanged { get; set; }

    public void Start()
    {
        Stop();
        _cts = new CancellationTokenSource();
        try
        {
            _listener = new TcpListener(IPAddress.Any, Protocol.GuestHttpPort);
            _listener.Start();
            _ = Task.Run(() => AcceptLoopAsync(_cts.Token));
        }
        catch
        {
            // Port busy; ignore safely
        }
    }

    public GuestShareEntry? CreateShare(string filePath, int minutes = 10)
    {
        CleanupExpired();
        if (!File.Exists(filePath)) return null;
        var fi = new FileInfo(filePath);
        string token = Convert.ToHexString(RandomNumberGenerator.GetBytes(16)).ToLowerInvariant();
        string ip = DiscoveryServer.GetLocalIPv4Addresses().FirstOrDefault() ?? "127.0.0.1";
        string url = $"http://{ip}:{Protocol.GuestHttpPort}/g/{token}";
        var entry = new GuestShareEntry(token, fi.FullName, fi.Name, fi.Length, DateTime.UtcNow.AddMinutes(Math.Clamp(minutes, 1, 60)), url);
        _shares[token] = entry;
        OnSharesChanged?.Invoke();
        return entry;
    }

    public bool RevokeShare(string token)
    {
        bool removed = _shares.TryRemove(token, out _);
        if (removed) OnSharesChanged?.Invoke();
        return removed;
    }

    public List<GuestShareEntry> GetActiveShares()
    {
        CleanupExpired();
        return _shares.Values.OrderBy(s => s.ExpiresAtUtc).ToList();
    }

    private void CleanupExpired()
    {
        var now = DateTime.UtcNow;
        bool changed = false;
        foreach (var kv in _shares)
        {
            if (kv.Value.ExpiresAtUtc <= now || !File.Exists(kv.Value.FilePath))
            {
                if (_shares.TryRemove(kv.Key, out _)) changed = true;
            }
        }
        if (changed) OnSharesChanged?.Invoke();
    }

    private async Task AcceptLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested && _listener != null)
        {
            try
            {
                var client = await _listener.AcceptTcpClientAsync(ct);
                _ = Task.Run(() => HandleHttpClientAsync(client, ct), ct);
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch
            {
            }
        }
    }

    private async Task HandleHttpClientAsync(TcpClient client, CancellationToken ct)
    {
        using (client)
        await using (var stream = client.GetStream())
        {
            try
            {
                client.ReceiveTimeout = 5000;
                using var reader = new StreamReader(stream, Encoding.ASCII, leaveOpen: true);
                string? requestLine = await reader.ReadLineAsync(ct);
                if (string.IsNullOrWhiteSpace(requestLine)) return;

                // Drain remaining request headers
                while (!string.IsNullOrEmpty(await reader.ReadLineAsync(ct))) { }

                var parts = requestLine.Split(' ');
                if (parts.Length < 2 || !parts[0].Equals("GET", StringComparison.OrdinalIgnoreCase))
                {
                    await WriteTextResponseAsync(stream, "405 Method Not Allowed", "Only GET is supported.", ct);
                    return;
                }

                string path = parts[1].Split('?')[0];
                if (!path.StartsWith("/g/", StringComparison.Ordinal))
                {
                    await WriteTextResponseAsync(stream, "404 Not Found", "Invalid link.", ct);
                    return;
                }

                string token = path[3..].Trim();
                CleanupExpired();
                if (!_shares.TryGetValue(token, out var entry))
                {
                    await WriteTextResponseAsync(stream, "410 Gone", "This PC Connector link has expired or been revoked.", ct);
                    return;
                }

                var fi = new FileInfo(entry.FilePath);
                if (!fi.Exists)
                {
                    await WriteTextResponseAsync(stream, "404 Not Found", "File is no longer available.", ct);
                    return;
                }

                string safeFileName = entry.FileName.Replace("\"", "");
                string headers =
                    "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/octet-stream\r\n" +
                    $"Content-Disposition: attachment; filename=\"{safeFileName}\"\r\n" +
                    $"Content-Length: {fi.Length}\r\n" +
                    "Cache-Control: no-store\r\n" +
                    "Connection: close\r\n\r\n";

                byte[] headerBytes = Encoding.ASCII.GetBytes(headers);
                await stream.WriteAsync(headerBytes, ct);

                await using var fs = File.OpenRead(fi.FullName);
                await fs.CopyToAsync(stream, 65536, ct);
                await stream.FlushAsync(ct);
            }
            catch
            {
                // Client disconnected early
            }
        }
    }

    private static async Task WriteTextResponseAsync(NetworkStream stream, string status, string body, CancellationToken ct)
    {
        byte[] bodyBytes = Encoding.UTF8.GetBytes(body);
        string resp =
            $"HTTP/1.1 {status}\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            $"Content-Length: {bodyBytes.Length}\r\n" +
            "Connection: close\r\n\r\n";
        await stream.WriteAsync(Encoding.ASCII.GetBytes(resp), ct);
        await stream.WriteAsync(bodyBytes, ct);
        await stream.FlushAsync(ct);
    }

    public void Stop()
    {
        _cts?.Cancel();
        _cts?.Dispose();
        _cts = null;
        _listener?.Stop();
        _listener = null;
    }

    public void Dispose() => Stop();
}
