using System.Diagnostics;
using System.Diagnostics.Metrics;
using System.Net.Security;
using System.Security.Authentication;
using Gateway;
using Microsoft.AspNetCore.Server.Kestrel.Https;
using OpenTelemetry.Metrics;
using OpenTelemetry.Resources;
using OpenTelemetry.Trace;
using Yarp.ReverseProxy.Configuration;
using Yarp.ReverseProxy.Model;

// Shared edge gateway (YARP): one JSON file per site, routing by Host header, automatic certificates through the
// certbot sidecar, and a per-site identity on every log line, metric and trace.
string Env(string name, string fallback) => Environment.GetEnvironmentVariable(name) is { Length: > 0 } v ? v : fallback;

var sitesDir = Env("GATEWAY_SITES_DIR", "/config/sites");
var certsDir = Env("GATEWAY_CERTS_DIR", "/certs");
var acmeDir = Env("GATEWAY_ACME_WEBROOT", "/acme");
var stateDir = Env("GATEWAY_STATE_DIR", "/state");
var httpPort = int.Parse(Env("GATEWAY_HTTP_PORT", "8080"));
var httpsPort = int.Parse(Env("GATEWAY_HTTPS_PORT", "8443"));
var adminPort = int.Parse(Env("GATEWAY_ADMIN_PORT", "9100"));
var otlpEndpoint = Environment.GetEnvironmentVariable("OTEL_EXPORTER_OTLP_ENDPOINT");

var builder = WebApplication.CreateBuilder(args);
builder.Logging.ClearProviders();
builder.Logging.AddJsonConsole(o => { o.UseUtcTimestamp = true; o.TimestampFormat = "yyyy-MM-ddTHH:mm:ss.fffZ"; });
builder.Logging.AddFilter("Microsoft.AspNetCore", LogLevel.Warning);
builder.Logging.AddFilter("Yarp", LogLevel.Warning);

var current = SiteLoader.Load(sitesDir);
var proxyConfig = new InMemoryConfigProvider(current.Routes, current.Clusters);
builder.Services.AddSingleton<IProxyConfigProvider>(proxyConfig);
builder.Services.AddReverseProxy();
builder.Services.AddSingleton(sp => new CertificateStore(certsDir, sp.GetRequiredService<ILogger<CertificateStore>>()));

// Observability hooks. Metrics and traces are always produced in-process; they are exported only when
// OTEL_EXPORTER_OTLP_ENDPOINT points at a collector, so adding one later needs no code change.
var meter = new Meter("Gateway");
var requests = meter.CreateCounter<long>("gateway.requests", description: "Requests handled, by site and status class");
var duration = meter.CreateHistogram<double>("gateway.request.duration", "s", "Request duration, by site");
var otel = builder.Services.AddOpenTelemetry()
    .ConfigureResource(r => r.AddService(Env("OTEL_SERVICE_NAME", "edge-gateway")));
otel.WithMetrics(m =>
{
    m.AddMeter("Gateway", "Yarp.ReverseProxy", "Microsoft.AspNetCore.Hosting", "Microsoft.AspNetCore.Server.Kestrel");
    if (!string.IsNullOrEmpty(otlpEndpoint)) m.AddOtlpExporter();
});
otel.WithTracing(t =>
{
    t.AddAspNetCoreInstrumentation().AddHttpClientInstrumentation().AddSource("Yarp.ReverseProxy");
    if (!string.IsNullOrEmpty(otlpEndpoint)) t.AddOtlpExporter();
});

builder.WebHost.ConfigureKestrel(k =>
{
    k.AddServerHeader = false;
    k.ListenAnyIP(httpPort);
    k.ListenAnyIP(adminPort);
    k.ListenAnyIP(httpsPort, listen =>
    {
        var certs = listen.ApplicationServices.GetRequiredService<CertificateStore>();
        listen.UseHttps(new TlsHandshakeCallbackOptions
        {
            OnConnection = ctx => ValueTask.FromResult(new SslServerAuthenticationOptions
            {
                ServerCertificateContext = certs.Select(ctx.ClientHelloInfo.ServerName),
                EnabledSslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13,
                ApplicationProtocols = [SslApplicationProtocol.Http2, SslApplicationProtocol.Http11],
            }),
        });
    });
});

var app = builder.Build();
var log = app.Services.GetRequiredService<ILoggerFactory>().CreateLogger("Gateway");
var access = app.Services.GetRequiredService<ILoggerFactory>().CreateLogger("Gateway.Access");

void Publish(SiteSnapshot snap)
{
    foreach (var e in snap.Errors) log.LogError("site file rejected: {Error}", e);
    log.LogInformation("sites loaded: {Sites}", string.Join(", ", snap.Sites.Select(s => $"{s.Site}[{string.Join(' ', s.Hosts)}]")));
    try
    {
        // The certbot sidecar reads this list and requests a certificate for every host on it.
        Directory.CreateDirectory(stateDir);
        var hosts = snap.Sites.Where(s => s.Tls).SelectMany(s => s.Hosts).Distinct().Order();
        var tmp = Path.Combine(stateDir, "domains.txt.tmp");
        File.WriteAllLines(tmp, hosts);
        File.Move(tmp, Path.Combine(stateDir, "domains.txt"), overwrite: true);
    }
    catch (Exception e) when (e is IOException or UnauthorizedAccessException)
    {
        log.LogError(e, "cannot write the certificate host list");
    }
}
Publish(current);

