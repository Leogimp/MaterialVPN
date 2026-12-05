package com.materialvpn.core.data.telemetry

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.telemetry.ProtelemetryFilter
import com.materialvpn.core.domain.telemetry.ProtelemetryInputValidator
import com.materialvpn.core.domain.tunnel.TunnelState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** One battery status reading; level is 0-100. */
data class BatteryReading(
    val levelPercent: Int,
    val acOnline: Boolean,
)

/** Samples battery status; null when no reading is available. */
fun interface BatterySampler {
    suspend fun sample(): BatteryReading?
}

/** Transport for OTLP/HTTP POSTs; true on a 2xx response. */
fun interface OtlpTransport {
    suspend fun post(
        url: String,
        json: String,
        bearerToken: String?,
    ): Boolean
}

/**
 * Opt-in beta feedback ("Protelemetry") for the self-hosted OpenTelemetry
 * backend, mirroring the Windows `TelemetryService`. While enabled it:
 *   - samples battery status once a minute and exports it as an OTLP gauge
 *     metric (`device.battery.level`);
 *   - buffers sanitized tunnel failure details and, when the tunnel fails,
 *     keeps only client-caused lines ([ProtelemetryFilter]) and exports them
 *     as severity-17 OTLP log records.
 * Data is buffered in memory (capped) and pushed to the configured OTLP/HTTP
 * collector; failed pushes stay buffered for the next flush. When the user
 * toggle is off nothing is sampled or captured.
 */
