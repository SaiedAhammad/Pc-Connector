using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace PCConnector.Core;

public sealed class PairedDevice
{
    public string DeviceId { get; set; } = "";
    public string DeviceName { get; set; } = "";
    public string TokenHashHex { get; set; } = "";
    public DateTime PairedAtUtc { get; set; } = DateTime.UtcNow;
}

public sealed class AppSettings
{
    public string PcId { get; set; } = Guid.NewGuid().ToString();
    public string Language { get; set; } = "bn";
    public string Theme { get; set; } = "dark";
    public string PasswordSaltBase64 { get; set; } = "";
    public string PasswordHashBase64 { get; set; } = "";
    public string ReceiveFolder { get; set; } = "";
    public bool AutoAcceptPairedPhones { get; set; } = true;
    public bool AutoOpenReceivedFiles { get; set; } = true;
    public bool AllowRemoteUnlock { get; set; } = true;
    public List<PairedDevice> PairedDevices { get; set; } = new();
}

public sealed class PairedDeviceStore
{
    private readonly string _settingsPath;
    private readonly object _lock = new();
    public AppSettings Settings { get; }
    public string DataDirectory { get; }

    public PairedDeviceStore()
    {
        DataDirectory = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            "PCConnector");
        Directory.CreateDirectory(DataDirectory);
        _settingsPath = Path.Combine(DataDirectory, "settings.json");

        if (File.Exists(_settingsPath))
        {
            try
            {
                var json = File.ReadAllText(_settingsPath);
                Settings = JsonSerializer.Deserialize<AppSettings>(json) ?? new AppSettings();
            }
            catch
            {
                Settings = new AppSettings();
            }
        }
        else
        {
            Settings = new AppSettings();
        }

        if (string.IsNullOrWhiteSpace(Settings.ReceiveFolder))
        {
            Settings.ReceiveFolder = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
                "Downloads",
                "PCConnector");
        }
        Directory.CreateDirectory(Settings.ReceiveFolder);
        Save();
    }

    public bool HasPassword =>
        !string.IsNullOrWhiteSpace(Settings.PasswordSaltBase64) &&
        !string.IsNullOrWhiteSpace(Settings.PasswordHashBase64);

    public void SetPassword(string plainPassword)
    {
        lock (_lock)
        {
            if (string.IsNullOrEmpty(plainPassword))
            {
                Settings.PasswordSaltBase64 = "";
                Settings.PasswordHashBase64 = "";
            }
            else
            {
                byte[] salt = RandomNumberGenerator.GetBytes(16);
                byte[] hash = Rfc2898DeriveBytes.Pbkdf2(
                    Encoding.UTF8.GetBytes(plainPassword),
                    salt,
                    100_000,
                    HashAlgorithmName.SHA256,
                    32);
                Settings.PasswordSaltBase64 = Convert.ToBase64String(salt);
                Settings.PasswordHashBase64 = Convert.ToBase64String(hash);
            }
            Save();
        }
    }

    public bool VerifyPassword(string candidate)
    {
        if (!HasPassword) return true;
        try
        {
            byte[] salt = Convert.FromBase64String(Settings.PasswordSaltBase64);
            byte[] expected = Convert.FromBase64String(Settings.PasswordHashBase64);
            byte[] actual = Rfc2898DeriveBytes.Pbkdf2(
                Encoding.UTF8.GetBytes(candidate ?? ""),
                salt,
                100_000,
                HashAlgorithmName.SHA256,
                32);
            return CryptographicOperations.FixedTimeEquals(expected, actual);
        }
        catch
        {
            return false;
        }
    }

    public string RegisterPairedDevice(string deviceId, string deviceName)
    {
        string rawToken = Convert.ToHexString(RandomNumberGenerator.GetBytes(32));
        string tokenHash = HashToken(rawToken);
        lock (_lock)
        {
            Settings.PairedDevices.RemoveAll(d => d.DeviceId == deviceId);
            Settings.PairedDevices.Add(new PairedDevice
            {
                DeviceId = deviceId,
                DeviceName = deviceName,
                TokenHashHex = tokenHash,
                PairedAtUtc = DateTime.UtcNow
            });
            Save();
        }
        return rawToken;
    }

    public bool VerifyToken(string deviceId, string rawToken)
    {
        if (string.IsNullOrWhiteSpace(deviceId) || string.IsNullOrWhiteSpace(rawToken))
            return false;
        string actualHash = HashToken(rawToken);
        lock (_lock)
        {
            var dev = Settings.PairedDevices.FirstOrDefault(d => d.DeviceId == deviceId);
            if (dev == null) return false;
            return CryptographicOperations.FixedTimeEquals(
                Encoding.ASCII.GetBytes(dev.TokenHashHex),
                Encoding.ASCII.GetBytes(actualHash));
        }
    }

    public void RemoveDevice(string deviceId)
    {
        lock (_lock)
        {
            Settings.PairedDevices.RemoveAll(d => d.DeviceId == deviceId);
            Save();
        }
    }

    public void Save()
    {
        lock (_lock)
        {
            var json = JsonSerializer.Serialize(Settings, new JsonSerializerOptions { WriteIndented = true });
            File.WriteAllText(_settingsPath, json);
        }
    }

    private static string HashToken(string token) =>
        Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(token)));
}