// Poll the sites directory: adding, editing or removing a file takes effect within a few seconds, no restart.
// (Polling instead of a file watcher: change notifications are unreliable on bind mounts.)
_ = Task.Run(async () =>
{
    using var timer = new PeriodicTimer(TimeSpan.FromSeconds(5));
    while (await timer.WaitForNextTickAsync(app.Lifetime.ApplicationStopping))
    {
        try
        {
            var next = SiteLoader.Load(sitesDir);
            if (next.Fingerprint == current.Fingerprint) continue;
            proxyConfig.Update(next.Routes, next.Clusters);
            current = next;
            Publish(next);
        }
        catch (Exception e)
        {
            log.LogError(e, "reloading sites failed; keeping the previous configuration");
        }
    }
});

// ---- Admin port (never published outside the host) ------------------------------------------------------------
app.MapWhen(c => c.Connection.LocalPort == adminPort, admin => admin.Run(async c =>
{
    if (c.Request.Path == "/healthz") { await c.Response.WriteAsync("ok\n"); return; }
    if (c.Request.Path == "/sites")
    {
        var certs = c.RequestServices.GetRequiredService<CertificateStore>();
        var snap = current;
        await c.Response.WriteAsJsonAsync(new
        {
            sites = snap.Sites.Select(s => new
            {
                s.Site, s.Owner, s.File, s.HttpsRedirect, s.Tls,
                hosts = s.Hosts.Select(h => new { host = h, certificateExpires = certs.ExpiryOf(h) }),
            }),
            errors = snap.Errors,
        });
        return;
    }
    c.Response.StatusCode = 404;
}));

// ---- Request identity, access log, metrics --------------------------------------------------------------------
app.Use(async (c, next) =>
{
    var started = Stopwatch.GetTimestamp();
    var traceId = Activity.Current?.TraceId.ToString() ?? c.TraceIdentifier;
    c.Request.Headers["X-Request-Id"] = traceId; // set, never trusted from the client
    c.Response.Headers["X-Request-Id"] = traceId;
    current.ByHost.TryGetValue(c.Request.Host.Host, out var site);
    Activity.Current?.SetTag("gateway.site", site?.Site ?? "-");
    Activity.Current?.SetTag("gateway.owner", site?.Owner ?? "-");
    try
    {
        await next();
    }
    finally
    {
        var seconds = Stopwatch.GetElapsedTime(started).TotalSeconds;
        var name = site?.Site ?? "-";
        var proxy = c.Features.Get<IReverseProxyFeature>();
        var status = c.Response.StatusCode;
        // The app that actually served the request; "-" when the gateway answered itself (redirect, 404, challenge).
        var service = proxy?.Route.Config.Metadata is { } md && md.TryGetValue("service", out var svc) ? svc : "-";
        Activity.Current?.SetTag("gateway.service", service);
        var tags = new TagList { { "site", name }, { "service", service }, { "status_class", $"{status / 100}xx" } };
        requests.Add(1, tags);
        duration.Record(seconds, new TagList { { "site", name }, { "service", service } });
        // User agent, for telling crawlers from people in traffic reports: client-controlled, so capped and stripped of
        // quotes and control characters. Kept last so the fields before it stay parseable.
        var agent = c.Request.Headers.UserAgent.ToString();
        if (agent.Length > 200) agent = agent[..200];
        agent = string.Concat(agent.Where(ch => !char.IsControl(ch) && ch != '"'));
        // Path only: query strings can carry tokens.
        access.LogInformation(
            "{Site}/{Service} {Method} {Host}{Path} -> {Status} in {DurationMs}ms upstream={Upstream} route={Route} owner={Owner} client={Client} proto={Protocol} trace={TraceId} ua=\"{UserAgent}\"",
            name, service, c.Request.Method, c.Request.Host.Host, c.Request.Path.Value, status, Math.Round(seconds * 1000, 1),
            proxy?.ProxiedDestination?.Model.Config.Address ?? "-", proxy?.Route.Config.RouteId ?? "-", site?.Owner ?? "-",
            c.Connection.RemoteIpAddress?.ToString() ?? "-", c.Request.Protocol, traceId, agent.Length == 0 ? "-" : agent);
    }
});

// ---- Plain HTTP: ACME challenges, then redirect to HTTPS ------------------------------------------------------
// Served by hand, not with the static-file middleware: that middleware steps aside whenever routing has already
// matched an endpoint, and a site's catch-all proxy route always matches.
const string acmePrefix = "/.well-known/acme-challenge/";
app.Use(async (c, next) =>
{
    var path = c.Request.Path.Value ?? "";
    if (!path.StartsWith(acmePrefix, StringComparison.Ordinal)) { await next(); return; }
    var token = path[acmePrefix.Length..];
    var file = Path.Combine(acmeDir, ".well-known", "acme-challenge", token);
    // Tokens are base64url: anything else (dots, slashes) is rejected, so the path cannot escape the directory.
    if (token.Length is 0 or > 200 || !token.All(ch => char.IsAsciiLetterOrDigit(ch) || ch is '-' or '_') || !File.Exists(file))
    {
        c.Response.StatusCode = 404;
        return;
    }
    c.Response.ContentType = "text/plain";
    await c.Response.SendFileAsync(file);
});
app.Use(async (c, next) =>
{
    if (!current.ByHost.TryGetValue(c.Request.Host.Host, out var site))
    {
        c.Response.StatusCode = 404;
        await c.Response.WriteAsync("unknown host\n");
        return;
    }
    if (!c.Request.IsHttps && site.HttpsRedirect)
    {
        c.Response.StatusCode = 308;
        c.Response.Headers.Location = $"https://{c.Request.Host.Host}{c.Request.PathBase}{c.Request.Path}{c.Request.QueryString}";
        return;
    }
    await next();
});

app.MapReverseProxy();
app.Run();
