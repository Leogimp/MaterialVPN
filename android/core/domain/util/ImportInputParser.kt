package com.materialvpn.core.domain.util

import com.materialvpn.core.domain.model.ImportFailure
import com.materialvpn.core.domain.model.ImportRequest
import com.materialvpn.core.domain.model.ImportTextMode
import com.materialvpn.core.domain.parser.VlessParser
import java.net.URI

object ImportInputParser {
    private val profileSchemes = listOf("vless://", "ss://")
    private val subscriptionSchemes = listOf("http://", "https://")

    fun parse(
        input: String,
        mode: ImportTextMode,
    ): ImportRequest {
        if (input.isBlank()) return ImportRequest.Invalid(ImportFailure.EMPTY_INPUT)

        val candidate =
            if (mode == ImportTextMode.MANUAL) {
                input.trim()
            } else {
                input
                    .lineSequence()
                    .map(String::trim)
                    .firstOrNull { line -> isSupportedPrefix(line) }
                    ?: return ImportRequest.Invalid(ImportFailure.UNSUPPORTED_SCHEME)
            }

        return classify(candidate)
    }

    private fun classify(candidate: String): ImportRequest {
        if (profileSchemes.any { candidate.startsWith(it, ignoreCase = true) }) {
            val result = VlessParser.parse(candidate)
            return if (result.isSuccess) {
                ImportRequest.ProfileLink(candidate)
            } else {
                ImportRequest.Invalid(ImportFailure.INVALID_PROFILE_LINK)
            }
        }

        if (subscriptionSchemes.any { candidate.startsWith(it, ignoreCase = true) }) {
            return if (isValidSubscriptionUrl(candidate)) {
                ImportRequest.SubscriptionUrl(candidate)
            } else {
                ImportRequest.Invalid(ImportFailure.INVALID_SUBSCRIPTION_URL)
            }
        }

        return ImportRequest.Invalid(ImportFailure.UNSUPPORTED_SCHEME)
    }

    private fun isSupportedPrefix(value: String): Boolean =
        (profileSchemes + subscriptionSchemes).any { value.startsWith(it, ignoreCase = true) }

    private fun isValidSubscriptionUrl(value: String): Boolean =
        try {
            val uri = URI(value)
            val isHttp = uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)
            isHttp &&
                uri.isAbsolute &&
                !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null &&
                (uri.port == -1 || uri.port in 1..65_535)
        } catch (_: Exception) {
            false
        }
}
