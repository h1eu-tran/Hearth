using System.Security.Cryptography;
using System.Text;

namespace Hearth.Agent.Core;

/**
 * Six-digit pairing codes and bearer tokens. Codes only work between [Open] and [Close], for 10 minutes at most, so nobody
 * on the network can keep guessing while no one at the PC is pairing. A code pairs one tablet.
 * After 5 wrong codes from one address, that address waits a minute, so one guesser can't keep the owner's tablet out.
 * After 20 wrong codes from anywhere, everyone waits a minute and the code changes: with 6 digits, a whole window
 * allows at most 200 guesses in a million.
 */
public sealed class Pairing(AgentSettings settings, Action save, TimeProvider? clock = null, Action<string>? log = null)
{
    private readonly TimeProvider _clock = clock ?? TimeProvider.System;
    private readonly Lock _lock = new();
    private string _code = NewCode();
    private DateTimeOffset _openUntil;
    /** Per address: wrong codes in a row, and until when it waits. */
    private readonly Dictionary<string, (int Failures, DateTimeOffset LockedUntil)> _from = [];
    private int _failures;
    private DateTimeOffset _lockedUntil;
    public const int PerAddress = 5;
    public const int InAll = 20;

    public event Action? Changed;
    /** A new tablet just got access to this PC. */
    public event Action<PairedDevice>? Paired;
    /** Too many wrong codes: someone may be guessing. Carries the address of the last one. */
    public event Action<string>? Guessing;

    /** The code that works right now, or null when pairing is not open. */
    public string? Code
    {
        get { lock (_lock) return _clock.GetUtcNow() < _openUntil ? _code : null; }
    }

    /** Takes a new code for the next 10 minutes. Only someone at the PC may cause this. */
    public void Open()
    {
        lock (_lock) { _code = NewCode(); _openUntil = _clock.GetUtcNow().AddMinutes(10); _from.Clear(); _failures = 0; }
        Changed?.Invoke();
    }

    public void Close()
    {
        lock (_lock) _openUntil = default;
        Changed?.Invoke();
    }

    private static string NewCode() => RandomNumberGenerator.GetInt32(0, 1_000_000).ToString("D6");

    public enum Result { Ok, WrongCode, Locked, Closed }

    /** [from] is the address the request came from, for the log and for waiting per address. */
    public (Result result, string? token) TryPair(string code, string deviceName, string? from = null)
    {
        var who = from ?? "an unknown address";
        string token;
        PairedDevice device;
        lock (_lock)
        {
            var now = _clock.GetUtcNow();
            if (now >= _openUntil) return (Result.Closed, null);
            var mine = _from.GetValueOrDefault(who);
            if (now < _lockedUntil || now < mine.LockedUntil) return (Result.Locked, null);
            if (!CryptographicOperations.FixedTimeEquals(Encoding.ASCII.GetBytes(code ?? ""), Encoding.ASCII.GetBytes(_code)))
            {
                if (++mine.Failures >= PerAddress)
                {
                    mine = (0, now.AddMinutes(1));
                    log?.Invoke($"Pairing paused for 1 minute for {who} after {PerAddress} wrong codes");
                }
                _from[who] = mine;
                if (++_failures < InAll) return (Result.WrongCode, null);
                // Guesses made so far are no use against a new code.
                (_failures, _lockedUntil, _code) = (0, now.AddMinutes(1), NewCode());
                log?.Invoke($"Pairing paused for 1 minute for everyone after {InAll} wrong codes, the last one from {who}. The code was changed");
                token = "";
                device = null!;
            }
            else
            {
                _from.Remove(who);
                _failures = 0;
                token = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
                device = new PairedDevice(CleanName(deviceName), Hash(token), now);
                settings.Devices.Add(device);
                save();
                _code = NewCode();
            }
        }
        if (device == null)
        {
            Guessing?.Invoke(who);
            Changed?.Invoke();
            return (Result.WrongCode, null);
        }
        log?.Invoke($"Paired a new tablet: {device.Name}, from {who}");
        Paired?.Invoke(device);
        Changed?.Invoke();
        return (Result.Ok, token);
    }

    /** The other side picks its name, and it is shown in the tray and written to the log: one short line, nothing else. */
    private static string CleanName(string? name)
    {
        // Format characters too: U+202E turns the text around and U+200B can't be seen, so a name could pass for another.
        var clean = new string([.. (name ?? "").Where(c => !char.IsControl(c) && char.GetUnicodeCategory(c) is not (System.Globalization.UnicodeCategory.Format or System.Globalization.UnicodeCategory.Surrogate or System.Globalization.UnicodeCategory.PrivateUse or System.Globalization.UnicodeCategory.LineSeparator or System.Globalization.UnicodeCategory.ParagraphSeparator))]).Trim();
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
