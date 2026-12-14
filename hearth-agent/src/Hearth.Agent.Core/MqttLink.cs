using MQTTnet;
using MQTTnet.Client;
using MQTTnet.Protocol;

namespace Hearth.Agent.Core;

public enum MqttStatus { NotSetUp, Connecting, Connected, Offline }

/**
 * Keeps this PC in Home Assistant over MQTT: announces it, sends its numbers, and runs its buttons.
 * If the PC drops off without a word, the broker's Last Will says "offline" for it.
 */
public sealed class MqttLink(AgentSettings settings, IOsBridge os, Action<string>? log = null, TimeSpan? firstRetry = null) : IAsyncDisposable
{
    private static readonly TimeSpan LongestRetry = TimeSpan.FromSeconds(60);
    private readonly TimeSpan _firstRetry = firstRetry ?? TimeSpan.FromSeconds(2);
    private readonly SemaphoreSlim _gate = new(1, 1);
    private CancellationTokenSource? _cts;
    private Task _run = Task.CompletedTask;
    private string? _lastError;
    private string? _lastCommand;
    private long _lastCommandAt;

    public MqttStatus Status { get; private set; } = MqttStatus.NotSetUp;
    public event Action? StatusChanged;

    /** Starts, or starts again with the settings as they are now. */
    public async Task StartAsync()
    {
        await _gate.WaitAsync().ConfigureAwait(false);
        try
        {
            await StopCoreAsync().ConfigureAwait(false);
            _lastError = null;
            if (!settings.Mqtt.IsSetUp) { Set(MqttStatus.NotSetUp); return; }
            var cts = _cts = new CancellationTokenSource();
            _run = Task.Run(() => RunAsync(cts.Token));
        }
        finally { _gate.Release(); }
    }

    /** Says "offline" and disconnects. */
    public async Task StopAsync()
    {
        await _gate.WaitAsync().ConfigureAwait(false);
        try { await StopCoreAsync().ConfigureAwait(false); }
        finally { _gate.Release(); }
    }

    private async Task StopCoreAsync()
    {
        if (_cts == null) return;
        await _cts.CancelAsync().ConfigureAwait(false);
        await _run.ConfigureAwait(false);
        _cts.Dispose();
        _cts = null;
        Set(MqttStatus.Offline);
    }

    private async Task RunAsync(CancellationToken ct)
    {
        var wait = _firstRetry;
        while (!ct.IsCancellationRequested)
        {
            var m = settings.Mqtt;
            Set(MqttStatus.Connecting);
            try { await SessionAsync(m, () => wait = _firstRetry, ct).ConfigureAwait(false); }
            catch (Exception) when (ct.IsCancellationRequested) { return; }
            catch (Exception e)
            {
                // The same failure every minute would fill the log.
                if (e.Message != _lastError) log?.Invoke($"MQTT {m.Host}:{m.Port}: {e.Message}");
                _lastError = e.Message;
            }
            Set(MqttStatus.Offline);
            try { await Task.Delay(wait, ct).ConfigureAwait(false); } catch (OperationCanceledException) { return; }
            wait = wait * 2 < LongestRetry ? wait * 2 : LongestRetry;
        }
    }

