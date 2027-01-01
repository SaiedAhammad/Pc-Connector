using System.IO;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

namespace PCConnector.Core;

public sealed class TlsCertificateManager
{
    public X509Certificate2 Certificate { get; }
    public string FingerprintSha256 { get; }

    public TlsCertificateManager(string dataDirectory)
    {
        Directory.CreateDirectory(dataDirectory);
        string pfxPath = Path.Combine(dataDirectory, "pc_connector_tls.pfx");
        string pwdPath = Path.Combine(dataDirectory, "pc_connector_tls.key");

        X509Certificate2? loaded = null;
        if (File.Exists(pfxPath) && File.Exists(pwdPath))
        {
            try
            {
                string pwd = File.ReadAllText(pwdPath).Trim();
                loaded = new X509Certificate2(
                    pfxPath,
                    pwd,
                    X509KeyStorageFlags.Exportable | X509KeyStorageFlags.PersistKeySet);
                if (loaded.NotAfter < DateTime.UtcNow.AddDays(30))
                {
                    loaded.Dispose();
                    loaded = null;
                }
            }
            catch
            {
                loaded = null;
            }
        }

        if (loaded == null)
        {
            string pwd = Convert.ToBase64String(RandomNumberGenerator.GetBytes(24));
            using var rsa = RSA.Create(2048);
            var req = new CertificateRequest(
                "CN=PC Connector Local Device",
                rsa,
                HashAlgorithmName.SHA256,
                RSASignaturePadding.Pkcs1);
            req.CertificateExtensions.Add(
                new X509BasicConstraintsExtension(false, false, 0, false));
            req.CertificateExtensions.Add(
                new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature | X509KeyUsageFlags.KeyEncipherment, false));

            using var generated = req.CreateSelfSigned(
                DateTimeOffset.UtcNow.AddDays(-1),
                DateTimeOffset.UtcNow.AddYears(10));

            byte[] pfxBytes = generated.Export(X509ContentType.Pfx, pwd);
            File.WriteAllBytes(pfxPath, pfxBytes);
            File.WriteAllText(pwdPath, pwd);

            loaded = new X509Certificate2(
                pfxBytes,
                pwd,
                X509KeyStorageFlags.Exportable | X509KeyStorageFlags.PersistKeySet);
        }

        Certificate = loaded;
        byte[] hash = SHA256.HashData(Certificate.RawData);
        FingerprintSha256 = string.Join(":", hash.Select(b => b.ToString("X2")));
    }
}
