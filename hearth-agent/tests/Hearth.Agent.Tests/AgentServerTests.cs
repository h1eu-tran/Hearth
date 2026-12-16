using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Net.Sockets;
using System.Net.WebSockets;
using System.Text;
using System.Text.Json;
using Hearth.Agent.Core;

namespace Hearth.Agent.Tests;

public sealed class AgentServerTests : IAsyncLifetime
{
    private readonly AgentSettings _settings = new();
    private readonly FakeOsBridge _os = new();
    private Pairing _pairing = null!;
    private AgentServer _server = null!;
    private HttpClient _http = null!;

    public async Task InitializeAsync()
    {
        _pairing = new Pairing(_settings, () => { });
        _pairing.Open();
        _server = new AgentServer(_settings, _pairing, _os, cert: null);
        await _server.StartAsync(portOverride: 0, localhostOnly: true);
        _http = new HttpClient { BaseAddress = new Uri($"http://127.0.0.1:{_server.Port}") };
    }

    public async Task DisposeAsync()
    {
        _http.Dispose();
        await _server.DisposeAsync();
    }

    private async Task<string> PairAsync()
    {
        var res = await _http.PostAsJsonAsync("/v1/pair", new { code = _pairing.Code, deviceName = "Test tablet" });
        Assert.Equal(HttpStatusCode.OK, res.StatusCode);
        var body = await res.Content.ReadFromJsonAsync<JsonElement>();
        Assert.Equal("FAKE-PC", body.GetProperty("name").GetString());
        return body.GetProperty("token").GetString()!;
    }

    [Fact]
    public async Task Health_needs_no_token()
    {
        var body = await _http.GetFromJsonAsync<JsonElement>("/v1/health");
        Assert.True(body.GetProperty("ok").GetBoolean());
        Assert.Equal("FAKE-PC", body.GetProperty("name").GetString());
    }

    [Fact]
    public async Task Wrong_code_is_refused_and_locks_after_five()
    {
        for (var i = 0; i < 5; i++)
        {
            var res = await _http.PostAsJsonAsync("/v1/pair", new { code = "xxxxxx", deviceName = "Bad" });
            Assert.Equal(HttpStatusCode.Forbidden, res.StatusCode);
            var err = await res.Content.ReadFromJsonAsync<JsonElement>();
            Assert.Equal("wrong_code", err.GetProperty("error").GetProperty("code").GetString());
        }
        var locked = await _http.PostAsJsonAsync("/v1/pair", new { code = _pairing.Code, deviceName = "Good" });
        Assert.Equal((HttpStatusCode)429, locked.StatusCode);
        Assert.Empty(_settings.Devices);
    }

    [Fact]
    public async Task Pairing_is_refused_while_it_is_not_open()
    {
        var code = _pairing.Code;
        _pairing.Close();
        var res = await _http.PostAsJsonAsync("/v1/pair", new { code, deviceName = "Guesser" });
        Assert.Equal(HttpStatusCode.Forbidden, res.StatusCode);
        var err = await res.Content.ReadFromJsonAsync<JsonElement>();
        Assert.Equal("not_open", err.GetProperty("error").GetProperty("code").GetString());
        Assert.Empty(_settings.Devices);
    }

    [Fact]
    public async Task Right_code_pairs_once_and_rotates()
    {
        var code = _pairing.Code;
        await PairAsync();
        Assert.Single(_settings.Devices);
        Assert.NotEqual(code, _pairing.Code);
        var again = await _http.PostAsJsonAsync("/v1/pair", new { code, deviceName = "Again" });
        Assert.Equal(HttpStatusCode.Forbidden, again.StatusCode);
    }

    [Fact]
    public async Task Endpoints_need_a_valid_token()
    {
        var res = await _http.GetAsync("/v1/stats");
        Assert.Equal(HttpStatusCode.Unauthorized, res.StatusCode);
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", "made-up");
        Assert.Equal(HttpStatusCode.Unauthorized, (await _http.GetAsync("/v1/stats")).StatusCode);

        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", await PairAsync());
        var stats = await _http.GetFromJsonAsync<JsonElement>("/v1/stats");
        Assert.Equal(23.5, stats.GetProperty("cpu").GetDouble(), 1);
        Assert.Equal(32, stats.GetProperty("ramTotalGb").GetDouble(), 1);
        Assert.Equal(["ssd", "hdd"], stats.GetProperty("disks").EnumerateArray().Select(d => d.GetProperty("kind").GetString()!));
    }

