using System.Net;
using System.Net.WebSockets;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using System.Text.Json;
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Hosting.Server;
using Microsoft.AspNetCore.Hosting.Server.Features;
using Microsoft.AspNetCore.Http;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;

namespace Hearth.Agent.Core;

/**
 * The agent's HTTPS + WebSocket server on port 7710. Every route except /v1/health and /v1/pair needs
 * "Authorization: Bearer <token>" from a paired tablet. With [cert] null it serves plain HTTP (tests only).
 */
public sealed class AgentServer(AgentSettings settings, Pairing pairing, IOsBridge os, X509Certificate2? cert, Action<string>? log = null) : IAsyncDisposable
{
    /** Set by the build, see Directory.Build.props. */
    public static string Version { get; } = typeof(AgentServer).Assembly.GetName().Version?.ToString(3) ?? "0.0.0";
    /** Looks for newer versions. Null in tests. */
    public Updater? Updates { get; init; }
    private WebApplication? _app;
    /** Turns the PC off later, see [ShutdownTimer]. */
    public ShutdownTimer Timer { get; } = new(settings, os, log);
    private int _clients;

    public int Port { get; private set; }
    public int ConnectedClients => _clients;
    public event Action? ClientsChanged;

    private void Log(string m) => log?.Invoke(m);

    public async Task StartAsync(int? portOverride = null, bool localhostOnly = false)
    {
        var builder = WebApplication.CreateBuilder(new WebApplicationOptions { ContentRootPath = AppContext.BaseDirectory });
        builder.Logging.ClearProviders();
        var port = portOverride ?? settings.Port;
        builder.WebHost.ConfigureKestrel(k =>
        {
            k.AddServerHeader = false;
            k.Limits.MaxRequestBodySize = 64 * 1024;
            void Configure(Microsoft.AspNetCore.Server.Kestrel.Core.ListenOptions l) { if (cert != null) l.UseHttps(cert); }
            if (localhostOnly) k.Listen(IPAddress.Loopback, port, Configure); else k.ListenAnyIP(port, Configure);
        });
        builder.Services.ConfigureHttpJsonOptions(o =>
        {
            o.SerializerOptions.PropertyNamingPolicy = JsonNamingPolicy.CamelCase;
            o.SerializerOptions.DefaultIgnoreCondition = System.Text.Json.Serialization.JsonIgnoreCondition.WhenWritingNull;
        });
        var app = builder.Build();
        Timer.Changed += () => _ = Broadcast(TimerEvent());
        Timer.Due += () => _ = Broadcast(Wire.Event("power", new { state = "shutting_down" }));
        pairing.Changed += DropRemoved;
        app.UseWebSockets(new WebSocketOptions { KeepAliveInterval = TimeSpan.FromSeconds(20) });
        app.Use(Guard);
        Map(app);
        await app.StartAsync();
        _app = app;
        var addr = app.Services.GetRequiredService<IServer>().Features.Get<IServerAddressesFeature>()?.Addresses.FirstOrDefault();
        Port = addr != null ? new Uri(addr.Replace("[::]", "localhost").Replace("0.0.0.0", "localhost")).Port : port;
        Log($"Listening on {(cert != null ? "https" : "http")} port {Port}");
    }

    private static IResult Error(int status, string code, string message) => Results.Json(new ErrorDto(new ErrorBody(code, message)), Wire.Json, statusCode: status);

    private static IResult NoUpdates() => Error(503, "off", "Agent này không kiểm tra được bản mới.");
    private static IResult AppsOff() => Error(403, "disabled", "Mở và đóng app đang tắt trong Hearth Agent.");
    private static IResult NoApp(AppRefDto r) => Error(404, "not_found", $"Không còn thấy {r.Name ?? "app này"} trên PC.");

    private static string? BearerToken(HttpContext ctx)
    {
        var header = ctx.Request.Headers.Authorization.ToString();
        return header.StartsWith("Bearer ", StringComparison.OrdinalIgnoreCase) ? header[7..].Trim() : null;
    }

