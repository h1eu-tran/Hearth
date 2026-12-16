using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Hearth.Agent.Core;

namespace Hearth.Agent.Tests;

public sealed class UpdaterTests : IDisposable
{
    private readonly ECDsa _key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
    private readonly string _dir = Path.Combine(Path.GetTempPath(), $"hearth-{Guid.NewGuid():N}");
    private readonly byte[] _exe = RandomNumberGenerator.GetBytes(300_000);
    private readonly Dictionary<string, byte[]> _files = [];
    private readonly List<string> _installed = [];

    public void Dispose()
    {
        _key.Dispose();
        if (Directory.Exists(_dir)) Directory.Delete(_dir, true);
    }

    private sealed class Files(Dictionary<string, byte[]> files) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage r, CancellationToken ct) => Task.FromResult(
            files.TryGetValue(r.RequestUri!.Segments[^1], out var b) ? new HttpResponseMessage { Content = new ByteArrayContent(b) } : new HttpResponseMessage(HttpStatusCode.NotFound));
    }

    private void Release(string version, ECDsa? signer = null)
    {
        var hash = Convert.ToHexString(SHA256.HashData(_exe)).ToLowerInvariant();
        var json = JsonSerializer.SerializeToUtf8Bytes(new { version, code = 7, agent = new { name = "HearthAgent.exe", size = _exe.Length, sha256 = hash }, apk = new { name = "hearth.apk", size = 1, sha256 = "00" } });
        _files["update.json"] = json;
        _files["update.json.sig"] = Encoding.ASCII.GetBytes(Convert.ToBase64String((signer ?? _key).SignData(json, HashAlgorithmName.SHA256, DSASignatureFormat.Rfc3279DerSequence)) + "\n");
        _files["HearthAgent.exe"] = _exe;
    }

    private Updater Make(string current = "0.2.5") => new(new HttpClient(new Files(_files)), current, _dir,
        exe => { Assert.Equal(_exe, File.ReadAllBytes(exe)); _installed.Add(exe); return Task.CompletedTask; },
        publicKey: Convert.ToBase64String(_key.ExportSubjectPublicKeyInfo()), source: "https://updates.test/");

    [Theory]
    [InlineData("0.2.10", true)]
    [InlineData("0.2.5", false)]
    [InlineData("0.2.4", false)]
    [InlineData("nonsense", false)]
    public async Task Only_a_newer_version_is_offered_and_installed(string version, bool newer)
    {
        Release(version);
        var u = Make();
        Assert.Equal(newer, await u.CheckAsync());
        Assert.Equal(newer ? version : null, u.State.Available);
        Assert.Empty(_installed);
        Assert.Equal(newer, await u.InstallAsync());
        Assert.Equal(newer ? 1 : 0, _installed.Count);
    }

    [Fact]
    public async Task A_release_signed_by_someone_else_is_refused()
    {
        using var other = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        Release("9.0.0", other);
        var u = Make();
        Assert.False(await u.CheckAsync());
        Assert.Equal("failed", u.State.Phase);
        Assert.False(await u.InstallAsync());
        Assert.Empty(_installed);
    }

    [Fact]
    public async Task A_changed_list_or_exe_is_refused()
    {
        Release("0.3.0");
        _files["HearthAgent.exe"] = [.. _exe[..^1], (byte)(_exe[^1] ^ 1)];
        Assert.False(await Make().InstallAsync());
        _files["HearthAgent.exe"] = [.. _exe, 0];
        Assert.False(await Make().InstallAsync());
        _files["HearthAgent.exe"] = _exe[..^1];
        Assert.False(await Make().InstallAsync());
        Release("0.3.0");
        _files["update.json"] = [.. _files["update.json"], (byte)' '];
        Assert.False(await Make().InstallAsync());
        Assert.Empty(_installed);
    }

    [Fact]
    public async Task No_release_yet_is_only_a_failed_check()
    {
        var u = Make();
        Assert.False(await u.CheckAsync());
        Assert.Equal("failed", u.State.Phase);
        Assert.NotNull(u.State.Error);
    }

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public void The_old_exe_comes_back_when_the_new_one_does_not_start(bool comesUp)
    {
        Directory.CreateDirectory(_dir);
        var target = Path.Combine(_dir, "app.exe"); var fresh = Path.Combine(_dir, "new.exe");
        File.WriteAllText(target, "old"); File.WriteAllText(fresh, "new");
        var ran = "";
        Assert.Equal(comesUp, ExeSwap.Run(target, fresh, exe => { ran = File.ReadAllText(exe); return comesUp; }, _ => { }));
        Assert.Equal("new", ran);
        Assert.Equal(comesUp ? "new" : "old", File.ReadAllText(target));
    }

    [Fact]
    public async Task Only_a_paired_tablet_can_start_an_update()
    {
        Release("0.3.0");
        var pairing = new Pairing(new AgentSettings(), () => { });
        pairing.Open();
        await using var server = new AgentServer(new AgentSettings(), pairing, new FakeOsBridge(), cert: null) { Updates = Make() };
        await server.StartAsync(portOverride: 0, localhostOnly: true);
        using var c = new HttpClient { BaseAddress = new Uri($"http://127.0.0.1:{server.Port}") };
        Assert.Equal(HttpStatusCode.Unauthorized, (await c.PostAsync("/v1/update", null)).StatusCode);
        Assert.Empty(_installed);
        c.DefaultRequestHeaders.Authorization = new("Bearer", pairing.TryPair(pairing.Code!, "t").token);
        Assert.Contains("\"available\":\"0.3.0\"", await (await c.PostAsync("/v1/update/check", null)).Content.ReadAsStringAsync());
        Assert.Equal(HttpStatusCode.Accepted, (await c.PostAsync("/v1/update", null)).StatusCode);
        for (var i = 0; i < 100 && _installed.Count == 0; i++) await Task.Delay(50);
        Assert.Single(_installed);
    }

    [Fact]
    public void The_built_in_key_can_be_read()
    {
        using var k = ECDsa.Create();
        k.ImportSubjectPublicKeyInfo(Convert.FromBase64String(Updater.PublicKey), out _);
        Assert.Equal(256, k.KeySize);
    }
}
