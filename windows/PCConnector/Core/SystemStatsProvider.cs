using System.IO;
using System.Runtime.InteropServices;

namespace PCConnector.Core;

public sealed record SystemStatsSnapshot(
    double CpuPercent,
    double RamUsedGb,
    double RamTotalGb,
    double DiskFreeGb,
    double DiskTotalGb,
    string OsVersion,
    string MachineName,
    long UptimeSeconds);

public static class SystemStatsProvider
{
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Auto)]
    private struct MEMORYSTATUSEX
    {
        public uint dwLength;
        public uint dwMemoryLoad;
        public ulong ullTotalPhys;
        public ulong ullAvailPhys;
        public ulong ullTotalPageFile;
        public ulong ullAvailPageFile;
        public ulong ullTotalVirtual;
        public ulong ullAvailVirtual;
        public ulong ullAvailExtendedVirtual;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct FILETIME
    {
        public uint dwLowDateTime;
        public uint dwHighDateTime;
        public ulong ToUInt64() => ((ulong)dwHighDateTime << 32) | dwLowDateTime;
    }

    [DllImport("kernel32.dll", CharSet = CharSet.Auto, SetLastError = true)]
    private static extern bool GlobalMemoryStatusEx(ref MEMORYSTATUSEX lpBuffer);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern bool GetSystemTimes(out FILETIME lpIdleTime, out FILETIME lpKernelTime, out FILETIME lpUserTime);

    private static ulong _lastIdle;
    private static ulong _lastKernel;
    private static ulong _lastUser;
    private static bool _hasPrevSample;
    private static readonly object SampleLock = new();

    public static SystemStatsSnapshot ReadSnapshot()
    {
        double cpu = ReadCpuPercent();

        var mem = new MEMORYSTATUSEX { dwLength = (uint)Marshal.SizeOf<MEMORYSTATUSEX>() };
        double ramTotalGb = 0;
        double ramUsedGb = 0;
        if (GlobalMemoryStatusEx(ref mem))
        {
            ramTotalGb = mem.ullTotalPhys / (1024.0 * 1024.0 * 1024.0);
            ramUsedGb = (mem.ullTotalPhys - mem.ullAvailPhys) / (1024.0 * 1024.0 * 1024.0);
        }

        double diskFreeGb = 0;
        double diskTotalGb = 0;
        try
        {
            string sysRoot = Path.GetPathRoot(Environment.SystemDirectory) ?? "C:\\";
            var drive = new DriveInfo(sysRoot);
            if (drive.IsReady)
            {
                diskFreeGb = drive.AvailableFreeSpace / (1024.0 * 1024.0 * 1024.0);
                diskTotalGb = drive.TotalSize / (1024.0 * 1024.0 * 1024.0);
            }
        }
        catch
        {
        }

        return new SystemStatsSnapshot(
            CpuPercent: Math.Round(cpu, 1),
            RamUsedGb: Math.Round(ramUsedGb, 1),
            RamTotalGb: Math.Round(ramTotalGb, 1),
            DiskFreeGb: Math.Round(diskFreeGb, 1),
            DiskTotalGb: Math.Round(diskTotalGb, 1),
            OsVersion: Environment.OSVersion.VersionString,
            MachineName: Environment.MachineName,
            UptimeSeconds: Environment.TickCount64 / 1000L);
    }

    private static double ReadCpuPercent()
    {
        lock (SampleLock)
        {
            if (!GetSystemTimes(out var idleFt, out var kernelFt, out var userFt))
                return 0;

            ulong idle = idleFt.ToUInt64();
            ulong kernel = kernelFt.ToUInt64();
            ulong user = userFt.ToUInt64();

            if (!_hasPrevSample)
            {
                _lastIdle = idle;
                _lastKernel = kernel;
                _lastUser = user;
                _hasPrevSample = true;
                return 0;
            }

            ulong idleDiff = idle - _lastIdle;
            ulong totalDiff = (kernel - _lastKernel) + (user - _lastUser);
            _lastIdle = idle;
            _lastKernel = kernel;
            _lastUser = user;

            if (totalDiff == 0) return 0;
            double busy = (double)(totalDiff - Math.Min(idleDiff, totalDiff)) / totalDiff * 100.0;
            return Math.Clamp(busy, 0, 100);
        }
    }
}
