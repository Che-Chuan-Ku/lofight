using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using Yarp.ReverseProxy.Configuration;

namespace Gateway;

// One file per site in the sites directory (sites/<name>.json). The file name is not significant; "site" is the identity
// that every log line, metric and trace carries.
public sealed class SiteFile
{
    public string Site { get; set; } = "";
    public string? Owner { get; set; }
    public List<string> Hosts { get; set; } = [];
    // Shorthand for a single catch-all route.
    public string? Upstream { get; set; }
    public List<SiteRoute> Routes { get; set; } = [];
    public bool HttpsRedirect { get; set; } = true;
    // Pass the original Host header to the upstream (most apps expect it).
    public bool PreserveHost { get; set; } = true;
    // false = the gateway does not request a certificate for these hosts (e.g. DNS not pointed here yet).
    public bool Tls { get; set; } = true;
}

public sealed class SiteRoute
{
    // ASP.NET route pattern, e.g. "/api/{**rest}". Default: everything.
    public string Path { get; set; } = "/{**catch-all}";
    public string? Upstream { get; set; }
    // Several upstreams = round-robin load balancing.
    public List<string> Upstreams { get; set; } = [];
    public int? TimeoutSeconds { get; set; }
    // Name of the app behind this route when one site hosts several (e.g. daywar.net/gomoku/). Shown in logs, metrics
    // and traces next to the site. Default: the site name.
    public string? Service { get; set; }
}

public sealed record SiteInfo(string Site, string Owner, IReadOnlyList<string> Hosts, bool HttpsRedirect, bool Tls, string File);

public sealed record SiteSnapshot(
    IReadOnlyList<RouteConfig> Routes,
    IReadOnlyList<ClusterConfig> Clusters,
    IReadOnlyDictionary<string, SiteInfo> ByHost,
    IReadOnlyList<SiteInfo> Sites,
    IReadOnlyList<string> Errors,
    string Fingerprint);

public static class SiteLoader
{
    private static readonly JsonSerializerOptions Json = new()
    {
        PropertyNameCaseInsensitive = true,
        ReadCommentHandling = JsonCommentHandling.Skip,
        AllowTrailingCommas = true,
        UnmappedMemberHandling = JsonUnmappedMemberHandling.Disallow,
    };