class ProtelemetryReporter(
    private val settingsRepository: SettingsRepository,
    private val tunnelState: StateFlow<TunnelState>,
    private val tunnelFailureDetails: Flow<String>,
    private val scope: CoroutineScope,
    private val batterySampler: BatterySampler = BatterySampler { null },
    private val transport: OtlpTransport = OtlpTransport { _, _, _ -> false },
    /** Bearer token for the collector, resolved at push time (never logged). */
    private val bearerTokenFallback: String = "",
    /** App version reported in resource attributes and the User-Agent. */
    private val clientVersion: String = "",
    private val sampleInterval: Duration = 1.minutes,
    private val flushInterval: Duration = 5.minutes,
    private val failureGrace: Duration = Duration.ZERO,
    private val timeNanos: () -> Long = { System.currentTimeMillis() * NANOS_PER_MILLI },
    /** Wall-clock source for the rate limiter (millis since epoch). */
    private val timeMillis: () -> Long = { System.currentTimeMillis() },
    /** Minimum time between flushes; doubles after every failed send. */
    private val minFlushIntervalMillis: Long = MIN_FLUSH_INTERVAL_MILLIS,
) {
    private val otlpJson = OtlpJson(clientVersion)

    data class LogRecord(
        val timeUnixNano: Long,
        val body: String,
    )

    data class BatteryPoint(
        val timeUnixNano: Long,
        val levelPercent: Int,
        val acOnline: Boolean,
    )

    private val mutex = Mutex()

    /** Serializes flushes so loop- and event-driven pushes cannot double-send. */
    private val flushMutex = Mutex()

    private var enabled = false
    private var endpointRaw: String? = null
    private var tokenRaw: String? = null
    private var fingerprintRaw: String? = null

    private val failureRing = ArrayDeque<String>()
    private val logBuffer = ArrayDeque<LogRecord>()
    private val batteryBuffer = ArrayDeque<BatteryPoint>()

    /** Rate limiting: at most one flush per min interval, with exponential
     * backoff after failed sends, so a tunnel crash loop can never flood the
     * collector with POSTs. Mirrors the Windows TelemetryService. */
    private var lastSendAtMillis: Long? = null
    private var sendFailures = 0

    private var settingsJob: Job? = null
    private var failureJob: Job? = null
    private var stateJob: Job? = null
    private var batteryJob: Job? = null
    private var flushJob: Job? = null

    /** Starts all collection loops; sampling only produces data while enabled. */
    fun start() {
        if (settingsJob != null) return
        settingsJob =
            scope.launch {
                settingsRepository.state.collect { dataState ->
                    mutex.withLock {
                        val ready = dataState as? SettingsDataState.Ready
                        enabled = ready?.settings?.telemetryEnabled ?: false
                        endpointRaw = ready?.settings?.telemetryEndpoint
                        tokenRaw = ready?.settings?.telemetryToken
                        fingerprintRaw = ready?.settings?.telemetryFingerprint
                        if (!enabled) {
                            failureRing.clear()
                            batteryBuffer.clear()
                            // Consent ends here: nothing captured while
                            // enabled may ship after a later re-enable.
                            logBuffer.clear()
                            // Rate-limit state persists: toggling off and on
                            // cannot reset the failure backoff.
                        }
                    }
                }
            }
        failureJob =
            scope.launch {
                tunnelFailureDetails.collect { detail ->
                    mutex.withLock {
                        if (!enabled) return@withLock
                        if (failureRing.size >= FAILURE_RING_CAPACITY) failureRing.removeFirst()
                        failureRing.addLast(detail)
                    }
                }
            }
        stateJob =
            scope.launch {
                tunnelState
                    .map { it == TunnelState.ERROR }
                    .distinctUntilChanged()
                    .collect { isError -> onTunnelError(isError) }
            }
        batteryJob =
            scope.launch {
                while (isActive) {
                    delay(sampleInterval)
                    if (mutex.withLock { enabled }) sampleBattery()
                }
            }
        flushJob =
            scope.launch {
                while (isActive) {
                    delay(flushInterval)
                    flush()
                }
            }
    }

    /** Stops all loops and drops any unexported data (opt-out wipes it). */
    suspend fun stop() {
        settingsJob?.cancel()
        failureJob?.cancel()
        stateJob?.cancel()
        batteryJob?.cancel()
        flushJob?.cancel()
        settingsJob = null
        failureJob = null
        stateJob = null
        batteryJob = null
        flushJob = null
        mutex.withLock {
            failureRing.clear()
            logBuffer.clear()
            batteryBuffer.clear()
        }
    }

    /** Pushes buffered logs and battery samples; failures stay buffered.
     * Serialized so the periodic loop and an event-driven push can never
     * POST the same buffered data twice, and rate limited (one flush per
     * min interval, exponential backoff while the collector keeps failing). */
    suspend fun flush() {
        flushMutex.withLock {
            val snapshot =
                mutex.withLock {
                    if (!enabled) return@withLock null
                    if (logBuffer.isEmpty() && batteryBuffer.isEmpty()) return@withLock null
                    val nowMillis = timeMillis()
                    val waitMillis =
                        minFlushIntervalMillis * minOf(1 shl minOf(sendFailures, 4), MAX_BACKOFF_MULTIPLIER)
                    val last = lastSendAtMillis
                    if (last != null && nowMillis - last < waitMillis) return@withLock null
                    lastSendAtMillis = nowMillis
                    Triple(logBuffer.toList(), batteryBuffer.toList(), endpointRaw)
                }
            val (logs, battery, baseEndpoint) = snapshot ?: return@withLock
            val endpoint =
                normalizeOtlpEndpoint(baseEndpoint) ?: run {
                    return@withLock
                }
            val token =
                (tokenRaw?.takeIf { it.isNotBlank() } ?: bearerTokenFallback.takeIf { it.isNotBlank() })
                    ?.takeIf { ProtelemetryInputValidator.validToken(it) }
            // The fingerprint reaches the payload, not just headers: only
            // values that pass validation travel, anything hostile degrades
            // to "unset" so it can neither bloat the payload nor smuggle
            // control characters to the collector.
            val fingerprint =
                fingerprintRaw?.takeIf { ProtelemetryInputValidator.validFingerprint(it) } ?: "unset"

            val sentLogs =
                logs.isEmpty() || transport.post("$endpoint/v1/logs", otlpJson.logs(logs, fingerprint), token)
            val sentBattery =
                battery.isEmpty() ||
                    transport.post("$endpoint/v1/metrics", otlpJson.metrics(battery, fingerprint), token)

            mutex.withLock {
                if (sentLogs) logBuffer.removeAll(logs.toSet())
                if (sentBattery) batteryBuffer.removeAll(battery.toSet())
                if (sentLogs && sentBattery) {
                    sendFailures = 0
                } else {
                    sendFailures = minOf(sendFailures + 1, 64)
                }
            }
        }
    }

    internal suspend fun onTunnelError(isError: Boolean) {
        if (!isError) return
        // Failure details are published slightly before the state transitions
        // to ERROR; wait out the grace period so the snapshot sees them.
        delay(failureGrace)
        val snapshot = mutex.withLock { failureRing.toList() }
        val kept = snapshot.mapNotNull { ProtelemetryFilter.sanitizeLine(it) }
        if (kept.isEmpty()) return // remote/network failure: nothing to send

        mutex.withLock {
            if (!enabled) return@withLock
            kept.forEach { body -> logBuffer.addLast(LogRecord(timeUnixNano = timeNanos(), body = body)) }
            while (logBuffer.size > MAX_LOG_RECORDS) logBuffer.removeFirst()
            // Captured once: repeated ERROR transitions from the same failing
            // session must not re-capture and re-upload identical records.
            failureRing.clear()
        }
        flush()
    }

    private suspend fun sampleBattery() {
        val reading = batterySampler.sample() ?: return
        mutex.withLock {
            if (!enabled) return@withLock
            batteryBuffer.addLast(
                BatteryPoint(
                    timeUnixNano = timeNanos(),
                    levelPercent = reading.levelPercent,
                    acOnline = reading.acOnline,
                ),
            )
            while (batteryBuffer.size > MAX_BATTERY_POINTS) batteryBuffer.removeFirst()
        }
    }

    private companion object {
        const val FAILURE_RING_CAPACITY = 20
        const val MAX_LOG_RECORDS = 100
        const val MAX_BATTERY_POINTS = 720
        const val NANOS_PER_MILLI = 1_000_000L
        const val MIN_FLUSH_INTERVAL_MILLIS = 60_000L
        const val MAX_BACKOFF_MULTIPLIER = 16
    }
}

