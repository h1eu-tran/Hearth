using Hearth.Agent.Core;

namespace Hearth.Agent.Tests;

public sealed class PairingTests
{
    private sealed class TestClock : TimeProvider
    {
        public DateTimeOffset Now = new(2026, 12, 15, 9, 0, 0, TimeSpan.Zero);
        public override DateTimeOffset GetUtcNow() => Now;
    }

    private readonly AgentSettings _settings = new();
    private readonly TestClock _clock = new();
    private readonly List<string> _log = [];
    private readonly Pairing _pairing;

    public PairingTests() => _pairing = new Pairing(_settings, () => { }, _clock, _log.Add);

    private Pairing.Result Try(string? code, string name = "Tablet") => _pairing.TryPair(code!, name, "192.168.1.66").result;
    private string Wrong => _pairing.Code == "000000" ? "000001" : "000000";

    [Fact]
    public void Nothing_pairs_before_the_window_opens_or_after_it_closes()
    {
        Assert.Null(_pairing.Code);
        Assert.Equal(Pairing.Result.Closed, Try("123456"));
        _pairing.Open();
        var code = _pairing.Code;
        _pairing.Close();
        Assert.Null(_pairing.Code);
        Assert.Equal(Pairing.Result.Closed, Try(code));
        Assert.Empty(_settings.Devices);
    }

    [Fact]
    public void A_window_left_open_stops_pairing_after_ten_minutes()
    {
        _pairing.Open();
        var code = _pairing.Code;
        _clock.Now += TimeSpan.FromMinutes(10);
        Assert.Null(_pairing.Code);
        Assert.Equal(Pairing.Result.Closed, Try(code));
        _pairing.Open();
        _clock.Now += TimeSpan.FromMinutes(9);
        Assert.Equal(Pairing.Result.Ok, Try(_pairing.Code));
    }

    [Fact]
    public void Guessing_while_closed_does_not_lock_out_the_owner()
    {
        for (var i = 0; i < 20; i++) Assert.Equal(Pairing.Result.Closed, Try("000000"));
        _pairing.Open();
        Assert.Equal(Pairing.Result.Ok, Try(_pairing.Code));
    }

    [Fact]
    public void A_lockout_is_logged_once_without_the_code()
    {
        _pairing.Open();
        var code = _pairing.Code!;
        for (var i = 0; i < 5; i++) Assert.Equal(Pairing.Result.WrongCode, Try(Wrong));
        for (var i = 0; i < 5; i++) Assert.Equal(Pairing.Result.Locked, Try(code));
        var line = Assert.Single(_log);
        Assert.Contains("192.168.1.66", line);
        Assert.DoesNotContain(code, line);
        _clock.Now += TimeSpan.FromMinutes(1);
        Assert.Equal(Pairing.Result.Ok, Try(code));
    }

    [Fact]
    public void A_new_tablet_is_announced_with_a_name_that_fits_on_one_line()
    {
        var seen = new List<PairedDevice>();
        _pairing.Paired += seen.Add;
        _pairing.Open();
        var (_, token) = _pairing.TryPair(_pairing.Code!, "  Pad\r\n2026-12-15 fake line ");
        Assert.Equal("Pad2026-12-15 fake line", Assert.Single(seen).Name);
        Assert.Contains(seen[0].Name, Assert.Single(_log));
        Assert.DoesNotContain(token!, _log[0]);
        Assert.Equal(Pairing.Result.WrongCode, Try(Wrong));
        Assert.Single(seen);
    }

    [Fact]
    public void One_guesser_does_not_lock_out_the_owner()
    {
        _pairing.Open();
        var code = _pairing.Code!;
        for (var i = 0; i < 5; i++) Assert.Equal(Pairing.Result.WrongCode, _pairing.TryPair(Wrong, "x", "192.168.1.99").result);
        Assert.Equal(Pairing.Result.Locked, _pairing.TryPair(code, "x", "192.168.1.99").result);
        Assert.Equal(Pairing.Result.Ok, Try(code));
    }

    [Fact]
    public void Many_wrong_codes_change_the_code_and_pause_everyone()
    {
        var warned = new List<string>();
        _pairing.Guessing += warned.Add;
        _pairing.Open();
        var code = _pairing.Code!;
        for (var i = 0; i < Pairing.InAll; i++) Assert.Equal(Pairing.Result.WrongCode, _pairing.TryPair(Wrong, "x", $"10.0.0.{i / 4}").result);
        Assert.Equal("10.0.0.4", Assert.Single(warned));
        Assert.NotEqual(code, _pairing.Code);
        Assert.Equal(Pairing.Result.Locked, Try(_pairing.Code));
        _clock.Now += TimeSpan.FromMinutes(1);
        Assert.Equal(Pairing.Result.WrongCode, Try(code));
        Assert.Equal(Pairing.Result.Ok, Try(_pairing.Code));
    }

    [Fact]
    public void Invisible_and_reversing_characters_are_taken_out_of_a_name()
    {
        _pairing.Open();
        _pairing.TryPair(_pairing.Code!, "\u202eevil\u200b Pad\u2028");
        Assert.Equal("evil Pad", Assert.Single(_settings.Devices).Name);
    }
}
