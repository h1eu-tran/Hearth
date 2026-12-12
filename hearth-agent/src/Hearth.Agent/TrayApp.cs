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
    private readonly ToolStripMenuItem _devices = new("Tablet đã ghép");
    /** A hidden control whose handle lets background threads post work to the UI thread. */
    private readonly Control _ui = new();

    public TrayApp(AgentSettings settings, Action save, bool showPairing)
    {
        _settings = settings;
        _save = save;
        _ = _ui.Handle;
        _os = new WindowsBridge(Program.Log);
        _pairing = new Pairing(settings, save);
        var cert = CertStore.LoadOrCreate();
        _fingerprint = CertStore.Fingerprint(cert);
        _server = new AgentServer(settings, _pairing, _os, cert, Program.Log);

        _icon = new NotifyIcon
        {
            Icon = MakeIcon(),
            Text = "Hearth Agent",
            Visible = true,
            ContextMenuStrip = BuildMenu(),
        };
        _icon.DoubleClick += (_, _) => ShowPairing();
        _pairing.Changed += () => _ui.BeginInvoke(RefreshDevices);
        _server.ClientsChanged += () => _ui.BeginInvoke(RefreshStatus);

        _ = StartAsync(showPairing);
    }

    private async Task StartAsync(bool showPairing)
    {
        try
        {
            await _server.StartAsync();
            Program.Log($"Listening on port {_server.Port}");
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

    private ContextMenuStrip BuildMenu()
    {
        var m = new ContextMenuStrip();
        m.Items.Add(_status);
        m.Items.Add(new ToolStripSeparator());
        m.Items.Add("Ghép tablet (mã QR)…", null, (_, _) => ShowPairing());
        m.Items.Add(_devices);
        m.Items.Add(new ToolStripSeparator());
        m.Items.Add(Check("Cho xem trước màn hình", () => _settings.AllowScreenPreview, v => _settings.AllowScreenPreview = v));
        m.Items.Add(Check("Cho tắt máy / khởi động lại", () => _settings.AllowPower, v => _settings.AllowPower = v));
        m.Items.Add(Check("Cho điều khiển chuột và bàn phím", () => _settings.AllowInput, v => _settings.AllowInput = v));
        m.Items.Add(Check("Trả lời ESP cũ (UDP 49999)", () => _settings.LegacyEspListener, v =>
        {
            _settings.LegacyEspListener = v;
            if (v) StartLegacy(); else { _legacy?.Dispose(); _legacy = null; }
        }));
        m.Items.Add(Check("Chạy cùng Windows", StartsWithWindows, SetStartWithWindows, save: false));
        m.Items.Add(new ToolStripSeparator());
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

    private void ShowPairing()
    {
        if (_pairWindow is { IsDisposed: false }) { _pairWindow.Activate(); return; }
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
        if (on) k.SetValue("HearthAgent", $"\"{Environment.ProcessPath}\"");
        else k.DeleteValue("HearthAgent", false);
    }

    private async Task QuitAsync()
    {
        _icon.Visible = false;
        _legacy?.Dispose();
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
