using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Windows;

namespace PCConnector.Core;

/// <summary>
/// Embedded creator attribution & integrity verifier for Windows builds.
/// </summary>
public static class CreatorAttribution
{
    private const byte XorKey = 0x5A;
    private const string ExpectedPhotoSha256 =
        "195a8a56b2d56d832d53506940fda101b84c5a175b1919ece7ac7142fd5a0711";

    public const string FacebookProfileUrl = "https://www.facebook.com/share/1AKvbgzx3H/";
    public const string FacebookPageUrl = "https://www.facebook.com/share/1KgcxK3xbc/";

    private const string EncNameBn = "uvziuvzkuvzduvz1uvzmuv3duvz8err83Lr847r89Lr917r89Lr8/A==";
    private const string EncNameEn = "CTszPz56GzI7Nzc7Pg==";
    private const string EncDuaBn =
        "uvz8uv3Ruv3Fuvzkuvzqerr8/Lr86rr8zLr85Lr84rr917r8/mB6uvzVuvzderr837r917r89br85Lr88Lr8xbr85Xq6/Pe6/OS6/Oi6/dF6uvzouvzkuvzNuvzouv3derr89rr85Hq6/M+6/OS6/Ma6/d16uvzVuvzouv3derr837r88rr927r8zbr917r86rr843q6/M+6/Oq6/d16uvzcuvz0uvzkuvzqerr8xrr88rr917r89Xq6/Py6/dG6/cW6/OR6uvzPuvzquvz2uv3duvzyuv/+err81br8xbr85Xq6/Pa6/PK6/de6/P26/du6/Pa6/OS6/PK6/de6/P26/PZ6uvzJerr88Lr86rr85br8wLr85br8/rr8/Lr93br86nq6/OK6/OS6/P+6/d16uvz2uvzluvzyuvzkuvz0uv3Yuvzouv3Xuvz1uv3derr87Lr93br8xbr85Lr86nq6/M+6/Oq6/P66/d16uvzwuvzkuvzquv3duvzyuv/+";
    private const string EncDuaEn =
        "Hi87egg/Ky8/KS5gehM8ei4yMyl6OyoqejMpejI/Nio8LzZ6LjV6IzUvdnoqNj87KT96KD83Pzc4Pyh6Nz96MzR6IzUvKHoqKDsjPygpdHocPz82ejwoPz96LjV6KTI7KD96My56LTMuMno8KDM/ND4pejs0Pno8OzczNiN6PDUoejwoPz90";
    private const string EncCopyrightBn =
        "mPN6uv3yuv38uv3yuv33err84rr85Lr83br89br85rr93br8/Hq6/Ny6/OO6/PS6/de6/PS6/Px6cgk7Mz8+ehsyOzc3Oz5zerjaznq6/OK6/Oq6/de6/Pa6/OK6/de6/Pa6/P66/de6/PZ6uvziuvzYuvzquvzPuv3Xuvztuvzluvz+";
    private const string EncCopyrightEn =
        "mPN6aGpobXoJOzM/PnobMjs3Nzs+erjaznobNjZ6CDM9Mi4pegg/KT8oLD8+";

    private static string Decode(string b64)
    {
        try
        {
            byte[] raw = Convert.FromBase64String(b64);
            for (int i = 0; i < raw.Length; i++)
                raw[i] = (byte)(raw[i] ^ XorKey);
            return Encoding.UTF8.GetString(raw);
        }
        catch
        {
            return "Saied Ahammad";
        }
    }

    public static string NameBn => Decode(EncNameBn);
    public static string NameEn => Decode(EncNameEn);
    public static string DuaBn => Decode(EncDuaBn);
    public static string DuaEn => Decode(EncDuaEn);
    public static string CopyrightBn => Decode(EncCopyrightBn);
    public static string CopyrightEn => Decode(EncCopyrightEn);

    public static bool VerifyPhotoIntegrity()
    {
        try
        {
            var uri = new Uri("pack://application:,,,/Assets/creator_saied_ahammad.jpg", UriKind.Absolute);
            var info = Application.GetResourceStream(uri);
            if (info?.Stream == null) return false;
            using var s = info.Stream;
            string hex = Convert.ToHexString(SHA256.HashData(s));
            return hex.Equals(ExpectedPhotoSha256, StringComparison.OrdinalIgnoreCase);
        }
        catch
        {
            return false;
        }
    }
}
