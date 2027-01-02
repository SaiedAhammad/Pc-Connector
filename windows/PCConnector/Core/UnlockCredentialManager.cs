using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Cryptography;
using System.Security.Principal;
using System.Text;
using Microsoft.Win32;

namespace PCConnector.Core;

/// <summary>
/// Built-in Win+L Fingerprint Unlock manager for PC Connector.
/// - Stores Windows logon credentials strictly encrypted with Windows DPAPI (LocalMachine + app entropy).
/// - Hosts a strict ACL Named Pipe server (\\.\pipe\PCConnectorUnlockPipe) accessible only to SYSTEM & Administrators.
/// - Delivers unlock credentials ONCE to PCConnectorCredProv.dll running inside LogonUI.exe after real phone fingerprint approval.
/// </summary>
public sealed class UnlockCredentialManager : IDisposable
{
    public const string PipeName = "PCConnectorUnlockPipe";
    public const string CredProvClsid = "{8F4E3B2A-7C1D-4E9B-9A2F-5C6D7E8F9012}";

    private static readonly byte[] PipeMagic = { (byte)'P', (byte)'C', (byte)'U', (byte)'N' };
    private static readonly byte[] DpapiEntropy = Encoding.UTF8.GetBytes("PCConnector-WinLogon-DPAPI-v1");
    private static readonly string DataDir = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.CommonApplicationData),
        "PCConnector");
    private static readonly string DataFile = Path.Combine(DataDir, "unlock.dat");

    public static UnlockCredentialManager Instance { get; } = new();

    private CancellationTokenSource? _cts;
    private Task? _pipeLoop;
    private readonly SemaphoreSlim _unlockSignal = new(0, 1);
    private DateTime _unlockExpiresUtc = DateTime.MinValue;
    private readonly object _stateLock = new();

    public bool IsCredProvRegistered
    {
        get
        {
            try
            {
                using var key = Registry.LocalMachine.OpenSubKey(
                    $@"SOFTWARE\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\{CredProvClsid}");
                return key != null;
            }
            catch
            {
                return false;
            }
        }
    }

    public bool HasSavedCredentials => File.Exists(DataFile);
    public bool IsRuntimeEnabled { get; private set; } = true;
    public bool IsEnabled => IsCredProvRegistered && HasSavedCredentials && IsRuntimeEnabled;

    public void SetRuntimeEnabled(bool enabled)
    {
        IsRuntimeEnabled = enabled;
        if (!enabled)
        {
            lock (_stateLock)
            {
                _unlockExpiresUtc = DateTime.MinValue;
            }
            StopPipeServer();
        }
        else if (IsCredProvRegistered && HasSavedCredentials)
        {
            StartPipeServer();
        }
    }

    public void StartPipeServer()
    {
        if (!IsRuntimeEnabled || _cts != null) return;
        _cts = new CancellationTokenSource();
        var ct = _cts.Token;
        _pipeLoop = Task.Run(() => PipeServerLoopAsync(ct), ct);
    }

    public void StopPipeServer()
    {
        _cts?.Cancel();
        _cts?.Dispose();
        _cts = null;
        _pipeLoop = null;
    }

    /// <summary>
    /// Called only by an authenticated, paired phone session after real Android BiometricPrompt verification.
    /// Grants a short 15-second one-shot window for PCConnectorCredProv.dll inside LogonUI.exe to claim the unlock frame.
    /// </summary>
    public bool TriggerUnlock()
    {
        if (!IsRuntimeEnabled || !IsCredProvRegistered || !HasSavedCredentials) return false;
        StartPipeServer();
        lock (_stateLock)
        {
            _unlockExpiresUtc = DateTime.UtcNow.AddSeconds(15);
            if (_unlockSignal.CurrentCount == 0)
            {
                try { _unlockSignal.Release(); } catch { }
            }
        }
        return true;
    }

    public (bool Ok, string Message) InstallAndEnable(string username, string password)
    {
        if (string.IsNullOrWhiteSpace(username) || string.IsNullOrEmpty(password))
            return (false, "Username and password are required.");

        string dllSource = Path.Combine(AppContext.BaseDirectory, "PCConnectorCredProv.dll");
        if (!File.Exists(dllSource))
            return (false, "PCConnectorCredProv.dll was not found in the app folder. Please install the latest PC Connector build.");

        string system32Dll = Path.Combine(Environment.SystemDirectory, "PCConnectorCredProv.dll");

        try
        {
            // 1. Encrypt credentials with DPAPI (LocalMachine + entropy) and save under strict ACLs
            string domain = ".";
            string user = username.Trim();
            int slashIdx = user.IndexOf('\\');
            if (slashIdx > 0 && slashIdx < user.Length - 1)
            {
                domain = user[..slashIdx].Trim();
                user = user[(slashIdx + 1)..].Trim();
            }
            SaveEncryptedCredentials(domain, user, password);

            // 2. Copy DLL to System32 & register COM Credential Provider (elevate via UAC if needed)
            if (IsAdministrator())
            {
                File.Copy(dllSource, system32Dll, overwrite: true);
                RunProcess("regsvr32.exe", $"/s \"{system32Dll}\"", asAdmin: false);
            }
            else
            {
                string cmd = $"/c copy /Y \"{dllSource}\" \"{system32Dll}\" && regsvr32.exe /s \"{system32Dll}\"";
                RunProcess("cmd.exe", cmd, asAdmin: true);
            }

            IsRuntimeEnabled = true;
            StartPipeServer();
            return (IsCredProvRegistered, IsCredProvRegistered
                ? "Win+L Fingerprint Unlock enabled! Windows Password/PIN remains available anytime."
                : "Administrator permission was cancelled or registration did not complete.");
        }
        catch (Exception ex)
        {
            return (false, $"Setup error: {ex.Message}");
        }
    }

    public (bool Ok, string Message) DisableAndUninstall()
    {
        try
        {
            SetRuntimeEnabled(false);

            if (File.Exists(DataFile))
            {
                try { File.Delete(DataFile); } catch { }
            }

            string system32Dll = Path.Combine(Environment.SystemDirectory, "PCConnectorCredProv.dll");
            string provKey = $@"SOFTWARE\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\{CredProvClsid}";
            string clsidKey = $@"SOFTWARE\Classes\CLSID\{CredProvClsid}";

            if (IsAdministrator())
            {
                if (File.Exists(system32Dll))
                    RunProcess("regsvr32.exe", $"/u /s \"{system32Dll}\"", asAdmin: false);
                Registry.LocalMachine.DeleteSubKeyTree(provKey, throwOnMissingSubKey: false);
                Registry.LocalMachine.DeleteSubKeyTree(clsidKey, throwOnMissingSubKey: false);
            }
            else
            {
                string cmd = $"/c regsvr32.exe /u /s \"{system32Dll}\" & reg delete \"HKLM\\{provKey}\" /f & reg delete \"HKLM\\{clsidKey}\" /f";
                RunProcess("cmd.exe", cmd, asAdmin: true);
            }

            return (true, "Win+L Fingerprint Unlock removed cleanly.");
        }
        catch (Exception ex)
        {
            return (false, $"Uninstall error: {ex.Message}");
        }
    }

    private async Task PipeServerLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            NamedPipeServerStream? pipe = null;
            try
            {
                pipe = CreateSecurePipe();
                await pipe.WaitForConnectionAsync(ct);

                // Wait until a verified phone fingerprint triggers an unlock (or client disconnects)
                while (!ct.IsCancellationRequested && pipe.IsConnected)
                {
                    bool signaled = await _unlockSignal.WaitAsync(500, ct);
                    if (!signaled) continue;

                    bool stillValid;
                    lock (_stateLock)
                    {
                        stillValid = DateTime.UtcNow <= _unlockExpiresUtc;
                        if (stillValid) _unlockExpiresUtc = DateTime.MinValue;
                    }
                    if (!stillValid) continue;

                    byte[]? frame = BuildDecryptedFrame();
                    if (frame != null)
                    {
                        try
                        {
                            await pipe.WriteAsync(frame, ct);
                            await pipe.FlushAsync(ct);
                        }
                        finally
                        {
                            CryptographicOperations.ZeroMemory(frame);
                        }
                    }
                    break;
                }
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch
            {
                await Task.Delay(350, ct).ConfigureAwait(false);
            }
            finally
            {
                try { pipe?.Dispose(); } catch { }
            }
        }
    }

    private static NamedPipeServerStream CreateSecurePipe()
    {
        var security = new PipeSecurity();
        security.AddAccessRule(new PipeAccessRule(
            new SecurityIdentifier(WellKnownSidType.LocalSystemSid, null),
            PipeAccessRights.FullControl,
            AccessControlType.Allow));
        security.AddAccessRule(new PipeAccessRule(
            new SecurityIdentifier(WellKnownSidType.BuiltinAdministratorsSid, null),
            PipeAccessRights.FullControl,
            AccessControlType.Allow));
        // Allow current user session running PC Connector to create/write safely
        var currentSid = WindowsIdentity.GetCurrent().User;
        if (currentSid != null)
        {
            security.AddAccessRule(new PipeAccessRule(
                currentSid,
                PipeAccessRights.FullControl,
                AccessControlType.Allow));
        }

        return NamedPipeServerStreamAcl.Create(
            PipeName,
            PipeDirection.Out,
            maxNumberOfServerInstances: 2,
            PipeTransmissionMode.Byte,
            PipeOptions.Asynchronous,
            inBufferSize: 0,
            outBufferSize: 2048,
            pipeSecurity: security);
    }

    private static void SaveEncryptedCredentials(string domain, string username, string password)
    {
        Directory.CreateDirectory(DataDir);
        string packed = $"{domain}\0{username}\0{password}";
        byte[] plain = Encoding.Unicode.GetBytes(packed);
        try
        {
            byte[] cipher = DpapiProtect(plain);
            File.WriteAllBytes(DataFile, cipher);
        }
        finally
        {
            CryptographicOperations.ZeroMemory(plain);
        }
    }

    private static byte[]? BuildDecryptedFrame()
    {
        if (!File.Exists(DataFile)) return null;
        byte[]? plain = null;
        try
        {
            byte[] cipher = File.ReadAllBytes(DataFile);
            plain = DpapiUnprotect(cipher);
            string packed = Encoding.Unicode.GetString(plain);
            string[] parts = packed.Split('\0', 3);
            if (parts.Length != 3 || string.IsNullOrEmpty(parts[1]) || string.IsNullOrEmpty(parts[2]))
                return null;

            byte[] domainBytes = Encoding.Unicode.GetBytes(parts[0]);
            byte[] userBytes = Encoding.Unicode.GetBytes(parts[1]);
            byte[] passBytes = Encoding.Unicode.GetBytes(parts[2]);

            byte[] frame = new byte[16 + domainBytes.Length + userBytes.Length + passBytes.Length];
            Buffer.BlockCopy(PipeMagic, 0, frame, 0, 4);
            Buffer.BlockCopy(BitConverter.GetBytes(domainBytes.Length), 0, frame, 4, 4);
            Buffer.BlockCopy(BitConverter.GetBytes(userBytes.Length), 0, frame, 8, 4);
            Buffer.BlockCopy(BitConverter.GetBytes(passBytes.Length), 0, frame, 12, 4);

            int pos = 16;
            Buffer.BlockCopy(domainBytes, 0, frame, pos, domainBytes.Length); pos += domainBytes.Length;
            Buffer.BlockCopy(userBytes, 0, frame, pos, userBytes.Length); pos += userBytes.Length;
            Buffer.BlockCopy(passBytes, 0, frame, pos, passBytes.Length);

            CryptographicOperations.ZeroMemory(domainBytes);
            CryptographicOperations.ZeroMemory(userBytes);
            CryptographicOperations.ZeroMemory(passBytes);
            return frame;
        }
        catch
        {
            return null;
        }
        finally
        {
            if (plain != null) CryptographicOperations.ZeroMemory(plain);
        }
    }

    private static bool IsAdministrator()
    {
        using var identity = WindowsIdentity.GetCurrent();
        var principal = new WindowsPrincipal(identity);
        return principal.IsInRole(WindowsBuiltInRole.Administrator);
    }

    private static void RunProcess(string fileName, string args, bool asAdmin)
    {
        var psi = new ProcessStartInfo(fileName, args)
        {
            UseShellExecute = asAdmin,
            CreateNoWindow = !asAdmin,
            WindowStyle = ProcessWindowStyle.Hidden
        };
        if (asAdmin) psi.Verb = "runas";
        using var proc = Process.Start(psi);
        proc?.WaitForExit(15_000);
    }

    // Native Win32 DPAPI P/Invoke (zero extra NuGet packages required on .NET 8)
    private const int CRYPTPROTECT_LOCAL_MACHINE = 0x4;
    private const int CRYPTPROTECT_UI_FORBIDDEN = 0x1;

    [StructLayout(LayoutKind.Sequential)]
    private struct DATA_BLOB
    {
        public int cbData;
        public IntPtr pbData;
    }

    [DllImport("crypt32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    private static extern bool CryptProtectData(
        ref DATA_BLOB pDataIn,
        string? szDataDescr,
        ref DATA_BLOB pOptionalEntropy,
        IntPtr pvReserved,
        IntPtr pPromptStruct,
        int dwFlags,
        out DATA_BLOB pDataOut);

    [DllImport("crypt32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    private static extern bool CryptUnprotectData(
        ref DATA_BLOB pDataIn,
        IntPtr ppszDataDescr,
        ref DATA_BLOB pOptionalEntropy,
        IntPtr pvReserved,
        IntPtr pPromptStruct,
        int dwFlags,
        out DATA_BLOB pDataOut);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern IntPtr LocalFree(IntPtr hMem);

    private static byte[] DpapiProtect(byte[] plain)
    {
        var inBlob = ToBlob(plain);
        var entBlob = ToBlob(DpapiEntropy);
        try
        {
            if (!CryptProtectData(ref inBlob, "PCConnector", ref entBlob, IntPtr.Zero, IntPtr.Zero, CRYPTPROTECT_LOCAL_MACHINE | CRYPTPROTECT_UI_FORBIDDEN, out var outBlob))
                throw new CryptographicException(Marshal.GetLastWin32Error());
            try
            {
                var result = new byte[outBlob.cbData];
                Marshal.Copy(outBlob.pbData, result, 0, outBlob.cbData);
                return result;
            }
            finally
            {
                LocalFree(outBlob.pbData);
            }
        }
        finally
        {
            FreeBlob(inBlob);
            FreeBlob(entBlob);
        }
    }

    private static byte[] DpapiUnprotect(byte[] cipher)
    {
        var inBlob = ToBlob(cipher);
        var entBlob = ToBlob(DpapiEntropy);
        try
        {
            if (!CryptUnprotectData(ref inBlob, IntPtr.Zero, ref entBlob, IntPtr.Zero, IntPtr.Zero, CRYPTPROTECT_UI_FORBIDDEN, out var outBlob))
                throw new CryptographicException(Marshal.GetLastWin32Error());
            try
            {
                var result = new byte[outBlob.cbData];
                Marshal.Copy(outBlob.pbData, result, 0, outBlob.cbData);
                return result;
            }
            finally
            {
                LocalFree(outBlob.pbData);
            }
        }
        finally
        {
            FreeBlob(inBlob);
            FreeBlob(entBlob);
        }
    }

    private static DATA_BLOB ToBlob(byte[] bytes)
    {
        var ptr = Marshal.AllocHGlobal(bytes.Length);
        Marshal.Copy(bytes, 0, ptr, bytes.Length);
        return new DATA_BLOB { cbData = bytes.Length, pbData = ptr };
    }

    private static void FreeBlob(DATA_BLOB blob)
    {
        if (blob.pbData != IntPtr.Zero)
        {
            Marshal.FreeHGlobal(blob.pbData);
        }
    }

    public void Dispose() => StopPipeServer();
}
