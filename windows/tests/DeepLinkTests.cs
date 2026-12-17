using MaterialVpn;
using Xunit;

namespace VpnTests;

public class DeepLinkTests
{
    [Theory]
    [InlineData(
        "materialvpn://add-sub?url=https%3A%2F%2Fsub.example.com%2Flist%3Ftoken%3Dabc",
        "https://sub.example.com/list?token=abc")]
    [InlineData(
        "MATERIALVPN://ADD-SUB?url=http%3A%2F%2Fhost%3A2096%2Fs%2Fsub",
        "http://host:2096/s/sub")]
    [InlineData(
        "materialvpn://add-sub?url=https://sub.example.com/list",
        "https://sub.example.com/list")]
    public void ParsesValidLinks(string raw, string expected)
    {
        Assert.True(DeepLink.TryParse(raw, out var url));
        Assert.Equal(expected, url);
    }

    [Fact]
    public void IgnoresNameParameter()
    {
        Assert.True(DeepLink.TryParse(
            "materialvpn://add-sub?url=https%3A%2F%2Fsub.example.com&name=My%2BSub",
            out var url));
        Assert.Equal("https://sub.example.com", url);
    }

    [Theory]
    [InlineData(null)]
    [InlineData("")]
    [InlineData("   ")]
    [InlineData("https://sub.example.com/list")]
    [InlineData("v2rayng://install-sub?url=https%3A%2F%2Fsub.example.com")]
    [InlineData("materialvpn://import?url=https%3A%2F%2Fsub.example.com")]
    [InlineData("materialvpn://add-sub")]
    [InlineData("materialvpn://add-sub?name=only")]
    [InlineData("materialvpn://add-sub?url=vless%3A%2F%2Fuuid%40host%3A443")]
    [InlineData("materialvpn://add-sub?url=ftp://sub.example.com")]
    [InlineData("materialvpn://add-sub?url=")]
    [InlineData("not a link at all")]
    public void RejectsInvalidLinks(string? raw)
    {
        Assert.False(DeepLink.TryParse(raw, out var url));
        Assert.Equal("", url);
    }

    [Fact]
    public void HandoffRoundTripsThroughFile()
    {
        try
        {
            DeepLink.WriteHandoff("https://sub.example.com/handoff");
            Assert.True(DeepLink.TryReadHandoff(out var url));
            Assert.Equal("https://sub.example.com/handoff", url);

            // The handoff file is consumed by the first read.
            Assert.False(DeepLink.TryReadHandoff(out _));
        }
        finally
        {
            DeepLink.ClearHandoff();
        }
    }
}
