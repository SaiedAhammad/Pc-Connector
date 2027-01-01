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