    /** One connection, from connecting until it is lost. Only ends by throwing. */
    private async Task SessionAsync(MqttSettings m, Action connected, CancellationToken ct)
    {
        var ha = new HaDiscovery(os.Hostname, os.OsName, typeof(MqttLink).Assembly.GetName().Version?.ToString(3) ?? "0", m.DiscoveryPrefix);
        using var client = new MqttFactory().CreateMqttClient();
        var lost = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        client.DisconnectedAsync += _ => { lost.TrySetResult(); return Task.CompletedTask; };
        client.ApplicationMessageReceivedAsync += e =>
        {
            OnCommand(e.ApplicationMessage.ConvertPayloadToString(), e.ApplicationMessage.Retain);
            return Task.CompletedTask;
        };
        var options = new MqttClientOptionsBuilder()
            .WithTcpServer(m.Host, m.Port)
            .WithCredentials(m.User, m.Password)
            .WithClientId(ha.Id)
            .WithCleanSession()
            .WithTimeout(TimeSpan.FromSeconds(10))
            .WithKeepAlivePeriod(TimeSpan.FromSeconds(20))
            .WithWillTopic(ha.StatusTopic)
            .WithWillPayload(HaDiscovery.Offline)
            .WithWillRetain(true)
            .WithWillQualityOfServiceLevel(MqttQualityOfServiceLevel.AtLeastOnce)
            .Build();

        var result = await client.ConnectAsync(options, ct).ConfigureAwait(false);
        if (result.ResultCode != MqttClientConnectResultCode.Success) throw new IOException($"the broker refused: {result.ResultCode}");
        try
        {
            foreach (var (topic, payload) in ha.Configs(os.ReadDrives())) await Publish(client, topic, payload, true, ct).ConfigureAwait(false);
            await client.SubscribeAsync(ha.CommandTopic, MqttQualityOfServiceLevel.AtLeastOnce, ct).ConfigureAwait(false);
            await PublishState(client, ha, ct).ConfigureAwait(false);
            await Publish(client, ha.StatusTopic, HaDiscovery.Online, true, ct).ConfigureAwait(false);
            connected();
            _lastError = null;
            log?.Invoke($"MQTT connected to {m.Host}:{m.Port} as {ha.Id}");
            Set(MqttStatus.Connected);
            while (true)
            {
                var tick = Task.Delay(TimeSpan.FromSeconds(Math.Max(5, m.IntervalSec)), ct);
                if (await Task.WhenAny(lost.Task, tick).ConfigureAwait(false) == lost.Task) throw new IOException("connection lost");
                await tick.ConfigureAwait(false);
                await PublishState(client, ha, ct).ConfigureAwait(false);
            }
        }
        finally
        {
            // A clean goodbye cancels the Last Will, so say "offline" first.
            if (client.IsConnected)
            {
                using var soon = new CancellationTokenSource(TimeSpan.FromSeconds(2));
                try
                {
                    await Publish(client, ha.StatusTopic, HaDiscovery.Offline, true, soon.Token).ConfigureAwait(false);
                    await client.DisconnectAsync(new MqttClientDisconnectOptions(), soon.Token).ConfigureAwait(false);
                }
                catch (Exception) { /* the Last Will covers it */ }
            }
        }
    }

    private Task PublishState(IMqttClient client, HaDiscovery ha, CancellationToken ct) =>
        Publish(client, ha.StateTopic, HaDiscovery.State(os.ReadStats(), os.ReadDrives()), false, ct);

    private static Task Publish(IMqttClient client, string topic, string payload, bool retain, CancellationToken ct) =>
        client.PublishAsync(new MqttApplicationMessageBuilder().WithTopic(topic).WithPayload(payload)
            .WithQualityOfServiceLevel(MqttQualityOfServiceLevel.AtLeastOnce).WithRetainFlag(retain).Build(), ct);

    private void OnCommand(string? text, bool retained)
    {
        // A retained "shutdown" would turn the PC off again every time it starts.
        if (retained) { log?.Invoke("MQTT: ignored a retained command"); return; }
        var b = HaDiscovery.Buttons.FirstOrDefault(x => x.Press == text?.Trim());
        if (b == null) { log?.Invoke("MQTT: ignored an unknown command"); return; }
        if (!settings.AllowPower) { log?.Invoke($"MQTT: {b.Press} refused, power control is off in the tray menu"); return; }
        // A double press on Sleep would put the PC back to sleep right after it wakes.
        var now = Environment.TickCount64;
        if (b.Press == _lastCommand && now - _lastCommandAt < 10_000) { log?.Invoke($"MQTT: ignored a repeated {b.Press}"); return; }
        _lastCommand = b.Press;
        _lastCommandAt = now;
        log?.Invoke($"MQTT: {b.Press} in {b.DelaySec}s");
        try { os.Power(b.Press, b.DelaySec); } catch (Exception e) { log?.Invoke($"MQTT: {b.Press} failed: {e.Message}"); }
    }

    private void Set(MqttStatus s)
    {
        if (Status == s) return;
        Status = s;
        StatusChanged?.Invoke();
    }

    public async ValueTask DisposeAsync() => await StopAsync().ConfigureAwait(false);
}
