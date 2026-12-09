using System.Collections.Concurrent;
using System.Net.Security;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

namespace Gateway;

// Serves <certsDir>/<host>/fullchain.pem + privkey.pem by SNI (written by the certbot sidecar). Files are re-read when
// their timestamp changes, so renewals need no restart. Hosts without a certificate get a self-signed placeholder.
public sealed class CertificateStore(string certsDir, ILogger<CertificateStore> log)
{
    private sealed record Entry(SslStreamCertificateContext Context, DateTime Stamp, DateTime NotAfter);

    private readonly ConcurrentDictionary<string, Entry> _cache = new(StringComparer.OrdinalIgnoreCase);
    private readonly SslStreamCertificateContext _fallback = SslStreamCertificateContext.Create(SelfSigned(), null, offline: true);

    public SslStreamCertificateContext Select(string? host)
    {
        if (string.IsNullOrEmpty(host) || Uri.CheckHostName(host) != UriHostNameType.Dns) return _fallback;
        var chain = Path.Combine(certsDir, host.ToLowerInvariant(), "fullchain.pem");
        var key = Path.Combine(certsDir, host.ToLowerInvariant(), "privkey.pem");
        try
        {
            if (!File.Exists(chain) || !File.Exists(key)) return _fallback;
            var stamp = File.GetLastWriteTimeUtc(chain);
            if (_cache.TryGetValue(host, out var hit) && hit.Stamp == stamp) return hit.Context;

            var leaf = X509Certificate2.CreateFromPemFile(chain, key);
            var all = new X509Certificate2Collection();
            all.ImportFromPemFile(chain);
            var intermediates = new X509Certificate2Collection();
            foreach (var c in all)
                if (!c.Thumbprint.Equals(leaf.Thumbprint, StringComparison.OrdinalIgnoreCase)) intermediates.Add(c);
            var entry = new Entry(SslStreamCertificateContext.Create(leaf, intermediates, offline: true), stamp, leaf.NotAfter);
            _cache[host] = entry;
            log.LogInformation("certificate loaded for {Host}, expires {NotAfter:u}", host, leaf.NotAfter.ToUniversalTime());
            return entry.Context;
        }
        catch (Exception e) when (e is CryptographicException or IOException or UnauthorizedAccessException)
        {
            log.LogError(e, "cannot load certificate for {Host}", host);
            return _fallback;
        }
    }

    public DateTime? ExpiryOf(string host)
    {
        Select(host);
        return _cache.TryGetValue(host, out var e) ? e.NotAfter.ToUniversalTime() : null;
    }

    private static X509Certificate2 SelfSigned()
    {
        using var rsa = RSA.Create(2048);
        var req = new CertificateRequest("CN=gateway.invalid", rsa, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
        return req.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddYears(5));
    }
}