    [Fact]
    public void Drives_are_summed_by_kind_of_disk()
    {
        var sums = DriveDto.Sum([new("E", 2000, 500, "hdd"), new("C", 200, 50, "ssd"), new("D", 300, 100, "ssd"), new("G", 15, 10, "virtual"), new("X", 0, 0, "ssd")]);
        Assert.Equal([new DiskDto("ssd", 500, 150), new DiskDto("hdd", 2000, 500)], sums);
        Assert.Equal("other", Assert.Single(DriveDto.Sum([new("F", 100, 50)])).Kind);
    }

    [Fact]
    public async Task Forgotten_tablet_loses_access()
    {
        var token = await PairAsync();
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", token);
        Assert.Equal(HttpStatusCode.OK, (await _http.GetAsync("/v1/info")).StatusCode);
        _pairing.Forget(Pairing.Hash(token));
        Assert.Equal(HttpStatusCode.Unauthorized, (await _http.GetAsync("/v1/info")).StatusCode);
    }

    [Fact]
    public async Task Power_reaches_the_os_and_can_be_turned_off()
    {
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", await PairAsync());
        var ok = await _http.PostAsJsonAsync("/v1/power", new { action = "shutdown", delaySec = 30 });
        Assert.Equal(HttpStatusCode.NoContent, ok.StatusCode);
        Assert.Contains("power shutdown 30", _os.Calls);

        _server.Timer.Set(60);
        _server.Timer.Tick();
        await _http.PostAsJsonAsync("/v1/power", new { action = "restart" });
        Assert.Equal(["cancel shutdown", "power restart 0"], _os.Calls[^2..]);
        Assert.Null(_server.Timer.At);
        _os.Calls.Clear();

        var bad = await _http.PostAsJsonAsync("/v1/power", new { action = "format_c" });
        Assert.Equal(HttpStatusCode.BadRequest, bad.StatusCode);

        _settings.AllowPower = false;
        var off = await _http.PostAsJsonAsync("/v1/power", new { action = "restart" });
        Assert.Equal(HttpStatusCode.Forbidden, off.StatusCode);
        Assert.DoesNotContain("power restart 0", _os.Calls);
    }

    [Fact]
    public async Task Shutdown_timer_is_set_read_and_cancelled()
    {
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", await PairAsync());
        Assert.Equal(HttpStatusCode.BadRequest, (await _http.PostAsJsonAsync("/v1/power/timer", new { inSec = 5 })).StatusCode);
        Assert.Equal(HttpStatusCode.BadRequest, (await _http.PostAsJsonAsync("/v1/power/timer", new { inSec = 90_000 })).StatusCode);
        Assert.Equal(HttpStatusCode.OK, (await _http.PostAsJsonAsync("/v1/power/timer", new { inSec = 5400 })).StatusCode);
        var t = await _http.GetFromJsonAsync<JsonElement>("/v1/power/timer");
        Assert.InRange(t.GetProperty("inSec").GetInt32(), 5390, 5400);
        Assert.Equal(HttpStatusCode.NoContent, (await _http.DeleteAsync("/v1/power/timer")).StatusCode);
        Assert.Null(_server.Timer.At);
        Assert.Empty(_os.Calls);

        _settings.AllowPower = false;
        Assert.Equal(HttpStatusCode.Forbidden, (await _http.PostAsJsonAsync("/v1/power/timer", new { inSec = 5400 })).StatusCode);
    }

