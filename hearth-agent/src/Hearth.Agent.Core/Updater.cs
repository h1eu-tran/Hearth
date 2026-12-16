using System.Security.Cryptography;
using System.Text.Json;

namespace Hearth.Agent.Core;

/** What a release holds. The build signs it, so a file that came from anywhere else is refused. */
public sealed record UpdateManifest(string Version, int Code, UpdateFile Agent, UpdateFile Apk, string? Notes = null);
public sealed record UpdateFile(string Name, long Size, string Sha256);

/** [Phase]: idle, checking, downloading, installing or failed. [Available] is set only when it is newer than [Version]. */
public sealed record UpdateDto(string Version, string? Available, string Phase, string? Error, bool CanInstall);

/**
 * Looks for a newer agent among the project's GitHub releases and downloads it. Nothing is installed until someone asks,
 * at the PC or on a paired tablet. [install] gets the checked exe and has to replace the running one.
 */
public sealed class Updater(HttpClient http, string current, string workDir, Func<string, Task>? install, Action<string>? log = null, string? publicKey = null, string? source = null)
{
    public const string Source = "https://github.com/h1eu-tran/Hearth/releases/latest/download/";
    /** The other half is only in the repo's Actions secrets. The tablet app has the same key in Updates.kt. */
    public const string PublicKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEvXJx3Cfky7MGrqrAyfJcE+6cE8zXix22XtvGOpMA6PSBbI7FW8mJ8K1G+JCl9DHFe0SoBAoYs2rMkwQplOcHwQ==";
    private const int MaxManifest = 64 * 1024;
    private const long MaxExe = 500_000_000;

    private readonly string _source = source ?? Source;
    private readonly SemaphoreSlim _one = new(1, 1);
    private volatile UpdateManifest? _found;
    private volatile string _phase = "idle";
    private volatile string? _error;

    public event Action? Changed;
    public UpdateDto State => new(current, _found?.Version, _phase, _error, install != null);

    private void Set(string phase, string? error = null) { _phase = phase; _error = error; Changed?.Invoke(); }

    /** Takes the manifest only with a right signature. Throws otherwise. */
    public static UpdateManifest Verify(byte[] json, byte[] signature, string publicKey)
    {
        using var key = ECDsa.Create();
        key.ImportSubjectPublicKeyInfo(Convert.FromBase64String(publicKey), out _);
        if (!key.VerifyData(json, signature, HashAlgorithmName.SHA256, DSASignatureFormat.Rfc3279DerSequence))
            throw new InvalidDataException("Chữ ký của bản cập nhật không đúng");
        return JsonSerializer.Deserialize<UpdateManifest>(json, Wire.Json) ?? throw new InvalidDataException("Bản cập nhật trống");
    }

    public static bool IsNewer(string candidate, string than) =>
        Version.TryParse(candidate, out var a) && Version.TryParse(than, out var b) && a > b;

    /** True when there is a newer version. A failure is kept in [State] and never thrown. */
    public async Task<bool> CheckAsync()
    {
        if (!await _one.WaitAsync(0)) return _found != null;
        try
        {
            Set("checking");
            await FindAsync();
            Set("idle");
        }
        catch (Exception e) { Fail("Update check failed", e, "Không kiểm tra được bản mới"); }
        finally { _one.Release(); }
        return _found != null;
    }

