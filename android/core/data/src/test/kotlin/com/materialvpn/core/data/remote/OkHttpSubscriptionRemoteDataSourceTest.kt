package com.materialvpn.core.data.remote

import com.materialvpn.core.data.remote.SubscriptionFetchResult.Failure
import com.materialvpn.core.data.remote.SubscriptionFetchResult.Success
import com.materialvpn.core.domain.repository.SubscriptionRefreshError
import com.materialvpn.core.domain.subscription.SubscriptionParseResult
import com.materialvpn.core.domain.subscription.SubscriptionParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class OkHttpSubscriptionRemoteDataSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var dataSource: OkHttpSubscriptionRemoteDataSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        dataSource = OkHttpSubscriptionRemoteDataSource()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun plainBodyFetchesAndParses() =
        runBlocking {
            server.enqueue(MockResponse().setBody(fixture("subscription_plain.txt")))
            val result = dataSource.fetch(url())

            assertTrue(result is Success)
            val parsed = SubscriptionParser.parse((result as Success).body)
            assertTrue(parsed is SubscriptionParseResult.Success)
            assertEquals(2, parsed.profiles?.size)
            val recorded = server.takeRequest()
            assertEquals(OkHttpSubscriptionRemoteDataSource.USER_AGENT, recorded.getHeader("User-Agent"))
        }

    @Test
    fun base64BodyFetchesAndParses() =
        runBlocking {
            server.enqueue(MockResponse().setBody(fixture("subscription_base64.txt")))
            val result = dataSource.fetch(url())

            assertTrue(result is Success)
            val parsed = SubscriptionParser.parse((result as Success).body)
            assertTrue(parsed is SubscriptionParseResult.Success)
            assertEquals(2, parsed.profiles?.size)
        }

    @Test
    fun malformedBodyIsDeliveredAndParserDegradesToEmpty() =
        runBlocking {
            server.enqueue(MockResponse().setBody("not-a-subscription\n"))
            val result = dataSource.fetch(url())

            assertTrue(result is Success)
            // The body is validly delivered; the repository maps an empty parse to
            // EMPTY_BODY when cached profiles exist.
            val parsed = SubscriptionParser.parse((result as Success).body)
            assertTrue(parsed is SubscriptionParseResult.Success)
            assertEquals(0, parsed.profiles?.size)
        }

    @Test
    fun httpServerErrorRetriesOnceThenReportsHttpStatus() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse().setResponseCode(500))
            val result = dataSource.fetch(url())

            assertEquals(SubscriptionRefreshError.HTTP_STATUS, (result as Failure).error)
            assertEquals(2, server.requestCount)
        }

    @Test
    fun httpClientErrorIsTerminalWithoutRetry() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(404))
            val result = dataSource.fetch(url())

            assertEquals(SubscriptionRefreshError.HTTP_STATUS, (result as Failure).error)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun oversizeContentLengthFailsWithoutReadingBody() =
        runBlocking {
            val oversized = Buffer().write(ByteArray(OkHttpSubscriptionRemoteDataSource.MAX_BODY_BYTES + 1))
            server.enqueue(MockResponse().setBody(oversized))
            val result = dataSource.fetch(url())

            assertEquals(SubscriptionRefreshError.BODY_TOO_LARGE, (result as Failure).error)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun oversizeChunkedBodyIsCappedWhileStreaming() =
        runBlocking {
            val oversized = Buffer().write(ByteArray(OkHttpSubscriptionRemoteDataSource.MAX_BODY_BYTES + 1))
            server.enqueue(MockResponse().setChunkedBody(oversized, 1024))
            val result = dataSource.fetch(url())

            assertEquals(SubscriptionRefreshError.BODY_TOO_LARGE, (result as Failure).error)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun timeoutRetriesOnceThenReportsNetwork() =
        runBlocking {
            val timedSource =
                OkHttpSubscriptionRemoteDataSource(
                    client = OkHttpClient.Builder().callTimeout(250, TimeUnit.MILLISECONDS).build(),
                    retryDelayMillis = 10,
                )
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val result = timedSource.fetch(url())

            assertEquals(SubscriptionRefreshError.NETWORK, (result as Failure).error)
            assertEquals(2, server.requestCount)
        }

    @Test
    fun redirectWithinHttpSchemesIsFollowed() =
        runBlocking {
            val destination = MockWebServer()
            destination.start()
            try {
                destination.enqueue(MockResponse().setBody(fixture("subscription_plain.txt")))
                server.enqueue(
                    MockResponse().setResponseCode(302).setHeader("Location", destination.url("/final").toString()),
                )
                val result = dataSource.fetch(url())

                assertTrue(result is Success)
                assertTrue((result as Success).body.contains("vless://"))
                assertEquals(1, destination.requestCount)
            } finally {
                runCatching { destination.shutdown() }
            }
        }

    @Test
    fun redirectOutsideHttpSchemesFailsWithoutUnsafeFetch() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "ftp://example.invalid/sub"))
            val result = dataSource.fetch(url())

            assertEquals(SubscriptionRefreshError.HTTP_STATUS, (result as Failure).error)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun urlWithUserInfoIsRejectedWithoutNetwork() =
        runBlocking {
            val result = dataSource.fetch("http://user:secret@example.invalid/sub")

            assertEquals(SubscriptionRefreshError.NETWORK, (result as Failure).error)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun nonHttpUrlIsRejectedWithoutNetwork() =
        runBlocking {
            val result = dataSource.fetch("file:///etc/hosts")

            assertEquals(SubscriptionRefreshError.NETWORK, (result as Failure).error)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun cancellationSurfacesAsCancellationNotNetworkFailure() {
        val hungSource =
            OkHttpSubscriptionRemoteDataSource(
                client = OkHttpClient.Builder().callTimeout(10_000, TimeUnit.MILLISECONDS).build(),
            )
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        runBlocking {
            val deferred = async { hungSource.fetch(url()) }
            // Let the fetch start and block inside the network call.
            yield()
            delay(200)
            deferred.cancel()
            try {
                val result = deferred.await()
                error("fetch must not complete normally after cancellation: $result")
            } catch (expected: CancellationException) {
                // Cancellation propagates as cancellation, never as Failure(NETWORK).
            }
        }
    }

    @Test
    fun debugLogNeverContainsUrlHostOrBody() =
        runBlocking {
            val lines = mutableListOf<String>()
            val logged = OkHttpSubscriptionRemoteDataSource(debugLogger = { lines.add(it) })

            server.enqueue(MockResponse().setResponseCode(500))
            logged.fetch(url("/secret-path"))

            val host = server.url("/").host
            assertTrue(lines.isNotEmpty())
            assertTrue(lines.none { it.contains(host) })
            assertTrue(lines.none { it.contains("secret-path") })
            assertTrue(lines.none { it.contains("vless://") || it.contains("ss://") })
        }

    @Test
    fun debugLogForInvalidUrlOmitsTheUrl() =
        runBlocking {
            val lines = mutableListOf<String>()
            val logged = OkHttpSubscriptionRemoteDataSource(debugLogger = { lines.add(it) })

            logged.fetch("http://user:secret@example.invalid/sub")

            assertTrue(lines.single().contains("error=INVALID_URL"))
            assertTrue(lines.none { it.contains("secret") })
            assertEquals(0, server.requestCount)
        }

    @Suppress("SameParameterValue")
    private fun url(path: String = "/sub"): String = server.url(path).toString()

    private fun fixture(name: String): String {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val candidate = File(dir, "shared/fixtures/frontend/$name")
            if (candidate.isFile) return candidate.readText(Charsets.UTF_8)
            dir = dir.parentFile
        }
        error("Fixture $name not found under shared/fixtures/frontend")
    }
}
