package com.materialvpn.core.domain.subscription

import com.materialvpn.core.domain.model.VlessParseResult
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.parser.VlessParser
import com.materialvpn.core.domain.parser.internal.decodeBase64

enum class SubscriptionParseError {
    BODY_TOO_LARGE,
    PROFILE_LIMIT_EXCEEDED,
    MALFORMED_BODY,
}

sealed interface SubscriptionParseResult {
    val isSuccess: Boolean
        get() = this is Success

    val profiles: List<VlessProfile>?
        get() = (this as? Success)?.profiles

    val error: SubscriptionParseError?
        get() = (this as? Failure)?.error

    data class Success(override val profiles: List<VlessProfile>) : SubscriptionParseResult

    data class Failure(
        override val error: SubscriptionParseError,
        val message: String = when (error) {
            SubscriptionParseError.BODY_TOO_LARGE -> "Subscription body exceeds 5 MB."
            SubscriptionParseError.PROFILE_LIMIT_EXCEEDED -> "Subscription contains more than 10,000 profiles."
            SubscriptionParseError.MALFORMED_BODY -> "Subscription body could not be parsed."
        },
    ) : SubscriptionParseResult
}

object SubscriptionParser {
    const val MAX_BODY_BYTES = 5 * 1024 * 1024
    const val MAX_PROFILES = 10_000

    fun parse(body: String): SubscriptionParseResult {
        if (exceedsBodyLimit(body)) {
            return SubscriptionParseResult.Failure(SubscriptionParseError.BODY_TOO_LARGE)
        }

        return try {
            val text = decodeBody(body)
            parseText(text)
        } catch (_: Exception) {
            SubscriptionParseResult.Failure(SubscriptionParseError.MALFORMED_BODY)
        }
    }

    private fun decodeBody(body: String): String {
        val trimmed = body.trim()
        if (trimmed.contains("vless://", ignoreCase = true) || trimmed.contains("ss://", ignoreCase = true)) {
            return body
        }

        val compact = trimmed.filterNot(Char::isWhitespace)
        val decoded = decodeBase64(compact) ?: return body
        if (exceedsBodyLimit(decoded)) return body
        val hasProfiles = decoded.contains("vless://", ignoreCase = true) ||
            decoded.contains("ss://", ignoreCase = true)
        val hasLines = decoded.contains('\n') || decoded.contains('\r')
        return if (hasProfiles || hasLines) decoded else body
    }

    private fun exceedsBodyLimit(value: String): Boolean {
        var bytes = 0
        var index = 0
        while (index < value.length) {
            val codePoint = Character.codePointAt(value, index)
            bytes += when {
                codePoint <= 0x7f -> 1
                codePoint in 0xd800..0xdfff -> 1
                codePoint <= 0x7ff -> 2
                codePoint <= 0xffff -> 3
                else -> 4
            }
            if (bytes > MAX_BODY_BYTES) return true
            index += Character.charCount(codePoint)
        }
        return false
    }

    private fun parseText(text: String): SubscriptionParseResult {
        val profiles = ArrayList<VlessProfile>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('#') || line.startsWith("//")) continue
            if (!line.startsWith("vless://", ignoreCase = true) && !line.startsWith("ss://", ignoreCase = true)) {
                continue
            }

            val result = VlessParser.parse(line)
            if (result is VlessParseResult.Success) {
                if (profiles.size == MAX_PROFILES) {
                    return SubscriptionParseResult.Failure(SubscriptionParseError.PROFILE_LIMIT_EXCEEDED)
                }
                profiles.add(result.profile)
            }
        }
        return SubscriptionParseResult.Success(profiles)
    }
}
