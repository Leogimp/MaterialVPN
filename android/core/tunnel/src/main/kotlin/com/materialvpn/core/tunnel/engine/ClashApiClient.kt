package com.materialvpn.core.tunnel.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/**
 * Reads the cumulative traffic counters for one engine run. Implemented by
 * [ClashApiClient]; tests inject fakes.
 */
fun interface TrafficReader {
    fun traffic(): ClashApiClient.TrafficCounters
}

/**
 * Minimal client for the sing-box Clash API, ported from the Windows core
 * controller: `GET /version` is the readiness probe and `GET /connections`
 * carries the cumulative `downloadTotal` / `uploadTotal` counters.
 *
 * This class never logs the bearer secret, endpoint URLs, or response bodies.
 */
class ClashApiClient(
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val secret: String,
    private val connectTimeoutMillis: Int = PROBE_TIMEOUT_MILLIS,
    private val readTimeoutMillis: Int = PROBE_TIMEOUT_MILLIS,
) : TrafficReader {
    data class TrafficCounters(
        val downloadedBytes: Long,
        val uploadedBytes: Long,
    )

    private val baseUrl = "http://$endpoint"

    /** True when the API answers the version probe with any 2xx response. */
    @Throws(IOException::class)
    fun probeReady(): Boolean {
        val connection = open("/version")
        return try {
            connection.responseCode in 200..299
        } finally {
            connection.disconnect()
        }
    }

    /** Cumulative session counters; missing fields read as zero, like Windows. */
    @Throws(IOException::class)
    override fun traffic(): TrafficCounters {
        val connection = open("/connections")
        connection.readTimeout = STATS_TIMEOUT_MILLIS
        return try {
            if (connection.responseCode !in 200..299) {
                throw IOException("clash api responded ${connection.responseCode}")
            }
            val body = connection.inputStream.use { stream -> stream.readBytes().decodeToString() }
            val root = JSON.parseToJsonElement(body).jsonObject
            TrafficCounters(
                downloadedBytes = root["downloadTotal"]?.jsonPrimitive?.longOrNull ?: 0L,
                uploadedBytes = root["uploadTotal"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun open(path: String): HttpURLConnection {
        val connection = URI.create("$baseUrl$path").toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = connectTimeoutMillis
        connection.readTimeout = readTimeoutMillis
        if (secret.isNotEmpty()) {
            connection.setRequestProperty("Authorization", "Bearer $secret")
        }
        return connection
    }

    private companion object {
        const val DEFAULT_ENDPOINT = "127.0.0.1:19090"
        const val PROBE_TIMEOUT_MILLIS = 1_000
        const val STATS_TIMEOUT_MILLIS = 2_000
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
