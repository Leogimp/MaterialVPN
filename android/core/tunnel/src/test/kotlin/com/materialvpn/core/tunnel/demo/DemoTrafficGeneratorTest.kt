package com.materialvpn.core.tunnel.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DemoTrafficGeneratorTest {
    @Test
    fun seededSamplesArePositiveAndMonotonic() {
        val clock = FakeClock()
        val generator = DemoTrafficGenerator(Random(7), clock)
        var lastDownloaded = 0L
        var lastUploaded = 0L
        repeat(10) {
            clock.advance(1_000)
            val sample = generator.sample()
            assertTrue(sample.downloadedBytes > lastDownloaded)
            assertTrue(sample.uploadedBytes > lastUploaded)
            lastDownloaded = sample.downloadedBytes
            lastUploaded = sample.uploadedBytes
        }
    }

    @Test
    fun identicalSeedAndClockProduceIdenticalSamples() {
        fun trace(): List<DemoTrafficGenerator.Sample> {
            val clock = FakeClock()
            val generator = DemoTrafficGenerator(Random(11), clock)
            return buildList {
                repeat(5) {
                    clock.advance(1_000)
                    add(generator.sample())
                }
            }
        }
        assertEquals(trace(), trace())
    }

    @Test
    fun countersClampAtMaxValueWithoutOverflow() {
        val clock = FakeClock()
        val generator =
            DemoTrafficGenerator(
                random = Random(1),
                clock = clock,
                downloadBytesPerSecond = Long.MAX_VALUE,
                uploadBytesPerSecond = Long.MAX_VALUE,
                rateJitterFraction = 0.0,
            )
        clock.advance(1_000)
        val first = generator.sample()
        assertEquals(Long.MAX_VALUE, first.downloadedBytes)
        assertEquals(Long.MAX_VALUE, first.uploadedBytes)
        clock.advance(1_000)
        val second = generator.sample()
        assertEquals(Long.MAX_VALUE, second.downloadedBytes)
        assertEquals(Long.MAX_VALUE, second.uploadedBytes)
    }

    @Test
    fun stalledClockStillYieldsPositiveDeltaWithoutDecreasing() {
        val clock = FakeClock()
        val generator = DemoTrafficGenerator(Random(3), clock)
        val first = generator.sample()
        val second = generator.sample()
        assertTrue(first.downloadedBytes >= 1)
        assertTrue(first.uploadedBytes >= 1)
        assertTrue(second.downloadedBytes >= first.downloadedBytes)
        assertTrue(second.uploadedBytes >= first.uploadedBytes)
    }
}