    private async Task FindAsync()
    {
        using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(30));
        var json = await SmallAsync("update.json", limit.Token);
        var sig = Convert.FromBase64String(System.Text.Encoding.ASCII.GetString(await SmallAsync("update.json.sig", limit.Token)).Trim());
        var m = Verify(json, sig, publicKey ?? PublicKey);
        _found = IsNewer(m.Version, current) ? m : null;
    }

    private async Task<byte[]> SmallAsync(string name, CancellationToken ct)
    {
        using var res = await http.GetAsync(_source + name, HttpCompletionOption.ResponseHeadersRead, ct);
        res.EnsureSuccessStatusCode();
        await using var s = await res.Content.ReadAsStreamAsync(ct);
        var buffer = new byte[MaxManifest + 1];
        var n = await s.ReadAtLeastAsync(buffer, buffer.Length, throwOnEndOfStream: false, ct);
        return n <= MaxManifest ? buffer[..n] : throw new InvalidDataException("Bản cập nhật không hợp lệ");
    }

    /** Looks again, downloads, checks and hands the exe over. False when there was nothing to do or it failed. */
    public async Task<bool> InstallAsync()
    {
        if (install == null || !await _one.WaitAsync(0)) return false;
        try
        {
            Set("checking");
            await FindAsync();
            if (_found is not { } m) { Set("idle"); return false; }
            Set("downloading");
            var exe = await DownloadAsync(m);
            Set("installing");
            log?.Invoke($"Updating from {current} to {m.Version}");
            await install(exe);
            return true;
        }
        catch (Exception e) { Fail("Update failed", e, "Không cập nhật được"); return false; }
        finally { _one.Release(); }
    }

    private void Fail(string what, Exception e, string shown)
    {
        log?.Invoke($"{what}: {e.Message}");
        Set("failed", e is InvalidDataException ? e.Message : shown);
    }

    private async Task<string> DownloadAsync(UpdateManifest m)
    {
        if (m.Agent.Size is <= 0 or > MaxExe) throw new InvalidDataException("Bản cập nhật không hợp lệ");
        Directory.CreateDirectory(workDir);
        // Both names are made here: nothing from the network decides where a file goes.
        var exe = Path.Combine(workDir, "HearthAgent-new.exe");
        var part = exe + ".part";
        using var limit = new CancellationTokenSource(TimeSpan.FromMinutes(20));
        using (var res = await http.GetAsync($"{_source}HearthAgent.exe", HttpCompletionOption.ResponseHeadersRead, limit.Token))
        {
            res.EnsureSuccessStatusCode();
            await using var from = await res.Content.ReadAsStreamAsync(limit.Token);
            await using var to = File.Create(part);
            using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
            var buffer = new byte[128 * 1024];
            long total = 0;
            for (int n; (n = await from.ReadAsync(buffer, limit.Token)) > 0;)
            {
                total += n;
                if (total > m.Agent.Size) break;
                hash.AppendData(buffer, 0, n);
                await to.WriteAsync(buffer.AsMemory(0, n), limit.Token);
            }
            if (total != m.Agent.Size || !Convert.ToHexString(hash.GetHashAndReset()).Equals(m.Agent.Sha256, StringComparison.OrdinalIgnoreCase))
                throw new InvalidDataException("File tải về không khớp, hãy thử lại");
        }
        File.Move(part, exe, true);
        return exe;
    }
}

/**
 * Puts a new exe in place of the installed one and takes it back when the new one doesn't come up. Runs inside the downloaded exe:
 * a one-file .NET program can't be swapped from within, because it keeps reading from its own file.
 */
public static class ExeSwap
{
    /** True when the new version runs. [start] starts the exe and answers whether it came up. */
    public static bool Run(string target, string newExe, Func<string, bool> start, Action<string> log)
    {
        var old = target + ".old";
        Retry(() => File.Move(target, old, true));
        try
        {
            File.Copy(newExe, target, true);
            if (start(target)) { log("The new version is running"); return true; }
            log("The new version didn't start, going back to the old one");
        }
        catch (Exception e) { log($"The new version couldn't be put in place: {e.Message}"); }
        Retry(() => File.Move(old, target, true));
        return false;
    }

    /** Windows can hold on to an exe for a moment after its program has ended. */
    public static void Retry(Action a)
    {
        for (var i = 0; ; i++)
        {
            try { a(); return; }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException && i < 20) { Thread.Sleep(250); }
        }
    }
}
