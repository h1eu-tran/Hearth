using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

namespace Hearth.Agent;

/**
 * The agent's own self-signed HTTPS certificate. The tablet trusts it by its SHA-256 fingerprint,
 * which travels in the pairing QR. The private key is kept in a PFX protected with Windows DPAPI
 * (only this Windows user can open it), in %LOCALAPPDATA%\Hearth\agent-cert.bin.
 */
internal static class CertStore
{
    private static string FilePath => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Hearth", "agent-cert.bin");

    public static X509Certificate2 LoadOrCreate()
    {
        try
        {
            if (File.Exists(FilePath))
            {
                var pfx = ProtectedData.Unprotect(File.ReadAllBytes(FilePath), null, DataProtectionScope.CurrentUser);
                var cert = X509CertificateLoader.LoadPkcs12(pfx, null, X509KeyStorageFlags.UserKeySet | X509KeyStorageFlags.Exportable);
                if (cert.NotAfter > DateTime.Now.AddDays(30)) return cert;
            }
        }
        catch { /* make a new one */ }
        return Create();
    }

    /** Makes a new certificate. Tablets paired before then must pair again, because the fingerprint changes. */
    public static X509Certificate2 Create()
    {
        using var rsa = RSA.Create(2048);
        var req = new CertificateRequest($"CN=Hearth Agent {Environment.MachineName}", rsa, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
        req.CertificateExtensions.Add(new X509BasicConstraintsExtension(false, false, 0, false));
        req.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature | X509KeyUsageFlags.KeyEncipherment, false));
        req.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension([new Oid("1.3.6.1.5.5.7.3.1")], false));
        var san = new SubjectAlternativeNameBuilder();
        san.AddDnsName(Environment.MachineName);
        san.AddDnsName("localhost");
        req.CertificateExtensions.Add(san.Build());
        using var made = req.CreateSelfSigned(DateTimeOffset.Now.AddDays(-1), DateTimeOffset.Now.AddYears(10));
        var pfx = made.Export(X509ContentType.Pfx);
        Directory.CreateDirectory(Path.GetDirectoryName(FilePath)!);
        File.WriteAllBytes(FilePath, ProtectedData.Protect(pfx, null, DataProtectionScope.CurrentUser));
        return X509CertificateLoader.LoadPkcs12(pfx, null, X509KeyStorageFlags.UserKeySet | X509KeyStorageFlags.Exportable);
    }

    /** Lower-case hex SHA-256 of the DER certificate, as the tablet pins it. */
    public static string Fingerprint(X509Certificate2 cert) => Convert.ToHexStringLower(SHA256.HashData(cert.RawData));
}
