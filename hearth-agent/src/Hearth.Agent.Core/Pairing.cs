using System.Security.Cryptography;
using System.Text;

namespace Hearth.Agent.Core;

/**
 * Six-digit pairing codes and bearer tokens. A code lives for 10 minutes or one successful pairing, whichever comes
 * first. After 5 wrong codes in a row, pairing pauses for a minute so the code can't be guessed.
 */
public sealed class Pairing(AgentSettings settings, Action save, TimeProvider? clock = null)
{
    private readonly TimeProvider _clock = clock ?? TimeProvider.System;
    private readonly Lock _lock = new();
    private string _code = NewCode();
    private DateTimeOffset _codeAt;
    private int _failures;
    private DateTimeOffset _lockedUntil;

    public event Action? Changed;

    public string Code
    {
        get { lock (_lock) { Rotate(false); return _code; } }
    }

    public void NewCodeNow() { lock (_lock) Rotate(true); Changed?.Invoke(); }

    private void Rotate(bool force)
    {
        var now = _clock.GetUtcNow();
        if (force || _codeAt == default || now - _codeAt > TimeSpan.FromMinutes(10)) { _code = NewCode(); _codeAt = now; }
    }

    private static string NewCode() => RandomNumberGenerator.GetInt32(0, 1_000_000).ToString("D6");

    public enum Result { Ok, WrongCode, Locked }

    public (Result result, string? token) TryPair(string code, string deviceName)
    {
        string token;
        lock (_lock)
        {
            var now = _clock.GetUtcNow();
            if (now < _lockedUntil) return (Result.Locked, null);
            Rotate(false);
            if (!CryptographicOperations.FixedTimeEquals(Encoding.ASCII.GetBytes(code ?? ""), Encoding.ASCII.GetBytes(_code)))
            {
                if (++_failures >= 5) { _lockedUntil = now.AddMinutes(1); _failures = 0; }
                return (Result.WrongCode, null);
            }
            _failures = 0;
            token = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
            var trimmed = string.IsNullOrWhiteSpace(deviceName) ? "Tablet" : deviceName.Trim();
            settings.Devices.Add(new PairedDevice(trimmed[..Math.Min(trimmed.Length, 60)], Hash(token), now));
            save();
            Rotate(true);
        }
        Changed?.Invoke();
        return (Result.Ok, token);
    }

    public bool IsValid(string? token)
    {
        if (string.IsNullOrEmpty(token)) return false;
        var h = Hash(token);
        lock (_lock) return settings.Devices.Any(d => CryptographicOperations.FixedTimeEquals(Encoding.ASCII.GetBytes(d.TokenSha256), Encoding.ASCII.GetBytes(h)));
    }

    public void Forget(string tokenSha256)
    {
        lock (_lock) settings.Devices.RemoveAll(d => d.TokenSha256 == tokenSha256);
        save();
        Changed?.Invoke();
    }

    public static string Hash(string token) => Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(token)));
}
