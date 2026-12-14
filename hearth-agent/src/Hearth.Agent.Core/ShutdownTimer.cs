namespace Hearth.Agent.Core;

/**
 * "Turn the PC off in two hours." Kept here and not on the tablet, so it still happens when the tablet is asleep or away.
 * Windows is told a minute ahead, which shows its own warning on the screen. Quitting the agent forgets the timer.
 */
public sealed class ShutdownTimer(AgentSettings settings, IOsBridge os, Action<string>? log = null, Func<DateTimeOffset>? clock = null) : IDisposable
{
    public const int MinSec = 60, MaxSec = 24 * 3600, WarnSec = 60;
    /** A PC that slept through its time must not turn off in the face of whoever woke it. */
    private static readonly TimeSpan Missed = TimeSpan.FromSeconds(30);

    private readonly Func<DateTimeOffset> _now = clock ?? (() => DateTimeOffset.UtcNow);
    private readonly Lock _lock = new();
    private DateTimeOffset? _at;
    private bool _warned;
    private Timer? _tick;

    /** Set, cancelled, or over. */
    public event Action? Changed;
    /** The PC is turning off now. */
    public event Action? Due;

    public DateTimeOffset? At { get { lock (_lock) return _at; } }
    public int? RemainingSec { get { lock (_lock) return _at is { } at ? Math.Max(0, (int)Math.Ceiling((at - _now()).TotalSeconds)) : null; } }

    public void Set(int inSec)
    {
        lock (_lock)
        {
            if (_warned) os.CancelShutdown();
            _at = _now().AddSeconds(Math.Clamp(inSec, MinSec, MaxSec));
            _warned = false;
            _tick ??= new Timer(_ => { try { Tick(); } catch (Exception e) { log?.Invoke($"Shutdown timer: {e.Message}"); } }, null, 1000, 1000);
        }
        log?.Invoke($"Shutdown timer: in {inSec}s");
        Changed?.Invoke();
    }

    /** True when there was something to cancel. */
    public bool Cancel()
    {
        lock (_lock)
        {
            if (_at == null) return false;
            if (_warned) os.CancelShutdown();
            Clear();
        }
        log?.Invoke("Shutdown timer: cancelled");
        Changed?.Invoke();
        return true;
    }

    /** One look at the clock. Public for tests. */
    public void Tick()
    {
        var due = false;
        lock (_lock)
        {
            if (_at is not { } at) return;
            var left = at - _now();
            if (!_warned && left < TimeSpan.FromSeconds(WarnSec) - Missed)
            {
                log?.Invoke("Shutdown timer: the PC was asleep at that time, so it is dropped");
                Clear();
            }
            else if (!settings.AllowPower)
            {
                if (_warned) os.CancelShutdown();
                log?.Invoke("Shutdown timer: dropped, power control is off in the tray menu");
                Clear();
            }
            else if (!_warned && left <= TimeSpan.FromSeconds(WarnSec))
            {
                _warned = true;
                os.Power("shutdown", Math.Max(1, (int)left.TotalSeconds));
                return;
            }
            else if (_warned && left <= TimeSpan.Zero) { Clear(); due = true; }
            else return;
        }
        if (due) Due?.Invoke();
        Changed?.Invoke();
    }

    private void Clear() { _at = null; _warned = false; _tick?.Dispose(); _tick = null; }

    public void Dispose() { lock (_lock) { if (_warned) os.CancelShutdown(); Clear(); } }
}
