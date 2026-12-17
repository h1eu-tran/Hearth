using Hearth.Agent.Core;
using Microsoft.Win32;

namespace Hearth.Agent;

/** Lives in the system tray: starts the API server and offers pairing, settings and quit. */
internal sealed class TrayApp : ApplicationContext
{
    private const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private readonly AgentSettings _settings;
    private readonly Action _save;
    private readonly NotifyIcon _icon;
    private readonly WindowsBridge _os;
    private readonly Pairing _pairing;
    private readonly AgentServer _server;
    private readonly string _fingerprint;
    private LegacyEspListener? _legacy;
    private PairWindow? _pairWindow;
    private readonly ToolStripMenuItem _status = new("Đang khởi động…") { Enabled = false };
    private readonly ToolStripMenuItem _mqttStatus = new("Home Assistant: …") { Enabled = false };
    private readonly ToolStripMenuItem _timer = new() { Visible = false };
    private readonly MqttLink _mqtt;
    private readonly Updater _updates;
    private readonly ToolStripMenuItem _update = new("Kiểm tra bản mới");
    private string? _toldAbout;
    private ToolStripMenuItem? _startItem;
    private volatile bool _quitting;
    private readonly ToolStripMenuItem _devices = new("Tablet đã ghép");
    /** A hidden control whose handle lets background threads post work to the UI thread. */
    private readonly Control _ui = new();

    public TrayApp(AgentSettings settings, Action save, bool showPairing, string? updated = null, bool updateFailed = false)
    {
        _settings = settings;
        _save = save;
        _ = _ui.Handle;
        _os = new WindowsBridge(Program.Log);
        _pairing = new Pairing(settings, save, log: Program.Log);
        var cert = CertStore.LoadOrCreate();
        _fingerprint = CertStore.Fingerprint(cert);
        _server = new AgentServer(settings, _pairing, _os, cert, Program.Log) { Updates = _updates = SelfUpdate.Create(() => _ui.InvokeAsync(_ => new ValueTask(QuitAsync()))) };
        _mqtt = new MqttLink(settings, _os, Program.Log);

        _icon = new NotifyIcon
        {
            Icon = MakeIcon(),
            Text = "Hearth Agent",
            Visible = true,
            ContextMenuStrip = BuildMenu(),
        };
        _icon.DoubleClick += (_, _) => ShowPairing();
        _pairing.Changed += () => _ui.BeginInvoke(RefreshDevices);
        _pairing.Paired += d => _ui.BeginInvoke(() => ShowPaired(d));
        _pairing.Guessing += from => _ui.BeginInvoke(() => _icon.ShowBalloonTip(10_000, "Hearth Agent",
            $"Có máy trong mạng nhập sai mã ghép nối nhiều lần (lần cuối từ {from}). Mã đã được đổi, ghép nối tạm dừng 1 phút. Nếu không phải bạn, hãy đóng cửa sổ ghép nối.", ToolTipIcon.Warning));
        _server.Timer.Changed += () => _ui.BeginInvoke(RefreshTimer);
        _server.ClientsChanged += () => _ui.BeginInvoke(RefreshStatus);

        _mqtt.StatusChanged += () => _ui.BeginInvoke(RefreshMqtt);
        SystemEvents.PowerModeChanged += OnPowerMode;
        _updates.Changed += () => _ui.BeginInvoke(RefreshUpdate);
        RefreshUpdate();

        _ = StartAsync(showPairing, updated);
        if (updateFailed) _icon.ShowBalloonTip(8000, "Hearth Agent", $"Bản mới không chạy được nên đã quay lại bản {AgentServer.Version}. Chi tiết trong file log.", ToolTipIcon.Warning);
        _ = WatchUpdatesAsync();
        StartMqtt();
    }

