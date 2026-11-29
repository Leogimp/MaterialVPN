package com.materialvpn.core.tunnel.demo

import com.materialvpn.core.domain.tunnel.ElapsedTimeClock
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Simulated traffic counter for the demo statistics source. Each [sample]
 * produces a positive byte delta from a smoothly wandering rate, so cumulative
 * counters grow monotonically within a session and look plausible in the UI.
 *
 * The random source and clock are injected so a fixed seed plus a fake clock
 * yields repeatable snapshots in tests; normal UI use passes `Random.Default`.
 * All state (counters and last sample time) is per instance, and the stats
 * source creates a fresh generator per session so counters reset with it.
 */
class DemoTrafficGenerator(
    private val random: Random,
    private val clock: ElapsedTimeClock,
    private val downloadBytesPerSecond: Long = DEFAULT_DOWNLOAD_BYTES_PER_SECOND,
    private val uploadBytesPerSecond: Long = DEFAULT_UPLOAD_BYTES_PER_SECOND,
    private val rateJitterFraction: Double = DEFAULT_RATE_JITTER_FRACTION,
) {
    data class Sample(
        val downloadedBytes: Long,
        val uploadedBytes: Long,
    )

    private var downloadedBytes = 0L
    private var uploadedBytes = 0L
    private var lastSampleAt = clock.elapsedRealtime()

    init {
        require(downloadBytesPerSecond >= 0)
        require(uploadBytesPerSecond >= 0)
        require(rateJitterFraction in 0.0..1.0)
    }

    fun sample(): Sample {
        val now = clock.elapsedRealtime()
        val elapsedMillis = (now - lastSampleAt).coerceIn(0, MAX_SAMPLE_WINDOW_MILLIS)
        lastSampleAt = now
        downloadedBytes = accumulate(downloadedBytes, bytesFor(downloadBytesPerSecond, elapsedMillis))
        uploadedBytes = accumulate(uploadedBytes, bytesFor(uploadBytesPerSecond, elapsedMillis))
        return Sample(downloadedBytes, uploadedBytes)
    }

    /** Positive delta from the base rate plus a random jitter, scaled by elapsed time. */
    private fun bytesFor(
        baseBytesPerSecond: Long,
        elapsedMillis: Long,
    ): Long {
        val jitter = 1.0 + rateJitterFraction * (random.nextDouble() * 2.0 - 1.0)
        val delta = baseBytesPerSecond * jitter * elapsedMillis / 1000.0
        return delta.roundToLong().coerceAtLeast(1)
    }

    /** Adds [delta] without overflowing past [Long.MAX_VALUE]. */
    private fun accumulate(
        current: Long,
        delta: Long,
    ): Long {
        val remaining = Long.MAX_VALUE - current
        return if (delta >= remaining) Long.MAX_VALUE else current + delta
    }

    private companion object {
        const val DEFAULT_DOWNLOAD_BYTES_PER_SECOND = 240_000L
        const val DEFAULT_UPLOAD_BYTES_PER_SECOND = 40_000L
        const val DEFAULT_RATE_JITTER_FRACTION = 0.25

        /** Guards against huge counter jumps if the clock source stalls or jumps. */
        const val MAX_SAMPLE_WINDOW_MILLIS = 10_000L
    }
}