    private async Task Guard(HttpContext ctx, Func<Task> next)
    {
        var path = ctx.Request.Path.Value ?? "";
        if (path is "/v1/health" or "/v1/pair") { await next(); return; }
        if (!pairing.IsValid(BearerToken(ctx)))
        {
            await Error(401, "unauthorized", "Tablet chưa ghép nối hoặc mã đã bị xóa. Ghép nối lại trong mục Tablet.").ExecuteAsync(ctx);
            return;
        }
        try { await next(); }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            Log($"Error on {path}: {e.Message}");
            if (!ctx.Response.HasStarted) await Error(500, "failed", e.Message).ExecuteAsync(ctx);
        }
    }

    private void Map(WebApplication app)
    {
        app.MapGet("/v1/health", () => Results.Json(new HealthDto(true, os.Hostname, Version), Wire.Json));

        app.MapPost("/v1/pair", (PairRequestDto req, HttpContext ctx) =>
        {
            var (result, token) = pairing.TryPair(req.Code, req.DeviceName, ctx.Connection.RemoteIpAddress?.ToString());
            return result switch
            {
                Pairing.Result.Ok => Results.Json(new PairResponseDto(token!, os.Hostname), Wire.Json),
                Pairing.Result.Locked => Error(429, "locked", "Sai mã quá nhiều lần. Đợi 1 phút rồi thử lại."),
                Pairing.Result.Closed => Error(403, "not_open", "PC chưa mở ghép nối. Trên PC, bấm chuột phải biểu tượng Hearth → Ghép tablet (mã QR)… rồi dùng mã mới."),
                _ => Error(403, "wrong_code", "Mã ghép nối không đúng hoặc đã hết hạn."),
            };
        });

        app.MapGet("/v1/info", () => Results.Json(Info(), Wire.Json));
        app.MapGet("/v1/update", () => Updates is { } u ? Results.Json(u.State, Wire.Json) : NoUpdates());
        app.MapPost("/v1/update/check", async () =>
        {
            if (Updates is not { } u) return NoUpdates();
            await u.CheckAsync();
            return Results.Json(u.State, Wire.Json);
        });
        // Answers at once: the agent restarts itself on the way. The caller asks GET /v1/update how it goes.
        app.MapPost("/v1/update", () =>
        {
            if (Updates is not { } u) return NoUpdates();
            if (!u.State.CanInstall) return Error(409, "cant_install", "Bản agent này không tự cập nhật được, hãy tải HearthAgent.exe từ trang phát hành.");
            _ = Task.Run(u.InstallAsync);
            return Results.Accepted();
        });
        app.MapGet("/v1/stats", () => Results.Json(os.ReadStats(), Wire.Json));

        app.MapPost("/v1/power", (PowerDto p) =>
        {
            if (!settings.AllowPower) return Error(403, "disabled", "Điều khiển nguồn đang tắt trong Hearth Agent.");
            if (!PowerActions.All.Contains(p.Action)) return Error(400, "bad_action", $"Không biết lệnh '{p.Action}'.");
            Log($"Power: {p.Action} in {p.DelaySec}s");
            var state = p.Action switch { "shutdown" or "restart" or "logoff" => "shutting_down", "sleep" or "hibernate" => "sleeping", _ => null };
            if (state != null) _ = Broadcast(Wire.Event("power", new { state }));
            // Windows takes one shutdown at a time, so a timer in its last minute would turn a restart down.
            if (p.Action is "shutdown" or "restart") Timer.Cancel();
            os.Power(p.Action, Math.Clamp(p.DelaySec, 0, 3600));
            return Results.NoContent();
        });

        app.MapGet("/v1/power/timer", () => Results.Json(new TimerDto(Timer.RemainingSec), Wire.Json));
        app.MapPost("/v1/power/timer", (TimerSetDto t) =>
        {
            if (!settings.AllowPower) return Error(403, "disabled", "Điều khiển nguồn đang tắt trong Hearth Agent.");
            if (t.InSec is < ShutdownTimer.MinSec or > ShutdownTimer.MaxSec) return Error(400, "bad_time", "Hẹn giờ tắt máy từ 1 phút đến 24 giờ.");
            Timer.Set(t.InSec);
            return Results.Json(new TimerDto(Timer.RemainingSec), Wire.Json);
        });
        app.MapDelete("/v1/power/timer", () => { Timer.Cancel(); return Results.NoContent(); });

        app.MapGet("/v1/audio", () => Results.Json(os.ReadAudio(), Wire.Json));
        app.MapPost("/v1/audio", (AudioSetDto a) =>
        {
            if (a.DeviceId is { } id && !os.UseAudioDevice(id)) return Error(404, "not_found", "PC không còn thấy thiết bị âm thanh này. Kiểm tra dây hoặc Bluetooth.");
            if (a.Volume != null || a.Muted != null) os.SetAudio(a.Volume, a.Muted);
            return Results.Json(os.ReadAudio(), Wire.Json);
        });

        app.MapPost("/v1/media", async (CmdDto c) =>
        {
            if (!MediaCommands.All.Contains(c.Cmd)) return Error(400, "bad_cmd", $"Không biết lệnh '{c.Cmd}'.");
            await os.MediaAsync(c.Cmd);
            return Results.NoContent();
        });

        app.MapPost("/v1/launch", (LaunchDto l) =>
        {
            if (!settings.AllowApps) return AppsOff();
            var item = settings.Launch.FirstOrDefault(x => x.Id == l.Id);
            if (item == null) return Error(404, "not_found", "Mục này không có trong danh sách của Hearth Agent.");
            os.Launch(item);
            return Results.NoContent();
        });

        app.MapGet("/v1/apps", () =>
        {
            if (!settings.AllowApps) return AppsOff();
            var running = os.RunningApps().Select(a => a.Id).ToHashSet();
            return Results.Json(os.Apps().Select(a => new AppDto(a.Id, a.Name, running.Contains(a.Id), a.Web)).ToList(), Wire.Json);
        });

        app.MapPost("/v1/apps/open", (AppRefDto r) =>
        {
            if (!settings.AllowApps) return AppsOff();
            if (os.FindApp(r.Id, r.Name) is not { } found) return NoApp(r);
            Log($"Open app: {found.Name}");
            os.OpenApp(found);
            return Results.NoContent();
        });

        app.MapPost("/v1/apps/close", async (AppRefDto r) =>
        {
            if (!settings.AllowApps) return AppsOff();
            if (os.FindApp(r.Id, r.Name) is not { } found) return NoApp(r);
            Log($"Close app: {found.Name}");
            return Results.Json(await os.CloseAppAsync(found), Wire.Json);
        });

        app.MapPost("/v1/open", (LinkDto l) =>
        {
            if (!settings.AllowApps) return AppsOff();
            if (WebLink.Parse(l.Url) is not { } link) return Error(400, "bad_url", "Chỉ mở được địa chỉ web bắt đầu bằng http:// hoặc https://.");
            // Only the site: what comes after it can hold private things.
            Log($"Open link: {link.Host}");
            os.OpenLink(link);
            return Results.NoContent();
        });

        app.MapPost("/v1/input/text", (TextDto t) =>
        {
            if (!settings.AllowInput) return Error(403, "disabled", "Điều khiển bàn phím đang tắt.");
            os.TypeText(t.Text.Length > 2000 ? t.Text[..2000] : t.Text);
            return Results.NoContent();
        });

        app.MapPost("/v1/input/keys", (KeysDto k) =>
        {
            if (!settings.AllowInput) return Error(403, "disabled", "Điều khiển bàn phím đang tắt.");
            if (WrongApp(k.Apps) is { } front) return front.Locked
                ? Error(403, "locked_app", $"{front.App} đang chạy bằng quyền quản trị nên Windows chặn phím từ Hearth. Mở lại app theo cách thường.")
                : Error(409, "other_app", front.App.Length > 0 ? $"PC đang mở {front.App}, nên phím chưa được gửi." : "App này không còn ở phía trước trên PC, nên phím chưa được gửi.");
            try { os.SendKeys(k.Combo, Math.Clamp(k.Times, 1, MaxTimes)); }
            catch (ArgumentException e) { return Error(400, "bad_keys", e.Message); }
            return Results.NoContent();
        });

        app.MapGet("/v1/pointer", () => !settings.AllowInput ? Error(403, "input_off", "Điều khiển chuột và phím đang tắt trên PC.")
            : os.Pointer() is { } at ? Results.Json(at, Wire.Json) : Error(409, "outside", "Con trỏ chuột chưa nằm trong cửa sổ đang mở trên PC."));

        app.MapGet("/v1/foreground/icon", (string? process) =>
            os.ForegroundIcon(process ?? "") is { } png ? Results.Bytes(png, "image/png") : Error(404, "not_found", "Không có icon."));

        app.MapGet("/v1/media/art", () =>
            os.MediaArt() is { } art ? Results.Bytes(art, ImageType(art)) : Error(404, "not_found", "Bài đang phát không có ảnh bìa."));

        app.MapGet("/v1/screen.jpg", (int? w, int? q) =>
        {
            if (!settings.AllowScreenPreview) return Error(403, "disabled", "Xem trước màn hình đang tắt trong Hearth Agent.");
            return Results.Bytes(os.Screenshot(Math.Clamp(w ?? 960, 160, 1920), Math.Clamp(q ?? 60, 20, 90)), "image/jpeg");
        });

        app.MapGet("/v1/tailscale", async () => Results.Json(await os.TailscaleAsync(), Wire.Json));

        app.Map("/v1/ws", async ctx =>
        {
            if (!ctx.WebSockets.IsWebSocketRequest) { ctx.Response.StatusCode = 400; return; }
            using var ws = await ctx.WebSockets.AcceptWebSocketAsync();
            await RunSocket(ws, Pairing.Hash(BearerToken(ctx) ?? ""), ctx.RequestAborted);
        });
    }

    private const int MaxTimes = 20;

    /**
     * Null when the keys may go out. The tablet hears of another window a moment late, and by then the same keys could do
     * harm: Shift+Delete closes a gap in Premiere and deletes files for good in Explorer. So it is checked right before sending.
     */
    private ForegroundDto? WrongApp(IReadOnlyList<string>? apps)
    {
        if (apps == null || apps.Count == 0) return null;
        var front = os.Foreground() ?? new ForegroundDto("", "");
        if (!apps.Contains(front.Process, StringComparer.OrdinalIgnoreCase)) return front with { Locked = false };
        return front.Locked ? front : null;
    }

    private string TimerEvent() => Wire.Event("timer", new TimerDto(Timer.RemainingSec));

    private InfoDto Info() => new(os.Hostname, os.OsName, Version, settings.AllowScreenPreview, settings.Launch.Select(l => new LaunchItemDto(l.Id, l.Name, l.Kind)).ToList());

    // ---------- WebSocket ----------

    private sealed class Client(WebSocket ws, string tokenSha256)
    {
        public readonly WebSocket Ws = ws;
        /** Which paired tablet this is, see [PairedDevice.TokenSha256]. */
        public readonly string TokenSha256 = tokenSha256;
        public readonly SemaphoreSlim SendLock = new(1, 1);
        public volatile int ScreenFps;
    }

    private readonly List<Client> _sockets = [];

    /** The token is only checked when a socket opens, so a tablet that was removed has to be cut off here. */
    private void DropRemoved()
    {
        Client[] gone;
        lock (_sockets) gone = [.. _sockets.Where(c => !pairing.IsPaired(c.TokenSha256))];
        foreach (var c in gone)
        {
            Log("Closed the connection of a removed tablet");
            c.Ws.Abort();
        }
    }

    private async Task Broadcast(string text)
    {
        Client[] all;
        lock (_sockets) all = [.. _sockets];
        foreach (var c in all) await Send(c, text);
    }

    private static async Task Send(Client c, string text) => await SendRaw(c, Encoding.UTF8.GetBytes(text), WebSocketMessageType.Text);

    private static async Task SendRaw(Client c, byte[] data, WebSocketMessageType type)
    {
        if (c.Ws.State != WebSocketState.Open) return;
        await c.SendLock.WaitAsync();
        try { await c.Ws.SendAsync(data, type, true, CancellationToken.None); }
        catch (Exception) { /* the receive loop notices the closed socket */ }
        finally { c.SendLock.Release(); }
    }

    private async Task RunSocket(WebSocket ws, string tokenSha256, CancellationToken aborted)
    {
        var c = new Client(ws, tokenSha256);
        lock (_sockets) _sockets.Add(c);
        // Removed while the socket was opening: [DropRemoved] ran before it was in the list.
        if (!pairing.IsPaired(tokenSha256)) ws.Abort();
        Interlocked.Increment(ref _clients);
        ClientsChanged?.Invoke();
        using var cts = CancellationTokenSource.CreateLinkedTokenSource(aborted);
        try
        {
            await Send(c, Wire.Event("hello", new { hostname = os.Hostname, screenPreview = settings.AllowScreenPreview, version = Version }));
            await Send(c, TimerEvent());
            var pump = Task.Run(() => Pump(c, cts.Token));
            var screen = Task.Run(() => ScreenLoop(c, cts.Token));
            await Receive(c, cts.Token);
            cts.Cancel();
            await Task.WhenAll(pump.ContinueWith(_ => { }), screen.ContinueWith(_ => { }));
        }
        finally
        {
            LetGo(c);
            lock (_sockets) _sockets.Remove(c);
            Interlocked.Decrement(ref _clients);
            ClientsChanged?.Invoke();
        }
    }

    /** PNG or JPEG, by the first bytes: players hand covers over in either. */
    internal static string ImageType(byte[] b) => b.Length > 3 && b[0] == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47 ? "image/png" : "image/jpeg";

    /** Whether the position moved away from where the tablet counts it to be [elapsed] after [sent], by more than a few seconds. */
    internal static bool Seeked(MediaDto? sent, MediaDto? now, TimeSpan elapsed)
    {
        if (sent?.PositionSec is not int from || now?.PositionSec is not int pos) return false;
        var expected = from + (sent.Playing ? elapsed.TotalSeconds : 0);
        if (sent.DurationSec is int len) expected = Math.Min(expected, len);
        return Math.Abs(pos - expected) > 3;
    }

    /** Pushes stats every 2 s and audio, media, the foreground app and the open apps whenever they change. */
    private async Task Pump(Client c, CancellationToken ct)
    {
        string? lastAudio = null, lastMedia = null, lastFg = null, lastApps = null;
        MediaDto? sentMedia = null; var sentAt = DateTime.UtcNow;
        var tick = 0;
        while (!ct.IsCancellationRequested && c.Ws.State == WebSocketState.Open)
        {
            try
            {
                if (tick % 2 == 0) await Send(c, Wire.Event("stats", os.ReadStats()));
                var audio = Wire.Event("audio", os.ReadAudio());
                if (audio != lastAudio) { await Send(c, audio); lastAudio = audio; }
                var m = os.ReadMedia();
                var media = m == null ? Wire.Event("media") : Wire.Event("media", m with { PositionSec = null });
                // The tablet counts the position on by itself, so it is sent again only when that count would be wrong: a seek.
                if (media != lastMedia || Seeked(sentMedia, m, DateTime.UtcNow - sentAt))
                {
                    await Send(c, m == null ? media : Wire.Event("media", m));
                    lastMedia = media; sentMedia = m; sentAt = DateTime.UtcNow;
                }
                if (tick % 3 == 0 && settings.AllowApps)
                {
                    var apps = Wire.Event("apps", new RunningAppsDto([.. os.RunningApps().Select(a => new AppRefDto(a.Id, a.Name))]));
                    if (apps != lastApps) { await Send(c, apps); lastApps = apps; }
                }
            }
            catch (Exception e) when (e is not OperationCanceledException) { Log($"Pump: {e.Message}"); }
            tick++;
            try
            {
                // Looked at more often than the rest, because the tablet changes its buttons with it.
                for (var i = 0; i < 4; i++)
                {
                    var front = os.Foreground();
                    var fg = Wire.Event("foreground", new { app = front?.App, process = front?.Process, locked = front?.Locked ?? false, size = os.FrontSize() });
                    if (fg != lastFg) { await Send(c, fg); lastFg = fg; }
                    await Task.Delay(250, ct);
                }
            }
            catch (OperationCanceledException) { break; }
            catch (Exception e)
            {
                Log($"Foreground: {e.Message}");
                try { await Task.Delay(1000, ct); } catch (OperationCanceledException) { break; }
            }
        }
    }

    private async Task ScreenLoop(Client c, CancellationToken ct)
    {
        while (!ct.IsCancellationRequested && c.Ws.State == WebSocketState.Open)
        {
            var fps = c.ScreenFps;
            if (fps > 0 && settings.AllowScreenPreview)
            {
                try { await SendRaw(c, os.Screenshot(960, 55), WebSocketMessageType.Binary); }
                catch (Exception e) when (e is not OperationCanceledException) { Log($"Screen: {e.Message}"); }
                try { await Task.Delay(1000 / Math.Clamp(fps, 1, 2), ct); } catch (OperationCanceledException) { break; }
            }
            else
            {
                try { await Task.Delay(250, ct); } catch (OperationCanceledException) { break; }
            }
        }
    }

    private async Task Receive(Client c, CancellationToken ct)
    {
        var buf = new byte[8 * 1024];
        while (c.Ws.State == WebSocketState.Open && !ct.IsCancellationRequested)
        {
            WebSocketReceiveResult r;
            using var ms = new MemoryStream();
            try
            {
                do
                {
                    r = await c.Ws.ReceiveAsync(buf, ct);
                    if (r.MessageType == WebSocketMessageType.Close) { await CloseQuietly(c.Ws); return; }
                    ms.Write(buf, 0, r.Count);
                    if (ms.Length > 64 * 1024) return;
                } while (!r.EndOfMessage);
            }
            catch (Exception) { return; }
            if (r.MessageType == WebSocketMessageType.Text) Handle(c, Encoding.UTF8.GetString(ms.ToArray()));
        }
    }

    private static async Task CloseQuietly(WebSocket ws)
    {
        try { await ws.CloseOutputAsync(WebSocketCloseStatus.NormalClosure, null, CancellationToken.None); } catch { }
    }

    // ---------- A held button ----------

    // A key or button left down would make the PC unusable. So the tablet speaks up twice a second while it holds one, and
    // silence, a lost connection or another window in front lets go.
    internal TimeSpan HoldTimeout { get; set; } = TimeSpan.FromSeconds(2);
    private readonly Lock _holdLock = new();
    private bool _holding;
    private object? _holder;
    private IReadOnlyList<string>? _holdApps;
    private Timer? _holdTimer;

    private void Hold(object? client, IReadOnlyList<string> apps, Action hold)
    {
        lock (_holdLock)
        {
            if (_holding) os.Release();
            (_holding, _holder, _holdApps) = (true, client, apps);
            _holdTimer ??= new Timer(_ => LetGo(null, anyone: true));
            _holdTimer.Change(HoldTimeout, Timeout.InfiniteTimeSpan);
            hold();
        }
    }

    private void Drag(object? client, Action? move)
    {
        lock (_holdLock)
        {
            if (!_holding || _holder != client) return;
            if (WrongApp(_holdApps) != null) { LetGo(client); return; }
            _holdTimer?.Change(HoldTimeout, Timeout.InfiniteTimeSpan);
            move?.Invoke();
        }
    }

    private void LetGo(object? client, bool anyone = false)
    {
        lock (_holdLock)
        {
            if (!_holding || (!anyone && _holder != client)) return;
            (_holding, _holder, _holdApps) = (false, null, null);
            _holdTimer?.Change(Timeout.Infinite, Timeout.Infinite);
            os.Release();
        }
    }

    internal void Handle(object? client, string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            var o = doc.RootElement;
            float F(string n) => o.TryGetProperty(n, out var v) && v.TryGetSingle(out var f) ? f : 0f;
            SpotDto? Spot() => o.TryGetProperty("x", out _) && o.TryGetProperty("y", out _) ? new(Math.Clamp(F("x"), 0, 1), Math.Clamp(F("y"), 0, 1)) : null;
            switch (o.GetProperty("t").GetString())
            {
                case "mouse" when settings.AllowInput: os.MouseMove(Math.Clamp(F("dx"), -500, 500), Math.Clamp(F("dy"), -500, 500)); break;
                case "click" when settings.AllowInput:
                    var b = o.TryGetProperty("button", out var bv) ? bv.GetString() ?? "left" : "left";
                    os.Click(b is "left" or "right" or "middle" ? b : "left", o.TryGetProperty("double", out var d) && d.ValueKind == JsonValueKind.True);
                    break;
                case "scroll" when settings.AllowInput: os.Scroll(Math.Clamp(F("dy"), -50, 50)); break;
                // From a knob: many a second, so nothing is answered.
                case "keys" when settings.AllowInput:
                    var apps = o.TryGetProperty("apps", out var av) && av.ValueKind == JsonValueKind.Array ? av.EnumerateArray().Select(a => a.GetString() ?? "").ToList() : null;
                    if (WrongApp(apps) == null) os.SendKeys(o.GetProperty("combo").GetString() ?? "", (int)Math.Clamp(F("times"), 1, MaxTimes), Spot());
                    break;
                case "hold" when settings.AllowInput && Spot() is { } spot:
                    var only = o.TryGetProperty("apps", out var hv) && hv.ValueKind == JsonValueKind.Array ? hv.EnumerateArray().Select(a => a.GetString() ?? "").ToList() : null;
                    if (only is not { Count: > 0 } || WrongApp(only) != null) break;
                    var held = o.TryGetProperty("keys", out var kv) ? kv.GetString() : null;
                    if (held != null && KeyCombo.Parse(held) is not [{ Wheel: null }]) break;
                    var with = o.TryGetProperty("button", out var hb) ? hb.GetString() : null;
                    Hold(client, only, () => os.Hold(spot, held, with is "right" or "middle" ? with : "left", o.TryGetProperty("regrip", out var rg) && rg.ValueKind == JsonValueKind.True));
                    break;
                case "drag" when settings.AllowInput:
                    if (Spot() is { } to) Drag(client, () => os.DragTo(to));
                    else Drag(client, F("dx") == 0 && F("dy") == 0 ? null : () => os.DragBy(Math.Clamp(F("dx"), -500, 500), Math.Clamp(F("dy"), -500, 500)));
                    break;
                case "release": LetGo(client); break;
                case "screen":
                    if (client is Client c)
                        c.ScreenFps = o.TryGetProperty("on", out var on) && on.ValueKind == JsonValueKind.True ? (int)Math.Clamp(F("fps"), 1, 2) : 0;
                    break;
            }
        }
        catch (Exception e) { Log($"Bad message: {e.Message}"); }
    }

    public async ValueTask DisposeAsync()
    {
        Timer.Dispose();
        LetGo(null, anyone: true);
        _holdTimer?.Dispose();
        pairing.Changed -= DropRemoved;
        if (_app != null) { await _app.StopAsync(); await _app.DisposeAsync(); }
    }
}