    private async Task StartAsync(bool showPairing, string? updated)
    {
        try
        {
            await _server.StartAsync();
            Program.Log($"Listening on port {_server.Port}");
            // Only now: an update that can't open its port is taken back.
            if (updated != null)
            {
                SelfUpdate.Signal(updated);
                _ui.BeginInvoke(() => _icon.ShowBalloonTip(6000, "Hearth Agent", $"Đã cập nhật lên bản {AgentServer.Version}.", ToolTipIcon.Info));
            }
            SelfUpdate.CleanUp();
        }
        catch (Exception e)
        {
            Program.Log($"Server failed: {e}");
            _ui.BeginInvoke(() => _icon.ShowBalloonTip(8000, "Hearth Agent", $"Không mở được cổng {_settings.Port}. Có thể một chương trình khác đang dùng cổng này. Chi tiết trong file log.", ToolTipIcon.Error));
        }
        if (_settings.LegacyEspListener) StartLegacy();
        _ui.BeginInvoke(() =>
        {
            RefreshStatus();
            RefreshDevices();
            if (showPairing) ShowPairing();
        });
    }

    private void StartMqtt()
    {
        if (_settings.Mqtt.IsSetUp && !_settings.StartWithWindowsSet)
        {
            // Home Assistant should see this PC after every boot. Done once, so unticking it later sticks.
            _settings.StartWithWindowsSet = true;
            _save();
            SetStartWithWindows(true);
            if (_startItem != null) _startItem.Checked = true;
        }
        RefreshMqtt();
        _ = Task.Run(() => _mqtt.StartAsync());
    }

    /** Reads the MQTT part of agent.json again, so a new password works without restarting the agent. */
    private void ReloadMqtt()
    {
        try { _settings.Mqtt = AgentSettings.ReadMqtt(Program.SettingsPath); }
        catch (Exception e) when (AgentSettings.IsUnreadable(e))
        {
            Program.Log($"agent.json can't be read: {e.GetType().Name}");
            MessageBox.Show("Không đọc được agent.json. Kiểm tra dấu phẩy và dấu ngoặc kép rồi thử lại.", "Hearth Agent");
            return;
        }
        if (!_settings.Mqtt.IsSetUp) MessageBox.Show("Chưa có địa chỉ hoặc mật khẩu MQTT. Điền vào \"host\" và \"password\" trong phần \"mqtt\" của agent.json, lưu lại rồi chọn mục này lần nữa.", "Hearth Agent");
        // Only the MQTT part is taken from the file. This puts back the rest, such as a tablet unpaired while the file was open in an editor.
        _save();
        StartMqtt();
    }

    /** Says "offline" before the PC sleeps, and comes back as soon as it wakes. */
    private void OnPowerMode(object sender, PowerModeChangedEventArgs e)
    {
        if (e.Mode == PowerModes.Suspend)
        {
            Task.Run(() => _mqtt.StopAsync()).Wait(TimeSpan.FromSeconds(3));
            // Windows doesn't report a wake that nobody is at the PC for, such as Wake-on-LAN. This runs once the PC is awake again.
            _ = Task.Run(async () => { await Task.Delay(TimeSpan.FromSeconds(10)); if (!_quitting) await _mqtt.StartAsync(); });
        }
        else if (e.Mode == PowerModes.Resume) _ = Task.Run(() => _mqtt.StartAsync());
    }

    private async Task WatchUpdatesAsync()
    {
        await Task.Delay(TimeSpan.FromMinutes(1));
        while (!_quitting)
        {
            if (_settings.CheckUpdates) await _updates.CheckAsync();
            await Task.Delay(TimeSpan.FromHours(6));
        }
    }

    private void RefreshUpdate()
    {
        var s = _updates.State;
        _update.Enabled = s.Phase is "idle" or "failed";
        _update.Text = s.Phase switch
        {
            "checking" => "Đang kiểm tra bản mới…",
            "downloading" => $"Đang tải bản {s.Available}…",
            "installing" => "Đang cập nhật…",
            _ when s.Available != null => $"Cập nhật lên bản {s.Available}",
            _ => $"Kiểm tra bản mới (đang dùng {s.Version})",
        };
        if (s.Available == null || s.Phase != "idle" || _toldAbout == s.Available) return;
        _toldAbout = s.Available;
        _icon.ShowBalloonTip(8000, "Hearth Agent", $"Có bản mới {s.Available}. Bấm chuột phải biểu tượng Hearth để cập nhật.", ToolTipIcon.Info);
    }

