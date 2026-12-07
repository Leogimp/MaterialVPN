@file:Suppress("ktlint:standard:max-line-length")

package com.materialvpn.core.data.repository

import com.materialvpn.core.data.persistence.AesGcmSnapshotCipher
import com.materialvpn.core.data.persistence.AppDataStore
import com.materialvpn.core.data.persistence.FakeSnapshotDataStore
import com.materialvpn.core.data.persistence.InMemoryKeyProvider
import com.materialvpn.core.data.remote.SubscriptionFetchResult
import com.materialvpn.core.data.remote.SubscriptionRemoteDataSource
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigFailure
import com.materialvpn.core.domain.repository.ConfigMutationResult
import com.materialvpn.core.domain.repository.SubscriptionRefreshError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConfigRepositoryImplTest {
    private val link =
        "vless://11111111-2222-3333-4444-555555555555@192.0.2.10:443" +
            "?security=tls&sni=a.example.invalid&type=tcp#One"

    private val otherLink =
        "vless://22222222-3333-4444-5555-666666666666@203.0.113.30:443" +
            "?security=tls&sni=b.example.invalid&type=ws&path=%2Fdemo#Two"

    private val oneLinkBody =
        "vless://11111111-2222-3333-4444-555555555555@192.0.2.10:443" +
            "?security=tls&sni=a.example.invalid&type=tcp#One"

    private val mergedTwoLinkBody =
        "vless://11111111-2222-3333-4444-555555555555@192.0.2.10:443?security=tls&sni=a.example.invalid&type=tcp" +
            "#Old%20Name\n" +
            "vless://22222222-3333-4444-5555-666666666666@203.0.113.30:443" +
            "?security=tls&sni=b.example.invalid&type=tcp#First%20Fetch"

    private val mergedThreeLinkBody =
        "vless://11111111-2222-3333-4444-555555555555@192.0.2.10:443?security=tls&sni=a.example.invalid&type=tcp" +
            "#Renamed\n" +
            "vless://22222222-3333-4444-5555-666666666666@203.0.113.30:443" +
            "?security=tls&sni=b.example.invalid&type=tcp#First%20Fetch\n" +
            "vless://33333333-4444-5555-6666-777777777777@198.51.100.7:8443" +
            "?security=tls&sni=c.example.invalid&type=tcp#New"

    private class FakeSubscriptionRemoteDataSource : SubscriptionRemoteDataSource {
        val bodies = mutableMapOf<String, String>()
        val errors = mutableMapOf<String, SubscriptionRefreshError>()
        val requestCounts = mutableMapOf<String, Int>()

        override suspend fun fetch(url: String): SubscriptionFetchResult {
            requestCounts.merge(url, 1, Int::plus)
            // One-shot failure so a retry after the failure can succeed.
            errors.remove(url)?.let { return SubscriptionFetchResult.Failure(it) }
            return bodies[url]
                ?.let { SubscriptionFetchResult.Success(it) }
                ?: SubscriptionFetchResult.Failure(SubscriptionRefreshError.NETWORK)
        }
    }

    private class Harness(
        val scope: kotlinx.coroutines.test.TestScope,
        val testDispatcher: TestDispatcher,
        val dataStore: FakeSnapshotDataStore,
        val store: AppDataStore,
        val source: FakeSubscriptionRemoteDataSource,
        val repository: ConfigRepositoryImpl,
    )

    private fun runWithHarness(block: suspend Harness.() -> Unit) =
        runTest {
            val testDispatcher = StandardTestDispatcher(testScheduler)
            val dataStore = FakeSnapshotDataStore()
            val store = AppDataStore(dataStore, AesGcmSnapshotCipher(InMemoryKeyProvider()), testDispatcher)
            val source = FakeSubscriptionRemoteDataSource()
            val repository =
                ConfigRepositoryImpl(
                    store = store,
                    subscriptionDataSource = source,
                    scope = backgroundScope,
                    idGenerator = { "id-${repositoryIdCounter++}" },
                    clock = { 1_700_000_000_000L },
                    retryDelayMs = 1,
                )
            advanceUntilIdle()
            val harness = Harness(this, testDispatcher, dataStore, store, source, repository)
            harness.block()
        }

    private var repositoryIdCounter = 0

    @Test
    fun startsReadyWithEmptyLibrary() =
        runWithHarness {
            val library = (repository.state.first { it is ConfigDataState.Ready } as ConfigDataState.Ready).library
            assertTrue(library.groups.isEmpty())
            assertNull(library.selectedGroupId)
        }

    @Test
    fun addManualLinkCreatesManualGroupAndSelectsProfile() =
        runWithHarness {
            val result = repository.addManualLink(link)
            assertTrue(result is ConfigMutationResult.Success)
            val library = readyLibrary()
            val manual = library.groups.single()
            assertEquals(ConfigGroupType.MANUAL, manual.type)
            assertEquals("manual", manual.id.value)
            assertEquals("manual", library.selectedGroupId?.value)
            assertEquals(
                linkGroupHost(link),
                manual.profiles
                    .single()
                    .profile.host,
            )
        }

    @Test
    fun addManualLinkRejectsInvalidLinkWithoutWriting() =
        runWithHarness {
            val result = repository.addManualLink("https://example.invalid/sub")
            assertEquals(ConfigMutationResult.Failure(ConfigFailure.INVALID_PROFILE_LINK), result)
            assertEquals(0, dataStore.writtenEnvelopes.size)
        }

    @Test
    fun duplicateManualLinkReturnsDuplicate() =
        runWithHarness {
            repository.addManualLink(link)
            val again = repository.addManualLink(link)
            assertEquals(ConfigMutationResult.Duplicate, again)
            assertEquals(
                1,
                readyLibrary()
                    .groups
                    .single()
                    .profiles.size,
            )
        }

    @Test
    fun addSubscriptionValidatesUrl() =
        runWithHarness {
            assertEquals(
                ConfigMutationResult.Failure(ConfigFailure.INVALID_SUBSCRIPTION_URL),
                repository.addSubscription("Sub", "ftp://example.invalid/sub"),
            )
            assertEquals(
                ConfigMutationResult.Failure(ConfigFailure.INVALID_SUBSCRIPTION_URL),
                repository.addSubscription("Sub", "https://user:pass@example.invalid/sub"),
            )
            assertEquals(
                ConfigMutationResult.Failure(ConfigFailure.INVALID_SUBSCRIPTION_URL),
                repository.addSubscription("Sub", "https:///nohost"),
            )
            assertEquals(0, dataStore.writtenEnvelopes.size)
        }

    @Test
    fun addSubscriptionPersistsGroupAndAutoRefreshes() =
        runWithHarness {
            val result = repository.addSubscription("Sub 1", "https://subs.example.invalid/token?u=demo")
            val groupId = (result as ConfigMutationResult.Success).groupId
            val library = readyLibrary()
            val group = library.groups.single()
            assertEquals(ConfigGroupType.SUBSCRIPTION, group.type)
            assertEquals("Sub 1", group.name)
            assertEquals(groupId, group.id)
            assertEquals(groupId, library.selectedGroupId)
            // Auto-refresh runs after add (initial attempt + one retry on network failure).
            assertEquals(2, source.requestCounts["https://subs.example.invalid/token?u=demo"])
        }

    @Test
    fun addSubscriptionRejectsDuplicateUrl() =
        runWithHarness {
            repository.addSubscription("Sub 1", "https://subs.example.invalid/token")
            val again = repository.addSubscription("Sub 2", "https://subs.example.invalid/token")
            assertEquals(ConfigMutationResult.Duplicate, again)
            assertEquals(1, readyLibrary().groups.size)
        }

    @Test
    fun deleteProfileRemovesEmptyManualGroupButKeepsEmptySubscriptionTab() =
        runWithHarness {
            repository.addManualLink(link)
            repository.addSubscription("Sub 1", "https://subs.example.invalid/token")
            val manualProfileId =
                readyLibrary()
                    .groups
                    .first { it.type == ConfigGroupType.MANUAL }
                    .profiles
                    .single()
                    .id

            assertTrue(repository.deleteProfile(manualProfileId))
            val library = readyLibrary()
            assertEquals(ConfigGroupType.SUBSCRIPTION, library.groups.single().type)

            val subProfileCount =
                library.groups
                    .single()
                    .profiles.size
            assertEquals(0, subProfileCount)
            assertNotNull(library.selectedGroupId)
        }

    @Test
    fun deleteSelectedProfileRepairsSelectionToFirstProfileInGroup() =
        runWithHarness {
            repository.addManualLink(link)
            repository.addManualLink(otherLink)
            val library = readyLibrary()
            val manual = library.groups.single { it.type == ConfigGroupType.MANUAL }
            val firstProfileId = manual.profiles.first().id
            val secondProfileId = manual.profiles.last().id
            repository.selectProfile(secondProfileId)
            assertEquals(secondProfileId, readyLibrary().selectedProfileId)

            assertTrue(repository.deleteProfile(secondProfileId))
            val repaired = readyLibrary()
            assertEquals("manual", repaired.selectedGroupId?.value)
            assertEquals(firstProfileId, repaired.selectedProfileId)
        }

    @Test
    fun updateLatenciesIgnoresUnknownIdsAndBatchesIntoOneWrite() =
        runWithHarness {
            repository.addManualLink(link)
            repository.addManualLink(otherLink)
            val profiles = readyLibrary().groups.single().profiles
            val writeCountBefore = dataStore.writtenEnvelopes.size

            repository.updateLatencies(
                mapOf(
                    profiles[0].id to 25,
                    profiles[1].id to null,
                    ProfileId("unknown") to 99,
                ),
            )

            assertEquals(writeCountBefore + 1, dataStore.writtenEnvelopes.size)
            val stored = readyLibrary().groups.single().profiles
            assertEquals(25, stored[0].latencyMs)
            assertNull(stored[1].latencyMs)
        }

    @Test
    fun refreshMergesExistingFirstAndPreservesStableIds() =
        runWithHarness {
            val url = "https://subs.example.invalid/token"
            val body = mergedTwoLinkBody
            repository.addSubscription("Sub", url)
            source.bodies[url] = body

            val first = repository.refreshSubscriptions()
            assertEquals(1, first.succeeded)
            val library = readyLibrary()
            val group = library.groups.single()
            assertEquals(2, group.profiles.size)
            val initialIds = group.profiles.map { it.id.value }
            val initialNames = group.profiles.map { it.profile.name }
            assertEquals(listOf("Old Name", "First Fetch"), initialNames)
            assertNotNull(group.lastRefreshEpochMs)

            // Second fetch: same first identity (renamed), same second, plus a new one.
            source.bodies[url] = mergedThreeLinkBody
            val second = repository.refreshSubscriptions()

            assertEquals(1, second.results.single().addedCount)
            val refreshed = readyLibrary().groups.single()
            assertEquals(3, refreshed.profiles.size)
            // Existing identities keep their stored ID and first-seen content.
            assertEquals(initialIds[0], refreshed.profiles[0].id.value)
            assertEquals("Old Name", refreshed.profiles[0].profile.name)
            assertEquals(initialIds[1], refreshed.profiles[1].id.value)
            assertEquals("New", refreshed.profiles[2].profile.name)
        }

    @Test
    fun refreshRetriesNetworkFailureOnce() =
        runWithHarness {
            val url = "https://subs.example.invalid/token"
            source.bodies[url] = oneLinkBody
            repository.addSubscription("Sub", url)
            // Auto-refresh on add consumed the body successfully.
            assertEquals(
                1,
                readyLibrary()
                    .groups
                    .single()
                    .profiles.size,
            )

            // Next refresh: fail once with NETWORK, then succeed on retry.
            source.errors[url] = SubscriptionRefreshError.NETWORK
            source.bodies[url] = oneLinkBody

            val summary = repository.refreshSubscriptions()

            assertEquals(1, summary.succeeded)
            // 1 (auto-refresh on add) + 1 (failed attempt) + 1 (retry) = 3
            assertEquals(3, source.requestCounts[url])
            assertEquals(
                1,
                readyLibrary()
                    .groups
                    .single()
                    .profiles.size,
            )
        }

    @Test
    fun refreshFailureKeepsCachedProfilesSelectionAndEpoch() =
        runWithHarness {
            val url = "https://subs.example.invalid/token"
            val body = oneLinkBody
            repository.addSubscription("Sub", url)
            source.bodies[url] = body
            repository.refreshSubscriptions()
            val cached = readyLibrary()
            repository.selectProfile(
                cached.groups
                    .single()
                    .profiles
                    .single()
                    .id,
            )
            val selectedId = readyLibrary().selectedProfileId

            source.bodies.remove(url)
            source.errors[url] = SubscriptionRefreshError.NETWORK
            val failed = repository.refreshSubscriptions()

            assertEquals(0, failed.succeeded)
            assertEquals(SubscriptionRefreshError.NETWORK, failed.results.single().error)
            val after = readyLibrary()
            assertEquals(cached.groups.single().profiles, after.groups.single().profiles)
            assertEquals(selectedId, after.selectedProfileId)
        }

    @Test
    fun refreshEmptyBodyKeepsCacheAsEmptyBodyFailure() =
        runWithHarness {
            val url = "https://subs.example.invalid/token"
            val body = oneLinkBody
            repository.addSubscription("Sub", url)
            source.bodies[url] = body
            repository.refreshSubscriptions()
            val cached = readyLibrary()

            source.bodies[url] = "not a profile at all"
            val summary = repository.refreshSubscriptions()

            assertEquals(SubscriptionRefreshError.EMPTY_BODY, summary.results.single().error)
            assertEquals(cached.groups.single().profiles, readyLibrary().groups.single().profiles)
        }

    @Test
    fun refreshEmptyBodyWithoutCacheSucceedsWithZeroAdded() =
        runWithHarness {
            val url = "https://subs.example.invalid/token"
            repository.addSubscription("Sub", url)
            source.bodies[url] = "not a profile at all"

            val summary = repository.refreshSubscriptions()

            assertTrue(summary.results.single().succeeded)
            assertEquals(0, summary.results.single().addedCount)
            assertNotNull(readyLibrary().groups.single().lastRefreshEpochMs)
        }

    @Test
    fun refreshMalformedBodyIsReported() =
        runWithHarness {
            val url = "https://subs.example.invalid/token"
            repository.addSubscription("Sub", url)
            source.bodies[url] =
                "x".repeat(com.materialvpn.core.domain.subscription.SubscriptionParser.MAX_BODY_BYTES + 1)

            val summary = repository.refreshSubscriptions()

            assertEquals(SubscriptionRefreshError.BODY_TOO_LARGE, summary.results.single().error)
        }

    @Test
    fun concurrentMutationsDoNotLoseUpdates() =
        runWithHarness {
            dataStore.writeDelayMs = 50
            val first = scope.backgroundScope.async { repository.addManualLink(link) }
            val second = scope.backgroundScope.async { repository.addManualLink(otherLink) }
            first.await()
            second.await()
            scope.advanceUntilIdle()

            val profiles = readyLibrary().groups.single().profiles
            assertEquals(2, profiles.size)
            assertEquals(setOf("192.0.2.10", "203.0.113.30"), profiles.map { it.profile.host }.toSet())
        }

    @Test
    fun tamperedStoreFailsClosed() =
        runWithHarness {
            repository.addManualLink(link)
            val stored = dataStore.storedBytes
            stored[stored.size - 1] = (stored[stored.size - 1].toInt() xor 1).toByte()
            dataStore.storedBytes = stored

            // A fresh repository instance re-initializes from the corrupted store.
            val newInstance =
                ConfigRepositoryImpl(
                    store = store,
                    subscriptionDataSource = source,
                    scope = scope,
                    idGenerator = { "id-${repositoryIdCounter++}" },
                    clock = { 1_700_000_000_000L },
                    retryDelayMs = 1,
                )
            scope.advanceUntilIdle()

            assertEquals(ConfigDataState.Failed(failure), newInstance.state.first { it !is ConfigDataState.Loading })
            assertEquals(
                ConfigMutationResult.Failure(ConfigFailure.STORAGE_FAILURE),
                newInstance.addManualLink(otherLink),
            )
            // The corrupted ciphertext is preserved for a future recovery flow.
            assertEquals(stored.toList(), dataStore.storedBytes.toList())
        }

    private fun linkGroupHost(link: String): String {
        val afterAt = link.substringAfter('@')
        return afterAt.substringBefore(':')
    }

    private suspend fun Harness.readyLibrary(): com.materialvpn.core.domain.model.ConfigLibrary =
        (repository.state.first { it is ConfigDataState.Ready } as ConfigDataState.Ready).library

    private companion object {
        val failure = com.materialvpn.core.domain.repository.DataFailure.CORRUPT_DATA
    }
}
