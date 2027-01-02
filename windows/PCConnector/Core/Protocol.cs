using System.Buffers.Binary;
using System.IO;
using System.Text;
using System.Text.Json;

namespace PCConnector.Core;

public static class Protocol
{
    public const byte Magic0 = 0x50; // 'P'
    public const byte Magic1 = 0x43; // 'C'
    public const byte Version = 0x01;

    public const int DiscoveryPort = 45820;
    public const int TlsPort = 45821;
    public const int GuestHttpPort = 45823;
    public const int MaxFrameSize = 16 * 1024 * 1024;
    public const int FileChunkSize = 64 * 1024;
    public const int TransferIdLen = 36;

    // Security & Pairing
    public const byte TypeHello = 0x01;
    public const byte TypeHelloAck = 0x02;
    public const byte TypePairRequest = 0x03;
    public const byte TypePairResult = 0x04;
    public const byte TypeConnectRequest = 0x05;
    public const byte TypeConnectDecision = 0x06;
    public const byte TypePing = 0x07;
    public const byte TypePong = 0x08;
    public const byte TypeDisconnect = 0x09;
    public const byte TypeError = 0x0A;

    // Input Control & Clipboard (Items 4 & 7)
    public const byte TypeMouseMove = 0x10;
    public const byte TypeMouseButton = 0x11;
    public const byte TypeMouseScroll = 0x12;
    public const byte TypeKeyText = 0x13;
    public const byte TypeKeyCombo = 0x14;
    public const byte TypeKeyEvent = 0x15;
    public const byte TypeClipboardSync = 0x16;

    // File Transfer, Notes & Bubble Drop (Items 5 & 6)
    public const byte TypeFileOffer = 0x20;
    public const byte TypeFileOfferAck = 0x21;
    public const byte TypeFileChunk = 0x22;
    public const byte TypeFileComplete = 0x23;
    public const byte TypeFileCancel = 0x24;
    public const byte TypeNoteSend = 0x25;
    public const byte TypeBubblePreview = 0x26;
    public const byte TypeBubbleCommit = 0x27;
    public const byte TypeBubbleCancel = 0x28;
    public const byte TypePcFilesListReq = 0x29;
    public const byte TypePcFilesListRes = 0x2A;
    public const byte TypePcFilePullReq = 0x2B;

    // Media, Browser, Apps, Slides & Volume (Item 8)
    public const byte TypeMediaAction = 0x30;
    public const byte TypeVolumeDelta = 0x31;
    public const byte TypeSlideAction = 0x33;
    public const byte TypeAppListReq = 0x34;
    public const byte TypeAppListRes = 0x35;
    public const byte TypeAppLaunch = 0x36;
    public const byte TypeAppSwitch = 0x37;

    // Power Controls (Item 9)
    public const byte TypePowerAction = 0x40;

    // Guest QR Download Link (Item 10)
    public const byte TypeGuestLinkCreate = 0x48;
    public const byte TypeGuestLinkInfo = 0x49;
    public const byte TypeGuestLinkRevoke = 0x4A;

    // PC Audio, Remote Screen, System Stats, Gamepad & Graphics Tablet (Items 11-15)
    public const byte TypeSysStatsReq = 0x50;
    public const byte TypeSysStatsRes = 0x51;
    public const byte TypeScreenControl = 0x52;
    public const byte TypeScreenFrame = 0x53;
    public const byte TypeScreenTouch = 0x54;
    public const byte TypeAudioControl = 0x55;
    public const byte TypeAudioPcm = 0x56;
    public const byte TypeGamepadState = 0x57;
    public const byte TypeTabletPointer = 0x58;
    public const byte TypeRecorderControl = 0x59;

    public readonly record struct Frame(byte Type, byte[] Payload)
    {
        public JsonDocument AsJson()
        {
            return Payload.Length == 0
                ? JsonDocument.Parse("{}")
                : JsonDocument.Parse(Payload);
        }
    }

    public static async Task<Frame?> ReadFrameAsync(Stream stream, CancellationToken ct)
    {
        var header = new byte[8];
        if (!await ReadExactAsync(stream, header, ct))
            return null;

        if (header[0] != Magic0 || header[1] != Magic1)
            throw new IOException("Invalid frame magic.");
        if (header[2] != Version)
            throw new IOException($"Unsupported protocol version: {header[2]}");

        byte type = header[3];
        int length = BinaryPrimitives.ReadInt32BigEndian(header.AsSpan(4, 4));
        if (length < 0 || length > MaxFrameSize)
            throw new IOException($"Invalid frame length: {length}");

        var payload = new byte[length];
        if (length > 0 && !await ReadExactAsync(stream, payload, ct))
            return null;

        return new Frame(type, payload);
    }

    public static Task WriteJsonFrameAsync(Stream stream, byte type, object obj, CancellationToken ct)
    {
        byte[] jsonBytes = JsonSerializer.SerializeToUtf8Bytes(obj);
        return WriteFrameAsync(stream, type, jsonBytes, ct);
    }

    public static async Task WriteFrameAsync(Stream stream, byte type, byte[] payload, CancellationToken ct)
    {
        if (payload.Length > MaxFrameSize)
            throw new IOException($"Payload too large: {payload.Length}");

        var packet = new byte[8 + payload.Length];
        packet[0] = Magic0;
        packet[1] = Magic1;
        packet[2] = Version;
        packet[3] = type;
        BinaryPrimitives.WriteInt32BigEndian(packet.AsSpan(4, 4), payload.Length);
        if (payload.Length > 0)
            Buffer.BlockCopy(payload, 0, packet, 8, payload.Length);

        await stream.WriteAsync(packet, ct);
        await stream.FlushAsync(ct);
    }

    public static byte[] BuildFileChunkPayload(string transferId, long offset, byte[] data, int dataLength)
    {
        var paddedId = transferId.PadRight(TransferIdLen, ' ')[..TransferIdLen];
        var buffer = new byte[TransferIdLen + 8 + dataLength];
        Encoding.ASCII.GetBytes(paddedId, 0, TransferIdLen, buffer, 0);
        BinaryPrimitives.WriteInt64BigEndian(buffer.AsSpan(TransferIdLen, 8), offset);
        Buffer.BlockCopy(data, 0, buffer, TransferIdLen + 8, dataLength);
        return buffer;
    }

    public static (string TransferId, long Offset, ReadOnlyMemory<byte> Data) ParseFileChunkPayload(byte[] payload)
    {
        if (payload.Length < TransferIdLen + 8)
            throw new IOException("Truncated FILE_CHUNK payload.");
        string id = Encoding.ASCII.GetString(payload, 0, TransferIdLen).Trim();
        long offset = BinaryPrimitives.ReadInt64BigEndian(payload.AsSpan(TransferIdLen, 8));
        var data = new ReadOnlyMemory<byte>(payload, TransferIdLen + 8, payload.Length - TransferIdLen - 8);
        return (id, offset, data);
    }

    private static async Task<bool> ReadExactAsync(Stream stream, byte[] buffer, CancellationToken ct)
    {
        int total = 0;
        while (total < buffer.Length)
        {
            int n = await stream.ReadAsync(buffer.AsMemory(total, buffer.Length - total), ct);
            if (n == 0)
                return false;
            total += n;
        }
        return true;
    }
}
