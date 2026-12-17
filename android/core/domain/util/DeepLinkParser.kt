package com.materialvpn.core.domain.util

import com.materialvpn.core.domain.model.AddSubDeepLink
import java.net.URLDecoder

/**
 * Parses `materialvpn://add-sub?url=<subscription>&name=<title>` deep links
 * handed over by the subscription page's Add button (or any other app).
 *
 * Kept free of Android dependencies so it is unit-testable on the JVM; the
 * app module feeds `intent.data.toString()` into [parse].
 */
object DeepLinkParser {
    const val SCHEME = "materialvpn"
    const val HOST = "add-sub"

    fun parse(raw: String?): AddSubDeepLink? {
        if (raw.isNullOrBlank()) return null

        val withoutScheme = raw.removePrefix("$SCHEME://")
        if (withoutScheme == raw) return null

        // Authority runs to the first '/', but `materialvpn://add-sub?...`
        // carries no path at all, so cut at the query first.
        val authority = withoutScheme
            .substringBefore('?')
            .substringBefore('/')
        val query = withoutScheme.substringAfter('?', missingDelimiterValue = "")
        if (!authority.equals(HOST, ignoreCase = true) || query.isEmpty()) return null

        val params: Map<String, String> =
            query
                .substringBefore('#')
                .split('&')
                .mapNotNull { param ->
                    val key = param.substringBefore('=', missingDelimiterValue = "")
                    if (key.isEmpty()) return@mapNotNull null
                    key to URLDecoder.decode(param.substringAfter('=', missingDelimiterValue = ""), Charsets.UTF_8)
                }.toMap()

        val url = params["url"]?.trim().orEmpty()
        val isHttp = url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true)
        if (!isHttp) return null

        return AddSubDeepLink(
            url = url,
            name = params["name"]?.trim()?.takeIf { it.isNotEmpty() },
        )
    }
}