/** Trims a trailing slash from an already-validated collector base URL. */
internal fun normalizeOtlpEndpoint(raw: String?): String? =
    raw
        ?.trim()
        ?.takeIf { ProtelemetryInputValidator.validEndpoint(it) }
        ?.trimEnd('/')

/** OTLP/HTTP JSON payloads in the OpenTelemetry wire format. */
internal class OtlpJson(
    private val clientVersion: String,
) {
    private fun attr(
        key: String,
        value: String,
    ): JsonObject =
        buildJsonObject {
            put("key", key)
            put("value", buildJsonObject { put("stringValue", value) })
        }

    private fun attributes(vararg pairs: Pair<String, String>): JsonArray =
        buildJsonArray {
            pairs.forEach { (key, value) -> add(attr(key, value)) }
        }

    private fun resource(fingerprint: String): JsonObject =
        buildJsonObject {
            put(
                "attributes",
                attributes(
                    "service.name" to "material-vpn-android",
                    "service.version" to clientVersion,
                    "client.platform" to "android",
                    "client.fingerprint" to fingerprint.ifBlank { "unset" },
                    "telemetry.sdk.name" to "material-vpn",
                    "telemetry.sdk.language" to "kotlin",
                ),
            )
        }

    private fun scope(): JsonObject = buildJsonObject { put("name", "material-vpn") }

    private fun logRecord(record: ProtelemetryReporter.LogRecord): JsonObject =
        buildJsonObject {
            put("timeUnixNano", record.timeUnixNano.toString())
            put("observedTimeUnixNano", record.timeUnixNano.toString())
            put("severityNumber", 17)
            put("severityText", "ERROR")
            put("body", buildJsonObject { put("stringValue", record.body) })
            put(
                "attributes",
                attributes(
                    "vpn.component" to "tunnel",
                    "vpn.failure.scope" to "client",
                ),
            )
        }

    private fun dataPoint(point: ProtelemetryReporter.BatteryPoint): JsonObject =
        buildJsonObject {
            put("timeUnixNano", point.timeUnixNano.toString())
            put("asInt", point.levelPercent.toString())
            put("attributes", attributes("power.source" to if (point.acOnline) "ac" else "battery"))
        }

    /** OTLP/HTTP ExportLogsServiceRequest as JSON. */
    fun logs(
        records: List<ProtelemetryReporter.LogRecord>,
        clientFingerprint: String,
    ): String =
        buildJsonObject {
            put(
                "resourceLogs",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("resource", resource(clientFingerprint))
                            put(
                                "scopeLogs",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("scope", scope())
                                            put("logRecords", buildJsonArray { records.forEach { add(logRecord(it)) } })
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }.toString()

    /** OTLP/HTTP ExportMetricsServiceRequest as JSON. */
    fun metrics(
        points: List<ProtelemetryReporter.BatteryPoint>,
        clientFingerprint: String,
    ): String =
        buildJsonObject {
            put(
                "resourceMetrics",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("resource", resource(clientFingerprint))
                            put(
                                "scopeMetrics",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("scope", scope())
                                            put(
                                                "metrics",
                                                buildJsonArray {
                                                    add(
                                                        buildJsonObject {
                                                            put("name", "device.battery.level")
                                                            put("unit", "1")
                                                            put(
                                                                "gauge",
                                                                buildJsonObject {
                                                                    put(
                                                                        "dataPoints",
                                                                        buildJsonArray {
                                                                            points.forEach {
                                                                                add(
                                                                                    dataPoint(it),
                                                                                )
                                                                            }
                                                                        },
                                                                    )
                                                                },
                                                            )
                                                        },
                                                    )
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }.toString()
}

class OtlpHttpTransport(
    private val client: OkHttpClient =
        OkHttpClient
            .Builder()
            .callTimeout(10, TimeUnit.SECONDS)
            .build(),
) : OtlpTransport {
    private val jsonMediaType = "application/json".toMediaType()

    override suspend fun post(
        url: String,
        json: String,
        bearerToken: String?,
    ): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val builder =
                    Request
                        .Builder()
                        .url(url)
                        .header("User-Agent", "MaterialVPN-Android")
                        .post(json.toRequestBody(jsonMediaType))
                if (!bearerToken.isNullOrBlank()) builder.header("Authorization", "Bearer $bearerToken")
                client
                    .newCall(builder.build())
                    .execute()
                    .use { response ->
                        // Diagnostics only: never logs the payload or the token.
                        if (!response.isSuccessful) {
                            android.util.Log.w("Protelemetry", "collector rejected push: HTTP " + response.code)
                        }
                        response.isSuccessful
                    }
            }.onFailure {
                android.util.Log.w("Protelemetry", "push failed: " + it.javaClass.simpleName)
            }.getOrDefault(false)
        }
}

/** Reads battery level and charging state from the system battery service. */
class AndroidBatterySampler(
    private val context: Context,
) : BatterySampler {
    override suspend fun sample(): BatteryReading? =
        withContext(Dispatchers.IO) {
            runCatching {
                val manager = context.getSystemService(BatteryManager::class.java) ?: return@runCatching null
                val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                if (level !in 0..100) return@runCatching null
                val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
                BatteryReading(levelPercent = level, acOnline = plugged != 0)
            }.getOrNull()
        }
}
