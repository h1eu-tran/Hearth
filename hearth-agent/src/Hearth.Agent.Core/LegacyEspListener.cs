using System.Net;
using System.Net.Sockets;
using System.Text;

namespace Hearth.Agent.Core;

/**
 * Optional stand-in for the old PC listener that the ESP8266 sketch talks to. It answers "PING_PC_STATUS" with
 * "PONG" and shuts the PC down on "SHUTDOWN_PC_NOW". That protocol has no password, so anyone on the LAN can
 * send the shutdown word; keep it off unless the old listener is gone and the ESP still needs an answer.
 */
public sealed class LegacyEspListener(IOsBridge os, int port, Action<string>? log = null) : IDisposable
{
    private UdpClient? _udp;
    private CancellationTokenSource? _cts;
    private DateTimeOffset _lastShutdown;

    public void Start()
    {
        _udp = new UdpClient(new IPEndPoint(IPAddress.Any, port));
        _cts = new CancellationTokenSource();
        _ = Task.Run(() => Loop(_cts.Token));
        log?.Invoke($"ESP listener on UDP {port}");
    }

    public int BoundPort => (_udp?.Client.LocalEndPoint as IPEndPoint)?.Port ?? port;

    private async Task Loop(CancellationToken ct)
    {
        var pong = Encoding.ASCII.GetBytes("PONG");
        while (!ct.IsCancellationRequested)
        {
            UdpReceiveResult r;
            try { r = await _udp!.ReceiveAsync(ct); } catch { return; }
            var text = Encoding.ASCII.GetString(r.Buffer).Trim('\0', ' ', '\r', '\n');
            if (text == "PING_PC_STATUS")
            {
                try { await _udp.SendAsync(pong, r.RemoteEndPoint, ct); } catch { }
            }
            else if (text == "SHUTDOWN_PC_NOW" && DateTimeOffset.UtcNow - _lastShutdown > TimeSpan.FromSeconds(30))
            {
                _lastShutdown = DateTimeOffset.UtcNow;
                log?.Invoke($"ESP at {r.RemoteEndPoint.Address} asked to shut down");
                os.Power("shutdown", 5);
            }
        }
    }

    public void Dispose()
    {
        _cts?.Cancel();
        _udp?.Dispose();
    }
}
