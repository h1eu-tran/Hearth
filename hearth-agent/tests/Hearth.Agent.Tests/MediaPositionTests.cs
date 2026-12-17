using Hearth.Agent.Core;

namespace Hearth.Agent.Tests;

public sealed class MediaPositionTests
{
    private static MediaDto Song(int pos, bool playing = true) => new("Song", "Artist", "Brave", playing, pos, 200);

    [Fact]
    public void PlayingOnAsCountedIsNotASeek() =>
        Assert.False(AgentServer.Seeked(Song(10), Song(40), TimeSpan.FromSeconds(30)));

    [Fact]
    public void JumpingAheadIsASeek() =>
        Assert.True(AgentServer.Seeked(Song(10), Song(120), TimeSpan.FromSeconds(30)));

    [Fact]
    public void GoingBackIsASeek() =>
        Assert.True(AgentServer.Seeked(Song(100), Song(5), TimeSpan.FromSeconds(2)));

    [Fact]
    public void PausedStaysPut()
    {
        Assert.False(AgentServer.Seeked(Song(50, playing: false), Song(50, playing: false), TimeSpan.FromMinutes(5)));
        Assert.True(AgentServer.Seeked(Song(50, playing: false), Song(90, playing: false), TimeSpan.FromSeconds(4)));
    }

    [Fact]
    public void TheCountStopsAtTheEnd() =>
        Assert.False(AgentServer.Seeked(Song(190), Song(200), TimeSpan.FromSeconds(60)));

    [Fact]
    public void NoPositionIsNeverASeek() =>
        Assert.False(AgentServer.Seeked(null, Song(10), TimeSpan.FromSeconds(1)));
}

public sealed class MediaArtTests
{
    [Fact]
    public void PngIsToldFromJpeg()
    {
        Assert.Equal("image/png", AgentServer.ImageType([0x89, 0x50, 0x4E, 0x47, 0x0D]));
        Assert.Equal("image/jpeg", AgentServer.ImageType([0xFF, 0xD8, 0xFF, 0xE0]));
    }
}
