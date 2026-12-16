using System.Collections.Concurrent;
using System.Net;
using System.Net.Sockets;
using System.Text.Json;
using Hearth.Agent.Core;
using MQTTnet;
using MQTTnet.Client;
using MQTTnet.Protocol;
using MQTTnet.Server;

namespace Hearth.Agent.Tests;

public sealed class HaDiscoveryTests
{
    private static readonly DriveDto[] Drives = [new("C", 500, 200), new("D", 1000, 250.04)];
    private readonly HaDiscovery _ha = new("DESKTOP-Hiếu 1", "Windows 11", "0.1.0");

    [Fact]
    public void Everything_belongs_to_one_device_with_its_own_id()
    {
        var configs = _ha.Configs(Drives);
        Assert.Equal(3 + 2 * 2 + 4, configs.Count);
        var ids = new HashSet<string>();
        foreach (var (topic, payload) in configs)
        {
            Assert.Matches("^homeassistant/(sensor|button)/[a-z0-9_]+/[a-z_]+/config$", topic);
            var o = JsonDocument.Parse(payload).RootElement;
            Assert.True(ids.Add(o.GetProperty("unique_id").GetString()!));
            Assert.Equal(_ha.Id, o.GetProperty("device").GetProperty("identifiers")[0].GetString());
            Assert.Equal(_ha.StatusTopic, o.GetProperty("availability_topic").GetString());
        }
    }

    [Fact]
    public void State_has_a_value_for_every_sensor()
    {
        var state = JsonDocument.Parse(HaDiscovery.State(new FakeOsBridge().ReadStats(), Drives)).RootElement;
        Assert.Equal(23.5, state.GetProperty("cpu").GetDouble());
        Assert.Equal(28.7, state.GetProperty("ram").GetDouble(), 1);
        Assert.Equal(1, state.GetProperty("uptime").GetDouble());
        Assert.Equal(60, state.GetProperty("disk_c_used").GetDouble());
        Assert.Equal(250, state.GetProperty("disk_d_free").GetDouble());
        foreach (var (topic, _) in _ha.Configs(Drives).Where(c => c.Topic.Contains("/sensor/")))
            Assert.True(state.TryGetProperty(topic.Split('/')[3], out _), topic);
    }

    [Fact]
    public void A_password_survives_saving_and_is_read_again()
    {
        var path = Path.Combine(Path.GetTempPath(), $"hearth-{Guid.NewGuid():N}.json");
        try
        {
            var s = new AgentSettings();
            Assert.False(s.Mqtt.IsSetUp);
            s.Mqtt.Password = "test-only";
            Assert.False(s.Mqtt.IsSetUp, "no address yet");
            s.Mqtt.Host = "broker.lan";
            s.Save(path);
            Assert.True(AgentSettings.ReadMqtt(path).IsSetUp);
            // Someone types a password while the agent still holds the old settings in memory.
            var running = new AgentSettings { AllowInput = false };
            running.SaveKeepingMqtt(path);
            Assert.Equal("test-only", AgentSettings.Load(path).Mqtt.Password);
            Assert.False(AgentSettings.Load(path).AllowInput);
            File.WriteAllText(path, "{ \"port\": 7710 }");
            Assert.Equal("homeassistant", AgentSettings.ReadMqtt(path).DiscoveryPrefix);

            // A typing mistake: no defaults, and the file stays as it was typed.
            const string broken = "{ \"allowPower\": false, \"mqtt\": { \"password\": \"a\\q\" } }";
            File.WriteAllText(path, broken);
            Assert.ThrowsAny<JsonException>(() => AgentSettings.Load(path));
            Assert.False(running.SaveKeepingMqtt(path));
            Assert.Equal(broken, File.ReadAllText(path));
        }
        finally { File.Delete(path); }
    }
}

/** The link against a real broker running inside the test. */
public sealed class MqttLinkTests : IAsyncLifetime
{
    private const string Password = "test-only";
    private readonly FakeOsBridge _os = new();
    private readonly AgentSettings _settings = new();
    private readonly ConcurrentDictionary<string, string> _seen = new();
    private readonly ConcurrentQueue<string> _log = new();
    private readonly int _port = FreePort();
    private MqttServer _broker = null!;
    private IMqttClient _watcher = null!;
    private MqttLink _link = null!;
    private static string Topic(string end) => $"hearth/hearth_fake_pc/{end}";

    public async Task InitializeAsync()
    {
        _settings.Mqtt = new MqttSettings { Host = "127.0.0.1", Port = _port, Password = Password };
        _broker = await StartBroker();
        _watcher = await Watch();
        _link = new MqttLink(_settings, _os, _log.Enqueue, TimeSpan.FromMilliseconds(100));
    }

    public async Task DisposeAsync()
    {
        await _link.DisposeAsync();
        _watcher.Dispose();
        await _broker.StopAsync();
        _broker.Dispose();
    }

