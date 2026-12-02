package com.materialvpn.core.domain.model

enum class ImportFailure {
    EMPTY_INPUT,
    UNSUPPORTED_SCHEME,
    INVALID_PROFILE_LINK,
    INVALID_SUBSCRIPTION_URL,
}

enum class ImportTextMode {
    MANUAL,
    FILE,
    CLIPBOARD,
    QR,
}

sealed interface ImportRequest {
    data class ProfileLink(val link: String) : ImportRequest

    data class SubscriptionUrl(val url: String) : ImportRequest

    data class Invalid(val reason: ImportFailure) : ImportRequest
}
