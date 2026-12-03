using System.Net.Http;
using VpnCore;
using Xunit;

namespace VpnTests;

/// <summary>
/// Security tests for the Protelemetry upload path: only the app may talk to
/// the collector, only through the validated, rate-limited, redacting
/// pipeline. Covers endpoint/token/fingerprint validation at the HTTP layer,
/// upload rate limiting + failure backoff, payload redaction, and ui.log
/// input validation.
/// </summary>
public class TelemetrySecurityTests
{
    private const string ValidEndpoint = "https://telem.localcon.space:4318";
    private const string ClientCausedLine = "FATAL decode config at content: missing field server";
    private const string LogsPath = "v1/logs";
    private const string MetricsPath = "v1/metrics";

    private sealed class CapturedUpload
    {
        public string Path = "";
        public string Body = "";
        public HttpRequestMessage Request = null!;
    }

    private static bool IsLogsUpload(CapturedUpload u) => u.Path.EndsWith(LogsPath, StringComparison.Ordinal);

    private static TelemetryService NewService(
        List<CapturedUpload>? uploads = null,
        Func<HttpRequestMessage, bool>? send = null,
        Func<DateTimeOffset>? clock = null,
        string? endpoint = ValidEndpoint,
        string? token = null,
        string? fingerprint = "0f8a2b1c-3d4e-4f5a-867b-9c0d1e2f3a4b")
    {
        var settings = new AppSettings { TelemetryEnabled = true };
        return new TelemetryService(
            settings, new CoreController(),
            endpoint: () => endpoint,
            token: () => token,
            fingerprint: () => fingerprint,
            clock: clock,
            sendOverride: req =>
            {
                if (uploads != null)
                {
                    var body = req.Content!.ReadAsStringAsync().ConfigureAwait(false).GetAwaiter().GetResult();
                    lock (uploads)
                        uploads.Add(new CapturedUpload
                        {
                            Path = req.RequestUri!.PathAndQuery,
                            Body = body,
                            Request = req
                        });
                }
                return send?.Invoke(req) ?? true;
            });
    }

    // ---- only the app reaches the collector: upload rate limiting ----

    [Fact]
    public void ErrorStormIsLimitedToOneLogsUploadPerInterval()
    {
        var uploads = new List<CapturedUpload>();
        using var svc = NewService(uploads);
        svc.SetEnabled(true);
        svc.TestCaptureLog(ClientCausedLine);
        for (var i = 0; i < 50; i++) svc.TestErrorState();
        Assert.Equal(1, uploads.Count(IsLogsUpload)); // the 49 remaining flushes are suppressed
        Assert.True(uploads.Count <= 2);              // nothing else but one logs + one metrics upload
    }

    [Fact]
    public void SecondFlushWithinIntervalIsSuppressed()
    {
        var uploads = new List<CapturedUpload>();
        using var svc = NewService(uploads);
        svc.SetEnabled(true);
        svc.TestCaptureLog(ClientCausedLine);
        svc.TestErrorState();
        svc.TestErrorState();
        svc.TestErrorState();
        Assert.Equal(1, uploads.Count(IsLogsUpload)); // no duplicate upload of the same failure
        Assert.Equal(0, svc.TestPendingLogRecords);   // captured once, already uploaded
    }

    [Fact]
    public void RepeatedFailedUploadsBackOffExponentially()
    {
        var uploads = new List<CapturedUpload>();
        var now = new DateTimeOffset(2026, 1, 1, 0, 0, 0, TimeSpan.Zero);
        using var svc = NewService(uploads, send: _ => false, clock: () => now);
        svc.SetEnabled(true);
        svc.TestCaptureLog(ClientCausedLine);

        svc.TestErrorState(); // t0: fails, backoff becomes 2x
        Assert.Equal(1, uploads.Count(IsLogsUpload));

        for (var i = 0; i < 8; i++)
        {
            now += TimeSpan.FromSeconds(TelemetryService.MinFlushIntervalSeconds);
            svc.Flush(); // the failed record stays buffered and is retried
        }
        // Allowed again only at +120s and +360s (the wait doubles after every
        // failure: 2x then 4x); the other six steps sit inside the backoff.
        Assert.Equal(3, uploads.Count(IsLogsUpload));
    }

