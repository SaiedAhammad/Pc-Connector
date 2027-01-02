using System.Net.Http;
using System.Text.Json;

namespace PCConnector.Core;

public sealed record WindowsUpdateInfo(
    bool HasUpdate,
    string CurrentVersion,
    string LatestVersion,
    string DownloadUrl,
    string ErrorMessage = "");

public static class UpdateChecker
{
    private const string Repo = "SaiedAhammad/Pc-Connector";
    private const string LatestApiUrl = $"https://api.github.com/repos/{Repo}/releases/latest";
    private const string FallbackExeUrl = $"https://github.com/{Repo}/releases/latest/download/PCConnector-Setup-x64.exe";

    private static readonly HttpClient Http = new()
    {
        Timeout = TimeSpan.FromSeconds(8)
    };

    static UpdateChecker()
    {
        Http.DefaultRequestHeaders.TryAddWithoutValidation("User-Agent", "PCConnector-Windows");
        Http.DefaultRequestHeaders.TryAddWithoutValidation("Accept", "application/vnd.github+json");
    }

    public static async Task<WindowsUpdateInfo> CheckAsync()
    {
        var ver = typeof(UpdateChecker).Assembly.GetName().Version;
        string current = ver != null ? $"{ver.Major}.{ver.Minor}.{Math.Max(ver.Build, 0)}" : "1.0.0";

        try
        {
            string url = $"{LatestApiUrl}?t={DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()}";
            using var resp = await Http.GetAsync(url);
            if (!resp.IsSuccessStatusCode)
            {
                return new WindowsUpdateInfo(false, current, current, FallbackExeUrl, "GitHub unavailable.");
            }

            string body = await resp.Content.ReadAsStringAsync();
            using var doc = JsonDocument.Parse(body);
            var root = doc.RootElement;
            string tag = root.TryGetProperty("tag_name", out var t) ? t.GetString() ?? "" : "";
            string latest = tag.Trim().TrimStart('v', 'V');
            if (string.IsNullOrWhiteSpace(latest)) latest = current;

            string downloadUrl = FallbackExeUrl;
            if (root.TryGetProperty("assets", out var assets) && assets.ValueKind == JsonValueKind.Array)
            {
                foreach (var a in assets.EnumerateArray())
                {
                    string name = a.TryGetProperty("name", out var np) ? np.GetString() ?? "" : "";
                    if (name.Equals("PCConnector-Setup-x64.exe", StringComparison.OrdinalIgnoreCase))
                    {
                        downloadUrl = a.TryGetProperty("browser_download_url", out var bp) ? bp.GetString() ?? FallbackExeUrl : FallbackExeUrl;
                        break;
                    }
                }
            }

            bool newer = IsNewerVersion(current, latest);
            return new WindowsUpdateInfo(newer, current, latest, downloadUrl);
        }
        catch (Exception ex)
        {
            return new WindowsUpdateInfo(false, current, current, FallbackExeUrl, ex.Message);
        }
    }

    public static async Task<string?> DownloadAndLaunchUpdateAsync(
        WindowsUpdateInfo info,
        IProgress<int>? progress = null,
        CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(info.DownloadUrl)) return "Missing download URL.";
        try
        {
            using var dlClient = new HttpClient { Timeout = TimeSpan.FromMinutes(10) };
            dlClient.DefaultRequestHeaders.TryAddWithoutValidation("User-Agent", "PCConnector-Windows");

            using var resp = await dlClient.GetAsync(info.DownloadUrl, HttpCompletionOption.ResponseHeadersRead, ct);
            resp.EnsureSuccessStatusCode();

            long total = resp.Content.Headers.ContentLength ?? -1;
            string ext = info.DownloadUrl.Contains(".zip", StringComparison.OrdinalIgnoreCase) ? ".zip" : ".exe";
            string targetFile = System.IO.Path.Combine(System.IO.Path.GetTempPath(), $"PCConnector-Update-{info.LatestVersion}{ext}");

            await using (var src = await resp.Content.ReadAsStreamAsync(ct))
            await using (var dst = new System.IO.FileStream(targetFile, System.IO.FileMode.Create, System.IO.FileAccess.Write, System.IO.FileShare.None))
            {
                var buffer = new byte[64 * 1024];
                long readTotal = 0;
                int lastPct = -1;
                while (true)
                {
                    int n = await src.ReadAsync(buffer, ct);
                    if (n <= 0) break;
                    await dst.WriteAsync(buffer.AsMemory(0, n), ct);
                    readTotal += n;
                    if (total > 0)
                    {
                        int pct = (int)Math.Clamp(readTotal * 100 / total, 0, 100);
                        if (pct != lastPct)
                        {
                            lastPct = pct;
                            progress?.Report(pct);
                        }
                    }
                }
            }

            if (ext == ".exe")
            {
                // Run Setup installer directly over the existing version (in-place update, no manual uninstall needed)
                System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(targetFile)
                {
                    UseShellExecute = true
                });
            }
            else
            {
                // Portable zip fallback: wait for current app to exit, extract in-place, and relaunch
                string appDir = AppContext.BaseDirectory.TrimEnd('\\', '/');
                string exePath = System.IO.Path.Combine(appDir, "PCConnector.exe");
                string scriptPath = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "pcconnector_apply_update.ps1");
                string script =
                    $"Start-Sleep -Seconds 2\n" +
                    $"Expand-Archive -Path '{targetFile.Replace("'", "''")}' -DestinationPath '{appDir.Replace("'", "''")}' -Force\n" +
                    $"Start-Process '{exePath.Replace("'", "''")}'\n";
                await System.IO.File.WriteAllTextAsync(scriptPath, script, ct);
                System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo("powershell.exe",
                    $"-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File \"{scriptPath}\"")
                {
                    UseShellExecute = false,
                    CreateNoWindow = true
                });
            }

            return null;
        }
        catch (Exception ex)
        {
            return ex.Message;
        }
    }

    private static bool IsNewerVersion(string current, string latest)
    {
        var c = current.Split('.').Select(s => int.TryParse(s, out int n) ? n : 0).ToArray();
        var l = latest.Split('.').Select(s => int.TryParse(s, out int n) ? n : 0).ToArray();
        int len = Math.Max(c.Length, l.Length);
        for (int i = 0; i < len; i++)
        {
            int cv = i < c.Length ? c[i] : 0;
            int lv = i < l.Length ? l[i] : 0;
            if (lv > cv) return true;
            if (lv < cv) return false;
        }
        return false;
    }
}