    [Fact]
    public async Task Apps_are_listed_opened_and_closed()
    {
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", await PairAsync());
        var list = await _http.GetFromJsonAsync<JsonElement>("/v1/apps");
        Assert.Equal(["Notepad False", "Zalo True"], list.EnumerateArray().Select(a => $"{a.GetProperty("name").GetString()} {a.GetProperty("running").GetBoolean()}"));
        Assert.False(list[1].TryGetProperty("path", out _));

        Assert.Equal(HttpStatusCode.NoContent, (await _http.PostAsJsonAsync("/v1/apps/open", new { id = "a1" })).StatusCode);
        // The id changed with an update, the name is still there.
        Assert.Equal(HttpStatusCode.NoContent, (await _http.PostAsJsonAsync("/v1/apps/open", new { id = "old", name = "Notepad" })).StatusCode);
        Assert.Equal(HttpStatusCode.NotFound, (await _http.PostAsJsonAsync("/v1/apps/open", new { id = @"C:\evil.exe" })).StatusCode);
        Assert.Equal(HttpStatusCode.NotFound, (await _http.PostAsJsonAsync("/v1/apps/close", new { id = "gone", name = "Gone" })).StatusCode);

        async Task<int> Left() => (await (await _http.PostAsJsonAsync("/v1/apps/close", new { id = "a2" })).Content.ReadFromJsonAsync<JsonElement>()).GetProperty("stillOpen").GetInt32();
        _os.Stubborn = true;
        Assert.Equal(1, await Left());
        _os.Stubborn = false;
        Assert.Equal(0, await Left());
        Assert.Equal(["open Notepad", "open Notepad", "close Zalo", "close Zalo"], _os.Calls);

        _settings.AllowApps = false;
        Assert.Equal(HttpStatusCode.Forbidden, (await _http.GetAsync("/v1/apps")).StatusCode);
        Assert.Equal(HttpStatusCode.Forbidden, (await _http.PostAsJsonAsync("/v1/apps/open", new { id = "a1" })).StatusCode);
        Assert.Equal(HttpStatusCode.Forbidden, (await _http.PostAsJsonAsync("/v1/launch", new { id = "explorer" })).StatusCode);
        Assert.Equal(HttpStatusCode.Forbidden, (await _http.PostAsJsonAsync("/v1/apps/close", new { id = "a1" })).StatusCode);
    }

    [Fact]
    public async Task Audio_media_keys_and_launch_work()
    {
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", await PairAsync());
        var audio = await (await _http.PostAsJsonAsync("/v1/audio", new { volume = 70 })).Content.ReadFromJsonAsync<JsonElement>();
        Assert.Equal(70, audio.GetProperty("volume").GetInt32());
        Assert.Equal(2, audio.GetProperty("devices").GetArrayLength());
        audio = await (await _http.PostAsJsonAsync("/v1/audio", new { deviceId = "hp" })).Content.ReadFromJsonAsync<JsonElement>();
        Assert.Equal("Headphones", audio.GetProperty("device").GetString());
        Assert.Equal("hp", audio.GetProperty("deviceId").GetString());
        Assert.Equal(HttpStatusCode.NotFound, (await _http.PostAsJsonAsync("/v1/audio", new { deviceId = "gone" })).StatusCode);
        Assert.Equal(HttpStatusCode.NoContent, (await _http.PostAsJsonAsync("/v1/media", new { cmd = "next" })).StatusCode);
        Assert.Equal(HttpStatusCode.NoContent, (await _http.PostAsJsonAsync("/v1/input/keys", new { combo = "Win+D" })).StatusCode);
        Assert.Equal(HttpStatusCode.NoContent, (await _http.PostAsJsonAsync("/v1/launch", new { id = "explorer" })).StatusCode);
        Assert.Equal(HttpStatusCode.NotFound, (await _http.PostAsJsonAsync("/v1/launch", new { id = "cmd /c del" })).StatusCode);
        Assert.Contains("media next", _os.Calls);
        Assert.Contains("keys Win+D", _os.Calls);
        Assert.Contains("launch explorer", _os.Calls);
    }

    [Fact]
    public async Task Keys_for_an_app_are_only_sent_while_it_is_in_front()
    {
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", await PairAsync());
        async Task<HttpStatusCode> Press(string combo, int times = 1) => (await _http.PostAsJsonAsync("/v1/input/keys", new { combo, times, apps = new[] { "Adobe Premiere Pro.exe" } })).StatusCode;
        _os.Front = new("Windows Explorer", "explorer.exe");
        Assert.Equal(HttpStatusCode.Conflict, await Press("Shift+Delete"));
        _os.Front = null;
        Assert.Equal(HttpStatusCode.Conflict, await Press("Shift+Delete"));
        _os.Front = new("Adobe Premiere Pro", "adobe premiere pro.exe", Locked: true);
        Assert.Equal(HttpStatusCode.Forbidden, await Press("Shift+Delete"));
        Assert.DoesNotContain(_os.Calls, c => c.StartsWith("keys"));
        _os.Front = new("Adobe Premiere Pro", "adobe premiere pro.exe");
        Assert.Equal(HttpStatusCode.NoContent, await Press("Shift+Delete"));
        Assert.Equal(HttpStatusCode.NoContent, await Press("Right", 500));
        Assert.Equal(HttpStatusCode.BadRequest, await Press("Ctrl+Nope"));
        Assert.Equal(["keys Shift+Delete", "keys Right x20"], _os.Calls.Where(c => c.StartsWith("keys")));
        Assert.Equal(HttpStatusCode.OK, (await _http.GetAsync("/v1/foreground/icon?process=adobe%20premiere%20pro.exe")).StatusCode);
        Assert.Equal(HttpStatusCode.NotFound, (await _http.GetAsync("/v1/foreground/icon?process=other.exe")).StatusCode);
    }

