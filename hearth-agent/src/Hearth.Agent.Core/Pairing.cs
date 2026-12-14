using System.Security.Cryptography;
using System.Text;

namespace Hearth.Agent.Core;

/**
 * Six-digit pairing codes and bearer tokens. Codes only work between [Open] and [Close], for 10 minutes at most, so nobody
 * on the network can keep guessing while no one at the PC is pairing. A code pairs one tablet. After 5 wrong codes in a row,
 * pairing pauses for a minute.
 */
public sealed class Pairing(AgentSettings settings, Action save, TimeProvider? clock = null, Action<string>? log = null)
{
    private readonly TimeProvider _clock = clock ?? TimeProvider.System;
    private readonly Lock _lock = new();
    private string _code = NewCode();
    private DateTimeOffset _openUntil;
    private int _failures;
    private DateTimeOffset _lockedUntil;

    public event Action? Changed;
    /** A new tablet just got access to this PC. */
    public event Action<PairedDevice>? Paired;

    /** The code that works right now, or null when pairing is not open. */
    public string? Code
    {
        get { lock (_lock) return _clock.GetUtcNow() < _openUntil ? _code : null; }
    }

    /** Takes a new code for the next 10 minutes. Only someone at the PC may cause this. */
    public void Open()
    {
        lock (_lock) { _code = NewCode(); _openUntil = _clock.GetUtcNow().AddMinutes(10); }
        Changed?.Invoke();
    }

    public void Close()
    {
        lock (_lock) _openUntil = default;
        Changed?.Invoke();
    }

    private static string NewCode() => RandomNumberGenerator.GetInt32(0, 1_000_000).ToString("D6");

    public enum Result { Ok, WrongCode, Locked, Closed }

    /** [from] is the address the request came from, for the log. */
    public (Result result, string? token) TryPair(string code, string deviceName, string? from = null)
    {
        string token;
        PairedDevice device;
        lock (_lock)
        {
            var now = _clock.GetUtcNow();
            if (now >= _openUntil) return (Result.Closed, null);
            if (now < _lockedUntil) return (Result.Locked, null);
            if (!CryptographicOperations.FixedTimeEquals(Encoding.ASCII.GetBytes(code ?? ""), Encoding.ASCII.GetBytes(_code)))
            {
                if (++_failures >= 5)
                {
                    _lockedUntil = now.AddMinutes(1);
                    _failures = 0;
                    log?.Invoke($"Pairing paused for 1 minute after 5 wrong codes, the last one from {from ?? "an unknown address"}");
                }
                return (Result.WrongCode, null);
            }
            _failures = 0;
            token = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
            device = new PairedDevice(CleanName(deviceName), Hash(token), now);
            settings.Devices.Add(device);
            save();
            _code = NewCode();
        }
        log?.Invoke($"Paired a new tablet: {device.Name}, from {from ?? "an unknown address"}");
        Paired?.Invoke(device);
        Changed?.Invoke();
        return (Result.Ok, token);
    }

    /** The other side picks its name, and it is shown in the tray and written to the log: one short line, nothing else. */
    private static string CleanName(string? name)
    {
        var clean = new string([.. (name ?? "").Where(c => !char.IsControl(c))]).Trim();
        return clean.Length == 0 ? "Tablet" : clean[..Math.Min(clean.Length, 60)];
    }

    public bool IsValid(string? token) => !string.IsNullOrEmpty(token) && IsPaired(Hash(token));

    public bool IsPaired(string tokenSha256)
    {
        lock (_lock) return settings.Devices.Any(d => CryptographicOperations.FixedTimeEquals(Encoding.ASCII.GetBytes(d.TokenSha256), Encoding.ASCII.GetBytes(tokenSha256)));
    }

    public void Forget(string tokenSha256)
    {
        lock (_lock) settings.Devices.RemoveAll(d => d.TokenSha256 == tokenSha256);
        // Before saving: a full disk must not keep the tablet connected.
        Changed?.Invoke();
        save();
    }

    public static string Hash(string token) => Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(token)));
}