    private async Task UpdateClickedAsync()
    {
        var had = _updates.State.Available != null;
        if (had && _updates.State.CanInstall) await _updates.InstallAsync(); else await _updates.CheckAsync();
        var s = _updates.State;
        if (s.Error != null) _icon.ShowBalloonTip(8000, "Hearth Agent", s.Error + ".", ToolTipIcon.Warning);
        else if (s.Available == null) _icon.ShowBalloonTip(5000, "Hearth Agent", $"Bạn đang dùng bản mới nhất ({s.Version}).", ToolTipIcon.Info);
        else if (!s.CanInstall) _icon.ShowBalloonTip(5000, "Hearth Agent", $"Có bản {s.Available}, nhưng bản tự build này không tự cập nhật được.", ToolTipIcon.Info);
    }

    private void RefreshMqtt() => _mqttStatus.Text = "Home Assistant: " + _mqtt.Status switch
    {
        MqttStatus.Connected => "đã kết nối",
        MqttStatus.Connecting => "đang kết nối",
        MqttStatus.NotSetUp => "chưa cài MQTT",
        _ => "mất kết nối, sẽ tự thử lại",
    };

    private ContextMenuStrip BuildMenu()
    {
        var m = new ContextMenuStrip();
        m.Items.Add(_status);
        m.Items.Add(_mqttStatus);
        _timer.Click += (_, _) => _server.Timer.Cancel();
        m.Items.Add(_timer);
        m.Items.Add(new ToolStripSeparator());
        m.Items.Add("Ghép tablet (mã QR)…", null, (_, _) => ShowPairing());
        m.Items.Add(_devices);
        m.Items.Add(new ToolStripSeparator());
        m.Items.Add(Check("Cho xem trước màn hình", () => _settings.AllowScreenPreview, v => _settings.AllowScreenPreview = v));
        m.Items.Add(Check("Cho tắt máy / khởi động lại", () => _settings.AllowPower, v => _settings.AllowPower = v));
        m.Items.Add(Check("Cho điều khiển chuột và bàn phím", () => _settings.AllowInput, v => _settings.AllowInput = v));
        m.Items.Add(Check("Cho mở và đóng app", () => _settings.AllowApps, v => _settings.AllowApps = v));
        m.Items.Add(Check("Trả lời ESP cũ (UDP 49999)", () => _settings.LegacyEspListener, v =>
        {
            _settings.LegacyEspListener = v;
            if (v) StartLegacy(); else { _legacy?.Dispose(); _legacy = null; }
        }));
        m.Items.Add(_startItem = Check("Chạy cùng Windows", StartsWithWindows, SetStartWithWindows, save: false));
        m.Items.Add(new ToolStripSeparator());
        _update.Click += async (_, _) => await UpdateClickedAsync();
        m.Items.Add(_update);
        m.Items.Add(Check("Tự kiểm tra bản mới", () => _settings.CheckUpdates, v => _settings.CheckUpdates = v));
        m.Items.Add(new ToolStripSeparator());
        m.Items.Add("Đọc lại cài đặt MQTT", null, (_, _) => ReloadMqtt());
        m.Items.Add("Mở thư mục cài đặt", null, (_, _) => System.Diagnostics.Process.Start("explorer.exe", Program.AppData));
        m.Items.Add("Mở file log", null, (_, _) => { if (File.Exists(Program.LogPath)) System.Diagnostics.Process.Start("notepad.exe", Program.LogPath); });
        m.Items.Add("Thoát", null, async (_, _) => await QuitAsync());
        return m;
    }

    private ToolStripMenuItem Check(string text, Func<bool> get, Action<bool> set, bool save = true)
    {
        var item = new ToolStripMenuItem(text) { Checked = get(), CheckOnClick = true };
        item.CheckedChanged += (_, _) =>
        {
            set(item.Checked);
            if (save) _save();
        };
        return item;
    }

    private void StartLegacy()
    {
        try
        {
            _legacy?.Dispose();
            _legacy = new LegacyEspListener(_os, _settings.LegacyEspPort, Program.Log);
            _legacy.Start();
        }
        catch (Exception e)
        {
            Program.Log($"Legacy ESP listener failed: {e.Message}");
            _icon.ShowBalloonTip(8000, "Hearth Agent", $"Không mở được UDP {_settings.LegacyEspPort}. Có thể chương trình nghe cũ vẫn đang chạy.", ToolTipIcon.Warning);
        }
    }