    private static int FreePort()
    {
        var l = new TcpListener(IPAddress.Loopback, 0);
        l.Start();
        var p = ((IPEndPoint)l.LocalEndpoint).Port;
        l.Stop();
        return p;
    }

    private async Task<MqttServer> StartBroker()
    {
        var b = new MqttFactory().CreateMqttServer(new MqttServerOptionsBuilder().WithDefaultEndpoint().WithDefaultEndpointPort(_port).Build());
        b.ValidatingConnectionAsync += e =>
        {
            if (e.UserName != "mqtt-agent" || e.Password != Password) e.ReasonCode = MqttConnectReasonCode.BadUserNameOrPassword;
            return Task.CompletedTask;
        };
        await b.StartAsync();
        return b;
    }

    private async Task<IMqttClient> Watch()
    {
        var c = new MqttFactory().CreateMqttClient();
        c.ApplicationMessageReceivedAsync += e => { _seen[e.ApplicationMessage.Topic] = e.ApplicationMessage.ConvertPayloadToString(); return Task.CompletedTask; };
        await c.ConnectAsync(new MqttClientOptionsBuilder().WithTcpServer("127.0.0.1", _port).WithCredentials("mqtt-agent", Password).WithClientId("watcher").Build());
        await c.SubscribeAsync("#", MqttQualityOfServiceLevel.AtLeastOnce);
        return c;
    }

    private Task Press(string command, bool retain = false) =>
        _watcher.PublishAsync(new MqttApplicationMessageBuilder().WithTopic(Topic("command")).WithPayload(command).WithRetainFlag(retain).WithQualityOfServiceLevel(MqttQualityOfServiceLevel.AtLeastOnce).Build());

    private static async Task Until(Func<bool> ok, string what)
    {
        for (var i = 0; i < 200; i++) { if (ok()) return; await Task.Delay(50); }
        Assert.Fail("Never happened: " + what);
    }

    private bool IsStatus(string s) => _seen.TryGetValue(Topic("status"), out var v) && v == s;

    [Fact]
    public async Task Announces_itself_sends_numbers_and_runs_buttons()
    {
        await _link.StartAsync();
        await Until(() => IsStatus("online"), "online");
        Assert.True(_seen.ContainsKey("homeassistant/button/hearth_fake_pc/shutdown/config"));
        Assert.Contains("\"cpu\":23.5", _seen[Topic("state")]);
        foreach (var b in new[] { "lock", "sleep", "sleep", "restart", "shutdown" }) await Press(b);
        await Until(() => _os.Calls.Count == 4, "four commands");
        Assert.Equal(new[] { "power lock 0", "power sleep 2", "power restart 5", "power shutdown 5" }, _os.Calls);
        await _link.StopAsync();
        await Until(() => IsStatus("offline"), "offline after a clean stop");
    }

    [Fact]
    public async Task Refuses_unknown_retained_and_switched_off_commands()
    {
        // Left on the broker before the PC starts.
        await Press("shutdown", retain: true);
        await _link.StartAsync();
        await Until(() => _log.Any(l => l.Contains("retained")), "retained command seen");
        await Press("format c:");
        await Until(() => _log.Any(l => l.Contains("unknown")), "unknown command seen");
        _settings.AllowPower = false;
        await Press("lock");
        await Until(() => _log.Any(l => l.Contains("refused")), "refused");
        Assert.Empty(_os.Calls);
    }

    [Fact]
    public async Task The_broker_says_offline_when_the_pc_vanishes()
    {
        await _link.StartAsync();
        await Until(() => IsStatus("online"), "online");
        // Cut from the broker's side, without a goodbye, the way a power cut looks. The new password keeps it away.
        _settings.Mqtt.Password = "changed";
        foreach (var c in await _broker.GetClientsAsync()) if (c.Id == "hearth_fake_pc") await c.DisconnectAsync();
        await Until(() => IsStatus("offline"), "Last Will");
    }

    [Fact]
    public async Task Comes_back_by_itself_after_the_broker_was_gone()
    {
        await _link.StartAsync();
        await Until(() => _link.Status == MqttStatus.Connected, "first connection");
        await _broker.StopAsync();
        _broker.Dispose();
        await Until(() => _link.Status != MqttStatus.Connected, "noticed the loss");
        _broker = await StartBroker();
        await Until(() => _link.Status == MqttStatus.Connected, "second connection");
    }

    [Fact]
    public async Task A_wrong_password_is_never_logged_and_no_password_means_off()
    {
        _settings.Mqtt.Password = "very-wrong";
        await _link.StartAsync();
        await Until(() => !_log.IsEmpty, "failure logged");
        Assert.DoesNotContain(_log, l => l.Contains("very-wrong"));
        Assert.NotEqual(MqttStatus.Connected, _link.Status);
        _settings.Mqtt.Password = "";
        await _link.StartAsync();
        Assert.Equal(MqttStatus.NotSetUp, _link.Status);
    }
}
