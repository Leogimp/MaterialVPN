package com.materialvpn.core.data.remote

import com.materialvpn.core.domain.repository.SubscriptionRefreshError

/**
 * Frozen contract seam between the repository and the OkHttp subscription
 * fetcher (`OkHttpSubscriptionRemoteDataSource`, owned by the Wave 2 network
 * workstream). See docs/android/contracts/data.md.
 */
sealed interface SubscriptionFetchResult {
    data class Success(
        val body: String,
    ) : SubscriptionFetchResult

    data class Failure(
        val error: SubscriptionRefreshError,
    ) : SubscriptionFetchResult
}

interface SubscriptionRemoteDataSource {
    suspend fun fetch(url: String): SubscriptionFetchResult
}