    // A broken file only removes its own site: every other site keeps working.
    public static SiteSnapshot Load(string dir)
    {
        var routes = new List<RouteConfig>();
        var clusters = new List<ClusterConfig>();
        var byHost = new Dictionary<string, SiteInfo>(StringComparer.OrdinalIgnoreCase);
        var sites = new List<SiteInfo>();
        var errors = new List<string>();
        var names = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var hash = new StringBuilder();

        var files = Directory.Exists(dir)
            ? Directory.GetFiles(dir, "*.json").OrderBy(f => f, StringComparer.Ordinal).ToArray()
            : [];
        foreach (var file in files)
        {
            var name = Path.GetFileName(file);
            try
            {
                var text = File.ReadAllText(file);
                hash.Append(name).Append('\n').Append(text).Append('\n');
                var s = JsonSerializer.Deserialize<SiteFile>(text, Json) ?? throw new FormatException("empty file");
                Build(s, name, names, byHost, out var info, out var siteRoutes, out var siteClusters);
                names.Add(info.Site);
                foreach (var h in info.Hosts) byHost[h] = info;
                sites.Add(info);
                routes.AddRange(siteRoutes);
                clusters.AddRange(siteClusters);
            }
            catch (Exception e) when (e is JsonException or FormatException or IOException or UriFormatException)
            {
                errors.Add($"{name}: {e.Message}");
            }
        }
        var fingerprint = Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(hash.ToString())));
        return new SiteSnapshot(routes, clusters, byHost, sites, errors, fingerprint);
    }

    private static void Build(SiteFile s, string file, HashSet<string> names, Dictionary<string, SiteInfo> byHost,
        out SiteInfo info, out List<RouteConfig> routes, out List<ClusterConfig> clusters)
    {
        var site = s.Site.Trim();
        if (site.Length == 0 || !site.All(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_'))
            throw new FormatException("\"site\" is required and may contain only letters, digits, '-' and '_'");
        if (names.Contains(site)) throw new FormatException($"site \"{site}\" is already defined by another file");

        var hosts = s.Hosts.Select(h => h.Trim().ToLowerInvariant()).Where(h => h.Length > 0).Distinct().ToList();
        if (hosts.Count == 0) throw new FormatException("\"hosts\" needs at least one host name");
        foreach (var h in hosts)
        {
            if (Uri.CheckHostName(h) != UriHostNameType.Dns) throw new FormatException($"\"{h}\" is not a host name");
            if (byHost.TryGetValue(h, out var other))
                throw new FormatException($"host \"{h}\" already belongs to site \"{other.Site}\" ({other.File})");
        }

        var defs = s.Routes.ToList();
        if (s.Upstream is not null) defs.Add(new SiteRoute { Upstream = s.Upstream });
        if (defs.Count == 0) throw new FormatException("set \"upstream\" or at least one entry in \"routes\"");

        var owner = string.IsNullOrWhiteSpace(s.Owner) ? "unknown" : s.Owner.Trim();
        routes = [];
        clusters = [];
        for (var i = 0; i < defs.Count; i++)
        {
            var d = defs[i];
            var ups = d.Upstreams.ToList();
            if (d.Upstream is not null) ups.Insert(0, d.Upstream);
            if (ups.Count == 0) throw new FormatException($"route {i}: \"upstream\" is required");
            var destinations = new Dictionary<string, DestinationConfig>();
            for (var j = 0; j < ups.Count; j++)
            {
                var u = new Uri(ups[j], UriKind.Absolute);
                if (u.Scheme is not ("http" or "https")) throw new FormatException($"route {i}: upstream must be http(s)://host:port");
                destinations[$"d{j}"] = new DestinationConfig { Address = u.ToString() };
            }
            if (string.IsNullOrWhiteSpace(d.Path) || !d.Path.StartsWith('/'))
                throw new FormatException($"route {i}: \"path\" must start with '/'");

            var service = string.IsNullOrWhiteSpace(d.Service) ? site : d.Service.Trim();
            if (!service.All(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_'))
                throw new FormatException($"route {i}: \"service\" may contain only letters, digits, '-' and '_'");
            var metadata = new Dictionary<string, string> { ["site"] = site, ["owner"] = owner, ["service"] = service };
            var id = $"{site}.{i}";
            clusters.Add(new ClusterConfig
            {
                ClusterId = id,
                Destinations = destinations,
                LoadBalancingPolicy = ups.Count > 1 ? "RoundRobin" : null,
                // Idle timeout while talking to the upstream (YARP default: 100 s without any data in either direction).
                HttpRequest = d.TimeoutSeconds is { } t ? new Yarp.ReverseProxy.Forwarder.ForwarderRequestConfig { ActivityTimeout = TimeSpan.FromSeconds(t) } : null,
                Metadata = metadata,
            });
            var transforms = new List<IReadOnlyDictionary<string, string>>
            {
                // Lets an upstream (and its logs) see which gateway site the request came through.
                new Dictionary<string, string> { ["RequestHeader"] = "X-Gateway-Site", ["Set"] = site },
                new Dictionary<string, string> { ["RequestHeader"] = "X-Gateway-Service", ["Set"] = service },
            };
            if (s.PreserveHost)
                transforms.Add(new Dictionary<string, string> { ["RequestHeaderOriginalHost"] = "true" });
            routes.Add(new RouteConfig
            {
                RouteId = id,
                ClusterId = id,
                Match = new RouteMatch { Hosts = hosts, Path = d.Path },
                Metadata = metadata,
                Transforms = transforms,
            });
        }
        info = new SiteInfo(site, owner, hosts, s.HttpsRedirect, s.Tls, file);
    }
}
