package com.materialvpn.core.data.remote

import com.materialvpn.core.data.remote.SubscriptionRefreshOutcome.Failure
import com.materialvpn.core.data.remote.SubscriptionRefreshOutcome.Success
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.repository.SubscriptionRefreshError
import com.materialvpn.core.domain.subscription.SubscriptionParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SubscriptionRefresherTest {
    @Test
    fun existingProfilesMergeBeforeIncomingAndFirstDuplicateIsPreserved() =
        runTest {
            val existing = listOf(vlessProfile(host = "203.0.113.30", name = "Cached"))
            val incoming =
                subscriptionBody(
                    vlessLink(host = "203.0.113.30", name = "Incoming duplicate"),
                    vlessLink(host = "198.51.100.40", name = "New"),
                )
            val refresher =
                SubscriptionRefresher(
                    fakeDataSource(
                        com.materialvpn.core.data.remote.SubscriptionFetchResult
                            .Success(incoming),
                    ),
                )

            val outcome = refresher.refresh("http://example.invalid/sub", existing)

            assertTrue(outcome is Success)
            val merged = (outcome as Success).profiles
            assertEquals(2, merged.size)
            assertEquals(1, outcome.addedCount)
            // The cached duplicate wins over the incoming one.
            assertEquals("Cached", merged.first().name)
        }

    @Test
    fun emptyBodyWithCachedProfilesReportsEmptyBodyAndKeepsCache() =
        runTest {
            val existing = listOf(vlessProfile(host = "203.0.113.30", name = "Cached"))
            val refresher =
                SubscriptionRefresher(
                    fakeDataSource(
                        com.materialvpn.core.data.remote.SubscriptionFetchResult
                            .Success("\n# nothing here\n"),
                    ),
                )

            val outcome = refresher.refresh("http://example.invalid/sub", existing)

            assertEquals(SubscriptionRefreshError.EMPTY_BODY, (outcome as Failure).error)
            assertEquals(existing, outcome.existingProfiles)
        }

    @Test
    fun emptyBodyWithoutCacheIsASuccessfulEmptyRefresh() =
        runTest {
            val refresher =
                SubscriptionRefresher(
                    fakeDataSource(
                        com.materialvpn.core.data.remote.SubscriptionFetchResult
                            .Success(""),
                    ),
                )

            val outcome = refresher.refresh("http://example.invalid/sub", emptyList())

            assertTrue(outcome is Success)
            assertEquals(0, (outcome as Success).profiles.size)
            assertEquals(0, outcome.addedCount)
        }

    @Test
    fun profileLimitExceededMapsAndPreservesCache() =
        runTest {
            val existing = listOf(vlessProfile(host = "203.0.113.30", name = "Cached"))
            val oversizedBody =
                List(SubscriptionParser.MAX_PROFILES + 1) { index ->
                    vlessLink(host = "203.0.113.${index % 254}", name = "p$index")
                }.joinToString("\n")
            val refresher =
                SubscriptionRefresher(
                    fakeDataSource(
                        com.materialvpn.core.data.remote.SubscriptionFetchResult
                            .Success(oversizedBody),
                    ),
                )

            val outcome = refresher.refresh("http://example.invalid/sub", existing)

            assertEquals(SubscriptionRefreshError.PROFILE_LIMIT_EXCEEDED, (outcome as Failure).error)
            assertEquals(existing, outcome.existingProfiles)
        }

    @Test
    fun fetchFailureIsReportedWithCachePreserved() =
        runTest {
            val existing = listOf(vlessProfile(host = "203.0.113.30", name = "Cached"))
            val refresher =
                SubscriptionRefresher(
                    fakeDataSource(
                        com.materialvpn.core.data.remote.SubscriptionFetchResult.Failure(
                            SubscriptionRefreshError.HTTP_STATUS,
                        ),
                    ),
                )

            val outcome = refresher.refresh("http://example.invalid/sub", existing)

            assertEquals(SubscriptionRefreshError.HTTP_STATUS, (outcome as Failure).error)
            assertEquals(existing, outcome.existingProfiles)
        }

    @Test
    fun noMoreThanFourRefreshesRunConcurrently() =
        runTest {
            var active = 0
            var peak = 0
            val gate = CompletableDeferred<Unit>()
            val dataSource =
                object : SubscriptionRemoteDataSource {
                    override suspend fun fetch(url: String): SubscriptionFetchResult {
                        active += 1
                        if (active > peak) peak = active
                        gate.await()
                        active -= 1
                        return SubscriptionFetchResult.Success(url)
                    }
                }
            val refresher = SubscriptionRefresher(dataSource)
            val urls = List(6) { index -> "http://example.invalid/$index" }
            val existingByUrl = urls.associateWith { emptyList<VlessProfile>() }
            val deferred = async { refresher.refreshAll(existingByUrl) }

            advanceUntilIdle()
            assertEquals(4, peak)

            gate.complete(Unit)
            val results = deferred.await()

            assertEquals(6, results.size)
            assertTrue(results.values.all { it is Success })
        }

    @Test
    fun duplicateUrlsRefreshOnce() =
        runTest {
            var calls = 0
            val dataSource =
                object : SubscriptionRemoteDataSource {
                    override suspend fun fetch(url: String): SubscriptionFetchResult {
                        calls += 1
                        return SubscriptionFetchResult.Success(url)
                    }
                }

            val results =
                SubscriptionRefresher(dataSource).refreshAll(
                    mapOf(
                        "http://example.invalid/1" to emptyList(),
                        "http://example.invalid/1" to emptyList(),
                        "http://example.invalid/2" to emptyList(),
                    ),
                )

            assertEquals(2, calls)
            assertEquals(2, results.size)
        }

    private fun fakeDataSource(result: SubscriptionFetchResult) =
        object : SubscriptionRemoteDataSource {
            override suspend fun fetch(url: String): SubscriptionFetchResult = result
        }

    private fun vlessProfile(
        host: String,
        name: String,
    ): VlessProfile =
        VlessProfile(
            host = host,
            port = 443,
            name = name,
            uuid = UUID.fromString("22222222-3333-4444-5555-666666666666"),
        )

    private fun vlessLink(
        host: String,
        name: String,
    ): String = "vless://22222222-3333-4444-5555-666666666666@$host:443?encryption=none&security=none&type=tcp#$name"

    private fun subscriptionBody(vararg lines: String): String = lines.joinToString("\n")
}
