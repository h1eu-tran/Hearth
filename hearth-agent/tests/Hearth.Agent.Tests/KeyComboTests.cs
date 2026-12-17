using System.Runtime.CompilerServices;
using System.Text.Json;
using Hearth.Agent.Core;

namespace Hearth.Agent.Tests;

public class KeyComboTests
{
    private static int[] Keys(string combo) => [.. Assert.Single(KeyCombo.Parse(combo)).Keys.Select(k => (int)k)];

    [Fact]
    public void Reads_combos()
    {
        Assert.Equal([0x11, 0x10, 0x1B], Keys("Ctrl+Shift+Esc"));
        Assert.Equal([0x11, 0x43], Keys("Ctrl + c"));
        Assert.Equal([0x11, 0xBB], Keys("Ctrl++"));
        Assert.Equal([0x11, 0xBD], Keys("Ctrl+-"));
        Assert.Equal([0xDC], Keys("\\"));
        Assert.Equal([0x74], Keys("F5"));
        Assert.Equal([0x46], Keys("F"));
        Assert.Equal(2, KeyCombo.Parse("U U").Count);
        Assert.Equal("wheelup", Assert.Single(KeyCombo.Parse("Ctrl+WheelUp")).Wheel);
        Assert.Equal([0x11], Keys("Ctrl+WheelUp"));
        foreach (var plain in new[] { "W", "]", "Shift+]", "1" }) Assert.True(KeyCombo.Parse(plain)[0].IsPlainTyping, plain);
        foreach (var other in new[] { "Ctrl+W", "Alt+[", "Win+D", "Space", "PageUp", "F5" }) Assert.False(KeyCombo.Parse(other)[0].IsPlainTyping, other);
        foreach (var bad in new[] { "", " ", "Ctrl+Nope", "Ctrl+", "WheelUp+A", "é", "A B C D E F G H I" }) Assert.Throws<ArgumentException>(() => KeyCombo.Parse(bad));
    }

    /** The tablet's own list, so it can't hold a key that the agent turns down. */
    [Fact]
    public void Every_shortcut_of_the_tablet_can_be_sent()
    {
        var file = Path.Combine(Path.GetDirectoryName(Here())!, "../../../hearth-app/core/model/src/main/resources/key-decks.json");
        using var doc = JsonDocument.Parse(File.ReadAllText(file));
        var combos = new List<string>();
        foreach (var deck in doc.RootElement.EnumerateArray())
        {
            foreach (var group in deck.GetProperty("groups").EnumerateArray()) combos.AddRange(group.GetProperty("keys").EnumerateArray().Select(k => k.GetProperty("combo").GetString()!));
            foreach (var knob in deck.GetProperty("knobs").EnumerateArray())
                combos.AddRange(new[] { "up", "down", "fastUp", "fastDown", "press" }.Where(n => knob.TryGetProperty(n, out _)).Select(n => knob.GetProperty(n).GetString()!));
        }
        foreach (var deck in doc.RootElement.EnumerateArray().Where(d => d.TryGetProperty("pads", out _)))
            foreach (var pad in deck.GetProperty("pads").EnumerateArray())
                combos.AddRange(new[] { "zoomIn", "zoomOut", "fit", "right", "left", "fastRight", "fastLeft", "hold" }.Where(n => pad.TryGetProperty(n, out _)).Select(n => pad.GetProperty(n).GetString()!));
        Assert.True(combos.Count > 120);
        foreach (var c in combos) KeyCombo.Parse(c);
    }

    [Fact]
    public void A_press_with_too_many_keys_is_refused()
    {
        Assert.Equal(6, KeyCombo.Parse("Ctrl+Alt+Shift+Win+K+WheelUp")[0].Keys.Count + 1);
        Assert.Throws<ArgumentException>(() => KeyCombo.Parse(string.Concat(Enumerable.Repeat("Ctrl+", 5000)) + "A"));
        Assert.Throws<ArgumentException>(() => KeyCombo.Parse("Ctrl+Alt+Shift+Win+K+L+M"));
    }

    private static string Here([CallerFilePath] string path = "") => path;
}
