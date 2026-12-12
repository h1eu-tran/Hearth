using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;

namespace Hearth.Agent.Core;

public static class PairQr
{
    /** The text inside the QR code the tablet scans: hearth://pair?h=LAN&t=TAILSCALE&p=PORT&c=CODE&s=SHA256&n=NAME */
    public static string Build(string? lanHost, string? tailscaleHost, int port, string code, string certSha256, string name)
    {
        string E(string? v) => Uri.EscapeDataString(v ?? "");
        return $"hearth://pair?h={E(lanHost)}&t={E(tailscaleHost)}&p={port}&c={E(code)}&s={E(certSha256)}&n={E(name)}";
    }

    public static bool IsTailscale(IPAddress a)
    {
        var b = a.GetAddressBytes();
        return a.AddressFamily == AddressFamily.InterNetwork && b[0] == 100 && b[1] >= 64 && b[1] <= 127;
    }

    private static bool IsPrivateLan(IPAddress a)
    {
        var b = a.GetAddressBytes();
        return a.AddressFamily == AddressFamily.InterNetwork && (b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168));
    }

    private static IEnumerable<(NetworkInterface nic, IPAddress ip)> Addresses() =>
        NetworkInterface.GetAllNetworkInterfaces()
            .Where(n => n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback)
            .SelectMany(n => n.GetIPProperties().UnicastAddresses.Select(u => (n, u.Address)));

    /** The PC's home network address: a private IPv4 on an interface with a gateway, skipping VPN and virtual adapters. */
    public static string? LanAddress()
    {
        var all = Addresses().Where(x => IsPrivateLan(x.ip)).ToList();
        bool Virtual(NetworkInterface n) => n.Description.Contains("Virtual", StringComparison.OrdinalIgnoreCase) || n.Description.Contains("Hyper-V", StringComparison.OrdinalIgnoreCase) || n.Name.Contains("vEthernet", StringComparison.OrdinalIgnoreCase);
        return (all.FirstOrDefault(x => !Virtual(x.nic) && x.nic.GetIPProperties().GatewayAddresses.Any(g => !g.Address.Equals(IPAddress.Any))).ip
                ?? all.FirstOrDefault(x => !Virtual(x.nic)).ip ?? all.FirstOrDefault().ip)?.ToString();
    }

    public static string? TailscaleAddress() => Addresses().FirstOrDefault(x => IsTailscale(x.ip)).ip?.ToString();
}
