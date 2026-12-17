using System.Text.RegularExpressions;

namespace Hearth.Agent.Core;

/** One press: all [Keys] down in order and up again. With a [Wheel], the keys are held while it turns one notch. */
public sealed record KeyPress(IReadOnlyList<ushort> Keys, string? Wheel = null)
{
    /** A letter, digit or symbol that would type something, so not one with Ctrl, Alt or Win. */
    public bool IsPlainTyping => !Keys.Any(k => k is 0x11 or 0x12 or 0x5B) && Keys.Any(k => k is >= 0x30 and <= 0x5A or >= 0xBA and <= 0xDE);
}

/**
 * Reads "Ctrl+Shift+Esc", "F5", "Ctrl+-", "Ctrl+WheelUp", or several presses in a row: "U U".
 * Codes of symbols are where a US keyboard has them, as on a Vietnamese one.
 */
public static partial class KeyCombo
{
    private static readonly Dictionary<string, ushort> Names = new(StringComparer.OrdinalIgnoreCase)
    {
        ["ctrl"] = 0x11, ["control"] = 0x11, ["shift"] = 0x10, ["alt"] = 0x12, ["win"] = 0x5B, ["esc"] = 0x1B, ["escape"] = 0x1B,
        ["enter"] = 0x0D, ["tab"] = 0x09, ["space"] = 0x20, ["backspace"] = 0x08, ["delete"] = 0x2E, ["del"] = 0x2E, ["insert"] = 0x2D,
        ["up"] = 0x26, ["down"] = 0x28, ["left"] = 0x25, ["right"] = 0x27, ["home"] = 0x24, ["end"] = 0x23,
        ["pageup"] = 0x21, ["pagedown"] = 0x22, ["printscreen"] = 0x2C,
        ["volumeup"] = 0xAF, ["volumedown"] = 0xAE, ["mute"] = 0xAD, ["medianext"] = 0xB0, ["mediaprev"] = 0xB1, ["mediaplay"] = 0xB3,
        [";"] = 0xBA, ["="] = 0xBB, ["plus"] = 0xBB, [","] = 0xBC, ["-"] = 0xBD, ["."] = 0xBE, ["/"] = 0xBF, ["`"] = 0xC0,
        ["["] = 0xDB, ["\\"] = 0xDC, ["]"] = 0xDD, ["'"] = 0xDE,
        ["num0"] = 0x60, ["num1"] = 0x61, ["num2"] = 0x62, ["num3"] = 0x63, ["num4"] = 0x64, ["num5"] = 0x65, ["num6"] = 0x66, ["num7"] = 0x67,
        ["num8"] = 0x68, ["num9"] = 0x69, ["nummultiply"] = 0x6A, ["numadd"] = 0x6B, ["numsubtract"] = 0x6D, ["numdecimal"] = 0x6E, ["numdivide"] = 0x6F,
    };
    private static readonly string[] Wheels = ["wheelup", "wheeldown", "wheelleft", "wheelright"];
    private static readonly HashSet<ushort> ExtendedKeys = [0x5B, 0x2E, 0x2D, 0x26, 0x28, 0x25, 0x27, 0x24, 0x23, 0x21, 0x22, 0xAF, 0xAE, 0xAD, 0xB0, 0xB1, 0xB3, 0x6F];

    public static bool IsExtended(ushort vk) => ExtendedKeys.Contains(vk);

    /** The most keys held together in one press, a wheel notch included. */
    public const int MaxKeys = 6;

    /** Throws [ArgumentException] with a text for the tablet when a key isn't known. */
    public static IReadOnlyList<KeyPress> Parse(string combo)
    {
        // "Ctrl + C" is one press, and the last plus of "Ctrl++" is the key itself.
        var text = Around().Replace(combo.Trim(), "+");
        var presses = text.Split(' ', StringSplitOptions.RemoveEmptyEntries).Select(One).ToList();
        if (presses.Count is 0 or > 8) throw new ArgumentException("Phím tắt trống hoặc quá dài");
        return presses;
    }

    private static KeyPress One(string text)
    {
        if (text == "+") text = "plus";
        else if (text.EndsWith("++", StringComparison.Ordinal)) text = text[..^1] + "plus";
        var parts = text.Split('+');
        // Ctrl+Alt+Shift+Win and a key is already five. More is a mistake, or 10 000 key events from one line.
        if (parts.Length > MaxKeys) throw new ArgumentException("Phím tắt có quá nhiều phím cùng lúc");
        var keys = new List<ushort>();
        for (var i = 0; i < parts.Length; i++)
        {
            var part = parts[i];
            if (i == parts.Length - 1 && Wheels.Contains(part.ToLowerInvariant())) return new KeyPress(keys, part.ToLowerInvariant());
            if (Names.TryGetValue(part, out var vk)) keys.Add(vk);
            else if (part.Length == 1 && char.IsAsciiLetterOrDigit(part[0])) keys.Add(char.ToUpperInvariant(part[0]));
            else if (part.Length > 1 && part[0] is 'F' or 'f' && int.TryParse(part[1..], out var f) && f is >= 1 and <= 24) keys.Add((ushort)(0x6F + f));
            else throw new ArgumentException($"Không biết phím '{part}'");
        }
        return new KeyPress(keys);
    }

    [GeneratedRegex(@"\s*\+\s*(?=\S)")] private static partial Regex Around();
}
