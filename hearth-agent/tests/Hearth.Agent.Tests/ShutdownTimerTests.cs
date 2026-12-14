using Hearth.Agent.Core;

namespace Hearth.Agent.Tests;

public sealed class ShutdownTimerTests : IDisposable
{
    private readonly AgentSettings _settings = new();
    private readonly FakeOsBridge _os = new();
    private DateTimeOffset _now = new(2026, 12, 14, 22, 0, 0, TimeSpan.Zero);
    private readonly ShutdownTimer _timer;
    private int _due;

    public ShutdownTimerTests()
    {
        _timer = new ShutdownTimer(_settings, _os, clock: () => _now);
        _timer.Due += () => _due++;
    }

    public void Dispose() => _timer.Dispose();

    private void After(int sec) { _now = _now.AddSeconds(sec); _timer.Tick(); }

    [Fact]
    public void Windows_warns_a_minute_ahead_and_then_turns_off()
    {
        _timer.Set(3600);
        After(3500);
        Assert.Empty(_os.Calls);
        After(40);
        Assert.Equal(["power shutdown 60"], _os.Calls);
        After(1);
        Assert.Single(_os.Calls);
        Assert.Equal(0, _due);
        After(59);
        Assert.Equal(1, _due);
        Assert.Null(_timer.At);
    }

    [Fact]
    public void Cancelling_in_the_last_minute_stops_windows_too()
    {
        _timer.Set(60);
        After(1);
        Assert.Equal(["power shutdown 59"], _os.Calls);
        Assert.True(_timer.Cancel());
        Assert.Equal("cancel shutdown", _os.Calls[^1]);
        After(120);
        Assert.Equal(2, _os.Calls.Count);
        Assert.False(_timer.Cancel());
    }

    [Fact]
    public void Quitting_in_the_last_minute_stops_windows_too()
    {
        _timer.Set(60);
        After(1);
        _timer.Dispose();
        Assert.Equal("cancel shutdown", _os.Calls[^1]);
    }

    [Fact]
    public void A_pc_that_slept_through_it_stays_on()
    {
        _timer.Set(3600);
        After(5 * 3600);
        Assert.Empty(_os.Calls);
        Assert.Null(_timer.At);
        Assert.Equal(0, _due);
    }

    [Fact]
    public void Turning_power_control_off_drops_it()
    {
        _timer.Set(3600);
        _settings.AllowPower = false;
        After(10);
        Assert.Null(_timer.At);
        Assert.Empty(_os.Calls);
    }

    [Fact]
    public void A_new_time_in_the_last_minute_takes_back_the_old_one()
    {
        _timer.Set(60);
        After(1);
        _timer.Set(1800);
        Assert.Equal("cancel shutdown", _os.Calls[^1]);
        Assert.Equal(1800, _timer.RemainingSec);
    }
}