    [Fact]
    public async Task A_held_button_is_always_let_go()
    {
        _os.Front = new("Photoshop", "Photoshop.exe");
        object tablet = new(), other = new();
        const string hold = """{"t":"hold","x":0.5,"y":0.5,"keys":"Space","button":"left","regrip":true,"apps":["Photoshop.exe"]}""";
        List<string> Calls() { var all = _os.Calls.ToList(); return all; }

        _server.Handle(tablet, hold);
        _server.Handle(other, """{"t":"drag","dx":5,"dy":0}""");
        _server.Handle(other, """{"t":"release"}""");
        _server.Handle(tablet, """{"t":"drag","dx":3,"dy":4}""");
        _server.Handle(tablet, """{"t":"release"}""");
        _server.Handle(tablet, """{"t":"release"}""");
        Assert.Equal(["hold Space+left at 0.5,0.5", "drag 3,4", "release"], Calls());

        // Another window came in front.
        _server.Handle(tablet, hold);
        _os.Front = new("Windows Explorer", "explorer.exe");
        _server.Handle(tablet, """{"t":"drag","dx":3,"dy":4}""");
        Assert.Equal("release", Calls()[^1]);
        var n = Calls().Count;
        _server.Handle(tablet, hold);
        _server.Handle(tablet, """{"t":"hold","x":0.5,"y":0.5,"button":"left"}""");
        Assert.Equal(n, Calls().Count);

        // The tablet went quiet.
        _os.Front = new("Photoshop", "Photoshop.exe");
        _server.HoldTimeout = TimeSpan.FromMilliseconds(80);
        _server.Handle(tablet, hold);
        for (var i = 0; i < 100 && Calls()[^1] != "release"; i++) await Task.Delay(20);
        Assert.Equal("release", Calls()[^1]);
    }

    [Fact]
    public async Task Links_open_only_when_they_are_web_addresses()
    {
        async Task<HttpStatusCode> Open(string? url) => (await _http.PostAsJsonAsync("/v1/open", new { url })).StatusCode;
        Assert.Equal(HttpStatusCode.Unauthorized, await Open("https://example.com"));
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", await PairAsync());
        Assert.Equal(HttpStatusCode.NoContent, await Open(" https://example.com/a?b=1 "));
        Assert.Contains("link https://example.com/a?b=1", _os.Calls);
        foreach (var bad in new[] { null, "", "example.com", @"C:\Windows\System32\calc.exe", "file:///C:/Windows/System32/calc.exe", @"\\server\share\x.exe", "ms-settings:", "javascript:alert(1)", "https://" })
            Assert.Equal(HttpStatusCode.BadRequest, await Open(bad));
        Assert.Single(_os.Calls, c => c.StartsWith("link"));
        _settings.AllowApps = false;
        Assert.Equal(HttpStatusCode.Forbidden, await Open("https://example.com"));
    }

    [Fact]
    public async Task Screen_preview_is_off_by_default()
    {
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", await PairAsync());
        Assert.Equal(HttpStatusCode.Forbidden, (await _http.GetAsync("/v1/screen.jpg")).StatusCode);
    }

    [Fact]
    public async Task WebSocket_says_hello_and_takes_mouse_moves()
    {
        var token = await PairAsync();
        using var ws = new ClientWebSocket();
        ws.Options.SetRequestHeader("Authorization", $"Bearer {token}");
        await ws.ConnectAsync(new Uri($"ws://127.0.0.1:{_server.Port}/v1/ws"), CancellationToken.None);

        var buffer = new byte[16 * 1024];
        var first = await ws.ReceiveAsync(buffer, new CancellationTokenSource(5000).Token);
        var hello = JsonDocument.Parse(Encoding.UTF8.GetString(buffer, 0, first.Count)).RootElement;
        Assert.Equal("hello", hello.GetProperty("t").GetString());
        Assert.Equal("FAKE-PC", hello.GetProperty("hostname").GetString());

        await ws.SendAsync(Encoding.UTF8.GetBytes("""{"t":"mouse","dx":5,"dy":-3}"""), WebSocketMessageType.Text, true, CancellationToken.None);
        for (var i = 0; i < 50 && !_os.Calls.Contains("mouse 5 -3"); i++) await Task.Delay(50);
        Assert.Contains("mouse 5 -3", _os.Calls);
        await ws.CloseAsync(WebSocketCloseStatus.NormalClosure, "bye", CancellationToken.None);
    }