    [Fact]
    public void SuccessfulUploadResetsBackoff()
    {
        var uploads = new List<CapturedUpload>();
        var now = new DateTimeOffset(2026, 1, 1, 0, 0, 0, TimeSpan.Zero);
        var succeed = false;
        using var svc = NewService(uploads, send: _ => succeed, clock: () => now);
        svc.SetEnabled(true);
        svc.TestCaptureLog(ClientCausedLine);

        svc.TestErrorState(); // t0: fails, backoff 2x
        now += TimeSpan.FromSeconds(2 * TelemetryService.MinFlushIntervalSeconds);
        svc.Flush(); // +120s: fails again, backoff 4x
        Assert.Equal(2, uploads.Count(IsLogsUpload));
        succeed = true;
        now += TimeSpan.FromSeconds(4 * TelemetryService.MinFlushIntervalSeconds);
        svc.Flush(); // +360s: succeeds, backoff resets to 1x
        Assert.Equal(3, uploads.Count(IsLogsUpload));
        // A fresh failure right after the success flushes immediately: only
        // possible because the backoff was reset by the success.
        now += TimeSpan.FromSeconds(TelemetryService.MinFlushIntervalSeconds);
        svc.TestCaptureLog(ClientCausedLine);
        svc.TestErrorState(); // +420s
        Assert.Equal(4, uploads.Count(IsLogsUpload));
    }

    // ---- only the app reaches the collector: request authentication ----

    [Fact]
    public void InvalidEndpointNeverSendsAnything()
    {
        var uploads = new List<CapturedUpload>();
        using var svc = NewService(uploads, endpoint: "https://h\n.evil.com");
        svc.SetEnabled(true);
        svc.TestCaptureLog(ClientCausedLine);
        for (var i = 0; i < 10; i++) svc.TestErrorState();
        Assert.Empty(uploads);
        Assert.True(svc.TestPendingLogRecords > 0); // stays buffered, nothing leaked
    }

    [Fact]
    public void HeaderInjectionTokenIsNeverAttached()
    {
        var uploads = new List<CapturedUpload>();
        using var svc = NewService(uploads, token: "a\r\nX-Injected: 1");
        svc.SetEnabled(true);
        svc.TestCaptureLog(ClientCausedLine);
        svc.TestErrorState();
        Assert.NotEmpty(uploads);
        Assert.All(uploads, u => Assert.Null(u.Request.Headers.Authorization));
    }

    [Fact]
    public void ValidTokenIsAttachedExactlyAsBearerValue()
    {
        var uploads = new List<CapturedUpload>();
        using var svc = NewService(uploads, token: "tok-ABC_123.~");
        svc.SetEnabled(true);
        svc.TestCaptureLog(ClientCausedLine);
        svc.TestErrorState();
        Assert.All(uploads, u =>
        {
            Assert.Equal("Bearer", u.Request.Headers.Authorization!.Scheme);
            Assert.Equal("tok-ABC_123.~", u.Request.Headers.Authorization.Parameter);
        });
    }

    [Fact]
    public void MaliciousFingerprintNeverReachesRequestHeaders()
    {
        var uploads = new List<CapturedUpload>();
        using var svc = NewService(uploads, fingerprint: "fp\r\nX-Injected: 1");
        svc.SetEnabled(true);
        svc.TestCaptureLog(ClientCausedLine);
        svc.TestErrorState();
        Assert.NotEmpty(uploads);
        Assert.All(uploads, u =>
        {
            var ua = string.Join("|", u.Request.Headers.UserAgent.Select(x => x.ToString()));
            Assert.DoesNotContain("X-Injected", ua);
            Assert.Equal(1, u.Request.Headers.UserAgent.Count());
        });
    }

    // ---- everything that leaves the device is filtered ----

