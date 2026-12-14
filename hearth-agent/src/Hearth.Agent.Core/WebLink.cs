namespace Hearth.Agent.Core;

/** What the tablet may open in the browser. Windows would start a program from a file path or another scheme, so those never get through. */
public static class WebLink
{
    public static Uri? Parse(string? url)
    {
        if (string.IsNullOrWhiteSpace(url) || url.Length > 2000) return null;
        if (!Uri.TryCreate(url.Trim(), UriKind.Absolute, out var link)) return null;
        return (link.Scheme == Uri.UriSchemeHttp || link.Scheme == Uri.UriSchemeHttps) && link.Host.Length > 0 ? link : null;
    }
}
