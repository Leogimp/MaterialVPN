using VpnCore;
using Xunit;

namespace VpnTests;

public class ProtelemetryInputValidatorTests
{
    [Theory]
    [InlineData("https://telem.localcon.space")]
    [InlineData("https://telem.localcon.space:4318")]
    [InlineData("http://127.0.0.1:4318")]
    [InlineData("http://localhost")]
    [InlineData("https://otel.example.dev/v1-root/collector")]
    [InlineData("https://192.0.2.10")]
    [InlineData("HTTPS://OTEL.EXAMPLE.DEV")]
    [InlineData("http://[::1]:4318")]
    [InlineData("http://h:4318/otel")]
    public void AcceptsValidCollectorUrls(string url)
    {
        Assert.True(ProtelemetryInputValidator.ValidEndpoint(url), $"should be valid: {url}");
    }

    [Theory]
    [InlineData("ftp://h")]
    [InlineData("file:///etc/passwd")]
    [InlineData("//host")]
    [InlineData("host:4318")]
    [InlineData("example.com")]
    [InlineData("")]
    [InlineData("   ")]
    public void RejectsNonHttpSchemesAndRelativeValues(string url)
    {
        Assert.False(ProtelemetryInputValidator.ValidEndpoint(url), $"should be rejected: '{url}'");
    }

    [Theory]
    [InlineData("https://user:pass@h")]
    [InlineData("https://h?q=1")]
    [InlineData("https://h#f")]
    [InlineData("https://h/../admin")]
    [InlineData("https://h/\\evil")]
    [InlineData("https://h:0")]
    [InlineData("https://h:65536")]
    [InlineData("https://h:-1")]
    [InlineData("https://h:abc")]
    [InlineData("https://.")]
    [InlineData("https://-bad-.dev")]
    [InlineData("https://bad_.dev")]
    [InlineData("https://[::1")]
    public void RejectsInjectionAndMalformedUrls(string url)
    {
        Assert.False(ProtelemetryInputValidator.ValidEndpoint(url), $"should be rejected: '{url}'");
    }

    [Fact]
    public void RejectsWhitespaceAndControlCharacters()
    {
        Assert.False(ProtelemetryInputValidator.ValidEndpoint("https://h/ x"));
        Assert.False(ProtelemetryInputValidator.ValidEndpoint("https://h\n.evil.com"));
        Assert.False(ProtelemetryInputValidator.ValidEndpoint("https://h/\0"));
        Assert.False(ProtelemetryInputValidator.ValidEndpoint("https://h:" + new string('x', 600)));
    }

    [Fact]
    public void TokensAreOptionalButHeaderInjectionIsRejected()
    {
        Assert.True(ProtelemetryInputValidator.ValidToken(null));
        Assert.True(ProtelemetryInputValidator.ValidToken(""));
        Assert.True(ProtelemetryInputValidator.ValidToken("abc-DEF_123.~"));
        Assert.False(ProtelemetryInputValidator.ValidToken("Bearer\0injected"));
        Assert.False(ProtelemetryInputValidator.ValidToken("a\r\nX-Injected: 1"));
        Assert.False(ProtelemetryInputValidator.ValidToken("has space"));
        Assert.False(ProtelemetryInputValidator.ValidToken("é"));
        Assert.False(ProtelemetryInputValidator.ValidToken(new string('x', 513)));
    }
}
