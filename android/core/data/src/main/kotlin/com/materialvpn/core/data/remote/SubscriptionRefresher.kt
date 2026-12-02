package com.materialvpn.core.data.remote

import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.repository.SubscriptionRefreshError
import com.materialvpn.core.domain.subscription.ProfileDeduplicator
import com.materialvpn.core.domain.subscription.SubscriptionParseError
import com.materialvpn.core.domain.subscription.SubscriptionParseResult
import com.materialvpn.core.domain.subscription.SubscriptionParser
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Per-URL subscription refresh outcome that is safe for cache preservation:
 * on failure the caller receives back exactly the profiles it passed in, so a
 * failed refresh never mutates or drops cached state.
 */
sealed interface SubscriptionRefreshOutcome {
    data class Success(
        val profiles: List<VlessProfile>,
        val addedCount: Int,
    ) : SubscriptionRefreshOutcome

    data class Failure(
        val error: SubscriptionRefreshError,
        val existingProfiles: List<VlessProfile>,
    ) : SubscriptionRefreshOutcome
}

/**
 * Turns a fetched subscription body into merged profiles using the existing
 * [SubscriptionParser] and [ProfileDeduplicator].
 *
 * Refresh algorithm per docs/android/contracts/data.md:
 * - Existing profiles are merged before incoming profiles, preserving the
 *   first duplicate.
 * - An empty parsed list is reported as EMPTY_BODY only when cached profiles
 *   exist; with no cache it is a successful (empty) refresh.
 * - At most [MAX_CONCURRENT_REFRESHES] URLs refresh concurrently.
 */
class SubscriptionRefresher(
    private val dataSource: SubscriptionRemoteDataSource,
    private val maxConcurrentRefreshes: Int = MAX_CONCURRENT_REFRESHES,
) {
    suspend fun refresh(
        url: String,
        existingProfiles: List<VlessProfile>,
    ): SubscriptionRefreshOutcome =
        when (val fetch = dataSource.fetch(url)) {
            is SubscriptionFetchResult.Success -> onBody(fetch.body, existingProfiles)
            is SubscriptionFetchResult.Failure -> SubscriptionRefreshOutcome.Failure(fetch.error, existingProfiles)
        }

    /**
     * Refreshes every URL (keyed by its subscription URL) with a hard cap of
     * four concurrent refreshes. Each result keeps the caller's cached
     * profiles on failure, so the repository can persist per-URL and leave
     * failed groups untouched.
     */
    suspend fun refreshAll(
        existingProfilesByUrl: Map<String, List<VlessProfile>>,
    ): Map<String, SubscriptionRefreshOutcome> {
        if (existingProfilesByUrl.isEmpty()) return emptyMap()
        val semaphore = Semaphore(maxConcurrentRefreshes.coerceAtLeast(1))
        return coroutineScope {
            existingProfilesByUrl
                .map { (url, existing) ->
                    async { url to semaphore.withPermit { refresh(url, existing) } }
                }.awaitAll()
                .toMap()
        }
    }

    private fun onBody(
        body: String,
        existingProfiles: List<VlessProfile>,
    ): SubscriptionRefreshOutcome {
        val incoming =
            when (val parsed = SubscriptionParser.parse(body)) {
                is SubscriptionParseResult.Success -> parsed.profiles
                is SubscriptionParseResult.Failure ->
                    return SubscriptionRefreshOutcome.Failure(parsed.error.toRefreshError(), existingProfiles)
            }
        if (incoming.isEmpty() && existingProfiles.isNotEmpty()) {
            return SubscriptionRefreshOutcome.Failure(SubscriptionRefreshError.EMPTY_BODY, existingProfiles)
        }
        val merged = ProfileDeduplicator.merge(existingProfiles, incoming)
        return SubscriptionRefreshOutcome.Success(
            profiles = merged,
            addedCount = merged.size - existingProfiles.size,
        )
    }

    private fun SubscriptionParseError.toRefreshError(): SubscriptionRefreshError =
        when (this) {
            SubscriptionParseError.BODY_TOO_LARGE -> SubscriptionRefreshError.BODY_TOO_LARGE
            SubscriptionParseError.PROFILE_LIMIT_EXCEEDED -> SubscriptionRefreshError.PROFILE_LIMIT_EXCEEDED
            SubscriptionParseError.MALFORMED_BODY -> SubscriptionRefreshError.MALFORMED_BODY
        }

    companion object {
        const val MAX_CONCURRENT_REFRESHES = 4
    }
}
