package com.materialvpn.core.data.remote

import com.materialvpn.core.data.remote.SubscriptionFetchResult.Failure
import com.materialvpn.core.data.remote.SubscriptionFetchResult.Success
import com.materialvpn.core.domain.repository.SubscriptionRefreshError
import com.materialvpn.core.domain.subscription.SubscriptionParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OkHttp-backed subscription fetcher.
 *
 * Security and robustness rules (see docs/android/contracts/data.md):
 * - HTTP(S) scheme and host are validated before a request is created; URI
 *   user-info is rejected so embedded credentials are never sent anywhere.
 * - Redirects are followed only while the final URL stays HTTP(S).
 * - All work runs off the main thread on [Dispatchers.IO].
 * - The response stream is capped at 5 MiB while reading; the connection is
 *   closed on every path.
 * - Network failures are retried at most once; coroutine cancellation always
 *   surfaces as cancellation, never as a generic network failure.
 * - The optional debug logger receives only status code, byte count, duration,
 *   and domain error code - never the URL, host, headers, or body.
 */
class OkHttpSubscriptionRemoteDataSource(
    private val client: OkHttpClient = defaultClient(),
    private val retryDelayMillis: Long = RETRY_DELAY_MILLIS,
    private val debugLogger: ((String) -> Unit)? = null,
) : SubscriptionRemoteDataSource {
    override suspend fun fetch(url: String): SubscriptionFetchResult {
        val startedAtNanos = System.nanoTime()
        val target = validatedHttpUrl(url)
        if (target == null) {
            logOutcome(
                attempt = 0,
                statusCode = null,
                bodyBytes = 0L,
                startedAtNanos = startedAtNanos,
                error = "INVALID_URL",
            )
            return Failure(SubscriptionRefreshError.NETWORK)
        }

        val request =
            Request
                .Builder()
                .url(target)
                .header(HEADER_USER_AGENT, USER_AGENT)
                .header(HEADER_ACCEPT, ACCEPT)
                .get()
                .build()

        var retryableError = SubscriptionRefreshError.NETWORK
        for (attempt in 1..MAX_ATTEMPTS) {
            if (attempt > 1) {
                delay(retryDelayMillis)
            }
            val outcome = execute(request)
            // A cancellation that interrupted the blocked network call surfaces
            // as a network error; convert it back into coroutine cancellation.
            currentCoroutineContext().ensureActive()
            when (outcome) {
                is Attempt.Complete -> {
                    logOutcome(
                        attempt = attempt,
                        statusCode = outcome.statusCode,
                        bodyBytes = outcome.bodyBytes,
                        startedAtNanos = startedAtNanos,
                        error = outcome.errorLabel,
                    )
                    return outcome.result
                }
                is Attempt.Retryable -> retryableError = outcome.error
            }
        }
        logOutcome(
            attempt = MAX_ATTEMPTS,
            statusCode = null,
            bodyBytes = 0L,
            startedAtNanos = startedAtNanos,
            error = retryableError.name,
        )
        return Failure(retryableError)
    }

    private suspend fun execute(request: Request): Attempt =
        runInterruptible(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { response ->
                    classify(response)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: IOException) {
                Attempt.Retryable(SubscriptionRefreshError.NETWORK)
            }
        }

    private fun classify(response: Response): Attempt {
        val statusCode = response.code
        val finalUrl = response.request.url
        if (finalUrl.scheme !in ALLOWED_SCHEMES ||
            finalUrl.username.isNotEmpty() ||
            finalUrl.password.isNotEmpty()
        ) {
            return Attempt.Complete(
                result = Failure(SubscriptionRefreshError.NETWORK),
                statusCode = statusCode,
                bodyBytes = 0L,
                errorLabel = "UNSAFE_FINAL_URL",
            )
        }

        val body = response.body
        if (!response.isSuccessful) {
            // A transient 5xx gets the bounded retry; client errors are terminal.
            return if (statusCode >= 500) {
                Attempt.Retryable(SubscriptionRefreshError.HTTP_STATUS)
            } else {
                Attempt.Complete(
                    result = Failure(SubscriptionRefreshError.HTTP_STATUS),
                    statusCode = statusCode,
                    bodyBytes = 0L,
                    errorLabel = "HTTP_STATUS",
                )
            }
        }
        if (body == null) {
            return Attempt.Complete(result = Success(""), statusCode = statusCode, bodyBytes = 0L)
        }

        val declaredBytes = body.contentLength()
        if (declaredBytes > MAX_BODY_BYTES) {
            return Attempt.Complete(
                result = Failure(SubscriptionRefreshError.BODY_TOO_LARGE),
                statusCode = statusCode,
                bodyBytes = declaredBytes,
                errorLabel = "BODY_TOO_LARGE",
            )
        }

        val bytes = readBoundedBody(body)
        return if (bytes == null) {
            Attempt.Complete(
                result = Failure(SubscriptionRefreshError.BODY_TOO_LARGE),
                statusCode = statusCode,
                bodyBytes = MAX_BODY_BYTES.toLong() + 1,
                errorLabel = "BODY_TOO_LARGE",
            )
        } else {
            Attempt.Complete(
                result = Success(String(bytes, Charsets.UTF_8)),
                statusCode = statusCode,
                bodyBytes = bytes.size.toLong(),
            )
        }
    }

    /** Reads at most 5 MiB plus one byte; returns null as soon as the cap is exceeded. */
    private fun readBoundedBody(body: ResponseBody): ByteArray? =
        body.byteStream().use { input ->
            val output = java.io.ByteArrayOutputStream(BUFFER_BYTES)
            val chunk = ByteArray(BUFFER_BYTES)
            var total = 0L
            while (true) {
                val read = input.read(chunk)
                if (read == -1) break
                total += read
                if (total > MAX_BODY_BYTES) return null
                output.write(chunk, 0, read)
            }
            output.toByteArray()
        }

    private fun validatedHttpUrl(raw: String): HttpUrl? {
        val parsed = raw.trim().toHttpUrlOrNull() ?: return null
        if (parsed.scheme !in ALLOWED_SCHEMES) return null
        if (parsed.host.isBlank()) return null
        // Never deliver a subscription URL with embedded credentials.
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        return parsed
    }

    private fun logOutcome(
        attempt: Int,
        statusCode: Int?,
        bodyBytes: Long,
        startedAtNanos: Long,
        error: String?,
    ) {
        val logger = debugLogger ?: return
        val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos)
        logger(
            "subscription_fetch" +
                " attempt=$attempt" +
                " status=${statusCode ?: "-"}" +
                " bytes=$bodyBytes" +
                " durationMs=$durationMs" +
                " error=${error ?: "none"}",
        )
    }

    private sealed interface Attempt {
        data class Complete(
            val result: SubscriptionFetchResult,
            val statusCode: Int,
            val bodyBytes: Long,
            val errorLabel: String? = null,
        ) : Attempt

        data class Retryable(
            val error: SubscriptionRefreshError,
        ) : Attempt
    }

    companion object {
        const val CALL_TIMEOUT_MILLIS = 15_000L
        const val CONNECT_TIMEOUT_MILLIS = 15_000L
        const val READ_TIMEOUT_MILLIS = 15_000L
        const val WRITE_TIMEOUT_MILLIS = 15_000L
        const val RETRY_DELAY_MILLIS = 500L
        const val MAX_ATTEMPTS = 2
        const val MAX_BODY_BYTES = SubscriptionParser.MAX_BODY_BYTES
        const val USER_AGENT = "MaterialVPN/1.0 (Android)"

        val ALLOWED_SCHEMES = setOf("http", "https")

        private const val HEADER_USER_AGENT = "User-Agent"
        private const val HEADER_ACCEPT = "Accept"
        private const val ACCEPT = "text/plain, */*; q=0.8"
        private const val BUFFER_BYTES = 64 * 1024

        fun defaultClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .callTimeout(CALL_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                .connectTimeout(CONNECT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                .readTimeout(READ_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                .writeTimeout(WRITE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                .build()
    }
}