    private async Task<ClientWebSocket> ConnectAsync(string token)
    {
        var ws = new ClientWebSocket();
        ws.Options.SetRequestHeader("Authorization", $"Bearer {token}");
        await ws.ConnectAsync(new Uri($"ws://127.0.0.1:{_server.Port}/v1/ws"), CancellationToken.None);
        // The first message shows that the server has finished opening it.
        await ws.ReceiveAsync(new byte[16 * 1024], new CancellationTokenSource(5000).Token);
        return ws;
    }

    private static async Task MoveMouse(ClientWebSocket ws, int dx) =>
        await ws.SendAsync(Encoding.UTF8.GetBytes($$"""{"t":"mouse","dx":{{dx}},"dy":0}"""), WebSocketMessageType.Text, true, CancellationToken.None);

    [Fact]
    public async Task Removing_a_tablet_cuts_its_open_connection_and_no_other()
    {
        var removed = await PairAsync();
        var kept = await PairAsync();
        using var a = await ConnectAsync(removed);
        using var b = await ConnectAsync(kept);
        Assert.Equal(2, _server.ConnectedClients);

        _pairing.Forget(Pairing.Hash(removed));

        var buffer = new byte[16 * 1024];
        using var limit = new CancellationTokenSource(5000);
        await Assert.ThrowsAsync<WebSocketException>(async () => { while (true) await a.ReceiveAsync(buffer, limit.Token); });
        try { await MoveMouse(a, 7); } catch (WebSocketException) { /* closed on this side too */ }
        await MoveMouse(b, 9);
        for (var i = 0; i < 50 && !_os.Calls.Contains("mouse 9 0"); i++) await Task.Delay(50);
        Assert.Contains("mouse 9 0", _os.Calls);
        Assert.DoesNotContain("mouse 7 0", _os.Calls);
        for (var i = 0; i < 50 && _server.ConnectedClients != 1; i++) await Task.Delay(50);
        Assert.Equal(1, _server.ConnectedClients);
        await Assert.ThrowsAsync<WebSocketException>(() => ConnectAsync(removed));
    }
}

public sealed class PairQrAndEspTests
{
    [Fact]
    public void Qr_text_matches_what_the_tablet_parses()
    {
        var text = PairQr.Build("192.168.1.20", "100.101.102.103", 7710, "123456", "ab".PadRight(64, 'c'), "My PC");
        Assert.Equal("hearth://pair?h=192.168.1.20&t=100.101.102.103&p=7710&c=123456&s=ab" + new string('c', 62) + "&n=My%20PC", text);
        Assert.True(PairQr.IsTailscale(IPAddress.Parse("100.101.102.103")));
        Assert.False(PairQr.IsTailscale(IPAddress.Parse("192.168.1.20")));
    }

    [Fact]
    public async Task Esp_ping_gets_pong_and_shutdown_is_throttled()
    {
        var os = new FakeOsBridge();
        using var listener = new LegacyEspListener(os, 0);
        listener.Start();
        using var esp = new UdpClient(new IPEndPoint(IPAddress.Loopback, 0));
        var agent = new IPEndPoint(IPAddress.Loopback, listener.BoundPort);

        await esp.SendAsync(Encoding.ASCII.GetBytes("PING_PC_STATUS"), agent);
        var reply = await esp.ReceiveAsync(new CancellationTokenSource(3000).Token);
        Assert.Equal("PONG", Encoding.ASCII.GetString(reply.Buffer));

        for (var i = 0; i < 3; i++) await esp.SendAsync(Encoding.ASCII.GetBytes("SHUTDOWN_PC_NOW"), agent);
        for (var i = 0; i < 40 && !os.Calls.Contains("power shutdown 5"); i++) await Task.Delay(50);
        await Task.Delay(200);
        Assert.Single(os.Calls, c => c == "power shutdown 5");
    }
}
