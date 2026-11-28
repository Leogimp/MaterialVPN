package com.materialvpn.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.materialvpn.R
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Locale

/** Localized unit labels. Production values come from string resources. */
data class DataFormatUnits(
    val byte: String,
    val kilobyte: String,
    val megabyte: String,
    val gigabyte: String,
    val terabyte: String,
    val millisecond: String,
    val megabitPerSecond: String,
    val notAvailable: String,
)

/**
 * Formats the values shown by Home and Statistics without owning UI state.
 *
 * Bytes retain the Windows binary thresholds and B/KB/MB/GB/TB labels. Numeric
 * separators and digits follow the supplied locale. A non-breaking space keeps
 * each value attached to its unit when text reflows.
 */
class DataFormat(
    private val locale: Locale,
    private val units: DataFormatUnits,
) {
    private val symbols = DecimalFormatSymbols.getInstance(locale)
    private val oneDecimalFormat = DecimalFormat("0.0", symbols)
    private val wholeNumberFormat = DecimalFormat("0", symbols)
    private val integerFormat = NumberFormat.getIntegerInstance(locale)

    fun formatBytes(bytes: Long): String {
        val byteUnits =
            listOf(
                units.byte,
                units.kilobyte,
                units.megabyte,
                units.gigabyte,
                units.terabyte,
            )
        var value = bytes.coerceAtLeast(0L).toDouble()
        var unitIndex = 0
        while (value >= BYTE_UNIT_THRESHOLD && unitIndex < byteUnits.lastIndex) {
            value /= BYTE_UNIT_THRESHOLD
            unitIndex++
        }

        val number = if (unitIndex == 0) wholeNumberFormat.format(value) else oneDecimalFormat.format(value)
        return number.withUnit(byteUnits[unitIndex])
    }

    fun formatSpeed(megabitsPerSecond: Double): String {
        if (!megabitsPerSecond.isFinite()) return units.notAvailable
        return oneDecimalFormat
            .format(megabitsPerSecond.coerceAtLeast(0.0))
            .withUnit(units.megabitPerSecond)
    }

    fun formatLatency(milliseconds: Int): String = integerFormat.format(milliseconds).withUnit(units.millisecond)

    fun formatDuration(seconds: Long): String {
        val nonNegativeSeconds = seconds.coerceAtLeast(0L)
        val hours = nonNegativeSeconds / SECONDS_PER_HOUR
        val minutes = nonNegativeSeconds / SECONDS_PER_MINUTE % MINUTES_PER_HOUR
        val remainingSeconds = nonNegativeSeconds % SECONDS_PER_MINUTE
        return buildString {
            append(localizedDigits(hours, minimumWidth = 2))
            append(':')
            append(localizedDigits(minutes, minimumWidth = 2))
            append(':')
            append(localizedDigits(remainingSeconds, minimumWidth = 2))
        }
    }

    fun formatCount(count: Int): String = integerFormat.format(count)

    private fun localizedDigits(
        value: Long,
        minimumWidth: Int,
    ): String =
        value
            .toString()
            .padStart(minimumWidth, '0')
            .map { character ->
                if (character in '0'..'9') {
                    symbols.zeroDigit + (character - '0')
                } else {
                    character
                }
            }.joinToString("")

    private fun String.withUnit(unit: String): String = this + UNIT_SEPARATOR + unit

    private companion object {
        const val BYTE_UNIT_THRESHOLD = 1024.0
        const val SECONDS_PER_HOUR = 3600L
        const val SECONDS_PER_MINUTE = 60L
        const val MINUTES_PER_HOUR = 60L
        const val UNIT_SEPARATOR = "\u00A0"
    }
}

/** Uses the current configuration locale and localized resource unit labels. */
@Composable
fun rememberDataFormat(): DataFormat {
    val locale = LocalConfiguration.current.locales[0]
    val units =
        DataFormatUnits(
            byte = stringResource(R.string.common_unit_byte),
            kilobyte = stringResource(R.string.common_unit_kilobyte),
            megabyte = stringResource(R.string.common_unit_megabyte),
            gigabyte = stringResource(R.string.common_unit_gigabyte),
            terabyte = stringResource(R.string.common_unit_terabyte),
            millisecond = stringResource(R.string.common_unit_millisecond),
            megabitPerSecond = stringResource(R.string.common_unit_megabit_per_second),
            notAvailable = stringResource(R.string.common_not_available),
        )
    return remember(locale, units) { DataFormat(locale, units) }
}