    [Fact]
    public void UploadedLogPayloadIsRedactedAndControlCharacterFree()
    {
        var uploads = new List<CapturedUpload>();
        using var svc = NewService(uploads);
        svc.SetEnabled(true);
        svc.TestCaptureLog("FATAL parse config: vless://ad3f2d34-1b2c-4d5e-9f0a-1234567890ab@vpn.example.com:443");
        svc.TestCaptureLog("FATAL decode config: missing field server\nX-Injected");
        svc.TestErrorState();
        var logs = uploads.Single(IsLogsUpload);
        Assert.DoesNotContain("ad3f2d34", logs.Body);
        Assert.DoesNotContain("vpn.example.com", logs.Body);
        Assert.DoesNotContain(":443", logs.Body);
        Assert.Contains("[redacted]", logs.Body);
        Assert.DoesNotContain('\n', logs.Body);
        Assert.DoesNotContain('\r', logs.Body);
    }

    [Fact]
    public void UploadedLogPayloadIsLengthCapped()
    {
        var uploads = new List<CapturedUpload>();
        using var svc = NewService(uploads);
        svc.SetEnabled(true);
        svc.TestCaptureLog("FATAL decode config: missing field server " + new string('x', 10000));
        svc.TestErrorState();
        var logs = uploads.Single(IsLogsUpload);
        Assert.True(logs.Body.Length < 10000);
    }

    [Fact]
    public void SanitizedLineStripsControlCharactersAndCapsLength()
    {
        var line = ProtelemetryFilter.SanitizeLine("FATAL decode config: missing field server\nINJECTED");
        Assert.NotNull(line);
        Assert.DoesNotContain('\n', line);
        Assert.Equal(ProtelemetryFilter.MaxSanitizedLineLength,
            ProtelemetryFilter.SanitizeLine("FATAL decode config: missing field server " + new string('x', 5000))!.Length);
    }

    // ---- log and file input validation ----

    [Fact]
    public void LogMessagesCannotForgeAdditionalLines()
    {
        var s = AppPaths.SanitizeLogMessage("normal entry\r\n12:00:00.000 FAKE injected entry\nmore");
        Assert.DoesNotContain('\r', s);
        Assert.DoesNotContain('\n', s);
    }

    [Fact]
    public void LogMessagesStripControlCharacters()
    {
        var s = AppPaths.SanitizeLogMessage("ok\0\u0001\u001b[31m\u007fend");
        Assert.DoesNotContain('\0', s);
        Assert.DoesNotContain('\u0001', s);
        Assert.DoesNotContain('\u001b', s);
        Assert.DoesNotContain('\u007f', s);
        Assert.StartsWith("ok", s);
    }

    [Fact]
    public void LogMessagesAreLengthCapped()
    {
        Assert.Equal(AppPaths.MaxLogMessageLength, AppPaths.SanitizeLogMessage(new string('x', 99999)).Length);
    }

    [Fact]
    public void WrittenLogEntryStaysASingleSanitizedLine()
    {
        var log = Path.Combine(AppPaths.DataDirectory, "ui.log");
        AppPaths.Log("entry-before\r\nentry-after");
        var last = File.ReadAllLines(log).Last(l => l.Contains("entry-before"));
        Assert.Contains("entry-after", last);
        Assert.DoesNotContain('\r', last);
        Assert.DoesNotContain('\n', last);
    }

    // ---- validator contract for every input that leaves the device ----

    [Fact]
    public void FingerprintsAreBoundedPrintableAscii()
    {
        Assert.True(ProtelemetryInputValidator.ValidFingerprint(Guid.NewGuid().ToString()));
        Assert.False(ProtelemetryInputValidator.ValidFingerprint(""));
        Assert.False(ProtelemetryInputValidator.ValidFingerprint(null));
        Assert.False(ProtelemetryInputValidator.ValidFingerprint("a\r\nX-Injected: 1"));
        Assert.False(ProtelemetryInputValidator.ValidFingerprint("bad char: é"));
        Assert.False(ProtelemetryInputValidator.ValidFingerprint(new string('x', 65)));
    }
}