    private void RefreshStatus()
    {
        var n = _server.ConnectedClients;
        _status.Text = _server.Port == 0 ? "Chưa mở được cổng" : $"Đang chạy · cổng {_server.Port} · {n} tablet đang kết nối";
        _icon.Text = $"Hearth Agent · {n} tablet";
    }

    /** Whoever is at the PC sees the timer and can call it off. */
    private void RefreshTimer()
    {
        var at = _server.Timer.At;
        _timer.Visible = at != null;
        if (at == null) return;
        _timer.Text = $"Máy sẽ tắt lúc {at.Value.LocalDateTime:HH:mm} · bấm để hủy";
        _icon.ShowBalloonTip(6000, "Hearth Agent", $"Máy sẽ tắt lúc {at.Value.LocalDateTime:HH:mm}. Muốn hủy thì bấm chuột phải vào biểu tượng Hearth.", ToolTipIcon.Info);
    }

    private void RefreshDevices()
    {
        _devices.DropDownItems.Clear();
        if (_settings.Devices.Count == 0) { _devices.DropDownItems.Add(new ToolStripMenuItem("Chưa có") { Enabled = false }); return; }
        foreach (var d in _settings.Devices.ToList())
        {
            var item = new ToolStripMenuItem($"{d.Name} · {d.PairedAt.LocalDateTime:dd/MM/yyyy}");
            item.DropDownItems.Add("Gỡ ghép", null, (_, _) =>
            {
                if (MessageBox.Show($"Gỡ ghép {d.Name}? Tablet này sẽ phải ghép lại.", "Hearth Agent", MessageBoxButtons.YesNo) == DialogResult.Yes)
                    _pairing.Forget(d.TokenSha256);
            });
            _devices.DropDownItems.Add(item);
        }
    }

    /** Whoever is at the PC finds out about every new tablet, also one they didn't pair. */
    private void ShowPaired(PairedDevice d) =>
        _icon.ShowBalloonTip(10_000, "Hearth Agent", $"Vừa ghép thiết bị mới: {d.Name}. Không phải do bạn ghép? Bấm chuột phải biểu tượng Hearth → Tablet đã ghép → Gỡ ghép.", ToolTipIcon.Info);

    private void ShowPairing()
    {
        if (_pairWindow is { IsDisposed: false })
        {
            if (_pairing.Code == null) _pairing.Open();
            _pairWindow.Activate();
            return;
        }
        _pairWindow = new PairWindow(_pairing, _settings, _fingerprint, () => _server.Port == 0 ? _settings.Port : _server.Port);
        _pairWindow.Show();
    }

    private static bool StartsWithWindows()
    {
        using var k = Registry.CurrentUser.OpenSubKey(RunKey);
        return k?.GetValue("HearthAgent") is string;
    }

    private static void SetStartWithWindows(bool on)
    {
        using var k = Registry.CurrentUser.CreateSubKey(RunKey);
        if (on) k.SetValue("HearthAgent", $"\"{Environment.ProcessPath}\" --background");
        else k.DeleteValue("HearthAgent", false);
    }

    private async Task QuitAsync()
    {
        _icon.Visible = false;
        _legacy?.Dispose();
        _quitting = true;
        SystemEvents.PowerModeChanged -= OnPowerMode;
        await _mqtt.StopAsync();
        await _server.DisposeAsync();
        _os.Dispose();
        ExitThread();
    }

    /** A small mint circle drawn at runtime, so the repo needs no .ico file. */
    private static Icon MakeIcon()
    {
        using var bmp = new Bitmap(32, 32);
        using (var g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
            g.Clear(Color.Transparent);
            using var bg = new SolidBrush(Color.FromArgb(0x0a, 0x0e, 0x13));
            g.FillEllipse(bg, 1, 1, 30, 30);
            using var mint = new SolidBrush(Color.FromArgb(0x8e, 0xe6, 0xb5));
            g.FillEllipse(mint, 9, 9, 14, 14);
        }
        return Icon.FromHandle(bmp.GetHicon());
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) { _icon.Dispose(); _ui.Dispose(); _legacy?.Dispose(); _os.Dispose(); }
        base.Dispose(disposing);
    }
}
