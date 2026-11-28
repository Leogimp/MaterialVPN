package com.materialvpn.ui.format

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class DataFormatTest {
    private val units =
        DataFormatUnits(
            byte = "B",
            kilobyte = "KB",
            megabyte = "MB",
            gigabyte = "GB",
            terabyte = "TB",
            millisecond = "ms",
            megabitPerSecond = "Mbps",
            notAvailable = "Not available",
        )

    @Test
    fun `bytes use Windows parity thresholds and one decimal place`() {
        val format = DataFormat(Locale.US, units)

        assertEquals("1023\u00A0B", format.formatBytes(1_023L))
        assertEquals("1.0\u00A0KB", format.formatBytes(1_024L))
        assertEquals("1.5\u00A0KB", format.formatBytes(1_536L))
        assertEquals("1.0\u00A0MB", format.formatBytes(1_048_576L))
        assertEquals("1.5\u00A0GB", format.formatBytes(1_610_612_736L))
    }

    @Test
    fun `bytes clamp negative counters and cap the unit at terabytes`() {
        val format = DataFormat(Locale.US, units)

        assertEquals("0\u00A0B", format.formatBytes(-1L))
        assertEquals("8388608.0\u00A0TB", format.formatBytes(Long.MAX_VALUE))
    }

    @Test
    fun `speed uses one decimal place and marks nonfinite values unavailable`() {
        val format = DataFormat(Locale.US, units)

        assertEquals("12.3\u00A0Mbps", format.formatSpeed(12.34))
        assertEquals("0.0\u00A0Mbps", format.formatSpeed(-2.0))
        assertEquals("Not available", format.formatSpeed(Double.NaN))
        assertEquals("Not available", format.formatSpeed(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `speed and bytes use locale decimal separators`() {
        val german = DataFormat(Locale.GERMANY, units)
        val arabic = DataFormat(Locale.forLanguageTag("ar"), units)

        assertEquals("12,3\u00A0Mbps", german.formatSpeed(12.34))
        assertEquals("١٫٥\u00A0KB", arabic.formatBytes(1_536L))
    }

    @Test
    fun `duration is padded and does not wrap after twenty four hours`() {
        val format = DataFormat(Locale.US, units)

        assertEquals("00:00:00", format.formatDuration(0L))
        assertEquals("01:02:03", format.formatDuration(3_723L))
        assertEquals("100:02:03", format.formatDuration(360_123L))
        assertEquals("00:00:00", format.formatDuration(-10L))
    }

    @Test
    fun `duration uses locale digits`() {
        val format = DataFormat(Locale.forLanguageTag("ar"), units)

        assertEquals("٠١:٠٢:٠٣", format.formatDuration(3_723L))
    }

    @Test
    fun `latency and counts use locale grouping and resource units`() {
        val us = DataFormat(Locale.US, units)
        val german = DataFormat(Locale.GERMANY, units)

        assertEquals("1,234\u00A0ms", us.formatLatency(1_234))
        assertEquals("1.234.567", german.formatCount(1_234_567))
    }
}
