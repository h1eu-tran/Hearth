using Hearth.Agent.Core;
using QRCoder;

namespace Hearth.Agent;

/** Shows the pairing QR and the same details as text, for typing them in by hand. Tablets can only pair while this window is open. */
internal sealed class PairWindow : Form
{
    private readonly Pairing _pairing;
    private readonly AgentSettings _settings;
    private readonly string _fingerprint;
    private readonly Func<int> _port;
    private readonly PictureBox _qr = new() { SizeMode = PictureBoxSizeMode.Zoom, Width = 300, Height = 300, BackColor = Color.White };
    private readonly Label _details = new() { AutoSize = true, Font = new Font("Consolas", 10f), ForeColor = Color.Gainsboro };
    private readonly System.Windows.Forms.Timer _timer = new() { Interval = 5000 };
    private string _shownCode = "";

    public PairWindow(Pairing pairing, AgentSettings settings, string fingerprint, Func<int> port)
    {
        _pairing = pairing;
        _settings = settings;
        _fingerprint = fingerprint;
        _port = port;
        Text = "Hearth Agent · Ghép tablet";
        BackColor = Color.FromArgb(0x0a, 0x0e, 0x13);
        ForeColor = Color.White;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;
        AutoSize = true;
        AutoSizeMode = AutoSizeMode.GrowAndShrink;
        Padding = new Padding(20);

        var title = new Label
        {
            Text = "Trên tablet: Tablet → Kết nối → Quét mã QR",
            AutoSize = true,
            Font = new Font("Segoe UI", 12f, FontStyle.Bold),
            ForeColor = Color.FromArgb(0x8e, 0xe6, 0xb5),
        };
        var note = new Label
        {
            Text = "Chỉ ghép được khi cửa sổ này đang mở. Mã hết hạn sau 10 phút và đổi sau mỗi lần ghép xong.\nTablet và PC cần cùng mạng Wi-Fi, hoặc cùng mạng Tailscale.",
            AutoSize = true,
            ForeColor = Color.Silver,
        };
        var newCode = new Button { Text = "Tạo mã mới", AutoSize = true, ForeColor = Color.Black, BackColor = Color.FromArgb(0x8e, 0xe6, 0xb5), FlatStyle = FlatStyle.Flat };
        newCode.Click += (_, _) => _pairing.Open();

        var layout = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, WrapContents = false };
        layout.Controls.AddRange([title, _qr, _details, note, newCode]);
        Controls.Add(layout);

        _pairing.Open();
        _pairing.Changed += OnChanged;
        _timer.Tick += (_, _) => Render();
        _timer.Start();
        Render();
    }

    private void OnChanged()
    {
        // A tablet pairs on another thread, and the window may close at that very moment.
        try { if (IsHandleCreated) BeginInvoke(Render); } catch (InvalidOperationException) { }
    }

    private void Render()
    {
        var code = _pairing.Code;
        if (code == null)
        {
            _qr.Image?.Dispose();
            _qr.Image = null;
            _details.Text = "Mã đã hết hạn.\nBấm \"Tạo mã mới\" để ghép tiếp.";
            return;
        }
        var lan = PairQr.LanAddress();
        var ts = _settings.TailscaleHost ?? PairQr.TailscaleAddress();
        var text = PairQr.Build(lan, ts, _port(), code, _fingerprint, Environment.MachineName);
        if (code != _shownCode || _qr.Image == null)
        {
            using var gen = new QRCodeGenerator();
            using var data = gen.CreateQrCode(text, QRCodeGenerator.ECCLevel.M);
            var png = new PngByteQRCode(data).GetGraphic(10);
            var old = _qr.Image;
            _qr.Image = Image.FromStream(new MemoryStream(png));
            old?.Dispose();
            _shownCode = code;
        }
        _details.Text =
            $"Mã ghép:     {code[..3]} {code[3..]}\n" +
            $"IP mạng nhà: {lan ?? "(không thấy)"}\n" +
            $"Tailscale:   {ts ?? "(chưa bật)"}\n" +
            $"Cổng:        {_port()}\n" +
            $"SHA-256:     {_fingerprint[..32]}\n" +
            $"             {_fingerprint[32..]}";
    }

    protected override void OnFormClosed(FormClosedEventArgs e)
    {
        _pairing.Changed -= OnChanged;
        _pairing.Close();
        _timer.Dispose();
        _qr.Image?.Dispose();
        base.OnFormClosed(e);
    }
}
