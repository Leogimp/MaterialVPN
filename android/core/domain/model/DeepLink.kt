package com.materialvpn.core.domain.model

/**
 * A parsed `materialvpn://add-sub?url=<subscription>&name=<title>` deep link.
 * `name` is optional and informational; the URL is always an http(s)
 * subscription or profile link handed over by another app or a web page.
 */
data class AddSubDeepLink(
    val url: String,
    val name: String? = null,
)
